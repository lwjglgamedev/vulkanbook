package org.vulkanb.eng.model;

import org.joml2.Float4;

public record MaterialData(String id, String texturePath, String normalMapPath, String metalRoughMap,
                           Float4 diffuseColor, float roughnessFactor, float metallicFactor) {
}
