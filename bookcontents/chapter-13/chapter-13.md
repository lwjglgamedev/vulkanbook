# Chapter 13 - Sound with OpenAL

Until this moment we have been dealing with graphics, but another key aspect of every game is audio. In this chapter we will add sound
support.

You can find the complete source code for this chapter
[here](https://github.com/lwjglgamedev/vulkanbook/tree/master/booksamples/chapter-13).

## OpenAL

Audio capability is going to be addressed in this chapter with the help of [OpenAL](https://www.openal.org "OpenAL") (Open Audio Library).
OpenAL is the OpenGL counterpart for audio, it allows us to play sounds through an abstraction layer. That layer isolates us from the
underlying complexities of the audio subsystem. Besides that, it allows us to "render" sounds in a 3D scene, where sounds can be set up in
specific locations, attenuated with the distance and modified according to their velocity (simulating
[Doppler effect](https://en.wikipedia.org/wiki/Doppler_effect))

Before we start coding, we need to present the main elements involved when dealing with OpenAL, which are:

* Buffers.
* Sources.
* Listener.

Buffers store audio data, such as music or sound effects. They are similar to the textures in the OpenGL domain. OpenAL expects audio data
to be in PCM (Pulse-Coded Modulation) format (either in mono or in stereo), so we cannot just dump MP3 or OGG files without converting them
first to PCM.

The next elements are sources, which represent a location in a 3D space (a point) that emits sound. A source is associated with a buffer
(only one at a time) and can be defined by the following attributes:

* A position, the location of the source ($$x$$, $$y$$ and $$z$$ coordinates). By the way, OpenAL uses a right-handed Cartesian coordinate
system, like OpenGL, so you can assume (to simplify things) that your world coordinates are equivalent to the ones in the sound space
coordinate system.
* A velocity, which specifies how fast the source is moving. This is used to simulate the Doppler effect.
* A gain, which is used to modify the intensity of the sound (it’s like an amplifier factor).

A source has additional attributes which will be shown later when describing the source code.

And last, but not least, a listener, which is where the generated sounds are supposed to be heard. The listener represents where the
microphone is set in a 3D audio scene to receive the sounds. There is only one listener. Thus, it’s often said that audio rendering is done
from the listener’s perspective. A listener shares some of the attributes but has some additional ones, such as the orientation. The
orientation represents where the listener is facing.

So a 3D audio scene is composed of a set of sound sources which emit sound and a listener that receives them. The final perceived sound
will depend on the distance of the listener to the different sources, their relative speed and the selected propagation models. Sources can
share buffers and play the same data. The following figure depicts a sample 3D scene with the different element types involved.

![OpenAL concepts](rc13-openal_concepts.png)

## Implementation

In order to use OpenAL, the first thing is adding the Maven dependencies to the project's `pom.xml`. We need to add compile-time and runtime
dependencies.

```xml
...
<dependency>
   <groupId>org.lwjgl</groupId>
   <artifactId>lwjgl-openal</artifactId>
   <version>${lwjgl.version}</version>
</dependency>
...
<dependency>
   <groupId>org.lwjgl</groupId>
   <artifactId>lwjgl-openal</artifactId>
   <version>${lwjgl.version}</version>
   <classifier>${native.target}</classifier>
   <scope>runtime</scope>
</dependency>
...
```

So, let's start coding. We will create a new package under the name `org.vulkanb.eng.sound` that will host all the classes responsible for
handling audio. We will start with a class, named `SoundBuffer`, that will represent an OpenAL buffer. The definition of that class is
shown below.

```java
package org.vulkanb.eng.sound;

import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.*;

import java.nio.*;

import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.stb.STBVorbis.*;
import static org.lwjgl.system.MemoryUtil.NULL;

public class SoundBuffer {
    private final int bufferId;

    private final ShortBuffer pcm;

    public SoundBuffer(String filePath) {
        this.bufferId = alGenBuffers();
        try (STBVorbisInfo info = STBVorbisInfo.malloc()) {
            pcm = readVorbis(filePath, info);

            // Copy to buffer
            alBufferData(bufferId, info.channels() == 1 ? AL_FORMAT_MONO16 : AL_FORMAT_STEREO16, pcm, info.sample_rate());
        }
    }

    public void cleanup() {
        alDeleteBuffers(this.bufferId);
        if (pcm != null) {
            MemoryUtil.memFree(pcm);
        }
    }

    public int getBufferId() {
        return this.bufferId;
    }

    private ShortBuffer readVorbis(String filePath, STBVorbisInfo info) {
        try (var stack = MemoryStack.stackPush()) {
            IntBuffer error = stack.mallocInt(1);
            long decoder = stb_vorbis_open_filename(filePath, error, null);
            if (decoder == NULL) {
                throw new RuntimeException("Failed to open Ogg Vorbis file. Error: " + error.get(0));
            }

            stb_vorbis_get_info(decoder, info);

            int channels = info.channels();

            int lengthSamples = stb_vorbis_stream_length_in_samples(decoder);

            ShortBuffer result = MemoryUtil.memAllocShort(lengthSamples * channels);

            result.limit(stb_vorbis_get_samples_short_interleaved(decoder, channels, result) * channels);
            stb_vorbis_close(decoder);

            return result;
        }
    }
}
```

The constructor of the class expects a sound file path and creates a new buffer from it. The first thing that we do is create an OpenAL
buffer with the call to `alGenBuffers`. In the end our, sound buffer will be identified by an integer which is like a pointer to the data it
holds. Once the buffer has been created we dump the audio data in it. The constructor expects a file in OGG format, so we need to transform
it to PCM format. This is done in the `readVorbis` method. The `SoundBuffer` class also provides a `cleanup` method to free the resources
when we are done with it.

Let's continue by modeling an OpenAL source, which will be implemented by a class named `SoundSource`. The class is defined below.

```java
package org.vulkanb.eng.sound;

import org.joml2.Float3;

import static org.lwjgl.openal.AL10.*;

public class SoundSource {

    private final int sourceId;

    public SoundSource(boolean loop, boolean relative) {
        this.sourceId = alGenSources();
        alSourcei(sourceId, AL_LOOPING, loop ? AL_TRUE : AL_FALSE);
        alSourcei(sourceId, AL_SOURCE_RELATIVE, relative ? AL_TRUE : AL_FALSE);
    }

    public void cleanup() {
        stop();
        alDeleteSources(sourceId);
    }

    public boolean isPlaying() {
        return alGetSourcei(sourceId, AL_SOURCE_STATE) == AL_PLAYING;
    }

    public void pause() {
        alSourcePause(sourceId);
    }

    public void play() {
        alSourcePlay(sourceId);
    }

    public void setBuffer(int bufferId) {
        stop();
        alSourcei(sourceId, AL_BUFFER, bufferId);
    }

    public void setGain(float gain) {
        alSourcef(sourceId, AL_GAIN, gain);
    }

    public void setPosition(Float3 position) {
        alSource3f(sourceId, AL_POSITION, position.x(), position.y(), position.z());
    }

    public void stop() {
        alSourceStop(sourceId);
    }
}
```

The sound source class provides some methods to set up its position and gain, and control methods for playing, stopping, and pausing it.
Keep in mind that sound control actions are performed on a source (not on the buffer). Remember that several sources can share the same
buffer. As in the `SoundBuffer` class, a `SoundSource` is identified by an identifier, which is used in each operation. This class also
provides a `cleanup` method to free the reserved resources. But let’s examine the constructor. The first thing that we do is to create the
source with the `alGenSources` call. Then, we set up some interesting properties using the constructor parameters.

The first parameter, `loop`, indicates if the sound to be played should be in loop mode or not. By default, when a play action is invoked
over a source the playing stops when the audio data is consumed. This is fine for some sounds, but some others, like background music, need
to be played over and over again. Instead of manually controlling when the audio has stopped and relaunching the play process, we simply
set the looping property to true: "`alSourcei(sourceId, AL_LOOPING, AL_TRUE);`".

The other parameter, `relative`, controls if the position of the source is relative to the listener or not. In this case, when we set the
position for a source, we are basically defining the distance (with a vector) to the listener, not the position in the OpenAL 3D scene, not
the world position. This is activated by the "`alSourcei(sourceId, AL_SOURCE_RELATIVE, AL_TRUE);"` call. But what can we use this for? This
property is interesting, for instance, for background sounds that shouldn't be affected (attenuated) by the distance to the listener.
Think, for instance, of background music or sound effects related to player controls. If we set these sources as relative, and set their
position to `(0, 0, 0)`, they will not be attenuated.

Now it’s the listener’s turn, which, surprise, is modeled by a class named `SoundListener`. Here’s the definition for that class.

```java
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
```

A difference you will notice from the previous classes is that there’s no need to create a listener. There will always be one listener, so
no need to create one, it’s already there for us. Thus, in the constructor we simply set its initial position. For the same reason
there’s no need for a `cleanup` method. The class has methods also for setting listener position and speed, plus a method for changing the
listener orientation. Let’s review what orientation is all about. Listener orientation is defined by two vectors, an "at" vector and an
"up" one, which are shown in the next figure.

![Listener at and up vectors](rc13-listener_at_up.png)

The "at" vector points where the listener is facing, and by default its coordinates are $$(0, 0, -1)$$. The "up" vector determines
which direction is up for the listener, and by default it points to $$(0, 1, 0)$$. So the three components of each of those two vectors are
what are set in the `alListenerfv` method call. This method is used to transfer a set of floats (a variable number of floats) to a
property, in this case, the orientation.

Before continuing, it's necessary to stress some concepts in relation to source and listener velocities. The relative speed between sources
and the listener will cause OpenAL to simulate the Doppler effect. In case you do not know, the Doppler effect is what causes a moving
object that is getting closer to you to seem to emit at a higher frequency than when it is moving away. The thing is that simply setting a
source or listener velocity will not make OpenAL update their positions for you. It will use the relative velocity to calculate the Doppler
effect, but the positions won’t be modified. So, if you want to simulate a moving source or listener, you must take care of updating their
positions in the game loop.

Now that we have modeled the key elements, we can set them up to work; we need to initialize the OpenAL library, so we will create a new
class named `SoundManager` that will handle this and starts like this:

```java
package org.vulkanb.eng.sound;

import org.joml2.*;
import org.lwjgl.openal.*;
import org.tinylog.Logger;
import org.vulkanb.eng.scene.Camera;

import java.nio.*;
import java.util.*;

import static org.lwjgl.openal.AL10.alDistanceModel;
import static org.lwjgl.openal.ALC10.*;
import static org.lwjgl.system.MemoryUtil.NULL;

public class SoundManager {

    private final long context;
    private final long device;
    private final Map<String, SoundBuffer> soundBufferMap;
    private final Map<String, SoundSource> soundSourceMap;
    private SoundListener listener;

    public SoundManager() {
        soundBufferMap = new HashMap<>();
        soundSourceMap = new HashMap<>();

        device = alcOpenDevice((ByteBuffer) null);
        if (device == NULL) {
            throw new IllegalStateException("Failed to open the default OpenAL device.");
        }
        ALCCapabilities deviceCaps = ALC.createCapabilities(device);
        this.context = alcCreateContext(device, (IntBuffer) null);
        if (context == NULL) {
            throw new IllegalStateException("Failed to create OpenAL context.");
        }
        alcMakeContextCurrent(context);
        AL.createCapabilities(deviceCaps);
    }
    ...
}
```

This class holds references to the `SoundBuffer` and `SoundSource` instances to track and later clean them up properly. `SoundBuffer`s and
`SoundSource`s are stored in a `Map` so they can be retrieved by an identifier. Although a `SoundSource` will always be bound to only a
single `SoundBuffer`, we do not need to create a sound source for each possible sound. In fact, we can have a few sound sources depending
on their characteristics, for example whether they are relative or not, or their position, and change the buffer which they are bound to
dynamically. The constructor initializes the OpenAL subsystem:

* Opens the default device.
* Creates the capabilities for that device.
* Creates a sound context, like the OpenGL one, and sets it as the current one.

The `SoundManager` class defines methods to add sound sources and buffers and a `cleanup` method to free all the resources:

```java
public class SoundManager {
    ...
    public void addSoundBuffer(String name, SoundBuffer soundBuffer) {
        if (soundBufferMap.putIfAbsent(name, soundBuffer) != null) {
            throw new IllegalArgumentException("Duplicate sound buffer: " + name);
        }
    }

    public void addSoundSource(String name, SoundSource soundSource) {
        SoundSource previous = soundSourceMap.put(name, soundSource);
        if (previous != null && previous != soundSource) {
            previous.cleanup();
        }
    }

    public void cleanup() {
        soundSourceMap.values().forEach(SoundSource::cleanup);
        soundSourceMap.clear();
        soundBufferMap.values().forEach(SoundBuffer::cleanup);
        soundBufferMap.clear();
        if (context != NULL) {
            alcMakeContextCurrent(NULL);
            alcDestroyContext(context);
        }
        if (device != NULL) {
            alcCloseDevice(device);
        }
    }

    public SoundSource getSoundSource(String name) {
        return this.soundSourceMap.get(name);
    }

    public void pause(String sourceId) {
        SoundSource soundSource = soundSourceMap.get(sourceId);
        if (soundSource == null) {
            Logger.warn("Unknown source [{}]", sourceId);
            return;
        }
        soundSource.pause();
    }

    public void play(String sourceId, String bufferId) {
        SoundSource soundSource = soundSourceMap.get(sourceId);
        if (soundSource == null) {
            Logger.warn("Unknown source [{}]", sourceId);
            return;
        }
        SoundBuffer soundBuffer = soundBufferMap.get(bufferId);
        if (soundBuffer == null) {
            Logger.warn("Unknown buffer [{}]", bufferId);
            return;
        }
        soundSource.setBuffer(soundBuffer.getBufferId());
        soundSource.play();
    }

    public void playSoundSource(String name) {
        SoundSource soundSource = this.soundSourceMap.get(name);
        if (soundSource != null && !soundSource.isPlaying()) {
            soundSource.play();
        }
    }

    public void removeSoundSource(String name) {
        SoundSource source = soundSourceMap.remove(name);
        if (source != null) {
            source.cleanup();
        }
    }

    public void setAttenuationModel(int model) {
        alDistanceModel(model);
    }

    public void setListener(SoundListener listener) {
        this.listener = listener;
    }

    public void stop(String sourceId) {
        SoundSource soundSource = soundSourceMap.get(sourceId);
        if (soundSource == null) {
            Logger.warn("Unknown source [{}]", sourceId);
            return;
        }
        soundSource.stop();
    }
    ...
}
```
The `SoundManager` class also has a method to update the listener position and orientation given a camera position. In our case, the
listener will be placed wherever the camera is. So, given camera position and rotation information, how do we calculate the "at" and "up"
vectors? The answer is by using the view matrix associated with the camera. We need to transform the "at" `(0, 0, -1)` and "up" `(0, 1, 0)`
vectors taking into consideration camera rotation. Let `viewMatrix` be the view matrix associated with the camera. The code to accomplish
that is:

```java
public class SoundManager {
    ...
    public void updateListenerPosition(Camera camera) {
        Float4x4 viewMatrix = camera.getViewMatrix();
        listener.setPosition(camera.getPosition());
        Float3 at = viewMatrix.positiveZ().negate();
        Float3 up = viewMatrix.positiveY();
        listener.setOrientation(at, up);
    }
    ...
}
```

The code above is equivalent to the explanation described previously; it’s just a more efficient approach. It uses a faster
method, available in the [JOML](https://github.com/JOML-CI/JOML) library, that does not need to calculate the full inverse matrix but
achieves the same results. This method was provided by the [JOML author](https://github.com/httpdigest) in an LWJGL forum, so you can check
more details [there](http://forum.lwjgl.org/index.php?topic=6080.0).

We will store a reference to the `SoundManager` class in the `EngCtx` class:

```java
package org.vulkanb.eng;

import org.vulkanb.eng.scene.Scene;
import org.vulkanb.eng.sound.SoundManager;
import org.vulkanb.eng.wnd.Window;

public record EngCtx(Window window, Scene scene, SoundManager soundManager) {

    public void cleanup() {
        window.cleanup();
        soundManager.cleanup();
    }
}
```

Therefore, we need to update the `Engine` class to instantiate the `SoundManager` class while creating the `EngCtx` one:

```java
public class Engine {
    ...
    public Engine(String windowTitle, IGameLogic appLogic) {
        ...
        engCtx = new EngCtx(window, new Scene(window), new SoundManager());
        ...
    }
    ...
}
```

And that’s all. We have all the infrastructure we need in order to play sounds. We just need to use it in the `Main` class where we set up a
background sound and a specific sound which is played every five seconds, attenuated according to its distance from the listener:

```java
package org.vulkanb;

import org.joml2.*;
import org.lwjgl.openal.AL11;
import org.tinylog.Logger;
import org.vulkanb.eng.*;
import org.vulkanb.eng.model.*;
import org.vulkanb.eng.scene.*;
import org.vulkanb.eng.sound.*;
import org.vulkanb.eng.wnd.*;

import java.lang.Math;
import java.util.*;

import static org.lwjgl.glfw.GLFW.*;

public class Main implements IGameLogic {

    private static final float MOUSE_SENSITIVITY = 0.1f;
    private static final float MOVEMENT_SPEED = 0.01f;
    private static final String SOUND_BUFFER_MUSIC = "music-sound-buffer";
    private static final String SOUND_BUFFER_PLAYER = "player-sound-buffer";
    private static final String SOUND_SOURCE_MUSIC = "music-sound-source";
    private static final String SOUND_SOURCE_PLAYER = "player-sound-source";

    private long soundTimer = 0;

    public static void main(String[] args) {
        Logger.info("Starting application");
        var engine = new Engine("Vulkan Book", new Main());
        Logger.info("Started application");
        engine.run();
    }

    @Override
    public void cleanup() {
        // To be implemented
    }

    @Override
    public InitData init(EngCtx engCtx) {
        Scene scene = engCtx.scene();
        List<ModelData> models = new ArrayList<>();

        ModelData sponzaModel = ModelLoader.loadModel("resources/models/sponza/Sponza.json");
        models.add(sponzaModel);
        Entity sponzaEntity = new Entity("SponzaEntity", sponzaModel.id(), new Float3(0.0f, 0.0f, 0.0f));
        scene.addEntity(sponzaEntity);

        List<MaterialData> materials = new ArrayList<>(ModelLoader.loadMaterials("resources/models/sponza/Sponza_mat.json"));

        Camera camera = scene.getCamera();
        camera.setPosition(0.0f, 5.0f, 0.0f);
        camera.setRotation((float) Math.toRadians(20.0f), (float) Math.toRadians(90.f));

        initSounds(engCtx);

        return new InitData(models, materials, null);
    }

    private void initSounds(EngCtx engCtx) {
        SoundManager soundMgr = engCtx.soundManager();
        Camera camera = engCtx.scene().getCamera();
        soundMgr.setAttenuationModel(AL11.AL_EXPONENT_DISTANCE);
        soundMgr.setListener(new SoundListener(camera.getPosition()));

        SoundBuffer buffer = new SoundBuffer("resources/sounds/creak1.ogg");
        soundMgr.addSoundBuffer(SOUND_BUFFER_PLAYER, buffer);
        SoundSource playerSoundSource = new SoundSource(false, false);
        playerSoundSource.setPosition(new Float3(0.0f, 0.0f, 0.0f));
        playerSoundSource.setBuffer(buffer.getBufferId());
        soundMgr.addSoundSource(SOUND_SOURCE_PLAYER, playerSoundSource);

        buffer = new SoundBuffer("resources/sounds/woo_scary.ogg");
        soundMgr.addSoundBuffer(SOUND_BUFFER_MUSIC, buffer);
        SoundSource source = new SoundSource(true, true);
        source.setBuffer(buffer.getBufferId());
        soundMgr.addSoundSource(SOUND_SOURCE_MUSIC, source);
        source.play();
    }

    @Override
    public void input(EngCtx engCtx, long diffTimeMillis) {
        Scene scene = engCtx.scene();
        Window window = engCtx.window();

        KeyboardInput ki = window.getKeyboardInput();
        float move = diffTimeMillis * MOVEMENT_SPEED;
        Camera camera = scene.getCamera();
        if (ki.keyPressed(GLFW_KEY_W)) {
            camera.moveForward(move);
        } else if (ki.keyPressed(GLFW_KEY_S)) {
            camera.moveBackwards(move);
        }
        if (ki.keyPressed(GLFW_KEY_A)) {
            camera.moveLeft(move);
        } else if (ki.keyPressed(GLFW_KEY_D)) {
            camera.moveRight(move);
        }
        if (ki.keyPressed(GLFW_KEY_UP)) {
            camera.moveUp(move);
        } else if (ki.keyPressed(GLFW_KEY_DOWN)) {
            camera.moveDown(move);
        }

        MouseInput mi = window.getMouseInput();
        if (mi.isRightButtonPressed()) {
            Float2 deltaPos = mi.getDeltaPos();
            camera.addRotation((float) Math.toRadians(-deltaPos.y() * MOUSE_SENSITIVITY),
                    (float) Math.toRadians(-deltaPos.x() * MOUSE_SENSITIVITY));
        }

        engCtx.soundManager().updateListenerPosition(camera);
    }

    @Override
    public void update(EngCtx engCtx, long diffTimeMillis) {
        soundTimer += diffTimeMillis;
        if (soundTimer > 5000) {
            engCtx.soundManager().play(SOUND_SOURCE_PLAYER, SOUND_BUFFER_PLAYER);
            soundTimer -= 5000;
        }
    }
}
```

A final note. OpenAL also allows you to change the attenuation model by callinm the `alDistanceModel` method and passing the model you want
(`AL11.AL_EXPONENT_DISTANCE`, `AL11.AL_EXPONENT_DISTANCE_CLAMP`, etc.). You can play with them and check the results.

[Next chapter](../chapter-14/chapter-14.md)