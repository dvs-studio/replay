#pragma once

#include "SceneTypes.h"

#include <cstdint>
#include <string>
#include <vector>

namespace ump {

ParseResult parseModelByExtension(
    const std::string& extensionLower,
    const uint8_t* data,
    size_t size,
    const std::string& optionalMtlText = "",
    LoadMode loadMode = LoadMode::Full
);

ParseResult parseStl(const uint8_t* data, size_t size);
ParseResult parseObj(const std::string& objText, const std::string& mtlText = "");
ParseResult parsePlyAscii(const std::string& plyText);
ParseResult parsePly(const uint8_t* data, size_t size);
ParseResult parseGltfOrGlb(const uint8_t* data, size_t size, bool isGlb);
ParseResult parseBvh(const std::string& bvhText);

std::vector<Material> parseMtl(const std::string& mtlText, std::vector<std::string>& outTextureRefs);
void finalizeScene(Scene& scene);
void computeSmoothNormals(Mesh& mesh);

} // namespace ump
