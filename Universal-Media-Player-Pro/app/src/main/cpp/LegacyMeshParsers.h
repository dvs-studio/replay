#pragma once

#include "SceneTypes.h"

#include <cstddef>
#include <cstdint>
#include <string>

namespace ump {

// Collada 1.4 / 1.5 XML parser (.dae)
ParseResult parseDae(const uint8_t* data, size_t size, LoadMode mode = LoadMode::Full);

// Autodesk FBX parser (.fbx) — auto-detects Binary (v7100-v7700+) vs ASCII
ParseResult parseFbx(const uint8_t* data, size_t size, LoadMode mode = LoadMode::Full);

// Microsoft DirectX .x parser (.x) — auto-detects Text vs Binary (detects tzip/bzip honestly)
ParseResult parseDirectXX(const uint8_t* data, size_t size, LoadMode mode = LoadMode::Full);

// Autodesk 3D Studio binary chunk parser (.3ds)
ParseResult parse3ds(const uint8_t* data, size_t size, LoadMode mode = LoadMode::Full);

// LightWave Object IFF FORM parser (.lwo) — auto-detects LWO2 vs legacy LWOB
ParseResult parseLwo(const uint8_t* data, size_t size, LoadMode mode = LoadMode::Full);

// Radiance RGBE HDR environment parser (.hdr)
HdriImage parseHdrRadiance(const uint8_t* data, size_t size);

} // namespace ump
