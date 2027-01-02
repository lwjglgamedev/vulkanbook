package org.vulkanb.eng.graph;

import org.joml2.Float4;
import org.lwjgl.system.MemoryUtil;
import org.tinylog.Logger;
import org.vulkanb.eng.graph.vk.*;
import org.vulkanb.eng.model.MaterialData;

import java.nio.ByteBuffer;
import java.util.List;

import static org.lwjgl.util.vma.Vma.*;
import static org.lwjgl.vulkan.VK13.*;

public class MaterialsCache {

    private static final int MATERIAL_SIZE = VkUtils.VEC4_SIZE * 3;
    private final IndexedLinkedHashMap<String, VulkanMaterial> materialsMap;
    private VkBuffer materialsBuffer;

    public MaterialsCache() {
        materialsMap = new IndexedLinkedHashMap<>();
    }

    public void cleanup(VkCtx vkCtx) {
        if (materialsBuffer != null) {
            materialsBuffer.cleanup(vkCtx);
        }
        materialsMap.clear();
    }

    public VulkanMaterial getMaterial(String id) {
        return materialsMap.get(id);
    }

    public VkBuffer getMaterialsBuffer() {
        return materialsBuffer;
    }

    public int getPosition(String id) {
        int result = id != null ? materialsMap.getIndexOf(id) : -1;
        if (result < 0) {
            Logger.warn("Could not find material with id [{}]", id);
        }
        return result;
    }

    public void loadMaterials(VkCtx vkCtx, List<MaterialData> materials, TextureCache textureCache, CmdPool cmdPool,
                              Queue queue) {
        if (materialsBuffer != null) {
            throw new IllegalStateException("Materials have already been loaded");
        }
        if (materials.isEmpty()) {
            materials = List.of(new MaterialData("default-mat", "", "", "", new Float4(1, 1, 1, 1), 1.0f, 0.0f));
        }
        int numMaterials = materials.size();
        int bufferSize = MATERIAL_SIZE * numMaterials;

        var srcBuffer = new VkBuffer(vkCtx, bufferSize,
                VK_BUFFER_USAGE_TRANSFER_SRC_BIT, VMA_MEMORY_USAGE_AUTO, VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT);
        materialsBuffer = new VkBuffer(vkCtx, bufferSize,
                VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, VMA_MEMORY_USAGE_AUTO,
                0, 0);

        var cmd = new CmdBuffer(vkCtx, cmdPool, true, true);
        cmd.beginRecording();

        TransferBuffer transferBuffer = new TransferBuffer(srcBuffer, materialsBuffer);
        long mappedMemory = srcBuffer.map(vkCtx);
        ByteBuffer data = MemoryUtil.memByteBuffer(mappedMemory, bufferSize);

        int offset = 0;
        for (int i = 0; i < numMaterials; i++) {
            var material = materials.get(i);
            Float4 diffuse = material.diffuseColor() != null ? material.diffuseColor() : new Float4(1, 1, 1, 1);

            boolean hasTexture = false;
            int textureIdx = 0;
            Texture texture = null;
            String texturePath = material.texturePath();
            if (texturePath != null && !texturePath.isEmpty()) {
                texture = textureCache.addTexture(vkCtx, texturePath, texturePath, VK_FORMAT_R8G8B8A8_SRGB);
                if (texture != null) {
                    hasTexture = true;
                    textureIdx = textureCache.getPosition(texturePath);
                } else {
                    Logger.warn("Material [{}] will use its diffuse color, texture [{}] could not be loaded",
                            material.id(), texturePath);
                }
            }
            boolean isTransparent = texture != null ? texture.isTransparent() : diffuse.w() < 1.0f;
            materialsMap.put(material.id(), new VulkanMaterial(material.id(), isTransparent));

            data.putFloat(offset, diffuse.x());
            data.putFloat(offset + Float.BYTES, diffuse.y());
            data.putFloat(offset + Float.BYTES * 2, diffuse.z());
            data.putFloat(offset + Float.BYTES * 3, diffuse.w());
            offset += VkUtils.VEC4_SIZE;
            data.putInt(offset, hasTexture ? 1 : 0);
            offset += VkUtils.INT_SIZE;
            data.putInt(offset, textureIdx);
            offset += VkUtils.INT_SIZE;

            String normalMapPath = material.normalMapPath();
            boolean hasNormalMap = false;
            int normalMapIdx = 0;
            if (normalMapPath != null && !normalMapPath.isEmpty()) {
                Texture normalMap = textureCache.addTexture(vkCtx, normalMapPath, normalMapPath, VK_FORMAT_R8G8B8A8_UNORM);
                if (normalMap != null) {
                    hasNormalMap = true;
                    normalMapIdx = textureCache.getPosition(normalMapPath);
                } else {
                    Logger.warn("Material [{}] normal map [{}] could not be loaded", material.id(), normalMapPath);
                }
            }
            data.putInt(offset, hasNormalMap ? 1 : 0);
            offset += VkUtils.INT_SIZE;
            data.putInt(offset, normalMapIdx);
            offset += VkUtils.INT_SIZE;

            String roughMapPath = material.metalRoughMap();
            boolean hasRoughMap = false;
            int roughMapIdx = 0;
            if (roughMapPath != null && !roughMapPath.isEmpty()) {
                Texture roughMap = textureCache.addTexture(vkCtx, roughMapPath, roughMapPath, VK_FORMAT_R8G8B8A8_UNORM);
                if (roughMap != null) {
                    hasRoughMap = true;
                    roughMapIdx = textureCache.getPosition(roughMapPath);
                } else {
                    Logger.warn("Material [{}] metal-rough map [{}] could not be loaded", material.id(), roughMapPath);
                }
            }
            data.putInt(offset, hasRoughMap ? 1 : 0);
            offset += VkUtils.INT_SIZE;
            data.putInt(offset, roughMapIdx);
            offset += VkUtils.INT_SIZE;

            data.putFloat(offset, material.roughnessFactor());
            offset += VkUtils.FLOAT_SIZE;
            data.putFloat(offset, material.metallicFactor());
            offset += VkUtils.FLOAT_SIZE;
        }
        srcBuffer.unMap(vkCtx);

        transferBuffer.recordTransferCommand(cmd);

        cmd.endRecording();
        cmd.submitAndWait(vkCtx, queue);
        cmd.cleanup(vkCtx, cmdPool);

        transferBuffer.srcBuffer().cleanup(vkCtx);
    }
}
