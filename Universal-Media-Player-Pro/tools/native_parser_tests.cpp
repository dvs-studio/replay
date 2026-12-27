#include "MeshParsers.h"
#include "OrbitCamera.h"
#include "ThumbnailRaster.h"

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

void testOrbitCameraStability() {
    ump::OrbitCamera camera;
    for (int i = 0; i < 20000; ++i) camera.orbit(0.013f, 0.7f); // hammer the pole
    require(camera.pitch <= ump::OrbitCamera::kPitchLimit, "Pitch must stay clamped");
    const auto up = camera.up(), eye = camera.eye(), right = camera.right();
    require(up.y > 0.0f, "Camera must never flip over the pole");
    require(std::abs(right.y) < 1e-4f, "Orbit must not introduce roll");
    const float length = std::sqrt(eye.x * eye.x + eye.y * eye.y + eye.z * eye.z);
    require(std::abs(length - camera.distance) < 1e-3f, "Orbit must preserve distance");
    camera.pan(50.0f, 20.0f, 1000.0f);
    camera.reset();
    require(camera.target.x == 0.0f && camera.pitch == 0.42f && camera.yaw == 0.65f, "Reset must restore the view");
}

void testGaussianSplatColor() {
    const std::string ply =
        "ply\nformat ascii 1.0\nelement vertex 2\n"
        "property float x\nproperty float y\nproperty float z\n"
        "property float f_dc_0\nproperty float f_dc_1\nproperty float f_dc_2\nproperty float opacity\nend_header\n"
        "0 0 0 1.7724538 0 -1.7724538 8\n1 1 1 0 0 0 -8\n";
    const auto result = ump::parsePlyAscii(ply);
    require(result.ok, "Splat PLY failed: " + result.error);
    const auto& mesh = result.scene.meshes.front();
    require(mesh.vertices.size() == 1, "Transparent splat must be hidden");
    require(std::abs(mesh.vertices[0].color.x - 1.0f) < 1e-3f && std::abs(mesh.vertices[0].color.z) < 1e-3f,
            "Splat DC colour mismatch");
}

void testBvhMotion() {
    const std::string bvh =
        "HIERARCHY\nROOT Hips\n{\nOFFSET 0 0 0\nCHANNELS 3 Zrotation Xrotation Yrotation\n"
        "JOINT Chest\n{\nOFFSET 0 1 0\nCHANNELS 3 Zrotation Xrotation Yrotation\n"
        "End Site\n{\nOFFSET 0 1 0\n}\n}\n}\nMOTION\nFrames: 2\nFrame Time: 0.1\n"
        "0 0 0 0 0 0\n90 0 0 0 0 0\n";
    const auto result = ump::parseBvh(bvh);
    require(result.ok, "BVH failed: " + result.error);
    require(result.scene.lineFrames.size() == 2, "BVH frames missing");
    const auto& tip = result.scene.lineFrames[1].back();
    require(std::abs(tip.x + 2.0f) < 1e-3f && std::abs(tip.y) < 1e-3f, "BVH rotation mismatch");
}

void testGltfNodeTransformAndDataUri() {
    // One triangle (three float3 positions) translated by its node.
    const std::string gltf =
        R"({"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],)"
        R"("nodes":[{"mesh":0,"translation":[10,0,0]}],)"
        R"("meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}],)"
        R"("accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"}],)"
        R"("bufferViews":[{"buffer":0,"byteLength":36}],)"
        R"("buffers":[{"byteLength":36,"uri":"data:application/octet-stream;base64,AAAAAAAAAAAAAAAAAACAPwAAAAAAAAAAAAAAAAAAgD8AAAAA"}]})";
    const auto result = ump::parseGltfOrGlb(reinterpret_cast<const uint8_t*>(gltf.data()), gltf.size(), false);
    require(result.ok, "glTF failed: " + result.error);
    require(std::abs(result.scene.boundsMin.x - 10.0f) < 1e-4f && std::abs(result.scene.boundsMax.x - 11.0f) < 1e-4f,
            "glTF node translation was not applied");
}

void testThumbnailRaster() {
    const std::string ply =
        "ply\nformat ascii 1.0\nelement vertex 3\nproperty float x\nproperty float y\nproperty float z\n"
        "element face 1\nproperty list uchar int vertex_indices\nend_header\n"
        "-1 -1 0\n1 -1 0\n0 1 0\n3 0 1 2\n";
    const auto result = ump::parsePlyAscii(ply);
    require(result.ok, "Thumbnail fixture failed");
    const auto pixels = ump::rasterizeThumbnail(result.scene, 64);
    require(pixels.size() == 64 * 64, "Thumbnail size mismatch");
    require(pixels[32 * 64 + 32] >> 24 == 0xFF, "Triangle must cover the centre");
    require(pixels[0] == 0u, "Background must stay transparent");
}

