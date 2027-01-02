package org.vulkanb.eng;

import org.tinylog.Logger;

import java.io.*;
import java.util.Properties;

public class EngCfg {
    private static final int DEFAULT_UPS = 30;
    private static final String FILENAME = "eng.properties";
    private static EngCfg instance;
    private String physDeviceName;
    private boolean syncValidate;
    private int ups;
    private boolean vkValidate;

    // Singleton
    private EngCfg() {
        var props = new Properties();

        try (InputStream stream = EngCfg.class.getResourceAsStream("/" + FILENAME)) {
            props.load(stream);
            syncValidate = Boolean.parseBoolean(props.getOrDefault("syncValidate", false).toString());
            ups = Integer.parseInt(props.getOrDefault("ups", DEFAULT_UPS).toString());
            vkValidate = Boolean.parseBoolean(props.getOrDefault("vkValidate", false).toString());
            physDeviceName = props.getProperty("physDeviceName");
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

    public String getPhysDeviceName() {
        return physDeviceName;
    }

    public boolean isSyncValidate() {
        return syncValidate;
    }

    public int getUps() {
        return ups;
    }

    public boolean isVkValidate() {
        return vkValidate;
    }
}
