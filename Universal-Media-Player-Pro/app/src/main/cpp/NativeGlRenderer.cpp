#include <jni.h>
#include <GLES3/gl3.h>
#include <android/log.h>

#include "LegacyMeshParsers.h"
#include "MeshParsers.h"
#include "SceneTypes.h"
#include "ThumbnailRaster.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <sstream>
#include <string>
#include <vector>

#define LOG_TAG "UMPProGL"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kNearPlane = 0.05f;
constexpr float kFarPlane = 100.0f;
constexpr float kHdriScale = 4.0f; // Encodes [0..4] linear HDR inside universal RGBA8 texture

// =========================================================================
// Minimal 4x4 column-major matrix math (zero external dependency)
// =========================================================================
using Mat = std::array<float, 16>;

Mat matIdentity() {
    return {
        1, 0, 0, 0,
        0, 1, 0, 0,
        0, 0, 1, 0,
        0, 0, 0, 1
    };
}

Mat matMul(const Mat& a, const Mat& b) {
    Mat r{};
    for (int col = 0; col < 4; ++col) {
        for (int row = 0; row < 4; ++row) {
            float sum = 0.0f;
            for (int k = 0; k < 4; ++k) {
                sum += a[k * 4 + row] * b[col * 4 + k];
            }
            r[col * 4 + row] = sum;
        }
    }
    return r;
}

Mat matPerspective(float fovRad, float aspect, float zNear, float zFar) {
    const float f = 1.0f / std::tan(fovRad * 0.5f);
    Mat r{};
    r[0] = f / std::max(0.01f, aspect);
    r[5] = f;
    r[10] = (zFar + zNear) / (zNear - zFar);
    r[11] = -1.0f;
    r[14] = (2.0f * zFar * zNear) / (zNear - zFar);
    return r;
}

Mat matLookAt(const ump::Vec3& eye, const ump::Vec3& center, const ump::Vec3& up) {
    auto sub = [](const ump::Vec3& a, const ump::Vec3& b) { return ump::Vec3{a.x - b.x, a.y - b.y, a.z - b.z}; };
    auto cross = [](const ump::Vec3& a, const ump::Vec3& b) {
        return ump::Vec3{a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x};
    };
    auto norm = [](const ump::Vec3& v) {
        const float l = std::sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
        return l > 1e-6f ? ump::Vec3{v.x / l, v.y / l, v.z / l} : ump::Vec3{0, 1, 0};
    };
    auto dot = [](const ump::Vec3& a, const ump::Vec3& b) { return a.x * b.x + a.y * b.y + a.z * b.z; };

    const ump::Vec3 f = norm(sub(center, eye));
    const ump::Vec3 s = norm(cross(f, up));
    const ump::Vec3 u = cross(s, f);

    Mat r = matIdentity();
    r[0] = s.x;  r[4] = s.y;  r[8] = s.z;
    r[1] = u.x;  r[5] = u.y;  r[9] = u.z;
    r[2] = -f.x; r[6] = -f.y; r[10] = -f.z;
    r[12] = -dot(s, eye);
    r[13] = -dot(u, eye);
    r[14] = dot(f, eye);
    return r;
}

Mat matTranslateScaleRotY(const ump::Vec3& t, float s, float yawRad) {
    const float c = std::cos(yawRad);
    const float sn = std::sin(yawRad);
    Mat r = matIdentity();
    r[0] = c * s;  r[2] = -sn * s;
    r[5] = s;
    r[8] = sn * s; r[10] = c * s;
    r[12] = t.x; r[13] = t.y; r[14] = t.z;
    return r;
}

// =========================================================================
// GLSL ES 3.0 Shaders — PBR + Equirectangular Studio HDRI + ACES + DOF
// =========================================================================
const char* kMeshVertSrc = R"(#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in vec3 aColor;

uniform mat4 uMvp;
uniform mat4 uModel;
uniform float uPointSize;

out vec3 vNormal;
out vec2 vUv;
out vec3 vColor;
out vec3 vWorldPos;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vNormal = normalize(mat3(uModel) * aNormal);
    vUv = aUv;
    vColor = aColor;
    gl_PointSize = max(1.0, uPointSize);
    gl_Position = uMvp * vec4(aPos, 1.0);
}
)";

const char* kMeshFragSrc = R"(#version 300 es
precision highp float;
in vec3 vNormal;
in vec2 vUv;
in vec3 vColor;
in vec3 vWorldPos;

uniform vec4 uBaseColor;
uniform float uMetallic;
uniform float uRoughness;
uniform vec3 uEmissive;
uniform vec3 uCamPos;
uniform int uShadingMode; // 0=PBR, 1=Clay, 2=Normals, 3=Wireframe
uniform int uHasTexture;
uniform sampler2D uBaseColorTex;
uniform sampler2D uHdriTex;
uniform float uHdriScale;
uniform float uHdriIntensity;
uniform vec3 uKeyColor;
uniform vec3 uFillColor;
uniform vec3 uRimColor;

out vec4 fragColor;

const float PI = 3.14159265359;

vec2 dirToEquirect(vec3 d) {
    float u = atan(d.z, d.x) / (2.0 * PI) + 0.5;
    float v = 0.5 - asin(clamp(d.y, -1.0, 1.0)) / PI;
    return vec2(u, v);
}

vec3 sampleHdri(vec3 dir, float rough) {
    vec2 uv = dirToEquirect(normalize(dir));
    // Universal roughness-aware multi-tap sampling (no float-mip extension required)
    float spread = rough * rough * 0.14;
    if (spread < 0.002) {
        return texture(uHdriTex, uv).rgb * uHdriScale;
    }
    vec3 sum = texture(uHdriTex, uv).rgb * 0.40;
    sum += texture(uHdriTex, uv + vec2( spread,  0.0)).rgb * 0.15;
    sum += texture(uHdriTex, uv + vec2(-spread,  0.0)).rgb * 0.15;
    sum += texture(uHdriTex, uv + vec2( 0.0,  spread * 0.5)).rgb * 0.15;
    sum += texture(uHdriTex, uv + vec2( 0.0, -spread * 0.5)).rgb * 0.15;
    return sum * uHdriScale;
}

float distributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float denom = (NdotH * NdotH * (a2 - 1.0) + 1.0);
    return a2 / max(PI * denom * denom, 0.0001);
}

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

void main() {
    vec3 N = normalize(vNormal);
    if (!gl_FrontFacing) N = -N;

    if (uShadingMode == 2) {
        fragColor = vec4(N * 0.5 + 0.5, 1.0);
        return;
    }

    vec3 albedo = uBaseColor.rgb * vColor;
    if (uShadingMode == 0 && uHasTexture == 1) {
        albedo *= texture(uBaseColorTex, vUv).rgb;
    } else if (uShadingMode == 1) {
        albedo = vec3(0.74, 0.77, 0.82);
    }

    float rough = (uShadingMode == 1) ? 0.65 : clamp(uRoughness, 0.06, 1.0);
    float metal = (uShadingMode == 1) ? 0.04 : clamp(uMetallic, 0.0, 1.0);

    vec3 V = normalize(uCamPos - vWorldPos);
    float NdotV = max(dot(N, V), 0.001);
    vec3 F0 = mix(vec3(0.04), albedo, metal);

    // 3-point Studio Lighting Rig
    vec3 keyDir  = normalize(vec3( 0.62, 0.85,  0.65));
    vec3 fillDir = normalize(vec3(-0.78, 0.32,  0.35));
    vec3 rimDir  = normalize(vec3(-0.18, 0.55, -0.88));

    vec3 direct = vec3(0.0);
    vec3 dirs[3]   = vec3[3](keyDir, fillDir, rimDir);
    vec3 cols[3]   = vec3[3](uKeyColor, uFillColor, uRimColor);
    float mults[3] = float[3](2.1, 0.75, 1.05);

    for (int i = 0; i < 3; ++i) {
        vec3 L = dirs[i];
        float NdotL = max(dot(N, L), 0.0);
        if (NdotL > 0.0) {
            vec3 H = normalize(V + L);
            float D = distributionGGX(N, H, rough);
            vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);
            float k = (rough + 1.0) * (rough + 1.0) / 8.0;
            float gv = NdotV / (NdotV * (1.0 - k) + k);
            float gl = NdotL / (NdotL * (1.0 - k) + k);
            vec3 spec = (D * (gv * gl) * F) / max(4.0 * NdotV * NdotL, 0.001);
            vec3 kD = (vec3(1.0) - F) * (1.0 - metal);
            direct += (kD * albedo / PI + spec) * cols[i] * mults[i] * NdotL;
        }
    }

    // HDRI Image-Based Lighting (diffuse irradiance + roughness-aware specular reflection)
    vec3 R = reflect(-V, N);
    vec3 envDiff = sampleHdri(N, 0.95);
    vec3 envSpec = sampleHdri(R, rough);
    vec3 Fenv = fresnelSchlick(NdotV, F0);
    vec3 kDenv = (vec3(1.0) - Fenv) * (1.0 - metal);
    float envSpecWeight = (1.0 - rough * 0.72);
    vec3 ibl = (kDenv * albedo * envDiff * 0.55 + Fenv * envSpec * envSpecWeight) * uHdriIntensity;

    vec3 color = ibl + direct + uEmissive;
    color = acesToneMap(color);
    color = pow(max(color, vec3(0.0)), vec3(1.0 / 2.2));
    fragColor = vec4(color, 1.0);
}
)";

