package org.vulkanb.eng.graph.vk;

import org.lwjgl.vulkan.VkPhysicalDeviceLimits;
import org.tinylog.Logger;
import org.vulkanb.eng.EngCfg;

import java.util.*;

import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR;
import static org.lwjgl.vulkan.VK13.*;

public class DescAllocator {

    private final Map<Integer, Integer> descLimits;
    private final List<DescPoolInfo> descPoolList;
    private final Map<String, DescSetInfo> descSetInfoMap;

    public DescAllocator(PhysDevice physDevice, Device device) {
        Logger.debug("Creating descriptor allocator");
        descPoolList = new ArrayList<>();
        descLimits = createDescLimits(physDevice);
        descPoolList.add(createDescPoolInfo(device, descLimits));
        descSetInfoMap = new HashMap<>();
    }

    private static Map<Integer, Integer> createDescLimits(PhysDevice physDevice) {
        var engCfg = EngCfg.getInstance();
        int maxDescs = engCfg.getMaxDescs();
        VkPhysicalDeviceLimits limits = physDevice.getVkPhysicalDeviceProperties().properties().limits();
        Map<Integer, Integer> descLimits = new HashMap<>();
        descLimits.put(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, (int)Math.min(maxDescs, Integer.toUnsignedLong(limits.maxDescriptorSetUniformBuffers())));
        descLimits.put(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, (int)Math.min(maxDescs, Integer.toUnsignedLong(limits.maxDescriptorSetSamplers())));
        descLimits.put(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, (int)Math.min(maxDescs, Integer.toUnsignedLong(limits.maxDescriptorSetStorageBuffers())));
        descLimits.put(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, (int)Math.min(maxDescs, Integer.toUnsignedLong(limits.maxPerStageDescriptorStorageImages())));
        descLimits.put(VK_DESCRIPTOR_TYPE_ACCELERATION_STRUCTURE_KHR, (int)Math.min(maxDescs,
                Integer.toUnsignedLong(physDevice.getAccelerationProperties().maxDescriptorSetAccelerationStructures())));
        return descLimits;
    }

    private static DescPoolInfo createDescPoolInfo(Device device, Map<Integer, Integer> descLimits) {
        Map<Integer, Integer> descCount = new HashMap<>();
        List<DescPool.DescTypeCount> descTypeCounts = new ArrayList<>();
        descLimits.forEach((k, v) -> {
            descCount.put(k, v);
            descTypeCounts.add(new DescPool.DescTypeCount(k, v));
        });
        var descPool = new DescPool(device, descTypeCounts);
        return new DescPoolInfo(descCount, descPool);
    }

    public synchronized DescSet addDescSet(Device device, String id, DescSetLayout descSetLayout) {
        return addDescSets(device, id, 1, descSetLayout)[0];
    }

    public synchronized DescSet[] addDescSets(Device device, String id, int count, DescSetLayout layout) {
        if (descSetInfoMap.containsKey(id)) {
            throw new IllegalArgumentException("Descriptor set [" + id + "] already exists");
        }
        Map<Integer, Integer> needed = requiredDescs(layout, count);
        needed.forEach((type, num) -> {
            Integer max = descLimits.get(type);
            if (max == null) throw new RuntimeException("Unknown type [" + type + "]");
            if (num > max) throw new RuntimeException("Cannot create more than [" + max + "] for descriptor type [" + type + "]");
        });

        int poolPos = -1;
        for (int p = 0; p < descPoolList.size(); p++) {
            if (hasRoom(descPoolList.get(p), needed)) {
                poolPos = p;
                break;
            }
        }
        if (poolPos < 0) {
            descPoolList.add(createDescPoolInfo(device, descLimits));
            poolPos = descPoolList.size() - 1;
        }
        DescPoolInfo targetPool = descPoolList.get(poolPos);

        var result = new DescSet[count];
        for (int i = 0; i < count; i++) {
            result[i] = new DescSet(device, targetPool.descPool(), layout);
        }
        needed.forEach((type, num) -> targetPool.descCount().merge(type, -num, Integer::sum));
        descSetInfoMap.put(id, new DescSetInfo(result, poolPos, needed));
        return result;
    }

    public synchronized void cleanup(Device device) {
        Logger.debug("Destroying descriptor allocator");
        descSetInfoMap.clear();
        descPoolList.forEach(d -> d.descPool.cleanup(device));
    }

    public synchronized void freeDescSet(Device device, String id) {
        DescSetInfo info = descSetInfoMap.remove(id);
        if (info == null) {
            Logger.info("Could not find descriptor set with id [{}]", id);
            return;
        }
        DescPoolInfo pool = descPoolList.get(info.poolPos());
        Arrays.stream(info.descSets()).forEach(d -> pool.descPool().freeDescriptorSet(device, d.getVkDescriptorSet()));
        info.consumed().forEach((type, num) -> pool.descCount().merge(type, num, Integer::sum));
    }

    public synchronized DescSet getDescSet(String id) {
        return getDescSet(id, 0);
    }

    public synchronized DescSet getDescSet(String id, int pos) {
        DescSet result = null;
        DescSetInfo descSetInfo = descSetInfoMap.get(id);
        if (descSetInfo != null) {
            result = descSetInfo.descSets()[pos];
        }
        return result;
    }

    private static boolean hasRoom(DescPoolInfo pool, Map<Integer, Integer> needed) {
        return needed.entrySet().stream()
                .allMatch(e -> pool.descCount().getOrDefault(e.getKey(), 0) >= e.getValue());
    }

    private static Map<Integer, Integer> requiredDescs(DescSetLayout layout, int count) {
        Map<Integer, Integer> needed = new HashMap<>();
        for (var li : layout.getLayoutInfos()) {
            needed.merge(li.descType(), li.descCount() * count, Integer::sum);
        }
        return needed;
    }

    record DescPoolInfo(Map<Integer, Integer> descCount, DescPool descPool) {
    }

    record DescSetInfo(DescSet[] descSets, int poolPos, Map<Integer, Integer> consumed) {
    }
}
