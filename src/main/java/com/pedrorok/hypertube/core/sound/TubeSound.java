package com.pedrorok.hypertube.core.sound;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public class TubeSound extends AbstractTickableSoundInstance {

    public TubeSound(SoundEvent soundEvent, float pitch) {
        super(soundEvent, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.pitch = pitch;
        volume = 0.01f;
        looping = true;
        delay = 0;
        relative = true;
    }

    @Override
    public void tick() {
    }

    public void fadeIn(float maxVolume) {
        volume = Mth.approach(volume, maxVolume, 0.05f);
    }

    public void fadeOut() {
        volume = Math.max(0, volume - 0.05f);
    }

    public boolean isFaded() {
        return volume == 0;
    }

    public void approachPitch(float targetPitch) {
        pitch = Mth.lerp(0.25f, pitch, targetPitch);
    }

    public void stopSound() {
        stop();
    }

    public void updateLocation(Vec3 pos) {
        x = pos.x;
        y = pos.y;
        z = pos.z;
    }

    @Override
    public boolean isRelative() {
        return true;
    }
}