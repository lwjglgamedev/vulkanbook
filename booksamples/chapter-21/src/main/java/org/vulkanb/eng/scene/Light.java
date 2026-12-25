package org.vulkanb.eng.scene;

import org.joml2.Float3;

public class Light {
    private final Float3 color;
    private final boolean directional;
    private Float3 position;
    private float intensity;

    public Light(Float3 position, boolean directional, float intensity, Float3 color) {
        this.position = position;
        this.directional = directional;
        this.intensity = intensity;
        this.color = color;
    }

    public Float3 getColor() {
        return color;
    }

    public float getIntensity() {
        return intensity;
    }

    public Float3 getPosition() {
        return position;
    }

    public boolean isDirectional() {
        return directional;
    }

    public void setIntensity(float intensity) {
        this.intensity = intensity;
    }

    public void setPosition(Float3 position) {
        this.position = position;
    }
}