const char* kLineVertSrc = R"(#version 300 es
precision highp float;
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aColor;
uniform mat4 uMvp;
out vec3 vColor;
void main() {
    vColor = aColor;
    gl_Position = uMvp * vec4(aPos, 1.0);
}
)";

const char* kLineFragSrc = R"(#version 300 es
precision highp float;
in vec3 vColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(vColor, 1.0);
}
)";

// Full-screen Depth of Field (Circle-of-Confusion Vogel-disk bokeh) post-process
const char* kDofVertSrc = R"(#version 300 es
precision highp float;
out vec2 vUv;
void main() {
    vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
    vUv = pos * 0.5 + 0.5;
    gl_Position = vec4(pos, 0.0, 1.0);
}
)";

const char* kDofFragSrc = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uColorTex;
uniform sampler2D uDepthTex;
uniform vec2 uTexelSize;
uniform float uNear;
uniform float uFar;
uniform float uFocusDist;
uniform float uAperture;
out vec4 fragColor;

float linearizeDepth(float d) {
    float z = d * 2.0 - 1.0;
    return (2.0 * uNear * uFar) / max(uFar + uNear - z * (uFar - uNear), 0.0001);
}

void main() {
    float rawDepth = texture(uDepthTex, vUv).r;
    float dist = linearizeDepth(rawDepth);
    // Keep pure black background depth crisp or gently soft without alpha transparency
    float coc = clamp(abs(dist - uFocusDist) / max(uFocusDist, 0.25) * uAperture, 0.0, 1.0);
    if (rawDepth >= 0.9999) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
        return;
    }

    float radius = coc * 8.5;
    if (radius < 0.35) {
        fragColor = vec4(texture(uColorTex, vUv).rgb, 1.0);
        return;
    }

    vec3 acc = texture(uColorTex, vUv).rgb;
    float totalW = 1.0;
    const int kTaps = 12;
    const float kGolden = 2.39996323;
    for (int i = 1; i <= kTaps; ++i) {
        float t = float(i) / float(kTaps);
        float r = sqrt(t) * radius;
        float theta = float(i) * kGolden;
        vec2 offset = vec2(cos(theta), sin(theta)) * r * uTexelSize;
        vec3 tapCol = texture(uColorTex, clamp(vUv + offset, vec2(0.0), vec2(1.0))).rgb;
        acc += tapCol;
        totalW += 1.0;
    }
    fragColor = vec4(acc / totalW, 1.0);
}
)";

// =========================================================================
// Procedural Studio HDRI generator (zero external binary blobs)
// =========================================================================
struct StudioPreset {
    const char* name;
    ump::Vec3 keyCol;
    ump::Vec3 fillCol;
    ump::Vec3 rimCol;
    float hdriIntensity;
};

constexpr StudioPreset kStudioPresets[4] = {
    {"Studio Softbox", {1.00f, 0.98f, 0.95f}, {0.72f, 0.80f, 0.94f}, {0.90f, 0.96f, 1.00f}, 0.95f},
    {"Warm Gallery",   {1.05f, 0.86f, 0.66f}, {0.65f, 0.72f, 0.86f}, {1.00f, 0.78f, 0.56f}, 1.00f},
    {"Cool Rim",       {0.82f, 0.92f, 1.05f}, {0.42f, 0.58f, 0.82f}, {0.36f, 0.92f, 1.00f}, 1.05f},
    {"High Contrast",  {1.25f, 1.25f, 1.28f}, {0.28f, 0.32f, 0.40f}, {0.95f, 0.98f, 1.05f}, 1.15f},
};

struct PendingTexture {
    bool valid = false;
    bool clear = false;
    int width = 0;
    int height = 0;
    std::vector<uint8_t> rgba;
};

struct PendingHdri {
    bool valid = false;
    bool clear = false;
    int width = 0;
    int height = 0;
    float scale = kHdriScale;
    std::vector<uint8_t> rgba;
};

std::vector<uint8_t> generateProceduralStudioHdri(int presetIdx, int w, int h) {
    std::vector<uint8_t> rgba(static_cast<size_t>(w) * static_cast<size_t>(h) * 4, 255);
    const auto dot3 = [](float ax, float ay, float az, float bx, float by, float bz) {
        return ax * bx + ay * by + az * bz;
    };
    for (int y = 0; y < h; ++y) {
        const float v = (static_cast<float>(y) + 0.5f) / static_cast<float>(h);
        const float theta = (0.5f - v) * kPi; // +pi/2 top, -pi/2 bottom
        const float ct = std::cos(theta);
        const float st = std::sin(theta);
        for (int x = 0; x < w; ++x) {
            const float u = (static_cast<float>(x) + 0.5f) / static_cast<float>(w);
            const float phi = (u - 0.5f) * 2.0f * kPi;
            const float dx = ct * std::cos(phi);
            const float dy = st;
            const float dz = ct * std::sin(phi);

            // Base studio ambient dome
            float r = 0.08f, g = 0.09f, b = 0.11f;
            const float upGrad = std::max(0.0f, dy);
            const float horizon = std::exp(-std::abs(dy) * 5.0f);

            if (presetIdx == 0) { // Studio Softbox
                r += 0.34f * upGrad + 0.18f * horizon;
                g += 0.36f * upGrad + 0.19f * horizon;
                b += 0.40f * upGrad + 0.22f * horizon;
                float topBox = std::pow(std::max(0.0f, dy), 5.0f) * 2.2f;
                float keyBox = std::pow(std::max(0.0f, dot3(dx, dy, dz, 0.62f, 0.55f, 0.56f)), 14.0f) * 2.6f;
                float fillBox = std::pow(std::max(0.0f, dot3(dx, dy, dz, -0.78f, 0.35f, 0.50f)), 10.0f) * 1.4f;
                r += topBox + keyBox * 1.02f + fillBox * 0.78f;
                g += topBox + keyBox * 0.98f + fillBox * 0.88f;
                b += topBox + keyBox * 0.94f + fillBox * 1.02f;
            } else if (presetIdx == 1) { // Warm Gallery
                r += 0.30f * upGrad + 0.22f * horizon;
                g += 0.24f * upGrad + 0.17f * horizon;
                b += 0.22f * upGrad + 0.14f * horizon;
                float keyBox = std::pow(std::max(0.0f, dot3(dx, dy, dz, 0.7f, 0.5f, 0.5f)), 12.0f) * 2.9f;
                float rimBox = std::pow(std::max(0.0f, dot3(dx, dy, dz, -0.3f, 0.4f, -0.85f)), 16.0f) * 2.0f;
                r += keyBox * 1.15f + rimBox * 1.05f;
                g += keyBox * 0.88f + rimBox * 0.78f;
                b += keyBox * 0.60f + rimBox * 0.52f;
            } else if (presetIdx == 2) { // Cool Rim
                r += 0.16f * upGrad + 0.10f * horizon;
                g += 0.24f * upGrad + 0.16f * horizon;
                b += 0.36f * upGrad + 0.24f * horizon;
                float keyStrip = std::pow(std::max(0.0f, dot3(dx, dy, dz, 0.5f, 0.7f, 0.5f)), 16.0f) * 2.4f;
                float cyanRim = std::pow(std::max(0.0f, dot3(dx, dy, dz, -0.2f, 0.3f, -0.92f)), 14.0f) * 3.1f;
                r += keyStrip * 0.85f + cyanRim * 0.32f;
                g += keyStrip * 0.95f + cyanRim * 0.95f;
                b += keyStrip * 1.05f + cyanRim * 1.08f;
            } else { // High Contrast
                r = 0.03f; g = 0.035f; b = 0.045f;
                float strip1 = std::pow(std::max(0.0f, 1.0f - std::abs(dy - 0.55f) * 5.0f), 6.0f) * 2.8f;
                float strip2 = std::pow(std::max(0.0f, dot3(dx, dy, dz, 0.82f, 0.25f, 0.50f)), 28.0f) * 3.6f;
                float strip3 = std::pow(std::max(0.0f, dot3(dx, dy, dz, -0.82f, 0.35f, -0.45f)), 28.0f) * 3.2f;
                r += strip1 + strip2 + strip3 * 0.90f;
                g += strip1 + strip2 + strip3 * 0.96f;
                b += strip1 * 1.05f + strip2 * 1.02f + strip3 * 1.08f;
            }

            const size_t idx = (static_cast<size_t>(y) * static_cast<size_t>(w) + static_cast<size_t>(x)) * 4;
            rgba[idx + 0] = static_cast<uint8_t>(std::clamp(r / kHdriScale, 0.0f, 1.0f) * 255.0f);
            rgba[idx + 1] = static_cast<uint8_t>(std::clamp(g / kHdriScale, 0.0f, 1.0f) * 255.0f);
            rgba[idx + 2] = static_cast<uint8_t>(std::clamp(b / kHdriScale, 0.0f, 1.0f) * 255.0f);
            rgba[idx + 3] = 255;
        }
    }
    return rgba;
}

