# Chapter 18 - Buffer Device Address (BDA)

In this chapter we will use Buffer device address, which will allow us to refer to buffer virtual addresses in shaders instead of using
descriptor sets. This is very convenient to use a bind-less approach where we will access data as pointers, and will simplify the code a
lot. The drawback is that any misuse in setting the addresses may cause the GPU to crash.

You can find the complete source code for this chapter
[here](https://github.com/lwjglgamedev/vulkanbook/tree/master/booksamples/chapter-18).

## Enable BDA

First we need to enable Buffer Device Address (BDA) feature in the `Device` class. Since we will be passing pointers to the shaders, which
are 8 bytes long, we also need to enable the `int64` feature. We also need to enable `multiview` (from the Vulkan 1.1 feature chain). This feature
was already enabled in Chapter 16:

```java
public class Device {
    ...
    public Device(PhysDevice physDevice) {
        ...
            var features12 = VkPhysicalDeviceVulkan12Features.calloc(stack)
                    .sType$Default()
                    .bufferDeviceAddress(true)
                    .scalarBlockLayout(true);
            ...
            features.shaderInt64(true);
            ...
            features2.pNext(features11.address());
            features11.pNext(features12.address());
            features12.pNext(features13.address());
        ...
    }
    ...
}
```

In order to get a device address from a buffer we need to use the `VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT` flag, in the `bufferUsage`
constructor parameter. If a Vulkan buffer is created with that flag, we can store the address in a class attribute:

```java
public class VkBuffer {
    ...
    private Long address;
    ...
    public VkBuffer(VkCtx vkCtx, long size, int bufferUsage, int vmaUsage, int vmaFlags, int reqFlags) {
        ...
        ...
            if ((bufferUsage & VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT) > 0) {
                address = VkUtils.getBufferAddress(vkCtx, buffer);
            }
    }
    ...
}
```

The method to get the buffer device address is defined in the `VkUtils` class, which also defines a constant to define the size of bytes of
buffer memory addresses (8 bytes). To get the address we just call the `vkGetBufferDeviceAddress` over a buffer handle:

```java
public class VkUtils {
    ...
    public static final int PTR_SIZE = 8;
    ...
    public static long getBufferAddress(VkCtx vkCtx, long buffer) {
        long address;
        try (var stack = MemoryStack.stackPush()) {
            address = vkGetBufferDeviceAddress(vkCtx.getDevice().getVkDevice(), VkBufferDeviceAddressInfo
                    .calloc(stack)
                    .sType$Default()
                    .buffer(buffer));
        }
        return address;
    }
    ...
}
```

Back to the `VkBuffer` we will provide a *getter* that will return the address. If the buffer has not been created with the proper flag, it
will raise an exception:

```java
public class VkBuffer {
    ...
    public long getAddress() {
        if (address == null) {
            throw new IllegalStateException("Buffer was not created with VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT usage flag");
        }
        return address;
    }
    ...
}
```

Since we are allocating memory with [VMA](https://github.com/GPUOpen-LibrariesAndSDKs/VulkanMemoryAllocator), we need to enable that feature
in VMA allocator using the `VMA_ALLOCATOR_CREATE_BUFFER_DEVICE_ADDRESS_BIT` flag:

```java
public class MemAlloc {
    ...
    public MemAlloc(Instance instance, PhysDevice physDevice, Device device) {
        ...
            var createInfo = VmaAllocatorCreateInfo.calloc(stack)
                    .flags(VMA_ALLOCATOR_CREATE_BUFFER_DEVICE_ADDRESS_BIT)
        ...
    }
    ...
}
```

## Scene render changes

Now we are ready to start using BDAs in our render stages, let's start with the scene render one. In order to understand the changes that
need to be done, we will examine first the vertex shader. This will help us to understand how BDA works from the GPU side and the changes
that are required in the Java Code. The vertex shader (`scn_vtx.glsl`) starts like this:

```glsl
#version 450
#extension GL_EXT_buffer_reference: require
#extension GL_EXT_buffer_reference2: enable
#extension GL_EXT_scalar_block_layout: require
...
```
We first use several extensions required to use buffer addresses and to use scalar layouts for them. The next part is quite similar to the
ones used before. We just define output values and the uniforms we will use to store projection and view matrices.

```glsl
...
layout(location = 0) out vec4 outPos;
layout(location = 1) out vec3 outNormal;
layout(location = 2) out vec3 outTangent;
layout(location = 3) out vec3 outBitangent;
layout(location = 4) out vec2 outTextCoords;

layout(set = 0, binding = 0) uniform ProjUniform {
    mat4 matrix;
} projUniform;
layout(set = 1, binding = 0) uniform ViewUniform {
    mat4 matrix;
} viewUniform;
...
```

You may have noticed that we do not define the structure of vertex input attributes. We will not need that. Vertices information will be
passed to the shader as a buffer reference (like a pointer). We can define the internal structure of that buffer as a GLSL struct, like
this:

```glsl
...
struct Vertex {
    vec3 inPos;
    vec3 inNormal;
    vec3 inTangent;
    vec3 inBitangent;
    vec2 inTextCoords;
};

layout(scalar, buffer_reference) buffer VertexBuffer {
    Vertex[] vertices;
};

layout(std430, buffer_reference) buffer IndexBuffer {
    uint[] indices;
};
...
```

We define two buffer references:
- VertexBuffer, which will contain vertices data.
- IndexBuffer, which will contain the indices to be drawn.

For the `VertexBuffer` we define a `Vertex` structure which defines how the data is organized in the buffer reference. The code continues
like this:

```glsl
...
layout(push_constant) uniform pc {
    mat4 modelMatrix;
    VertexBuffer vertexBuffer;
    IndexBuffer indexBuffer;
} push_constants;

void main()
{
    uint index = push_constants.indexBuffer.indices[gl_VertexIndex];
    VertexBuffer vertexData = push_constants.vertexBuffer;

    Vertex vertex = vertexData.vertices[index];
    vec3 inPos    = vertex.inPos;
    vec4 worldPos = push_constants.modelMatrix * vec4(inPos, 1);
    gl_Position   = projUniform.matrix * viewUniform.matrix * worldPos;
    mat3 mModel   = mat3(push_constants.modelMatrix);
    mat3 mNormal  = transpose(inverse(mModel));

    outPos        = worldPos;
    outNormal     = normalize(mNormal * vertex.inNormal);
    outTangent    = normalize(mModel * vertex.inTangent);
    outBitangent  = normalize(mModel * vertex.inBitangent);

    outTextCoords = vertex.inTextCoords;
}
```

In the push constants, in addition to the model matrix, we are passing the addresses of the vertices and indices buffers. We can access
those buffers, and access the specific index by using the `gl_VertexIndex` built-in variable. This variable will contain the index of the
current vertex being processed by the vertex shader. With that value, we can get the specific vertex associated to that index and process
vertices data as in previous examples.

Since we have modified vertex push constants, we need to update the offset associated to the push constants data used in the fragment shader
(`scn_frg.glsl`):

```glsl
...
layout(push_constant) uniform pc {
    layout(offset = 80) uint materialIdx;
} push_constants;
...
```

We will update now the `ScnRender` class to adapt it to the changes in the shader:

```java
public class ScnRender {
    ...
    private static final int PUSH_CONSTANTS_SIZE = VkUtils.MAT4X4_SIZE + VkUtils.PTR_SIZE * 2 + VkUtils.INT_SIZE;
    ...
    private static Pipeline createPipeline(VkCtx vkCtx, ShaderModule[] shaderModules, DescSetLayout[] descSetLayouts) {
        var vtxBuffStruct = new EmptyVtxBuffStruct();
        int vtxPcSize = VkUtils.MAT4X4_SIZE + VkUtils.PTR_SIZE * 2;
        var buildInfo = new PipelineBuildInfo(shaderModules, vtxBuffStruct.getVi(), new int[]{
                MrtAttachments.POSITION_FORMAT, MrtAttachments.ALBEDO_FORMAT, MrtAttachments.NORMAL_FORMAT, MrtAttachments.PBR_FORMAT})
                .setDepthFormat(MrtAttachments.DEPTH_FORMAT)
                .setPushConstRanges(
                        new PushConstRange[]{
                                new PushConstRange(VK_SHADER_STAGE_VERTEX_BIT, 0, vtxPcSize),
                                new PushConstRange(VK_SHADER_STAGE_FRAGMENT_BIT, vtxPcSize, VkUtils.INT_SIZE),
                        })
                .setDescSetLayouts(descSetLayouts)
                .setUseBlend(true);
        ...
    }
    ...
}
```

The size of the push constants has been changed, therefore we need to update the `PUSH_CONSTANTS_SIZE` constant and the size and offset
associated to the push constants used in vertex and fragment shader. We do not need now to define the structure of the vertices information
when creating the pipeline, this is already defined in the vertex shader (through the `Vertex` struct). Therefore, we will use the class
`EmptyVtxBuffStruct` to model an empty placeholder. Therefore, the `VtxBuffStruct` will no longer be required. The biggest change, however,
is in the `renderEntities` method, which is now defined like this:

```java
public class ScnRender {
    ...
    private void renderEntities(EngCtx engCtx, VkCommandBuffer cmdHandle, ModelsCache modelsCache,
                                MaterialsCache materialsCache, AnimationsCache animationsCache, boolean transparent) {
        Scene scene = engCtx.scene();
        List<Entity> entities = scene.getEntities();
        int numEntities = entities.size();
        for (int i = 0; i < numEntities; i++) {
            var entity = entities.get(i);
            VulkanModel model = modelsCache.getModel(entity.getModelId());
            List<VulkanMesh> vulkanMeshList = model.getVulkanMeshList();
            int numMeshes = vulkanMeshList.size();
            for (int j = 0; j < numMeshes; j++) {
                var vulkanMesh = vulkanMeshList.get(j);
                String materialId = vulkanMesh.materialId();
                int materialIdx = materialsCache.getPosition(materialId);
                VulkanMaterial vulkanMaterial = materialsCache.getMaterial(materialId);
                if (vulkanMaterial == null) {
                    Logger.warn("Mesh [{}] in model [{}] does not have material", j, model.getId());
                    continue;
                }
                if (vulkanMaterial.isTransparent() == transparent) {
                    long bufferAddress = model.hasAnimations() ?
                            animationsCache.getBuffer(entity.getId(), vulkanMesh.id()).getAddress() :
                            vulkanMesh.verticesBuffer().getAddress();
                    setPushConstants(cmdHandle, entity.getModelMatrix(), bufferAddress, vulkanMesh.indicesBuffer().getAddress(),
                            materialIdx);
                    vkCmdDraw(cmdHandle, vulkanMesh.numIndices(), 1, 0, 0);
                }
            }
        }
    }
    ...
}
```

As you can see there are no calls to `vkCmdBindVertexBuffers` and `vkCmdBindIndexBuffer` functions. Drawing is triggered by calling
`vkCmdDraw` instead of calling `vkCmdDrawIndexed`. The `setPushConstants` needs also to be updated to pass the addresses of the buffers as
push constants, instead of relying on binding them:

```java
public class ScnRender {
    ...
    private void setPushConstants(VkCommandBuffer cmdHandle, Float4x4 modelMatrix, long vtxAddress,
                                  long indicesAddress, int materialIdx) {
        int vtxPcSize = VkUtils.MAT4X4_SIZE + VkUtils.PTR_SIZE * 2;
        modelMatrix.storeCMAbsolute(0, pushConstBuff);
        pushConstBuff.putLong(VkUtils.MAT4X4_SIZE, vtxAddress);
        pushConstBuff.putLong(VkUtils.MAT4X4_SIZE + VkUtils.PTR_SIZE, indicesAddress);
        pushConstBuff.putInt(vtxPcSize, materialIdx);
        vkCmdPushConstants(cmdHandle, pipeline.getVkPipelineLayout(), VK_SHADER_STAGE_VERTEX_BIT, 0,
                pushConstBuff.slice(0, vtxPcSize));
        vkCmdPushConstants(cmdHandle, pipeline.getVkPipelineLayout(), VK_SHADER_STAGE_FRAGMENT_BIT, vtxPcSize,
                pushConstBuff.slice(vtxPcSize, VkUtils.INT_SIZE));
    }
    ...
}
```

## Shadow render changes

Changes in the shadow render stage are quite similar. We need to update the vertex shader (`shadow_vtx.glsl`) to use buffer references,
while keeping the multiview projection set up in Chapter 16:

```glsl
#version 450
#extension GL_EXT_multiview : enable

layout (constant_id = 0) const int SHADOW_MAP_CASCADE_COUNT = 3;

#extension GL_EXT_buffer_reference: require
#extension GL_EXT_buffer_reference2: enable
#extension GL_EXT_scalar_block_layout: require

struct Vertex {
    vec3 inPos;
    vec3 inNormal;
    vec3 inTangent;
    vec3 inBitangent;
    vec2 inTextCoords;
};

layout(scalar, buffer_reference) buffer VertexBuffer {
    Vertex[] vertices;
};

layout(std430, buffer_reference) buffer IndexBuffer {
    uint[] indices;
};

layout(push_constant) uniform pc {
    mat4 modelMatrix;
    VertexBuffer vertexBuffer;
    IndexBuffer indexBuffer;
    uint materialIdx;
} push_constants;

layout (location = 0) out vec2 outTextCoords;
layout (location = 1) out flat uint outMaterialIdx;

layout(set = 0, binding = 0) readonly buffer ProjUniforms {
    mat4 projViewMatrices[];
} projUniforms;

void main()
{
    uint index = push_constants.indexBuffer.indices[gl_VertexIndex];
    VertexBuffer vertexData = push_constants.vertexBuffer;

    Vertex vertex = vertexData.vertices[index];

    outTextCoords  = vertex.inTextCoords;
    outMaterialIdx = push_constants.materialIdx;

    vec4 worldPos = push_constants.modelMatrix * vec4(vertex.inPos, 1.0f);
    gl_Position = projUniforms.projViewMatrices[gl_ViewIndex] * worldPos;
}
```

We need also to modify the `ShadowRender` class in the same way as the `ScnRender` one. Unlike the scene render stage, the material index is
read in the vertex shader, which passes it to the fragment shader as a `flat` output. Therefore, we only need a single push constant range, for
the vertex stage, which covers the model matrix, the two buffer addresses and the material index.

```java
public class ShadowRender {
    ...
    private static final int PUSH_CONSTANTS_SIZE = VkUtils.MAT4X4_SIZE + VkUtils.PTR_SIZE * 2 + VkUtils.INT_SIZE;
    ...
    private static Pipeline createPipeline(VkCtx vkCtx, ShaderModule[] shaderModules, DescSetLayout[] descSetLayouts) {
        var vtxBuffStruct = new EmptyVtxBuffStruct();
        var buildInfo = new PipelineBuildInfo(...)
                ...
                .setPushConstRanges(
                        new PushConstRange[]{
                                new PushConstRange(VK_SHADER_STAGE_VERTEX_BIT, 0, PUSH_CONSTANTS_SIZE)
                        })
                .setDescSetLayouts(descSetLayouts);
        ...
    }
    ...
    public void render(EngCtx engCtx, VkCtx vkCtx, CmdBuffer cmdBuffer, ModelsCache modelsCache,
                       MaterialsCache materialsCache, AnimationsCache animationsCache, int currentFrame) {
        try (var stack = MemoryStack.stackPush()) {
            Scene scene = engCtx.scene();

            ShadowUtils.updateCascadeShadows(cascadeShadows[currentFrame], scene);

            VkCommandBuffer cmdHandle = cmdBuffer.getVkCommandBuffer();

            VkUtils.imageBarrier(stack, cmdHandle, colorAttachment.getImage().getVkImage(),
                    VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                    VK_PIPELINE_STAGE_2_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT,
                    VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT,
                    VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT, VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT,
                    VK_IMAGE_ASPECT_COLOR_BIT);

            vkCmdBeginRendering(cmdHandle, renderingInfo);

            vkCmdBindPipeline(cmdHandle, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline.getVkPipeline());

            int shadowMapSize = EngCfg.getInstance().getShadowMapSize();
            int width = shadowMapSize;
            int height = shadowMapSize;
            var viewport = VkViewport.calloc(1, stack)
                    .x(0)
                    .y(height)
                    .height(-height)
                    .width(width)
                    .minDepth(0.0f)
                    .maxDepth(1.0f);
            vkCmdSetViewport(cmdHandle, 0, viewport);

            var scissor = VkRect2D.calloc(1, stack)
                    .extent(it -> it.width(width).height(height))
                    .offset(it -> it.x(0).y(0));
            vkCmdSetScissor(cmdHandle, 0, scissor);

            updateProjBuffer(vkCtx, currentFrame);
            DescAllocator descAllocator = vkCtx.getDescAllocator();
            LongBuffer descriptorSets = stack.mallocLong(3)
                    .put(0, descAllocator.getDescSet(DESC_ID_PRJ, currentFrame).getVkDescriptorSet())
                    .put(1, descAllocator.getDescSet(DESC_ID_TEXT).getVkDescriptorSet())
                    .put(2, descAllocator.getDescSet(DESC_ID_MAT).getVkDescriptorSet());
            vkCmdBindDescriptorSets(cmdHandle, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline.getVkPipelineLayout(),
                    0, descriptorSets, null);

            List<Entity> entities = scene.getEntities();
            int numEntities = entities.size();
            for (int i = 0; i < numEntities; i++) {
                var entity = entities.get(i);
                VulkanModel model = modelsCache.getModel(entity.getModelId());
                List<VulkanMesh> vulkanMeshList = model.getVulkanMeshList();
                int numMeshes = vulkanMeshList.size();
                for (int j = 0; j < numMeshes; j++) {
                    var vulkanMesh = vulkanMeshList.get(j);
                    String materialId = vulkanMesh.materialId();
                    int materialIdx = materialsCache.getPosition(materialId);
                    VulkanMaterial vulkanMaterial = materialsCache.getMaterial(materialId);
                    if (vulkanMaterial == null) {
                        Logger.warn("Mesh [{}] in model [{}] does not have material", j, model.getId());
                        continue;
                    }
                    long bufferAddress = model.hasAnimations() ?
                            animationsCache.getBuffer(entity.getId(), vulkanMesh.id()).getAddress() :
                            vulkanMesh.verticesBuffer().getAddress();
                    setPushConstants(cmdHandle, entity.getModelMatrix(), bufferAddress, vulkanMesh.indicesBuffer().getAddress(),
                            materialIdx);

                    vkCmdDraw(cmdHandle, vulkanMesh.numIndices(), 1, 0, 0);
                }
            }

            vkCmdEndRendering(cmdHandle);
        }
    }

    private void setPushConstants(VkCommandBuffer cmdHandle, Float4x4 modelMatrix, long vtxAddress,
                                  long indicesAddress, int materialIdx) {
        int vtxPcSize = VkUtils.MAT4X4_SIZE + VkUtils.PTR_SIZE * 2;
        modelMatrix.storeCMAbsolute(0, pushConstBuff);
        pushConstBuff.putLong(VkUtils.MAT4X4_SIZE, vtxAddress);
        pushConstBuff.putLong(VkUtils.MAT4X4_SIZE + VkUtils.PTR_SIZE, indicesAddress);
        pushConstBuff.putInt(vtxPcSize, materialIdx);
        vkCmdPushConstants(cmdHandle, pipeline.getVkPipelineLayout(), VK_SHADER_STAGE_VERTEX_BIT, 0, pushConstBuff);
    }
    ...
}
```

## Animation render changes

We will also use buffer references in the animation compute shader (`anim_comp.glsl`):

```glsl
#version 450
#extension GL_EXT_buffer_reference : require
#extension GL_EXT_shader_explicit_arithmetic_types_int64 : require

const uint FLOATS_PER_VERTEX = 14;
const uint FLOATS_PER_WEIGHT = 8;

const uint OFFSET_POSITION  = 0;
const uint OFFSET_NORMAL    = 3;
const uint OFFSET_TANGENT   = 6;
const uint OFFSET_BITANGENT = 9;
const uint OFFSET_UV        = 12;

layout (local_size_x = 32, local_size_y = 1, local_size_z = 1) in;

layout (std430, buffer_reference) buffer FloatBuf {
    float data[];
};

layout (std430, buffer_reference) buffer MatricesBuf {
    mat4 data[];
};

layout (push_constant) uniform Pc {
    FloatBuf srcBuf;
    FloatBuf weightsBuf;
    MatricesBuf jointsBuf;
    FloatBuf dstBuf;
    uint64_t srcBuffFloatSize;
} pc;
...
```

As in the previous chapter, the shader defines named constants for the vertex/weight layout. The difference now is that the data is not
bound through descriptor sets: the `FloatBuf` and `MatricesBuf` buffer references and the push-constant block give us direct access to the
source vertices, the per-vertex weights/joint indices, the joint matrices, and the destination buffer. We pass the addresses of these
buffers as push constants, plus the source buffer size (`srcBuffFloatSize`) so we can guard against out-of-range work items:
- The buffer that will contain binding pose vertices (`srcBuf`).
- The buffer that stores weights information (`weightsBuf`).
- The buffer that stores joint transformation matrices (`jointsBuf`).
- The buffer where we will dump the transformed vertices (`dstBuf`). This buffer is the one that will be used in the scene render stage.
- The size of the vertex buffer (`srcBuffFloatSize`).

The helper functions and the skinning logic are the same as before, except they read/write through buffer references (`pc.srcBuf` /
`pc.dstBuf` / `pc.weightsBuf` / `pc.jointsBuf`):

```glsl
vec3 readVec3(uint index) {
    return vec3(pc.srcBuf.data[index], pc.srcBuf.data[index + 1], pc.srcBuf.data[index + 2]);
}

void writeVec3(uint index, vec3 value) {
    pc.dstBuf.data[index]     = value.x;
    pc.dstBuf.data[index + 1] = value.y;
    pc.dstBuf.data[index + 2] = value.z;
}

// normalize() is undefined for a zero vector, so leave those as zero
vec3 safeNormalize(vec3 v) {
    float lengthSquared = dot(v, v);
    return lengthSquared > 0.0 ? v * inversesqrt(lengthSquared) : vec3(0.0);
}

// Weighted blend of the four joint matrices. A vertex with no weights stays in bind pose.
mat4 skinMatrix(uint vertex) {
    uint base = vertex * FLOATS_PER_WEIGHT;
    mat4 skin = mat4(0.0);
    float total = 0.0;

    for (uint i = 0; i < 4; i++) {
        float weight = pc.weightsBuf.data[base + i];
        uint joint = uint(pc.weightsBuf.data[base + 4 + i]);
        skin += weight * pc.jointsBuf.data[joint];
        total += weight;
    }

    return total > 0.0 ? skin / total : mat4(1.0);
}

void main() {
    uint vertex = gl_GlobalInvocationID.x;

    // The dispatch is rounded up to a multiple of 32, so skip the extra invocations
    if (vertex >= uint(pc.srcBuffFloatSize) / FLOATS_PER_VERTEX) {
        return;
    }

    uint base = vertex * FLOATS_PER_VERTEX;

    mat4 skin = skinMatrix(vertex);
    mat3 linear = mat3(skin);
    mat3 normalMatrix = transpose(inverse(linear));

    vec4 position = skin * vec4(readVec3(base + OFFSET_POSITION), 1.0);

    writeVec3(base + OFFSET_POSITION,  position.xyz);
    writeVec3(base + OFFSET_NORMAL,    safeNormalize(normalMatrix * readVec3(base + OFFSET_NORMAL)));
    writeVec3(base + OFFSET_TANGENT,   safeNormalize(linear * readVec3(base + OFFSET_TANGENT)));
    writeVec3(base + OFFSET_BITANGENT, safeNormalize(linear * readVec3(base + OFFSET_BITANGENT)));

    pc.dstBuf.data[base + OFFSET_UV]     = pc.srcBuf.data[base + OFFSET_UV];
    pc.dstBuf.data[base + OFFSET_UV + 1] = pc.srcBuf.data[base + OFFSET_UV + 1];
}
```

The bounds check is important when using BDA to prevent accessing memory outside the source buffer (the dispatch is rounded up to a multiple
of the local work-group size). Apart from replacing descriptor-set bindings with buffer-reference addresses, the skinning algorithm is
unchanged. 

All these changes will simplify a lot the `AnimRender` class, since we do not need to create descriptor sets for all the potential buffer
combinations per animated model and animated frames. We will need to create a buffer for push constants and properly set the push constants
size when creating the pipeline:

```java
public class AnimRender {
    ...
    private static final int PUSH_CONSTANTS_SIZE = VkUtils.PTR_SIZE * 5;
    ...
    private final ByteBuffer pushConstBuff;
    ...
    public AnimRender(VkCtx vkCtx) {
        ...
        pushConstBuff = MemoryUtil.memAlloc(PUSH_CONSTANTS_SIZE);

        CompPipelineBuildInfo buildInfo = new CompPipelineBuildInfo(shaderModule, new DescSetLayout[]{},
                PUSH_CONSTANTS_SIZE);
        ...
    }
    ...
    public void cleanup(VkCtx vkCtx) {
        MemoryUtil.memFree(pushConstBuff);
        ...
    }
    ...
}
```

We do not need a descriptor set layout anymore, so remove any ocurrence of `stDescSetLayout`.

The `loadModels` method has been simplified a lot since we do not need to create descriptor sets for all the buffers, we just need to keep
the code that associates group sizes to each mesh: 

```java
public class AnimRender {
    ...
    public void loadModels(ModelsCache modelsCache) {
        var models = modelsCache.getModelsMap().values();
        for (VulkanModel vulkanModel : models) {
            if (!vulkanModel.hasAnimations()) {
                continue;
            }
            for (VulkanMesh mesh : vulkanModel.getVulkanMeshList()) {
                int vertexSize = 14 * VkUtils.FLOAT_SIZE;
                int groupSize = (int) Math.ceil(((float) mesh.verticesBuffer().getRequestedSize() / vertexSize) /
                        LOCAL_SIZE_X);
                grpSizeMap.put(mesh.id(), groupSize);
            }
        }
    }
    ...
}
```

In the `render` method, we just need to get access to the addresses of the buffers instead of binding associated descriptor sets:

```java
public class AnimRender {
    ...
    public void render(EngCtx engCtx, VkCtx vkCtx, ModelsCache modelsCache, AnimationsCache animationsCache) {
        fence.fenceWait(vkCtx);
        fence.reset(vkCtx);

        try (var stack = MemoryStack.stackPush()) {
            recordingStart(vkCtx);

            VkUtils.memoryBarrier(cmdBuffer, VK_PIPELINE_STAGE_VERTEX_INPUT_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                    0, VK_ACCESS_SHADER_WRITE_BIT, 0);

            VkCommandBuffer cmdHandle = cmdBuffer.getVkCommandBuffer();

            vkCmdBindPipeline(cmdHandle, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline.getVkPipeline());

            Scene scene = engCtx.scene();

            List<Entity> entities = scene.getEntities();
            int numEntities = entities.size();
            for (int i = 0; i < numEntities; i++) {
                var entity = entities.get(i);
                String modelId = entity.getModelId();
                VulkanModel model = modelsCache.getModel(modelId);
                EntityAnimation entityAnimation = entity.getEntityAnimation();
                if (entityAnimation == null || !model.hasAnimations()) {
                    continue;
                }
                VulkanAnimation animation = model.getVulkanAnimationList().get(entityAnimation.getAnimationIdx());
                long jointsBuffAddress = animation.frameBufferList().get(entityAnimation.getCurrentFrame()).getAddress();
                List<VulkanMesh> vulkanMeshList = model.getVulkanMeshList();
                int numMeshes = vulkanMeshList.size();
                for (int j = 0; j < numMeshes; j++) {
                    var vulkanMesh = vulkanMeshList.get(j);

                    setPushConstants(cmdHandle,
                            vulkanMesh.verticesBuffer().getAddress(),
                            vulkanMesh.weightsBuffer().getAddress(),
                            jointsBuffAddress,
                            animationsCache.getBuffer(entity.getId(), vulkanMesh.id()).getAddress(),
                            vulkanMesh.verticesBuffer().getRequestedSize() / VkUtils.FLOAT_SIZE);

                    vkCmdDispatch(cmdHandle, grpSizeMap.get(vulkanMesh.id()), 1, 1);
                }
            }
            recordingStop();

            var cmds = VkCommandBufferSubmitInfo.calloc(1, stack)
                    .sType$Default()
                    .commandBuffer(cmdBuffer.getVkCommandBuffer());
            computeQueue.submit(cmds, null, null, fence);
        }
    }
    ...
}
```

Finally, we need to pass the buffer addresses as push constants:

```java
public class AnimRender {
    ...
    private void setPushConstants(VkCommandBuffer cmdHandle, long srcBufAddress, long weightsBufAddress,
                                  long jointsBufAddress, long dstAddress, long srcBuffFloatSize) {
        int offset = 0;
        pushConstBuff.putLong(offset, srcBufAddress);
        offset += VkUtils.PTR_SIZE;
        pushConstBuff.putLong(offset, weightsBufAddress);
        offset += VkUtils.PTR_SIZE;
        pushConstBuff.putLong(offset, jointsBufAddress);
        offset += VkUtils.PTR_SIZE;
        pushConstBuff.putLong(offset, dstAddress);
        offset += VkUtils.PTR_SIZE;
        pushConstBuff.putLong(offset, srcBuffFloatSize);
        vkCmdPushConstants(cmdHandle, pipeline.getVkPipelineLayout(), VK_SHADER_STAGE_COMPUTE_BIT, 0,
                pushConstBuff);
    }
}
```

## Final changes

We still have one important change to apply: all the buffers that are passed as references need to be created with the
`VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT` usage flag. This affects the `ModelsCache` class:

```java
public class ModelsCache {
    ...
    private static TransferBuffer createIndicesBuffers(VkCtx vkCtx, MeshData meshData, DataInputStream idxInput)
            throws IOException {
        ...
        var dstBuffer = new VkBuffer(vkCtx, bufferSize,
                VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_INDEX_BUFFER_BIT | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT,
                VMA_MEMORY_USAGE_AUTO, VMA_ALLOCATION_CREATE_DEDICATED_MEMORY_BIT, 0);
        ...
    }

    private static TransferBuffer createJointMatricesBuffers(VkCtx vkCtx, AnimatedFrame frame) {
        ...
        var dstBuffer = new VkBuffer(vkCtx, bufferSize,
                VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT,
                VMA_MEMORY_USAGE_AUTO, 0, 0);
        ...
    }

    private static TransferBuffer createVerticesBuffers(VkCtx vkCtx, MeshData meshData, DataInputStream vtxInput)
            throws IOException {
        ...
        var dstBuffer = new VkBuffer(vkCtx, bufferSize,
                VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT
                        | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT, VMA_MEMORY_USAGE_AUTO, 0, 0);
        ...
    }

    private static TransferBuffer createWeightsBuffers(VkCtx vkCtx, AnimMeshData animMeshData) {
        ...
        var dstBuffer = new VkBuffer(vkCtx, bufferSize,
                VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT
                        | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT, VMA_MEMORY_USAGE_AUTO, 0, 0);
        ...
    }
    ...
}
```

These changes also affect the `AnimationsCache` class:

```java
public class AnimationsCache {
    ...
    public void loadAnimations(VkCtx vkCtx, List<Entity> entities, ModelsCache modelsCache) {
        int numEntities = entities.size();
        for (int i = 0; i < numEntities; i++) {
            var entity = entities.get(i);
            VulkanModel model = modelsCache.getModel(entity.getModelId());
            if (!model.hasAnimations()) {
                continue;
            }
            Map<String, VkBuffer> bufferList = new HashMap<>();
            entitiesAnimBuffers.put(entity.getId(), bufferList);

            List<VulkanMesh> vulkanMeshList = model.getVulkanMeshList();
            int numMeshes = vulkanMeshList.size();
            for (int j = 0; j < numMeshes; j++) {
                var vulkanMesh = vulkanMeshList.get(j);
                VkBuffer animationBuffer = new VkBuffer(vkCtx, vulkanMesh.verticesBuffer().getRequestedSize(),
                        VK_BUFFER_USAGE_VERTEX_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_SHADER_DEVICE_ADDRESS_BIT,
                        VMA_MEMORY_USAGE_AUTO, 0, 0);
                bufferList.put(vulkanMesh.id(), animationBuffer);
            }
        }
    }
}
```

Finally, we just need to update the `Render` class to adapt to the signature changes of some of the `*Render` classes methods:

```java
public class Render {
    ...
    public void init(EngCtx engCtx, InitData initData) {
        ...
        animRender.loadModels(modelsCache);
    }
    ...
    public void render(EngCtx engCtx) {
        ...
        animRender.render(engCtx, vkCtx, modelsCache, animationsCache);
        ...
    }
    ...
}
```

And that's all! I hope you will appreciate how these changes simplify code. By getting rid of descriptor sets (or at least some of them) we
already have an almost bind-less render.

[Next chapter](../chapter-19/chapter-19.md)