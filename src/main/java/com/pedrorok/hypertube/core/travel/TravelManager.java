package com.pedrorok.hypertube.core.travel;

import com.mojang.datafixers.util.Pair;
import com.pedrorok.hypertube.HypertubeMod;
import com.pedrorok.hypertube.blocks.HyperEntranceBlock;
import com.pedrorok.hypertube.blocks.HyperJunctionBlock;
import com.pedrorok.hypertube.core.compat.Mods;
import com.pedrorok.hypertube.core.compat.sable.SableCompat;
import com.pedrorok.hypertube.core.data.MoveDirection;
import com.pedrorok.hypertube.core.sound.TubeSoundManager;
import com.pedrorok.hypertube.events.PlayerSyncEvents;
import com.pedrorok.hypertube.network.packets.MovePathPacket;
import com.pedrorok.hypertube.network.packets.SyncPersistentDataPacket;
import com.pedrorok.hypertube.utils.JunctionDirectionUtils;
import com.pedrorok.hypertube.utils.MessageUtils;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Tuple;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Objects;
import java.util.UUID;

import static com.pedrorok.hypertube.core.travel.TravelConstants.*;

/**
 * @author Rok, Pedro Lucas nmm. Created on 22/04/2025
 * @project Create Hypertube
 */
public class TravelManager {

    private static final ResourceLocation RAGDOLL_SEAT =
            ResourceLocation.fromNamespaceAndPath("sable_player_ragdoll", "ragdoll_seat");

    private static final Object2ObjectArrayMap<UUID, TravelPathMover> travelDataMap = new Object2ObjectArrayMap<>();

    @SuppressWarnings("D")
    public static boolean tryStartTravel(LivingEntity entity, BlockEntity blockEntity, Direction facingDirection, float speed) {
        if (blockEntity == null || isRidingRagdoll(entity)) return false;
        if (blockEntity.getLevel() != null && !Objects.equals(blockEntity.getLevel().dimension(), entity.level().dimension())) return false;
        BlockState state = blockEntity.getBlockState();
        BlockPos pos = blockEntity.getBlockPos();
        boolean isJunction = state.getBlock() instanceof HyperJunctionBlock;

        CompoundTag entityPersistentData = entity.getPersistentData();
        if (entityPersistentData.getBoolean(TRAVEL_TAG) && !isJunction) return false;

        boolean isPlayer = entity instanceof ServerPlayer;
        ServerPlayer player = isPlayer ? (ServerPlayer) entity : null;

        if (isPlayer && player.gameMode.getGameModeForPlayer().equals(GameType.SPECTATOR)) return false;

        long lastTravelTime = entityPersistentData.getLong(LAST_TRAVEL_TIME);

        if (entityPersistentData.contains(LAST_TRAVEL_BLOCKPOS) && !isJunction) {
            BlockPos lastTravelPos = BlockPos.of(entityPersistentData.getLong(LAST_TRAVEL_BLOCKPOS));
            if (lastTravelPos.equals(pos)
                    && lastTravelTime > System.currentTimeMillis()) {
                return false;
            }
        }

        if (lastTravelTime - DEFAULT_AFTER_TUBE_CAMERA > System.currentTimeMillis() && !isJunction) {
            speed += entityPersistentData.getFloat(LAST_TRAVEL_SPEED);
        }

        TravelPathData travelPathData = new TravelPathData(facingDirection, entity.level(), pos);

        if (travelPathData.getTravelPoints().size() < 3) {
            if (!isPlayer) return false;
            MessageUtils.sendActionMessage(player, Component.translatable("hypertube.travel.too_short").withColor(0xff0000), true);
            return false;
        }
        entityPersistentData.putBoolean(TRAVEL_TAG, true);

        float finalSpeed = (speed * TravelConstants.DEFAULT_SPEED_MULTIPLIER);

        TravelPathMover pathMover = new TravelPathMover(
                blockEntity,
                travelPathData,
                entity,
                finalSpeed,
                TravelManager::finishTravel);
        travelDataMap.put(entity.getUUID(), pathMover);

        MovePathPacket movePathPacket = new MovePathPacket(entity.getId(),
                travelPathData.getTravelPoints(),
                travelPathData.getActionPoints(),
                finalSpeed,
                travelPathData.isFinishWithJunction(),
                travelPathData.getJunctionDirection());
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, movePathPacket);
        Vec3 center = pos.getCenter();
        Mods.SABLE.executeIfInstalled(() -> () -> SableCompat.stickToSubLevel(entity, center));

