package org.vulkanb.eng;

import org.tinylog.Logger;

import java.io.*;
import java.util.Properties;

public class EngCfg {
    public static final int MAX_WEIGHTS = 4;
    private static final int DEFAULT_UPS = 30;
    private static final String FILENAME = "eng.properties";
    private static EngCfg instance;

    private boolean debugShaders;
    private String defaultTexturePath;
    private boolean enableCheckPoints;
    private float fov;
    private boolean fxaa;
    private int maxDescs;
    private int maxJointsMatricesLists;
    private String physDeviceName;
    private int requestedImages;
    private boolean shaderRecompilation;
    private boolean shadowDebug;
    private int shadowMapSize;
    private boolean syncValidate;
    private int ups;
    private boolean vSync;
    private boolean vkValidate;
    private float zFar;
    private float zNear;

    // Singleton
    private EngCfg() {
        var props = new Properties();

        try (InputStream stream = EngCfg.class.getResourceAsStream("/" + FILENAME)) {
            props.load(stream);
            syncValidate = Boolean.parseBoolean(props.getOrDefault("syncValidate", false).toString());
            ups = Integer.parseInt(props.getOrDefault("ups", DEFAULT_UPS).toString());
            vkValidate = Boolean.parseBoolean(props.getOrDefault("vkValidate", false).toString());
            physDeviceName = props.getProperty("physDeviceName");
            requestedImages = Integer.parseInt(props.getOrDefault("requestedImages", 3).toString());
            vSync = Boolean.parseBoolean(props.getOrDefault("vsync", true).toString());
            shaderRecompilation = Boolean.parseBoolean(props.getOrDefault("shaderRecompilation", false).toString());
            debugShaders = Boolean.parseBoolean(props.getOrDefault("debugShaders", false).toString());
            fov = (float) Math.toRadians(Float.parseFloat(props.getOrDefault("fov", 60.0f).toString()));
            zNear = Float.parseFloat(props.getOrDefault("zNear", 1.0f).toString());
            zFar = Float.parseFloat(props.getOrDefault("zFar", 100.0f).toString());
            maxDescs = Integer.parseInt(props.getOrDefault("maxDescs", 1000).toString());
            defaultTexturePath = props.getProperty("defaultTexturePath");
            fxaa = Boolean.parseBoolean(props.getOrDefault("fxaa", true).toString());
            shadowMapSize = Integer.parseInt(props.getOrDefault("shadowMapSize", 2048).toString());
            shadowDebug = Boolean.parseBoolean(props.getOrDefault("shadowDebug", false).toString());
            maxJointsMatricesLists = Integer.parseInt(props.getOrDefault("maxJointsMatricesLists", 100).toString());
            enableCheckPoints = Boolean.parseBoolean(props.getOrDefault("enableCheckPoints", false).toString());
        } catch (IOException excp) {
            Logger.error("Could not read [{}] properties file", FILENAME, excp);
        }
    }

    public static synchronized EngCfg getInstance() {
        if (instance == null) {
            instance = new EngCfg();
        }
        return instance;
    }

    public String getDefaultTexturePath() {
        return defaultTexturePath;
    }

    public float getFov() {
        return fov;
    }

    public int getMaxDescs() {
        return maxDescs;
    }

    public int getMaxJointsMatricesLists() {
        return maxJointsMatricesLists;
    }

    public String getPhysDeviceName() {
        return physDeviceName;
    }

    public int getRequestedImages() {
        return requestedImages;
    }

    public int getShadowMapSize() {
        return shadowMapSize;
    }

    public boolean isSyncValidate() {
        return syncValidate;
    }

    public int getUps() {
        return ups;
    }

    public boolean getVSync() {
        return vSync;
    }

    public float getZFar() {
        return zFar;
    }

    public float getZNear() {
        return zNear;
    }

    public boolean isDebugShaders() {
        return debugShaders;
    }

    public boolean isEnableCheckPoints() {
        return enableCheckPoints;
    }

    public boolean isFxaa() {
        return fxaa;
    }

    public boolean isShaderRecompilation() {
        return shaderRecompilation;
    }

    public boolean isShadowDebug() {
        return shadowDebug;
    }

    public boolean isVkValidate() {
        return vkValidate;
    }
}
