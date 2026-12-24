package org.vulkanb.eng.scene;

import org.joml2.*;

public class Entity {

    private final String id;
    private final String modelId;
    private Float4x4 modelMatrix;
    private Float3 position;
    private FloatQuat rotation;
    private float scale;

    public Entity(String id, String modelId, Float3 position) {
        this.id = id;
        this.modelId = modelId;
        this.position = position;
        scale = 1;
        rotation = FloatQuat.makeIdentity();
        modelMatrix = Float4x4.makeIdentity();
        updateModelMatrix();
    }

    public String getId() {
        return id;
    }

    public Float4x4 getModelMatrix() {
        return modelMatrix;
    }

    public String getModelId() {
        return modelId;
    }

    public Float3 getPosition() {
        return position;
    }

    public FloatQuat getRotation() {
        return rotation;
    }

    public float getScale() {
        return scale;
    }

    public void resetRotation() {
        rotation = FloatQuat.makeIdentity();
    }

    public final void setPosition(float x, float y, float z) {
        position = new Float3(x, y, z);
        updateModelMatrix();
    }

    public void setRotation(FloatQuat rotation) {
        this.rotation = rotation;
        updateModelMatrix();
    }

    public void setScale(float scale) {
        this.scale = scale;
        updateModelMatrix();
    }

    public void updateModelMatrix() {
        modelMatrix = Float4x4.composeTRS(position, rotation, new Float3(scale));
    }
}
