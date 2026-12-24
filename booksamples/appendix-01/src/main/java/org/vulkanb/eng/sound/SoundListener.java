package org.vulkanb.eng.sound;

import org.joml2.Float3;

import java.nio.FloatBuffer;

import static org.lwjgl.openal.AL10.*;

public class SoundListener {

    public SoundListener(Float3 position) {
        alListener3f(AL_POSITION, position.x(), position.y(), position.z());
        alListener3f(AL_VELOCITY, 0, 0, 0);
    }

    public void setOrientation(Float3 at, Float3 up) {
        float[] data = new float[6];
        data[0] = at.x();
        data[1] = at.y();
        data[2] = at.z();
        data[3] = up.x();
        data[4] = up.y();
        data[5] = up.z();
        alListenerfv(AL_ORIENTATION, FloatBuffer.wrap(data));
    }

    public void setPosition(Float3 position) {
        alListener3f(AL_POSITION, position.x(), position.y(), position.z());
    }

    public void setSpeed(Float3 speed) {
        alListener3f(AL_VELOCITY, speed.x(), speed.y(), speed.z());
    }
}