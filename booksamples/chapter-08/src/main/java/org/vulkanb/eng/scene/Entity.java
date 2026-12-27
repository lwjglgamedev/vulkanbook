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
        rotation = new FloatQuat();
        modelMatrix = new Float4x4();
        updateModelMatrix();
    }

    public String getId() {
        return id;
    }

    public String getModelId() {
        return modelId;
    }

    public Float4x4 getModelMatrix() {
        return modelMatrix;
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
    }

    public void setRotation(FloatQuat rotation) {
        this.rotation = rotation;
    }

    public void setScale(float scale) {
        this.scale = scale;
    }

    public void updateModelMatrix() {
        modelMatrix = new Float4x4().translate(position).rotateQuat(rotation).scale(scale);
    }
}