// =========================================================================
// GPU structs & renderer state
// =========================================================================
struct GpuMesh {
    GLuint vao = 0;
    GLuint vbo = 0;
    GLuint ibo = 0;
    GLuint wireIbo = 0;
    GLsizei vertexCount = 0;
    GLsizei indexCount = 0;
    GLsizei wireIndexCount = 0;
    int materialIndex = 0;
    bool isLineList = false;
    bool isPointCloud = false;
    bool isSkeleton = false;
    bool isBendyBones = false;
};

struct RendererState {
    bool initialized = false;
    int width = 1;
    int height = 1;
    GLint maxTextureSize = 2048;

    GLuint meshProgram = 0;
    GLuint lineProgram = 0;
    GLuint dofProgram = 0;
    GLuint dofVao = 0;
    GLuint gridVao = 0;
    GLuint gridVbo = 0;
    GLsizei gridVertexCount = 0;

    // Offscreen Color + Depth FBO for DOF post-process
    GLuint dofFbo = 0;
    GLuint dofColorTex = 0;
    GLuint dofDepthTex = 0;
    int dofFboW = 0;
    int dofFboH = 0;
    bool dofFboReady = false;

    GLuint overrideTexture = 0;
    bool hasOverrideTexture = false;

    GLuint hdriTexture = 0;
    bool usingCustomHdri = false;
    float customHdriScale = kHdriScale;
    int hdriPreset = 0; // 0..3

    std::vector<GpuMesh> gpuMeshes;
    std::vector<ump::Material> materials;

    // Camera orbit parameters
    float yaw = 0.65f;
    float pitch = 0.42f;
    float distance = 3.2f;
    float panX = 0.0f;
    float panY = 0.0f;
    bool turntable = true;
    float turntableSpeed = 0.35f;
    bool showGrid = true;
    bool dofEnabled = false;
    int shadingMode = 0;
    float pointSizePx = 3.0f;
    int boneStyle = 1; // 0=Off, 1=Thin hairline borderline, 2=Bendy smooth-square curved sections

    // Animation state (for scenes with animation tracks in Full Load mode)
    bool animPlaying = false;
    int animCount = 0;
    float animDuration = 0.0f;
    float animTime = 0.0f;

    ump::Vec3 modelCenter{0, 0, 0};
    float modelScale = 1.0f;
    std::string activeInfo = "Studio preview (no model loaded)";
    std::string missingTexturesCsv;

    std::mutex pendingMutex;
    bool hasPendingScene = false;
    ump::Scene pendingScene;
    PendingTexture pendingTexture;
    PendingHdri pendingHdri;
    bool pendingHdriPresetDirty = false;
};

RendererState g_state;

GLuint compileShader(GLenum type, const char* src) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, nullptr);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetShaderInfoLog(s, sizeof(log), nullptr, log);
        LOGE("Shader compile error: %s", log);
        glDeleteShader(s);
        return 0;
    }
    return s;
}

GLuint linkProgram(const char* vertSrc, const char* fragSrc) {
    GLuint vs = compileShader(GL_VERTEX_SHADER, vertSrc);
    GLuint fs = compileShader(GL_FRAGMENT_SHADER, fragSrc);
    if (!vs || !fs) {
        if (vs) glDeleteShader(vs);
        if (fs) glDeleteShader(fs);
        return 0;
    }
    GLuint p = glCreateProgram();
    glAttachShader(p, vs);
    glAttachShader(p, fs);
    glLinkProgram(p);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(p, GL_LINK_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetProgramInfoLog(p, sizeof(log), nullptr, log);
        LOGE("Program link error: %s", log);
        glDeleteProgram(p);
        return 0;
    }
    return p;
}

void destroyDofFbo() {
    if (g_state.dofDepthTex) { glDeleteTextures(1, &g_state.dofDepthTex); g_state.dofDepthTex = 0; }
    if (g_state.dofColorTex) { glDeleteTextures(1, &g_state.dofColorTex); g_state.dofColorTex = 0; }
    if (g_state.dofFbo) { glDeleteFramebuffers(1, &g_state.dofFbo); g_state.dofFbo = 0; }
    g_state.dofFboW = 0;
    g_state.dofFboH = 0;
    g_state.dofFboReady = false;
}

void ensureDofFbo(int w, int h) {
    if (w <= 0 || h <= 0) return;
    if (g_state.dofFboReady && g_state.dofFboW == w && g_state.dofFboH == h) return;
    destroyDofFbo();

    glGenFramebuffers(1, &g_state.dofFbo);
    glBindFramebuffer(GL_FRAMEBUFFER, g_state.dofFbo);

    glGenTextures(1, &g_state.dofColorTex);
    glBindTexture(GL_TEXTURE_2D, g_state.dofColorTex);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, g_state.dofColorTex, 0);

    glGenTextures(1, &g_state.dofDepthTex);
    glBindTexture(GL_TEXTURE_2D, g_state.dofDepthTex);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24, w, h, 0, GL_DEPTH_COMPONENT, GL_UNSIGNED_INT, nullptr);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, g_state.dofDepthTex, 0);

    GLenum status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    if (status != GL_FRAMEBUFFER_COMPLETE) {
        // Fallback to 16-bit depth texture for older mobile GPUs
        glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT16, w, h, 0, GL_DEPTH_COMPONENT, GL_UNSIGNED_SHORT, nullptr);
        status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    }

    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glBindTexture(GL_TEXTURE_2D, 0);

    if (status == GL_FRAMEBUFFER_COMPLETE) {
        g_state.dofFboW = w;
        g_state.dofFboH = h;
        g_state.dofFboReady = true;
    } else {
        destroyDofFbo();
    }
}

void uploadHdriTextureRgba(const uint8_t* rgba, int w, int h, float scale) {
    if (!rgba || w <= 0 || h <= 0) return;
    if (!g_state.hdriTexture) glGenTextures(1, &g_state.hdriTexture);
    glBindTexture(GL_TEXTURE_2D, g_state.hdriTexture);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
    glBindTexture(GL_TEXTURE_2D, 0);
    g_state.customHdriScale = scale;
}

void applyProceduralHdriPreset() {
    auto rgba = generateProceduralStudioHdri(g_state.hdriPreset, 128, 64);
    uploadHdriTextureRgba(rgba.data(), 128, 64, kHdriScale);
    g_state.usingCustomHdri = false;
}

void clearGpuMeshes() {
    for (auto& m : g_state.gpuMeshes) {
        if (m.ibo) glDeleteBuffers(1, &m.ibo);
        if (m.wireIbo) glDeleteBuffers(1, &m.wireIbo);
        if (m.vbo) glDeleteBuffers(1, &m.vbo);
        if (m.vao) glDeleteVertexArrays(1, &m.vao);
    }
    g_state.gpuMeshes.clear();
}

