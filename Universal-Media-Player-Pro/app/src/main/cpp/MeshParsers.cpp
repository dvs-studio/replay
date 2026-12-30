#include "MeshParsers.h"
#include "LegacyMeshParsers.h"

#include <algorithm>
#include <array>
#include <cctype>
#include <charconv>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <limits>
#include <map>
#include <sstream>
#include <cstddef>
#include <string_view>
#include <utility>
#include <unordered_map>

namespace ump {
namespace {

inline Vec3 sub3(const Vec3& a, const Vec3& b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
inline Vec3 add3(const Vec3& a, const Vec3& b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
inline Vec3 cross3(const Vec3& a, const Vec3& b) {
    return {
        a.y * b.z - a.z * b.y,
        a.z * b.x - a.x * b.z,
        a.x * b.y - a.y * b.x
    };
}
inline float len3(const Vec3& v) { return std::sqrt(v.x * v.x + v.y * v.y + v.z * v.z); }
inline Vec3 norm3(const Vec3& v) {
    const float l = len3(v);
    if (l <= 1e-8f) return {0.0f, 1.0f, 0.0f};
    return {v.x / l, v.y / l, v.z / l};
}

inline std::string trim(const std::string& s) {
    size_t start = 0;
    while (start < s.size() && std::isspace(static_cast<unsigned char>(s[start]))) ++start;
    size_t end = s.size();
    while (end > start && std::isspace(static_cast<unsigned char>(s[end - 1]))) --end;
    return s.substr(start, end - start);
}

inline std::string toLower(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return s;
}

inline uint32_t readU32LE(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

inline uint16_t readU16LE(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

inline float readF32LE(const uint8_t* p) {
    float v = 0.0f;
    std::memcpy(&v, p, sizeof(float));
    return v;
}

// =========================================================================
// Minimal self-contained JSON parser (for glTF 2.0 / GLB metadata parsing)
// =========================================================================
struct JsonVal {
    enum class Type { Null, Bool, Number, String, Array, Object } type = Type::Null;
    bool b = false;
    double n = 0.0;
    std::string s;
    std::vector<JsonVal> a;
    std::map<std::string, JsonVal> o;

    bool isObj() const { return type == Type::Object; }
    bool isArr() const { return type == Type::Array; }
    const JsonVal* get(const std::string& key) const {
        if (!isObj()) return nullptr;
        auto it = o.find(key);
        return it == o.end() ? nullptr : &it->second;
    }
    double numOr(const std::string& key, double fallback) const {
        const auto* v = get(key);
        return (v && v->type == Type::Number) ? v->n : fallback;
    }
    int intOr(const std::string& key, int fallback) const {
        const auto* v = get(key);
        return (v && v->type == Type::Number) ? static_cast<int>(v->n) : fallback;
    }
    std::string strOr(const std::string& key, const std::string& fallback = "") const {
        const auto* v = get(key);
        return (v && v->type == Type::String) ? v->s : fallback;
    }
};

class JsonParser {
public:
    explicit JsonParser(const char* data, size_t size) : p_(data), end_(data + size) {}

    bool parse(JsonVal& out, std::string& err) {
        skipWs();
        if (!parseValue(out, err, 0)) return false;
        skipWs();
        return true;
    }

private:
    const char* p_;
    const char* end_;

    void skipWs() {
        while (p_ < end_ && std::isspace(static_cast<unsigned char>(*p_))) ++p_;
    }

    bool parseValue(JsonVal& out, std::string& err, int depth) {
        if (depth > 64) { err = "JSON nesting too deep."; return false; }
        skipWs();
        if (p_ >= end_) { err = "Unexpected end of JSON."; return false; }
        const char c = *p_;
        if (c == '{') return parseObject(out, err, depth + 1);
        if (c == '[') return parseArray(out, err, depth + 1);
        if (c == '"') {
            out.type = JsonVal::Type::String;
            return parseString(out.s, err);
        }
        if (c == 't' && end_ - p_ >= 4 && std::memcmp(p_, "true", 4) == 0) {
            p_ += 4; out.type = JsonVal::Type::Bool; out.b = true; return true;
        }
        if (c == 'f' && end_ - p_ >= 5 && std::memcmp(p_, "false", 5) == 0) {
            p_ += 5; out.type = JsonVal::Type::Bool; out.b = false; return true;
        }
        if (c == 'n' && end_ - p_ >= 4 && std::memcmp(p_, "null", 4) == 0) {
            p_ += 4; out.type = JsonVal::Type::Null; return true;
        }
        if (c == '-' || std::isdigit(static_cast<unsigned char>(c))) {
            return parseNumber(out, err);
        }
        err = "Unexpected character in JSON.";
        return false;
    }

    bool parseString(std::string& out, std::string& err) {
        if (p_ >= end_ || *p_ != '"') { err = "Expected string quote."; return false; }
        ++p_;
        out.clear();
        while (p_ < end_) {
            const char c = *p_++;
            if (c == '"') return true;
            if (c == '\\') {
                if (p_ >= end_) { err = "Unterminated JSON escape."; return false; }
                const char e = *p_++;
                switch (e) {
                    case '"': out.push_back('"'); break;
                    case '\\': out.push_back('\\'); break;
                    case '/': out.push_back('/'); break;
                    case 'b': out.push_back('\b'); break;
                    case 'f': out.push_back('\f'); break;
                    case 'n': out.push_back('\n'); break;
                    case 'r': out.push_back('\r'); break;
                    case 't': out.push_back('\t'); break;
                    case 'u':
                        if (end_ - p_ < 4) { err = "Invalid unicode escape."; return false; }
                        p_ += 4;
                        out.push_back('?');
                        break;
                    default: out.push_back(e); break;
                }
            } else {
                out.push_back(c);
            }
        }
        err = "Unterminated JSON string.";
        return false;
    }

    bool parseNumber(JsonVal& out, std::string& err) {
        const char* start = p_;
        if (*p_ == '-') ++p_;
        while (p_ < end_ && std::isdigit(static_cast<unsigned char>(*p_))) ++p_;
        if (p_ < end_ && *p_ == '.') {
            ++p_;
            while (p_ < end_ && std::isdigit(static_cast<unsigned char>(*p_))) ++p_;
        }
        if (p_ < end_ && (*p_ == 'e' || *p_ == 'E')) {
            ++p_;
            if (p_ < end_ && (*p_ == '+' || *p_ == '-')) ++p_;
            while (p_ < end_ && std::isdigit(static_cast<unsigned char>(*p_))) ++p_;
        }
        std::string token(start, static_cast<size_t>(p_ - start));
        try {
            out.type = JsonVal::Type::Number;
            out.n = std::stod(token);
            return true;
        } catch (...) {
            err = "Invalid JSON number.";
            return false;
        }
    }

    bool parseArray(JsonVal& out, std::string& err, int depth) {
        out.type = JsonVal::Type::Array;
        ++p_;
        skipWs();
        if (p_ < end_ && *p_ == ']') { ++p_; return true; }
        while (p_ < end_) {
            JsonVal elem;
            if (!parseValue(elem, err, depth)) return false;
            out.a.push_back(std::move(elem));
            skipWs();
            if (p_ < end_ && *p_ == ',') { ++p_; continue; }
            if (p_ < end_ && *p_ == ']') { ++p_; return true; }
            err = "Expected ',' or ']' in JSON array.";
            return false;
        }
        err = "Unterminated JSON array.";
        return false;
    }

    bool parseObject(JsonVal& out, std::string& err, int depth) {
        out.type = JsonVal::Type::Object;
        ++p_;
        skipWs();
        if (p_ < end_ && *p_ == '}') { ++p_; return true; }
        while (p_ < end_) {
            skipWs();
            std::string key;
            if (!parseString(key, err)) return false;
            skipWs();
            if (p_ >= end_ || *p_ != ':') { err = "Expected ':' in JSON object."; return false; }
            ++p_;
            JsonVal val;
            if (!parseValue(val, err, depth)) return false;
            out.o[std::move(key)] = std::move(val);
            skipWs();
            if (p_ < end_ && *p_ == ',') { ++p_; continue; }
            if (p_ < end_ && *p_ == '}') { ++p_; return true; }
            err = "Expected ',' or '}' in JSON object.";
            return false;
        }
        err = "Unterminated JSON object.";
        return false;
    }
};

struct GltfInstance { size_t mesh; std::array<float, 16> world; };

std::array<float, 16> mul4(const std::array<float, 16>& a, const std::array<float, 16>& b) {
    std::array<float, 16> r{};
    for (int c = 0; c < 4; ++c)
        for (int row = 0; row < 4; ++row)
            for (int k = 0; k < 4; ++k) r[c * 4 + row] += a[k * 4 + row] * b[c * 4 + k];
    return r;
}

std::array<float, 16> gltfLocalMatrix(const JsonVal& node) {
    std::array<float, 16> m{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    if (const auto* mat = node.get("matrix"); mat && mat->isArr() && mat->a.size() == 16) {
        for (int i = 0; i < 16; ++i) m[i] = static_cast<float>(mat->a[i].n);
        return m;
    }
    auto vec = [&](const char* key, int n, std::array<float, 4> fallback) {
        const auto* v = node.get(key);
        if (v && v->isArr() && static_cast<int>(v->a.size()) >= n)
            for (int i = 0; i < n; ++i) fallback[i] = static_cast<float>(v->a[i].n);
        return fallback;
    };
    const auto t = vec("translation", 3, {0, 0, 0, 0});
    const auto q = vec("rotation", 4, {0, 0, 0, 1});
    const auto s = vec("scale", 3, {1, 1, 1, 0});
    const float x = q[0], y = q[1], z = q[2], w = q[3];
    m = {(1 - 2 * (y * y + z * z)) * s[0], (2 * (x * y + w * z)) * s[0], (2 * (x * z - w * y)) * s[0], 0,
         (2 * (x * y - w * z)) * s[1], (1 - 2 * (x * x + z * z)) * s[1], (2 * (y * z + w * x)) * s[1], 0,
         (2 * (x * z + w * y)) * s[2], (2 * (y * z - w * x)) * s[2], (1 - 2 * (x * x + y * y)) * s[2], 0,
         t[0], t[1], t[2], 1};
    return m;
}

std::vector<GltfInstance> gltfInstances(const JsonVal& root, size_t meshCount) {
    const std::array<float, 16> identity{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    std::vector<GltfInstance> out;
    const auto* nodes = root.get("nodes");
    if (nodes && nodes->isArr()) {
        std::vector<bool> isChild(nodes->a.size(), false), seen(nodes->a.size(), false);
        for (const auto& n : nodes->a)
            if (const auto* ch = n.get("children"); ch && ch->isArr())
                for (const auto& c : ch->a)
                    if (c.n >= 0 && c.n < nodes->a.size()) isChild[static_cast<size_t>(c.n)] = true;
        std::vector<std::pair<size_t, std::array<float, 16>>> todo;
        for (size_t i = 0; i < nodes->a.size(); ++i) if (!isChild[i]) todo.push_back({i, identity});
        while (!todo.empty()) {
            const auto [index, parent] = todo.back();
            todo.pop_back();
            if (seen[index]) continue; // guards against cyclic files
            seen[index] = true;
            const JsonVal& node = nodes->a[index];
            const auto world = mul4(parent, gltfLocalMatrix(node));
            const int mesh = node.intOr("mesh", -1);
            // Skinned meshes are shown in bind pose, where the node transform does not apply.
            if (mesh >= 0 && static_cast<size_t>(mesh) < meshCount)
                out.push_back({static_cast<size_t>(mesh), node.get("skin") ? identity : world});
            if (const auto* ch = node.get("children"); ch && ch->isArr())
                for (const auto& c : ch->a)
                    if (c.n >= 0 && c.n < nodes->a.size()) todo.push_back({static_cast<size_t>(c.n), world});
        }
    }
    if (out.empty()) for (size_t i = 0; i < meshCount; ++i) out.push_back({i, identity});
    return out;
}

void applyTransform(Mesh& mesh, const std::array<float, 16>& m) {
    // Normals use the cofactor matrix so that non-uniform scale stays correct.
    const Vec3 a{m[0], m[1], m[2]}, b{m[4], m[5], m[6]}, c{m[8], m[9], m[10]};
    const Vec3 bc = cross3(b, c), ca = cross3(c, a), ab = cross3(a, b);
    const float sign = (a.x * bc.x + a.y * bc.y + a.z * bc.z) < 0.0f ? -1.0f : 1.0f;
    for (auto& v : mesh.vertices) {
        const Vec3 p = v.position, n = v.normal;
        v.position = {m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12],
                      m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13],
                      m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]};
        v.normal = norm3({sign * (bc.x * n.x + ca.x * n.y + ab.x * n.z),
                          sign * (bc.y * n.x + ca.y * n.y + ab.y * n.z),
                          sign * (bc.z * n.x + ca.z * n.y + ab.z * n.z)});
    }
}

std::vector<uint8_t> decodeBase64(const std::string& text, size_t start) {
    std::vector<uint8_t> out;
    uint32_t buffer = 0;
    int bits = 0;
    for (size_t i = start; i < text.size(); ++i) {
        const char ch = text[i];
        int v = -1;
        if (ch >= 'A' && ch <= 'Z') v = ch - 'A';
        else if (ch >= 'a' && ch <= 'z') v = ch - 'a' + 26;
        else if (ch >= '0' && ch <= '9') v = ch - '0' + 52;
        else if (ch == '+') v = 62;
        else if (ch == '/') v = 63;
        else continue;
        buffer = (buffer << 6) | static_cast<uint32_t>(v);
        bits += 6;
        if (bits >= 8) { bits -= 8; out.push_back(static_cast<uint8_t>((buffer >> bits) & 0xFF)); }
    }
    return out;
}

void applyGltfTextures(const JsonVal& root, const uint8_t* bin, size_t binLen, std::vector<Material>& materials) {
    const auto* jm = root.get("materials");
    if (!jm || !jm->isArr()) return;
    const auto* textures = root.get("textures");
    const auto* images = root.get("images");
    const auto* views = root.get("bufferViews");
    for (size_t i = 0; i < jm->a.size() && i < materials.size(); ++i) {
        const std::string alpha = jm->a[i].strOr("alphaMode", "OPAQUE");
        materials[i].alphaMode = alpha == "MASK" ? 1 : (alpha == "BLEND" ? 2 : 0);
        materials[i].alphaCutoff = static_cast<float>(jm->a[i].numOr("alphaCutoff", 0.5));
        const auto* pbr = jm->a[i].get("pbrMetallicRoughness");
        const auto* base = pbr ? pbr->get("baseColorTexture") : nullptr;
        if (!base) {
            // Older exports keep the colour map in the specular-glossiness extension.
            const auto* ext = jm->a[i].get("extensions");
            const auto* sg = ext ? ext->get("KHR_materials_pbrSpecularGlossiness") : nullptr;
            base = sg ? sg->get("diffuseTexture") : nullptr;
        }
        if (!base || !textures || !textures->isArr() || !images || !images->isArr()) continue;
        const int ti = base->intOr("index", -1);
        if (ti < 0 || static_cast<size_t>(ti) >= textures->a.size()) continue;
        const int ii = textures->a[ti].intOr("source", -1);
        if (ii < 0 || static_cast<size_t>(ii) >= images->a.size()) continue;
        const JsonVal& image = images->a[ii];
        const std::string uri = image.strOr("uri", "");
        if (uri.rfind("data:", 0) == 0) {
            if (const size_t comma = uri.find(','); comma != std::string::npos)
                materials[i].embeddedImage = decodeBase64(uri, comma + 1);
        } else if (!uri.empty()) {
            materials[i].baseColorTextureRef = uri;
        } else if (const int bv = image.intOr("bufferView", -1);
                   bin && views && views->isArr() && bv >= 0 && static_cast<size_t>(bv) < views->a.size()) {
            const size_t off = static_cast<size_t>(views->a[bv].numOr("byteOffset", 0.0));
            const size_t len = static_cast<size_t>(views->a[bv].numOr("byteLength", 0.0));
            if (off <= binLen && len <= binLen - off) materials[i].embeddedImage.assign(bin + off, bin + off + len);
        }
    }
}

} // namespace

void computeSmoothNormals(Mesh& mesh) {
    if (mesh.isLineList || mesh.vertices.empty()) return;
    for (auto& v : mesh.vertices) v.normal = {0.0f, 0.0f, 0.0f};
    const size_t triCount = mesh.indices.size() / 3;
    for (size_t i = 0; i < triCount; ++i) {
        const uint32_t i0 = mesh.indices[i * 3 + 0];
        const uint32_t i1 = mesh.indices[i * 3 + 1];
        const uint32_t i2 = mesh.indices[i * 3 + 2];
        if (i0 >= mesh.vertices.size() || i1 >= mesh.vertices.size() || i2 >= mesh.vertices.size()) continue;
        const Vec3 e1 = sub3(mesh.vertices[i1].position, mesh.vertices[i0].position);
        const Vec3 e2 = sub3(mesh.vertices[i2].position, mesh.vertices[i0].position);
        const Vec3 n = cross3(e1, e2);
        mesh.vertices[i0].normal = add3(mesh.vertices[i0].normal, n);
        mesh.vertices[i1].normal = add3(mesh.vertices[i1].normal, n);
        mesh.vertices[i2].normal = add3(mesh.vertices[i2].normal, n);
    }
    for (auto& v : mesh.vertices) v.normal = norm3(v.normal);
    mesh.hasNormals = true;
}

void finalizeScene(Scene& scene) {
    if (scene.materials.empty()) {
        scene.materials.push_back(Material{});
    }
    float minX = std::numeric_limits<float>::max();
    float minY = minX, minZ = minX;
    float maxX = std::numeric_limits<float>::lowest();
    float maxY = maxX, maxZ = maxX;
    bool hasAny = false;
    scene.totalVertices = 0;
    scene.totalTriangles = 0;

    for (auto& mesh : scene.meshes) {
        if (!mesh.hasNormals && !mesh.isLineList) {
            computeSmoothNormals(mesh);
        }
        scene.totalVertices += mesh.vertices.size();
        if (!mesh.isLineList) scene.totalTriangles += mesh.indices.size() / 3;
        for (const auto& v : mesh.vertices) {
            hasAny = true;
            minX = std::min(minX, v.position.x);
            minY = std::min(minY, v.position.y);
            minZ = std::min(minZ, v.position.z);
            maxX = std::max(maxX, v.position.x);
            maxY = std::max(maxY, v.position.y);
            maxZ = std::max(maxZ, v.position.z);
        }
    }

    if (hasAny) {
        scene.boundsMin = {minX, minY, minZ};
        scene.boundsMax = {maxX, maxY, maxZ};
        scene.center = {
            (minX + maxX) * 0.5f,
            (minY + maxY) * 0.5f,
            (minZ + maxZ) * 0.5f
        };
        const float dx = maxX - minX;
        const float dy = maxY - minY;
        const float dz = maxZ - minZ;
        scene.radius = std::max(0.001f, 0.5f * std::sqrt(dx * dx + dy * dy + dz * dz));
    }
}

std::vector<Material> parseMtl(const std::string& mtlText, std::vector<std::string>& outTextureRefs) {
    std::vector<Material> mats;
    std::istringstream iss(mtlText);
    std::string line;
    int current = -1;

    while (std::getline(iss, line)) {
        line = trim(line);
        if (line.empty() || line[0] == '#') continue;
        std::istringstream ls(line);
        std::string key;
        ls >> key;
        if (key == "newmtl") {
            std::string name;
            std::getline(ls, name);
            Material m;
            m.name = trim(name);
            if (m.name.empty()) m.name = "Material_" + std::to_string(mats.size());
            mats.push_back(std::move(m));
            current = static_cast<int>(mats.size()) - 1;
        } else if (current >= 0) {
            auto& m = mats[current];
            if (key == "Kd") {
                ls >> m.baseColor.x >> m.baseColor.y >> m.baseColor.z;
            } else if (key == "d") {
                ls >> m.baseColor.w;
            } else if (key == "Tr") {
                float tr = 0.0f;
                ls >> tr;
                m.baseColor.w = std::clamp(1.0f - tr, 0.0f, 1.0f);
            } else if (key == "Ns") {
                float ns = 64.0f;
                ls >> ns;
                m.roughness = std::clamp(1.0f - std::sqrt(std::max(0.0f, ns) / 1000.0f), 0.08f, 1.0f);
            } else if (key == "Ke") {
                ls >> m.emissive.x >> m.emissive.y >> m.emissive.z;
            } else if (key == "map_Kd") {
                std::string ref;
                std::getline(ls, ref);
                ref = trim(ref);
                if (!ref.empty()) {
                    m.baseColorTextureRef = ref;
                    outTextureRefs.push_back(ref);
                }
            }
        }
    }
    return mats;
}

ParseResult parseStl(const uint8_t* data, size_t size) {
    ParseResult result;
    if (!data || size < 15) {
        result.error = "STL file is too short.";
        return result;
    }

    bool isBinary = false;
    if (size >= 84) {
        const uint32_t triCount = readU32LE(data + 80);
        if (84ULL + static_cast<uint64_t>(triCount) * 50ULL == size) {
            isBinary = true;
        }
    }

    Mesh mesh;
    mesh.name = "STL_Model";
    mesh.hasNormals = true;

    if (isBinary) {
        result.scene.formatLabel = "STL (Binary)";
        const uint32_t triCount = readU32LE(data + 80);
        mesh.vertices.reserve(static_cast<size_t>(triCount) * 3);
        mesh.indices.reserve(static_cast<size_t>(triCount) * 3);
        for (uint32_t i = 0; i < triCount; ++i) {
            const uint8_t* rec = data + 84 + static_cast<size_t>(i) * 50;
            Vec3 n{readF32LE(rec), readF32LE(rec + 4), readF32LE(rec + 8)};
            Vec3 p0{readF32LE(rec + 12), readF32LE(rec + 16), readF32LE(rec + 20)};
            Vec3 p1{readF32LE(rec + 24), readF32LE(rec + 28), readF32LE(rec + 32)};
            Vec3 p2{readF32LE(rec + 36), readF32LE(rec + 40), readF32LE(rec + 44)};
            if (len3(n) < 1e-6f) n = norm3(cross3(sub3(p1, p0), sub3(p2, p0)));
            const uint32_t base = static_cast<uint32_t>(mesh.vertices.size());
            mesh.vertices.push_back({p0, n, {0, 0}, {1, 1, 1}});
            mesh.vertices.push_back({p1, n, {0, 0}, {1, 1, 1}});
            mesh.vertices.push_back({p2, n, {0, 0}, {1, 1, 1}});
            mesh.indices.push_back(base);
            mesh.indices.push_back(base + 1);
            mesh.indices.push_back(base + 2);
        }
    } else {
        result.scene.formatLabel = "STL (ASCII)";
        std::string text(reinterpret_cast<const char*>(data), size);
        std::istringstream iss(text);
        std::string token;
        Vec3 curNormal{0, 1, 0};
        std::vector<Vec3> tri;
        while (iss >> token) {
            if (token == "normal") {
                iss >> curNormal.x >> curNormal.y >> curNormal.z;
            } else if (token == "vertex") {
                Vec3 p;
                if (iss >> p.x >> p.y >> p.z) {
                    tri.push_back(p);
                    if (tri.size() == 3) {
                        Vec3 n = curNormal;
                        if (len3(n) < 1e-6f) n = norm3(cross3(sub3(tri[1], tri[0]), sub3(tri[2], tri[0])));
                        const uint32_t base = static_cast<uint32_t>(mesh.vertices.size());
                        for (int k = 0; k < 3; ++k) {
                            mesh.vertices.push_back({tri[k], n, {0, 0}, {1, 1, 1}});
                            mesh.indices.push_back(base + k);
                        }
                        tri.clear();
                    }
                }
            }
        }
    }

    if (mesh.vertices.empty()) {
        result.error = "No triangles found in STL file.";
        return result;
    }
    result.scene.meshes.push_back(std::move(mesh));
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

ParseResult parseObj(const std::string& objText, const std::string& mtlText) {
    ParseResult result;
    result.scene.formatLabel = mtlText.empty() ? "OBJ (Neutral material)" : "OBJ + MTL";

    std::unordered_map<std::string, int> matMap;
    if (!mtlText.empty()) {
        auto parsed = parseMtl(mtlText, result.scene.externalTextureRefs);
        for (size_t i = 0; i < parsed.size(); ++i) {
            matMap[parsed[i].name] = static_cast<int>(i);
        }
        result.scene.materials = std::move(parsed);
    }
    if (result.scene.materials.empty()) {
        Material fallback;
        fallback.name = "NeutralFallback";
        result.scene.materials.push_back(fallback);
    }

    std::vector<Vec3> positions;
    std::vector<Vec3> colors;
    std::vector<Vec2> uvs;
    std::vector<Vec3> normals;

    std::map<int, Mesh> meshByMat;
    int activeMat = 0;

    auto resolveIndex = [](int raw, size_t count) -> int {
        if (raw > 0) return raw - 1;
        if (raw < 0) return static_cast<int>(count) + raw;
        return -1;
    };

    std::istringstream iss(objText);
    std::string line;
    while (std::getline(iss, line)) {
        line = trim(line);
        if (line.empty() || line[0] == '#') continue;
        std::istringstream ls(line);
        std::string key;
        ls >> key;
        if (key == "v") {
            Vec3 p;
            if (ls >> p.x >> p.y >> p.z) {
                positions.push_back(p);
                Vec3 c{1, 1, 1};
                if (ls >> c.x >> c.y >> c.z) {
                    colors.push_back(c);
                } else {
                    colors.push_back({1, 1, 1});
                }
            }
        } else if (key == "vt") {
            Vec2 t;
            if (ls >> t.x >> t.y) uvs.push_back({t.x, 1.0f - t.y});
        } else if (key == "vn") {
            Vec3 n;
            if (ls >> n.x >> n.y >> n.z) normals.push_back(norm3(n));
        } else if (key == "usemtl") {
            std::string name;
            std::getline(ls, name);
            name = trim(name);
            auto it = matMap.find(name);
            activeMat = (it != matMap.end()) ? it->second : 0;
        } else if (key == "mtllib") {
            std::string lib;
            std::getline(ls, lib);
            lib = trim(lib);
            if (!lib.empty() && mtlText.empty()) {
                result.scene.warnings.push_back("External MTL referenced: " + lib + " (pick MTL separately in Model Info)");
            }
        } else if (key == "f") {
            std::vector<Vertex> faceVerts;
            bool faceHasNorm = false;
            bool faceHasUv = false;
            std::string tok;
            while (ls >> tok) {
                int vIdx = 0, vtIdx = 0, vnIdx = 0;
                const size_t s1 = tok.find('/');
                if (s1 == std::string::npos) {
                    vIdx = std::atoi(tok.c_str());
                } else {
                    vIdx = std::atoi(tok.substr(0, s1).c_str());
                    const size_t s2 = tok.find('/', s1 + 1);
                    if (s2 == std::string::npos) {
                        vtIdx = std::atoi(tok.substr(s1 + 1).c_str());
                    } else {
                        if (s2 > s1 + 1) vtIdx = std::atoi(tok.substr(s1 + 1, s2 - s1 - 1).c_str());
                        if (s2 + 1 < tok.size()) vnIdx = std::atoi(tok.substr(s2 + 1).c_str());
                    }
                }
                const int rv = resolveIndex(vIdx, positions.size());
                if (rv < 0 || static_cast<size_t>(rv) >= positions.size()) continue;
                Vertex v;
                v.position = positions[rv];
                v.color = colors[rv];
                const int rt = resolveIndex(vtIdx, uvs.size());
                if (rt >= 0 && static_cast<size_t>(rt) < uvs.size()) {
                    v.uv = uvs[rt];
                    faceHasUv = true;
                }
                const int rn = resolveIndex(vnIdx, normals.size());
                if (rn >= 0 && static_cast<size_t>(rn) < normals.size()) {
                    v.normal = normals[rn];
                    faceHasNorm = true;
                }
                faceVerts.push_back(v);
            }
            if (faceVerts.size() >= 3) {
                auto& mesh = meshByMat[activeMat];
                mesh.materialIndex = activeMat;
                mesh.name = result.scene.materials[activeMat].name;
                if (faceHasNorm) mesh.hasNormals = true;
                if (faceHasUv) mesh.hasUVs = true;
                const uint32_t base = static_cast<uint32_t>(mesh.vertices.size());
                for (const auto& fv : faceVerts) mesh.vertices.push_back(fv);
                for (size_t i = 1; i + 1 < faceVerts.size(); ++i) {
                    mesh.indices.push_back(base);
                    mesh.indices.push_back(base + static_cast<uint32_t>(i));
                    mesh.indices.push_back(base + static_cast<uint32_t>(i + 1));
                }
            }
        }
    }

    for (auto& [_, mesh] : meshByMat) {
        if (!mesh.vertices.empty()) result.scene.meshes.push_back(std::move(mesh));
    }
    if (result.scene.meshes.empty()) {
        result.error = "No polygon faces found in OBJ file.";
        return result;
    }
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

namespace {
enum class PlyScalarType : uint8_t {
    Invalid = 0,
    I8, U8,
    I16, U16,
    I32, U32,
    F32, F64
};

enum class PlyPropRole : uint8_t {
    None = 0,
    X, Y, Z,
    Nx, Ny, Nz,
    Red, Green, Blue,
    Dc0, Dc1, Dc2,
    Opacity,
    FaceIndices
};

struct PlyProperty {
    std::string_view name;
    PlyScalarType scalarType = PlyScalarType::Invalid;
    PlyScalarType countType = PlyScalarType::Invalid;
    PlyScalarType valueType = PlyScalarType::Invalid;
    PlyPropRole role = PlyPropRole::None;
    bool isList = false;
    bool isByteColor = false;
};

struct PlyElement {
    std::string_view name;
    size_t count = 0;
    bool isVertex = false;
    bool isFace = false;
    bool hasNormals = false;
    bool hasVertexColors = false;
    bool hasSplatDc = false;
    std::vector<PlyProperty> properties;
};

inline PlyScalarType plyParseType(std::string_view type) noexcept {
    if (type == "char" || type == "int8" || type == "int8_t") return PlyScalarType::I8;
    if (type == "uchar" || type == "uint8" || type == "uint8_t") return PlyScalarType::U8;
    if (type == "short" || type == "int16" || type == "int16_t") return PlyScalarType::I16;
    if (type == "ushort" || type == "uint16" || type == "uint16_t") return PlyScalarType::U16;
    if (type == "int" || type == "int32" || type == "int32_t") return PlyScalarType::I32;
    if (type == "uint" || type == "uint32" || type == "uint32_t") return PlyScalarType::U32;
    if (type == "float" || type == "float32") return PlyScalarType::F32;
    if (type == "double" || type == "float64") return PlyScalarType::F64;
    return PlyScalarType::Invalid;
}

inline size_t plyTypeByteSize(PlyScalarType type) noexcept {
    switch (type) {
        case PlyScalarType::I8:
        case PlyScalarType::U8: return 1;
        case PlyScalarType::I16:
        case PlyScalarType::U16: return 2;
        case PlyScalarType::I32:
        case PlyScalarType::U32:
        case PlyScalarType::F32: return 4;
        case PlyScalarType::F64: return 8;
        default: return 0;
    }
}

inline bool plyIsByteColorType(PlyScalarType type) noexcept {
    return type == PlyScalarType::U8 || type == PlyScalarType::U16;
}

inline std::string_view plyTrimView(std::string_view sv) noexcept {
    while (!sv.empty() && (sv.front() == ' ' || sv.front() == '\t' || sv.front() == '\r' || sv.front() == '\n')) {
        sv.remove_prefix(1);
    }
    while (!sv.empty() && (sv.back() == ' ' || sv.back() == '\t' || sv.back() == '\r' || sv.back() == '\n')) {
        sv.remove_suffix(1);
    }
    return sv;
}

inline std::string_view plyNextToken(std::string_view& line) noexcept {
    while (!line.empty() && (line.front() == ' ' || line.front() == '\t' || line.front() == '\r')) {
        line.remove_prefix(1);
    }
    size_t pos = 0;
    while (pos < line.size() && line[pos] != ' ' && line[pos] != '\t' && line[pos] != '\r') {
        ++pos;
    }
    std::string_view tok = line.substr(0, pos);
    line.remove_prefix(pos);
    return tok;
}

inline bool plyReadBinaryType(
    const uint8_t*& cursor,
    const uint8_t* end,
    PlyScalarType type,
    bool bigEndian,
    double& out
) noexcept {
    const size_t avail = static_cast<size_t>(end - cursor);
    switch (type) {
        case PlyScalarType::I8:
            if (avail < 1) return false;
            out = static_cast<int8_t>(*cursor++);
            return true;
        case PlyScalarType::U8:
            if (avail < 1) return false;
            out = static_cast<uint8_t>(*cursor++);
            return true;
        case PlyScalarType::I16: {
            if (avail < 2) return false;
            uint16_t raw = bigEndian
                ? static_cast<uint16_t>((uint16_t(cursor[0]) << 8U) | cursor[1])
                : static_cast<uint16_t>(cursor[0] | (uint16_t(cursor[1]) << 8U));
            cursor += 2;
            out = static_cast<int16_t>(raw);
            return true;
        }
        case PlyScalarType::U16: {
            if (avail < 2) return false;
            uint16_t raw = bigEndian
                ? static_cast<uint16_t>((uint16_t(cursor[0]) << 8U) | cursor[1])
                : static_cast<uint16_t>(cursor[0] | (uint16_t(cursor[1]) << 8U));
            cursor += 2;
            out = raw;
            return true;
        }
        case PlyScalarType::I32: {
            if (avail < 4) return false;
            uint32_t raw = 0;
            if (bigEndian) {
                raw = (uint32_t(cursor[0]) << 24U) | (uint32_t(cursor[1]) << 16U) |
                      (uint32_t(cursor[2]) << 8U) | uint32_t(cursor[3]);
            } else {
                std::memcpy(&raw, cursor, 4);
            }
            cursor += 4;
            out = static_cast<int32_t>(raw);
            return true;
        }
        case PlyScalarType::U32: {
            if (avail < 4) return false;
            uint32_t raw = 0;
            if (bigEndian) {
                raw = (uint32_t(cursor[0]) << 24U) | (uint32_t(cursor[1]) << 16U) |
                      (uint32_t(cursor[2]) << 8U) | uint32_t(cursor[3]);
            } else {
                std::memcpy(&raw, cursor, 4);
            }
            cursor += 4;
            out = raw;
            return true;
        }
        case PlyScalarType::F32: {
            if (avail < 4) return false;
            float val = 0.0f;
            if (bigEndian) {
                uint32_t raw = (uint32_t(cursor[0]) << 24U) | (uint32_t(cursor[1]) << 16U) |
                               (uint32_t(cursor[2]) << 8U) | uint32_t(cursor[3]);
                std::memcpy(&val, &raw, 4);
            } else {
                std::memcpy(&val, cursor, 4);
            }
            cursor += 4;
            out = val;
            return std::isfinite(out);
        }
        case PlyScalarType::F64: {
            if (avail < 8) return false;
            double val = 0.0;
            if (bigEndian) {
                uint64_t raw = 0;
                for (int i = 0; i < 8; ++i) raw = (raw << 8U) | cursor[i];
                std::memcpy(&val, &raw, 8);
            } else {
                std::memcpy(&val, cursor, 8);
            }
            cursor += 8;
            out = val;
            return std::isfinite(out);
        }
        default:
            return false;
    }
}

inline bool plySkipBinaryBytes(const uint8_t*& cursor, const uint8_t* end, size_t n) noexcept {
    if (static_cast<size_t>(end - cursor) < n) return false;
    cursor += n;
    return true;
}

inline double plyPow10(int exp) noexcept {
    static constexpr double kPosPow10[] = {
        1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9,
        1e10, 1e11, 1e12, 1e13, 1e14, 1e15, 1e16, 1e17, 1e18, 1e19,
        1e20, 1e21, 1e22
    };
    if (exp == 0) return 1.0;
    if (exp > 0) {
        if (exp <= 22) return kPosPow10[exp];
        return std::pow(10.0, static_cast<double>(exp));
    }
    const int pos = -exp;
    if (pos <= 22) return 1.0 / kPosPow10[pos];
    return std::pow(10.0, static_cast<double>(exp));
}

// Zero-allocation, locale-independent ASCII scalar scanner operating directly on raw bytes.
inline bool plyScanAsciiDouble(const uint8_t*& cursor, const uint8_t* end, double& out) noexcept {
    const uint8_t* p = cursor;
    while (p < end && (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n')) ++p;
    if (p >= end) return false;

    bool neg = false;
    if (*p == '-') { neg = true; ++p; }
    else if (*p == '+') { ++p; }
    if (p >= end) return false;

    uint64_t mant = 0;
    int mantDigits = 0;
    int extraIntDigits = 0;
    bool hasDigits = false;

    while (p < end && static_cast<unsigned>(*p - '0') < 10u) {
        hasDigits = true;
        if (mantDigits < 18) {
            mant = mant * 10u + static_cast<uint64_t>(*p - '0');
            ++mantDigits;
        } else {
            ++extraIntDigits;
        }
        ++p;
    }

    int fracDigits = 0;
    if (p < end && *p == '.') {
        ++p;
        while (p < end && static_cast<unsigned>(*p - '0') < 10u) {
            hasDigits = true;
            if (mantDigits < 18) {
                mant = mant * 10u + static_cast<uint64_t>(*p - '0');
                ++mantDigits;
                ++fracDigits;
            }
            ++p;
        }
    }

    if (!hasDigits) return false;

    int exp10 = extraIntDigits - fracDigits;
    if (p < end && (*p == 'e' || *p == 'E')) {
        ++p;
        bool expNeg = false;
        if (p < end && (*p == '-' || *p == '+')) {
            expNeg = (*p == '-');
            ++p;
        }
        if (p >= end || static_cast<unsigned>(*p - '0') >= 10u) return false;
        int e = 0;
        while (p < end && static_cast<unsigned>(*p - '0') < 10u) {
            if (e < 1000) e = e * 10 + (*p - '0');
            ++p;
        }
        exp10 += expNeg ? -e : e;
    }

    // Reject trailing non-delimiter garbage (matches old std::stod full-token check).
    if (p < end && *p != ' ' && *p != '\t' && *p != '\r' && *p != '\n') return false;

    double val = static_cast<double>(mant);
    if (exp10 != 0) val *= plyPow10(exp10);
    if (neg) val = -val;
    if (!std::isfinite(val)) return false;
    cursor = p;
    out = val;
    return true;
}

inline bool plySkipAsciiToken(const uint8_t*& cursor, const uint8_t* end) noexcept {
    const uint8_t* p = cursor;
    while (p < end && (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n')) ++p;
    if (p >= end) return false;
    while (p < end && *p != ' ' && *p != '\t' && *p != '\r' && *p != '\n') ++p;
    cursor = p;
    return true;
}

double plyCross2(const std::pair<double, double>& a,
                 const std::pair<double, double>& b,
                 const std::pair<double, double>& c) {
    return (b.first - a.first) * (c.second - a.second) -
           (b.second - a.second) * (c.first - a.first);
}

bool plyPointInTriangle(
    const std::pair<double, double>& p,
    const std::pair<double, double>& a,
    const std::pair<double, double>& b,
    const std::pair<double, double>& c,
    double orientation
) {
    constexpr double eps = 1e-10;
    const double ab = plyCross2(a, b, p) * orientation;
    const double bc = plyCross2(b, c, p) * orientation;
    const double ca = plyCross2(c, a, p) * orientation;
    return ab >= -eps && bc >= -eps && ca >= -eps;
}

void plyTriangulateFace(const std::vector<uint32_t>& source, const std::vector<Vertex>& vertices,
                        std::vector<uint32_t>& output, std::vector<std::string>& warnings) {
    std::vector<uint32_t> face;
    face.reserve(source.size());
    for (uint32_t index : source) {
        if (index >= vertices.size()) {
            warnings.push_back("Skipped a PLY face containing an out-of-range vertex index.");
            return;
        }
        if (face.empty() || face.back() != index) face.push_back(index);
    }
    if (face.size() > 2 && face.front() == face.back()) face.pop_back();
    if (face.size() < 3) return;
    if (face.size() == 3) {
        output.insert(output.end(), face.begin(), face.end());
        return;
    }

    // Newell normal chooses a stable 2D projection for ear-clipping concave polygons.
    double nx = 0.0, ny = 0.0, nz = 0.0;
    for (size_t i = 0; i < face.size(); ++i) {
        const auto& a = vertices[face[i]].position;
        const auto& b = vertices[face[(i + 1) % face.size()]].position;
        nx += (static_cast<double>(a.y) - b.y) * (static_cast<double>(a.z) + b.z);
        ny += (static_cast<double>(a.z) - b.z) * (static_cast<double>(a.x) + b.x);
        nz += (static_cast<double>(a.x) - b.x) * (static_cast<double>(a.y) + b.y);
    }
    const double ax = std::abs(nx), ay = std::abs(ny), az = std::abs(nz);
    const int dropAxis = ax >= ay && ax >= az ? 0 : (ay >= az ? 1 : 2);
    std::vector<std::pair<double, double>> points;
    points.reserve(face.size());
    for (uint32_t index : face) {
        const auto& p = vertices[index].position;
        if (dropAxis == 0) points.emplace_back(p.y, p.z);
        else if (dropAxis == 1) points.emplace_back(p.x, p.z);
        else points.emplace_back(p.x, p.y);
    }
    double signedArea = 0.0;
    for (size_t i = 0; i < points.size(); ++i) {
        const auto& a = points[i];
        const auto& b = points[(i + 1) % points.size()];
        signedArea += a.first * b.second - b.first * a.second;
    }
    const double orientation = signedArea >= 0.0 ? 1.0 : -1.0;
    constexpr double eps = 1e-10;
    const size_t outputStart = output.size();
    std::vector<size_t> ring(face.size());
    for (size_t i = 0; i < ring.size(); ++i) ring[i] = i;

    size_t guard = face.size() * face.size();
    while (ring.size() > 3 && guard-- > 0) {
        bool clipped = false;
        for (size_t i = 0; i < ring.size(); ++i) {
            const size_t prev = ring[(i + ring.size() - 1) % ring.size()];
            const size_t curr = ring[i];
            const size_t next = ring[(i + 1) % ring.size()];
            if (plyCross2(points[prev], points[curr], points[next]) * orientation <= eps) continue;
            bool contains = false;
            for (size_t candidate : ring) {
                if (candidate == prev || candidate == curr || candidate == next) continue;
                if (plyPointInTriangle(points[candidate], points[prev], points[curr], points[next], orientation)) {
                    contains = true;
                    break;
                }
            }
            if (contains) continue;
            output.push_back(face[prev]);
            output.push_back(face[curr]);
            output.push_back(face[next]);
            ring.erase(ring.begin() + static_cast<std::ptrdiff_t>(i));
            clipped = true;
            break;
        }
        if (!clipped) break;
    }
    if (ring.size() == 3) {
        output.push_back(face[ring[0]]);
        output.push_back(face[ring[1]]);
        output.push_back(face[ring[2]]);
        return;
    }

    // Degenerate/self-intersecting polygons have no reliable ear. Preserve visibility
    // with a fan fallback and leave an explicit diagnostic rather than silently dropping it.
    output.resize(outputStart);
    warnings.push_back("A non-simple or degenerate PLY polygon used fan triangulation fallback.");
    for (size_t i = 1; i + 1 < face.size(); ++i) {
        output.push_back(face[0]);
        output.push_back(face[i]);
        output.push_back(face[i + 1]);
    }
}
} // namespace

ParseResult parsePly(const uint8_t* data, size_t size) {
    ParseResult result;
    if (!data || size < 12) {
        result.error = "PLY file is too short.";
        return result;
    }
    const std::string_view view(reinterpret_cast<const char*>(data), size);
    if (view.substr(0, 3) != "ply") {
        result.error = "Invalid PLY signature.";
        return result;
    }
    const size_t marker = view.find("end_header");
    if (marker == std::string_view::npos) {
        result.error = "PLY header is missing end_header.";
        return result;
    }
    const size_t newline = view.find('\n', marker);
    if (newline == std::string_view::npos) {
        result.error = "PLY header is not terminated by a newline.";
        return result;
    }
    const size_t bodyOffset = newline + 1;
    std::string_view headerView = view.substr(0, bodyOffset);
    std::string_view format;
    std::vector<PlyElement> elements;
    elements.reserve(4);
    PlyElement* current = nullptr;

    size_t lineStart = 0;
    while (lineStart < headerView.size()) {
        const size_t lineEnd = headerView.find('\n', lineStart);
        std::string_view line = (lineEnd == std::string_view::npos)
            ? headerView.substr(lineStart)
            : headerView.substr(lineStart, lineEnd - lineStart);
        lineStart = (lineEnd == std::string_view::npos) ? headerView.size() : lineEnd + 1;
        line = plyTrimView(line);
        if (line.empty() || line == "ply" ||
            line.substr(0, 8) == "comment " || line.substr(0, 9) == "obj_info ") continue;

        const std::string_view key = plyNextToken(line);
        if (key == "format") {
            format = plyNextToken(line);
            const std::string_view version = plyNextToken(line);
            if (version != "1.0") {
                result.error = "Only PLY format version 1.0 is supported.";
                return result;
            }
        } else if (key == "element") {
            const std::string_view name = plyNextToken(line);
            const std::string_view countText = plyNextToken(line);
            if (name.empty() || countText.empty()) {
                result.error = "Malformed PLY element declaration.";
                return result;
            }
            size_t count = 0;
            const auto [ptr, ec] = std::from_chars(countText.data(), countText.data() + countText.size(), count);
            if (ec != std::errc{} || ptr != countText.data() + countText.size()) {
                result.error = "Invalid PLY element count.";
                return result;
            }
            if (count > size) {
                result.error = "PLY element count exceeds the input data size.";
                return result;
            }
            PlyElement el;
            el.name = name;
            el.count = count;
            el.isVertex = (name == "vertex");
            el.isFace = (name == "face");
            elements.push_back(std::move(el));
            current = &elements.back();
        } else if (key == "property") {
            if (!current) {
                result.error = "PLY property appears before an element declaration.";
                return result;
            }
            const std::string_view typeTok = plyNextToken(line);
            PlyProperty prop;
            if (typeTok == "list") {
                prop.isList = true;
                prop.countType = plyParseType(plyNextToken(line));
                prop.valueType = plyParseType(plyNextToken(line));
                prop.name = plyNextToken(line);
                if (prop.countType == PlyScalarType::Invalid || prop.valueType == PlyScalarType::Invalid) {
                    result.error = "Unsupported PLY list property type.";
                    return result;
                }
                if (current->isFace && (prop.name == "vertex_indices" || prop.name == "vertex_index")) {
                    prop.role = PlyPropRole::FaceIndices;
                }
            } else {
                prop.scalarType = plyParseType(typeTok);
                prop.name = plyNextToken(line);
                if (prop.scalarType == PlyScalarType::Invalid) {
                    result.error = "Unsupported PLY scalar property type: " + std::string(typeTok);
                    return result;
                }
                if (current->isVertex) {
                    if (prop.name == "x") prop.role = PlyPropRole::X;
                    else if (prop.name == "y") prop.role = PlyPropRole::Y;
                    else if (prop.name == "z") prop.role = PlyPropRole::Z;
                    else if (prop.name == "nx") prop.role = PlyPropRole::Nx;
                    else if (prop.name == "ny") prop.role = PlyPropRole::Ny;
                    else if (prop.name == "nz") prop.role = PlyPropRole::Nz;
                    else if (prop.name == "red" || prop.name == "diffuse_red") {
                        prop.role = PlyPropRole::Red;
                        prop.isByteColor = plyIsByteColorType(prop.scalarType);
                    } else if (prop.name == "green" || prop.name == "diffuse_green") {
                        prop.role = PlyPropRole::Green;
                        prop.isByteColor = plyIsByteColorType(prop.scalarType);
                    } else if (prop.name == "blue" || prop.name == "diffuse_blue") {
                        prop.role = PlyPropRole::Blue;
                        prop.isByteColor = plyIsByteColorType(prop.scalarType);
                    } else if (prop.name == "f_dc_0") {
                        prop.role = PlyPropRole::Dc0;
                        current->hasSplatDc = true;
                    } else if (prop.name == "f_dc_1") prop.role = PlyPropRole::Dc1;
                    else if (prop.name == "f_dc_2") prop.role = PlyPropRole::Dc2;
                    else if (prop.name == "opacity") prop.role = PlyPropRole::Opacity;
                }
            }
            if (prop.name.empty()) {
                result.error = "Malformed PLY property declaration.";
                return result;
            }
            current->properties.push_back(prop);
        }
    }

    const bool ascii = (format == "ascii");
    const bool little = (format == "binary_little_endian");
    const bool big = (format == "binary_big_endian");
    if (!ascii && !little && !big) {
        result.error = "Unsupported or missing PLY format declaration.";
        return result;
    }
    result.scene.formatLabel = ascii ? "PLY (ASCII)" : (little ? "PLY (Binary Little Endian)" : "PLY (Binary Big Endian)");

    const PlyElement* vertexEl = nullptr;
    size_t declaredVertices = 0;
    size_t declaredFaces = 0;
    bool hasFaceElement = false;
    bool vertexHasX = false, vertexHasY = false, vertexHasZ = false;
    bool vertexHasNx = false, vertexHasNy = false, vertexHasNz = false;
    bool vertexHasR = false, vertexHasG = false, vertexHasB = false;
    bool vertexByteColor = false;
    bool vertexIsSplat = false;

    for (auto& el : elements) {
        if (el.isVertex) {
            vertexEl = &el;
            declaredVertices = el.count;
            vertexIsSplat = el.hasSplatDc;
            for (const auto& p : el.properties) {
                switch (p.role) {
                    case PlyPropRole::X: vertexHasX = true; break;
                    case PlyPropRole::Y: vertexHasY = true; break;
                    case PlyPropRole::Z: vertexHasZ = true; break;
                    case PlyPropRole::Nx: vertexHasNx = true; break;
                    case PlyPropRole::Ny: vertexHasNy = true; break;
                    case PlyPropRole::Nz: vertexHasNz = true; break;
                    case PlyPropRole::Red: vertexHasR = true; vertexByteColor |= p.isByteColor; break;
                    case PlyPropRole::Green: vertexHasG = true; vertexByteColor |= p.isByteColor; break;
                    case PlyPropRole::Blue: vertexHasB = true; vertexByteColor |= p.isByteColor; break;
                    default: break;
                }
            }
            el.hasNormals = vertexHasNx && vertexHasNy && vertexHasNz;
            el.hasVertexColors = (vertexHasR && vertexHasG && vertexHasB) || vertexIsSplat;
        } else if (el.isFace) {
            hasFaceElement = true;
            declaredFaces += el.count;
        }
    }
    if (!vertexEl || declaredVertices == 0) {
        result.error = "PLY header has no vertices.";
        return result;
    }

    const uint8_t* cursor = data + bodyOffset;
    const uint8_t* dataEnd = data + size;

    Mesh mesh;
    mesh.name = "PLY_Model";
    mesh.hasNormals = vertexEl->hasNormals;
    mesh.hasVertexColors = vertexEl->hasVertexColors;
    mesh.vertices.reserve(declaredVertices);
    if (declaredFaces > 0) {
        mesh.indices.reserve(std::min<size_t>(size, declaredFaces * 3));
    }

    const bool filterSplatsInline = vertexIsSplat && !hasFaceElement;
    size_t hiddenSplats = 0;
    size_t readVertices = 0;

    std::vector<uint32_t> faceVerts;
    faceVerts.reserve(16);

    auto readScalar = [&](PlyScalarType type, double& value) -> bool {
        return ascii ? plyScanAsciiDouble(cursor, dataEnd, value)
                     : plyReadBinaryType(cursor, dataEnd, type, big, value);
    };

    const bool vertexRequireXyz = vertexHasX && vertexHasY && vertexHasZ;
    constexpr double kShC0 = 0.28209479177387814;
    constexpr double kMaxFloat = static_cast<double>(std::numeric_limits<float>::max());

    for (const auto& element : elements) {
        if (element.isVertex) {
            if (!vertexRequireXyz) {
                result.error = "PLY vertex is missing finite x/y/z coordinates.";
                return result;
            }
            for (size_t record = 0; record < element.count; ++record) {
                double px = 0.0, py = 0.0, pz = 0.0;
                double nx = 0.0, ny = 0.0, nz = 0.0;
                double red = 1.0, green = 1.0, blue = 1.0;
                double dc0 = 0.0, dc1 = 0.0, dc2 = 0.0, opacity = 0.0;
                bool hasOpacity = false;

                for (const auto& prop : element.properties) {
                    if (prop.isList) {
                        double countValue = 0.0;
                        if (!readScalar(prop.countType, countValue) || countValue < 0.0 ||
                            countValue > static_cast<double>(size)) {
                            result.error = "Invalid or truncated PLY list property.";
                            return result;
                        }
                        const size_t listCount = static_cast<size_t>(countValue);
                        if (ascii) {
                            for (size_t i = 0; i < listCount; ++i) {
                                if (!plySkipAsciiToken(cursor, dataEnd)) {
                                    result.error = "Truncated PLY list data.";
                                    return result;
                                }
                            }
                        } else {
                            const size_t elemBytes = plyTypeByteSize(prop.valueType);
                            if (elemBytes == 0 || listCount > static_cast<size_t>(dataEnd - cursor) / elemBytes) {
                                result.error = "Truncated PLY list data.";
                                return result;
                            }
                            cursor += listCount * elemBytes;
                        }
                    } else if (prop.role == PlyPropRole::None) {
                        if (ascii) {
                            if (!plySkipAsciiToken(cursor, dataEnd)) {
                                result.error = "Truncated PLY scalar data.";
                                return result;
                            }
                        } else {
                            if (!plySkipBinaryBytes(cursor, dataEnd, plyTypeByteSize(prop.scalarType))) {
                                result.error = "Truncated PLY scalar data.";
                                return result;
                            }
                        }
                    } else {
                        double value = 0.0;
                        if (!readScalar(prop.scalarType, value)) {
                            result.error = "Truncated PLY scalar data.";
                            return result;
                        }
                        switch (prop.role) {
                            case PlyPropRole::X: px = value; break;
                            case PlyPropRole::Y: py = value; break;
                            case PlyPropRole::Z: pz = value; break;
                            case PlyPropRole::Nx: nx = value; break;
                            case PlyPropRole::Ny: ny = value; break;
                            case PlyPropRole::Nz: nz = value; break;
                            case PlyPropRole::Red: red = value; break;
                            case PlyPropRole::Green: green = value; break;
                            case PlyPropRole::Blue: blue = value; break;
                            case PlyPropRole::Dc0: dc0 = value; break;
                            case PlyPropRole::Dc1: dc1 = value; break;
                            case PlyPropRole::Dc2: dc2 = value; break;
                            case PlyPropRole::Opacity: opacity = value; hasOpacity = true; break;
                            default: break;
                        }
                    }
                }
                if (std::abs(px) > kMaxFloat || std::abs(py) > kMaxFloat || std::abs(pz) > kMaxFloat) {
                    result.error = "PLY vertex is missing finite x/y/z coordinates.";
                    return result;
                }
                ++readVertices;

                if (filterSplatsInline && hasOpacity && (1.0 / (1.0 + std::exp(-opacity))) < 0.1) {
                    ++hiddenSplats;
                    continue;
                }

                Vertex vertex;
                vertex.position = {static_cast<float>(px), static_cast<float>(py), static_cast<float>(pz)};
                if (vertexEl->hasNormals) {
                    vertex.normal = norm3({static_cast<float>(nx), static_cast<float>(ny), static_cast<float>(nz)});
                }
                if (vertexIsSplat) {
                    vertex.color = {
                        static_cast<float>(std::clamp(0.5 + kShC0 * dc0, 0.0, 1.0)),
                        static_cast<float>(std::clamp(0.5 + kShC0 * dc1, 0.0, 1.0)),
                        static_cast<float>(std::clamp(0.5 + kShC0 * dc2, 0.0, 1.0))
                    };
                } else if (vertexEl->hasVertexColors) {
                    const double scale = vertexByteColor ? ((std::max({red, green, blue}) > 255.0) ? 65535.0 : 255.0) : 1.0;
                    vertex.color = {
                        static_cast<float>(std::clamp(red / scale, 0.0, 1.0)),
                        static_cast<float>(std::clamp(green / scale, 0.0, 1.0)),
                        static_cast<float>(std::clamp(blue / scale, 0.0, 1.0))
                    };
                }
                mesh.vertices.push_back(vertex);
            }
        } else if (element.isFace) {
            const uint32_t maxVertexCount = static_cast<uint32_t>(mesh.vertices.size());
            for (size_t record = 0; record < element.count; ++record) {
                faceVerts.clear();
                for (const auto& prop : element.properties) {
                    if (prop.isList) {
                        double countValue = 0.0;
                        if (!readScalar(prop.countType, countValue) || countValue < 0.0 ||
                            countValue > static_cast<double>(size)) {
                            result.error = "Invalid or truncated PLY list property.";
                            return result;
                        }
                        const size_t listCount = static_cast<size_t>(countValue);
                        if (prop.role == PlyPropRole::FaceIndices) {
                            faceVerts.reserve(std::max(faceVerts.capacity(), listCount));
                            for (size_t i = 0; i < listCount; ++i) {
                                double item = 0.0;
                                if (!readScalar(prop.valueType, item)) {
                                    result.error = "Truncated PLY list data.";
                                    return result;
                                }
                                if (item < 0.0 || item > static_cast<double>(std::numeric_limits<uint32_t>::max()) ||
                                    std::floor(item) != item) {
                                    result.error = "Invalid PLY face vertex index.";
                                    return result;
                                }
                                faceVerts.push_back(static_cast<uint32_t>(item));
                            }
                        } else if (ascii) {
                            for (size_t i = 0; i < listCount; ++i) {
                                if (!plySkipAsciiToken(cursor, dataEnd)) {
                                    result.error = "Truncated PLY list data.";
                                    return result;
                                }
                            }
                        } else {
                            const size_t elemBytes = plyTypeByteSize(prop.valueType);
                            if (elemBytes == 0 || listCount > static_cast<size_t>(dataEnd - cursor) / elemBytes) {
                                result.error = "Truncated PLY list data.";
                                return result;
                            }
                            cursor += listCount * elemBytes;
                        }
                    } else if (ascii) {
                        if (!plySkipAsciiToken(cursor, dataEnd)) {
                            result.error = "Truncated PLY scalar data.";
                            return result;
                        }
                    } else {
                        if (!plySkipBinaryBytes(cursor, dataEnd, plyTypeByteSize(prop.scalarType))) {
                            result.error = "Truncated PLY scalar data.";
                            return result;
                        }
                    }
                }
                // Zero-alloc fast path for triangles (99% of real-world PLY meshes).
                if (faceVerts.size() == 3) {
                    const uint32_t i0 = faceVerts[0], i1 = faceVerts[1], i2 = faceVerts[2];
                    if (i0 < maxVertexCount && i1 < maxVertexCount && i2 < maxVertexCount) {
                        mesh.indices.push_back(i0);
                        mesh.indices.push_back(i1);
                        mesh.indices.push_back(i2);
                    } else {
                        result.scene.warnings.push_back("Skipped a PLY face containing an out-of-range vertex index.");
                    }
                } else if (faceVerts.size() > 3) {
                    plyTriangulateFace(faceVerts, mesh.vertices, mesh.indices, result.scene.warnings);
                }
            }
        } else {
            // Skip unknown auxiliary elements cleanly without allocating.
            for (size_t record = 0; record < element.count; ++record) {
                for (const auto& prop : element.properties) {
                    if (prop.isList) {
                        double countValue = 0.0;
                        if (!readScalar(prop.countType, countValue) || countValue < 0.0 ||
                            countValue > static_cast<double>(size)) {
                            result.error = "Invalid or truncated PLY list property.";
                            return result;
                        }
                        const size_t listCount = static_cast<size_t>(countValue);
                        if (ascii) {
                            for (size_t i = 0; i < listCount; ++i) {
                                if (!plySkipAsciiToken(cursor, dataEnd)) {
                                    result.error = "Truncated PLY list data.";
                                    return result;
                                }
                            }
                        } else {
                            const size_t elemBytes = plyTypeByteSize(prop.valueType);
                            if (elemBytes == 0 || listCount > static_cast<size_t>(dataEnd - cursor) / elemBytes) {
                                result.error = "Truncated PLY list data.";
                                return result;
                            }
                            cursor += listCount * elemBytes;
                        }
                    } else if (ascii) {
                        if (!plySkipAsciiToken(cursor, dataEnd)) {
                            result.error = "Truncated PLY scalar data.";
                            return result;
                        }
                    } else {
                        if (!plySkipBinaryBytes(cursor, dataEnd, plyTypeByteSize(prop.scalarType))) {
                            result.error = "Truncated PLY scalar data.";
                            return result;
                        }
                    }
                }
            }
        }
    }

    if (readVertices != declaredVertices) {
        result.error = "PLY vertex data ended before the declared vertex count.";
        return result;
    }

    if (mesh.indices.empty()) {
        mesh.isPointCloud = true;
        result.scene.warnings.push_back("PLY contains vertices without renderable faces; displaying as a point cloud.");
    }
    if (vertexIsSplat && mesh.indices.empty()) {
        result.scene.formatLabel += " · Gaussian splat (shown as points)";
        if (hiddenSplats > 0) result.scene.warnings.push_back(std::to_string(hiddenSplats) + " near-transparent splats hidden.");
    }
    if (mesh.hasVertexColors) {
        Material white;
        white.name = "VertexColor";
        white.baseColor = {1.0f, 1.0f, 1.0f, 1.0f};
        white.metallic = 0.0f;
        result.scene.materials = {white};
    }
    result.scene.meshes.push_back(std::move(mesh));
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

ParseResult parsePlyAscii(const std::string& plyText) {
    return parsePly(reinterpret_cast<const uint8_t*>(plyText.data()), plyText.size());
}

ParseResult parseGltfOrGlb(const uint8_t* data, size_t size, bool isGlb) {
    ParseResult result;
    result.scene.formatLabel = isGlb ? "glTF 2.0 (GLB)" : "glTF 2.0 (JSON)";
    if (!data || size < 12) {
        result.error = "glTF/GLB data is too short.";
        return result;
    }

    const char* jsonPtr = reinterpret_cast<const char*>(data);
    size_t jsonLen = size;
    const uint8_t* binPtr = nullptr;
    size_t binLen = 0;

    if (isGlb) {
        const uint32_t magic = readU32LE(data);
        const uint32_t version = readU32LE(data + 4);
        if (magic != 0x46546C67U || version != 2U) {
            result.error = "Invalid GLB magic header or unsupported glTF version.";
            return result;
        }
        size_t offset = 12;
        bool foundJson = false;
        while (offset + 8 <= size) {
            const uint32_t chunkLen = readU32LE(data + offset);
            const uint32_t chunkType = readU32LE(data + offset + 4);
            offset += 8;
            if (offset + chunkLen > size) break;
            if (chunkType == 0x4E4F534AU) { // JSON
                jsonPtr = reinterpret_cast<const char*>(data + offset);
                jsonLen = chunkLen;
                foundJson = true;
            } else if (chunkType == 0x004E4942U) { // BIN
                binPtr = data + offset;
                binLen = chunkLen;
            }
            offset += chunkLen;
        }
        if (!foundJson) {
            result.error = "GLB is missing the JSON chunk.";
            return result;
        }
    }

    JsonVal root;
    std::string jerr;
    if (!JsonParser(jsonPtr, jsonLen).parse(root, jerr)) {
        result.error = "glTF JSON parse failed: " + jerr;
        return result;
    }

    // Check required extensions honestly (Draco/KTX2/meshopt decoders not yet bundled in NDK).
    if (const auto* extReq = root.get("extensionsRequired"); extReq && extReq->isArr()) {
        for (const auto& e : extReq->a) {
            if (e.s == "KHR_draco_mesh_compression" || e.s == "EXT_meshopt_compression") {
                result.scene.warnings.push_back("Requires compressed mesh extension (" + e.s + ") — native decoder scheduled in M4.");
            } else if (e.s == "KHR_texture_basisu") {
                result.scene.warnings.push_back("Uses KTX2/BasisU textures — native transcoder scheduled in M4.");
            }
        }
    }

    // Materials
    if (const auto* mats = root.get("materials"); mats && mats->isArr()) {
        for (const auto& jm : mats->a) {
            Material m;
            m.name = jm.strOr("name", "glTF_Material");
            if (const auto* pbr = jm.get("pbrMetallicRoughness"); pbr && pbr->isObj()) {
                m.metallic = static_cast<float>(pbr->numOr("metallicFactor", 1.0));
                m.roughness = static_cast<float>(pbr->numOr("roughnessFactor", 1.0));
                if (const auto* bc = pbr->get("baseColorFactor"); bc && bc->isArr() && bc->a.size() >= 4) {
                    m.baseColor = {
                        static_cast<float>(bc->a[0].n),
                        static_cast<float>(bc->a[1].n),
                        static_cast<float>(bc->a[2].n),
                        static_cast<float>(bc->a[3].n)
                    };
                }
            }
            if (const auto* ds = jm.get("doubleSided"); ds && ds->type == JsonVal::Type::Bool) {
                m.doubleSided = ds->b;
            }
            result.scene.materials.push_back(std::move(m));
        }
    }
    if (result.scene.materials.empty()) result.scene.materials.push_back(Material{});

    const auto* accessors = root.get("accessors");
    const auto* bufferViews = root.get("bufferViews");
    const auto* meshes = root.get("meshes");
    // A .gltf may carry its buffer as a data URI (external .bin files are inlined by the app).
    std::vector<uint8_t> dataUriBuffer;
    if (!binPtr) {
        const auto* buffers = root.get("buffers");
        if (buffers && buffers->isArr() && !buffers->a.empty()) {
            const std::string uri = buffers->a[0].strOr("uri", "");
            const size_t comma = uri.find(',');
            if (uri.rfind("data:", 0) == 0 && comma != std::string::npos) {
                dataUriBuffer = decodeBase64(uri, comma + 1);
                binPtr = dataUriBuffer.data();
                binLen = dataUriBuffer.size();
            }
            if (buffers->a.size() > 1) result.scene.warnings.push_back("Only the first glTF buffer is read.");
        }
    }
    applyGltfTextures(root, binPtr, binLen, result.scene.materials);
    if (!accessors || !accessors->isArr() || !bufferViews || !bufferViews->isArr() || !meshes || !meshes->isArr()) {
        result.error = "glTF JSON missing required meshes/accessors/bufferViews arrays.";
        return result;
    }

    if (!binPtr) {
        result.error = "External .bin buffers require sidecar loading (GLB embedded binary buffers are supported directly).";
        return result;
    }

    auto readAccessorInfo = [&](int accIdx, const uint8_t*& outPtr, size_t& outCount, size_t& outStride, int& outCompType) -> bool {
        if (accIdx < 0 || static_cast<size_t>(accIdx) >= accessors->a.size()) return false;
        const auto& acc = accessors->a[accIdx];
        const int bvIdx = acc.intOr("bufferView", -1);
        if (bvIdx < 0 || static_cast<size_t>(bvIdx) >= bufferViews->a.size()) return false;
        const auto& bv = bufferViews->a[bvIdx];
        const size_t bvOffset = static_cast<size_t>(bv.numOr("byteOffset", 0.0));
        const size_t accOffset = static_cast<size_t>(acc.numOr("byteOffset", 0.0));
        if (bvOffset + accOffset >= binLen) return false;
        outPtr = binPtr + bvOffset + accOffset;
        outCount = static_cast<size_t>(acc.numOr("count", 0.0));
        outCompType = acc.intOr("componentType", 0);
        const int explicitStride = bv.intOr("byteStride", 0);
        const std::string accType = acc.strOr("type", "SCALAR");
        size_t compBytes = (outCompType == 5126 || outCompType == 5125) ? 4 : (outCompType == 5123 ? 2 : 1);
        size_t numComps = accType == "VEC4" ? 4 : (accType == "VEC3" ? 3 : (accType == "VEC2" ? 2 : 1));
        outStride = explicitStride > 0 ? static_cast<size_t>(explicitStride) : compBytes * numComps;
        return outCount > 0 && (bvOffset + accOffset + (outCount - 1) * outStride + compBytes * numComps <= binLen);
    };

    for (const auto& instance : gltfInstances(root, meshes->a.size())) {
        const auto& jmesh = meshes->a[instance.mesh];
        const auto* prims = jmesh.get("primitives");
        if (!prims || !prims->isArr()) continue;
        for (const auto& prim : prims->a) {
            const auto* attrs = prim.get("attributes");
            if (!attrs || !attrs->isObj()) continue;
            const int posAcc = attrs->intOr("POSITION", -1);
            const uint8_t* posPtr = nullptr;
            size_t posCount = 0, posStride = 0;
            int posComp = 0;
            if (!readAccessorInfo(posAcc, posPtr, posCount, posStride, posComp) || posComp != 5126) continue;

            Mesh mesh;
            mesh.name = jmesh.strOr("name", "glTF_Mesh");
            mesh.materialIndex = std::clamp(prim.intOr("material", 0), 0, static_cast<int>(result.scene.materials.size()) - 1);
            mesh.vertices.resize(posCount);
            for (size_t i = 0; i < posCount; ++i) {
                const uint8_t* vp = posPtr + i * posStride;
                mesh.vertices[i].position = {readF32LE(vp), readF32LE(vp + 4), readF32LE(vp + 8)};
            }

            if (const int normAcc = attrs->intOr("NORMAL", -1); normAcc >= 0) {
                const uint8_t* nPtr = nullptr;
                size_t nCount = 0, nStride = 0;
                int nComp = 0;
                if (readAccessorInfo(normAcc, nPtr, nCount, nStride, nComp) && nComp == 5126) {
                    const size_t n = std::min(posCount, nCount);
                    for (size_t i = 0; i < n; ++i) {
                        const uint8_t* np = nPtr + i * nStride;
                        mesh.vertices[i].normal = norm3({readF32LE(np), readF32LE(np + 4), readF32LE(np + 8)});
                    }
                    mesh.hasNormals = true;
                }
            }

            if (const int uvAcc = attrs->intOr("TEXCOORD_0", -1); uvAcc >= 0) {
                const uint8_t* uPtr = nullptr;
                size_t uCount = 0, uStride = 0;
                int uComp = 0;
                if (readAccessorInfo(uvAcc, uPtr, uCount, uStride, uComp)) {
                    const size_t n = std::min(posCount, uCount);
                    for (size_t i = 0; i < n; ++i) {
                        const uint8_t* up = uPtr + i * uStride;
                        if (uComp == 5126) mesh.vertices[i].uv = {readF32LE(up), readF32LE(up + 4)};
                        else if (uComp == 5123) mesh.vertices[i].uv = {readU16LE(up) / 65535.0f, readU16LE(up + 2) / 65535.0f};
                        else mesh.vertices[i].uv = {up[0] / 255.0f, up[1] / 255.0f};
                    }
                    mesh.hasUVs = true;
                }
            }

            if (const int idxAcc = prim.intOr("indices", -1); idxAcc >= 0) {
                const uint8_t* iPtr = nullptr;
                size_t iCount = 0, iStride = 0;
                int iComp = 0;
                if (readAccessorInfo(idxAcc, iPtr, iCount, iStride, iComp)) {
                    mesh.indices.reserve(iCount);
                    for (size_t i = 0; i < iCount; ++i) {
                        const uint8_t* ip = iPtr + i * iStride;
                        uint32_t idx = 0;
                        if (iComp == 5125) idx = readU32LE(ip);
                        else if (iComp == 5123) idx = readU16LE(ip);
                        else if (iComp == 5121) idx = ip[0];
                        if (idx < posCount) mesh.indices.push_back(idx);
                    }
                }
            } else {
                mesh.indices.reserve(posCount);
                for (uint32_t i = 0; i < static_cast<uint32_t>(posCount); ++i) mesh.indices.push_back(i);
            }

            if (const int colAcc = attrs->intOr("COLOR_0", -1); colAcc >= 0) {
                const uint8_t* cPtr = nullptr;
                size_t cCount = 0, cStride = 0;
                int cComp = 0;
                if (readAccessorInfo(colAcc, cPtr, cCount, cStride, cComp)) {
                    for (size_t i = 0; i < std::min(posCount, cCount); ++i) {
                        const uint8_t* cp = cPtr + i * cStride;
                        float c[3];
                        for (int k = 0; k < 3; ++k) {
                            c[k] = cComp == 5126 ? readF32LE(cp + k * 4)
                                 : cComp == 5123 ? readU16LE(cp + k * 2) / 65535.0f : cp[k] / 255.0f;
                        }
                        mesh.vertices[i].color = {c[0], c[1], c[2]};
                    }
                    mesh.hasVertexColors = true;
                }
            }

            applyTransform(mesh, instance.world);
            if (!mesh.indices.empty()) result.scene.meshes.push_back(std::move(mesh));
        }
    }

    if (result.scene.meshes.empty()) {
        result.error = result.scene.warnings.empty()
            ? "No renderable primitives found in glTF/GLB."
            : result.scene.warnings.front();
        return result;
    }
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

ParseResult parseBvh(const std::string& bvhText) {
    ParseResult result;
    result.scene.formatLabel = "BVH (Skeleton)";

    struct Joint { int parent; Vec3 offset; std::vector<std::string> channels; };
    std::vector<Joint> joints;
    std::vector<int> stack;
    int pending = -1;
    size_t channelTotal = 0;

    std::istringstream iss(bvhText);
    std::string token;
    while (iss >> token) {
        if (token == "MOTION") break;
        if (token == "ROOT" || token == "JOINT" || token == "End") {
            std::string name;
            iss >> name;
            joints.push_back({stack.empty() ? -1 : stack.back(), {0, 0, 0}, {}});
            pending = static_cast<int>(joints.size()) - 1;
        } else if (token == "{") {
            stack.push_back(pending);
        } else if (token == "}") {
            if (!stack.empty()) stack.pop_back();
        } else if (token == "OFFSET" && !stack.empty() && stack.back() >= 0) {
            Joint& j = joints[static_cast<size_t>(stack.back())];
            iss >> j.offset.x >> j.offset.y >> j.offset.z;
        } else if (token == "CHANNELS" && !stack.empty() && stack.back() >= 0) {
            int n = 0;
            iss >> n;
            if (n < 0 || n > 6) { result.error = "Invalid BVH channel count."; return result; }
            for (int i = 0; i < n; ++i) {
                std::string c;
                iss >> c;
                joints[static_cast<size_t>(stack.back())].channels.push_back(c);
            }
            channelTotal += static_cast<size_t>(n);
        }
    }
    if (joints.size() < 2 || joints.size() > 4096) {
        result.error = "No skeleton offsets found in BVH file.";
        return result;
    }

    // Row-major 3x3 rotation plus translation is enough for a joint hierarchy.
    struct Xf { float r[9]; Vec3 t; };
    auto pose = [&](const std::vector<float>& values) {
        std::vector<Xf> world(joints.size());
        size_t at = 0;
        for (size_t i = 0; i < joints.size(); ++i) {
            const Joint& j = joints[i];
            Xf local{{1, 0, 0, 0, 1, 0, 0, 0, 1}, j.offset};
            for (const auto& c : j.channels) {
                const float v = at < values.size() ? values[at] : 0.0f;
                ++at;
                if (c.size() < 9) continue;
                const int axis = c[0] == 'X' ? 0 : (c[0] == 'Y' ? 1 : 2);
                if (c.compare(1, std::string::npos, "position") == 0) {
                    if (values.empty()) continue;
                    if (axis == 0) local.t.x = v; else if (axis == 1) local.t.y = v; else local.t.z = v;
                    continue;
                }
                const float a = v * 3.14159265f / 180.0f, cs = std::cos(a), sn = std::sin(a);
                float m[9] = {1, 0, 0, 0, 1, 0, 0, 0, 1};
                if (axis == 0) { m[4] = cs; m[5] = -sn; m[7] = sn; m[8] = cs; }
                else if (axis == 1) { m[0] = cs; m[2] = sn; m[6] = -sn; m[8] = cs; }
                else { m[0] = cs; m[1] = -sn; m[3] = sn; m[4] = cs; }
                float out[9];
                for (int row = 0; row < 3; ++row)
                    for (int col = 0; col < 3; ++col)
                        out[row * 3 + col] = local.r[row * 3] * m[col] + local.r[row * 3 + 1] * m[3 + col] + local.r[row * 3 + 2] * m[6 + col];
                std::memcpy(local.r, out, sizeof(out));
            }
            if (j.parent < 0) { world[i] = local; continue; }
            const Xf& p = world[static_cast<size_t>(j.parent)];
            Xf w{};
            for (int row = 0; row < 3; ++row)
                for (int col = 0; col < 3; ++col)
                    w.r[row * 3 + col] = p.r[row * 3] * local.r[col] + p.r[row * 3 + 1] * local.r[3 + col] + p.r[row * 3 + 2] * local.r[6 + col];
            w.t = {p.t.x + p.r[0] * local.t.x + p.r[1] * local.t.y + p.r[2] * local.t.z,
                   p.t.y + p.r[3] * local.t.x + p.r[4] * local.t.y + p.r[5] * local.t.z,
                   p.t.z + p.r[6] * local.t.x + p.r[7] * local.t.y + p.r[8] * local.t.z};
            world[i] = w;
        }
        std::vector<Vec3> points;
        points.reserve(joints.size() * 2);
        for (size_t i = 0; i < joints.size(); ++i) {
            if (joints[i].parent < 0) continue;
            points.push_back(world[static_cast<size_t>(joints[i].parent)].t);
            points.push_back(world[i].t);
        }
        return points;
    };

    Mesh lines;
    lines.name = "BVH_Skeleton";
    lines.isLineList = true;
    lines.isSkeleton = true;
    lines.hasVertexColors = true;
    const auto rest = pose({});
    for (size_t i = 0; i < rest.size(); ++i) {
        const Vec3 color = (i % 2 == 0) ? Vec3{0.35f, 0.90f, 0.85f} : Vec3{0.95f, 0.72f, 0.42f};
        lines.vertices.push_back({rest[i], {0, 1, 0}, {0, 0}, color});
        lines.indices.push_back(static_cast<uint32_t>(i));
    }
    if (lines.vertices.empty()) {
        result.error = "No skeleton offsets found in BVH file.";
        return result;
    }

    // Motion block: "Frames: N", "Frame Time: s", then N rows of channel values.
    size_t frames = 0;
    float frameTime = 0.0f;
    while (iss >> token) {
        if (token == "Frames:") iss >> frames;
        else if (token == "Time:") { iss >> frameTime; break; }
    }
    constexpr size_t kMaxPoints = 4000000; // bounds memory for very long captures
    std::vector<float> values(channelTotal);
    for (size_t f = 0; f < frames && channelTotal > 0 && (f + 1) * rest.size() <= kMaxPoints; ++f) {
        bool complete = true;
        for (auto& v : values) complete = complete && static_cast<bool>(iss >> v);
        if (!complete) { result.scene.warnings.push_back("BVH motion data ends early."); break; }
        result.scene.lineFrames.push_back(pose(values));
    }
    result.scene.frameTime = frameTime > 0.0f ? frameTime : 1.0f / 30.0f;
    result.scene.boneCount = joints.size();
    result.scene.hasSkeleton = true;
    if (!result.scene.lineFrames.empty()) {
        for (size_t i = 0; i < lines.vertices.size(); ++i) lines.vertices[i].position = result.scene.lineFrames[0][i];
    }
    result.scene.meshes.push_back(std::move(lines));
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

ParseResult parseModelByExtension(
    const std::string& extensionLower,
    const uint8_t* data,
    size_t size,
    const std::string& optionalMtlText,
    LoadMode loadMode
) {
    const std::string ext = toLower(extensionLower);
    ParseResult result;

    // Smart content sniffing: detect binary/text format signatures even if extension is ambiguous.
    if (data && size >= 12) {
        if (size >= 27 && std::memcmp(data, "Kaydara FBX Binary  \0", 21) == 0) {
            result = parseFbx(data, size, loadMode);
        } else if (size >= 16 && std::memcmp(data, "xof ", 4) == 0) {
            result = parseDirectXX(data, size, loadMode);
        } else if (std::memcmp(data, "FORM", 4) == 0 &&
                   (std::memcmp(data + 8, "LWO2", 4) == 0 || std::memcmp(data + 8, "LWOB", 4) == 0)) {
            result = parseLwo(data, size, loadMode);
        } else if (readU32LE(data) == 0x46546C67U && readU32LE(data + 4) == 2U) {
            result = parseGltfOrGlb(data, size, true);
        } else if (readU16LE(data) == 0x4D4D && ext == "3ds") {
            result = parse3ds(data, size, loadMode);
        } else {
            // Check first 512 bytes for XML Collada signature when extension matches or is unknown
            const size_t probeLen = std::min<size_t>(size, 512);
            std::string head(reinterpret_cast<const char*>(data), probeLen);
            if (ext == "dae" || head.find("<COLLADA") != std::string::npos) {
                result = parseDae(data, size, loadMode);
            } else if (ext == "fbx" || head.find("FBXHeaderExtension") != std::string::npos) {
                result = parseFbx(data, size, loadMode);
            } else if (ext == "x") {
                result = parseDirectXX(data, size, loadMode);
            } else if (ext == "3ds") {
                result = parse3ds(data, size, loadMode);
            } else if (ext == "lwo") {
                result = parseLwo(data, size, loadMode);
            } else if (ext == "stl") {
                result = parseStl(data, size);
            } else if (ext == "obj") {
                result = parseObj(std::string(reinterpret_cast<const char*>(data), size), optionalMtlText);
            } else if (ext == "ply") {
                result = parsePly(data, size);
            } else if (ext == "glb") {
                result = parseGltfOrGlb(data, size, true);
            } else if (ext == "gltf") {
                result = parseGltfOrGlb(data, size, false);
            } else if (ext == "bvh") {
                result = parseBvh(std::string(reinterpret_cast<const char*>(data), size));
            } else {
                result.error = "Native importer for ." + ext + " is scheduled in M4 (OpenUSD/OpenNURBS/AMF milestone).";
                return result;
            }
        }
    } else if (ext == "stl") {
        result = parseStl(data, size);
    } else if (ext == "obj") {
        result = parseObj(std::string(reinterpret_cast<const char*>(data), size), optionalMtlText);
    } else if (ext == "ply") {
        result = parsePlyAscii(std::string(reinterpret_cast<const char*>(data), size));
    } else if (ext == "bvh") {
        result = parseBvh(std::string(reinterpret_cast<const char*>(data), size));
    } else {
        result.error = "Model file is too short or unsupported format (." + ext + ").";
        return result;
    }

    if (result.ok) {
        result.scene.loadMode = loadMode;
        if (ext == "ply" && loadMode == LoadMode::FastGeometry) {
            constexpr size_t kMaxFastTris = 500000;
            for (auto& mesh : result.scene.meshes) {
                const size_t triCount = mesh.indices.size() / 3;
                if (triCount > kMaxFastTris) {
                    const size_t stride = (triCount + kMaxFastTris - 1) / kMaxFastTris;
                    std::vector<uint32_t> decimated;
                    decimated.reserve((triCount / stride + 1) * 3);
                    for (size_t t = 0; t < triCount; t += stride) {
                        const size_t base = t * 3;
                        decimated.push_back(mesh.indices[base]);
                        decimated.push_back(mesh.indices[base + 1]);
                        decimated.push_back(mesh.indices[base + 2]);
                    }
                    result.scene.warnings.push_back(
                        "Fast LOD preview active: showing 1/" + std::to_string(stride) +
                        " triangles (" + std::to_string(decimated.size() / 3) + " of " +
                        std::to_string(triCount) + "). Tap Full Load for all triangles."
                    );
                    mesh.indices = std::move(decimated);
                }
            }
            finalizeScene(result.scene);
        }
        if (loadMode == LoadMode::FastGeometry && result.scene.formatLabel.find("Fast") == std::string::npos) {
            result.scene.formatLabel += " · Fast Geometry";
        }
    }
    return result;
}

} // namespace ump
