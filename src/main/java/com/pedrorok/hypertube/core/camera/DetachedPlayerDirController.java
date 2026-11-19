package com.pedrorok.hypertube.core.camera;

import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * @author Rok, Pedro Lucas nmm. Created on 27/06/2025
 * @project Create Hypertube
 */
@Getter
@OnlyIn(Dist.CLIENT)
public class DetachedPlayerDirController {

    private static DetachedPlayerDirController INSTANCE;

    public static DetachedPlayerDirController get() {
        if (INSTANCE == null) {
            INSTANCE = new DetachedPlayerDirController();
        }
        return INSTANCE;
    }

    private float yaw = 0;
    private float pitch = 0;

    private float targetYaw = 0;
    private float targetPitch = 0;

    private static final double SMOOTHING_ROTATION = 0.9;

    @Setter
    private boolean detached = false;


    private boolean nearVertical;

    public void followDirection(LocalPlayer player, Vec3 direction) {
        if (!detached) {
            yaw = targetYaw = player.getYRot();
            pitch = targetPitch = player.getXRot();
            nearVertical = false;
            detached = true;
        }
        if (direction.lengthSqr() < 1.0e-8) return;

        double horizontalLength = Math.hypot(direction.x, direction.z);
        targetPitch = (float) Math.toDegrees(Math.atan2(-direction.y, horizontalLength));
        nearVertical = Math.abs(targetPitch) >= (nearVertical ? 82f : 85f);
        if (!nearVertical) {
            targetYaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        }
    }

    public void tickPlayerDirection(float deltaSeconds) {
        if (!detached) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        float smoothing = CameraSmoothing.factor(SMOOTHING_ROTATION, deltaSeconds);
        this.yaw = Mth.rotLerp(smoothing, this.yaw, this.targetYaw);
        this.pitch = Mth.lerp(smoothing, this.pitch, this.targetPitch);
        player.setYRot(this.yaw);
        player.setXRot(this.pitch);
    }

    public static void tickPlayer(float deltaSeconds) {
        get().tickPlayerDirection(deltaSeconds);
    }


    public Vec3 getDirection() {
        return new Vec3(
                -Mth.sin((float) Math.toRadians(yaw)) * Mth.cos((float) Math.toRadians(pitch)),
                -Mth.sin((float) Math.toRadians(pitch)),
                Mth.cos((float) Math.toRadians(yaw)) * Mth.cos((float) Math.toRadians(pitch))
        );
    }
}