#!/bin/bash
# Builds libfivevoice.so (armeabi-v7a, or ABI=arm64-v8a) for 5Cord voice calls and copies it to
# app/src/main/jniLibs. It links, all statically:
#   BoringSSL   transport AEAD + crypto for MLS
#   mlspp       MLS (RFC 9420), used by libdave
#   libdave     Discord's audio/video end-to-end encryption (DAVE)
#   Opus        voice codec
#   fivevoice.cpp  5Cord's JNI glue (UDP, RTP, jitter buffer, mixing)
# usage: [ABI=arm64-v8a] voice/build.sh <work dir>   (one work dir per ABI)   (needs the Android NDK r27, cmake, ninja, git)
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
W=${1:?work dir}
NDK=${ANDROID_NDK:-/opt/android-sdk/ndk/27.2.12479018}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
API=21
ABI=${ABI:-armeabi-v7a}
if [ "$ABI" = arm64-v8a ]; then TRIPLE=aarch64-linux-android; NEON=; else TRIPLE=armv7a-linux-androideabi; NEON=-mfpu=neon; fi

BORINGSSL_REV=f4fa657fc07c4a3741fc0bfd03905d7c84d147af
MLSPP_REV=1cc50a124a3bc4e143a787ec934280dc70c1034d
LIBDAVE_REV=b5463c443df74db75a713c775b09a847621e6d62
JSON_VER=3.11.3
OPUS_VER=1.5.2
RNNOISE_REV=6cbfd53eb348a8d394e0757b4025c6ded34eb2b6   # v0.1.1 (small built-in model)

mkdir -p "$W/src" "$W/build"
P=$W/prefix
cd "$W/src"

fetch() {  # fetch <dir> <url> <rev>
  if [ ! -d "$1/.git" ]; then git clone -q "$2" "$1"; fi
  git -C "$1" checkout -q "$3"
}
fetch boringssl https://boringssl.googlesource.com/boringssl $BORINGSSL_REV
fetch mlspp https://github.com/cisco/mlspp.git $MLSPP_REV
fetch libdave https://github.com/discord/libdave.git $LIBDAVE_REV
fetch rnnoise https://github.com/xiph/rnnoise.git $RNNOISE_REV
[ -f json.tar.xz ] || curl -sSLo json.tar.xz https://github.com/nlohmann/json/releases/download/v$JSON_VER/json.tar.xz
[ -f opus-$OPUS_VER.tar.gz ] || curl -sSLO https://downloads.xiph.org/releases/opus/opus-$OPUS_VER.tar.gz
sha256sum -c - <<SUMS
d6c65aca6b1ed68e7a182f4757257b107ae403032760ed6ef121c9d55e81757d  json.tar.xz
65c1d2f78b9f2fb20082c38cbe47c951ad5839345876e46941612ee87f9a7ce1  opus-$OPUS_VER.tar.gz
SUMS
[ -d json ] || tar xf json.tar.xz
[ -d opus-$OPUS_VER ] || tar xzf opus-$OPUS_VER.tar.gz
# mlspp's test-vector and delivery-service libraries aren't needed and drag in more deps.
sed -i '/add_subdirectory(mls_ds)/d;/add_subdirectory(mls_vectors)/d' mlspp/lib/CMakeLists.txt

COMMON=(-G Ninja
  -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake
  -DANDROID_ABI=$ABI -DANDROID_PLATFORM=$API -DANDROID_STL=c++_static
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON
  -DCMAKE_INSTALL_PREFIX=$P -DCMAKE_FIND_ROOT_PATH=$P -DCMAKE_PREFIX_PATH=$P
  "-DCMAKE_C_FLAGS=-ffunction-sections -fdata-sections"
  "-DCMAKE_CXX_FLAGS=-ffunction-sections -fdata-sections")
SSL=(-DOPENSSL_INCLUDE_DIR=$P/include -DOPENSSL_CRYPTO_LIBRARY=$P/lib/libcrypto.a
  -DOPENSSL_SSL_LIBRARY=$P/lib/libssl.a -DREQUIRE_BORINGSSL=ON)

