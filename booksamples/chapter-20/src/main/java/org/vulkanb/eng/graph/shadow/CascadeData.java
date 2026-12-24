package org.vulkanb.eng.graph.shadow;

import org.joml2.Float4x4;

public class CascadeData {

    private final Float4x4 projViewMatrix;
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
        this.projViewMatrix.set(projViewMatrix);
    }

    public void setSplitDistance(float splitDistance) {
        this.splitDistance = splitDistance;
    }
}
