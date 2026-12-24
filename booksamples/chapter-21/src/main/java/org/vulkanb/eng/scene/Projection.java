package org.vulkanb.eng.scene;

import org.joml2.*;

public class Projection {

    private final float fov;
    private Float4x4 projectionMatrix;
    private final float zFar;
    private final float zNear;

    public Projection(float fov, float zNear, float zFar, int width, int height) {
        this.fov = fov;
        this.zNear = zNear;
        this.zFar = zFar;
        projectionMatrix = new Float4x4();
        resize(width, height);
    }

    public float getFov() {
        return fov;
    }

    public Float4x4 getProjectionMatrix() {
        return projectionMatrix;
    }

    public float getZFar() {
        return zFar;
    }

    public float getZNear() {
        return zNear;
    }

    public void resize(int width, int height) {
        projectionMatrix.identity();
        projectionMatrix.perspective(fov, (float) width / (float) height, zNear, zFar, true);
        // Flip y coordinates
        projectionMatrix.m11(-projectionMatrix.m11());
    }
}
