# Chapter 20 - Multi-thread

## Overview

In this chapter we will perform input processing and update and render code in separate threads. It is just a simple example which may help
you in increasing parallelism even more in a graphics engine (having separate threads for different render tasks, etc.). In this case, we
will use a new thread to perform render tasks, and reuse the existing main thread to process input and game update logic. Since we are using
GLFW, any input related task needs to be done in the main thread. If you wanted to process input in a separate thread you would first
need to access the input state and then process it in that new thread. In order to keep code simple we will just use the same main thread.

But how do we avoid updating entity information, such as model matrices, while we use that information in the render tasks? With the latest
changes we just dump entities information into a buffer that will be used for render. We have been doing this prior to executing render
tasks so there was no need to sync that. If we do it in parallel we will use a simple trick to avoid that problem. If you recall, we have
an array of buffers, one per frame in flight. We will use the buffers associated with frame "n" for update tasks, and the buffers associated
with frame "n-1" for render tasks. It is as if we were updating the information for the next frame to be rendered. However, the GPU may
still be using the buffers of frame "n" from an earlier submission, so before updating them we need to wait for the fence of that frame.

You can find the complete source code for this chapter
[here](https://github.com/lwjglgamedev/vulkanbook/tree/master/booksamples/chapter-20).

## Source code changes

Changes in the code are quite simple. We will start with the `Engine` class:

```java
public class Engine {

    private static final int EXECUTOR_THREADS = 1;
    ...
    private final ExecutorService executor;
    ...
    private final Callable<Void> renderTask;
    private int currentRenderFrame;
    private int currentUpdateFrame;

    public Engine(String windowTitle, IGameLogic appLogic) {
        ...
        executor = Executors.newFixedThreadPool(EXECUTOR_THREADS);
        renderTask = () -> {
            render.render(engCtx, currentRenderFrame);
            return null;
        };
        currentUpdateFrame = 1;
        currentRenderFrame = 0;

        for (int i = 0; i < VkUtils.MAX_IN_FLIGHT; i++) {
            render.updateGlobalBuffers(engCtx, i);
        }
    }

    private void cleanup() {
        try {
            executor.shutdownNow();
            executor.awaitTermination(60, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            Logger.error("Executor interrupted", ie);
        }
        ...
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

            var future = executor.submit(renderTask);

            render.waitForFrame(currentUpdateFrame);
            render.updateGlobalBuffers(engCtx, currentUpdateFrame);

            waitTasks(future);

            currentUpdateFrame = (currentUpdateFrame + 1) % VkUtils.MAX_IN_FLIGHT;
            currentRenderFrame = (currentRenderFrame + 1) % VkUtils.MAX_IN_FLIGHT;

            initialTime = now;
        }

        cleanup();
    }

    private void waitTasks(Future<Void> future) {
        try {
            future.get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
```

We will create an executor service, in this case we will need just one worker thread to execute render tasks. In the constructor we just
instantiate it and create a callable task which will just call the `render` method over the `Render` class. We will have two variables to
track frame update and frame render indices:

- `currentUpdateFrame`: Will refer to the index of the per frame in flight data that we will be using to update instance data in the main
thread.
- `currentRenderFrame`: Will refer to the index of the per frame in flight data that we will be using to store render information in the
render thread. It is one frame behind the `currentUpdateFrame`.

At the end of the constructor we make sure that all instance data global buffers have been initialized for all the frames in flight. We will
be updating and accessing using different indices depending on whether we are in the main thread or in the render task.

The main loop first processes input and updates the game state. Then it submits the render task and, while that runs in the worker
thread, fills the global buffers for the next frame. Before doing so, we call waitForFrame to make sure that the GPU has finished with the
frame we are about to modify. Finally, we wait for the render task to finish. When cleaning up resources, we need to shut down the executor
service and make sure that all tasks have finished.

In the `Render` class changes are quite minimal:

```java
public class Render {
    ...
    public Render(EngCtx engCtx) {
        vkCtx = new VkCtx(engCtx.window());

        graphQueue = new Queue.GraphicsQueue(vkCtx, 0);
        ...
    }
    ...
    public void render(EngCtx engCtx, int currentFrame) {
        SwapChain swapChain = vkCtx.getSwapChain();

        waitForFence(currentFrame);

        var cmdPool = cmdPools[currentFrame];
        var cmdBuffer = cmdBuffers[currentFrame];

        animRender.render(engCtx, vkCtx, modelsCache, animationsCache);

        recordingStart(cmdPool, cmdBuffer);

        scnRender.render(engCtx, vkCtx, cmdBuffer, globalBuffers, currentFrame);
        shadowRender.render(engCtx, vkCtx, cmdBuffer, globalBuffers, currentFrame);
        lightRender.render(engCtx, vkCtx, cmdBuffer, scnRender.getMrtAttachments(), shadowRender.getShadowAttachment(),
                shadowRender.getCascadeShadows(currentFrame), currentFrame);
        postRender.render(vkCtx, cmdBuffer, lightRender.getAttachment());
        guiRender.render(vkCtx, cmdBuffer, currentFrame, postRender.getAttachment());

        int imageIndex;
        boolean needsResize = resize || engCtx.window().isResized();
        if (needsResize || (imageIndex = swapChain.acquireNextImage(vkCtx.getDevice(), presCompleteSemphs[currentFrame])) < 0) {
            recordingStop(cmdBuffer);
            resize(engCtx);
            return;
        }
        swapChainRender.render(vkCtx, cmdBuffer, postRender.getAttachment(), imageIndex);

        recordingStop(cmdBuffer);

        submit(cmdBuffer, currentFrame, imageIndex);

        resize = swapChain.presentImage(presentQueue, renderCompleteSemphs[imageIndex], imageIndex);
    }
    ...
    public void updateGlobalBuffers(EngCtx engCtx, int currentFrame) {
        globalBuffers.update(vkCtx, engCtx.scene(), modelsCache, animationsCache, materialsCache, currentFrame);
    }
    ...
    public void waitForFrame(int frame) {
        waitForFence(frame);
    }
}
```

We will remove the attribute `currentFrame` since we will receive it in the `render` method. In this method, we no longer call the
`globalBuffers.update` since it will be called in the `Engine` main loop by calling the new `updateGlobalBuffers` method.

And that's all. You can increase parallelism with this scheme to update, for example, cascade shadows data, or any other render related
task. This is just a simple example.

[Next chapter](../chapter-21/chapter-21.md)