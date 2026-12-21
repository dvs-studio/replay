#include "LegacyMeshParsers.h"
#include "MeshParsers.h"
#include "TinyInflate.h"

#include <algorithm>
#include <array>
#include <cctype>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <limits>
#include <map>
#include <sstream>
#include <unordered_map>

namespace ump {
namespace {

constexpr float kPi = 3.14159265358979323846f;

inline Vec3 add3(const Vec3& a, const Vec3& b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
inline Vec3 sub3(const Vec3& a, const Vec3& b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
inline Vec3 norm3(const Vec3& v) {
    const float l = std::sqrt(v.x * v.x + v.y * v.y + v.z * v.z);
    return l > 1e-8f ? Vec3{v.x / l, v.y / l, v.z / l} : Vec3{0.0f, 1.0f, 0.0f};
}

inline std::string trimStr(const std::string& s) {
    size_t a = 0;
    while (a < s.size() && std::isspace(static_cast<unsigned char>(s[a]))) ++a;
    size_t b = s.size();
    while (b > a && std::isspace(static_cast<unsigned char>(s[b - 1]))) --b;
    return s.substr(a, b - a);
}

inline std::string toLowerStr(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return s;
}

inline std::string baseFilename(const std::string& path) {
    if (path.empty()) return "";
    size_t p = path.find_last_of("/\\");
    return p == std::string::npos ? path : path.substr(p + 1);
}

inline void addExternalTexRef(Scene& scene, const std::string& rawRef) {
    std::string ref = trimStr(rawRef);
    if (ref.empty()) return;
    if (ref.rfind("file://", 0) == 0) ref = ref.substr(7);
    if (std::find(scene.externalTextureRefs.begin(), scene.externalTextureRefs.end(), ref) == scene.externalTextureRefs.end()) {
        scene.externalTextureRefs.push_back(ref);
    }
}

// Column-major 4x4 matrix helpers
Mat4 mulMat4(const Mat4& a, const Mat4& b) {
    Mat4 r{};
    r.m.fill(0.0f);
    for (int col = 0; col < 4; ++col) {
        for (int row = 0; row < 4; ++row) {
            float sum = 0.0f;
            for (int k = 0; k < 4; ++k) sum += a.m[k * 4 + row] * b.m[col * 4 + k];
            r.m[col * 4 + row] = sum;
        }
    }
    return r;
}

Mat4 translateMat4(float x, float y, float z) {
    Mat4 r = Mat4::identity();
    r.m[12] = x; r.m[13] = y; r.m[14] = z;
    return r;
}

Mat4 scaleMat4(float x, float y, float z) {
    Mat4 r = Mat4::identity();
    r.m[0] = x; r.m[5] = y; r.m[10] = z;
    return r;
}

Mat4 rotateAxisAngleMat4(Vec3 axis, float deg) {
    axis = norm3(axis);
    const float rad = deg * (kPi / 180.0f);
    const float c = std::cos(rad);
    const float s = std::sin(rad);
    const float ic = 1.0f - c;
    Mat4 r = Mat4::identity();
    r.m[0] = axis.x * axis.x * ic + c;
    r.m[1] = axis.y * axis.x * ic + axis.z * s;
    r.m[2] = axis.z * axis.x * ic - axis.y * s;
    r.m[4] = axis.x * axis.y * ic - axis.z * s;
    r.m[5] = axis.y * axis.y * ic + c;
    r.m[6] = axis.z * axis.y * ic + axis.x * s;
    r.m[8] = axis.x * axis.z * ic + axis.y * s;
    r.m[9] = axis.y * axis.z * ic - axis.x * s;
    r.m[10] = axis.z * axis.z * ic + c;
    return r;
}

Vec3 transformPoint(const Mat4& m, const Vec3& p) {
    return {
        m.m[0] * p.x + m.m[4] * p.y + m.m[8] * p.z + m.m[12],
        m.m[1] * p.x + m.m[5] * p.y + m.m[9] * p.z + m.m[13],
        m.m[2] * p.x + m.m[6] * p.y + m.m[10] * p.z + m.m[14]
    };
}

Vec3 transformNormal(const Mat4& m, const Vec3& n) {
    return norm3({
        m.m[0] * n.x + m.m[4] * n.y + m.m[8] * n.z,
        m.m[1] * n.x + m.m[5] * n.y + m.m[9] * n.z,
        m.m[2] * n.x + m.m[6] * n.y + m.m[10] * n.z
    });
}

void pushBoneSegment(Mesh& skel, const Vec3& a, const Vec3& b) {
    const uint32_t base = static_cast<uint32_t>(skel.vertices.size());
    skel.vertices.push_back({a, {0, 1, 0}, {0, 0}, {0.30f, 0.92f, 0.86f}});
    skel.vertices.push_back({b, {0, 1, 0}, {0, 0}, {0.98f, 0.72f, 0.38f}});
    skel.indices.push_back(base);
    skel.indices.push_back(base + 1);
}

// Endian readers
inline uint16_t rdU16LE(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}
inline uint32_t rdU32LE(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}
inline int32_t rdI32LE(const uint8_t* p) { return static_cast<int32_t>(rdU32LE(p)); }
inline uint64_t rdU64LE(const uint8_t* p) {
    return static_cast<uint64_t>(rdU32LE(p)) | (static_cast<uint64_t>(rdU32LE(p + 4)) << 32);
}
inline int64_t rdI64LE(const uint8_t* p) { return static_cast<int64_t>(rdU64LE(p)); }
inline float rdF32LE(const uint8_t* p) {
    float v = 0.0f;
    std::memcpy(&v, p, 4);
    return v;
}
inline double rdF64LE(const uint8_t* p) {
    double v = 0.0;
    std::memcpy(&v, p, 8);
    return v;
}
inline uint16_t rdU16BE(const uint8_t* p) {
    return static_cast<uint16_t>((static_cast<uint16_t>(p[0]) << 8) | p[1]);
}
inline uint32_t rdU32BE(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 24) |
           (static_cast<uint32_t>(p[1]) << 16) |
           (static_cast<uint32_t>(p[2]) << 8) |
           static_cast<uint32_t>(p[3]);
}
inline float rdF32BE(const uint8_t* p) {
    uint32_t u = rdU32BE(p);
    float v = 0.0f;
    std::memcpy(&v, &u, 4);
    return v;
}

std::vector<float> parseFloatList(const std::string& text) {
    std::vector<float> out;
    const char* p = text.c_str();
    const char* end = p + text.size();
    while (p < end) {
        while (p < end && (std::isspace(static_cast<unsigned char>(*p)) || *p == ',' || *p == ';')) ++p;
        if (p >= end) break;
        char* next = nullptr;
        float v = std::strtof(p, &next);
        if (next == p) { ++p; continue; }
        out.push_back(v);
        p = next;
    }
    return out;
}

std::vector<int32_t> parseIntList(const std::string& text) {
    std::vector<int32_t> out;
    const char* p = text.c_str();
    const char* end = p + text.size();
    while (p < end) {
        while (p < end && (std::isspace(static_cast<unsigned char>(*p)) || *p == ',' || *p == ';')) ++p;
        if (p >= end) break;
        char* next = nullptr;
        long v = std::strtol(p, &next, 10);
        if (next == p) { ++p; continue; }
        out.push_back(static_cast<int32_t>(v));
        p = next;
    }
    return out;
}

// =========================================================================
// 1. Collada (.dae) zero-dependency XML parser
// =========================================================================
struct XmlNode {
    std::string tag;
    std::map<std::string, std::string> attrs;
    std::string text;
    std::vector<XmlNode> children;

    std::string attr(const std::string& k, const std::string& def = "") const {
        auto it = attrs.find(k);
        return it == attrs.end() ? def : it->second;
    }
    const XmlNode* child(const std::string& name) const {
        for (const auto& c : children) if (c.tag == name) return &c;
        return nullptr;
    }
    std::vector<const XmlNode*> childrenNamed(const std::string& name) const {
        std::vector<const XmlNode*> res;
        for (const auto& c : children) if (c.tag == name) res.push_back(&c);
        return res;
    }
};

std::string stripXmlNs(const std::string& s) {
    size_t colon = s.find(':');
    return colon == std::string::npos ? s : s.substr(colon + 1);
}

std::string decodeXmlEntities(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    for (size_t i = 0; i < s.size(); ++i) {
        if (s[i] == '&') {
            size_t semi = s.find(';', i + 1);
            if (semi != std::string::npos && semi - i <= 8) {
                std::string ent = s.substr(i + 1, semi - i - 1);
                if (ent == "amp") out.push_back('&');
                else if (ent == "lt") out.push_back('<');
                else if (ent == "gt") out.push_back('>');
                else if (ent == "quot") out.push_back('"');
                else if (ent == "apos") out.push_back('\'');
                else out.append(s, i, semi - i + 1);
                i = semi;
                continue;
            }
        }
        out.push_back(s[i]);
    }
    return out;
}

class MiniXmlParser {
public:
    explicit MiniXmlParser(const char* d, size_t n) : p_(d), end_(d + n) {}

    bool parse(XmlNode& root, std::string& err) {
        skipWs();
        while (p_ < end_) {
            if (startsWith("<?")) { skipUntil("?>"); skipWs(); continue; }
            if (startsWith("<!--")) { skipUntil("-->"); skipWs(); continue; }
            if (startsWith("<!")) { skipUntil(">"); skipWs(); continue; }
            if (*p_ == '<') {
                return parseElement(root, err, 0);
            }
            ++p_;
        }
        err = "Empty XML document.";
        return false;
    }

private:
    const char* p_;
    const char* end_;

    void skipWs() {
        while (p_ < end_ && std::isspace(static_cast<unsigned char>(*p_))) ++p_;
    }
    bool startsWith(const char* s) const {
        size_t n = std::strlen(s);
        return static_cast<size_t>(end_ - p_) >= n && std::memcmp(p_, s, n) == 0;
    }
    void skipUntil(const char* tok) {
        size_t n = std::strlen(tok);
        while (static_cast<size_t>(end_ - p_) >= n) {
            if (std::memcmp(p_, tok, n) == 0) { p_ += n; return; }
            ++p_;
        }
        p_ = end_;
    }
    std::string readName() {
        const char* s = p_;
        while (p_ < end_ && !std::isspace(static_cast<unsigned char>(*p_)) &&
               *p_ != '=' && *p_ != '>' && *p_ != '/' && *p_ != '?') ++p_;
        return std::string(s, static_cast<size_t>(p_ - s));
    }
    std::string readQuoted() {
        if (p_ >= end_ || (*p_ != '"' && *p_ != '\'')) return "";
        char q = *p_++;
        const char* s = p_;
        while (p_ < end_ && *p_ != q) ++p_;
        std::string val(s, static_cast<size_t>(p_ - s));
        if (p_ < end_) ++p_;
        return decodeXmlEntities(val);
    }

    bool parseElement(XmlNode& node, std::string& err, int depth) {
        if (depth > 128) { err = "XML nesting too deep."; return false; }
        if (p_ >= end_ || *p_ != '<') { err = "Expected '<'."; return false; }
        ++p_;
        node.tag = stripXmlNs(readName());
        if (node.tag.empty()) { err = "Empty XML tag name."; return false; }

        while (p_ < end_) {
            skipWs();
            if (p_ >= end_) { err = "Unterminated XML tag."; return false; }
            if (startsWith("/>")) { p_ += 2; return true; }
            if (*p_ == '>') { ++p_; break; }
            std::string aname = readName();
            skipWs();
            if (p_ < end_ && *p_ == '=') {
                ++p_;
                skipWs();
                node.attrs[stripXmlNs(aname)] = readQuoted();
            } else if (!aname.empty()) {
                node.attrs[stripXmlNs(aname)] = "";
            } else {
                ++p_;
            }
        }

        while (p_ < end_) {
            if (startsWith("<!--")) { skipUntil("-->"); continue; }
            if (startsWith("<![CDATA[")) {
                p_ += 9;
                const char* s = p_;
                skipUntil("]]>");
                size_t len = (p_ >= s + 3) ? static_cast<size_t>(p_ - s - 3) : 0;
                node.text.append(s, len);
                continue;
            }
            if (startsWith("</")) {
                p_ += 2;
                skipUntil(">");
                return true;
            }
            if (*p_ == '<') {
                if (startsWith("<?")) { skipUntil("?>"); continue; }
                XmlNode child;
                if (!parseElement(child, err, depth + 1)) return false;
                node.children.push_back(std::move(child));
            } else {
                const char* s = p_;
                while (p_ < end_ && *p_ != '<') ++p_;
                node.text.append(s, static_cast<size_t>(p_ - s));
            }
        }
        return true;
    }
};

struct DaeSource {
    std::vector<float> floats;
    int stride = 3;
};

struct DaeGeometry {
    std::string id;
    std::string name;
    std::vector<Mesh> meshes;
};

void walkDaeNode(
    const XmlNode& node,
    const Mat4& parentMat,
    bool parentWasJoint,
    const Vec3& parentPos,
    const std::unordered_map<std::string, DaeGeometry>& geoms,
    const std::unordered_map<std::string, int>& matById,
    Scene& scene,
    Mesh& skeleton,
    LoadMode mode
) {
    Mat4 local = Mat4::identity();
    for (const auto& c : node.children) {
        if (c.tag == "matrix") {
            auto vals = parseFloatList(c.text);
            if (vals.size() >= 16) {
                Mat4 m;
                // Collada matrices are row-major; convert to column-major
                for (int row = 0; row < 4; ++row) {
                    for (int col = 0; col < 4; ++col) {
                        m.m[col * 4 + row] = vals[row * 4 + col];
                    }
                }
                local = mulMat4(local, m);
            }
        } else if (c.tag == "translate") {
            auto vals = parseFloatList(c.text);
            if (vals.size() >= 3) local = mulMat4(local, translateMat4(vals[0], vals[1], vals[2]));
        } else if (c.tag == "rotate") {
            auto vals = parseFloatList(c.text);
            if (vals.size() >= 4) local = mulMat4(local, rotateAxisAngleMat4({vals[0], vals[1], vals[2]}, vals[3]));
        } else if (c.tag == "scale") {
            auto vals = parseFloatList(c.text);
            if (vals.size() >= 3) local = mulMat4(local, scaleMat4(vals[0], vals[1], vals[2]));
        }
    }
    const Mat4 world = mulMat4(parentMat, local);
    const Vec3 worldPos = transformPoint(world, {0, 0, 0});
    const bool isJoint = (node.attr("type") == "JOINT");

    if (mode == LoadMode::Full && isJoint) {
        scene.boneCount++;
        if (parentWasJoint) {
            pushBoneSegment(skeleton, parentPos, worldPos);
        }
    }

    for (const auto* inst : node.childrenNamed("instance_geometry")) {
        std::string url = inst->attr("url");
        if (!url.empty() && url[0] == '#') url = url.substr(1);
        auto git = geoms.find(url);
        if (git == geoms.end()) continue;

        std::unordered_map<std::string, int> symToMat;
        if (mode == LoadMode::Full) {
            if (const auto* bm = inst->child("bind_material")) {
                if (const auto* tc = bm->child("technique_common")) {
                    for (const auto* im : tc->childrenNamed("instance_material")) {
                        std::string sym = im->attr("symbol");
                        std::string tgt = im->attr("target");
                        if (!tgt.empty() && tgt[0] == '#') tgt = tgt.substr(1);
                        auto mit = matById.find(tgt);
                        if (mit != matById.end()) symToMat[sym] = mit->second;
                    }
                }
            }
        }

        for (const auto& srcMesh : git->second.meshes) {
            Mesh copy = srcMesh;
            if (mode == LoadMode::Full) {
                auto sit = symToMat.find(copy.name);
                if (sit != symToMat.end()) copy.materialIndex = sit->second;
            } else {
                copy.materialIndex = 0;
            }
            for (auto& v : copy.vertices) {
                v.position = transformPoint(world, v.position);
                if (copy.hasNormals) v.normal = transformNormal(world, v.normal);
            }
            scene.meshes.push_back(std::move(copy));
        }
    }

    for (const auto* child : node.childrenNamed("node")) {
        walkDaeNode(*child, world, isJoint, worldPos, geoms, matById, scene, skeleton, mode);
    }
}

} // namespace

ParseResult parseDae(const uint8_t* data, size_t size, LoadMode mode) {
    ParseResult result;
    result.scene.loadMode = mode;
    result.scene.formatLabel = (mode == LoadMode::FastGeometry) ? "DAE / Collada (Fast Geometry)" : "DAE / Collada (Full)";
    if (!data || size < 16) {
        result.error = "DAE file is too short.";
        return result;
    }

    XmlNode root;
    std::string xmlErr;
    if (!MiniXmlParser(reinterpret_cast<const char*>(data), size).parse(root, xmlErr)) {
        result.error = "DAE XML parse failed: " + xmlErr;
        return result;
    }

    std::unordered_map<std::string, std::string> imagesById;
    std::unordered_map<std::string, Material> effectsById;
    std::unordered_map<std::string, int> matById;

    if (mode == LoadMode::Full) {
        if (const auto* libImg = root.child("library_images")) {
            for (const auto* img : libImg->childrenNamed("image")) {
                if (const auto* init = img->child("init_from")) {
                    std::string path = trimStr(init->text);
                    if (!path.empty()) {
                        imagesById[img->attr("id")] = path;
                        addExternalTexRef(result.scene, path);
                    }
                }
            }
        }
        if (const auto* libEff = root.child("library_effects")) {
            for (const auto* eff : libEff->childrenNamed("effect")) {
                Material mat;
                mat.name = eff->attr("name", eff->attr("id", "DAE_Effect"));
                if (const auto* prof = eff->child("profile_COMMON")) {
                    std::unordered_map<std::string, std::string> surfaceToImage;
                    std::unordered_map<std::string, std::string> samplerToSurface;
                    for (const auto* np : prof->childrenNamed("newparam")) {
                        std::string sid = np->attr("sid");
                        if (const auto* surf = np->child("surface")) {
                            if (const auto* init = surf->child("init_from")) surfaceToImage[sid] = trimStr(init->text);
                        }
                        if (const auto* samp = np->child("sampler2D")) {
                            if (const auto* src = samp->child("source")) samplerToSurface[sid] = trimStr(src->text);
                        }
                    }
                    if (const auto* tech = prof->child("technique")) {
                        const XmlNode* shader = tech->child("phong");
                        if (!shader) shader = tech->child("lambert");
                        if (!shader) shader = tech->child("blinn");
                        if (!shader) shader = tech->child("constant");
                        if (shader) {
                            if (const auto* diff = shader->child("diffuse")) {
                                if (const auto* col = diff->child("color")) {
                                    auto v = parseFloatList(col->text);
                                    if (v.size() >= 3) mat.baseColor = {v[0], v[1], v[2], v.size() >= 4 ? v[3] : 1.0f};
                                }
                                if (const auto* tex = diff->child("texture")) {
                                    std::string texRef = tex->attr("texture");
                                    auto sit = samplerToSurface.find(texRef);
                                    if (sit != samplerToSurface.end()) {
                                        auto iit = surfaceToImage.find(sit->second);
                                        if (iit != surfaceToImage.end()) texRef = iit->second;
                                    }
                                    auto imgIt = imagesById.find(texRef);
                                    if (imgIt != imagesById.end()) {
                                        mat.baseColorTextureRef = imgIt->second;
                                    } else if (!texRef.empty()) {
                                        mat.baseColorTextureRef = texRef;
                                    }
                                }
                            }
                            if (const auto* emis = shader->child("emission")) {
                                if (const auto* col = emis->child("color")) {
                                    auto v = parseFloatList(col->text);
                                    if (v.size() >= 3) mat.emissive = {v[0], v[1], v[2]};
                                }
                            }
                            if (const auto* shin = shader->child("shininess")) {
                                if (const auto* fl = shin->child("float")) {
                                    auto v = parseFloatList(fl->text);
                                    if (!v.empty()) mat.roughness = std::clamp(1.0f - std::sqrt(std::max(0.0f, v[0]) / 128.0f), 0.08f, 1.0f);
                                }
                            }
                        }
                    }
                }
                effectsById[eff->attr("id")] = std::move(mat);
            }
        }
        if (const auto* libMat = root.child("library_materials")) {
            for (const auto* jm : libMat->childrenNamed("material")) {
                Material mat;
                mat.name = jm->attr("name", jm->attr("id", "DAE_Material"));
                if (const auto* ie = jm->child("instance_effect")) {
                    std::string url = ie->attr("url");
                    if (!url.empty() && url[0] == '#') url = url.substr(1);
                    auto eit = effectsById.find(url);
                    if (eit != effectsById.end()) mat = eit->second;
                }
                matById[jm->attr("id")] = static_cast<int>(result.scene.materials.size());
                result.scene.materials.push_back(std::move(mat));
            }
        }
    }
    if (result.scene.materials.empty()) result.scene.materials.push_back(Material{});

    // Geometries
    std::unordered_map<std::string, DaeGeometry> geoms;
    if (const auto* libGeom = root.child("library_geometries")) {
        for (const auto* gnode : libGeom->childrenNamed("geometry")) {
            const auto* meshNode = gnode->child("mesh");
            if (!meshNode) continue;

            std::unordered_map<std::string, DaeSource> sources;
            for (const auto* snode : meshNode->childrenNamed("source")) {
                DaeSource src;
                if (const auto* fa = snode->child("float_array")) {
                    src.floats = parseFloatList(fa->text);
                }
                if (const auto* tc = snode->child("technique_common")) {
                    if (const auto* acc = tc->child("accessor")) {
                        src.stride = std::max(1, std::atoi(acc->attr("stride", "3").c_str()));
                    }
                }
                sources[snode->attr("id")] = std::move(src);
            }

            std::string vertsId;
            std::string vertsPosSource;
            if (const auto* vnode = meshNode->child("vertices")) {
                vertsId = vnode->attr("id");
                for (const auto* inp : vnode->childrenNamed("input")) {
                    if (inp->attr("semantic") == "POSITION") {
                        vertsPosSource = inp->attr("source");
                        if (!vertsPosSource.empty() && vertsPosSource[0] == '#') vertsPosSource = vertsPosSource.substr(1);
                    }
                }
            }

            DaeGeometry geom;
            geom.id = gnode->attr("id");
            geom.name = gnode->attr("name", geom.id);

            auto processPrimSet = [&](const XmlNode& prim, const std::string& kind) {
                int posOff = -1, normOff = -1, uvOff = -1, colOff = -1;
                std::string posSrc, normSrc, uvSrc, colSrc;
                int maxOff = -1;
                for (const auto* inp : prim.childrenNamed("input")) {
                    std::string sem = inp->attr("semantic");
                    int off = std::atoi(inp->attr("offset", "0").c_str());
                    std::string sref = inp->attr("source");
                    if (!sref.empty() && sref[0] == '#') sref = sref.substr(1);
                    maxOff = std::max(maxOff, off);
                    if (sem == "VERTEX") { posOff = off; posSrc = vertsPosSource; }
                    else if (sem == "POSITION") { posOff = off; posSrc = sref; }
                    else if (sem == "NORMAL" && mode == LoadMode::Full) { normOff = off; normSrc = sref; }
                    else if (sem == "TEXCOORD" && uvOff < 0 && mode == LoadMode::Full) { uvOff = off; uvSrc = sref; }
                    else if (sem == "COLOR" && colOff < 0 && mode == LoadMode::Full) { colOff = off; colSrc = sref; }
                }
                if (posOff < 0 || maxOff < 0) return;
                auto pit = sources.find(posSrc);
                if (pit == sources.end() || pit->second.floats.empty()) return;
                const int stride = maxOff + 1;

                Mesh m;
                m.name = prim.attr("material", geom.name);
                m.hasNormals = (normOff >= 0 && sources.count(normSrc));
                m.hasUVs = (uvOff >= 0 && sources.count(uvSrc));
                m.hasVertexColors = (colOff >= 0 && sources.count(colSrc));

                auto readVertex = [&](const std::vector<int32_t>& idxs, size_t baseTuple) -> Vertex {
                    Vertex v;
                    const auto& pf = pit->second.floats;
                    const int ps = pit->second.stride;
                    int32_t pi = idxs[baseTuple + static_cast<size_t>(posOff)];
                    if (pi >= 0 && static_cast<size_t>(pi * ps + 2) < pf.size()) {
                        v.position = {pf[pi * ps], pf[pi * ps + 1], pf[pi * ps + 2]};
                    }
                    if (m.hasNormals && normOff >= 0) {
                        const auto& ns = sources.at(normSrc);
                        int32_t ni = idxs[baseTuple + static_cast<size_t>(normOff)];
                        if (ni >= 0 && static_cast<size_t>(ni * ns.stride + 2) < ns.floats.size()) {
                            v.normal = norm3({ns.floats[ni * ns.stride], ns.floats[ni * ns.stride + 1], ns.floats[ni * ns.stride + 2]});
                        }
                    }
                    if (m.hasUVs && uvOff >= 0) {
                        const auto& us = sources.at(uvSrc);
                        int32_t ui = idxs[baseTuple + static_cast<size_t>(uvOff)];
                        if (ui >= 0 && static_cast<size_t>(ui * us.stride + 1) < us.floats.size()) {
                            v.uv = {us.floats[ui * us.stride], 1.0f - us.floats[ui * us.stride + 1]};
                        }
                    }
                    if (m.hasVertexColors && colOff >= 0) {
                        const auto& cs = sources.at(colSrc);
                        int32_t ci = idxs[baseTuple + static_cast<size_t>(colOff)];
                        if (ci >= 0 && static_cast<size_t>(ci * cs.stride + 2) < cs.floats.size()) {
                            v.color = {cs.floats[ci * cs.stride], cs.floats[ci * cs.stride + 1], cs.floats[ci * cs.stride + 2]};
                        }
                    }
                    return v;
                };

                if (kind == "triangles") {
                    if (const auto* pn = prim.child("p")) {
                        auto pvals = parseIntList(pn->text);
                        const size_t vcount = pvals.size() / static_cast<size_t>(stride);
                        const size_t triCount = vcount / 3;
                        m.vertices.reserve(triCount * 3);
                        m.indices.reserve(triCount * 3);
                        for (size_t t = 0; t < triCount; ++t) {
                            uint32_t base = static_cast<uint32_t>(m.vertices.size());
                            for (size_t k = 0; k < 3; ++k) {
                                m.vertices.push_back(readVertex(pvals, (t * 3 + k) * static_cast<size_t>(stride)));
                                m.indices.push_back(base + static_cast<uint32_t>(k));
                            }
                        }
                    }
                } else if (kind == "polylist") {
                    const auto* vcn = prim.child("vcount");
                    const auto* pn = prim.child("p");
                    if (vcn && pn) {
                        auto vcounts = parseIntList(vcn->text);
                        auto pvals = parseIntList(pn->text);
                        size_t cursor = 0;
                        for (int32_t n : vcounts) {
                            if (n < 3 || cursor + static_cast<size_t>(n * stride) > pvals.size()) {
                                cursor += static_cast<size_t>(std::max(0, n) * stride);
                                continue;
                            }
                            uint32_t base = static_cast<uint32_t>(m.vertices.size());
                            for (int32_t k = 0; k < n; ++k) {
                                m.vertices.push_back(readVertex(pvals, cursor + static_cast<size_t>(k * stride)));
                            }
                            for (int32_t k = 1; k + 1 < n; ++k) {
                                m.indices.push_back(base);
                                m.indices.push_back(base + static_cast<uint32_t>(k));
                                m.indices.push_back(base + static_cast<uint32_t>(k + 1));
                            }
                            cursor += static_cast<size_t>(n * stride);
                        }
                    }
                } else if (kind == "polygons") {
                    for (const auto* pn : prim.childrenNamed("p")) {
                        auto pvals = parseIntList(pn->text);
                        size_t n = pvals.size() / static_cast<size_t>(stride);
                        if (n < 3) continue;
                        uint32_t base = static_cast<uint32_t>(m.vertices.size());
                        for (size_t k = 0; k < n; ++k) {
                            m.vertices.push_back(readVertex(pvals, k * static_cast<size_t>(stride)));
                        }
                        for (size_t k = 1; k + 1 < n; ++k) {
                            m.indices.push_back(base);
                            m.indices.push_back(base + static_cast<uint32_t>(k));
                            m.indices.push_back(base + static_cast<uint32_t>(k + 1));
                        }
                    }
                }

                if (!m.indices.empty()) geom.meshes.push_back(std::move(m));
            };

            for (const auto* t : meshNode->childrenNamed("triangles")) processPrimSet(*t, "triangles");
            for (const auto* p : meshNode->childrenNamed("polylist")) processPrimSet(*p, "polylist");
            for (const auto* p : meshNode->childrenNamed("polygons")) processPrimSet(*p, "polygons");

            if (!geom.meshes.empty()) geoms[geom.id] = std::move(geom);
        }
    }

    // Visual scene transforms & joints
    Mesh skeleton;
    skeleton.name = "DAE_Skeleton";
    skeleton.isLineList = true;
    skeleton.isSkeleton = true;
    skeleton.hasVertexColors = true;

    bool instantiatedAny = false;
    if (const auto* lvs = root.child("library_visual_scenes")) {
        if (const auto* vs = lvs->child("visual_scene")) {
            for (const auto* n : vs->childrenNamed("node")) {
                walkDaeNode(*n, Mat4::identity(), false, {0, 0, 0}, geoms, matById, result.scene, skeleton, mode);
            }
            instantiatedAny = !result.scene.meshes.empty();
        }
    }
    if (!instantiatedAny) {
        for (auto& [_, g] : geoms) {
            for (auto& m : g.meshes) result.scene.meshes.push_back(std::move(m));
        }
    }
    if (mode == LoadMode::Full && !skeleton.indices.empty()) {
        result.scene.hasSkeleton = true;
        result.scene.meshes.push_back(std::move(skeleton));
    }

    // Animations metadata/tracks in Full mode
    if (mode == LoadMode::Full) {
        if (const auto* libAnim = root.child("library_animations")) {
            AnimationClip clip;
            clip.name = "Collada_Animation";
            for (const auto* anim : libAnim->childrenNamed("animation")) {
                std::vector<float> times;
                for (const auto* s : anim->childrenNamed("source")) {
                    std::string sid = toLowerStr(s->attr("id"));
                    if (sid.find("input") != std::string::npos || sid.find("time") != std::string::npos) {
                        if (const auto* fa = s->child("float_array")) {
                            times = parseFloatList(fa->text);
                            break;
                        }
                    }
                }
                if (!times.empty()) {
                    AnimationTrack track;
                    track.targetName = anim->attr("id", "track");
                    for (float t : times) {
                        KeyframeTransform kf;
                        kf.time = t;
                        track.keyframes.push_back(kf);
                        clip.duration = std::max(clip.duration, t);
                    }
                    clip.tracks.push_back(std::move(track));
                }
            }
            if (!clip.tracks.empty()) result.scene.animations.push_back(std::move(clip));
        }
    }

    if (result.scene.meshes.empty()) {
        result.error = "No renderable geometry found in Collada (.dae) file.";
        return result;
    }

    if (mode == LoadMode::FastGeometry && !result.scene.externalTextureRefs.empty()) {
        result.scene.warnings.push_back("Fast Geometry mode active. Tap Full Load for materials, skeleton & animations.");
    }
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

// =========================================================================
// 2. Autodesk FBX (.fbx) — Binary (v7100-v7700+) AND ASCII via sniffing
// =========================================================================
namespace {

struct FbxProp {
    char type = 0; // Y, C, I, F, D, L, S, R, f, d, l, i, b
    double num = 0.0;
    int64_t i64 = 0;
    std::string str;
    std::vector<double> dArr;
    std::vector<int64_t> iArr;
};

struct FbxNode {
    std::string name;
    std::vector<FbxProp> props;
    std::vector<FbxNode> children;

    const FbxNode* child(const std::string& n) const {
        for (const auto& c : children) if (c.name == n) return &c;
        return nullptr;
    }
    std::vector<const FbxNode*> childrenNamed(const std::string& n) const {
        std::vector<const FbxNode*> res;
        for (const auto& c : children) if (c.name == n) res.push_back(&c);
        return res;
    }
};

bool readFbxBinaryNode(
    const uint8_t* data,
    size_t size,
    size_t& pos,
    uint32_t version,
    FbxNode& out,
    std::string& err,
    int depth
) {
    if (depth > 64) { err = "FBX node nesting too deep."; return false; }
    const bool use64 = (version >= 7500);
    const size_t headerSize = use64 ? 25 : 13;
    if (pos + headerSize > size) { err = "Truncated FBX binary node header."; return false; }

    uint64_t endOffset = 0, numProps = 0, propListLen = 0;
    uint8_t nameLen = 0;
    if (use64) {
        endOffset = rdU64LE(data + pos);
        numProps = rdU64LE(data + pos + 8);
        propListLen = rdU64LE(data + pos + 16);
        nameLen = data[pos + 24];
    } else {
        endOffset = rdU32LE(data + pos);
        numProps = rdU32LE(data + pos + 4);
        propListLen = rdU32LE(data + pos + 8);
        nameLen = data[pos + 12];
    }
    if (endOffset == 0 && numProps == 0 && propListLen == 0 && nameLen == 0) {
        pos += headerSize;
        out.name.clear();
        return true; // Null sentinel node
    }
    pos += headerSize;
    if (pos + nameLen > size || endOffset > size || endOffset < pos + nameLen) {
        err = "Invalid FBX binary node bounds.";
        return false;
    }
    out.name.assign(reinterpret_cast<const char*>(data + pos), nameLen);
    pos += nameLen;
    const size_t propsEnd = std::min(static_cast<size_t>(endOffset), pos + static_cast<size_t>(propListLen));

    auto readArrayProp = [&](char typeCode, FbxProp& prop) -> bool {
        if (pos + 12 > propsEnd) return false;
        const uint32_t arrayLen = rdU32LE(data + pos);
        const uint32_t encoding = rdU32LE(data + pos + 4);
        const uint32_t compLen = rdU32LE(data + pos + 8);
        pos += 12;
        if (pos + compLen > propsEnd) return false;

        size_t elemSize = 1;
        if (typeCode == 'f' || typeCode == 'i') elemSize = 4;
        else if (typeCode == 'd' || typeCode == 'l') elemSize = 8;

        const size_t expectedBytes = static_cast<size_t>(arrayLen) * elemSize;
        const uint8_t* rawPtr = data + pos;
        std::vector<uint8_t> inflated;
        if (encoding == 1) {
            std::string infErr;
            if (!tinyInflateZlib(rawPtr, compLen, inflated, expectedBytes, infErr)) {
                err = "FBX zlib array decode failed: " + infErr;
                pos += compLen;
                return true; // Skip array gracefully with warning in err
            }
            rawPtr = inflated.data();
        } else if (compLen < expectedBytes) {
            pos += compLen;
            return false;
        }
        pos += compLen;

        if (typeCode == 'f') {
            prop.dArr.reserve(arrayLen);
            for (uint32_t i = 0; i < arrayLen; ++i) prop.dArr.push_back(rdF32LE(rawPtr + i * 4));
        } else if (typeCode == 'd') {
            prop.dArr.reserve(arrayLen);
            for (uint32_t i = 0; i < arrayLen; ++i) prop.dArr.push_back(rdF64LE(rawPtr + i * 8));
        } else if (typeCode == 'i') {
            prop.iArr.reserve(arrayLen);
            for (uint32_t i = 0; i < arrayLen; ++i) prop.iArr.push_back(rdI32LE(rawPtr + i * 4));
        } else if (typeCode == 'l') {
            prop.iArr.reserve(arrayLen);
            for (uint32_t i = 0; i < arrayLen; ++i) prop.iArr.push_back(rdI64LE(rawPtr + i * 8));
        }
        return true;
    };

    out.props.reserve(static_cast<size_t>(std::min<uint64_t>(numProps, 4096)));
    for (uint64_t i = 0; i < numProps && pos < propsEnd; ++i) {
        FbxProp prop;
        prop.type = static_cast<char>(data[pos++]);
        switch (prop.type) {
            case 'Y':
                if (pos + 2 > propsEnd) { pos = propsEnd; break; }
                prop.i64 = static_cast<int16_t>(rdU16LE(data + pos));
                prop.num = static_cast<double>(prop.i64);
                pos += 2;
                break;
            case 'C':
                if (pos + 1 > propsEnd) { pos = propsEnd; break; }
                prop.i64 = data[pos++];
                prop.num = static_cast<double>(prop.i64);
                break;
            case 'I':
                if (pos + 4 > propsEnd) { pos = propsEnd; break; }
                prop.i64 = rdI32LE(data + pos);
                prop.num = static_cast<double>(prop.i64);
                pos += 4;
                break;
            case 'F':
                if (pos + 4 > propsEnd) { pos = propsEnd; break; }
                prop.num = rdF32LE(data + pos);
                pos += 4;
                break;
            case 'D':
                if (pos + 8 > propsEnd) { pos = propsEnd; break; }
                prop.num = rdF64LE(data + pos);
                pos += 8;
                break;
            case 'L':
                if (pos + 8 > propsEnd) { pos = propsEnd; break; }
                prop.i64 = rdI64LE(data + pos);
                prop.num = static_cast<double>(prop.i64);
                pos += 8;
                break;
            case 'S':
            case 'R': {
                if (pos + 4 > propsEnd) { pos = propsEnd; break; }
                const uint32_t slen = rdU32LE(data + pos);
                pos += 4;
                if (pos + slen > propsEnd) { pos = propsEnd; break; }
                prop.str.assign(reinterpret_cast<const char*>(data + pos), slen);
                pos += slen;
                break;
            }
            case 'f': case 'd': case 'l': case 'i': case 'b':
                readArrayProp(prop.type, prop);
                break;
            default:
                pos = propsEnd;
                break;
        }
        out.props.push_back(std::move(prop));
    }

    pos = propsEnd;
    while (pos < endOffset && pos + headerSize <= size) {
        FbxNode child;
        std::string childErr;
        if (!readFbxBinaryNode(data, size, pos, version, child, childErr, depth + 1)) break;
        if (child.name.empty()) break; // Null sentinel terminates child list
        out.children.push_back(std::move(child));
    }
    pos = static_cast<size_t>(endOffset);
    return true;
}

void buildMeshFromFbxGeometry(const FbxNode& gnode, Scene& scene, LoadMode mode) {
    const auto* vnode = gnode.child("Vertices");
    const auto* inode = gnode.child("PolygonVertexIndex");
    if (!vnode || !inode || vnode->props.empty() || inode->props.empty()) return;
    const auto& vertsRaw = vnode->props[0].dArr;
    const auto& idxsRaw = inode->props[0].iArr;
    if (vertsRaw.size() < 9 || idxsRaw.size() < 3) return;

    std::vector<double> normRaw, uvRaw, colRaw;
    std::vector<int64_t> uvIdxRaw, matIdxRaw;
    std::string normMapping, uvMapping;
    bool hasNormals = false, hasUVs = false, hasColors = false;

    if (mode == LoadMode::Full) {
        if (const auto* ln = gnode.child("LayerElementNormal")) {
            if (const auto* mp = ln->child("MappingInformationType"); mp && !mp->props.empty()) normMapping = mp->props[0].str;
            if (const auto* na = ln->child("Normals"); na && !na->props.empty()) {
                normRaw = na->props[0].dArr;
                hasNormals = (normRaw.size() >= 3);
            }
        }
        if (const auto* lu = gnode.child("LayerElementUV")) {
            if (const auto* mp = lu->child("MappingInformationType"); mp && !mp->props.empty()) uvMapping = mp->props[0].str;
            if (const auto* ua = lu->child("UV"); ua && !ua->props.empty()) {
                uvRaw = ua->props[0].dArr;
                hasUVs = (uvRaw.size() >= 2);
            }
            if (const auto* ui = lu->child("UVIndex"); ui && !ui->props.empty()) uvIdxRaw = ui->props[0].iArr;
        }
        if (const auto* lc = gnode.child("LayerElementColor")) {
            if (const auto* ca = lc->child("Colors"); ca && !ca->props.empty()) {
                colRaw = ca->props[0].dArr;
                hasColors = (colRaw.size() >= 4);
            }
        }
        if (const auto* lm = gnode.child("LayerElementMaterial")) {
            if (const auto* ma = lm->child("Materials"); ma && !ma->props.empty()) matIdxRaw = ma->props[0].iArr;
        }
    }

    Mesh mesh;
    mesh.name = gnode.props.size() >= 2 ? gnode.props[1].str : "FBX_Mesh";
    mesh.hasNormals = hasNormals;
    mesh.hasUVs = hasUVs;
    mesh.hasVertexColors = hasColors;

    std::vector<uint32_t> poly;
    size_t polyCount = 0;
    for (size_t i = 0; i < idxsRaw.size(); ++i) {
        int64_t raw = idxsRaw[i];
        const bool endPoly = (raw < 0);
        const int64_t vidx = endPoly ? (~raw) : raw;
        if (vidx < 0 || static_cast<size_t>(vidx * 3 + 2) >= vertsRaw.size()) {
            if (endPoly) poly.clear();
            continue;
        }
        Vertex v;
        v.position = {
            static_cast<float>(vertsRaw[vidx * 3]),
            static_cast<float>(vertsRaw[vidx * 3 + 1]),
            static_cast<float>(vertsRaw[vidx * 3 + 2])
        };
        if (hasNormals) {
            size_t ni = (normMapping == "ByVertice" || normMapping == "ByControlPoint") ? static_cast<size_t>(vidx) : i;
            if (ni * 3 + 2 < normRaw.size()) {
                v.normal = norm3({static_cast<float>(normRaw[ni * 3]), static_cast<float>(normRaw[ni * 3 + 1]), static_cast<float>(normRaw[ni * 3 + 2])});
            }
        }
        if (hasUVs) {
            size_t ui = !uvIdxRaw.empty() && i < uvIdxRaw.size() ? static_cast<size_t>(std::max<int64_t>(0, uvIdxRaw[i]))
                        : ((uvMapping == "ByVertice" || uvMapping == "ByControlPoint") ? static_cast<size_t>(vidx) : i);
            if (ui * 2 + 1 < uvRaw.size()) {
                v.uv = {static_cast<float>(uvRaw[ui * 2]), 1.0f - static_cast<float>(uvRaw[ui * 2 + 1])};
            }
        }
        if (hasColors && i * 4 + 2 < colRaw.size()) {
            v.color = {static_cast<float>(colRaw[i * 4]), static_cast<float>(colRaw[i * 4 + 1]), static_cast<float>(colRaw[i * 4 + 2])};
        }
        uint32_t outIdx = static_cast<uint32_t>(mesh.vertices.size());
        mesh.vertices.push_back(v);
        poly.push_back(outIdx);
        if (endPoly) {
            if (poly.size() >= 3) {
                for (size_t k = 1; k + 1 < poly.size(); ++k) {
                    mesh.indices.push_back(poly[0]);
                    mesh.indices.push_back(poly[k]);
                    mesh.indices.push_back(poly[k + 1]);
                }
                if (polyCount == 0 && !matIdxRaw.empty()) {
                    mesh.materialIndex = std::clamp(static_cast<int>(matIdxRaw[0]), 0, std::max(0, static_cast<int>(scene.materials.size()) - 1));
                }
            }
            poly.clear();
            polyCount++;
        }
    }
    if (!mesh.indices.empty()) scene.meshes.push_back(std::move(mesh));
}

ParseResult parseFbxBinary(const uint8_t* data, size_t size, LoadMode mode) {
    ParseResult result;
    result.scene.loadMode = mode;
    if (size < 27) {
        result.error = "Binary FBX file is truncated.";
        return result;
    }
    const uint32_t version = rdU32LE(data + 23);
    result.scene.formatLabel = (mode == LoadMode::FastGeometry)
        ? ("FBX Binary v" + std::to_string(version) + " (Fast Geometry)")
        : ("FBX Binary v" + std::to_string(version) + " (Full)");

    size_t pos = 27;
    std::vector<FbxNode> topNodes;
    while (pos < size) {
        FbxNode node;
        std::string err;
        if (!readFbxBinaryNode(data, size, pos, version, node, err, 0)) {
            if (!err.empty()) result.scene.warnings.push_back(err);
            break;
        }
        if (node.name.empty()) break;
        topNodes.push_back(std::move(node));
    }

    const FbxNode* objects = nullptr;
    for (const auto& n : topNodes) if (n.name == "Objects") { objects = &n; break; }
    if (!objects) {
        result.error = "FBX Binary missing Objects node.";
        return result;
    }

    if (mode == LoadMode::Full) {
        for (const auto* matNode : objects->childrenNamed("Material")) {
            Material m;
            m.name = matNode->props.size() >= 2 ? matNode->props[1].str : "FBX_Material";
            if (const auto* p70 = matNode->child("Properties70")) {
                for (const auto* p : p70->childrenNamed("P")) {
                    if (p->props.size() >= 7 && p->props[0].str == "DiffuseColor") {
                        m.baseColor = {static_cast<float>(p->props[4].num), static_cast<float>(p->props[5].num), static_cast<float>(p->props[6].num), 1.0f};
                    } else if (p->props.size() >= 5 && p->props[0].str == "Shininess") {
                        m.roughness = std::clamp(1.0f - std::sqrt(std::max(0.0f, static_cast<float>(p->props[4].num)) / 100.0f), 0.08f, 1.0f);
                    }
                }
            }
            result.scene.materials.push_back(std::move(m));
        }
        for (const auto* texNode : objects->childrenNamed("Texture")) {
            if (const auto* fn = texNode->child("RelativeFilename"); fn && !fn->props.empty()) addExternalTexRef(result.scene, fn->props[0].str);
            else if (const auto* fn2 = texNode->child("FileName"); fn2 && !fn2->props.empty()) addExternalTexRef(result.scene, baseFilename(fn2->props[0].str));
        }
        for (const auto* vidNode : objects->childrenNamed("Video")) {
            if (vidNode->child("Content")) result.scene.hasEmbeddedTextures = true;
            if (const auto* fn = vidNode->child("RelativeFilename"); fn && !fn->props.empty()) addExternalTexRef(result.scene, fn->props[0].str);
        }
        // Skeleton bones from LimbNode Models
        Mesh skel;
        skel.name = "FBX_Skeleton";
        skel.isLineList = true;
        skel.isSkeleton = true;
        skel.hasVertexColors = true;
        std::vector<Vec3> bonePositions;
        for (const auto* mdl : objects->childrenNamed("Model")) {
            if (mdl->props.size() >= 3 && mdl->props[2].str == "LimbNode") {
                Vec3 posBone{0, 0, 0};
                if (const auto* p70 = mdl->child("Properties70")) {
                    for (const auto* p : p70->childrenNamed("P")) {
                        if (p->props.size() >= 7 && p->props[0].str == "Lcl Translation") {
                            posBone = {static_cast<float>(p->props[4].num), static_cast<float>(p->props[5].num), static_cast<float>(p->props[6].num)};
                        }
                    }
                }
                if (!bonePositions.empty()) pushBoneSegment(skel, bonePositions.back(), posBone);
                bonePositions.push_back(posBone);
                result.scene.boneCount++;
            }
        }
        if (!skel.indices.empty()) {
            result.scene.hasSkeleton = true;
            result.scene.meshes.push_back(std::move(skel));
        }
        // Animation curves metadata
        AnimationClip clip;
        clip.name = "FBX_Animation";
        for (const auto* ac : objects->childrenNamed("AnimationCurve")) {
            if (const auto* kt = ac->child("KeyTime"); kt && !kt->props.empty() && !kt->props[0].iArr.empty()) {
                AnimationTrack tr;
                tr.targetName = ac->props.size() >= 2 ? ac->props[1].str : "Curve";
                for (int64_t ticks : kt->props[0].iArr) {
                    float sec = static_cast<float>(ticks) / 46186158000.0f;
                    tr.keyframes.push_back({sec, {0,0,0}, {0,0,0}, {1,1,1}});
                    clip.duration = std::max(clip.duration, sec);
                }
                clip.tracks.push_back(std::move(tr));
            }
        }
        if (!clip.tracks.empty()) result.scene.animations.push_back(std::move(clip));
        if (result.scene.hasEmbeddedTextures) {
            result.scene.warnings.push_back("Embedded FBX video/texture payload detected; pick texture manually if material appears untextured.");
        }
    }
    if (result.scene.materials.empty()) result.scene.materials.push_back(Material{});

    for (const auto* g : objects->childrenNamed("Geometry")) {
        buildMeshFromFbxGeometry(*g, result.scene, mode);
    }

    if (result.scene.meshes.empty()) {
        result.error = "No Geometry meshes found in FBX Binary file.";
        return result;
    }
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

ParseResult parseFbxAscii(const std::string& text, LoadMode mode) {
    ParseResult result;
    result.scene.loadMode = mode;
    result.scene.formatLabel = (mode == LoadMode::FastGeometry) ? "FBX ASCII (Fast Geometry)" : "FBX ASCII (Full)";

    auto readArrayAfterColon = [&](size_t startPos) -> std::string {
        size_t aPos = text.find("a:", startPos);
        if (aPos == std::string::npos) return "";
        size_t brace = text.find('}', aPos);
        if (brace == std::string::npos) return text.substr(aPos + 2);
        return text.substr(aPos + 2, brace - aPos - 2);
    };

    size_t search = 0;
    int geomIdx = 0;
    while (true) {
        size_t gPos = text.find("Geometry:", search);
        if (gPos == std::string::npos) break;
        size_t nextG = text.find("Geometry:", gPos + 9);
        size_t endBlock = (nextG == std::string::npos) ? text.size() : nextG;

        size_t vKey = text.find("Vertices:", gPos);
        size_t pKey = text.find("PolygonVertexIndex:", gPos);
        if (vKey != std::string::npos && vKey < endBlock && pKey != std::string::npos && pKey < endBlock) {
            auto verts = parseFloatList(readArrayAfterColon(vKey));
            auto idxs = parseIntList(readArrayAfterColon(pKey));
            std::vector<float> norms, uvs;
            std::vector<int32_t> uvIdx;
            if (mode == LoadMode::Full) {
                if (size_t nk = text.find("Normals:", gPos); nk != std::string::npos && nk < endBlock) {
                    norms = parseFloatList(readArrayAfterColon(nk));
                }
                if (size_t uk = text.find("UV:", gPos); uk != std::string::npos && uk < endBlock) {
                    uvs = parseFloatList(readArrayAfterColon(uk));
                }
                if (size_t uik = text.find("UVIndex:", gPos); uik != std::string::npos && uik < endBlock) {
                    uvIdx = parseIntList(readArrayAfterColon(uik));
                }
            }
            if (verts.size() >= 9 && idxs.size() >= 3) {
                Mesh m;
                m.name = "FBX_Geometry_" + std::to_string(++geomIdx);
                m.hasNormals = (norms.size() >= 3);
                m.hasUVs = (uvs.size() >= 2);
                std::vector<uint32_t> poly;
                for (size_t i = 0; i < idxs.size(); ++i) {
                    int32_t raw = idxs[i];
                    bool endPoly = (raw < 0);
                    int32_t vi = endPoly ? (~raw) : raw;
                    if (vi < 0 || static_cast<size_t>(vi * 3 + 2) >= verts.size()) {
                        if (endPoly) poly.clear();
                        continue;
                    }
                    Vertex v;
                    v.position = {verts[vi * 3], verts[vi * 3 + 1], verts[vi * 3 + 2]};
                    if (m.hasNormals && i * 3 + 2 < norms.size()) {
                        v.normal = norm3({norms[i * 3], norms[i * 3 + 1], norms[i * 3 + 2]});
                    }
                    if (m.hasUVs) {
                        size_t ui = (!uvIdx.empty() && i < uvIdx.size()) ? static_cast<size_t>(std::max(0, uvIdx[i])) : i;
                        if (ui * 2 + 1 < uvs.size()) v.uv = {uvs[ui * 2], 1.0f - uvs[ui * 2 + 1]};
                    }
                    uint32_t out = static_cast<uint32_t>(m.vertices.size());
                    m.vertices.push_back(v);
                    poly.push_back(out);
                    if (endPoly) {
                        for (size_t k = 1; k + 1 < poly.size(); ++k) {
                            m.indices.push_back(poly[0]);
                            m.indices.push_back(poly[k]);
                            m.indices.push_back(poly[k + 1]);
                        }
                        poly.clear();
                    }
                }
                if (!m.indices.empty()) result.scene.meshes.push_back(std::move(m));
            }
        }
        search = endBlock;
    }

    if (mode == LoadMode::Full) {
        // Extract external texture filenames in ASCII FBX
        size_t pos = 0;
        while ((pos = text.find("RelativeFilename:", pos)) != std::string::npos) {
            size_t q1 = text.find('"', pos);
            size_t q2 = (q1 != std::string::npos) ? text.find('"', q1 + 1) : std::string::npos;
            if (q1 != std::string::npos && q2 != std::string::npos && q2 > q1 + 1) {
                addExternalTexRef(result.scene, text.substr(q1 + 1, q2 - q1 - 1));
            }
            pos += 17;
        }
        // Extract basic DiffuseColor in Material P: entries
        pos = 0;
        while ((pos = text.find("\"DiffuseColor\"", pos)) != std::string::npos) {
            size_t eol = text.find('\n', pos);
            std::string line = text.substr(pos, eol == std::string::npos ? 120 : eol - pos);
            auto vals = parseFloatList(line);
            if (vals.size() >= 3) {
                Material m;
                m.name = "FBX_Material_" + std::to_string(result.scene.materials.size());
                m.baseColor = {vals[vals.size() - 3], vals[vals.size() - 2], vals[vals.size() - 1], 1.0f};
                result.scene.materials.push_back(std::move(m));
            }
            pos += 14;
        }
        // Detect LimbNode count
        pos = 0;
        while ((pos = text.find("\"LimbNode\"", pos)) != std::string::npos) {
            result.scene.boneCount++;
            pos += 10;
        }
    }

    if (result.scene.materials.empty()) result.scene.materials.push_back(Material{});
    if (result.scene.meshes.empty()) {
        result.error = "No Geometry meshes found in FBX ASCII file.";
        return result;
    }
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

} // namespace

ParseResult parseFbx(const uint8_t* data, size_t size, LoadMode mode) {
    if (!data || size < 16) {
        ParseResult r;
        r.error = "FBX file is too short.";
        return r;
    }
    const bool isBinary = (size >= 27 && std::memcmp(data, "Kaydara FBX Binary  \0", 21) == 0);
    if (isBinary) return parseFbxBinary(data, size, mode);
    return parseFbxAscii(std::string(reinterpret_cast<const char*>(data), size), mode);
}

// =========================================================================
// 3. Microsoft DirectX .x — Text AND Binary token stream via header sniff
// =========================================================================
namespace {

enum class XTokType { Eof, Ident, Str, Int, Float, LBrace, RBrace, Semi, Comma };

struct XTok {
    XTokType type = XTokType::Eof;
    std::string s;
    int64_t i = 0;
    double d = 0.0;
};

bool tokenizeDirectXXText(const char* p, const char* end, std::vector<XTok>& out) {
    while (p < end) {
        while (p < end && std::isspace(static_cast<unsigned char>(*p))) ++p;
        if (p >= end) break;
        if (*p == '#' || (*p == '/' && p + 1 < end && p[1] == '/')) {
            while (p < end && *p != '\n') ++p;
            continue;
        }
        if (*p == '{') { out.push_back({XTokType::LBrace, "{", 0, 0}); ++p; continue; }
        if (*p == '}') { out.push_back({XTokType::RBrace, "}", 0, 0}); ++p; continue; }
        if (*p == ';') { out.push_back({XTokType::Semi, ";", 0, 0}); ++p; continue; }
        if (*p == ',') { out.push_back({XTokType::Comma, ",", 0, 0}); ++p; continue; }
        if (*p == '"') {
            ++p;
            const char* s = p;
            while (p < end && *p != '"') ++p;
            out.push_back({XTokType::Str, std::string(s, static_cast<size_t>(p - s)), 0, 0});
            if (p < end) ++p;
            continue;
        }
        if (*p == '-' || *p == '+' || std::isdigit(static_cast<unsigned char>(*p)) || *p == '.') {
            const char* s = p;
            bool isFloat = false;
            if (*p == '-' || *p == '+') ++p;
            while (p < end && std::isdigit(static_cast<unsigned char>(*p))) ++p;
            if (p < end && *p == '.') { isFloat = true; ++p; while (p < end && std::isdigit(static_cast<unsigned char>(*p))) ++p; }
            if (p < end && (*p == 'e' || *p == 'E')) {
                isFloat = true; ++p;
                if (p < end && (*p == '+' || *p == '-')) ++p;
                while (p < end && std::isdigit(static_cast<unsigned char>(*p))) ++p;
            }
            std::string num(s, static_cast<size_t>(p - s));
            if (isFloat) out.push_back({XTokType::Float, num, 0, std::strtod(num.c_str(), nullptr)});
            else {
                long long v = std::strtoll(num.c_str(), nullptr, 10);
                out.push_back({XTokType::Int, num, v, static_cast<double>(v)});
            }
            continue;
        }
        if (std::isalpha(static_cast<unsigned char>(*p)) || *p == '_') {
            const char* s = p;
            while (p < end && (std::isalnum(static_cast<unsigned char>(*p)) || *p == '_' || *p == '-')) ++p;
            out.push_back({XTokType::Ident, std::string(s, static_cast<size_t>(p - s)), 0, 0});
            continue;
        }
        ++p;
    }
    out.push_back({XTokType::Eof, "", 0, 0});
    return true;
}

bool tokenizeDirectXXBinary(const uint8_t* p, const uint8_t* end, bool float64, std::vector<XTok>& out) {
    while (p + 2 <= end) {
        const uint16_t tok = rdU16LE(p);
        p += 2;
        switch (tok) {
            case 1: { // NAME
                if (p + 4 > end) return true;
                uint32_t len = rdU32LE(p); p += 4;
                if (p + len > end) return true;
                out.push_back({XTokType::Ident, std::string(reinterpret_cast<const char*>(p), len), 0, 0});
                p += len;
                break;
            }
            case 2: { // STRING
                if (p + 4 > end) return true;
                uint32_t len = rdU32LE(p); p += 4;
                if (p + len > end) return true;
                out.push_back({XTokType::Str, std::string(reinterpret_cast<const char*>(p), len), 0, 0});
                p += len;
                if (p + 2 <= end) {
                    uint16_t term = rdU16LE(p);
                    if (term == 0x14 || term == 0x15) p += 2;
                }
                break;
            }
            case 3: { // INTEGER
                if (p + 4 > end) return true;
                int32_t v = rdI32LE(p); p += 4;
                out.push_back({XTokType::Int, "", v, static_cast<double>(v)});
                break;
            }
            case 5: { // GUID (16 bytes)
                if (p + 16 > end) return true;
                p += 16;
                break;
            }
            case 6: { // INTEGER_LIST
                if (p + 4 > end) return true;
                uint32_t cnt = rdU32LE(p); p += 4;
                for (uint32_t i = 0; i < cnt && p + 4 <= end; ++i) {
                    int32_t v = rdI32LE(p); p += 4;
                    out.push_back({XTokType::Int, "", v, static_cast<double>(v)});
                }
                break;
            }
            case 7: { // FLOAT_LIST
                if (p + 4 > end) return true;
                uint32_t cnt = rdU32LE(p); p += 4;
                const size_t step = float64 ? 8 : 4;
                for (uint32_t i = 0; i < cnt && p + step <= end; ++i) {
                    double v = float64 ? rdF64LE(p) : static_cast<double>(rdF32LE(p));
                    p += step;
                    out.push_back({XTokType::Float, "", static_cast<int64_t>(v), v});
                }
                break;
            }
            case 10: out.push_back({XTokType::LBrace, "{", 0, 0}); break;
            case 11: out.push_back({XTokType::RBrace, "}", 0, 0}); break;
            case 19: out.push_back({XTokType::Comma, ",", 0, 0}); break;
            case 20: out.push_back({XTokType::Semi, ";", 0, 0}); break;
            case 40: out.push_back({XTokType::Ident, "template", 0, 0}); break;
            default: break;
        }
    }
    out.push_back({XTokType::Eof, "", 0, 0});
    return true;
}

double nextNum(const std::vector<XTok>& toks, size_t& i) {
    while (i < toks.size() && (toks[i].type == XTokType::Comma || toks[i].type == XTokType::Semi)) ++i;
    if (i < toks.size() && (toks[i].type == XTokType::Float || toks[i].type == XTokType::Int)) {
        return toks[i++].d;
    }
    return 0.0;
}

int64_t nextInt(const std::vector<XTok>& toks, size_t& i) {
    while (i < toks.size() && (toks[i].type == XTokType::Comma || toks[i].type == XTokType::Semi)) ++i;
    if (i < toks.size() && (toks[i].type == XTokType::Int || toks[i].type == XTokType::Float)) {
        return toks[i++].i;
    }
    return 0;
}

void skipBraceBlock(const std::vector<XTok>& toks, size_t& i) {
    if (i >= toks.size() || toks[i].type != XTokType::LBrace) return;
    int depth = 1;
    ++i;
    while (i < toks.size() && depth > 0) {
        if (toks[i].type == XTokType::LBrace) depth++;
        else if (toks[i].type == XTokType::RBrace) depth--;
        ++i;
    }
}

void parseDirectXXMesh(const std::vector<XTok>& toks, size_t& i, Scene& scene, LoadMode mode, const std::string& meshName) {
    const int64_t vCount = nextInt(toks, i);
    if (vCount <= 0) { skipBraceBlock(toks, i); return; }
    std::vector<Vec3> positions(static_cast<size_t>(vCount));
    for (int64_t v = 0; v < vCount; ++v) {
        float x = static_cast<float>(nextNum(toks, i));
        float y = static_cast<float>(nextNum(toks, i));
        float z = static_cast<float>(nextNum(toks, i));
        positions[static_cast<size_t>(v)] = {x, y, z};
    }

    const int64_t fCount = nextInt(toks, i);
    std::vector<std::vector<uint32_t>> faces;
    faces.reserve(static_cast<size_t>(std::max<int64_t>(0, fCount)));
    for (int64_t f = 0; f < fCount; ++f) {
        int64_t n = nextInt(toks, i);
        std::vector<uint32_t> face;
        for (int64_t k = 0; k < n; ++k) {
            int64_t idx = nextInt(toks, i);
            if (idx >= 0 && idx < vCount) face.push_back(static_cast<uint32_t>(idx));
        }
        if (face.size() >= 3) faces.push_back(std::move(face));
    }

    std::vector<Vec3> normals;
    std::vector<Vec2> uvs;
    std::vector<Vec3> colors(positions.size(), {1, 1, 1});
    bool hasNormals = false, hasUVs = false, hasColors = false;
    std::vector<int> faceMats;

    while (i < toks.size() && toks[i].type != XTokType::RBrace) {
        if (toks[i].type == XTokType::Ident) {
            std::string kw = toks[i++].s;
            if (i < toks.size() && toks[i].type == XTokType::Ident) ++i; // optional block name
            if (i < toks.size() && toks[i].type == XTokType::LBrace) {
                ++i;
                if (mode == LoadMode::Full && kw == "MeshNormals") {
                    int64_t nc = nextInt(toks, i);
                    normals.resize(static_cast<size_t>(std::max<int64_t>(0, nc)));
                    for (int64_t k = 0; k < nc; ++k) {
                        normals[k] = norm3({static_cast<float>(nextNum(toks, i)), static_cast<float>(nextNum(toks, i)), static_cast<float>(nextNum(toks, i))});
                    }
                    hasNormals = !normals.empty();
                    while (i < toks.size() && toks[i].type != XTokType::RBrace) ++i;
                    if (i < toks.size()) ++i;
                } else if (mode == LoadMode::Full && kw == "MeshTextureCoords") {
                    int64_t tc = nextInt(toks, i);
                    uvs.resize(static_cast<size_t>(std::max<int64_t>(0, tc)));
                    for (int64_t k = 0; k < tc; ++k) {
                        float u = static_cast<float>(nextNum(toks, i));
                        float v = static_cast<float>(nextNum(toks, i));
                        uvs[k] = {u, v};
                    }
                    hasUVs = !uvs.empty();
                    while (i < toks.size() && toks[i].type != XTokType::RBrace) ++i;
                    if (i < toks.size()) ++i;
                } else if (mode == LoadMode::Full && kw == "MeshVertexColors") {
                    int64_t cc = nextInt(toks, i);
                    for (int64_t k = 0; k < cc; ++k) {
                        int64_t idx = nextInt(toks, i);
                        float r = static_cast<float>(nextNum(toks, i));
                        float g = static_cast<float>(nextNum(toks, i));
                        float b = static_cast<float>(nextNum(toks, i));
                        (void)nextNum(toks, i); // alpha
                        if (idx >= 0 && static_cast<size_t>(idx) < colors.size()) colors[idx] = {r, g, b};
                    }
                    hasColors = (cc > 0);
                    while (i < toks.size() && toks[i].type != XTokType::RBrace) ++i;
                    if (i < toks.size()) ++i;
                } else if (mode == LoadMode::Full && kw == "MeshMaterialList") {
                    int64_t nMats = nextInt(toks, i);
                    int64_t nFaces = nextInt(toks, i);
                    const int matBase = static_cast<int>(scene.materials.size());
                    for (int64_t f = 0; f < nFaces; ++f) faceMats.push_back(matBase + static_cast<int>(nextInt(toks, i)));
                    while (i < toks.size() && toks[i].type != XTokType::RBrace) {
                        if (toks[i].type == XTokType::Ident && toks[i].s == "Material") {
                            ++i;
                            if (i < toks.size() && toks[i].type == XTokType::Ident) ++i;
                            if (i < toks.size() && toks[i].type == XTokType::LBrace) {
                                ++i;
                                Material m;
                                m.name = "X_Material_" + std::to_string(scene.materials.size());
                                m.baseColor = {
                                    static_cast<float>(nextNum(toks, i)),
                                    static_cast<float>(nextNum(toks, i)),
                                    static_cast<float>(nextNum(toks, i)),
                                    static_cast<float>(nextNum(toks, i))
                                };
                                float power = static_cast<float>(nextNum(toks, i));
                                m.roughness = std::clamp(1.0f - std::sqrt(std::max(0.0f, power) / 100.0f), 0.08f, 1.0f);
                                (void)nextNum(toks, i); (void)nextNum(toks, i); (void)nextNum(toks, i); // spec
                                m.emissive = {static_cast<float>(nextNum(toks, i)), static_cast<float>(nextNum(toks, i)), static_cast<float>(nextNum(toks, i))};
                                while (i < toks.size() && toks[i].type != XTokType::RBrace) {
                                    if (toks[i].type == XTokType::Ident && toks[i].s == "TextureFilename") {
                                        ++i;
                                        if (i < toks.size() && toks[i].type == XTokType::LBrace) {
                                            ++i;
                                            if (i < toks.size() && toks[i].type == XTokType::Str) {
                                                m.baseColorTextureRef = toks[i].s;
                                                addExternalTexRef(scene, toks[i].s);
                                            }
                                            while (i < toks.size() && toks[i].type != XTokType::RBrace) ++i;
                                            if (i < toks.size()) ++i;
                                        }
                                    } else {
                                        ++i;
                                    }
                                }
                                if (i < toks.size()) ++i;
                                scene.materials.push_back(std::move(m));
                            }
                        } else {
                            ++i;
                        }
                    }
                    (void)nMats;
                    if (i < toks.size()) ++i;
                } else {
                    int depth = 1;
                    while (i < toks.size() && depth > 0) {
                        if (toks[i].type == XTokType::LBrace) depth++;
                        else if (toks[i].type == XTokType::RBrace) depth--;
                        ++i;
                    }
                }
            }
        } else {
            ++i;
        }
    }
    if (i < toks.size() && toks[i].type == XTokType::RBrace) ++i;

    Mesh mesh;
    mesh.name = meshName;
    mesh.hasNormals = hasNormals && normals.size() == positions.size();
    mesh.hasUVs = hasUVs && uvs.size() == positions.size();
    mesh.hasVertexColors = hasColors;
    mesh.vertices.resize(positions.size());
    for (size_t v = 0; v < positions.size(); ++v) {
        mesh.vertices[v].position = positions[v];
        if (mesh.hasNormals) mesh.vertices[v].normal = normals[v];
        if (mesh.hasUVs) mesh.vertices[v].uv = uvs[v];
        mesh.vertices[v].color = colors[v];
    }
    for (size_t f = 0; f < faces.size(); ++f) {
        const auto& face = faces[f];
        if (f == 0 && !faceMats.empty() && !scene.materials.empty()) {
            mesh.materialIndex = std::clamp(faceMats[0], 0, static_cast<int>(scene.materials.size()) - 1);
        }
        for (size_t k = 1; k + 1 < face.size(); ++k) {
            mesh.indices.push_back(face[0]);
            mesh.indices.push_back(face[k]);
            mesh.indices.push_back(face[k + 1]);
        }
    }
    if (!mesh.indices.empty()) scene.meshes.push_back(std::move(mesh));
}

} // namespace

ParseResult parseDirectXX(const uint8_t* data, size_t size, LoadMode mode) {
    ParseResult result;
    result.scene.loadMode = mode;
    if (!data || size < 16 || std::memcmp(data, "xof ", 4) != 0) {
        result.error = "Invalid DirectX .x magic header (expected 'xof ').";
        return result;
    }

    const std::string ver(reinterpret_cast<const char*>(data + 4), 4);
    const std::string fmt(reinterpret_cast<const char*>(data + 8), 4);
    const std::string fsz(reinterpret_cast<const char*>(data + 12), 4);
    const bool isBin = (fmt.rfind("bin", 0) == 0);
    const bool isZip = (fmt == "tzip" || fmt == "bzip");
    const bool float64 = (fsz == "0064");

    result.scene.formatLabel = std::string("DirectX .x (") + (isBin ? "Binary " : (isZip ? "Compressed " : "Text ")) +
        ver + (mode == LoadMode::FastGeometry ? " · Fast)" : " · Full)");

    if (isZip) {
        result.error = "MSZip-compressed DirectX .x (" + fmt + ") requires a dedicated MSZip decoder; export as uncompressed txt/bin .x or open externally.";
        return result;
    }

    std::vector<XTok> toks;
    if (isBin) tokenizeDirectXXBinary(data + 16, data + size, float64, toks);
    else tokenizeDirectXXText(reinterpret_cast<const char*>(data + 16), reinterpret_cast<const char*>(data + size), toks);

    size_t i = 0;
    int meshCounter = 0;
    while (i < toks.size() && toks[i].type != XTokType::Eof) {
        if (toks[i].type == XTokType::Ident && toks[i].s == "template") {
            while (i < toks.size() && toks[i].type != XTokType::LBrace) ++i;
            skipBraceBlock(toks, i);
            continue;
        }
        if (toks[i].type == XTokType::Ident && toks[i].s == "Mesh") {
            ++i;
            std::string name = "X_Mesh_" + std::to_string(++meshCounter);
            if (i < toks.size() && toks[i].type == XTokType::Ident) name = toks[i++].s;
            if (i < toks.size() && toks[i].type == XTokType::LBrace) {
                ++i;
                parseDirectXXMesh(toks, i, result.scene, mode, name);
            }
            continue;
        }
        if (mode == LoadMode::Full && toks[i].type == XTokType::Ident && toks[i].s == "Frame") {
            result.scene.boneCount++;
            ++i;
            continue;
        }
        if (mode == LoadMode::Full && toks[i].type == XTokType::Ident && toks[i].s == "AnimationSet") {
            AnimationClip clip;
            ++i;
            clip.name = (i < toks.size() && toks[i].type == XTokType::Ident) ? toks[i++].s : "X_AnimationSet";
            clip.duration = 1.0f;
            result.scene.animations.push_back(std::move(clip));
            continue;
        }
        ++i;
    }

    if (result.scene.materials.empty()) result.scene.materials.push_back(Material{});
    if (result.scene.meshes.empty()) {
        result.error = "No Mesh blocks found in DirectX .x file.";
        return result;
    }
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

// =========================================================================
// 4. Autodesk 3D Studio (.3ds) binary chunk parser
// =========================================================================
namespace {

std::string readCStringBounded(const uint8_t* data, size_t& pos, size_t end) {
    const size_t start = pos;
    while (pos < end && data[pos] != 0) ++pos;
    std::string s(reinterpret_cast<const char*>(data + start), pos - start);
    if (pos < end) ++pos;
    return s;
}

bool read3dsColorChunk(const uint8_t* data, size_t start, size_t end, Vec3& outColor) {
    size_t pos = start;
    while (pos + 6 <= end) {
        uint16_t id = rdU16LE(data + pos);
        uint32_t len = rdU32LE(data + pos + 2);
        if (len < 6 || pos + len > end) break;
        if (id == 0x0010 && len >= 18) { // float RGB
            outColor = {rdF32LE(data + pos + 6), rdF32LE(data + pos + 10), rdF32LE(data + pos + 14)};
            return true;
        }
        if (id == 0x0011 && len >= 9) { // byte RGB
            outColor = {data[pos + 6] / 255.0f, data[pos + 7] / 255.0f, data[pos + 8] / 255.0f};
            return true;
        }
        pos += len;
    }
    return false;
}

void parse3dsChunks(
    const uint8_t* data,
    size_t start,
    size_t end,
    Scene& scene,
    LoadMode mode,
    std::string& currentObjName,
    std::unordered_map<std::string, int>& matByName,
    Mesh& skel,
    std::vector<Vec3>& pivots
) {
    size_t pos = start;
    while (pos + 6 <= end) {
        const uint16_t id = rdU16LE(data + pos);
        const uint32_t len = rdU32LE(data + pos + 2);
        if (len < 6 || pos + len > end) break;
        const size_t body = pos + 6;
        const size_t cend = pos + len;

        switch (id) {
            case 0x4D4D: // MAIN3DS
            case 0x3D3D: // EDIT3DS
            case 0xB000: // KEYF3DS
            case 0xB002: // OBJECT_NODE_TAG
                parse3dsChunks(data, body, cend, scene, mode, currentObjName, matByName, skel, pivots);
                break;

            case 0x4000: { // EDIT_OBJECT
                size_t p = body;
                currentObjName = readCStringBounded(data, p, cend);
                parse3dsChunks(data, p, cend, scene, mode, currentObjName, matByName, skel, pivots);
                break;
            }

            case 0x4100: { // OBJ_TRIMESH
                Mesh mesh;
                mesh.name = currentObjName.empty() ? ("3DS_Mesh_" + std::to_string(scene.meshes.size())) : currentObjName;
                size_t p = body;
                while (p + 6 <= cend) {
                    uint16_t sid = rdU16LE(data + p);
                    uint32_t slen = rdU32LE(data + p + 2);
                    if (slen < 6 || p + slen > cend) break;
                    size_t sb = p + 6;
                    size_t se = p + slen;
                    if (sid == 0x4110 && sb + 2 <= se) { // TRI_VERTEXL
                        uint16_t cnt = rdU16LE(data + sb);
                        sb += 2;
                        mesh.vertices.resize(cnt);
                        for (uint16_t i = 0; i < cnt && sb + 12 <= se; ++i) {
                            // 3DS is Z-up -> convert to Y-up
                            float x = rdF32LE(data + sb);
                            float y = rdF32LE(data + sb + 4);
                            float z = rdF32LE(data + sb + 8);
                            mesh.vertices[i].position = {x, z, -y};
                            sb += 12;
                        }
                    } else if (sid == 0x4120 && sb + 2 <= se) { // TRI_FACEL1
                        uint16_t fcnt = rdU16LE(data + sb);
                        sb += 2;
                        mesh.indices.reserve(static_cast<size_t>(fcnt) * 3);
                        for (uint16_t f = 0; f < fcnt && sb + 8 <= se; ++f) {
                            uint16_t a = rdU16LE(data + sb);
                            uint16_t b = rdU16LE(data + sb + 2);
                            uint16_t c = rdU16LE(data + sb + 4);
                            sb += 8; // skip flags
                            if (a < mesh.vertices.size() && b < mesh.vertices.size() && c < mesh.vertices.size()) {
                                mesh.indices.push_back(a);
                                mesh.indices.push_back(b);
                                mesh.indices.push_back(c);
                            }
                        }
                        // Sub-chunks like 0x4130 material group
                        if (mode == LoadMode::Full) {
                            while (sb + 6 <= se) {
                                uint16_t mid = rdU16LE(data + sb);
                                uint32_t mlen = rdU32LE(data + sb + 2);
                                if (mlen < 6 || sb + mlen > se) break;
                                if (mid == 0x4130) {
                                    size_t mp = sb + 6;
                                    std::string mname = readCStringBounded(data, mp, sb + mlen);
                                    auto it = matByName.find(mname);
                                    if (it != matByName.end()) mesh.materialIndex = it->second;
                                }
                                sb += mlen;
                            }
                        }
                    } else if (mode == LoadMode::Full && sid == 0x4140 && sb + 2 <= se) { // TRI_MAPPINGCOORS
                        uint16_t cnt = rdU16LE(data + sb);
                        sb += 2;
                        const size_t n = std::min(static_cast<size_t>(cnt), mesh.vertices.size());
                        for (size_t i = 0; i < n && sb + 8 <= se; ++i) {
                            float u = rdF32LE(data + sb);
                            float v = rdF32LE(data + sb + 4);
                            mesh.vertices[i].uv = {u, 1.0f - v};
                            sb += 8;
                        }
                        mesh.hasUVs = (n > 0);
                    }
                    p += slen;
                }
                if (!mesh.indices.empty()) scene.meshes.push_back(std::move(mesh));
                break;
            }

            case 0xAFFF: { // EDIT_MATERIAL
                if (mode != LoadMode::Full) break;
                Material mat;
                mat.name = "3DS_Material_" + std::to_string(scene.materials.size());
                size_t p = body;
                while (p + 6 <= cend) {
                    uint16_t mid = rdU16LE(data + p);
                    uint32_t mlen = rdU32LE(data + p + 2);
                    if (mlen < 6 || p + mlen > cend) break;
                    size_t mb = p + 6;
                    size_t me = p + mlen;
                    if (mid == 0xA000) {
                        mat.name = readCStringBounded(data, mb, me);
                    } else if (mid == 0xA020) {
                        Vec3 c;
                        if (read3dsColorChunk(data, mb, me, c)) mat.baseColor = {c.x, c.y, c.z, mat.baseColor.w};
                    } else if (mid == 0xA200) { // MAT_TEXMAP
                        size_t tp = mb;
                        while (tp + 6 <= me) {
                            uint16_t tid = rdU16LE(data + tp);
                            uint32_t tlen = rdU32LE(data + tp + 2);
                            if (tlen < 6 || tp + tlen > me) break;
                            if (tid == 0xA300) {
                                size_t np = tp + 6;
                                std::string fname = readCStringBounded(data, np, tp + tlen);
                                if (!fname.empty()) {
                                    mat.baseColorTextureRef = fname;
                                    addExternalTexRef(scene, fname);
                                }
                            }
                            tp += tlen;
                        }
                    }
                    p += mlen;
                }
                matByName[mat.name] = static_cast<int>(scene.materials.size());
                scene.materials.push_back(std::move(mat));
                break;
            }

            case 0xB013: { // PIVOT
                if (mode == LoadMode::Full && body + 12 <= cend) {
                    Vec3 pv{rdF32LE(data + body), rdF32LE(data + body + 8), -rdF32LE(data + body + 4)};
                    if (!pivots.empty()) pushBoneSegment(skel, pivots.back(), pv);
                    pivots.push_back(pv);
                    scene.boneCount++;
                }
                break;
            }

            default: break;
        }
        pos = cend;
    }
}

} // namespace

ParseResult parse3ds(const uint8_t* data, size_t size, LoadMode mode) {
    ParseResult result;
    result.scene.loadMode = mode;
    result.scene.formatLabel = (mode == LoadMode::FastGeometry) ? "3DS (Fast Geometry)" : "3DS (Full)";
    if (!data || size < 12 || rdU16LE(data) != 0x4D4D) {
        result.error = "Invalid .3ds magic header (expected 0x4D4D).";
        return result;
    }

    std::string objName;
    std::unordered_map<std::string, int> matByName;
    Mesh skel;
    skel.name = "3DS_Hierarchy";
    skel.isLineList = true;
    skel.isSkeleton = true;
    skel.hasVertexColors = true;
    std::vector<Vec3> pivots;

    // Materials may appear before or after meshes, so parse into a two-pass friendly order:
    parse3dsChunks(data, 0, size, result.scene, mode, objName, matByName, skel, pivots);

    if (mode == LoadMode::Full && !skel.indices.empty()) {
        result.scene.hasSkeleton = true;
        result.scene.meshes.push_back(std::move(skel));
    }
    if (result.scene.materials.empty()) result.scene.materials.push_back(Material{});
    if (result.scene.meshes.empty()) {
        result.error = "No triangle meshes found in .3ds file.";
        return result;
    }
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

// =========================================================================
// 5. LightWave Object (.lwo) — IFF FORM supporting LWO2 and legacy LWOB
// =========================================================================
namespace {

uint32_t readLwoVX(const uint8_t* p, size_t& off, size_t end) {
    if (off + 2 > end) return 0;
    if (p[off] == 0xFF && off + 4 <= end) {
        uint32_t v = ((static_cast<uint32_t>(p[off + 1]) << 16) |
                      (static_cast<uint32_t>(p[off + 2]) << 8) |
                      static_cast<uint32_t>(p[off + 3]));
        off += 4;
        return v;
    }
    uint32_t v = rdU16BE(p + off);
    off += 2;
    return v;
}

std::string readLwoS0(const uint8_t* p, size_t& off, size_t end) {
    size_t start = off;
    while (off < end && p[off] != 0) ++off;
    std::string s(reinterpret_cast<const char*>(p + start), off - start);
    if (off < end) ++off;
    if ((off - start) & 1) { if (off < end) ++off; } // IFF even padding
    return s;
}

} // namespace

ParseResult parseLwo(const uint8_t* data, size_t size, LoadMode mode) {
    ParseResult result;
    result.scene.loadMode = mode;
    if (!data || size < 12 || std::memcmp(data, "FORM", 4) != 0) {
        result.error = "Invalid .lwo IFF FORM header.";
        return result;
    }
    const std::string formType(reinterpret_cast<const char*>(data + 8), 4);
    const bool isLwo2 = (formType == "LWO2");
    const bool isLwob = (formType == "LWOB");
    if (!isLwo2 && !isLwob) {
        result.error = "Unsupported LightWave FORM type: " + formType + " (expected LWO2 or LWOB).";
        return result;
    }

    result.scene.formatLabel = formType + (mode == LoadMode::FastGeometry ? " (Fast Geometry)" : " (Full)");

    std::vector<Vec3> positions;
    std::vector<std::vector<uint32_t>> polygons;
    std::vector<Vec2> uvs;
    std::vector<Vec3> vcolors;
    bool hasUVs = false, hasColors = false;
    std::vector<std::string> tags;
    std::vector<uint16_t> polySurfIdx;
    std::unordered_map<std::string, int> surfMatIdx;

    size_t pos = 12;
    while (pos + 8 <= size) {
        const std::string id(reinterpret_cast<const char*>(data + pos), 4);
        const uint32_t len = rdU32BE(data + pos + 4);
        const size_t body = pos + 8;
        if (body + len > size) break;
        const size_t cend = body + len;

        if (id == "PNTS") {
            size_t p = body;
            while (p + 12 <= cend) {
                positions.push_back({rdF32BE(data + p), rdF32BE(data + p + 4), rdF32BE(data + p + 8)});
                p += 12;
            }
        } else if (id == "POLS") {
            size_t p = body;
            if (isLwo2) {
                if (p + 4 <= cend && std::memcmp(data + p, "FACE", 4) == 0) {
                    p += 4;
                    while (p + 2 <= cend) {
                        uint16_t n = rdU16BE(data + p) & 0x03FFU;
                        p += 2;
                        std::vector<uint32_t> poly;
                        for (uint16_t k = 0; k < n && p < cend; ++k) {
                            uint32_t vi = readLwoVX(data, p, cend);
                            if (vi < positions.size()) poly.push_back(vi);
                        }
                        if (poly.size() >= 3) polygons.push_back(std::move(poly));
                    }
                }
            } else { // LWOB
                while (p + 2 <= cend) {
                    uint16_t n = rdU16BE(data + p);
                    p += 2;
                    std::vector<uint32_t> poly;
                    for (uint16_t k = 0; k < n && p + 2 <= cend; ++k) {
                        uint16_t vi = rdU16BE(data + p);
                        p += 2;
                        if (vi < positions.size()) poly.push_back(vi);
                    }
                    int16_t surfRef = 0;
                    if (p + 2 <= cend) {
                        surfRef = static_cast<int16_t>(rdU16BE(data + p));
                        p += 2;
                        if (surfRef < 0) p += 2; // detail polygon count
                    }
                    if (poly.size() >= 3) polygons.push_back(std::move(poly));
                }
            }
        } else if (mode == LoadMode::Full && id == "TAGS") {
            size_t p = body;
            while (p < cend) tags.push_back(readLwoS0(data, p, cend));
        } else if (mode == LoadMode::Full && id == "PTAG" && isLwo2) {
            if (body + 4 <= cend && std::memcmp(data + body, "SURF", 4) == 0) {
                size_t p = body + 4;
                while (p + 4 <= cend) {
                    uint32_t polyIdx = readLwoVX(data, p, cend);
                    if (p + 2 > cend) break;
                    uint16_t tagIdx = rdU16BE(data + p); p += 2;
                    if (polyIdx >= polySurfIdx.size()) polySurfIdx.resize(polyIdx + 1, 0);
                    polySurfIdx[polyIdx] = tagIdx;
                }
            }
        } else if (mode == LoadMode::Full && id == "VMAP" && isLwo2 && body + 6 <= cend) {
            const std::string vtype(reinterpret_cast<const char*>(data + body), 4);
            const uint16_t dim = rdU16BE(data + body + 4);
            size_t p = body + 6;
            (void)readLwoS0(data, p, cend); // map name
            if (vtype == "TXUV" && dim >= 2) {
                if (uvs.size() < positions.size()) uvs.resize(positions.size(), {0, 0});
                while (p + 2 + dim * 4 <= cend) {
                    uint32_t vi = readLwoVX(data, p, cend);
                    float u = rdF32BE(data + p);
                    float v = rdF32BE(data + p + 4);
                    p += dim * 4;
                    if (vi < uvs.size()) { uvs[vi] = {u, 1.0f - v}; hasUVs = true; }
                }
            } else if ((vtype == "RGB " || vtype == "RGBA") && dim >= 3) {
                if (vcolors.size() < positions.size()) vcolors.resize(positions.size(), {1, 1, 1});
                while (p + 2 + dim * 4 <= cend) {
                    uint32_t vi = readLwoVX(data, p, cend);
                    float r = rdF32BE(data + p);
                    float g = rdF32BE(data + p + 4);
                    float b = rdF32BE(data + p + 8);
                    p += dim * 4;
                    if (vi < vcolors.size()) { vcolors[vi] = {r, g, b}; hasColors = true; }
                }
            }
        } else if (mode == LoadMode::Full && id == "CLIP" && isLwo2 && body + 4 <= cend) {
            size_t p = body + 4;
            while (p + 6 <= cend) {
                std::string sid(reinterpret_cast<const char*>(data + p), 4);
                uint16_t slen = rdU16BE(data + p + 4);
                p += 6;
                if (p + slen > cend) break;
                if (sid == "STIL") {
                    size_t sp = p;
                    std::string fname = readLwoS0(data, sp, p + slen);
                    if (!fname.empty()) addExternalTexRef(result.scene, fname);
                }
                p += slen + (slen & 1);
            }
        } else if (mode == LoadMode::Full && id == "SURF") {
            size_t p = body;
            Material m;
            m.name = readLwoS0(data, p, cend);
            if (isLwo2 && p < cend) (void)readLwoS0(data, p, cend); // source name
            while (p + 6 <= cend) {
                std::string sid(reinterpret_cast<const char*>(data + p), 4);
                uint16_t slen = rdU16BE(data + p + 4);
                p += 6;
                if (p + slen > cend) break;
                if (sid == "COLR") {
                    if (isLwo2 && slen >= 12) m.baseColor = {rdF32BE(data + p), rdF32BE(data + p + 4), rdF32BE(data + p + 8), 1.0f};
                    else if (isLwob && slen >= 3) m.baseColor = {data[p] / 255.0f, data[p + 1] / 255.0f, data[p + 2] / 255.0f, 1.0f};
                } else if (sid == "SPEC" && isLwo2 && slen >= 4) {
                    m.metallic = std::clamp(rdF32BE(data + p), 0.0f, 1.0f);
                } else if (sid == "GLOS" && isLwo2 && slen >= 4) {
                    m.roughness = std::clamp(1.0f - rdF32BE(data + p), 0.08f, 1.0f);
                } else if (sid == "TIMG" && slen > 0) {
                    size_t sp = p;
                    std::string fname = readLwoS0(data, sp, p + slen);
                    if (!fname.empty() && fname != "(none)") {
                        m.baseColorTextureRef = fname;
                        addExternalTexRef(result.scene, fname);
                    }
                }
                p += slen + (slen & 1);
            }
            surfMatIdx[m.name] = static_cast<int>(result.scene.materials.size());
            result.scene.materials.push_back(std::move(m));
        }

        pos = cend + (len & 1);
    }

    if (result.scene.materials.empty()) result.scene.materials.push_back(Material{});

    Mesh mesh;
    mesh.name = formType + "_Model";
    mesh.hasUVs = hasUVs;
    mesh.hasVertexColors = hasColors;
    mesh.vertices.resize(positions.size());
    for (size_t i = 0; i < positions.size(); ++i) {
        mesh.vertices[i].position = positions[i];
        if (hasUVs && i < uvs.size()) mesh.vertices[i].uv = uvs[i];
        if (hasColors && i < vcolors.size()) mesh.vertices[i].color = vcolors[i];
    }
    for (size_t pi = 0; pi < polygons.size(); ++pi) {
        const auto& poly = polygons[pi];
        if (pi == 0 && mode == LoadMode::Full && pi < polySurfIdx.size()) {
            uint16_t t = polySurfIdx[pi];
            if (t < tags.size()) {
                auto sit = surfMatIdx.find(tags[t]);
                if (sit != surfMatIdx.end()) mesh.materialIndex = sit->second;
            }
        }
        for (size_t k = 1; k + 1 < poly.size(); ++k) {
            mesh.indices.push_back(poly[0]);
            mesh.indices.push_back(poly[k]);
            mesh.indices.push_back(poly[k + 1]);
        }
    }

    if (mesh.indices.empty()) {
        result.error = "No polygon faces found in LightWave .lwo file.";
        return result;
    }
    result.scene.meshes.push_back(std::move(mesh));
    finalizeScene(result.scene);
    result.ok = true;
    return result;
}

// =========================================================================
// 6. Radiance RGBE HDR environment parser (.hdr)
// =========================================================================
HdriImage parseHdrRadiance(const uint8_t* data, size_t size) {
    HdriImage out;
    if (!data || size < 16) {
        out.error = "HDR file is too short.";
        return out;
    }

    const char* p = reinterpret_cast<const char*>(data);
    const char* end = p + size;
    if (std::strncmp(p, "#?RADIANCE", 10) != 0 && std::strncmp(p, "#?RGBE", 6) != 0) {
        out.error = "Missing #?RADIANCE or #?RGBE header.";
        return out;
    }

    // Read header lines until empty line
    while (p < end) {
        const char* lineStart = p;
        while (p < end && *p != '\n') ++p;
        std::string line(lineStart, static_cast<size_t>(p - lineStart));
        if (p < end) ++p;
        if (trimStr(line).empty()) break;
    }
    // Resolution line e.g. "-Y 512 +X 1024"
    const char* resStart = p;
    while (p < end && *p != '\n') ++p;
    std::string resLine(resStart, static_cast<size_t>(p - resStart));
    if (p < end) ++p;

    int w = 0, h = 0;
    std::istringstream rss(resLine);
    std::string a, c;
    int b = 0, d = 0;
    rss >> a >> b >> c >> d;
    if ((a == "-Y" || a == "+Y") && (c == "+X" || c == "-X")) {
        h = b; w = d;
    }
    if (w <= 0 || h <= 0 || w > 8192 || h > 4096) {
        out.error = "Invalid HDR resolution line.";
        return out;
    }

    out.width = w;
    out.height = h;
    out.rgb.assign(static_cast<size_t>(w) * static_cast<size_t>(h) * 3, 0.0f);

    std::vector<uint8_t> scanline(static_cast<size_t>(w) * 4);
    const uint8_t* ptr = reinterpret_cast<const uint8_t*>(p);
    const uint8_t* bend = data + size;

    auto rgbeToLinear = [](uint8_t r, uint8_t g, uint8_t bVal, uint8_t e, float* dst) {
        if (e == 0) { dst[0] = dst[1] = dst[2] = 0.0f; return; }
        const float f = std::ldexp(1.0f, static_cast<int>(e) - 136);
        dst[0] = r * f;
        dst[1] = g * f;
        dst[2] = bVal * f;
    };

    for (int y = 0; y < h; ++y) {
        if (ptr + 4 > bend) break;
        if (ptr[0] == 2 && ptr[1] == 2 && (ptr[2] & 0x80) == 0 && w >= 8 && w <= 0x7FFF) {
            const int sw = (static_cast<int>(ptr[2]) << 8) | ptr[3];
            if (sw != w) break;
            ptr += 4;
            // New-style per-channel RLE
            for (int ch = 0; ch < 4; ++ch) {
                int x = 0;
                while (x < w && ptr < bend) {
                    uint8_t code = *ptr++;
                    if (code > 128) {
                        int count = code - 128;
                        if (ptr >= bend || x + count > w) break;
                        uint8_t val = *ptr++;
                        for (int k = 0; k < count; ++k) scanline[(x + k) * 4 + ch] = val;
                        x += count;
                    } else {
                        int count = code;
                        if (ptr + count > bend || x + count > w) break;
                        for (int k = 0; k < count; ++k) scanline[(x + k) * 4 + ch] = *ptr++;
                        x += count;
                    }
                }
            }
        } else {
            const size_t bytes = static_cast<size_t>(w) * 4;
            if (ptr + bytes > bend) break;
            std::memcpy(scanline.data(), ptr, bytes);
            ptr += bytes;
        }
        float* row = out.rgb.data() + static_cast<size_t>(y) * static_cast<size_t>(w) * 3;
        for (int x = 0; x < w; ++x) {
            rgbeToLinear(scanline[x * 4], scanline[x * 4 + 1], scanline[x * 4 + 2], scanline[x * 4 + 3], row + x * 3);
        }
    }
    out.valid = true;
    return out;
}

} // namespace ump
