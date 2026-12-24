package org.vulkanb.eng.model;

import org.joml2.Float4x4;

public record Bone(int boneId, String boneName, Float4x4 offsetMatrix) {
}
