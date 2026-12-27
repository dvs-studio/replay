#pragma once

// Small CPU rasteriser for 3D file thumbnails: no GL context, safe on any worker thread.

#include "OrbitCamera.h"
#include "SceneTypes.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

namespace ump {

// Returns size*size ARGB pixels; the background is transparent. Empty when nothing can be drawn.
inline std::vector<uint32_t> rasterizeThumbnail(const Scene& scene, int size) {
    if (size < 16 || size > 1024 || scene.meshes.empty()) return {};
    OrbitCamera camera;
    camera.aspect = 1.0f;
    camera.reset();
    const Vec3 eye = camera.eye(), right = camera.right(), up = camera.up();
    const Vec3 back = quatRotate(camera.orientation(), {0, 0, 1});
    const float focal = 1.0f / std::tan(OrbitCamera::kFovY * 0.5f);
    const float scale = 1.0f / std::max(1e-6f, scene.radius);

    std::vector<uint32_t> pixels(static_cast<size_t>(size * size), 0u);
    std::vector<float> depth(pixels.size(), 0.0f); // stores 1/z, larger is nearer
    struct P { float x, y, w; };

    auto project = [&](const Vec3& v) {
        const Vec3 p{(v.x - scene.center.x) * scale - eye.x, (v.y - scene.center.y) * scale - eye.y,
                     (v.z - scene.center.z) * scale - eye.z};
        const float z = -(p.x * back.x + p.y * back.y + p.z * back.z);
        if (!(z > 0.05f)) return P{0, 0, 0};
        const float x = (p.x * right.x + p.y * right.y + p.z * right.z) * focal / z;
        const float y = (p.x * up.x + p.y * up.y + p.z * up.z) * focal / z;
        return P{(x * 0.5f + 0.5f) * size, (0.5f - y * 0.5f) * size, 1.0f / z};
    };
    auto plot = [&](int x, int y, float w, uint32_t argb) {
        if (x < 0 || y < 0 || x >= size || y >= size) return;
        const size_t at = static_cast<size_t>(y * size + x);
        if (w > depth[at]) { depth[at] = w; pixels[at] = argb; }
    };
    auto pack = [](const Vec3& c, float light) {
        auto channel = [light](float v) {
            return static_cast<uint32_t>(std::pow(std::clamp(v * light, 0.0f, 1.0f), 1.0f / 2.2f) * 255.0f + 0.5f);
        };
        return 0xFF000000u | (channel(c.x) << 16) | (channel(c.y) << 8) | channel(c.z);
    };

    for (const Mesh& mesh : scene.meshes) {
        Vec3 base{0.76f, 0.80f, 0.86f};
        if (mesh.materialIndex >= 0 && static_cast<size_t>(mesh.materialIndex) < scene.materials.size()) {
            const auto& c = scene.materials[static_cast<size_t>(mesh.materialIndex)].baseColor;
            base = {c.x, c.y, c.z};
        }
        auto colorOf = [&](const Vertex& v) {
            if (!mesh.hasVertexColors) return base;
            return mesh.isPointCloud || mesh.isLineList ? v.color : Vec3{base.x * v.color.x, base.y * v.color.y, base.z * v.color.z};
        };
        if (mesh.isPointCloud) {
            for (const auto& v : mesh.vertices) {
                const P p = project(v.position);
                if (p.w <= 0) continue;
                const uint32_t c = pack(colorOf(v), 1.0f);
                for (int dy = 0; dy < 2; ++dy)
                    for (int dx = 0; dx < 2; ++dx) plot(static_cast<int>(p.x) + dx, static_cast<int>(p.y) + dy, p.w, c);
            }
            continue;
        }
        const size_t step = mesh.isLineList ? 2 : 3;
        for (size_t i = 0; i + step <= mesh.indices.size(); i += step) {
            bool valid = true;
            for (size_t k = 0; k < step; ++k) valid = valid && mesh.indices[i + k] < mesh.vertices.size();
            if (!valid) continue;
            const Vertex& a = mesh.vertices[mesh.indices[i]];
            const Vertex& b = mesh.vertices[mesh.indices[i + 1]];
            const P pa = project(a.position), pb = project(b.position);
            if (pa.w <= 0 || pb.w <= 0) continue;
            if (mesh.isLineList) {
                const uint32_t color = pack(colorOf(a), 1.0f);
                const int n = 1 + static_cast<int>(std::min(2048.0f, std::max(std::abs(pb.x - pa.x), std::abs(pb.y - pa.y))));
                for (int s = 0; s <= n; ++s) {
                    const float t = static_cast<float>(s) / n;
                    plot(static_cast<int>(pa.x + (pb.x - pa.x) * t), static_cast<int>(pa.y + (pb.y - pa.y) * t),
                         pa.w + (pb.w - pa.w) * t, color);
                }
                continue;
            }
            const Vertex& c = mesh.vertices[mesh.indices[i + 2]];
            const P pc = project(c.position);
            if (pc.w <= 0) continue;
            const float area = (pb.x - pa.x) * (pc.y - pa.y) - (pb.y - pa.y) * (pc.x - pa.x);
            if (std::abs(area) < 1e-6f) continue;
            const Vec3 u{b.position.x - a.position.x, b.position.y - a.position.y, b.position.z - a.position.z};
            const Vec3 v{c.position.x - a.position.x, c.position.y - a.position.y, c.position.z - a.position.z};
            const Vec3 n{u.y * v.z - u.z * v.y, u.z * v.x - u.x * v.z, u.x * v.y - u.y * v.x};
            const float len = std::sqrt(n.x * n.x + n.y * n.y + n.z * n.z);
            const float facing = len > 0 ? std::abs(n.x * back.x + n.y * back.y + n.z * back.z) / len : 0.0f;
            const uint32_t color = pack(colorOf(a), 0.2f + 0.8f * facing);
            const int minX = std::max(0, static_cast<int>(std::floor(std::min({pa.x, pb.x, pc.x}))));
            const int maxX = std::min(size - 1, static_cast<int>(std::ceil(std::max({pa.x, pb.x, pc.x}))));
            const int minY = std::max(0, static_cast<int>(std::floor(std::min({pa.y, pb.y, pc.y}))));
            const int maxY = std::min(size - 1, static_cast<int>(std::ceil(std::max({pa.y, pb.y, pc.y}))));
            for (int y = minY; y <= maxY; ++y) {
                for (int x = minX; x <= maxX; ++x) {
                    const float px = x + 0.5f, py = y + 0.5f;
                    const float wa = ((pb.x - px) * (pc.y - py) - (pb.y - py) * (pc.x - px)) / area;
                    const float wb = ((pc.x - px) * (pa.y - py) - (pc.y - py) * (pa.x - px)) / area;
                    const float wc = 1.0f - wa - wb;
                    if (wa < 0 || wb < 0 || wc < 0) continue;
                    plot(x, y, wa * pa.w + wb * pb.w + wc * pc.w, color);
                }
            }
        }
    }
    return pixels;
}

} // namespace ump