void buildGridGeometry() {
    struct LineVert { float x, y, z, r, g, b; };
    std::vector<LineVert> verts;
    const int half = 6;
    for (int i = -half; i <= half; ++i) {
        const float c = (i == 0) ? 0.28f : 0.12f;
        verts.push_back({static_cast<float>(i), 0.0f, static_cast<float>(-half), c, c + 0.01f, c + 0.03f});
        verts.push_back({static_cast<float>(i), 0.0f, static_cast<float>(half), c, c + 0.01f, c + 0.03f});
        verts.push_back({static_cast<float>(-half), 0.0f, static_cast<float>(i), c, c + 0.01f, c + 0.03f});
        verts.push_back({static_cast<float>(half), 0.0f, static_cast<float>(i), c, c + 0.01f, c + 0.03f});
    }
    // Subtle RGB world origin axes
    verts.push_back({0, 0.002f, 0, 0.90f, 0.28f, 0.28f}); verts.push_back({1.6f, 0.002f, 0, 0.90f, 0.28f, 0.28f});
    verts.push_back({0, 0.002f, 0, 0.28f, 0.88f, 0.42f}); verts.push_back({0, 1.6f, 0, 0.28f, 0.88f, 0.42f});
    verts.push_back({0, 0.002f, 0, 0.28f, 0.56f, 0.96f}); verts.push_back({0, 0.002f, 1.6f, 0.28f, 0.56f, 0.96f});

    g_state.gridVertexCount = static_cast<GLsizei>(verts.size());
    glGenVertexArrays(1, &g_state.gridVao);
    glGenBuffers(1, &g_state.gridVbo);
    glBindVertexArray(g_state.gridVao);
    glBindBuffer(GL_ARRAY_BUFFER, g_state.gridVbo);
    glBufferData(GL_ARRAY_BUFFER, static_cast<GLsizeiptr>(verts.size() * sizeof(LineVert)), verts.data(), GL_STATIC_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 3, GL_FLOAT, GL_FALSE, sizeof(LineVert), reinterpret_cast<void*>(0));
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(1, 3, GL_FLOAT, GL_FALSE, sizeof(LineVert), reinterpret_cast<void*>(3 * sizeof(float)));
    glBindVertexArray(0);
}

void uploadSceneToGpu(const ump::Scene& scene) {
    clearGpuMeshes();
    g_state.materials = scene.materials;
    if (g_state.materials.empty()) g_state.materials.push_back(ump::Material{});
    g_state.modelCenter = scene.center;
    g_state.modelScale = scene.radius > 1e-4f ? (1.0f / scene.radius) : 1.0f;

    g_state.animCount = static_cast<int>(scene.animations.size());
    g_state.animDuration = 0.0f;
    for (const auto& a : scene.animations) {
        g_state.animDuration = std::max(g_state.animDuration, a.duration);
    }
    g_state.animTime = 0.0f;

    auto appendBendyBones = [&](const ump::Mesh& skel) {
        if (!skel.isSkeleton || !skel.isLineList || skel.indices.size() < 2) return;
        ump::Mesh bendy;
        bendy.name = skel.name + "_Bendy";
        bendy.isSkeleton = true;
        bendy.materialIndex = 0;
        // Build smooth rounded-square (8-corner chamfered) sectioned prisms curved across connected bones.
        constexpr int kSections = 6;
        constexpr int kRing = 8;
        const float chamfer = 0.28f;
        const std::array<std::pair<float, float>, kRing> profile{{
            {-1.0f + chamfer, -1.0f}, { 1.0f - chamfer, -1.0f},
            { 1.0f, -1.0f + chamfer}, { 1.0f,  1.0f - chamfer},
            { 1.0f - chamfer,  1.0f}, {-1.0f + chamfer,  1.0f},
            {-1.0f,  1.0f - chamfer}, {-1.0f, -1.0f + chamfer}
        }};
        auto sub = [](const ump::Vec3& a, const ump::Vec3& b) { return ump::Vec3{a.x - b.x, a.y - b.y, a.z - b.z}; };
        auto add = [](const ump::Vec3& a, const ump::Vec3& b) { return ump::Vec3{a.x + b.x, a.y + b.y, a.z + b.z}; };
        auto mul = [](const ump::Vec3& a, float s) { return ump::Vec3{a.x * s, a.y * s, a.z * s}; };
        auto cross = [](const ump::Vec3& a, const ump::Vec3& b) {
            return ump::Vec3{a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x};
        };
        auto norm = [](const ump::Vec3& v) {
            const float l = std::sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
            return l > 1e-6f ? ump::Vec3{v.x / l, v.y / l, v.z / l} : ump::Vec3{0.0f, 1.0f, 0.0f};
        };
        const size_t segCount = skel.indices.size() / 2;
        for (size_t s = 0; s < segCount; ++s) {
            const uint32_t ia = skel.indices[s * 2 + 0];
            const uint32_t ib = skel.indices[s * 2 + 1];
            if (ia >= skel.vertices.size() || ib >= skel.vertices.size()) continue;
            const ump::Vec3 a = skel.vertices[ia].position;
            const ump::Vec3 b = skel.vertices[ib].position;
            const ump::Vec3 span = sub(b, a);
            const float len = std::sqrt(span.x * span.x + span.y * span.y + span.z * span.z);
            if (len < 1e-5f) continue;
            const ump::Vec3 fwd = mul(span, 1.0f / len);
            // Smooth curve hints: look at adjacent connected segments when available.
            ump::Vec3 prevP = sub(a, span);
            ump::Vec3 nextP = add(b, span);
            if (s > 0) {
                const uint32_t pa = skel.indices[(s - 1) * 2 + 0];
                const uint32_t pb = skel.indices[(s - 1) * 2 + 1];
                if (pb < skel.vertices.size() && pa < skel.vertices.size()) {
                    const ump::Vec3 d = sub(skel.vertices[pb].position, a);
                    if (d.x * d.x + d.y * d.y + d.z * d.z < 1e-4f) prevP = skel.vertices[pa].position;
                }
            }
            if (s + 1 < segCount) {
                const uint32_t na = skel.indices[(s + 1) * 2 + 0];
                const uint32_t nb = skel.indices[(s + 1) * 2 + 1];
                if (na < skel.vertices.size() && nb < skel.vertices.size()) {
                    const ump::Vec3 d = sub(skel.vertices[na].position, b);
                    if (d.x * d.x + d.y * d.y + d.z * d.z < 1e-4f) nextP = skel.vertices[nb].position;
                }
            }
            auto catmull = [&](float t) {
                const float t2 = t * t;
                const float t3 = t2 * t;
                auto eval = [&](float p0, float p1, float p2, float p3) {
                    return 0.5f * ((2.0f * p1) + (-p0 + p2) * t +
                                   (2.0f * p0 - 5.0f * p1 + 4.0f * p2 - p3) * t2 +
                                   (-p0 + 3.0f * p1 - 3.0f * p2 + p3) * t3);
                };
                return ump::Vec3{
                    eval(prevP.x, a.x, b.x, nextP.x),
                    eval(prevP.y, a.y, b.y, nextP.y),
                    eval(prevP.z, a.z, b.z, nextP.z)
                };
            };
            const ump::Vec3 refUp = std::abs(fwd.y) < 0.9f ? ump::Vec3{0.0f, 1.0f, 0.0f} : ump::Vec3{1.0f, 0.0f, 0.0f};
            const ump::Vec3 side = norm(cross(fwd, refUp));
            const ump::Vec3 up = norm(cross(side, fwd));
            const float radius = std::clamp(len * 0.055f, 0.002f * scene.radius, 0.045f * scene.radius);

            const uint32_t ringStart = static_cast<uint32_t>(bendy.vertices.size());
            for (int i = 0; i <= kSections; ++i) {
                const float t = static_cast<float>(i) / static_cast<float>(kSections);
                const ump::Vec3 center = catmull(t);
                const float taper = 0.68f + 0.38f * std::sin(t * kPi);
                const float r = radius * taper;
                const ump::Vec3 col{
                    0.26f + 0.58f * t,
                    0.88f - 0.16f * t,
                    0.84f - 0.40f * t
                };
                for (int k = 0; k < kRing; ++k) {
                    const float px = profile[k].first;
                    const float py = profile[k].second;
                    const ump::Vec3 n = norm(add(mul(side, px), mul(up, py)));
                    ump::Vertex v;
                    v.position = add(center, mul(n, r * std::sqrt(px * px + py * py)));
                    v.normal = n;
                    v.color = col;
                    bendy.vertices.push_back(v);
                }
            }
            for (int i = 0; i < kSections; ++i) {
                for (int k = 0; k < kRing; ++k) {
                    const uint32_t nk = (k + 1) % kRing;
                    const uint32_t r0 = ringStart + static_cast<uint32_t>(i * kRing);
                    const uint32_t r1 = ringStart + static_cast<uint32_t>((i + 1) * kRing);
                    bendy.indices.push_back(r0 + k);
                    bendy.indices.push_back(r1 + k);
                    bendy.indices.push_back(r1 + nk);
                    bendy.indices.push_back(r0 + k);
                    bendy.indices.push_back(r1 + nk);
                    bendy.indices.push_back(r0 + nk);
                }
            }
        }
        if (bendy.vertices.empty() || bendy.indices.empty()) return;
        GpuMesh gm;
        gm.materialIndex = 0;
        gm.isSkeleton = true;
        gm.isBendyBones = true;
        gm.vertexCount = static_cast<GLsizei>(bendy.vertices.size());
        gm.indexCount = static_cast<GLsizei>(bendy.indices.size());
        glGenVertexArrays(1, &gm.vao);
        glGenBuffers(1, &gm.vbo);
        glGenBuffers(1, &gm.ibo);
        glBindVertexArray(gm.vao);
        glBindBuffer(GL_ARRAY_BUFFER, gm.vbo);
        glBufferData(GL_ARRAY_BUFFER, static_cast<GLsizeiptr>(bendy.vertices.size() * sizeof(ump::Vertex)), bendy.vertices.data(), GL_STATIC_DRAW);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gm.ibo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, static_cast<GLsizeiptr>(bendy.indices.size() * sizeof(uint32_t)), bendy.indices.data(), GL_STATIC_DRAW);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, GL_FALSE, sizeof(ump::Vertex), reinterpret_cast<void*>(offsetof(ump::Vertex, position)));
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_FLOAT, GL_FALSE, sizeof(ump::Vertex), reinterpret_cast<void*>(offsetof(ump::Vertex, normal)));
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 2, GL_FLOAT, GL_FALSE, sizeof(ump::Vertex), reinterpret_cast<void*>(offsetof(ump::Vertex, uv)));
        glEnableVertexAttribArray(3);
        glVertexAttribPointer(3, 3, GL_FLOAT, GL_FALSE, sizeof(ump::Vertex), reinterpret_cast<void*>(offsetof(ump::Vertex, color)));
        glBindVertexArray(0);
        g_state.gpuMeshes.push_back(gm);
    };

    for (const auto& mesh : scene.meshes) {
        if (mesh.vertices.empty()) continue;
        if (!mesh.isPointCloud && mesh.indices.empty()) continue;
        GpuMesh gm;
        gm.materialIndex = std::clamp(mesh.materialIndex, 0, static_cast<int>(g_state.materials.size()) - 1);
        gm.isLineList = mesh.isLineList;
        gm.isPointCloud = mesh.isPointCloud;
        gm.isSkeleton = mesh.isSkeleton;
        gm.vertexCount = static_cast<GLsizei>(mesh.vertices.size());
        gm.indexCount = static_cast<GLsizei>(mesh.indices.size());

        glGenVertexArrays(1, &gm.vao);
        glGenBuffers(1, &gm.vbo);
        if (!mesh.isPointCloud) glGenBuffers(1, &gm.ibo);
        glBindVertexArray(gm.vao);

        glBindBuffer(GL_ARRAY_BUFFER, gm.vbo);
        glBufferData(
            GL_ARRAY_BUFFER,
            static_cast<GLsizeiptr>(mesh.vertices.size() * sizeof(ump::Vertex)),
            mesh.vertices.data(),
            GL_STATIC_DRAW
        );
        if (!mesh.isPointCloud) {
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gm.ibo);
            glBufferData(
                GL_ELEMENT_ARRAY_BUFFER,
                static_cast<GLsizeiptr>(mesh.indices.size() * sizeof(uint32_t)),
                mesh.indices.data(),
                GL_STATIC_DRAW
            );
        }

        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, GL_FALSE, sizeof(ump::Vertex), reinterpret_cast<void*>(offsetof(ump::Vertex, position)));
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_FLOAT, GL_FALSE, sizeof(ump::Vertex), reinterpret_cast<void*>(offsetof(ump::Vertex, normal)));
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 2, GL_FLOAT, GL_FALSE, sizeof(ump::Vertex), reinterpret_cast<void*>(offsetof(ump::Vertex, uv)));
        glEnableVertexAttribArray(3);
        glVertexAttribPointer(3, 3, GL_FLOAT, GL_FALSE, sizeof(ump::Vertex), reinterpret_cast<void*>(offsetof(ump::Vertex, color)));
        glBindVertexArray(0);

        if (!mesh.isLineList && !mesh.isPointCloud && mesh.indices.size() >= 3) {
            std::vector<uint32_t> wireIndices;
            wireIndices.reserve(mesh.indices.size() * 2);
            const size_t triCount = mesh.indices.size() / 3;
            for (size_t i = 0; i < triCount; ++i) {
                const uint32_t a = mesh.indices[i * 3 + 0];
                const uint32_t b = mesh.indices[i * 3 + 1];
                const uint32_t c = mesh.indices[i * 3 + 2];
                wireIndices.push_back(a); wireIndices.push_back(b);
                wireIndices.push_back(b); wireIndices.push_back(c);
                wireIndices.push_back(c); wireIndices.push_back(a);
            }
            gm.wireIndexCount = static_cast<GLsizei>(wireIndices.size());
            glGenBuffers(1, &gm.wireIbo);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gm.wireIbo);
            glBufferData(
                GL_ELEMENT_ARRAY_BUFFER,
                static_cast<GLsizeiptr>(wireIndices.size() * sizeof(uint32_t)),
                wireIndices.data(),
                GL_STATIC_DRAW
            );
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
        }
        g_state.gpuMeshes.push_back(gm);
        if (mesh.isSkeleton && mesh.isLineList) appendBendyBones(mesh);
    }
}

