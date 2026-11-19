package com.pedrorok.hypertube.mixin.core;

import com.pedrorok.hypertube.config.ClientConfig;
import com.pedrorok.hypertube.core.camera.CameraSmoothing;
import com.pedrorok.hypertube.core.camera.DetachedCameraController;
import com.pedrorok.hypertube.core.camera.DetachedPlayerDirController;
import com.pedrorok.hypertube.core.travel.TravelManager;
import com.pedrorok.hypertube.core.travel.client.ClientTravelPathMover;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * @author Rok, Pedro Lucas nmm. Created on 22/04/2025
 * @project Create Hypertube
 */
@SuppressWarnings("ALL")
@Mixin(Camera.class)
public abstract class CameraMixin {

    @Shadow
    private boolean detached;

    @Unique
    private long createHypertube$lastTickTime;

    @Inject(method = "setup", at = @At("TAIL"))
    private void createHypertube$onSetup(BlockGetter level, Entity renderViewEntity, boolean thirdPerson,
                                         boolean flipped, float partialTick, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        DetachedCameraController ctrl = DetachedCameraController.get();
        if (player == null || renderViewEntity != player || !player.isAlive() || player.isSpectator()
                || (!thirdPerson && ClientConfig.get().ALLOW_FPV_INSIDE_TUBE.get())) {
            if (ctrl.isDetached()) ctrl.reset();
            return;
        }

        boolean inTube = TravelManager.hasHyperTubeData(player);
        if (!ctrl.isDetached()) {
            if (!inTube) return;
            ctrl.startCamera(player);
            createHypertube$lastTickTime = System.nanoTime();
        }

        long now = System.nanoTime();
        float deltaSeconds = (now - createHypertube$lastTickTime) / 1_000_000_000f;
        createHypertube$lastTickTime = now;
        ctrl.tickTransition(inTube, deltaSeconds);
        if (!inTube && ctrl.getTransition() == 0f) {
            ctrl.reset();
            return;
        }
        float blend = ctrl.getEasedTransition();
        if (blend == 0f) return;

        createHypertube$doTick(player);
        ctrl.tickCamera(player, deltaSeconds);

        Camera camera = (Camera) (Object) this;
        CameraAccessorMixin access = (CameraAccessorMixin) camera;
        Vec3 basePosition = camera.getPosition();
        float baseYaw = camera.getYRot();
        float basePitch = camera.getXRot();
        float orbitYaw = ctrl.getYaw() + (flipped ? 180f : 0f);
        float orbitPitch = flipped ? -ctrl.getPitch() : ctrl.getPitch();

        this.detached = true;
        access.callSetRotation(orbitYaw, orbitPitch);
        if (createHypertube$usesPathPosition(player)) {
            access.callSetPosition(player.getX(), player.getY(), player.getZ());
        } else {
            access.callSetPosition(
                    Mth.lerp(partialTick, player.xo, player.getX()),
                    Mth.lerp(partialTick, player.yo, player.getY()),
                    Mth.lerp(partialTick, player.zo, player.getZ()));
        }
        double zoom = access.callGetMaxZoom(4.0D);
        access.callMove(-zoom, 0f, 0f);

        Vec3 position = basePosition.lerp(camera.getPosition(), blend);
        access.callSetPosition(position.x, position.y, position.z);
        access.callSetRotation(
                Mth.rotLerp(blend, baseYaw, orbitYaw), Mth.lerp(blend, basePitch, orbitPitch));
    }

    @Redirect(method = "setup", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setPosition(DDD)V"))
    private void createHypertube$useRenderedPosition(Camera camera, double x, double y, double z,
                                                     BlockGetter level, Entity renderViewEntity,
                                                     boolean thirdPerson, boolean flipped, float partialTick) {
        Player player = Minecraft.getInstance().player;
        if (player != null && renderViewEntity == player && createHypertube$usesPathPosition(player)) {
            // The mover already interpolated the entity for this frame; retain the vanilla eye-height offset.
            double interpolatedY = Mth.lerp((double) partialTick, player.yo, player.getY());
            x = player.getX();
            y += player.getY() - interpolatedY;
            z = player.getZ();
        }
        ((CameraAccessorMixin) camera).callSetPosition(x, y, z);
    }

    @Unique
    private static boolean createHypertube$usesPathPosition(Player player) {
        return player.isAlive() && !player.isSpectator()
                && ClientTravelPathMover.getData(player.getId()) != null;
    }

    @Unique
    private void createHypertube$doTick(Player player) {
        if (!(player.getXRot() > 85) && !(player.getXRot() < -85)) {
            DetachedCameraController.get().setCheckDirection(null);
            DetachedCameraController.get().setCameraHorizontalCompensation(0);
            return;
        }
        BlockPos playerBlockPos = player.blockPosition();
        BlockPos relative = playerBlockPos.relative(Direction.EAST);
        boolean air = Minecraft.getInstance().level.getBlockState(relative).isAir();

        if (!air) {
            BlockPos relativeBlock = playerBlockPos.relative(Direction.WEST);
            boolean relativeAir = Minecraft.getInstance().level.getBlockState(relativeBlock).isAir();
            if (relativeAir) {
                DetachedCameraController.get().setCameraHorizontalCompensation(180);
                return;
            }
            relativeBlock = playerBlockPos.relative(Direction.NORTH);
            relativeAir = Minecraft.getInstance().level.getBlockState(relativeBlock).isAir();
            if (relativeAir) {
                DetachedCameraController.get().setCameraHorizontalCompensation(-90);
                return;
            }
            relativeBlock = playerBlockPos.relative(Direction.SOUTH);
            relativeAir = Minecraft.getInstance().level.getBlockState(relativeBlock).isAir();
            if (!relativeAir) return;
            DetachedCameraController.get().setCameraHorizontalCompensation(90);
            return;
        }
        DetachedCameraController.get().setCameraHorizontalCompensation(0);
        DetachedCameraController.get().setCheckDirection(null);
    }
}
