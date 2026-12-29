# Chapter 01 - Setting Up The Basics

In this chapter, we will set up all the base code required to define a basic rendering loop.
This game loop will have these responsibilities: constantly render new frames; get user inputs; and update the game or application state.
The code presented here is not directly related to Vulkan, but rather the starting point before we dive right in.
You will see something similar in any other application regardless of the specific API they use
(this is the reason why we will mainly use large chunks of code here, without explaining step by step every detail).

## Requirements

The base requirements to run the samples of this book are:

- [Java version 25](https://jdk.java.net/25/) or higher.
- Maven 3.9 or higher to build the samples.
  To build the samples with Maven, just execute `mvn clean package`, will create a jar file, under the target folder, and will also copy the
  required folders with the dependencies and the resources. You can execute them from the command line just by using
  `java -jar <name_of_the_sample.jar>`.
- Using an IDE is optional.
  Personally, I'm using [IntelliJ IDEA](https://www.jetbrains.com/idea/).
  If you're using an IDE, you may let it compile and run it for you.

You can find the complete source code for this chapter
[here](https://github.com/lwjglgamedev/vulkanbook/tree/master/booksamples/chapter-01).

When posting source code, we will use `...` to state that there is code above or below the fragment code in a class or in a method.

## Main class

So let's start from the beginning with, of all things, our `Main` class:

```java
package org.vulkanb;

import org.tinylog.Logger;
import org.vulkanb.eng.*;

public class Main implements IGameLogic {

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
    public void init(EngCtx engCtx) {
        // To be implemented
    }

    @Override
    public void input(EngCtx engCtx, long diffTimeMillis) {
        // To be implemented
    }

    @Override
    public void update(EngCtx engCtx, long diffTimeMillis) {
        // To be implemented
    }
}
```

As you can see, in the `main` method, we just start our render/game engine, modeled by the `Engine` class.
This class requires, in its constructor, the name of the application and a reference to the class which will implement the application
logic. This is controlled by an interface `IGameLogic` which defines four methods:

- `cleanup`: Which is invoked when the application finishes to properly release the acquired resources.
- `init`: Invoked upon application startup to create the required resources (meshes, textures, etc.).
- `input`: Which is invoked periodically so that the application can process user input.
- `update`: Which is invoked periodically so that the application can update its state.

```java
package org.vulkanb.eng;

public interface IGameLogic {

    void cleanup();

    void init(EngCtx engCtx);

    void input(EngCtx engCtx, long diffTimeMillis);

    void update(EngCtx engCtx, long diffTimeMillis);
}
```

## Engine

This is the source code of the `Engine` class:

```java
package org.vulkanb.eng;

import org.vulkanb.eng.graph.Render;
import org.vulkanb.eng.scene.Scene;
import org.vulkanb.eng.wnd.Window;

public class Engine {

    private final EngCtx engCtx;
    private final IGameLogic gameLogic;
    private final Render render;

    public Engine(String windowTitle, IGameLogic appLogic) {
        this.gameLogic = appLogic;
        var window = new Window(windowTitle);
        engCtx = new EngCtx(window, new Scene(window));
        render = new Render(engCtx);
        gameLogic.init(engCtx);
    }

    private void cleanup() {
        gameLogic.cleanup();
        render.cleanup();
        engCtx.cleanup();
    }

    public void run() {
        var engCfg = EngCfg.getInstance();
        long initialTime = System.currentTimeMillis();
        float timeU = 1000.0f / engCfg.getUps();
        double deltaUpdate = 0;

        long updateTime = initialTime;
        Window window = engCtx.window();
        while (!window.shouldClose()) {
            long now = System.currentTimeMillis();
            deltaUpdate += (now - initialTime) / timeU;

            window.pollEvents();
            gameLogic.input(engCtx, now - initialTime);
            window.resetInput();

            if (deltaUpdate >= 1) {
                long diffTimeMillis = now - updateTime;
                gameLogic.update(engCtx, diffTimeMillis);
                updateTime = now;
                deltaUpdate--;
            }

            render.render(engCtx);

            initialTime = now;
        }

        cleanup();
    }
}
```

Let's dissect what we are doing in the constructor.
We first create a `Window` class instance.
The `Window` class is responsible for setting up a window using the [GLFW](https://www.glfw.org/) library and allows us to retrieve user
input. Then, we create a `Scene` instance (which will hold all the scene items, camera settings and lights) and wrap both into an `EngCtx`
record. After that, we create an instance of the `Render` class, which is responsible for performing the graphics rendering tasks,
and finally invoke the `init` method of the application logic.
We use the `EngCtx` record as an encapsulation of `Window` and `Scene` classes:

```java
package org.vulkanb.eng;

import org.vulkanb.eng.scene.Scene;
import org.vulkanb.eng.wnd.Window;

public record EngCtx(Window window, Scene scene) {

    public void cleanup() {
        window.cleanup();
    }
}
```

Basically the `Engine` class is an infinite loop, modeled in the `run` method. This class also provides a `cleanup` method to free resources
when the loop exits.

Let's go back to the core method of the `Engine` class, the `run` method.
We basically control the elapsed time since the last loop block to check if enough time has passed to perform an update (at 30 updates
per second, that is roughly every 33 milliseconds). If so, we calculate the elapsed time since the last update and invoke the `update`
method from the `IGameLogic` instance.
We invoke the `input` from the `IGameLogic` instance and the `render` method in each turn of the loop.
Later on, we will be able to limit the frame rate using vsync, or leave it uncapped.

You may have noticed that we use a class named `EngCfg`, which in this case establishes the updates per second.
This is a singleton class which reads the `eng.properties` file from the class path once at startup, allowing us to configure
several parameters of the engine (currently, just `ups`, which defaults to 30):

```properties
ups=30
```

The code is pretty straightforward:

```java
package org.vulkanb.eng;

import org.tinylog.Logger;

import java.io.*;
import java.util.Properties;

public class EngCfg {
    private static final int DEFAULT_UPS = 30;
    private static final String FILENAME = "eng.properties";
    private static EngCfg instance;
    private int ups;

    // Singleton
    private EngCfg() {
        var props = new Properties();

        try (InputStream stream = EngCfg.class.getResourceAsStream("/" + FILENAME)) {
            props.load(stream);
            ups = Integer.parseInt(props.getOrDefault("ups", DEFAULT_UPS).toString());
        } catch (IOException excp) {
            Logger.error("Could not read [{}] properties file", FILENAME, excp);
        }
    }

    public static synchronized EngCfg getInstance() {
        if (instance == null) {
            instance = new EngCfg();
        }
        return instance;
    }

    public int getUps() {
        return ups;
    }
}
```

At this point, the `Render` and `Scene` classes are both just an empty shell:

```java
package org.vulkanb.eng.graph;

import org.vulkanb.eng.EngCtx;

public class Render {

    public Render(EngCtx engCtx) {
        // To be implemented
    }

    public void cleanup() {
        // To be implemented
    }

    public void render(EngCtx engCtx) {
        // To be implemented
    }
}
```

```java
package org.vulkanb.eng.scene;

import org.vulkanb.eng.wnd.Window;

public class Scene {

    public Scene(Window window) {
    }
}
```

## Window

Now it's the turn for our `Window` class.
As it's been said before, this class mainly deals with window creation and input management.
Alongside that, this class is the first one which shows the first tiny bits of Vulkan.
Let's start by examining its main attributes and constructor.

```java
package org.vulkanb.eng.wnd;

import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.system.MemoryUtil;

import static org.lwjgl.glfw.Callbacks.glfwFreeCallbacks;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.glfw.GLFWVulkan.glfwVulkanSupported;

public class Window {

    private final long handle;
    private final KeyboardInput keyboardInput;
    private final MouseInput mouseInput;
    private int height;
    private boolean resized;
    private int width;

    public Window(String title) {
        if (!glfwInit()) {
            throw new RuntimeException("Unable to initialize GLFW");
        }

        if (!glfwVulkanSupported()) {
            throw new RuntimeException("Cannot find a compatible Vulkan installable client driver (ICD)");
        }

        GLFWVidMode vidMode = glfwGetVideoMode(glfwGetPrimaryMonitor());
        if (vidMode == null) {
            throw new RuntimeException("Error getting primary monitor");
        }
        width = vidMode.width();
        height = vidMode.height();

        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_CLIENT_API, GLFW_NO_API);

        // Create the window
        handle = glfwCreateWindow(width, height, title, MemoryUtil.NULL, MemoryUtil.NULL);
        if (handle == MemoryUtil.NULL) {
            throw new RuntimeException("Failed to create the GLFW window");
        }

        keyboardInput = new KeyboardInput(handle);

        glfwSetFramebufferSizeCallback(handle, (window, w, h) -> {
            resized = true;
            width = w;
            height = h;
        });

        mouseInput = new MouseInput(handle);
    }
    ...
}
```

The code is self-explanatory: we basically initialize GLFW, set up the window size to the primary monitor dimensions, create the window,
register a framebuffer size callback and create the keyboard and mouse input handlers (which register their own GLFW callbacks).
The framebuffer size callback also sets a `resized` flag, which will be used later on to recreate Vulkan resources when the window size
changes. At the very beginning, there's a little fragment which checks if Vulkan is supported:

```java
        if (!glfwVulkanSupported()) {
            throw new RuntimeException("Cannot find a compatible Vulkan installable client driver (ICD)");
        }
```

The code above will test if the minimal requirements to use Vulkan are available (the Vulkan loader and a minimal functional ICD).
This does not imply that Vulkan will work properly, but it is a minimum.
Without this, there is no sense in going on.
The rest of the methods are basic ones to free resources, get input handlers, and to query/reset the `resized` flag.

```java
public class Window {
    ...
    public void cleanup() {
        glfwFreeCallbacks(handle);
        glfwDestroyWindow(handle);
        glfwTerminate();
    }

    public long getHandle() {
        return handle;
    }

    public int getHeight() {
        return height;
    }

    public KeyboardInput getKeyboardInput() {
        return keyboardInput;
    }

    public MouseInput getMouseInput() {
        return mouseInput;
    }

    public int getWidth() {
        return width;
    }

    public boolean isResized() {
        return resized;
    }

    public void pollEvents() {
        keyboardInput.input();
        mouseInput.input();
    }

    public void resetInput() {
        keyboardInput.resetInput();
    }

    public void resetResized() {
        resized = false;
    }

    public void setShouldClose() {
        glfwSetWindowShouldClose(handle, true);
    }

    public boolean shouldClose() {
        return glfwWindowShouldClose(handle);
    }
}
```
`KeyboardInput` is the class responsible for handling key input. We provide several methods to check if a key is currently being pressed and
to handle single key press. The `glfwGetKey` function returns `GLFW_PRESS` if a specific key is currently being pressed, so `keyPressed`
queries GLFW directly. To detect single key presses between input checking calls, the key callback stores in `singlePressKeyMap` whether
the latest action for a key was `GLFW_PRESS` (which `keySinglePress` checks). That single-press map is cleared in each loop by calling
`resetInput`.

```java
package org.vulkanb.eng.wnd;

import org.lwjgl.glfw.*;

import java.util.*;

import static org.lwjgl.glfw.GLFW.*;

public class KeyboardInput implements GLFWKeyCallback {

    private final Map<Integer, Boolean> singlePressKeyMap;
    private final long windowHandle;
    private final List<GLFWKeyCallback> callbacks;

    public KeyboardInput(long windowHandle) {
        this.windowHandle = windowHandle;
        singlePressKeyMap = new HashMap<>();
        glfwSetKeyCallback(windowHandle, this);
        callbacks = new ArrayList<>();
    }

    public void addKeyCallBack(GLFWKeyCallback callback) {
        callbacks.add(callback);
    }

    public void input() {
        glfwPollEvents();
    }

    @Override
    public void invoke(long handle, int keyCode, int scanCode, int action, int mods) {
        singlePressKeyMap.put(keyCode, action == GLFW_PRESS);
        int numCallBacks = callbacks.size();
        for (int i = 0; i < numCallBacks; i++) {
            callbacks.get(i).invoke(handle, keyCode, scanCode, action, mods);
        }
    }

    public boolean keyPressed(int keyCode) {
        return glfwGetKey(windowHandle, keyCode) == GLFW_PRESS;
    }

    public boolean keySinglePress(int keyCode) {
        Boolean value = singlePressKeyMap.get(keyCode);
        return value != null && value;
    }

    public void resetInput() {
        singlePressKeyMap.clear();
    }

    public void setCharCallBack(GLFWCharCallback charCallback) {
        glfwSetCharCallback(windowHandle, charCallback);
    }
}
```

`MouseInput` is the class responsible for handling mouse input and clicks. Its code is also pretty straightforward.

```java
package org.vulkanb.eng.wnd;

import org.joml2.Float2;

import static org.lwjgl.glfw.GLFW.*;

public class MouseInput {

    private Float2 currentPos;
    private Float2 deltaPos;
    private Float2 previousPos;
    private boolean inWindow;
    private boolean leftButtonPressed;
    private boolean rightButtonPressed;

    public MouseInput(long windowHandle) {
        previousPos = new Float2(-1, -1);
        currentPos = new Float2();
        deltaPos = new Float2();
        leftButtonPressed = false;
        rightButtonPressed = false;
        inWindow = false;

        glfwSetCursorPosCallback(windowHandle, (handle, xpos, ypos) -> {
            currentPos = new Float2((float) xpos, (float) ypos);
        });
        glfwSetCursorEnterCallback(windowHandle, (handle, entered) -> inWindow = entered);
        glfwSetMouseButtonCallback(windowHandle, (handle, button, action, mode) -> {
            leftButtonPressed = button == GLFW_MOUSE_BUTTON_1 && action == GLFW_PRESS;
            rightButtonPressed = button == GLFW_MOUSE_BUTTON_2 && action == GLFW_PRESS;
        });
    }

    public Float2 getCurrentPos() {
        return currentPos;
    }

    public Float2 getDeltaPos() {
        return deltaPos;
    }

    public void input() {
        deltaPos = new Float2();
        if (previousPos.x() >= 0 && previousPos.y() >= 0 && inWindow) {
            deltaPos = currentPos.sub(previousPos);
        }
        previousPos = currentPos;
    }

    public boolean isLeftButtonPressed() {
        return leftButtonPressed;
    }

    public boolean isRightButtonPressed() {
        return rightButtonPressed;
    }
}
```

The `input` method calculates the displacement of the mouse since the previous call and stores it in the `deltaPos` attribute.
Negative previous positions are just the initial sentinel value (no previous position yet), while the `inWindow` attribute tracks
whether the cursor is inside the window. In either of those situations we are not interested in calculating any displacement.

If you run the sample, you will get an empty window that you can resize, move and close. Its contents are not defined, since we are not
drawing anything yet, so depending on your system it may look black, white or show leftover contents.

[Next chapter](../chapter-02/chapter-02.md)