// One-triangle fixtures: every importer must return geometry through the public dispatch.
void requireTriangle(const std::string& extension, const std::string& bytes) {
    const auto result = ump::parseModelByExtension(extension, reinterpret_cast<const uint8_t*>(bytes.data()),
                                                   bytes.size(), "", ump::LoadMode::Full);
    require(result.ok, extension + " fixture failed: " + result.error);
    size_t indices = 0;
    for (const auto& mesh : result.scene.meshes) indices += mesh.indices.size();
    require(indices == 3, extension + " fixture: expected one triangle, got " + std::to_string(indices) + " indices");
    require(std::abs(result.scene.radius) > 0.1f, extension + " fixture: empty bounds");
}

std::string le(uint32_t v, int n) {
    std::string s;
    for (int i = 0; i < n; ++i) s += static_cast<char>((v >> (8 * i)) & 0xFF);
    return s;
}
std::string be(uint32_t v, int n) {
    std::string s;
    for (int i = n - 1; i >= 0; --i) s += static_cast<char>((v >> (8 * i)) & 0xFF);
    return s;
}
std::string f32(float f, bool big) {
    uint32_t v;
    std::memcpy(&v, &f, 4);
    return big ? be(v, 4) : le(v, 4);
}

void testImporterSmoke() {
    requireTriangle("stl", "solid t\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid t\n");
    requireTriangle("obj", "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");
    requireTriangle("x", "xof 0303txt 0032\nMesh m {\n3;\n0;0;0;,\n1;0;0;,\n0;1;0;;\n1;\n3;0,1,2;;\n}\n");
    requireTriangle("dae",
        "<?xml version=\"1.0\"?><COLLADA version=\"1.4.1\"><library_geometries><geometry id=\"g\"><mesh>"
        "<source id=\"p\"><float_array id=\"pa\" count=\"9\">0 0 0 1 0 0 0 1 0</float_array><technique_common>"
        "<accessor source=\"#pa\" count=\"3\" stride=\"3\"/></technique_common></source>"
        "<vertices id=\"v\"><input semantic=\"POSITION\" source=\"#p\"/></vertices>"
        "<triangles count=\"1\"><input semantic=\"VERTEX\" source=\"#v\" offset=\"0\"/><p>0 1 2</p></triangles>"
        "</mesh></geometry></library_geometries></COLLADA>");
    requireTriangle("fbx",
        "; FBX 7.4.0 project file\nFBXHeaderExtension:  {\n\tFBXVersion: 7400\n}\nObjects:  {\n"
        "\tGeometry: 1, \"Geometry::t\", \"Mesh\" {\n\t\tVertices: *9 {\n\t\t\ta: 0,0,0,1,0,0,0,1,0\n\t\t}\n"
        "\t\tPolygonVertexIndex: *3 {\n\t\t\ta: 0,1,-3\n\t\t}\n\t}\n}\n");

    // 3DS: MAIN > EDITOR > OBJECT > TRIMESH > (vertex list, face list)
    auto chunk3ds = [](uint16_t id, const std::string& body) { return le(id, 2) + le(static_cast<uint32_t>(body.size() + 6), 4) + body; };
    std::string verts = le(3, 2);
    for (float f : {0.f, 0.f, 0.f, 1.f, 0.f, 0.f, 0.f, 1.f, 0.f}) verts += f32(f, false);
    const std::string faces = le(1, 2) + le(0, 2) + le(1, 2) + le(2, 2) + le(0, 2);
    const std::string trimesh = chunk3ds(0x4100, chunk3ds(0x4110, verts) + chunk3ds(0x4120, faces));
    requireTriangle("3ds", chunk3ds(0x4D4D, chunk3ds(0x3D3D, chunk3ds(0x4000, std::string("t\0", 2) + trimesh))));

    // LWO2: FORM > PNTS + POLS(FACE)
    std::string pnts;
    for (float f : {0.f, 0.f, 0.f, 1.f, 0.f, 0.f, 0.f, 1.f, 0.f}) pnts += f32(f, true);
    const std::string pols = "FACE" + be(3, 2) + be(0, 2) + be(1, 2) + be(2, 2);
    const std::string body = "LWO2" + std::string("PNTS") + be(static_cast<uint32_t>(pnts.size()), 4) + pnts +
                             "POLS" + be(static_cast<uint32_t>(pols.size()), 4) + pols;
    requireTriangle("lwo", "FORM" + be(static_cast<uint32_t>(body.size()), 4) + body);
}

} // namespace

int main() {
    try {
        testAsciiConcavePolygon();
        testBinaryLittleEndian();
        testBinaryBigEndian();
        testPointCloud();
        testTruncatedBinary();
        testOrbitCameraStability();
        testGaussianSplatColor();
        testBvhMotion();
        testGltfNodeTransformAndDataUri();
        testThumbnailRaster();
        testImporterSmoke();
        std::cout << "Native tests: 11/11 passed (PLY, splats, orbit camera, BVH motion, glTF, thumbnail, STL/OBJ/X/DAE/FBX/3DS/LWO smoke).\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "Native parser test failure: " << error.what() << "\n";
        return 1;
    }
}
