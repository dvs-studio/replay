#pragma once

#include <array>
#include <cstdint>
#include <string>
#include <vector>

namespace ump {

enum class LoadMode : int {
    FastGeometry = 0,
    Full = 1
};

struct Vec2 {
    float x = 0.0f;
    float y = 0.0f;
};

struct Vec3 {
    float x = 0.0f;
    float y = 0.0f;
    float z = 0.0f;
};

struct Vec4 {
    float x = 0.0f;
    float y = 0.0f;
    float z = 0.0f;
    float w = 1.0f;
};

struct Mat4 {
    std::array<float, 16> m{
        1, 0, 0, 0,
        0, 1, 0, 0,
        0, 0, 1, 0,
        0, 0, 0, 1
    };

    static Mat4 identity() { return Mat4{}; }
};

struct Material {
    std::string name = "Default";
    Vec4 baseColor{0.76f, 0.80f, 0.86f, 1.0f};
    float metallic = 0.15f;
    float roughness = 0.58f;
    Vec3 emissive{0.0f, 0.0f, 0.0f};
    bool doubleSided = true;
    std::string baseColorTextureRef; // Relative path / filename from MTL, glTF, DAE, FBX, X, 3DS, or LWO
    std::vector<uint8_t> embeddedImage; // Encoded PNG/JPEG bytes stored inside the model file
    int alphaMode = 0; // 0 opaque, 1 mask, 2 blend
    float alphaCutoff = 0.5f;
};

struct Vertex {
    Vec3 position;
    Vec3 normal{0.0f, 1.0f, 0.0f};
    Vec2 uv{0.0f, 0.0f};
    Vec3 color{1.0f, 1.0f, 1.0f};
};

struct Mesh {
    std::string name = "Mesh";
    std::vector<Vertex> vertices;
    std::vector<uint32_t> indices;
    int materialIndex = 0;
    bool isLineList = false;
    bool isPointCloud = false;
    bool hasVertexColors = false;
    bool hasNormals = false;
    bool hasUVs = false;
    bool isSkeleton = false;
};

struct KeyframeTransform {
    float time = 0.0f;
    Vec3 translation{0.0f, 0.0f, 0.0f};
    Vec3 rotationEuler{0.0f, 0.0f, 0.0f}; // radians XYZ
    Vec3 scale{1.0f, 1.0f, 1.0f};
};

struct AnimationTrack {
    std::string targetName;
    std::vector<KeyframeTransform> keyframes;
};

struct AnimationClip {
    std::string name = "Animation";
    float duration = 0.0f;
    std::vector<AnimationTrack> tracks;
};

struct HdriImage {
    bool valid = false;
    int width = 0;
    int height = 0;
    std::vector<float> rgb; // Linear HDR RGB floats (width * height * 3)
    std::string error;
};

struct Scene {
    std::string formatLabel = "None";
    LoadMode loadMode = LoadMode::Full;
    std::vector<Material> materials;
    std::vector<Mesh> meshes;
    std::vector<AnimationClip> animations;
    std::vector<std::vector<Vec3>> lineFrames; // BVH: skeleton line-vertex positions per frame
    float frameTime = 0.0f;
    Vec3 boundsMin{0.0f, 0.0f, 0.0f};
    Vec3 boundsMax{0.0f, 0.0f, 0.0f};
    Vec3 center{0.0f, 0.0f, 0.0f};
    float radius = 1.0f;
    size_t totalVertices = 0;
    size_t totalTriangles = 0;
    size_t boneCount = 0;
    bool hasSkeleton = false;
    bool hasEmbeddedTextures = false;
    std::vector<std::string> warnings;
    std::vector<std::string> externalTextureRefs;
};

struct ParseResult {
    bool ok = false;
    std::string error;
    Scene scene;
};

} // namespace ump