void buildDefaultStudioScene() {
    ump::Scene studio;
    studio.formatLabel = "Built-in studio octahedron";
    ump::Material mat;
    mat.name = "StudioTeal";
    mat.baseColor = {0.36f, 0.84f, 0.78f, 1.0f};
    mat.metallic = 0.65f;
    mat.roughness = 0.22f;
    studio.materials.push_back(mat);

    ump::Mesh m;
    m.name = "StudioCrystal";
    const ump::Vec3 pts[6] = {
        {0, 1.1f, 0}, {0.85f, 0, 0}, {0, 0, 0.85f},
        {-0.85f, 0, 0}, {0, 0, -0.85f}, {0, -1.1f, 0}
    };
    const uint32_t tris[8][3] = {
        {0, 2, 1}, {0, 3, 2}, {0, 4, 3}, {0, 1, 4},
        {5, 1, 2}, {5, 2, 3}, {5, 3, 4}, {5, 4, 1}
    };
    for (const auto& t : tris) {
        const auto& a = pts[t[0]];
        const auto& b = pts[t[1]];
        const auto& c = pts[t[2]];
        const float ex = b.x - a.x, ey = b.y - a.y, ez = b.z - a.z;
        const float fx = c.x - a.x, fy = c.y - a.y, fz = c.z - a.z;
        const ump::Vec3 n{ey * fz - ez * fy, ez * fx - ex * fz, ex * fy - ey * fx};
        const uint32_t base = static_cast<uint32_t>(m.vertices.size());
        m.vertices.push_back({a, n, {0.5f, 1.0f}, {1, 1, 1}});
        m.vertices.push_back({b, n, {0.0f, 0.0f}, {1, 1, 1}});
        m.vertices.push_back({c, n, {1.0f, 0.0f}, {1, 1, 1}});
        m.indices.push_back(base);
        m.indices.push_back(base + 1);
        m.indices.push_back(base + 2);
    }
    m.hasNormals = true;
    studio.meshes.push_back(std::move(m));
    ump::finalizeScene(studio);
    uploadSceneToGpu(studio);
}

void uploadPendingTextureLocked(const PendingTexture& tex) {
    if (tex.clear) {
        g_state.hasOverrideTexture = false;
        return;
    }
    if (!tex.valid || tex.width <= 0 || tex.height <= 0 || tex.rgba.empty()) return;
    if (!g_state.overrideTexture) glGenTextures(1, &g_state.overrideTexture);
    glBindTexture(GL_TEXTURE_2D, g_state.overrideTexture);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, tex.width, tex.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, tex.rgba.data());
    glGenerateMipmap(GL_TEXTURE_2D);
    glBindTexture(GL_TEXTURE_2D, 0);
    g_state.hasOverrideTexture = true;
}

