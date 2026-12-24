package org.vulkanb;

import org.joml2.*;
import org.tinylog.Logger;
import org.vulkanb.eng.*;
import org.vulkanb.eng.model.*;
import org.vulkanb.eng.scene.*;
import org.vulkanb.eng.wnd.*;

import java.lang.Math;
import java.util.*;

import static org.lwjgl.glfw.GLFW.*;

public class Main implements IGameLogic {

    private static final float MOUSE_SENSITIVITY = 0.1f;
    private static final float MOVEMENT_SPEED = 0.01f;

    private float angleInc;
    private Light dirLight;
    private float lightAngle = 270;
    private Entity lightEntity;
    private Light pointLight;

    public static void main(String[] args) {
        Logger.info("Starting application");
        var engine = new Engine("Vulkan Book", new Main());
        Logger.info("Started application");
        engine.run();
    }

    @Override
    public void cleanup() {
        // To be implemented
    }

    @Override
    public InitData init(EngCtx engCtx) {
        Scene scene = engCtx.scene();
        List<ModelData> models = new ArrayList<>();

        ModelData sponzaModel = ModelLoader.loadModel("resources/models/sponza/Sponza.json");
        models.add(sponzaModel);
        Entity sponzaEntity = new Entity("SponzaEntity", sponzaModel.id(), new Float3(0.0f, 0.0f, 0.0f));
        scene.addEntity(sponzaEntity);

        ModelData cubeModel = ModelLoader.loadModel("resources/models/cube/cube.json");
        models.add(cubeModel);
        lightEntity = new Entity("LightEntity", cubeModel.id(), new Float3(0.0f, 0.0f, 0.0f));
        scene.addEntity(lightEntity);
        lightEntity.setScale(0.1f);

        List<MaterialData> materials = new ArrayList<>(ModelLoader.loadMaterials("resources/models/sponza/Sponza_mat.json"));
        materials.addAll(ModelLoader.loadMaterials("resources/models/cube/cube_mat.json"));

        scene.setAmbientLightColor(new Float3(1.0f, 1.0f, 1.0f));
        scene.setAmbientLightIntensity(0.2f);

        List<Light> lights = new ArrayList<>();
        dirLight = new Light(new Float3(0.0f, -1.0f, 0.0f), true, 1.0f, new Float3(1.0f, 1.0f, 1.0f));
        lights.add(dirLight);

        pointLight = new Light(new Float3(5.0f, 3.4f, 1.2f), false, 1.0f, new Float3(0.0f, 1.0f, 0.0f));
        lights.add(pointLight);
        Float3 pointPos = pointLight.getPosition();

        lightEntity.setPosition(pointPos.x(), pointPos.y(), pointPos.z());
        lightEntity.updateModelMatrix();

        Light[] lightArr = new Light[lights.size()];
        lightArr = lights.toArray(lightArr);
        scene.setLights(lightArr);

        Camera camera = scene.getCamera();
        camera.setPosition(0.0f, 5.0f, 0.0f);
        camera.setRotation((float) Math.toRadians(20.0f), (float) Math.toRadians(90.f));

        return new InitData(models, materials, null);
    }

    private void movePointLight(float x, float y, float z) {
        pointLight.setPosition(pointLight.getPosition().add(x, y, z));
    }

    @Override
    public void input(EngCtx engCtx, long diffTimeMillis) {
        Scene scene = engCtx.scene();
        Window window = engCtx.window();

        KeyboardInput ki = window.getKeyboardInput();
        float move = diffTimeMillis * MOVEMENT_SPEED;
        Camera camera = scene.getCamera();
        if (ki.keyPressed(GLFW_KEY_W)) {
            camera.moveForward(move);
        } else if (ki.keyPressed(GLFW_KEY_S)) {
            camera.moveBackwards(move);
        }
        if (ki.keyPressed(GLFW_KEY_A)) {
            camera.moveLeft(move);
        } else if (ki.keyPressed(GLFW_KEY_D)) {
            camera.moveRight(move);
        }
        if (ki.keyPressed(GLFW_KEY_UP)) {
            camera.moveUp(move);
        } else if (ki.keyPressed(GLFW_KEY_DOWN)) {
            camera.moveDown(move);
        }

        if (ki.keyPressed(GLFW_KEY_LEFT)) {
            angleInc -= 0.05f;
        } else if (ki.keyPressed(GLFW_KEY_RIGHT)) {
            angleInc += 0.05f;
        } else {
            angleInc = 0;
        }

        move = move * 0.1f;
        if (ki.keyPressed(GLFW_KEY_1)) {
            movePointLight(0.0f, move, 0.0f);
        } else if (ki.keyPressed(GLFW_KEY_2)) {
            movePointLight(0.0f, -move, 0.0f);
        }
        if (ki.keyPressed(GLFW_KEY_3)) {
            movePointLight(0.0f, 0.0f, -move);
        } else if (ki.keyPressed(GLFW_KEY_4)) {
            movePointLight(0.0f, 0.0f, move);
        }

        MouseInput mi = window.getMouseInput();
        if (mi.isRightButtonPressed()) {
            Float2 deltaPos = mi.getDeltaPos();
            camera.addRotation((float) Math.toRadians(-deltaPos.y() * MOUSE_SENSITIVITY),
                    (float) Math.toRadians(-deltaPos.x() * MOUSE_SENSITIVITY));
        }

        if (angleInc != 0.0) {
            lightAngle += angleInc;
            if (lightAngle < 180) {
                lightAngle = 180;
            } else if (lightAngle > 360) {
                lightAngle = 360;
            }
            updateDirLight();
        }
    }

    @Override
    public void update(EngCtx engCtx, long diffTimeMillis) {
        Float3 pointPos = pointLight.getPosition();
        lightEntity.setPosition(pointPos.x(), pointPos.y(), pointPos.z());
        lightEntity.updateModelMatrix();
    }

    private void updateDirLight() {
        float zValue = (float) Math.cos(Math.toRadians(lightAngle));
        float yValue = (float) Math.sin(Math.toRadians(lightAngle));
        Float3 lightDirection = new Float3(0, yValue, zValue).normalize();
        dirLight.setPosition(lightDirection);
    }
}