#pragma once

// Quaternion orbit camera shared by the renderer and the host tests.
// Orientation = yaw about the fixed world up, then pitch about the camera's local right axis.
// Pitch is clamped short of the poles, so the up vector never degenerates (no gimbal lock).

#include "SceneTypes.h"

#include <algorithm>
#include <cmath>

namespace ump {

struct Quat { float x = 0, y = 0, z = 0, w = 1; };

inline Quat quatAxisAngle(const Vec3& axis, float a) {
    const float s = std::sin(a * 0.5f);
    return {axis.x * s, axis.y * s, axis.z * s, std::cos(a * 0.5f)};
}

inline Quat quatMul(const Quat& a, const Quat& b) {
    return {a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
            a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
            a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
            a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z};
}

inline Vec3 quatRotate(const Quat& q, const Vec3& v) {
    const Vec3 t{2.0f * (q.y * v.z - q.z * v.y), 2.0f * (q.z * v.x - q.x * v.z), 2.0f * (q.x * v.y - q.y * v.x)};
    return {v.x + q.w * t.x + (q.y * t.z - q.z * t.y),
            v.y + q.w * t.y + (q.z * t.x - q.x * t.z),
            v.z + q.w * t.z + (q.x * t.y - q.y * t.x)};
}

class OrbitCamera {
public:
    static constexpr float kPitchLimit = 1.50f;
    static constexpr float kFovY = 0.7853981634f;

    float yaw = 0.65f;
    float pitch = 0.42f; // positive looks down from above
    float distance = 3.2f;
    float aspect = 1.0f;
    Vec3 target{};

    Quat orientation() const {
        return quatMul(quatAxisAngle({0, 1, 0}, yaw), quatAxisAngle({1, 0, 0}, -pitch));
    }
    Vec3 eye() const {
        const Vec3 back = quatRotate(orientation(), {0, 0, distance});
        return {target.x + back.x, target.y + back.y, target.z + back.z};
    }
    Vec3 up() const { return quatRotate(orientation(), {0, 1, 0}); }
    Vec3 right() const { return quatRotate(orientation(), {1, 0, 0}); }

    void orbit(float dYaw, float dPitch) {
        yaw = std::remainder(yaw + dYaw, 6.283185307f);
        pitch = std::clamp(pitch + dPitch, -kPitchLimit, kPitchLimit);
    }
    // dx/dy are screen pixels (y grows downwards). The model follows the finger.
    void pan(float dx, float dy, float viewportHeight) {
        const float perPixel = 2.0f * distance * std::tan(kFovY * 0.5f) / std::max(1.0f, viewportHeight);
        const Vec3 r = right(), u = up();
        target.x += (-dx * r.x + dy * u.x) * perPixel;
        target.y += (-dx * r.y + dy * u.y) * perPixel;
        target.z += (-dx * r.z + dy * u.z) * perPixel;
    }
    void zoom(float factor) {
        if (factor > 0.01f) distance = std::clamp(distance / factor, 0.15f, 60.0f);
    }
    // Frames a unit-radius model at the origin, for both portrait and landscape.
    void fit() {
        const float halfY = kFovY * 0.5f;
        const float halfX = std::atan(std::tan(halfY) * std::max(0.05f, aspect));
        distance = 1.08f / std::sin(std::min(halfX, halfY));
        target = {};
    }
    void reset() {
        yaw = 0.65f;
        pitch = 0.42f;
        fit();
    }
    float nearPlane() const { return std::max(0.01f, (distance - 2.5f) * 0.5f); }
    float farPlane() const { return distance + 30.0f; }
};

} // namespace ump
