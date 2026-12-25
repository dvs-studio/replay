#include "MeshParsers.h"

#include <cmath>
#include <cstdint>
#include <cstring>
#include <iostream>
#include <stdexcept>
#include <string>
#include <vector>

namespace {

void require(bool condition, const std::string& message) {
    if (!condition) throw std::runtime_error(message);
}

void appendU32LE(std::vector<uint8_t>& out, uint32_t value) {
    out.push_back(static_cast<uint8_t>(value & 0xFFU));
    out.push_back(static_cast<uint8_t>((value >> 8U) & 0xFFU));
    out.push_back(static_cast<uint8_t>((value >> 16U) & 0xFFU));
    out.push_back(static_cast<uint8_t>((value >> 24U) & 0xFFU));
}

void appendU32BE(std::vector<uint8_t>& out, uint32_t value) {
    out.push_back(static_cast<uint8_t>((value >> 24U) & 0xFFU));
    out.push_back(static_cast<uint8_t>((value >> 16U) & 0xFFU));
    out.push_back(static_cast<uint8_t>((value >> 8U) & 0xFFU));
    out.push_back(static_cast<uint8_t>(value & 0xFFU));
}

void appendFloatLE(std::vector<uint8_t>& out, float value) {
    uint32_t bits = 0;
    std::memcpy(&bits, &value, sizeof(bits));
    appendU32LE(out, bits);
}

void appendFloatBE(std::vector<uint8_t>& out, float value) {
    uint32_t bits = 0;
    std::memcpy(&bits, &value, sizeof(bits));
    appendU32BE(out, bits);
}

std::vector<uint8_t> makeBinaryPly(bool bigEndian) {
    const std::string header = bigEndian
        ? "ply\nformat binary_big_endian 1.0\nelement vertex 3\nproperty float x\nproperty float y\nproperty float z\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nelement face 1\nproperty list uchar int vertex_indices\nend_header\n"
        : "ply\nformat binary_little_endian 1.0\nelement vertex 3\nproperty float x\nproperty float y\nproperty float z\nproperty uchar red\nproperty uchar green\nproperty uchar blue\nelement face 1\nproperty list uchar int vertex_indices\nend_header\n";
    std::vector<uint8_t> bytes(header.begin(), header.end());
    const auto appendFloat = bigEndian ? appendFloatBE : appendFloatLE;
    for (const auto& v : std::vector<std::vector<float>>{
             {0.0f, 0.0f, 0.0f}, {1.0f, 0.0f, 0.0f}, {0.0f, 1.0f, 0.0f}}) {
        appendFloat(bytes, v[0]); appendFloat(bytes, v[1]); appendFloat(bytes, v[2]);
        bytes.push_back(255); bytes.push_back(64); bytes.push_back(0);
    }
    bytes.push_back(3); // uchar list count
    const auto appendIndex = bigEndian ? appendU32BE : appendU32LE;
    appendIndex(bytes, 0); appendIndex(bytes, 1); appendIndex(bytes, 2);
    return bytes;
}

void testAsciiConcavePolygon() {
    const std::string ply =
        "ply\nformat ascii 1.0\n"
        "element vertex 5\n"
        "property float x\nproperty float y\nproperty float z\n"
        "property uchar red\nproperty uchar green\nproperty uchar blue\n"
        "element face 1\nproperty list uchar int vertex_indices\nend_header\n"
        "0 0 0 255 0 0\n"
        "2 0 0 0 255 0\n"
        "1 1 0 0 0 255\n"
        "2 2 0 255 255 0\n"
        "0 2 0 255 255 255\n"
        "5 0 1 2 3 4\n";
    const auto result = ump::parsePlyAscii(ply);
    require(result.ok, "ASCII PLY failed: " + result.error);
    require(result.scene.meshes.size() == 1, "ASCII PLY should produce one mesh");
    const auto& mesh = result.scene.meshes.front();
    require(mesh.vertices.size() == 5, "ASCII PLY vertex count mismatch");
    require(mesh.indices.size() == 9, "Concave pentagon should triangulate to three triangles");
    require(mesh.hasVertexColors, "ASCII PLY vertex colors were not detected");
    require(mesh.vertices.front().color.x > 0.99f, "ASCII PLY red channel was not normalized");
}

void testBinaryLittleEndian() {
    const auto bytes = makeBinaryPly(false);
    const auto result = ump::parsePly(bytes.data(), bytes.size());
    require(result.ok, "Binary little-endian PLY failed: " + result.error);
    require(result.scene.formatLabel.find("Little Endian") != std::string::npos, "Little-endian format label missing");
    const auto& mesh = result.scene.meshes.front();
    require(mesh.vertices.size() == 3 && mesh.indices.size() == 3, "Little-endian PLY geometry mismatch");
    require(mesh.hasVertexColors && mesh.vertices[0].color.x > 0.99f, "Little-endian PLY colors mismatch");
}

void testBinaryBigEndian() {
    const auto bytes = makeBinaryPly(true);
    const auto result = ump::parsePly(bytes.data(), bytes.size());
    require(result.ok, "Binary big-endian PLY failed: " + result.error);
    require(result.scene.formatLabel.find("Big Endian") != std::string::npos, "Big-endian format label missing");
    const auto& mesh = result.scene.meshes.front();
    require(mesh.vertices.size() == 3 && mesh.indices.size() == 3, "Big-endian PLY geometry mismatch");
    require(std::abs(mesh.vertices[1].position.x - 1.0f) < 1e-5f, "Big-endian float decoding mismatch");
}

void testPointCloud() {
    const std::string ply =
        "ply\nformat ascii 1.0\nelement vertex 2\n"
        "property float x\nproperty float y\nproperty float z\nend_header\n"
        "0 0 0\n1 2 3\n";
    const auto result = ump::parsePlyAscii(ply);
    require(result.ok, "ASCII point-cloud PLY failed: " + result.error);
    require(result.scene.meshes.front().isPointCloud, "Face-less PLY must be identified as a point cloud");
    require(result.scene.meshes.front().indices.empty(), "Point cloud should not fabricate triangle indices");
}

void testTruncatedBinary() {
    auto bytes = makeBinaryPly(false);
    bytes.resize(bytes.size() - 3);
    const auto result = ump::parsePly(bytes.data(), bytes.size());
    require(!result.ok, "Truncated binary PLY must fail safely");
}

} // namespace

int main() {
    try {
        testAsciiConcavePolygon();
        testBinaryLittleEndian();
        testBinaryBigEndian();
        testPointCloud();
        testTruncatedBinary();
        std::cout << "Native PLY tests: 5/5 passed (ASCII concave triangulation, binary LE/BE, point cloud, truncation).\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "Native parser test failure: " << error.what() << "\n";
        return 1;
    }
}
