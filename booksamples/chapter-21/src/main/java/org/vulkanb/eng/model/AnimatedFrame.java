package org.vulkanb.eng.model;

import org.joml2.Matrix4f;

public record AnimatedFrame(Matrix4f[] jointMatrices) {
}