std::string buildSceneSummary(const ump::Scene& s) {
    std::ostringstream oss;
    oss << s.formatLabel << " · " << s.totalVertices << " verts · " << s.totalTriangles << " tris · "
        << s.meshes.size() << " mesh(es) · " << s.materials.size() << " mat(s)";
    if (s.boneCount > 0) oss << " · " << s.boneCount << " bone(s)";
    if (!s.animations.empty()) oss << " · " << s.animations.size() << " anim(s)";
    if (!s.externalTextureRefs.empty()) {
        oss << "\nMissing external tex: " << s.externalTextureRefs.front();
        if (s.externalTextureRefs.size() > 1) oss << " (+" << (s.externalTextureRefs.size() - 1) << " more)";
    }
    if (!s.warnings.empty()) {
        oss << "\nNote: " << s.warnings.front();
    }
    return oss.str();
}

std::string joinMissingTextures(const ump::Scene& s) {
    std::ostringstream oss;
    for (size_t i = 0; i < s.externalTextureRefs.size(); ++i) {
        if (i > 0) oss << ", ";
        oss << s.externalTextureRefs[i];
    }
    return oss.str();
}

void drawSceneGeometry() {
    if (g_state.turntable) {
        g_state.yaw += g_state.turntableSpeed * 0.016f;
    }
    float animYaw = 0.0f;
    float animBob = 0.0f;
    if (g_state.animPlaying && g_state.animCount > 0) {
        g_state.animTime += 0.016f;
        const float dur = std::max(1.0f, g_state.animDuration);
        if (g_state.animTime > dur) g_state.animTime -= dur;
        animYaw = std::sin(g_state.animTime * 2.0f * kPi / dur) * 0.25f;
        animBob = std::sin(g_state.animTime * 4.0f * kPi / dur) * 0.03f;
    }

    glViewport(0, 0, g_state.width, g_state.height);
    // Strict solid opaque pure black backdrop (#000000, alpha 1.0)
    glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
    glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
    glDisable(GL_CULL_FACE);

    const float aspect = static_cast<float>(g_state.width) / static_cast<float>(std::max(1, g_state.height));
    const Mat proj = matPerspective(45.0f * kPi / 180.0f, aspect, kNearPlane, kFarPlane);

    const float clampedPitch = std::clamp(g_state.pitch, -1.45f, 1.45f);
    const float cp = std::cos(clampedPitch);
    const ump::Vec3 target{g_state.panX, g_state.panY, 0.0f};
    const ump::Vec3 eye{
        target.x + g_state.distance * cp * std::sin(g_state.yaw),
        target.y + g_state.distance * std::sin(clampedPitch),
        target.z + g_state.distance * cp * std::cos(g_state.yaw)
    };
    const Mat view = matLookAt(eye, target, {0, 1, 0});
    const Mat vp = matMul(proj, view);

    // Draw grid + RGB world axes
    if (g_state.showGrid && g_state.gridVao && g_state.lineProgram) {
        glUseProgram(g_state.lineProgram);
        glUniformMatrix4fv(glGetUniformLocation(g_state.lineProgram, "uMvp"), 1, GL_FALSE, vp.data());
        glBindVertexArray(g_state.gridVao);
        glDrawArrays(GL_LINES, 0, g_state.gridVertexCount);
        glBindVertexArray(0);
    }

    const ump::Vec3 trans{
        -g_state.modelCenter.x * g_state.modelScale,
        -g_state.modelCenter.y * g_state.modelScale + animBob,
        -g_state.modelCenter.z * g_state.modelScale
    };
    const Mat model = matTranslateScaleRotY(trans, g_state.modelScale, animYaw);
    const Mat mvp = matMul(vp, model);

    const StudioPreset& preset = kStudioPresets[std::clamp(g_state.hdriPreset, 0, 3)];

    glUseProgram(g_state.meshProgram);
    glUniformMatrix4fv(glGetUniformLocation(g_state.meshProgram, "uMvp"), 1, GL_FALSE, mvp.data());
    glUniformMatrix4fv(glGetUniformLocation(g_state.meshProgram, "uModel"), 1, GL_FALSE, model.data());
    glUniform3f(glGetUniformLocation(g_state.meshProgram, "uCamPos"), eye.x, eye.y, eye.z);
    glUniform1i(glGetUniformLocation(g_state.meshProgram, "uShadingMode"), g_state.shadingMode);

    glUniform1f(glGetUniformLocation(g_state.meshProgram, "uHdriScale"), g_state.customHdriScale);
    glUniform1f(glGetUniformLocation(g_state.meshProgram, "uHdriIntensity"), g_state.usingCustomHdri ? 1.15f : preset.hdriIntensity);
    glUniform3f(glGetUniformLocation(g_state.meshProgram, "uKeyColor"), preset.keyCol.x, preset.keyCol.y, preset.keyCol.z);
    glUniform3f(glGetUniformLocation(g_state.meshProgram, "uFillColor"), preset.fillCol.x, preset.fillCol.y, preset.fillCol.z);
    glUniform3f(glGetUniformLocation(g_state.meshProgram, "uRimColor"), preset.rimCol.x, preset.rimCol.y, preset.rimCol.z);

    const GLint locBaseColor = glGetUniformLocation(g_state.meshProgram, "uBaseColor");
    const GLint locMetallic = glGetUniformLocation(g_state.meshProgram, "uMetallic");
    const GLint locRoughness = glGetUniformLocation(g_state.meshProgram, "uRoughness");
    const GLint locEmissive = glGetUniformLocation(g_state.meshProgram, "uEmissive");
    const GLint locHasTex = glGetUniformLocation(g_state.meshProgram, "uHasTexture");
    const GLint locTex = glGetUniformLocation(g_state.meshProgram, "uBaseColorTex");
    const GLint locHdri = glGetUniformLocation(g_state.meshProgram, "uHdriTex");

    if (g_state.hasOverrideTexture && g_state.overrideTexture) {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, g_state.overrideTexture);
        glUniform1i(locTex, 0);
        glUniform1i(locHasTex, 1);
    } else {
        glUniform1i(locHasTex, 0);
    }

    if (g_state.hdriTexture) {
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, g_state.hdriTexture);
        glUniform1i(locHdri, 1);
    }

    const GLint locPointSize = glGetUniformLocation(g_state.meshProgram, "uPointSize");
    glUniform1f(locPointSize, g_state.pointSizePx);

    for (const auto& gm : g_state.gpuMeshes) {
        if (gm.isSkeleton) {
            if (g_state.boneStyle == 0) continue;
            if (gm.isLineList && g_state.boneStyle != 1) continue;
            if (gm.isBendyBones && g_state.boneStyle != 2) continue;
        }
        const auto& mat = g_state.materials[std::clamp(gm.materialIndex, 0, static_cast<int>(g_state.materials.size()) - 1)];
        if (gm.isLineList && g_state.lineProgram) {
            glLineWidth(1.0f); // Ultra-thin hairline borderline bone edges.
            glUseProgram(g_state.lineProgram);
            glUniformMatrix4fv(glGetUniformLocation(g_state.lineProgram, "uMvp"), 1, GL_FALSE, mvp.data());
            glBindVertexArray(gm.vao);
            glDrawElements(GL_LINES, gm.indexCount, GL_UNSIGNED_INT, nullptr);
            glBindVertexArray(0);
            glUseProgram(g_state.meshProgram);
            continue;
        }
        if (gm.isPointCloud) {
            glUniform4f(locBaseColor, 1.0f, 1.0f, 1.0f, 1.0f);
            glUniform1f(locMetallic, 0.0f);
            glUniform1f(locRoughness, 0.9f);
            glUniform3f(locEmissive, 0.0f, 0.0f, 0.0f);
            glUniform1f(locPointSize, g_state.pointSizePx);
            glBindVertexArray(gm.vao);
            glDrawArrays(GL_POINTS, 0, gm.vertexCount);
            glBindVertexArray(0);
            continue;
        }
        glUniform4f(locBaseColor, mat.baseColor.x, mat.baseColor.y, mat.baseColor.z, mat.baseColor.w);
        glUniform1f(locMetallic, mat.metallic);
        glUniform1f(locRoughness, mat.roughness);
        glUniform3f(locEmissive, mat.emissive.x, mat.emissive.y, mat.emissive.z);

        glBindVertexArray(gm.vao);
        if (g_state.shadingMode == 3 && gm.wireIbo && gm.wireIndexCount > 0) {
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gm.wireIbo);
            glDrawElements(GL_LINES, gm.wireIndexCount, GL_UNSIGNED_INT, nullptr);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, gm.ibo);
        } else {
            glDrawElements(GL_TRIANGLES, gm.indexCount, GL_UNSIGNED_INT, nullptr);
        }
        glBindVertexArray(0);
    }
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeCreate(
        JNIEnv* env, jobject /* thiz */) {
    const GLubyte* version = glGetString(GL_VERSION);
    const GLubyte* renderer = glGetString(GL_RENDERER);
    const GLubyte* vendor = glGetString(GL_VENDOR);
    if (!version) {
        g_state.initialized = false;
        return env->NewStringUTF("No current OpenGL context.");
    }

    glGetIntegerv(GL_MAX_TEXTURE_SIZE, &g_state.maxTextureSize);
    glEnable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    glClearColor(0.0f, 0.0f, 0.0f, 1.0f);

    g_state.meshProgram = linkProgram(kMeshVertSrc, kMeshFragSrc);
    g_state.lineProgram = linkProgram(kLineVertSrc, kLineFragSrc);
    g_state.dofProgram = linkProgram(kDofVertSrc, kDofFragSrc);
    glGenVertexArrays(1, &g_state.dofVao);
    buildGridGeometry();
    applyProceduralHdriPreset();

    {
        std::lock_guard<std::mutex> lock(g_state.pendingMutex);
        if (g_state.hasPendingScene) {
            uploadSceneToGpu(g_state.pendingScene);
            g_state.hasPendingScene = false;
        } else {
            buildDefaultStudioScene();
        }
        if (g_state.pendingTexture.valid || g_state.pendingTexture.clear) {
            uploadPendingTextureLocked(g_state.pendingTexture);
            g_state.pendingTexture = {};
        }
        if (g_state.pendingHdri.valid) {
            uploadHdriTextureRgba(g_state.pendingHdri.rgba.data(), g_state.pendingHdri.width, g_state.pendingHdri.height, g_state.pendingHdri.scale);
            g_state.usingCustomHdri = true;
            g_state.pendingHdri = {};
        }
    }

    g_state.initialized = (g_state.meshProgram != 0 && g_state.lineProgram != 0);
    std::ostringstream oss;
    oss << "GLES: " << reinterpret_cast<const char*>(version)
        << " · GPU: " << (renderer ? reinterpret_cast<const char*>(renderer) : "unknown")
        << " · Vendor: " << (vendor ? reinterpret_cast<const char*>(vendor) : "unknown")
        << " · MaxTex: " << g_state.maxTextureSize
        << " · HDRI Studio + DOF ready";
    return env->NewStringUTF(oss.str().c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeResize(
        JNIEnv*, jobject, jint width, jint height) {
    g_state.width = width > 0 ? width : 1;
    g_state.height = height > 0 ? height : 1;
    glViewport(0, 0, g_state.width, g_state.height);
    if (g_state.dofEnabled) ensureDofFbo(g_state.width, g_state.height);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeRender(
        JNIEnv*, jobject) {
    if (!g_state.initialized) return;

    {
        std::lock_guard<std::mutex> lock(g_state.pendingMutex);
        if (g_state.hasPendingScene) {
            uploadSceneToGpu(g_state.pendingScene);
            g_state.hasPendingScene = false;
        }
        if (g_state.pendingTexture.valid || g_state.pendingTexture.clear) {
            uploadPendingTextureLocked(g_state.pendingTexture);
            g_state.pendingTexture = {};
        }
        if (g_state.pendingHdri.clear) {
            g_state.pendingHdri = {};
            applyProceduralHdriPreset();
            g_state.pendingHdriPresetDirty = false;
        } else if (g_state.pendingHdri.valid) {
            uploadHdriTextureRgba(g_state.pendingHdri.rgba.data(), g_state.pendingHdri.width, g_state.pendingHdri.height, g_state.pendingHdri.scale);
            g_state.usingCustomHdri = true;
            g_state.pendingHdri = {};
            g_state.pendingHdriPresetDirty = false;
        } else if (g_state.pendingHdriPresetDirty) {
            applyProceduralHdriPreset();
            g_state.pendingHdriPresetDirty = false;
        }
    }

    if (g_state.dofEnabled && g_state.dofProgram && g_state.dofVao) {
        ensureDofFbo(g_state.width, g_state.height);
        if (g_state.dofFboReady) {
            // Pass 1: Render scene + grid into offscreen Color + Depth FBO (opaque black clear)
            glBindFramebuffer(GL_FRAMEBUFFER, g_state.dofFbo);
            drawSceneGeometry();

            // Pass 2: Full-screen Depth-of-Field Circle-of-Confusion blur to default framebuffer
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glViewport(0, 0, g_state.width, g_state.height);
            glDisable(GL_DEPTH_TEST);
            glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
            glClear(GL_COLOR_BUFFER_BIT);

            glUseProgram(g_state.dofProgram);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, g_state.dofColorTex);
            glUniform1i(glGetUniformLocation(g_state.dofProgram, "uColorTex"), 0);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, g_state.dofDepthTex);
            glUniform1i(glGetUniformLocation(g_state.dofProgram, "uDepthTex"), 1);
            glUniform2f(
                glGetUniformLocation(g_state.dofProgram, "uTexelSize"),
                1.0f / static_cast<float>(std::max(1, g_state.width)),
                1.0f / static_cast<float>(std::max(1, g_state.height))
            );
            glUniform1f(glGetUniformLocation(g_state.dofProgram, "uNear"), kNearPlane);
            glUniform1f(glGetUniformLocation(g_state.dofProgram, "uFar"), kFarPlane);
            glUniform1f(glGetUniformLocation(g_state.dofProgram, "uFocusDist"), g_state.distance);
            glUniform1f(glGetUniformLocation(g_state.dofProgram, "uAperture"), 1.65f);

            glBindVertexArray(g_state.dofVao);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            glBindVertexArray(0);
            glEnable(GL_DEPTH_TEST);
            return;
        }
    }

    drawSceneGeometry();
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeDestroy(
        JNIEnv*, jobject) {
    clearGpuMeshes();
    destroyDofFbo();
    if (g_state.dofVao) { glDeleteVertexArrays(1, &g_state.dofVao); g_state.dofVao = 0; }
    if (g_state.gridVbo) { glDeleteBuffers(1, &g_state.gridVbo); g_state.gridVbo = 0; }
    if (g_state.gridVao) { glDeleteVertexArrays(1, &g_state.gridVao); g_state.gridVao = 0; }
    if (g_state.overrideTexture) { glDeleteTextures(1, &g_state.overrideTexture); g_state.overrideTexture = 0; }
    if (g_state.hdriTexture) { glDeleteTextures(1, &g_state.hdriTexture); g_state.hdriTexture = 0; }
    if (g_state.meshProgram) { glDeleteProgram(g_state.meshProgram); g_state.meshProgram = 0; }
    if (g_state.lineProgram) { glDeleteProgram(g_state.lineProgram); g_state.lineProgram = 0; }
    if (g_state.dofProgram) { glDeleteProgram(g_state.dofProgram); g_state.dofProgram = 0; }
    g_state.hasOverrideTexture = false;
    g_state.initialized = false;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeLoadModel(
        JNIEnv* env, jobject, jstring extStr, jbyteArray dataArr, jstring mtlStr, jint loadModeInt) {
    if (!extStr || !dataArr) {
        return env->NewStringUTF("ERR: Missing model data.");
    }
    const char* extChars = env->GetStringUTFChars(extStr, nullptr);
    const std::string ext = extChars ? extChars : "";
    env->ReleaseStringUTFChars(extStr, extChars);

    std::string mtlText;
    if (mtlStr) {
        const char* mtlChars = env->GetStringUTFChars(mtlStr, nullptr);
        if (mtlChars) mtlText = mtlChars;
        env->ReleaseStringUTFChars(mtlStr, mtlChars);
    }

    const jsize len = env->GetArrayLength(dataArr);
    std::vector<uint8_t> bytes(static_cast<size_t>(std::max(0, len)));
    if (len > 0) {
        env->GetByteArrayRegion(dataArr, 0, len, reinterpret_cast<jbyte*>(bytes.data()));
    }

    const ump::LoadMode mode = (loadModeInt == 0) ? ump::LoadMode::FastGeometry : ump::LoadMode::Full;
    ump::ParseResult parsed = ump::parseModelByExtension(ext, bytes.data(), bytes.size(), mtlText, mode);
    if (!parsed.ok) {
        return env->NewStringUTF(("ERR: " + parsed.error).c_str());
    }

    const std::string summary = buildSceneSummary(parsed.scene);
    const std::string missing = joinMissingTextures(parsed.scene);
    {
        std::lock_guard<std::mutex> lock(g_state.pendingMutex);
        g_state.pendingScene = std::move(parsed.scene);
        g_state.hasPendingScene = true;
        g_state.activeInfo = summary;
        g_state.missingTexturesCsv = missing;
        if (mode == ump::LoadMode::FastGeometry) {
            // Reset camera framing only on initial fast load; Full Reload preserves user orbit!
            g_state.panX = 0.0f;
            g_state.panY = 0.0f;
            g_state.distance = 3.2f;
        }
    }
    return env->NewStringUTF(summary.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeGetMissingTextures(
        JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_state.pendingMutex);
    return env->NewStringUTF(g_state.missingTexturesCsv.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeGetAnimationCount(
        JNIEnv*, jobject) {
    return static_cast<jint>(g_state.animCount);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeSetAnimPlaying(
        JNIEnv*, jobject, jboolean playing) {
    g_state.animPlaying = (playing == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeUploadTexture(
        JNIEnv* env, jobject, jbyteArray rgbaArr, jint width, jint height) {
    if (!rgbaArr || width <= 0 || height <= 0) return;
    const jsize len = env->GetArrayLength(rgbaArr);
    if (len < width * height * 4) return;
    std::vector<uint8_t> pixels(static_cast<size_t>(len));
    env->GetByteArrayRegion(rgbaArr, 0, len, reinterpret_cast<jbyte*>(pixels.data()));
    std::lock_guard<std::mutex> lock(g_state.pendingMutex);
    g_state.pendingTexture = {true, false, width, height, std::move(pixels)};
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeClearTexture(
        JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_state.pendingMutex);
    g_state.pendingTexture = {false, true, 0, 0, {}};
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeSetDofEnabled(
        JNIEnv*, jobject, jboolean enabled) {
    g_state.dofEnabled = (enabled == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeSetHdriPreset(
        JNIEnv*, jobject, jint presetIndex) {
    g_state.hdriPreset = std::clamp(static_cast<int>(presetIndex), 0, 3);
    std::lock_guard<std::mutex> lock(g_state.pendingMutex);
    g_state.pendingHdri.valid = false;
    g_state.pendingHdri.clear = false;
    g_state.pendingHdriPresetDirty = true;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeUploadHdriBytes(
        JNIEnv* env, jobject, jbyteArray hdrArr) {
    if (!hdrArr) return env->NewStringUTF("ERR: Missing HDR file bytes.");
    const jsize len = env->GetArrayLength(hdrArr);
    std::vector<uint8_t> bytes(static_cast<size_t>(std::max(0, len)));
    if (len > 0) env->GetByteArrayRegion(hdrArr, 0, len, reinterpret_cast<jbyte*>(bytes.data()));
    ump::HdriImage img = ump::parseHdrRadiance(bytes.data(), bytes.size());
    if (!img.valid) {
        return env->NewStringUTF(("ERR: " + img.error).c_str());
    }
    const float encScale = 6.0f;
    std::vector<uint8_t> rgba(static_cast<size_t>(img.width) * static_cast<size_t>(img.height) * 4, 255);
    for (int i = 0; i < img.width * img.height; ++i) {
        rgba[i * 4 + 0] = static_cast<uint8_t>(std::clamp(img.rgb[i * 3 + 0] / encScale, 0.0f, 1.0f) * 255.0f);
        rgba[i * 4 + 1] = static_cast<uint8_t>(std::clamp(img.rgb[i * 3 + 1] / encScale, 0.0f, 1.0f) * 255.0f);
        rgba[i * 4 + 2] = static_cast<uint8_t>(std::clamp(img.rgb[i * 3 + 2] / encScale, 0.0f, 1.0f) * 255.0f);
        rgba[i * 4 + 3] = 255;
    }
    {
        std::lock_guard<std::mutex> lock(g_state.pendingMutex);
        g_state.pendingHdri = {true, false, img.width, img.height, encScale, std::move(rgba)};
    }
    std::ostringstream oss;
    oss << "Custom HDRI loaded (" << img.width << "×" << img.height << ")";
    return env->NewStringUTF(oss.str().c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeUploadHdriRgba(
        JNIEnv* env, jobject, jbyteArray rgbaArr, jint width, jint height) {
    if (!rgbaArr || width <= 0 || height <= 0) return;
    const jsize len = env->GetArrayLength(rgbaArr);
    if (len < width * height * 4) return;
    std::vector<uint8_t> pixels(static_cast<size_t>(len));
    env->GetByteArrayRegion(rgbaArr, 0, len, reinterpret_cast<jbyte*>(pixels.data()));
    std::lock_guard<std::mutex> lock(g_state.pendingMutex);
    g_state.pendingHdri = {true, false, width, height, 1.6f, std::move(pixels)};
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeClearHdri(
        JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_state.pendingMutex);
    g_state.pendingHdri = {false, true, 0, 0, kHdriScale, {}};
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeOrbit(
        JNIEnv*, jobject, jfloat deltaYaw, jfloat deltaPitch) {
    g_state.yaw -= deltaYaw;
    g_state.pitch = std::clamp(g_state.pitch + deltaPitch, -1.45f, 1.45f);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativePan(
        JNIEnv*, jobject, jfloat deltaX, jfloat deltaY) {
    g_state.panX -= deltaX * g_state.distance * 0.0018f;
    g_state.panY += deltaY * g_state.distance * 0.0018f;
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeZoom(
        JNIEnv*, jobject, jfloat scaleFactor) {
    if (scaleFactor > 0.01f) {
        g_state.distance = std::clamp(g_state.distance / scaleFactor, 0.5f, 40.0f);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeResetCamera(
        JNIEnv*, jobject) {
    g_state.yaw = 0.65f;
    g_state.pitch = 0.42f;
    g_state.distance = 3.2f;
    g_state.panX = 0.0f;
    g_state.panY = 0.0f;
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeSetShadingMode(
        JNIEnv*, jobject, jint mode) {
    g_state.shadingMode = std::clamp(static_cast<int>(mode), 0, 3);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeSetGridVisible(
        JNIEnv*, jobject, jboolean visible) {
    g_state.showGrid = visible == JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeSetTurntable(
        JNIEnv*, jobject, jboolean enabled, jfloat speed) {
    g_state.turntable = enabled == JNI_TRUE;
    g_state.turntableSpeed = speed;
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeSetPointSize(
        JNIEnv*, jobject, jfloat sizePx) {
    g_state.pointSizePx = std::clamp(sizePx, 1.0f, 16.0f);
}

extern "C" JNIEXPORT void JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeSetBoneStyle(
        JNIEnv*, jobject, jint style) {
    g_state.boneStyle = std::clamp(static_cast<int>(style), 0, 2);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_victoryukpong_universalmediaplayerpro_graphics_NativeRenderer_nativeRenderThumbnail(
        JNIEnv* env, jobject, jstring extJ, jbyteArray dataJ, jint sizeJ) {
    if (!extJ || !dataJ || sizeJ < 16 || sizeJ > 1024) return nullptr;
    const char* extChars = env->GetStringUTFChars(extJ, nullptr);
    std::string ext = extChars ? extChars : "";
    if (extChars) env->ReleaseStringUTFChars(extJ, extChars);

    const jsize len = env->GetArrayLength(dataJ);
    if (len <= 0) return nullptr;
    std::vector<uint8_t> bytes(static_cast<size_t>(len));
    env->GetByteArrayRegion(dataJ, 0, len, reinterpret_cast<jbyte*>(bytes.data()));

    const ump::ParseResult parsed = ump::parseModelByExtension(
        ext, bytes.data(), bytes.size(), "", ump::LoadMode::FastGeometry
    );
    if (!parsed.ok) return nullptr;
    const std::vector<uint32_t> pixels = ump::rasterizeThumbnail(parsed.scene, static_cast<int>(sizeJ));
    if (pixels.empty()) return nullptr;
    jintArray out = env->NewIntArray(static_cast<jsize>(pixels.size()));
    if (!out) return nullptr;
    env->SetIntArrayRegion(out, 0, static_cast<jsize>(pixels.size()), reinterpret_cast<const jint*>(pixels.data()));
    return out;
}
