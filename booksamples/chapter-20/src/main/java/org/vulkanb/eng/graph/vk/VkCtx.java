package org.vulkanb.eng.graph.vk;

import org.vulkanb.eng.EngCfg;
import org.vulkanb.eng.wnd.Window;

public class VkCtx {

    private final DescAllocator descAllocator;
    private final Device device;
    private final Instance instance;
    private final MemAlloc memAlloc;
    private final PhysDevice physDevice;
    private final PipelineCache pipelineCache;
    private Surface surface;
    private SwapChain swapChain;

    public VkCtx(Window window) {
        var engCfg = EngCfg.getInstance();
        instance = new Instance(engCfg.isVkValidate(), engCfg.isSyncValidate());
        physDevice = PhysDevice.createPhysicalDevice(instance, engCfg.getPhysDeviceName());
        device = new Device(physDevice);
        surface = new Surface(instance, physDevice, window);
        swapChain = new SwapChain(window, device, surface, engCfg.getRequestedImages(), engCfg.getVSync());
        pipelineCache = new PipelineCache(device);
        descAllocator = new DescAllocator(physDevice, device);
        memAlloc = new MemAlloc(instance, physDevice, device);
    }

    public void cleanup() {
        descAllocator.cleanup(device);
        pipelineCache.cleanup(device);
        swapChain.cleanup(device);
        surface.cleanup(instance);
        memAlloc.cleanUp();
        device.cleanup();
        physDevice.cleanup();
        instance.cleanup();
    }

    public DescAllocator getDescAllocator() {
        return descAllocator;
    }

    public Device getDevice() {
        return device;
    }

    public MemAlloc getMemAlloc() {
        return memAlloc;
    }

    public PhysDevice getPhysDevice() {
        return physDevice;
    }

    public PipelineCache getPipelineCache() {
        return pipelineCache;
    }

    public Surface getSurface() {
        return surface;
    }

    public SwapChain getSwapChain() {
        return swapChain;
    }

    public void resize(Window window) {
        swapChain.cleanup(device);
        surface.cleanup(instance);
        var engCfg = EngCfg.getInstance();
        surface = new Surface(instance, physDevice, window);
        swapChain = new SwapChain(window, device, surface, engCfg.getRequestedImages(), engCfg.getVSync());
    }
}
