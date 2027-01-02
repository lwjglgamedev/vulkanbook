# Chapter 16 - Cascade Shadows

In this chapter, we will add shadows to the scene applying Cascaded Shadow Maps (CSM). This chapter applies the techniques shown by Sascha
Willems in his Vulkan examples. Specifically, it uses part of the source code for the examples related to
[cascaded shadow mapping](https://github.com/SaschaWillems/Vulkan/blob/master/examples/shadowmappingcascade) and
[deferred shadows](https://github.com/SaschaWillems/Vulkan/blob/master/examples/deferredshadows). I cannot stress enough how good the
examples provided by Sascha Willems are; you should carefully have a look at them.

You can find the complete source code for this chapter
[here](https://github.com/lwjglgamedev/vulkanbook/tree/master/booksamples/chapter-16).

## Cascade shadow mapping overview

In order to render shadows, we just need to render the scene from the light point of view creating a depth map. Later on, when rendering the
scene, we transform the coordinates of the fragment being rendered to the light view space and check its depth. If its depth is lower than
the depth stored in the depth map for those coordinates, it will mean that the fragment is not in shadows. In our case, we will be
calculating shadows for a single directional light, so when rendering the depth map we will be using an orthographic projection (you can
think about a directional light as a source which casts parallel rays from infinity. Those rays do not converge at a focal point.)

<img src="rc16-light-projection.svg" title="" alt="Light projection" data-align="center">

The problem with shadow depth maps is their resolution: we need to cover a wide area, and in order to get high quality visuals we would
need huge images to store that information. One possible solution for that is cascade shadow maps. It is based on the fact that shadows of
objects that are closer to the camera need to have a higher quality than shadows for distant objects. The approach that Cascaded Shadow Maps
(CSMs) use is to divide the view frustum into several splits. Splits closer to the camera cover a smaller amount of space whilst distant
regions cover much wider regions. CSMs use one depth map per split. For each of these splits, the depth map is rendered, adjusting the light
view and projection matrices to cover each split.

Specifically, we will use the Variance Shadow Mapping (VSM) technique to generate and calculate shadows. In previous versions,
we just computed the depth for the different shadow map cascades. This caused several artifacts which were difficult to mitigate,
such as shadow acne and peter panning. Instead of just storing the depth values we will also store the depth squared. By doing
so, and by calculating in a different way if a fragment is in shadow, we will be able to get more quality in the shadows.
For any fragment, when computing if it is in shadow or not, we will calculate the mean and the variance. We will use
Chebyshev's inequality to estimate the probability that the fragment is in shadow. We will be able to better handle hard
edges and smooth transitions.


## Rendering the depth map

We will start by creating a new package, `org.vulkanb.eng.graph.shadow`, that will hold all the code related to calculating and rendering
the shadow maps. The first class in this package will be responsible for calculating the matrices required to render the shadow maps from
the light's perspective. The class is named `CascadeData` and will store the projection view matrix (from the light's perspective) for a
specific cascade shadow split (`projViewMatrix` attribute) and the far plane distance for its ortho-projection matrix (`splitDistance`
attribute):

```java
package org.vulkanb.eng.graph.shadow;

import org.joml2.Float4x4;

public class CascadeData {

    private Float4x4 projViewMatrix;
    private float splitDistance;

    public CascadeData() {
        projViewMatrix = new Float4x4();
    }

    public Float4x4 getProjViewMatrix() {
        return projViewMatrix;
    }

    public float getSplitDistance() {
        return splitDistance;
    }

    public void setProjViewMatrix(Float4x4 projViewMatrix) {
        this.projViewMatrix = projViewMatrix;
    }

    public void setSplitDistance(float splitDistance) {
        this.splitDistance = splitDistance;
    }
}
```

The `CascadeShadows` class groups all the data defined by each shadow cascade:

```java
package org.vulkanb.eng.graph.shadow;

import org.vulkanb.eng.scene.Scene;

import java.util.*;

public class CascadeShadows {

    private final List<CascadeData> cascadeData;

    public CascadeShadows() {
        cascadeData = new ArrayList<>();
        for (int i = 0; i < Scene.SHADOW_MAP_CASCADE_COUNT; i++) {
            cascadeData.add(new CascadeData());
        }
    }

    public List<CascadeData> getCascadeData() {
        return cascadeData;
    }
}
```

The calculation of shadow cascades is done in the class `ShadowUtils`, which starts like this:

```java
package org.vulkanb.eng.graph.shadow;

import org.joml2.*;
import org.vulkanb.eng.EngCfg;
import org.vulkanb.eng.scene.*;

import java.util.List;

public class ShadowUtils {

    private static final float LAMBDA = 0.95f;
    private static final Float3 UP = new Float3(0.0f, 1.0f, 0.0f);
    private static final Float3 UP_ALT = new Float3(0.0f, 0.0f, 1.0f);

    private ShadowUtils() {
        // Utility class
    }

    // Functions are derived from Vulkan examples from Sascha Willems, and licensed under the MIT License:
    // https://github.com/SaschaWillems/Vulkan/tree/master/examples/shadowmappingcascade, which are based on
    // https://johanmedestrom.wordpress.com/2016/03/18/opengl-cascaded-shadow-maps/
    // combined with this source: https://github.com/TheRealMJP/Shadows
    public static void updateCascadeShadows(CascadeShadows cascadeShadows, Scene scene) {
        Camera camera = scene.getCamera();
        Float4x4 viewMatrix = camera.getViewMatrix();
        Projection projection = scene.getProjection();
        Float4x4 projMatrix = projection.getProjectionMatrix();
        Light[] lights = scene.getLights();
        int numLights = lights.length;
        Light dirLight = null;
        for (int i = 0; i < numLights; i++) {
            if (lights[i].isDirectional()) {
                dirLight = lights[i];
                break;
            }
        }
        if (dirLight == null) {
            throw new RuntimeException("Could not find directional light");
        }
        Float3 lightPos = dirLight.getPosition();

        float[] cascadeSplits = new float[Scene.SHADOW_MAP_CASCADE_COUNT];

        float nearClip = projection.getZNear();
        float farClip = projection.getZFar();
        float clipRange = farClip - nearClip;

        float minZ = nearClip;
        float maxZ = nearClip + clipRange;

        float range = maxZ - minZ;
        float ratio = maxZ / minZ;

        ...
    }
    ...
}
```

We start by retrieving the matrices that we will need to calculate the splits data, the view and projection matrices, the light position and
the near and far clip planes of the perspective projection we are using to render the scene. With that information we can calculate the
split distances for each of the shadow cascades:

```java
public class ShadowUtils {
    ...
    public static void updateCascadeShadows(CascadeShadows cascadeShadows, Scene scene) {
        ...
        List<CascadeData> cascadeDataList = cascadeShadows.getCascadeData();
        int numCascades = cascadeDataList.size();

        // Calculate split depths based on view camera frustum
        // Based on method presented in https://developer.nvidia.com/gpugems/GPUGems3/gpugems3_ch10.html
        for (int i = 0; i < numCascades; i++) {
            float p = (i + 1) / (float) (Scene.SHADOW_MAP_CASCADE_COUNT);
            float log = (float) (minZ * java.lang.Math.pow(ratio, p));
            float uniform = minZ + range * p;
            float d = LAMBDA * (log - uniform) + uniform;
            cascadeSplits[i] = (d - nearClip) / clipRange;
        }
        ...
    }
    ...
}
```

The algorithm used to calculate the split positions uses a logarithmic scheme to better distribute the distances. We could also use other
approaches, such as splitting the cascades evenly, or according to a pre-set proportion. The advantage of the logarithmic scheme is that it
uses less space for near view splits, achieving a higher resolution for the elements closer to the camera. You can check the
[NVIDIA article](https://developer.nvidia.com/gpugems/GPUGems3/gpugems3_ch10.html) for the math details. The `cascadeSplits` array will
have a set of values in the range [0, 1] which we will use later on to perform the required calculations to get the split distances and the
projection matrices for each cascade.

Now we define a loop to calculate all the data for the cascade splits. In that loop, we first create the frustum corners in NDC (Normalized
Device Coordinates) space. After that, we project those coordinates into world space by using the inverse of the view and perspective
matrices. Since we are using directional lights, we will use orthographic projection matrices for rendering the shadow maps; this is the
reason why we set, as the NDC coordinates, just the limits of the cube that contains the visible volume (distant objects will not be
rendered smaller, as in the perspective projection).

```java
public class ShadowUtils {
    ...
    public static void updateCascadeShadows(CascadeShadows cascadeShadows, Scene scene) {
        ...
        // Calculate orthographic projection matrix for each cascade
        float lastSplitDist = 0.0f;
        var invCam = projMatrix.mul(viewMatrix).invert();
        for (int i = 0; i < numCascades; i++) {
            float splitDist = cascadeSplits[i];

            Float3[] frustumCorners = new Float3[]{
                    new Float3(-1.0f, 1.0f, 0.0f),
                    new Float3(1.0f, 1.0f, 0.0f),
                    new Float3(1.0f, -1.0f, 0.0f),
                    new Float3(-1.0f, -1.0f, 0.0f),
                    new Float3(-1.0f, 1.0f, 1.0f),
                    new Float3(1.0f, 1.0f, 1.0f),
                    new Float3(1.0f, -1.0f, 1.0f),
                    new Float3(-1.0f, -1.0f, 1.0f),
            };

            // Project frustum corners into world space
            for (int j = 0; j < 8; j++) {
                frustumCorners[j] = invCam.transformProject(frustumCorners[j]);
            }
            ...
        }
        ...
    }
    ...
}
```

At this point, `frustumCorners` variable has the coordinates of a cube which contains the visible space, but we need the world coordinates
for this specific cascade split. Therefore, the next step is to put the cascade distances calculated at the beginning of the method into
work. We adjust the coordinates of near and far planes for this specific split according to the pre-calculated distances:

```java
public class ShadowUtils {
    ...
    public static void updateCascadeShadows(CascadeShadows cascadeShadows, Scene scene) {
        ...
        for (int i = 0; i < numCascades; i++) {
            ...
            for (int j = 0; j < 4; j++) {
                Float3 dist = frustumCorners[j + 4].sub(frustumCorners[j]);
                frustumCorners[j + 4] = frustumCorners[j].add(dist.mul(splitDist));
                frustumCorners[j] = frustumCorners[j].add(dist.mul(lastSplitDist));
            }
            ...
        }
        ...
    }
    ...
}
```

After that, we calculate the coordinates of the center of that split (still working in world coordinates), and the radius of that split:

```java
public class ShadowUtils {
    ...
    public static void updateCascadeShadows(CascadeShadows cascadeShadows, Scene scene) {
        ...
        for (int i = 0; i < numCascades; i++) {
            ...
            // Get frustum center
            var frustumCenter = new Float3(0.0f);
            for (int j = 0; j < 8; j++) {
                frustumCenter = frustumCenter.add(frustumCorners[j]);
            }
            frustumCenter = frustumCenter.div(8.0f);

            var up = UP;
            float sphereRadius = 0.0f;
            for (int j = 0; j < 8; j++) {
                float dist = frustumCorners[j].sub(frustumCenter).length();
                sphereRadius = java.lang.Math.max(sphereRadius, dist);
            }
            sphereRadius = (float) java.lang.Math.ceil(sphereRadius * 16.0f) / 16.0f;
            ...
        }
        ...
    }
    ...
}
```

With that information, we can now calculate the view matrix, from the light point of view and the orthographic projection matrix as well as
the split distance (in camera view coordinates):

```java
public class ShadowUtils {
    ...
    public static void updateCascadeShadows(CascadeShadows cascadeShadows, Scene scene) {
        ...
        for (int i = 0; i < numCascades; i++) {
            ...
            var maxExtents = new Float3(sphereRadius, sphereRadius, sphereRadius);
            var minExtents = maxExtents.mul(-1.0f);

            // Get position of the shadow camera
            var shadowCameraPos = frustumCenter.add(lightPos.mul(minExtents.z()));

            float dot = java.lang.Math.abs(lightPos.dot(up));
            if (dot == 1.0f) {
                up = UP_ALT;
            }

            var lightViewMatrix = new Float4x4().lookAt(shadowCameraPos, frustumCenter, up);
            var lightOrthoMatrix = Float4x4.makeOrtho(minExtents.x(), maxExtents.x(), minExtents.y(), maxExtents.y(),
                    0.0f, maxExtents.z() - minExtents.z(), DepthRange.ZERO_TO_ONE);

            // Stabilize shadow
            int shadowMapSize = EngCfg.getInstance().getShadowMapSize();
            Float4 shadowOrigin = lightOrthoMatrix.mul(lightViewMatrix)
                    .mul(new Float4(0.0f, 0.0f, 0.0f, 1.0f))
                    .mul(shadowMapSize / 2.0f);
            Float4 roundOffset = shadowOrigin.round().sub(shadowOrigin).mul(2.0f / shadowMapSize);
            lightOrthoMatrix = lightOrthoMatrix
                    .withM03(lightOrthoMatrix.m03() + roundOffset.x())
                    .withM13(lightOrthoMatrix.m13() + roundOffset.y());

            // Store split distance and matrix in cascade
            CascadeData cascadeData = cascadeDataList.get(i);
            cascadeData.setSplitDistance((nearClip + splitDist * clipRange) * -1.0f);
            cascadeData.setProjViewMatrix(lightOrthoMatrix.mul(lightViewMatrix));

            lastSplitDist = cascadeSplits[i];
        }
        ...
    }
    ...
}
```

The next step is to create a new class that will control the rendering of the shadow maps. The class will be named `ShadowRender` and will
render the scene from the light point of view for each shadow split. That information will be stored as a depth map, which in our
case, will be a multi-layered image. One approach to achieve this is to render the scene, from the light point of view for each of the
cascades individually. We would be rendering the scene as many times as cascade splits we have, storing the depth information for each
split in a layer. We can do this much better: by using Vulkan's *multiview* feature, we can submit the drawing commands for the scene
elements once and render into all the cascade layers using a single render call. Multiview is enabled at device creation time through
`VkPhysicalDeviceVulkan11Features.multiview`, and activated by setting a `viewMask` on both the graphics pipeline
(`VkPipelineRenderingCreateInfo`) and the dynamic rendering info (`VkRenderingInfo`). The mask has one bit per view, so for three cascade
splits we use `0x7` (binary `111`); each set bit corresponds to one layer of the layered attachments. In the vertex shader, the built-in
`gl_ViewIndex` indicates which view is being rendered, allowing us to select the projection-view matrix for that cascade. Therefore, we do
not need a geometry shader or to duplicate the draw commands: we keep using the usual vertex-fragment shader pair as in previous chapters.

The `ShadowRender` class starts like this:

```java
package org.vulkanb.eng.graph.shadow;

import org.joml2.Float4x4;
import org.lwjgl.system.*;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.*;
import org.tinylog.Logger;
import org.vulkanb.eng.*;
import org.vulkanb.eng.graph.*;
import org.vulkanb.eng.graph.scn.VtxBuffStruct;
import org.vulkanb.eng.graph.vk.*;
import org.vulkanb.eng.scene.*;

import java.nio.*;
import java.util.*;

import static org.lwjgl.vulkan.VK13.*;

public class ShadowRender {

    public static final int DEPTH_FORMAT = VK_FORMAT_D32_SFLOAT;
    private static final int ATT_FORMAT = VK_FORMAT_R32G32_SFLOAT;
    private static final String DESC_ID_MAT = "SHADOW_DESC_ID_MAT";
    private static final String DESC_ID_PRJ = "SHADOW_DESC_ID_PRJ";
    private static final String DESC_ID_TEXT = "SHADOW_SCN_DESC_ID_TEXT";
    private static final String FRAGMENT_SHADER_FILE_GLSL = "resources/shaders/shadow_frg.glsl";
    private static final String FRAGMENT_SHADER_FILE_SPV = FRAGMENT_SHADER_FILE_GLSL + ".spv";
    private static final int PUSH_CONSTANTS_SIZE = VkUtils.MAT4X4_SIZE + VkUtils.INT_SIZE;
    private static final String VERTEX_SHADER_FILE_GLSL = "resources/shaders/shadow_vtx.glsl";
    private static final String VERTEX_SHADER_FILE_SPV = VERTEX_SHADER_FILE_GLSL + ".spv";
    private static final int VIEW_MASK = (int) ((1L << Scene.SHADOW_MAP_CASCADE_COUNT) - 1);

    private final CascadeShadows[] cascadeShadows;
    private final VkClearValue clrValueColor;
    private final VkClearValue clrValueDepth;
    private final Attachment colorAttachment;
    private final VkRenderingAttachmentInfo.Buffer colorAttachmentInfo;
    private final Attachment depthAttachment;
    private final VkRenderingAttachmentInfo depthAttachmentInfo;
    private final DescSetLayout descLayoutFrgStorage;
    private final Pipeline pipeline;
    private final VkBuffer[] prjBuffers;
    private final DescSetLayout prjDescSetLayout;
    private final ByteBuffer pushConstBuff;
    private final VkRenderingInfo renderingInfo;
    private final ShadowRenderSpecConsts shadowSpecConsts;
    private final DescSetLayout textDescSetLayout;
    private final TextureSampler textureSampler;

    public ShadowRender(VkCtx vkCtx) {
        clrValueDepth = VkClearValue.calloc();
        clrValueDepth.depthStencil(d -> d.depth(1.0f));

        clrValueColor = VkClearValue.calloc();
        clrValueColor.color(c -> c.float32(0, 1.0f).float32(1, 1.0f));

        depthAttachment = createDepthAttachment(vkCtx);
        depthAttachmentInfo = createDepthAttachmentInfo(depthAttachment, clrValueDepth);

        colorAttachment = createColorAttachment(vkCtx);
        colorAttachmentInfo = createColorAttachmentInfo(colorAttachment, clrValueColor);

        pushConstBuff = MemoryUtil.memAlloc(PUSH_CONSTANTS_SIZE);

        shadowSpecConsts = new ShadowRenderSpecConsts();

        renderingInfo = createRenderInfo(colorAttachmentInfo, depthAttachmentInfo);
        ShaderModule[] shaderModules = createShaderModules(vkCtx, shadowSpecConsts);

        prjDescSetLayout = new DescSetLayout(vkCtx, new DescSetLayout.LayoutInfo(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 0, 1,
                VK_SHADER_STAGE_VERTEX_BIT));

        long buffSize = (long) VkUtils.MAT4X4_SIZE * Scene.SHADOW_MAP_CASCADE_COUNT;
        prjBuffers = VkUtils.createHostVisibleBuffs(vkCtx, buffSize, VkUtils.MAX_IN_FLIGHT,
                VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, DESC_ID_PRJ, prjDescSetLayout);

        descLayoutFrgStorage = new DescSetLayout(vkCtx, new DescSetLayout.LayoutInfo(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,
                0, 1, VK_SHADER_STAGE_FRAGMENT_BIT));

        var textureSamplerInfo = new TextureSamplerInfo(VK_SAMPLER_ADDRESS_MODE_REPEAT,
                VK_BORDER_COLOR_INT_OPAQUE_BLACK, TextureCache.MAX_MIP_LEVELS, true);
        textureSampler = new TextureSampler(vkCtx, textureSamplerInfo);
        textDescSetLayout = new DescSetLayout(vkCtx, new DescSetLayout.LayoutInfo(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER,
                0, TextureCache.MAX_TEXTURES, VK_SHADER_STAGE_FRAGMENT_BIT));

        pipeline = createPipeline(vkCtx, shaderModules, new DescSetLayout[]{prjDescSetLayout, textDescSetLayout,
                descLayoutFrgStorage});
        Arrays.asList(shaderModules).forEach(s -> s.cleanup(vkCtx));

        cascadeShadows = new CascadeShadows[VkUtils.MAX_IN_FLIGHT];
        for (int i = 0; i < VkUtils.MAX_IN_FLIGHT; i++) {
            cascadeShadows[i] = new CascadeShadows();
        }
    }
    ...
}
```

We will use two attachments in this case:
- One attachment for depth testing, as in the `ScnRender` class. This attachment has `VK_FORMAT_D32_SFLOAT` and we will not
need to store its contents after we have finished the shadow render stage.
- One attachment that will store depth and depth squared values. This attachment will be used in the lighting phase to calculate
if fragments are in shadow. We will handle this as a color attachment using the format `VK_FORMAT_R32G32_SFLOAT`. We will
refer to this attachment as the VSM attachment.

The rest of the code is quite similar to the other render classes defined before: we create the attachments, shaders,
descriptor sets associated to the uniforms / buffers used in the shader and the pipeline. We need to define a constant in the `Scene` class
to set up the maximum number of cascade shadow maps:

```java
public class Scene {
    ...
    public static final int SHADOW_MAP_CASCADE_COUNT = 3;
    ...
}
```

Let's review the methods used in the constructor:

```java
public class ShadowRender {
    ...
    private static Attachment createColorAttachment(VkCtx vkCtx) {
        int shadowMapSize = EngCfg.getInstance().getShadowMapSize();
        return new Attachment(vkCtx, shadowMapSize, shadowMapSize,
                ATT_FORMAT, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT, Scene.SHADOW_MAP_CASCADE_COUNT);
    }

    private static VkRenderingAttachmentInfo.Buffer createColorAttachmentInfo(Attachment srcAttachment, VkClearValue clearValue) {
        return VkRenderingAttachmentInfo.calloc(1)
                .sType$Default()
                .imageView(srcAttachment.getImageView().getVkImageView())
                .imageLayout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)
                .loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR)
                .storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                .clearValue(clearValue);
    }

    private static Attachment createDepthAttachment(VkCtx vkCtx) {
        int shadowMapSize = EngCfg.getInstance().getShadowMapSize();
        return new Attachment(vkCtx, shadowMapSize, shadowMapSize,
                DEPTH_FORMAT, VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT, Scene.SHADOW_MAP_CASCADE_COUNT);
    }

    private static VkRenderingAttachmentInfo createDepthAttachmentInfo(Attachment depthAttachment, VkClearValue clearValue) {
        return VkRenderingAttachmentInfo.calloc()
                .sType$Default()
                .imageView(depthAttachment.getImageView().getVkImageView())
                .imageLayout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL)
                .loadOp(VK_ATTACHMENT_LOAD_OP_CLEAR)
                .storeOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                .clearValue(clearValue);
    }

    private static Pipeline createPipeline(VkCtx vkCtx, ShaderModule[] shaderModules, DescSetLayout[] descSetLayouts) {
        var vtxBuffStruct = new VtxBuffStruct();
        var buildInfo = new PipelineBuildInfo(shaderModules, vtxBuffStruct.getVi(), new int[]{ATT_FORMAT})
                .setDepthFormat(DEPTH_FORMAT)
                .setPushConstRanges(
                        new PushConstRange[]{
                                new PushConstRange(VK_SHADER_STAGE_VERTEX_BIT, 0, PUSH_CONSTANTS_SIZE)
                        })
                .setDescSetLayouts(descSetLayouts)
                .setDepthClamp(vkCtx.getDevice().getDepthClamp())
                .setViewMask(VIEW_MASK);
        var pipeline = new Pipeline(vkCtx, buildInfo);
        vtxBuffStruct.cleanup();
        return pipeline;
    }

    private static VkRenderingInfo createRenderInfo(VkRenderingAttachmentInfo.Buffer colorAttachmentInfo,
                                                    VkRenderingAttachmentInfo depthAttachments) {
        var result = VkRenderingInfo.calloc().sType$Default();
        try (var stack = MemoryStack.stackPush()) {
            int shadowMapSize = EngCfg.getInstance().getShadowMapSize();
            VkExtent2D extent = VkExtent2D.calloc(stack);
            extent.width(shadowMapSize);
            extent.height(shadowMapSize);
            var renderArea = VkRect2D.calloc(stack).extent(extent);
            result.renderArea(renderArea)
                    .layerCount(1)
                    .pColorAttachments(colorAttachmentInfo)
                    .pDepthAttachment(depthAttachments)
                    .viewMask(VIEW_MASK);
        }
        return result;
    }

    private static ShaderModule[] createShaderModules(VkCtx vkCtx, ShadowRenderSpecConsts shadowSpecConsts) {
        if (EngCfg.getInstance().isShaderRecompilation()) {
            ShaderCompiler.compileShaderIfChanged(VERTEX_SHADER_FILE_GLSL, Shaderc.shaderc_glsl_vertex_shader);
            ShaderCompiler.compileShaderIfChanged(FRAGMENT_SHADER_FILE_GLSL, Shaderc.shaderc_glsl_fragment_shader);
        }
        return new ShaderModule[]{
                new ShaderModule(vkCtx, VK_SHADER_STAGE_VERTEX_BIT, VERTEX_SHADER_FILE_SPV, shadowSpecConsts.getSpecInfo()),
                new ShaderModule(vkCtx, VK_SHADER_STAGE_FRAGMENT_BIT, FRAGMENT_SHADER_FILE_SPV, null),
        };
    }
    ...
}
```

We create the color attachment that will store depth and depth-squared values in `createColorAttachment`. In this case
it will be a single image with as many layers as there are shadow cascades. The size of these images will not depend
on the screen size, it will be a configurable value. We will later on see how this affects the attachment creation.
The depth attachment used for depth testing is created in the method `createDepthAttachment`, where the same considerations
about layers and size apply. The rest of the methods to create attachment information, render information, and the shaders and pipeline
are quite similar. In this case, we are using two shader modules for vertex and fragment shading. Both the pipeline
(`createPipeline`, through `PipelineBuildInfo.setViewMask`) and the rendering info (`createRenderInfo`) must use the
same `VIEW_MASK` so that multiview rendering is activated and views `0` to `2` map to the three layers of the
attachments. Note that when `viewMask` is non-zero, `layerCount` in `VkRenderingInfo` is ignored; it is the number
of layers in the attachment image views (created by `Attachment`) that must cover the highest set bit in the mask.
We need to store the VSM color attachment, this is why we use `VK_ATTACHMENT_STORE_OP_STORE`, because we will sample it while applying lights.

The `ShadowRender` class also defines a `cleanup` method to free the resources and some getters to retrieve the shadow (VSM) attachment and
the cascade shadows.

```java
public class ShadowRender {
    ...
    public void cleanup(VkCtx vkCtx) {
        pipeline.cleanup(vkCtx);
        prjDescSetLayout.cleanup(vkCtx);
        descLayoutFrgStorage.cleanup(vkCtx);
        textDescSetLayout.cleanup(vkCtx);
        textureSampler.cleanup(vkCtx);
        Arrays.asList(prjBuffers).forEach(b -> b.cleanup(vkCtx));
        shadowSpecConsts.cleanup();
        renderingInfo.free();
        depthAttachmentInfo.free();
        depthAttachment.cleanup(vkCtx);
        colorAttachmentInfo.free();
        colorAttachment.cleanup(vkCtx);
        MemoryUtil.memFree(pushConstBuff);
        clrValueColor.free();
        clrValueDepth.free();
    }

    public CascadeShadows getCascadeShadows(int currentFrame) {
        return cascadeShadows[currentFrame];
    }

    public Attachment getShadowAttachment() {
        return colorAttachment;
    }
    ...
}
```

We will also provide a method to load material information, that is, to create associated descriptor sets to be able to access the materials
buffer. We need this in order to prevent rendering depth information for transparent objects. This will be done in the `loadMaterials`
method:

```java
public class ShadowRender {
    ...
    public void loadMaterials(VkCtx vkCtx, MaterialsCache materialsCache, TextureCache textureCache) {
        DescAllocator descAllocator = vkCtx.getDescAllocator();
        Device device = vkCtx.getDevice();
        DescSet descSet = descAllocator.addDescSet(device, DESC_ID_MAT, descLayoutFrgStorage);
        DescSetLayout.LayoutInfo layoutInfo = descLayoutFrgStorage.getLayoutInfo();
        var buffer = materialsCache.getMaterialsBuffer();
        descSet.setBuffer(device, buffer, buffer.getRequestedSize(), layoutInfo.binding(), layoutInfo.descType());

        List<ImageView> imageViews = textureCache.getImageViews();
        descSet = vkCtx.getDescAllocator().addDescSet(device, DESC_ID_TEXT, textDescSetLayout);
        descSet.setImagesArr(device, imageViews, textureSampler, 0);
    }
    ...
}
```

Let's examine now the `render` method which renders the scene to generate the depth maps:

```java
public class ShadowRender {
    ...
    public void render(EngCtx engCtx, VkCtx vkCtx, CmdBuffer cmdBuffer, ModelsCache modelsCache,
                       MaterialsCache materialsCache, int currentFrame) {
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
            VkUtils.imageBarrier(stack, cmdHandle, depthAttachment.getImage().getVkImage(),
                    VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_DEPTH_ATTACHMENT_OPTIMAL,
                    VK_PIPELINE_STAGE_2_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_2_LATE_FRAGMENT_TESTS_BIT,
                    VK_PIPELINE_STAGE_2_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_2_LATE_FRAGMENT_TESTS_BIT,
                    VK_ACCESS_2_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT, VK_ACCESS_2_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_2_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT,
                    VK_IMAGE_ASPECT_DEPTH_BIT);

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

            LongBuffer vertexBuffer = stack.mallocLong(1);
            LongBuffer offsets = stack.mallocLong(1).put(0, 0L);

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
                    setPushConstants(cmdHandle, entity.getModelMatrix(), materialIdx);
                    vertexBuffer.put(0, vulkanMesh.verticesBuffer().getBuffer());

                    vkCmdBindVertexBuffers(cmdHandle, 0, vertexBuffer, offsets);
                    vkCmdBindIndexBuffer(cmdHandle, vulkanMesh.indicesBuffer().getBuffer(), 0, VK_INDEX_TYPE_UINT32);
                    vkCmdDrawIndexed(cmdHandle, vulkanMesh.numIndices(), 1, 0, 0, 0);
                }
            }

            vkCmdEndRendering(cmdHandle);
        }
    }
    ...
}
```

The method is quite similar to the one used in the `ScnRender` class, with the following differences:

- We update cascade shadow maps information.
- We do not need to render opaque elements before transparent ones since we will not be using blending, we will just discard fragments below
a certain transparent threshold.
- We need to set up an image barrier over the VSM attachment image. We need to wait for any previous command in the output
color stage to finish, and we need to ensure that the image is in the `VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL` layout.
We do not need to set up a barrier for the depth attachment since its contents will not be stored; we just use it
for depth testing as in the scene render stage.

We will need two methods to set up push constants and upload cascade shadow projection matrices:
```java
public class ShadowRender {
    ...
    private void setPushConstants(VkCommandBuffer cmdHandle, Float4x4 modelMatrix, int materialIdx) {
        modelMatrix.storeCMAbsolute(0, pushConstBuff);
        pushConstBuff.putInt(VkUtils.MAT4X4_SIZE, materialIdx);
        vkCmdPushConstants(cmdHandle, pipeline.getVkPipelineLayout(), VK_SHADER_STAGE_VERTEX_BIT, 0, pushConstBuff);
    }

    private void updateProjBuffer(VkCtx vkCtx, int currentFrame) {
        int offset = 0;
        List<CascadeData> cascadeDataList = cascadeShadows[currentFrame].getCascadeData();
        int numCascades = cascadeDataList.size();
        VkBuffer vkBuffer = prjBuffers[currentFrame];
        long mappedMemory = vkBuffer.map(vkCtx);
        ByteBuffer buff = MemoryUtil.memByteBuffer(mappedMemory, (int) vkBuffer.getRequestedSize());
        for (int i = 0; i < numCascades; i++) {
            CascadeData cascadeData = cascadeDataList.get(i);
            cascadeData.getProjViewMatrix().storeCMAbsolute(offset, buff);
            offset += VkUtils.MAT4X4_SIZE;
        }
        vkBuffer.unMap(vkCtx);
    }
}
```

Since the image used to update shadow maps does not depend on the screen size, we do not need to provide a `resize` method.

The vertex shader (`shadow_vtx.glsl`) applies the model matrix, passed as a push constant, to transform the input coordinates. It also
forwards the texture coordinates and the material index to the fragment shader. Since we render with multiview, we enable the
`GL_EXT_multiview` extension and use the built-in `gl_ViewIndex` to select the projection-view matrix of the current cascade from a
storage buffer. The cascade count is passed as a specialization constant so that it stays in sync with `Scene.SHADOW_MAP_CASCADE_COUNT`:

```glsl
#version 450
#extension GL_EXT_multiview : enable

layout (constant_id = 0) const int SHADOW_MAP_CASCADE_COUNT = 3;

layout(location = 0) in vec3 entityPos;
layout(location = 1) in vec3 entityNormal;
layout(location = 2) in vec3 entityTangent;
layout(location = 3) in vec3 entityBitangent;
layout(location = 4) in vec2 entityTextCoords;

layout(push_constant) uniform matrices {
    mat4 modelMatrix;
    uint materialIdx;
} push_constants;

layout (location = 0) out vec2 outTextCoord;
layout (location = 1) out flat uint outMaterialIdx;

layout(set = 0, binding = 0) readonly buffer ProjUniforms {
    mat4 projViewMatrices[];
} projUniforms;

void main()
{
    outTextCoord   = entityTextCoords;
    outMaterialIdx = push_constants.materialIdx;

    vec4 worldPos = push_constants.modelMatrix * vec4(entityPos, 1.0f);
    gl_Position = projUniforms.projViewMatrices[gl_ViewIndex] * worldPos;
}
```

The specialization constant is supplied by the `ShadowRenderSpecConsts` helper, which writes `Scene.SHADOW_MAP_CASCADE_COUNT` to constant
ID `0` when creating the vertex shader module:

```java
public class ShadowRenderSpecConsts {
    ...
    public ShadowRenderSpecConsts() {
        data = MemoryUtil.memAlloc(VkUtils.INT_SIZE);
        data.putInt(Scene.SHADOW_MAP_CASCADE_COUNT);
        data.flip();

        specEntryMap = VkSpecializationMapEntry.calloc(1);
        specEntryMap.get(0)
                .constantID(0)
                .size(VkUtils.INT_SIZE)
                .offset(0);

        specInfo = VkSpecializationInfo.calloc();
        specInfo.pData(data)
                .pMapEntries(specEntryMap);
    }
    ...
}
```

In `ShadowRender`, the `VIEW_MASK` is computed as `(1L << Scene.SHADOW_MAP_CASCADE_COUNT) - 1`. For three cascades, this yields `0x7`
(bits 0, 1 and 2 set), so a single draw call writes into layers 0, 1 and 2 of the layered VSM and depth attachments. For each active bit,
the GPU executes the vertex shader with `gl_ViewIndex` set to that view index (from `0` to `SHADOW_MAP_CASCADE_COUNT - 1`), letting us pick
the right projection-view matrix from the storage buffer filled by `updateProjBuffer`. No geometry shader is needed, and we do not have to
record the draw commands once per cascade: the `viewMask` drives the whole process. If you change `Scene.SHADOW_MAP_CASCADE_COUNT`, the
`VIEW_MASK`, the specialization constant and the attachments all adapt accordingly.

The fragment shader, `shadow_frg.glsl`, is defined like this:
```glsl
#version 450

// Keep in sync manually with Java code
const int MAX_TEXTURES = 100;

layout (location = 0) in vec2 inTextCoords;
layout (location = 1) in flat uint inMaterialIdx;

layout (location = 0) out vec2 outFragColor;

struct Material {
    vec4 diffuseColor;
    uint hasTexture;
    uint textureIdx;
    uint hasNormalMap;
    uint normalMapIdx;
    uint hasRoughMap;
    uint roughMapIdx;
    float roughnessFactor;
    float metallicFactor;
};

layout (set = 1, binding = 0) uniform sampler2D textSampler[MAX_TEXTURES];
layout (set = 2, binding = 0) readonly buffer MaterialUniform {
    Material materials[];
} matUniform;

void main()
{
    Material material = matUniform.materials[inMaterialIdx];
    vec4 albedo;
    if (material.hasTexture == 1) {
        albedo = texture(textSampler[material.textureIdx], inTextCoords);
    } else {
        albedo = material.diffuseColor;
    }
    if (albedo.a < 0.5) {
        discard;
    }

    float depth = gl_FragCoord.z;
    float moment1 = depth;
    float moment2 = depth * depth;

    // Adjust moments to avoid light bleeding
    float dx = dFdx(depth);
    float dy = dFdy(depth);
    moment2 += 0.25 * (dx * dx + dy * dy);

    outFragColor = vec2(moment1, moment2);
}
```

As you can see, we use the texture coordinates to check the level of transparency of the fragment and discard the ones below `0.5`. By doing
so, we will control that transparent fragments will not cast any shadow. Keep in mind that if you do not need to support transparent
elements, you can remove this check. In the shader, we dump the depth and depth squared values as a result. We adjust depth squared a
little bit to avoid light bleeding effects. These effects may occur if the attachment is blurred or downsampled. Light bleeding
occurs when Chebyshev's inequality, used in the light phase, overestimates the visibility probability due to incorrect variance
from filtering. If we add a term proportional to the local depth variation, we compensate interpolation errors. The `dFdx` and `dFdy`
functions calculate how much the depth changes horizontally (dx) or vertically (dy), respectively. You can check all the details behind VSM
in this [article](https://developer.nvidia.com/gpugems/gpugems3/part-ii-light-and-shadows/chapter-8-summed-area-variance-shadow-maps).

We have modified the `Attachment` class to be able to set up the image layers:

```java
public class Attachment {
    ...
    public Attachment(VkCtx vkCtx, int width, int height, int format, int usage, int layers) {
        ...
        if (layers > 0) {
            imageData.arrayLayers(layers);
        }
        image = new Image(vkCtx, imageData);

        var imageViewData = new ImageView.ImageViewData().format(image.getFormat()).aspectMask(aspectMask);
        if (layers > 1) {
            imageViewData.viewType(VK_IMAGE_VIEW_TYPE_2D_ARRAY);
            imageViewData.layerCount(layers);
        }
        imageView = new ImageView(vkCtx.getDevice(), image.getVkImage(), imageViewData, depthAttachment);
    }
    ...
}
```

## Changes in light stage

Prior to reviewing the changes in the `LightRender` class, we will examine the changes in the shaders so we can better understand the
modifications required in that class. The vertex shader (`light_vtx.glsl`) does not need to be modified at all, the changes will affect the
fragment shader (`light_frg.glsl`). Let's dissect the changes. First, we will define a set of specialization constants:

```glsl
...
layout (constant_id = 0) const int SHADOW_MAP_CASCADE_COUNT = 3;
layout (constant_id = 1) const int DEBUG_SHADOWS = 0;
...
```

Description of the constants:

- `SHADOW_MAP_CASCADE_COUNT`: It will hold the number of splits we are going to have.
- `DEBUG_SHADOWS`: This will control if we apply a color to the fragments to identify the cascade split to which they will be assigned (it
will need to have the value `1` to activate this).

We will also need to pass cascade shadows information along with the view matrix to determine how shadows affect the final fragment color:

```glsl
...
layout(set = 0, binding = 4) uniform sampler2DArray shadowSampler;
...
struct CascadeShadow {
    mat4 projViewMatrix;
    vec4 splitDistance;
};
...
layout(set = 2, binding = 0) readonly buffer Shadows {
    CascadeShadow cascadeshadows[];
} shadows;
layout(scalar, set = 3, binding = 0) uniform SceneInfo {
    vec3 camPos;
    float ambientLightIntensity;
    vec3 ambientLightColor;
    uint numLights;
    mat4 viewMatrix;
} sceneInfo;
```

We will create a new function, named `calcVisibility`, which given a world position and a cascade split index, will return a shadow factor
that will be applied to the final fragment color. If the fragment is not affected by a shadow, the result will be `1`, if it is, it will be
`0`. This function will use Chebyshev's inequality, defined in the `chebyshevUpperBound` function.

```glsl
float chebyshevUpperBound(vec2 moments, float t) {
    // Surface is fully lit if the current fragment is before the light occluder
    if (t <= moments.x)
    return 1.0;

    // Compute variance
    float variance = moments.y - (moments.x * moments.x);
    variance = max(variance, 0.00002); // Small epsilon to avoid divide by zero

    // Compute probabilistic upper bound
    float d = t - moments.x;
    float p_max = variance / (variance + d * d);

    // Reduce light bleeding
    p_max = smoothstep(0.2, 1.0, p_max);

    return p_max;
}

float calcVisibility(vec4 worldPosition, uint cascadeIndex) {
    vec4 shadowMapPosition = shadows.cascadeshadows[cascadeIndex].projViewMatrix * worldPosition;

    vec2 uv = vec2(shadowMapPosition.x * 0.5 + 0.5, (-shadowMapPosition.y) * 0.5 + 0.5);
    float depth = shadowMapPosition.z;
    vec2 moments = texture(shadowSampler, vec3(uv, cascadeIndex)).rg;

    float visibility = chebyshevUpperBound(moments, depth);
    return visibility;
}
```

This function transforms from world space to the NDC space of the directional light, for a specific cascade split, using its orthographic
projection. That is, we multiply world space by the projection view matrix of the specified cascade split. After that, we need to transform
those coordinates to texture coordinates (that are in the range [0, 1], starting at the top left corner). With that information, we check if
it is affected by shadow or not by calling the `chebyshevUpperBound` function.

The `main` function is defined like this:

```glsl
void main() {
    vec3 albedo    = texture(albedoSampler, inTextCoord).rgb;
    vec3 normal    = texture(normalsSampler, inTextCoord).rgb;
    vec4 worldPosW = texture(posSampler, inTextCoord);
    vec3 worldPos  = worldPosW.xyz;
    vec3 pbr       = texture(pbrSampler, inTextCoord).rgb;

    float roughness = pbr.g;
    float metallic  = pbr.b;

    if (dot(normal, normal) == 0.0) {
        outFragColor = vec4(albedo, 1.0);
        return;
    }
    vec3 N = normalize(normal);
    vec3 V = normalize(sceneInfo.camPos - worldPos);


    vec3 F0 = vec3(0.04);
    F0 = mix(F0, albedo, metallic);

    uint cascadeIndex = 0;
    vec4 viewPos = sceneInfo.viewMatrix * vec4(worldPos, 1.0);
    for (uint i = 0; i < SHADOW_MAP_CASCADE_COUNT - 1; ++i) {
        if (viewPos.z < shadows.cascadeshadows[i].splitDistance.x) {
            cascadeIndex = i + 1;
        }
    }
    float shadow = calcVisibility(vec4(worldPos, 1), cascadeIndex);

    vec3 Lo = vec3(0.0);
    for (uint i = 0; i < sceneInfo.numLights; i++) {
        Light light = lights.lights[i];
        if (light.directional == 1) {
            Lo += shadow * calculateDirectionalLight(light, V, N, F0, albedo, metallic, roughness);
        } else {
            Lo += calculatePointLight(light, worldPos, V, N, F0, albedo, metallic, roughness);
        }
    }
    vec3 ambient = sceneInfo.ambientLightColor * albedo * sceneInfo.ambientLightIntensity;
    outFragColor = vec4(Lo + ambient, 1.0f);

    if (DEBUG_SHADOWS == 1) {
        switch (cascadeIndex) {
            case 0:
                outFragColor.rgb *= vec3(1.0f, 0.25f, 0.25f);
                break;
            case 1:
                outFragColor.rgb *= vec3(0.25f, 1.0f, 0.25f);
                break;
            case 2:
                outFragColor.rgb *= vec3(0.25f, 0.25f, 1.0f);
                break;
            default:
                outFragColor.rgb *= vec3(1.0f, 1.0f, 0.25f);
                break;
        }
    }
}
```

Basically, we iterate over the cascade shadow splits to select the one that matches the view distance and use that index. With that
information we invoke the `calcVisibility` function. Finally, if the debug mode is activated we apply a color to that fragment to identify
the cascades we are using.

Before examining the changes in the `LightRender` class we will create a new class named `LightSpecConsts` which will create the required
structures that will hold specialization constants information. The class is defined like this:

```java
package org.vulkanb.eng.graph.light;

import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;
import org.vulkanb.eng.EngCfg;
import org.vulkanb.eng.graph.vk.VkUtils;
import org.vulkanb.eng.scene.Scene;

import java.nio.ByteBuffer;

public class LightSpecConsts {

    private final ByteBuffer data;
    private final VkSpecializationMapEntry.Buffer specEntryMap;
    private final VkSpecializationInfo specInfo;

    public LightSpecConsts() {
        var engCfg = EngCfg.getInstance();
        data = MemoryUtil.memAlloc(VkUtils.INT_SIZE * 2);
        data.putInt(Scene.SHADOW_MAP_CASCADE_COUNT);
        data.putInt(engCfg.isShadowDebug() ? 1 : 0);
        data.flip();

        specEntryMap = VkSpecializationMapEntry.calloc(2);
        int offset = 0;
        int pos = 0;
        int size = VkUtils.INT_SIZE;
        specEntryMap.get(pos)
                .constantID(pos)
                .size(size)
                .offset(offset);
        offset += size;
        pos++;

        size = VkUtils.INT_SIZE;
        specEntryMap.get(pos)
                .constantID(pos)
                .size(size)
                .offset(offset);

        specInfo = VkSpecializationInfo.calloc();
        specInfo.pData(data)
                .pMapEntries(specEntryMap);
    }

    public void cleanup() {
        MemoryUtil.memFree(specEntryMap);
        specInfo.free();
        MemoryUtil.memFree(data);
    }

    public VkSpecializationInfo getSpecInfo() {
        return specInfo;
    }
}
```

First, we create a buffer that will hold the specialization constants data, which will be the number of cascade shadows and the
debug flag. We need to create one `VkSpecializationMapEntry` for each specialization constant. The `VkSpecializationMapEntry` defines the
numerical identifier used by the constant, the size of the data and the offset in the buffer that holds the data for all the constants. With
all that information, we create the `VkSpecializationInfo` structure.

Now we can examine the changes in the `LightRender` class. First, we will create new attributes for the specialization constants and the
cascade shadows data (we will need one buffer per frame in flight in this case to be able to update it in each frame). This will require new
descriptor sets. We will also need more space for scene information:

```java
public class LightRender {
    ...
    private static final String DESC_ID_SHADOW_MATRICES = "LIGHT_DESC_ID_SHADOW_MATRICES";
    ...
    private final LightSpecConsts lightSpecConsts;
    ...
    private final VkBuffer[] shadowMatrices;
    ...
    public LightRender(VkCtx vkCtx, List<Attachment> attachments) {
        ...
        lightSpecConsts = new LightSpecConsts();
        ShaderModule[] shaderModules = createShaderModules(vkCtx, lightSpecConsts);
        ...
        DescSetLayout.LayoutInfo[] descSetLayouts = new DescSetLayout.LayoutInfo[numAttachments + 1];
        for (int i = 0; i < numAttachments + 1; i++) {
            descSetLayouts[i] = new DescSetLayout.LayoutInfo(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, i, 1, VK_SHADER_STAGE_FRAGMENT_BIT);
        }
        attDescSetLayout = new DescSetLayout(vkCtx, descSetLayouts);
        ...
        buffSize = VkUtils.VEC3_SIZE * 2 + VkUtils.FLOAT_SIZE + VkUtils.INT_SIZE + VkUtils.MAT4X4_SIZE;
        sceneBuffs = VkUtils.createHostVisibleBuffs(vkCtx, buffSize, VkUtils.MAX_IN_FLIGHT,
                VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, DESC_ID_SCENE, sceneDescSetLayout);

        shadowMatrices = createShadowMatBuffers(vkCtx, storageDescSetLayout);

        pipeline = createPipeline(vkCtx, shaderModules, new DescSetLayout[]{attDescSetLayout, storageDescSetLayout,
                storageDescSetLayout, sceneDescSetLayout});
        ...
    }
    ...
    private static Attachment createColorAttachment(VkCtx vkCtx) {
        ...
        return new Attachment(vkCtx, swapChainExtent.width(), swapChainExtent.height(),
                COLOR_FORMAT, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT, 1);
    }
    ...
    private static ShaderModule[] createShaderModules(VkCtx vkCtx, LightSpecConsts lightSpecConsts) {
        boolean compile = EngCfg.getInstance().isShaderRecompilation()
                || !new java.io.File(VERTEX_SHADER_FILE_SPV).exists()
                || !new java.io.File(FRAGMENT_SHADER_FILE_SPV).exists();
        if (compile) {
            ShaderCompiler.compileShaderIfChanged(VERTEX_SHADER_FILE_GLSL, Shaderc.shaderc_glsl_vertex_shader);
            ShaderCompiler.compileShaderIfChanged(FRAGMENT_SHADER_FILE_GLSL, Shaderc.shaderc_glsl_fragment_shader);
        }
        return new ShaderModule[]{
                new ShaderModule(vkCtx, VK_SHADER_STAGE_VERTEX_BIT, VERTEX_SHADER_FILE_SPV, null),
                new ShaderModule(vkCtx, VK_SHADER_STAGE_FRAGMENT_BIT, FRAGMENT_SHADER_FILE_SPV, lightSpecConsts.getSpecInfo()),
        };
    }

    private static VkBuffer[] createShadowMatBuffers(VkCtx vkCtx, DescSetLayout layout) {
        int numBuffs = VkUtils.MAX_IN_FLIGHT;
        VkBuffer[] buffers = new VkBuffer[numBuffs];
        Device device = vkCtx.getDevice();
        DescSet[] descSets = vkCtx.getDescAllocator().addDescSets(device, DESC_ID_SHADOW_MATRICES, numBuffs, layout);
        for (int i = 0; i < numBuffs; i++) {
            long buffSize = (long) (VkUtils.MAT4X4_SIZE + VkUtils.VEC4_SIZE) * Scene.SHADOW_MAP_CASCADE_COUNT;
            buffers[i] = new VkBuffer(vkCtx, buffSize,
                    VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE,
                    VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT);
            descSets[i].setBuffer(device, buffers[i], buffers[i].getRequestedSize(),
                    layout.getLayoutInfo().binding(), layout.getLayoutInfo().descType());
        }
        return buffers;
    }

    public void cleanup(VkCtx vkCtx) {
        ...
        Arrays.asList(shadowMatrices).forEach(b -> b.cleanup(vkCtx));
        ...
        lightSpecConsts.cleanup();
        ...
    }
    ...
}
```

We will be sampling the shadow (VSM) attachment, so we need an extra descriptor set layout for that. The `render` method also needs to be
updated:

```java
public class LightRender {
    ...
    public void render(EngCtx engCtx, VkCtx vkCtx, CmdBuffer cmdBuffer, MrtAttachments mrtAttachments,
                       Attachment shadowAttachment, CascadeShadows cascadeShadows, int currentFrame) {
        try (var stack = MemoryStack.stackPush()) {
            Scene scene = engCtx.scene();
            ...
            VkUtils.imageBarrier(stack, cmdHandle, shadowAttachment.getImage().getVkImage(),
                    VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT, VK_PIPELINE_STAGE_2_FRAGMENT_SHADER_BIT,
                    VK_ACCESS_2_COLOR_ATTACHMENT_WRITE_BIT, VK_ACCESS_2_SHADER_READ_BIT,
                    VK_IMAGE_ASPECT_COLOR_BIT);

            updateCascadeShadowMatrices(vkCtx, cascadeShadows, currentFrame);
            ...
            LongBuffer descriptorSets = stack.mallocLong(4)
                    .put(0, descAllocator.getDescSet(DESC_ID_ATT).getVkDescriptorSet())
                    .put(1, descAllocator.getDescSet(DESC_ID_LIGHTS, currentFrame).getVkDescriptorSet())
                    .put(2, descAllocator.getDescSet(DESC_ID_SHADOW_MATRICES, currentFrame).getVkDescriptorSet())
                    .put(3, descAllocator.getDescSet(DESC_ID_SCENE, currentFrame).getVkDescriptorSet());
            ...
        }
    }
    ...
}
```

We now need to receive as a parameter the shadow (VSM) attachment. We will also need to set up an image barrier to be sure that the shadow
stage has finished. We need to ensure that there are no tasks writing to it in the `VK_PIPELINE_STAGE_2_COLOR_ATTACHMENT_OUTPUT_BIT` when we
reach that stage to read from it. We also need to bind the new descriptor set for the cascade shadow map data. We need to create a new
method to write cascade shadow map data into a buffer:

```java
public class LightRender {
    ...
    private void updateCascadeShadowMatrices(VkCtx vkCtx, CascadeShadows cascadeShadows, int currentFrame) {
        VkBuffer buff = shadowMatrices[currentFrame];
        long mappedMemory = buff.map(vkCtx);
        ByteBuffer dataBuff = MemoryUtil.memByteBuffer(mappedMemory, (int) buff.getRequestedSize());
        int offset = 0;
        List<CascadeData> cascadeDataList = cascadeShadows.getCascadeData();
        int numCascades = cascadeDataList.size();
        for (int i = 0; i < numCascades; i++) {
            CascadeData cascadeData = cascadeDataList.get(i);
            cascadeData.getProjViewMatrix().storeCMAbsolute(offset, dataBuff);
            dataBuff.putFloat(offset + VkUtils.MAT4X4_SIZE, cascadeData.getSplitDistance());
            offset += VkUtils.MAT4X4_SIZE + VkUtils.VEC4_SIZE;
        }
        buff.unMap(vkCtx);
    }
    ...
}
```

Finally, we need to update the `updateSceneInfo` method to include the view matrix:

```java
public class LightRender {
    ...
    private void updateSceneInfo(VkCtx vkCtx, Scene scene, int currentFrame) {
        VkBuffer buff = sceneBuffs[currentFrame];
        long mappedMemory = buff.map(vkCtx);
        ByteBuffer dataBuff = MemoryUtil.memByteBuffer(mappedMemory, (int) buff.getRequestedSize());

        int offset = 0;
        scene.getCamera().getPosition().storeAbsolute(offset, dataBuff);
        offset += VkUtils.VEC3_SIZE;

        dataBuff.putFloat(offset, scene.getAmbientLightIntensity());
        offset += VkUtils.FLOAT_SIZE;

        scene.getAmbientLightColor().storeAbsolute(offset, dataBuff);
        offset += VkUtils.VEC3_SIZE;

        Light[] lights = scene.getLights();
        int numLights = lights != null ? lights.length : 0;
        dataBuff.putInt(offset, numLights);
        offset += VkUtils.INT_SIZE;

        scene.getCamera().getViewMatrix().storeCMAbsolute(offset, dataBuff);

        buff.unMap(vkCtx);
    }
    ...
}
```

## Changes in the rest of the code

We will store the number of layers in the `ImageView` class:

```java
public class ImageView {
    ...
    private final int layerCount;
    ...
    public ImageView(Device device, long vkImage, ImageViewData imageViewData, boolean depthImage) {
        ...
        this.layerCount = imageViewData.layerCount;
        ...
    }
    ...
    public int getLayerCount() {
        return layerCount;
    }
    ...
}
```

Due to the changes in the `Attachment` class constructor we need to update the `MrtAttachments` class:

```java
public class MrtAttachments {
    ...
    public MrtAttachments(VkCtx vkCtx) {
        ...
        // Position attachment
        var attachment = new Attachment(vkCtx, width, height, POSITION_FORMAT, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT, 1);
        ...
        // Albedo attachment
        attachment = new Attachment(vkCtx, width, height, ALBEDO_FORMAT, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT, 1);
        ...
        // Normals attachment
        attachment = new Attachment(vkCtx, width, height, NORMAL_FORMAT, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT, 1);
        ...
        // PBR attachment
        attachment = new Attachment(vkCtx, width, height, PBR_FORMAT, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT, 1);
        ...
        // Depth attachment
        depthAttachment = new Attachment(vkCtx, width, height, DEPTH_FORMAT, VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT, 1);
        ...
    }
    ...
}
```

The `PostRender` class also needs to be updated:

```java
public class PostRender {
    ...
    private static Attachment createColorAttachment(VkCtx vkCtx) {
        ...
        return new Attachment(vkCtx, swapChainExtent.width(), swapChainExtent.height(),
                COLOR_FORMAT, VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT, 1);
    }
    ...
}
```

We need to use the new `ShadowRender` class in the `Render` class:

```java
public class Render {
    ...
    private final ShadowRender shadowRender;
    ...
    public Render(EngCtx engCtx) {
        ...
        shadowRender = new ShadowRender(vkCtx);
        List<Attachment> attachments = new ArrayList<>(scnRender.getMrtAttachments().getColorAttachments());
        attachments.add(shadowRender.getShadowAttachment());
        lightRender = new LightRender(vkCtx, attachments);
        ...
    }

    public void cleanup() {
        ...
        shadowRender.cleanup(vkCtx);
        ...
    }

    public void init(InitData initData) {
        ...
        shadowRender.loadMaterials(vkCtx, materialsCache, textureCache);
        ...
    }
    ...
    public void render(EngCtx engCtx) {
        ...
        shadowRender.render(engCtx, vkCtx, cmdBuffer, modelsCache, materialsCache, currentFrame);
        lightRender.render(engCtx, vkCtx, cmdBuffer, scnRender.getMrtAttachments(), shadowRender.getShadowAttachment(),
                shadowRender.getCascadeShadows(currentFrame), currentFrame);
        ...
    }

    private void resize(EngCtx engCtx) {
        ...
        List<Attachment> attachments = new ArrayList<>(scnRender.getMrtAttachments().getColorAttachments());
        attachments.add(shadowRender.getShadowAttachment());
        lightRender.resize(vkCtx, attachments);
        ...
    }
    ...
}
```

The `LightRender` class now needs the shadow (VSM) attachment to sample it during shadow calculations, therefore we need to take this into
consideration while instantiating it or when resizing.

The `EngCfg` class also needs to be updated to read the additional properties that control depth map generation:

```java
public class EngCfg {
    ...
    private boolean shadowDebug;
    private int shadowMapSize;
    ...
    private EngCfg() {
        ...
            shadowMapSize = Integer.parseInt(props.getOrDefault("shadowMapSize", 2048).toString());
            shadowDebug = Boolean.parseBoolean(props.getOrDefault("shadowDebug", false).toString());
        ...
    }
    ...
    public int getShadowMapSize() {
        return shadowMapSize;
    }
    ...
    public boolean isShadowDebug() {
        return shadowDebug;
    }
    ...
}
```

In the `Main` class we will make some changes to add another model, for a tree, remove the point light and the associated keyboard controls.
We will also modify camera position:

```java
public class Main implements IGameLogic {
    ...
    @Override
    public InitData init(EngCtx engCtx) {
        Scene scene = engCtx.scene();
        List<ModelData> models = new ArrayList<>();

        ModelData sponzaModel = ModelLoader.loadModel("resources/models/sponza/Sponza.json");
        models.add(sponzaModel);
        Entity sponzaEntity = new Entity("SponzaEntity", sponzaModel.id(), new Float3(0.0f, 0.0f, 0.0f));
        scene.addEntity(sponzaEntity);

        List<MaterialData> materials = new ArrayList<>(ModelLoader.loadMaterials("resources/models/sponza/Sponza_mat.json"));

        ModelData treeModel = ModelLoader.loadModel("resources/models/tree/tree.json");
        models.add(treeModel);
        Entity treeEntity = new Entity("treeEntity", treeModel.id(), new Float3(0.0f, 0.0f, 0.0f));
        treeEntity.setScale(0.005f);
        scene.addEntity(treeEntity);
        materials.addAll(ModelLoader.loadMaterials("resources/models/tree/tree_mat.json"));

        scene.setAmbientLightColor(new Float3(1.0f, 1.0f, 1.0f));
        scene.setAmbientLightIntensity(0.2f);
        List<Light> lights = new ArrayList<>();
        dirLight = new Light(new Float3(0.0f, -1.0f, 0.0f), true, 8.0f, new Float3(1.0f, 1.0f, 1.0f));
        lights.add(dirLight);

        Light[] lightArr = new Light[lights.size()];
        lightArr = lights.toArray(lightArr);
        scene.setLights(lightArr);

        Camera camera = scene.getCamera();
        camera.setPosition(-5.0f, 5.0f, 0.0f);
        camera.setRotation((float) Math.toRadians(20.0f), (float) Math.toRadians(90.f));

        return new InitData(models, materials, null);
    }
    ...
    @Override
    public void update(EngCtx engCtx, long diffTimeMillis) {
        // To be implemented
    }
    ...
}
```

Finally, to complete all the changes, we have to enable depth clamp to avoid near plane clipping and also enable the `multiview` feature
(part of Vulkan 1.1, exposed through `VkPhysicalDeviceVulkan11Features`). Without enabling `multiview`, Vulkan requires `viewMask` to be
`0`, so the validation layers will report an error when beginning rendering with our cascade mask:

```java
public class Device {
    ...
    private final boolean depthClamp;
    ...
    public Device(PhysDevice physDevice) {
        ...
            // Set up required features
            var features11 = VkPhysicalDeviceVulkan11Features.calloc(stack)
                    .sType$Default()
                    .multiview(true);

            var features12 = VkPhysicalDeviceVulkan12Features.calloc(stack)
                    .sType$Default()
                    .scalarBlockLayout(true);

            var features13 = VkPhysicalDeviceVulkan13Features.calloc(stack)
                    .sType$Default()
                    .dynamicRendering(true)
                    .synchronization2(true);

            var features2 = VkPhysicalDeviceFeatures2.calloc(stack).sType$Default();
            var features = features2.features();

            VkPhysicalDeviceFeatures supportedFeatures = physDevice.getVkPhysicalDeviceFeatures();
            samplerAnisotropy = supportedFeatures.samplerAnisotropy();
            if (samplerAnisotropy) {
                features.samplerAnisotropy(true);
            }
            depthClamp = supportedFeatures.depthClamp();
            features.depthClamp(depthClamp);

            features2.pNext(features11.address());
            features11.pNext(features12.address());
            features12.pNext(features13.address());
        ...
    }
    ...
    public boolean getDepthClamp() {
        return depthClamp;
    }
    ...
}
```

We will modify `Pipeline` and `PipelineBuildInfo` classes to enable / disable depth clamp and to pass the view mask to the pipeline:

```java
public class PipelineBuildInfo {
    ...
    private boolean depthClamp;
    private int viewMask;
    ...
    public PipelineBuildInfo(ShaderModule[] shaderModules, VkPipelineVertexInputStateCreateInfo vi, int[] colorFormats) {
        ...
        depthClamp = false;
        viewMask = 0;
    }
    ...
    public boolean isDepthClamp() {
        return depthClamp;
    }
    ...
    public PipelineBuildInfo setDepthClamp(boolean depthClamp) {
        this.depthClamp = depthClamp;
        return this;
    }
    ...
    public int getViewMask() {
        return viewMask;
    }
    ...
    public PipelineBuildInfo setViewMask(int viewMask) {
        this.viewMask = viewMask;
        return this;
    }
}
```

```java
public class Pipeline {
    ...
    public Pipeline(VkCtx vkCtx, PipelineBuildInfo buildInfo) {
        ...
            var rendCreateInfo = VkPipelineRenderingCreateInfo.calloc(stack)
                    .sType$Default()
                    .colorAttachmentCount(numColors)
                    .pColorAttachmentFormats(colorFormatsBuff)
                    .viewMask(buildInfo.getViewMask());
        ...
            var vkPipelineRasterizationStateCreateInfo = VkPipelineRasterizationStateCreateInfo.calloc(stack)
                    .sType$Default()
                    .polygonMode(VK_POLYGON_MODE_FILL)
                    .cullMode(VK_CULL_MODE_NONE)
                    .frontFace(VK_FRONT_FACE_CLOCKWISE)
                    .depthClampEnable(buildInfo.isDepthClamp())
                    .lineWidth(1.0f);
        ...
    }
    ...
}
```

The `viewMask` on `VkPipelineRenderingCreateInfo` must match the one used later in `vkCmdBeginRendering`, which is why `ShadowRender`
passes `VIEW_MASK` to `PipelineBuildInfo.setViewMask`.

We are now done with the changes, you should now be able to see the scene with shadows applied, as in the following screenshot (you can also
move the light direction with left and right arrows):

<img src="rc16-screen-shot.png" title="" alt="Screen Shot" data-align="center">

As a bonus, you can try to activate the cascade shadow debug to show the cascade splits (parameters have been tweaked to better show the
splits):

<img src="rc16-screen-shot-debug.png" title="" alt="Screen Shot (Debug)" data-align="center">

[Next chapter](../chapter-17/chapter-17.md)

