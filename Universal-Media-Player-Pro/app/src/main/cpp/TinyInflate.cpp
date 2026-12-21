#include "TinyInflate.h"

#include <algorithm>
#include <array>
#include <cstring>

namespace ump {
namespace {

struct BitReader {
    const uint8_t* data = nullptr;
    size_t size = 0;
    size_t bytePos = 0;
    uint32_t bitBuf = 0;
    int bitCount = 0;

    void ensureBits(int n) {
        while (bitCount < n && bytePos < size) {
            bitBuf |= static_cast<uint32_t>(data[bytePos++]) << bitCount;
            bitCount += 8;
        }
    }

    bool readBits(int n, uint32_t& out) {
        if (n == 0) { out = 0; return true; }
        ensureBits(n);
        if (bitCount < n) return false;
        out = bitBuf & ((1U << n) - 1U);
        bitBuf >>= n;
        bitCount -= n;
        return true;
    }

    void alignByte() {
        const int drop = bitCount & 7;
        bitBuf >>= drop;
        bitCount -= drop;
    }

    bool readByteAligned(uint8_t& out) {
        alignByte();
        if (bitCount >= 8) {
            out = static_cast<uint8_t>(bitBuf & 0xFFU);
            bitBuf >>= 8;
            bitCount -= 8;
            return true;
        }
        if (bytePos >= size) return false;
        out = data[bytePos++];
        return true;
    }
};

struct HuffTable {
    static constexpr int kMaxBits = 15;
    std::array<int, kMaxBits + 1> count{};
    std::vector<int> symbols;

    bool build(const int* lengths, int numSyms) {
        count.fill(0);
        for (int i = 0; i < numSyms; ++i) {
            if (lengths[i] < 0 || lengths[i] > kMaxBits) return false;
            count[lengths[i]]++;
        }
        if (count[0] == numSyms) {
            symbols.clear();
            return true;
        }
        int left = 1;
        for (int bits = 1; bits <= kMaxBits; ++bits) {
            left <<= 1;
            left -= count[bits];
            if (left < 0) return false;
        }
        std::array<int, kMaxBits + 1> offsets{};
        for (int bits = 1; bits < kMaxBits; ++bits) {
            offsets[bits + 1] = offsets[bits] + count[bits];
        }
        symbols.assign(static_cast<size_t>(numSyms), 0);
        for (int sym = 0; sym < numSyms; ++sym) {
            const int len = lengths[sym];
            if (len != 0) {
                symbols[offsets[len]++] = sym;
            }
        }
        return true;
    }

