package com.pedrorok.hypertube.core.travel.client;

import com.pedrorok.hypertube.HypertubeMod;
import com.pedrorok.hypertube.config.ClientConfig;
import com.pedrorok.hypertube.core.camera.DetachedPlayerDirController;
import com.pedrorok.hypertube.core.compat.Mods;
import com.pedrorok.hypertube.core.compat.sable.SableCompat;
import com.pedrorok.hypertube.core.connection.interfaces.ITubeActionPoint;
import com.pedrorok.hypertube.core.travel.TravelManager;
import com.pedrorok.hypertube.network.packets.ActionPointReachPacket;
import com.pedrorok.hypertube.network.packets.FinishPathPacket;
import com.pedrorok.hypertube.network.packets.MovePathPacket;
import com.pedrorok.hypertube.network.packets.SpeedChangePacket;
import com.pedrorok.hypertube.registry.ModParticles;
import it.unimi.dsi.fastutil.ints.Int2ObjectArrayMap;
import lombok.Getter;
import net.minecraft.SharedConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author Rok, Pedro Lucas nmm. Created on 03/07/2025
 * @project Create Hypertube
 */
public class ClientTravelPathMover {
    private static final Int2ObjectArrayMap<PathData> ACTIVE_PATHS = new Int2ObjectArrayMap<>();

    public static void startMoving(MovePathPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || packet.pathPoints().isEmpty()) return;
        if (!(mc.level.getEntity(packet.entityId()) instanceof LivingEntity entity)) return;
        if (TravelManager.isRidingRagdoll(entity)) return;
        boolean isPlayer = mc.player == entity;

        Mods.SABLE.executeIfInstalled(() -> () -> SableCompat.stickToSubLevel(entity, packet.pathPoints().getFirst()));
        boolean junctionEnd = packet.isJunctionEnd();
        PathData pathData = new PathData(entity,
                packet.pathPoints(),
                packet.actionPoints(),
                packet.travelSpeed(),
                isPlayer,
                junctionEnd,
                packet.junctionDirection());
        ACTIVE_PATHS.put(packet.entityId(), pathData);

