#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace ump {

// Self-contained RFC 1950 (zlib) + RFC 1951 (DEFLATE) decompressor.
// Used for binary FBX compressed array streams without adding external NDK libraries.
bool tinyInflateZlib(
    const uint8_t* src,
    size_t srcSize,
    std::vector<uint8_t>& out,
    size_t maxOutputHint,
    std::string& outError
);

bool tinyInflateRaw(
    const uint8_t* src,
    size_t srcSize,
    std::vector<uint8_t>& out,
    size_t maxOutputHint,
    std::string& outError
);

} // namespace ump
