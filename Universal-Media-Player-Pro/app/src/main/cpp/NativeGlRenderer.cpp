#include <jni.h>
#include <GLES3/gl3.h>
#include <android/log.h>
#include <string>

#define LOG_TAG "UMPProGL"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static int g_width = 1;
static int g_height = 1;
static bool g_created = false;

extern "C" JNIEXPORT jstring JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeCreate(
        JNIEnv* env, jobject /* thiz */) {
    const GLubyte* version = glGetString(GL_VERSION);
    const GLubyte* renderer = glGetString(GL_RENDERER);
    if (!version) {
        g_created = false;
        return env->NewStringUTF("No current OpenGL context.");
    }
    glEnable(GL_DEPTH_TEST);
    glClearColor(0.055f, 0.075f, 0.11f, 1.0f);
    g_created = true;
    const std::string message = std::string("OpenGL: ") +
        reinterpret_cast<const char*>(version) + " · GPU: " +
        (renderer ? reinterpret_cast<const char*>(renderer) : "unknown");
    return env->NewStringUTF(message.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeResize(
        JNIEnv*, jobject, jint width, jint height) {
    g_width = width > 0 ? width : 1;
    g_height = height > 0 ? height : 1;
    glViewport(0, 0, g_width, g_height);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeRender(
        JNIEnv*, jobject) {
    if (!g_created) return;
    glViewport(0, 0, g_width, g_height);
    glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeDestroy(
        JNIEnv*, jobject) {
    // All GL resources are released here once mesh/shader objects are introduced.
    g_created = false;
}
