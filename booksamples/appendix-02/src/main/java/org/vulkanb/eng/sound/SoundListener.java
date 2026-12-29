package org.vulkanb.eng.sound;

import org.joml2.Float3;
import org.lwjgl.system.MemoryStack;


import static org.lwjgl.openal.AL10.*;

public class SoundListener {

    public SoundListener(Float3 position) {
        alListener3f(AL_POSITION, position.x(), position.y(), position.z());
        alListener3f(AL_VELOCITY, 0, 0, 0);
    }

    public void setOrientation(Float3 at, Float3 up) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            alListenerfv(AL_ORIENTATION, stack.floats(
                    at.x(), at.y(), at.z(),
                    up.x(), up.y(), up.z()));
        }
    }

    public void setPosition(Float3 position) {
        alListener3f(AL_POSITION, position.x(), position.y(), position.z());
    }

    public void setSpeed(Float3 speed) {
        alListener3f(AL_VELOCITY, speed.x(), speed.y(), speed.z());
    }
}