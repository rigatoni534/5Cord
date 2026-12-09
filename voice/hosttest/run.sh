#!/bin/bash
# Desktop test of the voice stack (see DaveHostTest.java).
# usage: voice/hosttest/run.sh <work dir>
#   <work dir>/src must hold the sources voice/build.sh fetched; host builds of the
#   dependencies go to <work dir>/host.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
W=${1:?work dir}
S=$W/src; H=$W/host; P=$H/prefix
mkdir -p "$H/build"
COMMON=(-G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DCMAKE_INSTALL_PREFIX=$P -DCMAKE_PREFIX_PATH=$P)
SSL=(-DOPENSSL_INCLUDE_DIR=$P/include -DOPENSSL_CRYPTO_LIBRARY=$P/lib/libcrypto.a -DOPENSSL_SSL_LIBRARY=$P/lib/libssl.a -DREQUIRE_BORINGSSL=ON)
if [ ! -f $P/lib/libcrypto.a ]; then
  cmake -S $S/boringssl -B $H/build/boringssl "${COMMON[@]}" -DBUILD_TESTING=OFF
  ninja -C $H/build/boringssl crypto ssl
  mkdir -p $P/lib $P/include; cp $H/build/boringssl/libcrypto.a $H/build/boringssl/libssl.a $P/lib/
  cp -r $S/boringssl/include/openssl $P/include/
fi
[ -f $P/share/cmake/nlohmann_json/nlohmann_jsonConfig.cmake ] || { cmake -S $S/json -B $H/build/json -DCMAKE_INSTALL_PREFIX=$P -DJSON_BuildTests=OFF -DJSON_Install=ON; cmake --install $H/build/json; }
[ -f $P/lib/libmlspp.a ] || { cmake -S $S/mlspp -B $H/build/mlspp "${COMMON[@]}" "${SSL[@]}" -DDISABLE_GREASE=ON -DMLS_CXX_NAMESPACE=mlspp -DTESTING=OFF; ninja -C $H/build/mlspp install; }
[ -f $H/build/libdave/libdave.a ] || { cmake -S $S/libdave/cpp -B $H/build/libdave "${COMMON[@]}" "${SSL[@]}" -DMLSPP_DIR=$P/share/MLSPP -Dnlohmann_json_DIR=$P/share/cmake/nlohmann_json -DTESTING=OFF -DPERSISTENT_KEYS=OFF -DBUILD_SHARED_LIBS=OFF; ninja -C $H/build/libdave libdave; }
[ -f $P/lib/libopus.a ] || { cmake -S $S/opus-1.5.2 -B $H/build/opus "${COMMON[@]}" -DOPUS_BUILD_PROGRAMS=OFF -DOPUS_BUILD_TESTING=OFF -DOPUS_BUILD_SHARED_LIBRARY=OFF; ninja -C $H/build/opus install; }

mkdir -p $H/build/rnnoise
RNN_OBJS=()
for f in denoise rnn rnn_data pitch kiss_fft celt_lpc; do
  gcc -O2 -fPIC -fvisibility=hidden -I"$S/rnnoise/include" -c "$S/rnnoise/src/$f.c" -o "$H/build/rnnoise/$f.o"
  RNN_OBJS+=("$H/build/rnnoise/$f.o")
done
JH=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
g++ -std=c++17 -O1 -g -fPIC -shared -fvisibility=hidden \
  -I"$HERE" -I"$JH/include" -I"$JH/include/linux" \
  -I"$S/libdave/cpp/includes" -I"$S/libdave/cpp/src" -I"$S/libdave/cpp/test" -I"$P/include" -I"$P/include/mlspp" -I"$P/include/opus" -I"$S/rnnoise/include" -DMLS_CXX_NAMESPACE=mlspp \
  "$REPO/voice/fivevoice.cpp" "$HERE/testserver.cpp" "$S/libdave/cpp/test/external_sender.cpp" "${RNN_OBJS[@]}" \
  "$H/build/libdave/libdave.a" "$P/lib/libmlspp.a" "$P/lib/libhpke.a" "$P/lib/libtls_syntax.a" \
  "$P/lib/libbytes.a" "$P/lib/libopus.a" "$P/lib/libssl.a" "$P/lib/libcrypto.a" -lpthread \
  -o "$H/libfivevoice_host.so"
rm -rf "$H/classes"; mkdir -p "$H/classes"
javac -d "$H/classes" "$REPO/app/src/main/java/com/fivecord/voice/Dave.java" \
  "$REPO/app/src/main/java/com/fivecord/voice/VoiceNative.java" "$HERE"/src/com/fivecord/voice/*.java
java -cp "$H/classes" com.fivecord.voice.DaveHostTest "$H/libfivevoice_host.so"