        if (isPlayer) ClientTravelPathRender.handleStart();
    }

    public static void stopMoving(int entityId) {
        if (ACTIVE_PATHS.remove(entityId) == null) return;
        Level level = Minecraft.getInstance().level;
        if (level != null) releaseSubLevel(level.getEntity(entityId));
    }

    public static void clearPaths(Level level) {
        for (int entityId : ACTIVE_PATHS.keySet()) {
            releaseSubLevel(level.getEntity(entityId));
        }
        ACTIVE_PATHS.clear();
    }

    private static void releaseSubLevel(@Nullable Entity entity) {
        Mods.SABLE.executeIfInstalled(() -> () -> SableCompat.stickToSubLevel(entity, null));
    }

    public static void updateEntitySpeed(SpeedChangePacket packet) {
        PathData data = ACTIVE_PATHS.get(packet.entityId());
        if (data == null) return;

        if (packet.newSpeed() > data.travelSpeed && data.isClientPlayer() && ClientConfig.areTubeVisualEffectsEnabled()) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            ParticleStatus particles = mc.options.particles().get();
            if (player != null && player.getId() == packet.entityId()
                    && particles != ParticleStatus.MINIMAL && player.tickCount >= data.nextAccelerationEffectTick) {
                Vec3 direction = data.getWorldDirection();
                Vec3 origin = player.position().subtract(direction.scale(0.65)).add(0, 0.35, 0);
                player.level().addParticle(ModParticles.SUCTION_PARTICLE.get(), origin.x, origin.y, origin.z,
                        direction.x * 0.04, direction.y * 0.04, direction.z * 0.04);
                data.nextAccelerationEffectTick = player.tickCount + (particles == ParticleStatus.ALL ? 8 : 16);
            }
        }
        data.travelSpeed = packet.newSpeed();
    }

    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        Level level = mc.level;
        if (level == null) return;

        Iterator<Map.Entry<Integer, PathData>> it = ACTIVE_PATHS.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            int id = entry.getKey();
            PathData data = entry.getValue();

            Entity entity = level.getEntity(id);
            if (entity == null || !entity.isAlive() || entity.isSpectator()) {
                HypertubeMod.LOGGER.debug("Entity {} is no longer valid, removing from active paths", id);
                releaseSubLevel(entity);
                it.remove();
                continue;
            }

            if (TravelManager.isRidingRagdoll(entity)) {
                releaseSubLevel(entity);
                it.remove();
                continue;
            }

            if (data.isDone() && !data.isJunctionEnd()) {
                PacketDistributor.sendToServer(new FinishPathPacket(entity.getUUID()));
                releaseSubLevel(entity);
                it.remove();
                HypertubeMod.LOGGER.debug("Entity {} has finished its path, removing from active paths", id);
                continue;
            }

            data.updateLogicalPosition();
            entity.setDeltaMovement(data.getCurrentVelocity());
            if (data.isClientPlayer() && entity instanceof LocalPlayer player) {
                DetachedPlayerDirController.get().followDirection(player, data.getWorldDirection());
                ClientTravelPathRender.handleClientPlayer(data);
            }
        }
    }

    public static void onRenderTick(DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null) return;

        float partialTicks = deltaTracker.getGameTimeDeltaPartialTick(false);

        for (var entry : ACTIVE_PATHS.entrySet()) {
            int id = entry.getKey();
            PathData data = entry.getValue();

            Entity entity = level.getEntity(id);
            if (entity == null || !entity.isAlive() || entity.isSpectator()
                    || TravelManager.isRidingRagdoll(entity)) continue;
            data.handleActionPoint((LivingEntity) entity);

            Vec3 renderPos = data.getRenderPosition(partialTicks);

            entity.moveTo(renderPos.x, renderPos.y, renderPos.z);
        }
    }

    public static void updateSegment(int entityId, int segment) {
        PathData data = ACTIVE_PATHS.get(entityId);
        if (data != null) {
            data.syncServerSegment(segment);
        }
    }

    public static PathData getData(int entityId) {
        return ACTIVE_PATHS.get(entityId);
    }

    public static class PathData {
        private final List<Vec3> points;
        private final Set<BlockPos> actionPoints;
        @Getter
        private double travelSpeed;
        private int nextAccelerationEffectTick;

        private final Vec3[] route;
        private final double[] cumulative;
        private final double totalLength;

        private double traveled;
        private double previousTraveled;
        private int cachedSegment = 0;

        private Vec3 currentLogicalPos;
        private Vec3 previousLogicalPos;

        private float previousPitch = 0;

        @Getter
        private boolean clientPlayer;
        @Getter
        private boolean junctionEnd;
        @Getter
        @Nullable
        private Direction junctionDirection;

        public PathData(Entity entity, List<Vec3> points, Set<BlockPos> actionPoints, double blocksPerSecond, boolean clientPlayer, boolean isJunctionEnd, @Nullable Direction junctionDirection) {
            this.points = points;
            this.actionPoints = actionPoints;
            this.travelSpeed = blocksPerSecond;
            this.clientPlayer = clientPlayer;
            this.junctionEnd = isJunctionEnd;
            this.junctionDirection = junctionDirection;

            this.route = new Vec3[points.size() + 1];
            double pathLength = 0;
            for (int i = 0; i < points.size(); i++) {
                route[i + 1] = points.get(i).subtract(0, 0.25, 0);
                if (i > 0) pathLength += route[i].distanceTo(route[i + 1]);
            }

            Vec3 start = entity.position();
            if (!points.isEmpty()) {
                Vec3 entranceLogical = route[1];
                Vec3 entranceOffset = Mods.SABLE.executeIfInstalled(() -> (pos) -> SableCompat.Client.transformToSubLevel(entranceLogical, pos), entity.position()).subtract(entranceLogical);

                start = entranceLogical.add(entranceOffset);
                if (start.distanceToSqr(entranceLogical) > pathLength * pathLength) {
                    start = entranceLogical;
                }
            }
            route[0] = start;

            this.cumulative = new double[route.length];
            for (int i = 1; i < route.length; i++) {
                cumulative[i] = cumulative[i - 1] + route[i - 1].distanceTo(route[i]);
            }
            this.totalLength = cumulative[cumulative.length - 1];

            this.currentLogicalPos = start;
            this.previousLogicalPos = start;
        }

        public boolean isDone() {
            return points.isEmpty() || traveled >= totalLength;
        }

        public int getCurrentIndex() {
            return isDone() ? points.size() : segmentAt(traveled);
        }

        public Vec3 getCurrentTarget() {
            int index = getCurrentIndex();
            if (index < points.size()) {
                return route[index + 1];
            }
            return currentLogicalPos;
        }

        public void updateLogicalPosition() {
            previousTraveled = traveled;
            previousLogicalPos = currentLogicalPos;
            if (isDone()) return;


            traveled = Math.min(totalLength, traveled + travelSpeed);
            currentLogicalPos = pointAt(traveled);
        }

        public void syncServerSegment(int segment) {
            if (segment < 0 || segment >= points.size() || isDone()) return;

            double segmentStart = cumulative[segment];
            double segmentEnd = cumulative[segment + 1];
            double tolerance = travelSpeed * (1 + latencyInTicks());
            if (traveled >= segmentStart - tolerance && traveled <= segmentEnd + tolerance) return;

            traveled = segmentStart;
            previousTraveled = segmentStart;
            currentLogicalPos = pointAt(segmentStart);
            previousLogicalPos = currentLogicalPos;
        }

        private static double latencyInTicks() {
            Minecraft mc = Minecraft.getInstance();
            ClientPacketListener connection = mc.getConnection();
            if (connection == null || mc.player == null) return 0;
            PlayerInfo playerInfo = connection.getPlayerInfo(mc.player.getUUID());
            if (playerInfo == null) return 0;
            return (double) playerInfo.getLatency() / SharedConstants.MILLIS_PER_TICK;
        }

        private Vec3 pointAt(double distance) {
            if (distance <= 0) return route[0];
            if (distance >= totalLength) return route[route.length - 1];

            int segment = segmentAt(distance);
            double segmentLength = cumulative[segment + 1] - cumulative[segment];
            if (segmentLength <= 0) return route[segment];
            return route[segment].lerp(route[segment + 1], (distance - cumulative[segment]) / segmentLength);
        }

        private int segmentAt(double distance) {
            if (route.length < 2) return 0;
            int segment = Mth.clamp(cachedSegment, 0, route.length - 2);
            while (segment > 0 && cumulative[segment] > distance) segment--;
            while (segment < route.length - 2 && cumulative[segment + 1] <= distance) segment++;
            cachedSegment = segment;
            return segment;
        }

        public float getPitch() {
            Vec3 dir = getWorldDirection();
            if (dir.equals(Vec3.ZERO) && previousPitch != -1) return previousPitch;
            float degrees = (float) Math.toDegrees(Math.atan2(-dir.y, Math.sqrt(dir.x * dir.x + dir.z * dir.z)));
            previousPitch = degrees;
            return degrees;
        }

        public void handleActionPoint(LivingEntity entity) {
            BlockPos actionPos = entity.getOnPos();
            if (!actionPoints.remove(actionPos)) return;
            Block block = entity.level().getBlockState(actionPos).getBlock();
            if (block instanceof ITubeActionPoint travelAction) {
                PacketDistributor.sendToServer(new ActionPointReachPacket(entity.getUUID(), actionPos));
            }
        }

        public Vec3 getCurrentDirection() {
            if (currentLogicalPos.equals(previousLogicalPos)) {
                return Vec3.ZERO;
            }
            return currentLogicalPos.subtract(previousLogicalPos).normalize();
        }

        /**
         * How much the entity actually moved this tick. The position is forced every frame, so this is only
         * what vanilla carries over once the path ends: with a plain direction the entity would leave the tube
         * at one block per tick, throwing away the speed it was travelling at.
         */
        public Vec3 getCurrentVelocity() {
            return getWorldDirection().scale(previousLogicalPos.distanceTo(currentLogicalPos));
        }

        public Vec3 getWorldDirection() {
            return Mods.SABLE.executeIfInstalled(() -> (dir) -> SableCompat.Client.transformToWorld(currentLogicalPos, dir).getSecond(), getCurrentDirection());
        }

        public Vec3 getRenderPosition(float partialTicks) {
            double renderDistance = Mth.lerp(Mth.clamp(partialTicks, 0f, 1f), previousTraveled, traveled);
            Vec3 logicalRender = pointAt(renderDistance);
            return Mods.SABLE.executeIfInstalled(() -> (pos) -> SableCompat.Client.transformToWorld(pos, true), logicalRender);
        }

        public BlockPos getLastBlockPos() {
            return BlockPos.containing(points.get(points.size() - 1));
        }
    }
}