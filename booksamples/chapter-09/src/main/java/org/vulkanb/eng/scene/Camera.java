package org.vulkanb.eng.scene;

import org.joml2.*;

public class Camera {

    private Float3 position;
    private Float2 rotation;
    private Float4x4 viewMatrix;

    public Camera() {
        position = new Float3();
        viewMatrix = new Float4x4();
        rotation = new Float2();
    }

    public void addRotation(float x, float y) {
        rotation = rotation.add(x, y);
        recalculate();
    }

    private Float3 forward() {
        float pitch = rotation.x();
        float yaw = rotation.y();
        return new Float3((float) (java.lang.Math.cos(pitch) * java.lang.Math.sin(yaw)),
                (float) -java.lang.Math.sin(pitch),
                (float) (-java.lang.Math.cos(pitch) * java.lang.Math.cos(yaw)));
    }

    public Float3 getPosition() {
        return position;
    }

    public Float4x4 getViewMatrix() {
        return viewMatrix;
    }

    public void moveBackwards(float inc) {
        position = position.sub(forward().mul(inc));
        recalculate();
    }

    public void moveDown(float inc) {
        position = position.sub(up().mul(inc));
        recalculate();
    }

    public void moveForward(float inc) {
        position = position.add(forward().mul(inc));
        recalculate();
    }

    public void moveLeft(float inc) {
        position = position.sub(right().mul(inc));
        recalculate();
    }

    public void moveRight(float inc) {
        position = position.add(right().mul(inc));
        recalculate();
    }

    public void moveUp(float inc) {
        position = position.add(up().mul(inc));
        recalculate();
    }

    private void recalculate() {
        viewMatrix = Float4x4.IDENTITY
                .rotateX(rotation.x())
                .rotateY(rotation.y())
                .translate(-position.x(), -position.y(), -position.z());
    }

    private Float3 right() {
        float yaw = rotation.y();
        return new Float3((float) java.lang.Math.cos(yaw), 0.0f, (float) java.lang.Math.sin(yaw));
    }

    public void setPosition(float x, float y, float z) {
        position = new Float3(x, y, z);
        recalculate();
    }

    public void setRotation(float x, float y) {
        rotation = new Float2(x, y);
        recalculate();
    }

    private Float3 up() {
        float pitch = rotation.x();
        float yaw = rotation.y();
        return new Float3((float) (java.lang.Math.sin(pitch) * java.lang.Math.sin(yaw)),
                (float) java.lang.Math.cos(pitch),
                (float) (-java.lang.Math.sin(pitch) * java.lang.Math.cos(yaw)));
    }
}
