package org.vulkanb.eng.wnd;

import org.joml2.Float2;

import static org.lwjgl.glfw.GLFW.*;

public class MouseInput {

    private Float2 currentPos;
    private Float2 deltaPos;
    private Float2 previousPos;
    private boolean inWindow;
    private boolean leftButtonPressed;
    private boolean rightButtonPressed;

    public MouseInput(long windowHandle) {
        previousPos = new Float2(-1, -1);
        currentPos = new Float2();
        deltaPos = new Float2();
        leftButtonPressed = false;
        rightButtonPressed = false;
        inWindow = false;

        glfwSetCursorPosCallback(windowHandle, (handle, xpos, ypos) -> {
            currentPos = new Float2((float) xpos, (float) ypos);
        });
        glfwSetCursorEnterCallback(windowHandle, (handle, entered) -> inWindow = entered);
        glfwSetMouseButtonCallback(windowHandle, (handle, button, action, mode) -> {
            leftButtonPressed = button == GLFW_MOUSE_BUTTON_1 && action == GLFW_PRESS;
            rightButtonPressed = button == GLFW_MOUSE_BUTTON_2 && action == GLFW_PRESS;
        });
    }

    public Float2 getCurrentPos() {
        return currentPos;
    }

    public Float2 getDeltaPos() {
        return deltaPos;
    }

    public void input() {
        deltaPos = new Float2();
        if (previousPos.x() >= 0 && previousPos.y() >= 0 && inWindow) {
            deltaPos = currentPos.sub(previousPos);
        }
        previousPos = currentPos;
    }

    public boolean isLeftButtonPressed() {
        return leftButtonPressed;
    }

    public boolean isRightButtonPressed() {
        return rightButtonPressed;
    }
}