        syncPersistentData(entity);

        HypertubeMod.LOGGER.debug("Travel started: {} to {} and speed {}", entity.getName().getString(), pos, pathMover.getTravelSpeed());
        return true;
    }

    public static void entityTick(LivingEntity entity) {
        if (hasHyperTubeData(entity) && isRidingRagdoll(entity)) {
            if (!entity.level().isClientSide) finishTravel(EndTravelData.forced(entity));
            return;
        }
        handleCommon(entity);
        if (!entity.level().isClientSide) handleServer(entity);
    }

    private static void handleCommon(LivingEntity entity) {
        if (hasHyperTubeData(entity)) {
            entity.refreshDimensions();
        }
    }

    public static void finishTravel(ServerPlayer player) {
        if (!travelDataMap.containsKey(player.getUUID())) return;
        finishTravel(EndTravelData.forced(player));
    }

    public static void cancelTravel(LivingEntity entity) {
        if (entity.level().isClientSide) return;
        boolean removed = travelDataMap.remove(entity.getUUID()) != null;
        boolean hadTag = hasHyperTubeData(entity);
        if (!removed && !hadTag) return;
        entity.getPersistentData().putBoolean(TRAVEL_TAG, false);
        cleanupInterruptedTravel(entity, "dimension change");
    }

    private static void cleanupInterruptedTravel(LivingEntity entity, String reason) {
        Mods.SABLE.executeIfInstalled(() -> () -> SableCompat.stickToSubLevel(entity, null));
        entity.refreshDimensions();
        syncPersistentData(entity);
        HypertubeMod.LOGGER.debug("Travel interrupted by {}: {}", reason, entity.getName().getString());
    }

    private static void finishTravel(EndTravelData data) {
        final boolean forced = data.isForced();
        final LivingEntity entity = data.entity();
        final Level level = entity.level();
        if (level.isClientSide) return;
        TravelPathMover pathMover = travelDataMap.remove(entity.getUUID());
        entity.getPersistentData().putBoolean(TRAVEL_TAG, false);
        if (isRidingRagdoll(entity)) {
            cleanupInterruptedTravel(entity, "ragdoll mount");
            return;
        }
        if (pathMover == null) return;
        if (!Objects.equals(level.dimension(), pathMover.getOriginDimension())) {
            cleanupInterruptedTravel(entity, "dimension change");
            return;
        }
        entity.getPersistentData().putLong(LAST_TRAVEL_TIME, System.currentTimeMillis() + DEFAULT_TRAVEL_TIME);
        entity.getPersistentData().putLong(LAST_TRAVEL_BLOCKPOS, pathMover.getLastPos().asLong());
        float finalSpeed = pathMover.getTravelSpeed();
        entity.getPersistentData().putFloat(LAST_TRAVEL_SPEED, finalSpeed);
        entity.getPersistentData().putBoolean(IMMUNITY_TAG, true);

        syncPersistentData(entity);

        if (data.isJunctionEnd() && !data.isForced()) {
            BlockEntity blockState = level.getBlockEntity(pathMover.getLastPos());
            if (!tryStartTravel(entity, blockState, data.direction(), pathMover.getTravelSpeed())) {
                entity.refreshDimensions();
                return;
            }
            TubeSoundManager.playTubeSuctionSound(entity, pathMover.getLastPos().getCenter(), 0.5f, 1.2f);
            return;
        }

        Vec3 lastDir = pathMover.getLastDir();
        Vec3 lastBlockPos = pathMover.getLastPos().getCenter();
        BlockState blockState = level.getBlockState(BlockPos.containing(lastBlockPos));
        if (blockState.getBlock() instanceof HyperEntranceBlock) {
            lastBlockPos = pathMover.getLastPos().relative(blockState.getValue(HyperEntranceBlock.FACING).getOpposite()).getCenter();
        }


        if (forced) {
            float yaw = entity.getYRot();
            float pitch = entity.getXRot();
            float radYaw = (float) Math.toRadians(yaw);
            float radPitch = (float) Math.toRadians(pitch);
            Vec3 direction = new Vec3(-Math.sin(radYaw) * Math.cos(radPitch), -Math.sin(radPitch), Math.cos(radYaw) * Math.cos(radPitch));
            lastDir = direction.normalize();
            lastBlockPos = entity.position();
        }

        Pair<Vec3, Vec3> lastPosDir = Pair.of(lastBlockPos, lastDir);
        lastPosDir = Mods.SABLE.executeIfInstalled(() -> (posDir) -> SableCompat.transformToWorld(level, posDir.getFirst(), posDir.getSecond()), lastPosDir);
        lastBlockPos = lastPosDir.getFirst();
        lastDir = lastPosDir.getSecond();
        lastBlockPos = lastBlockPos.add(lastDir.scale(0.5));

        Mods.SABLE.executeIfInstalled(() -> () -> SableCompat.stickToSubLevel(entity, null));

        if (level instanceof ServerLevel) {
            entity.teleportTo((ServerLevel) level, lastBlockPos.x, lastBlockPos.y, lastBlockPos.z, RelativeMovement.ALL, entity.getYRot(), entity.getXRot());
        }
        entity.setDeltaMovement(lastDir.scale(Math.max(finalSpeed, 1f)));
        entity.hurtMarked = true;

        entity.refreshDimensions();

        TubeSoundManager.playTubeSuctionSound(entity, entity.position());

        if (!(entity instanceof Player player)) return;
        player.startFallFlying();
    }

    public static void changeDirection(MoveDirection direction, UUID entityUuid, Level level) {
        TravelPathMover travelPathMover = travelDataMap.get(entityUuid);
        if (travelPathMover == null) return;
        if (!Objects.equals(level.dimension(), travelPathMover.getOriginDimension())) return;

        Direction junctionDirection = travelPathMover.getJunctionDirection();
        if (junctionDirection == null) return;

        Tuple<Direction, MoveDirection> directionTuple = JunctionDirectionUtils.resolveValidDirectionTuple(direction, travelPathMover.getLastPos(), level, junctionDirection);
        if (directionTuple == null) return;
        travelPathMover.setChosenDirection(directionTuple.getA());
    }

    public static void finishTravel(UUID entityUuid) {
        TravelPathMover pathMover = travelDataMap.get(entityUuid);
        if (pathMover == null) return;
        pathMover.setClientFinish();
    }

    public static void actionPointReach(UUID entityUuid, BlockPos blockPos) {
        TravelPathMover pathMover = travelDataMap.get(entityUuid);
        if (pathMover == null) return;
        pathMover.handleActionPoint(blockPos);
    }

    private static void handleServer(LivingEntity entity) {
        if (!travelDataMap.containsKey(entity.getUUID())) {
            if (!entity.getPersistentData().getBoolean(TRAVEL_TAG)) return;
            entity.getPersistentData().putBoolean(TRAVEL_TAG, false);
            entity.refreshDimensions();
            syncPersistentData(entity);
            return;
        }
        TravelPathMover travelPathData = travelDataMap.get(entity.getUUID());
        if (!Objects.equals(entity.level().dimension(), travelPathData.getOriginDimension())) {
            cancelTravel(entity);
            return;
        }
        entity.resetFallDistance();
        travelPathData.tickEntity(entity);
    }

    public static boolean isRidingRagdoll(Entity entity) {
        Entity vehicle = entity.getVehicle();
        return vehicle != null && RAGDOLL_SEAT.equals(EntityType.getKey(vehicle.getType()));
    }

    public static boolean hasHyperTubeData(Entity entity) {
        return entity.getPersistentData().getBoolean(TRAVEL_TAG);
    }


    private static void syncPersistentData(LivingEntity entity) {
        PlayerSyncEvents.syncPlayerStateToAll(entity, true);
        if (entity instanceof ServerPlayer player)
            PacketDistributor.sendToPlayer(player, SyncPersistentDataPacket.create(entity));
    }
}