if [ ! -f "$P/lib/libcrypto.a" ]; then
  cmake -S boringssl -B "$W/build/boringssl" "${COMMON[@]}" -DBUILD_TESTING=OFF
  ninja -C "$W/build/boringssl" crypto ssl
  mkdir -p "$P/lib" "$P/include"
  cp "$W/build/boringssl/libcrypto.a" "$W/build/boringssl/libssl.a" "$P/lib/"
  cp -r boringssl/include/openssl "$P/include/"
fi
if [ ! -f "$P/share/cmake/nlohmann_json/nlohmann_jsonConfig.cmake" ]; then
  cmake -S json -B "$W/build/json" -DCMAKE_INSTALL_PREFIX=$P -DJSON_BuildTests=OFF -DJSON_Install=ON
  cmake --install "$W/build/json"
fi
if [ ! -f "$P/lib/libmlspp.a" ]; then
  cmake -S mlspp -B "$W/build/mlspp" "${COMMON[@]}" "${SSL[@]}" \
    -DDISABLE_GREASE=ON -DMLS_CXX_NAMESPACE=mlspp -DTESTING=OFF
  ninja -C "$W/build/mlspp" install
fi
if [ ! -f "$W/build/libdave/libdave.a" ]; then
  cmake -S libdave/cpp -B "$W/build/libdave" "${COMMON[@]}" "${SSL[@]}" \
    -DMLSPP_DIR=$P/share/MLSPP -Dnlohmann_json_DIR=$P/share/cmake/nlohmann_json \
    -DTESTING=OFF -DPERSISTENT_KEYS=OFF -DBUILD_SHARED_LIBS=OFF
  ninja -C "$W/build/libdave" libdave
fi
if [ ! -f "$P/lib/libopus.a" ]; then
  cmake -S opus-$OPUS_VER -B "$W/build/opus" "${COMMON[@]}" \
    -DOPUS_BUILD_PROGRAMS=OFF -DOPUS_BUILD_TESTING=OFF -DOPUS_BUILD_SHARED_LIBRARY=OFF
  ninja -C "$W/build/opus" install
fi

# ---- RNNoise (noise suppression) ------------------------------------------------------
CC=$TC/bin/$TRIPLE$API-clang
mkdir -p "$W/build/rnnoise"
RNN_OBJS=()
for f in denoise rnn rnn_data pitch kiss_fft celt_lpc; do
  $CC -O2 -fPIC -fvisibility=hidden -ffunction-sections -fdata-sections $NEON \
    -I"$W/src/rnnoise/include" -c "$W/src/rnnoise/src/$f.c" -o "$W/build/rnnoise/$f.o"
  RNN_OBJS+=("$W/build/rnnoise/$f.o")
done

# ---- libfivevoice.so -----------------------------------------------------------------
CXX=$TC/bin/$TRIPLE$API-clang++
OUT=$W/build/libfivevoice.so
$CXX -std=c++17 -O2 -fPIC -shared -fvisibility=hidden -ffunction-sections -fdata-sections \
  -I"$W/src/libdave/cpp/includes" -I"$P/include" -I"$P/include/opus" -I"$W/src/rnnoise/include" \
  "$HERE/fivevoice.cpp" "${RNN_OBJS[@]}" \
  "$W/build/libdave/libdave.a" "$P/lib/libmlspp.a" "$P/lib/libhpke.a" "$P/lib/libtls_syntax.a" \
  "$P/lib/libbytes.a" "$P/lib/libopus.a" "$P/lib/libssl.a" "$P/lib/libcrypto.a" \
  -static-libstdc++ -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--build-id=none \
  -Wl,-z,max-page-size=16384 -llog -lm -o "$OUT"
$TC/bin/llvm-strip --strip-unneeded "$OUT"
mkdir -p "$HERE/../app/src/main/jniLibs/$ABI"
cp "$OUT" "$HERE/../app/src/main/jniLibs/$ABI/"
ls -l "$OUT"
sha256sum "$OUT"