    bool decode(BitReader& br, int& outSym) const {
        int code = 0;
        int first = 0;
        int index = 0;
        for (int len = 1; len <= kMaxBits; ++len) {
            uint32_t bit = 0;
            if (!br.readBits(1, bit)) return false;
            code |= static_cast<int>(bit);
            const int cnt = count[len];
            if (code - cnt < first) {
                const int pos = index + (code - first);
                if (pos < 0 || static_cast<size_t>(pos) >= symbols.size()) return false;
                outSym = symbols[pos];
                return true;
            }
            index += cnt;
            first += cnt;
            first <<= 1;
            code <<= 1;
        }
        return false;
    }
};

constexpr int kLengthBase[29] = {
    3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31,
    35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258
};
constexpr int kLengthExtra[29] = {
    0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2,
    3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0
};
constexpr int kDistBase[30] = {
    1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193,
    257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577
};
constexpr int kDistExtra[30] = {
    0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6,
    7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13
};
constexpr int kCodeLenOrder[19] = {
    16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15
};

bool decodeCodes(BitReader& br, const HuffTable& litLen, const HuffTable& dist, std::vector<uint8_t>& out, size_t maxAllowed, std::string& err) {
    while (true) {
        int sym = 0;
        if (!litLen.decode(br, sym)) {
            err = "Corrupt deflate Huffman literal/length symbol.";
            return false;
        }
        if (sym < 256) {
            if (maxAllowed > 0 && out.size() >= maxAllowed) {
                err = "Deflate stream exceeded expected buffer size.";
                return false;
            }
            out.push_back(static_cast<uint8_t>(sym));
        } else if (sym == 256) {
            return true;
        } else {
            const int lenIdx = sym - 257;
            if (lenIdx < 0 || lenIdx >= 29) {
                err = "Invalid deflate length code.";
                return false;
            }
            uint32_t extra = 0;
            if (!br.readBits(kLengthExtra[lenIdx], extra)) {
                err = "Truncated deflate length extra bits.";
                return false;
            }
            const size_t copyLen = static_cast<size_t>(kLengthBase[lenIdx] + static_cast<int>(extra));
            int distSym = 0;
            if (!dist.decode(br, distSym) || distSym < 0 || distSym >= 30) {
                err = "Invalid deflate distance symbol.";
                return false;
            }
            uint32_t distEx = 0;
            if (!br.readBits(kDistExtra[distSym], distEx)) {
                err = "Truncated deflate distance extra bits.";
                return false;
            }
            const size_t distance = static_cast<size_t>(kDistBase[distSym] + static_cast<int>(distEx));
            if (distance == 0 || distance > out.size()) {
                err = "Deflate back-reference out of bounds.";
                return false;
            }
            if (maxAllowed > 0 && out.size() + copyLen > maxAllowed) {
                err = "Deflate expansion exceeded expected buffer size.";
                return false;
            }
            for (size_t i = 0; i < copyLen; ++i) {
                out.push_back(out[out.size() - distance]);
            }
        }
    }
}

void buildFixedTables(HuffTable& litLen, HuffTable& dist) {
    std::array<int, 288> litLens{};
    for (int i = 0; i <= 143; ++i) litLens[i] = 8;
    for (int i = 144; i <= 255; ++i) litLens[i] = 9;
    for (int i = 256; i <= 279; ++i) litLens[i] = 7;
    for (int i = 280; i <= 287; ++i) litLens[i] = 8;
    litLen.build(litLens.data(), 288);

    std::array<int, 32> distLens{};
    distLens.fill(5);
    dist.build(distLens.data(), 32);
}

bool decodeDynamicTables(BitReader& br, HuffTable& litLen, HuffTable& dist, std::string& err) {
    uint32_t hlitRaw = 0, hdistRaw = 0, hclenRaw = 0;
    if (!br.readBits(5, hlitRaw) || !br.readBits(5, hdistRaw) || !br.readBits(4, hclenRaw)) {
        err = "Truncated dynamic Huffman header.";
        return false;
    }
    const int nlen = static_cast<int>(hlitRaw) + 257;
    const int ndist = static_cast<int>(hdistRaw) + 1;
    const int ncode = static_cast<int>(hclenRaw) + 4;
    if (nlen > 286 || ndist > 30) {
        err = "Invalid dynamic Huffman table dimensions.";
        return false;
    }

    std::array<int, 19> codeLens{};
    for (int i = 0; i < ncode; ++i) {
        uint32_t v = 0;
        if (!br.readBits(3, v)) {
            err = "Truncated dynamic code-length table.";
            return false;
        }
        codeLens[kCodeLenOrder[i]] = static_cast<int>(v);
    }
    HuffTable codeTable;
    if (!codeTable.build(codeLens.data(), 19)) {
        err = "Invalid dynamic code-length Huffman tree.";
        return false;
    }

    std::vector<int> lengths(static_cast<size_t>(nlen + ndist), 0);
    int idx = 0;
    while (idx < nlen + ndist) {
        int sym = 0;
        if (!codeTable.decode(br, sym)) {
            err = "Corrupt dynamic code-length entry.";
            return false;
        }
        if (sym < 16) {
            lengths[idx++] = sym;
        } else {
            int repeatLen = 0;
            uint32_t extra = 0;
            int value = 0;
            if (sym == 16) {
                if (idx == 0 || !br.readBits(2, extra)) {
                    err = "Invalid deflate repeat-last code.";
                    return false;
                }
                value = lengths[idx - 1];
                repeatLen = 3 + static_cast<int>(extra);
            } else if (sym == 17) {
                if (!br.readBits(3, extra)) {
                    err = "Invalid deflate repeat-zero(3) code.";
                    return false;
                }
                repeatLen = 3 + static_cast<int>(extra);
            } else {
                if (!br.readBits(7, extra)) {
                    err = "Invalid deflate repeat-zero(7) code.";
                    return false;
                }
                repeatLen = 11 + static_cast<int>(extra);
            }
            if (idx + repeatLen > nlen + ndist) {
                err = "Deflate repeat lengths overflow table.";
                return false;
            }
            for (int r = 0; r < repeatLen; ++r) lengths[idx++] = value;
        }
    }

    if (!litLen.build(lengths.data(), nlen) || !dist.build(lengths.data() + nlen, ndist)) {
        err = "Failed building dynamic Huffman tables.";
        return false;
    }
    return true;
}

} // namespace

bool tinyInflateRaw(
    const uint8_t* src,
    size_t srcSize,
    std::vector<uint8_t>& out,
    size_t maxOutputHint,
    std::string& outError
) {
    out.clear();
    if (!src || srcSize == 0) {
        outError = "Empty deflate stream.";
        return false;
    }
    if (maxOutputHint > 0) out.reserve(std::min(maxOutputHint, static_cast<size_t>(64 * 1024 * 1024)));

    BitReader br{src, srcSize, 0, 0, 0};
    HuffTable fixedLit, fixedDist;
    bool builtFixed = false;

    uint32_t bfinal = 0;
    do {
        uint32_t btype = 0;
        if (!br.readBits(1, bfinal) || !br.readBits(2, btype)) {
            outError = "Truncated deflate block header.";
            return false;
        }
        if (btype == 0) {
            uint8_t b0 = 0, b1 = 0, b2 = 0, b3 = 0;
            if (!br.readByteAligned(b0) || !br.readByteAligned(b1) ||
                !br.readByteAligned(b2) || !br.readByteAligned(b3)) {
                outError = "Truncated stored deflate block.";
                return false;
            }
            const uint16_t len = static_cast<uint16_t>(b0 | (b1 << 8));
            const uint16_t nlen = static_cast<uint16_t>(b2 | (b3 << 8));
            if (static_cast<uint16_t>(len ^ 0xFFFFU) != nlen) {
                outError = "Stored deflate block length check failed.";
                return false;
            }
            if (maxOutputHint > 0 && out.size() + len > maxOutputHint) {
                outError = "Stored deflate block exceeded expected buffer size.";
                return false;
            }
            for (uint16_t i = 0; i < len; ++i) {
                uint8_t v = 0;
                if (!br.readByteAligned(v)) {
                    outError = "Truncated stored deflate payload.";
                    return false;
                }
                out.push_back(v);
            }
        } else if (btype == 1) {
            if (!builtFixed) {
                buildFixedTables(fixedLit, fixedDist);
                builtFixed = true;
            }
            if (!decodeCodes(br, fixedLit, fixedDist, out, maxOutputHint, outError)) return false;
        } else if (btype == 2) {
            HuffTable dynLit, dynDist;
            if (!decodeDynamicTables(br, dynLit, dynDist, outError)) return false;
            if (!decodeCodes(br, dynLit, dynDist, out, maxOutputHint, outError)) return false;
        } else {
            outError = "Reserved deflate block type encountered.";
            return false;
        }
    } while (!bfinal);

    return true;
}

bool tinyInflateZlib(
    const uint8_t* src,
    size_t srcSize,
    std::vector<uint8_t>& out,
    size_t maxOutputHint,
    std::string& outError
) {
    if (!src || srcSize < 6) {
        outError = "Zlib stream too short.";
        return false;
    }
    const uint8_t cmf = src[0];
    const uint8_t flg = src[1];
    if ((cmf & 0x0FU) != 8U) {
        outError = "Unsupported zlib compression method.";
        return false;
    }
    if (((static_cast<uint16_t>(cmf) << 8) | flg) % 31U != 0U) {
        outError = "Invalid zlib header checksum.";
        return false;
    }
    size_t offset = 2;
    if (flg & 0x20U) { // FDICT preset dictionary
        if (srcSize < 10) {
            outError = "Truncated zlib dictionary header.";
            return false;
        }
        offset += 4;
    }
    const size_t rawSize = srcSize - offset - 4; // trailing Adler-32
    return tinyInflateRaw(src + offset, rawSize, out, maxOutputHint, outError);
}

} // namespace ump
