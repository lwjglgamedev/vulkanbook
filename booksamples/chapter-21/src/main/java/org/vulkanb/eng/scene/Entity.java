package org.vulkanb.eng.scene;

import org.joml2.*;

public class Entity {

    private final String id;
    private final String modelId;
    private Float4x4 modelMatrix;
    private Float3 position;
    private FloatQuat rotation;
    private EntityAnimation entityAnimation;
    private float scale;
    private long updateTime;

    public Entity(String id, String modelId, Float3 position) {
        this.id = id;
        this.modelId = modelId;
        this.position = position;
        scale = 1;
        rotation = new FloatQuat();
        modelMatrix = new Float4x4();
        updateModelMatrix();
    }

    public EntityAnimation getEntityAnimation() {
        return entityAnimation;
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

    public long getUpdateTime() {
        return updateTime;
    }

    public void resetRotation() {
        rotation = new FloatQuat();
    }

    public void setEntityAnimation(EntityAnimation entityAnimation) {
        this.entityAnimation = entityAnimation;
    }

    public final void setPosition(float x, float y, float z) {
        position = new Float3(x, y, z);
    }

    public void setRotation(FloatQuat rotation) {
        this.rotation = rotation;
    }

    public void setRotation(FloatQuat rotation) {
        this.rotation = rotation;
    }

    public void setScale(float scale) {
        this.scale = scale;
    }

    public void updateModelMatrix() {
        modelMatrix = Float4x4.composeTRS(position, rotation, new Float3(scale, scale, scale));
    }
}