package org.lwjgl.glfw;

import org.lwjgl.system.NativeType;

import java.nio.ByteBuffer;

import org.jspecify.annotations.*;

public class GLFWNativeX11 {
    @NativeType("Display *")
    public static long glfwGetX11Display() {
        return 0L;
    }
    @NativeType("RRCrtc")
    public static long glfwGetX11Adapter(@NativeType("GLFWmonitor *") long monitor) {
        return 0L;
    }
    @NativeType("RROutput")
    public static long glfwGetX11Monitor(@NativeType("GLFWmonitor *") long monitor) {
        return 0L;
    }
    @NativeType("Window")
    public static long glfwGetX11Window(@NativeType("GLFWwindow *") long window) {
        return 0L;
    }
    public static void glfwSetX11SelectionString(@NativeType("char const *") ByteBuffer string) {
    }
    public static void glfwSetX11SelectionString(@NativeType("char const *") CharSequence string) {
    }
    @Nullable
    @NativeType("char const *")
    public static String glfwGetX11SelectionString() {
        return null;
    }
}
