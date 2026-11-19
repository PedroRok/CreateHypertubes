package com.pedrorok.hypertube.core.sound;

import com.pedrorok.hypertube.core.travel.client.ClientTravelPathMover;
import com.pedrorok.hypertube.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * @author Rok, Pedro Lucas nmm. Created on 04/06/2025
 * @project Create Hypertube
 */
public class TubeSoundManager {

    private static final Map<UUID, TubeAmbientSound> ambientSounds = new HashMap<>();

    @OnlyIn(Dist.CLIENT)
    public static void tickClientPlayerSounds() {
        TravelSound.tick();
    }

    @OnlyIn(Dist.CLIENT)
    public static void stopClientSounds() {
        TravelSound.stop();
        ambientSounds.values().forEach(TubeAmbientSound::stopSound);
        ambientSounds.clear();
    }

    @OnlyIn(Dist.CLIENT)
    public static TubeAmbientSound getAmbientSound(UUID uuid) {
        return ambientSounds.computeIfAbsent(uuid, k -> new TubeAmbientSound());
    }

    @OnlyIn(Dist.CLIENT)
    public static void removeAmbientSound(UUID uuid) {
        TubeAmbientSound sound = ambientSounds.remove(uuid);
        if (sound != null) {
            sound.stopSound();
        }
    }

    public static class TubeAmbientSound {
        private boolean isClientNear;

        private TubeSound travelSound;

        @OnlyIn(Dist.CLIENT)
        public void enableClientPlayerSound(Entity e, Vec3 normal, double distance, boolean isOpen) {
            if (e != Minecraft.getInstance().getCameraEntity() || distance > 32) {
                tickClientPlayerSounds();
                return;
            }
            isClientNear = true;


            float pitch = isOpen ? 1.5f : 0.5f;
            float maxVolume = Math.max(0, (float) (1.0 - (distance / 48)));

            if (travelSound == null || travelSound.isStopped()) {
                travelSound = new TubeSound(ModSounds.TRAVELING.get(), pitch);
                Minecraft.getInstance()
                        .getSoundManager()
                        .play(travelSound);
            }
            travelSound.updateLocation(normal);
            travelSound.approachPitch(pitch);
            travelSound.fadeIn(maxVolume);
        }

        @OnlyIn(Dist.CLIENT)
        public void tickClientPlayerSounds() {
            if (!isClientNear && travelSound != null)
                if (travelSound.isFaded())
                    travelSound.stopSound();
                else
                    travelSound.fadeOut();
            isClientNear = false;
        }

        @OnlyIn(Dist.CLIENT)
        public void stopSound() {
            if (travelSound != null) {
                travelSound.stopSound();
                travelSound = null;
            }
        }
    }

    @OnlyIn(Dist.CLIENT)
    private static class TravelSound {
        private static TubeSound travelSound;

        private static void tick() {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            ClientTravelPathMover.PathData path = player == null ? null : ClientTravelPathMover.getData(player.getId());
            if (path == null || player != mc.getCameraEntity()) {
                if (travelSound != null) {
                    travelSound.fadeOut();
                    if (travelSound.isFaded()) stop();
                }
                return;
            }

            float speed = Mth.clamp((float) path.getTravelSpeed(), 0.43f, 3f);
            boolean firstPerson = !mc.gameRenderer.getMainCamera().isDetached();
            float pitch = Mth.clamp((firstPerson ? 0.85f : 1.05f) + speed * 0.14f, 0.9f, 1.5f);
            float volume = Mth.clamp((firstPerson ? 0.48f : 0.34f) + speed * 0.14f, 0.35f, 0.85f);
            if (travelSound == null || travelSound.isStopped()) {
                travelSound = new TubeSound(ModSounds.TRAVELING.get(), pitch);
                mc.getSoundManager().play(travelSound);
            }
            travelSound.approachPitch(pitch);
            travelSound.fadeIn(volume);
        }

        private static void stop() {
            if (travelSound == null) return;
            travelSound.stopSound();
            travelSound = null;
        }
    }

    public static void playTubeSuctionSound(LivingEntity entity, Vec3 pos) {
        playTubeSuctionSound(entity, pos, 1, 0.8f);
    }

    public static void playTubeSuctionSound(LivingEntity entity, Vec3 pos, float baseVolume, float basePitch) {
        if (entity.level().isClientSide) return;
        RandomSource random = entity.level().random;
        float pitch = Mth.clamp(basePitch + random.nextFloat() * 0.2f, 0.65f, 1.8f);
        entity.level().playSound(null, pos.x, pos.y, pos.z, ModSounds.HYPERTUBE_SUCTION.get(),
                SoundSource.BLOCKS, baseVolume, pitch);
    }
}
