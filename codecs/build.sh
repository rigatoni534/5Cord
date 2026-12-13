#!/bin/bash
# Builds 5Cord's optional codec pack (libfivecodec.so, armeabi-v7a): dav1d + a decoders-only
# LGPL FFmpeg, linked into one library with 5Cord's small player (fivecodec.c).
# usage: codecs/build.sh <work dir>   (needs the Android NDK r27, meson, ninja)
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
W=${1:?work dir}
NDK=${ANDROID_NDK:-/opt/android-sdk/ndk/27.2.12479018}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
API=21
ABI=${ABI:-armeabi-v7a}
if [ "$ABI" = arm64-v8a ]; then
  CC=$TC/bin/aarch64-linux-android$API-clang; FLAGS=""; ARCH=aarch64; CPU=armv8-a; FAMILY=aarch64
else
  CC=$TC/bin/armv7a-linux-androideabi$API-clang; FLAGS="-mfpu=neon -mfloat-abi=softfp"; ARCH=arm; CPU=armv7-a; FAMILY=arm
fi
FFMPEG_VER=7.1.1
DAV1D_VER=1.5.1
mkdir -p "$W/src" "$W/out"
cd "$W/src"
[ -f ffmpeg-$FFMPEG_VER.tar.xz ] || curl -sSLO https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VER.tar.xz
[ -f dav1d-$DAV1D_VER.tar.gz ] || curl -sSLo dav1d-$DAV1D_VER.tar.gz https://code.videolan.org/videolan/dav1d/-/archive/$DAV1D_VER/dav1d-$DAV1D_VER.tar.gz
sha256sum -c - <<SUMS
733984395e0dbbe5c046abda2dc49a5544e7e0e1e2366bba849222ae9e3a03b1  ffmpeg-$FFMPEG_VER.tar.xz
fa635e2bdb25147b1384007c83e15de44c589582bb3b9a53fc1579cb9d74b695  dav1d-$DAV1D_VER.tar.gz
SUMS
[ -d ffmpeg-$FFMPEG_VER ] || tar xf ffmpeg-$FFMPEG_VER.tar.xz
[ -d dav1d-$DAV1D_VER ] || tar xzf dav1d-$DAV1D_VER.tar.gz
PREFIX=$W/out/prefix

# ---- dav1d (AV1) --------------------------------------------------------------------
cat > "$W/out/android-armv7.ini" <<INI
[binaries]
c = '$CC'
ar = '$TC/bin/llvm-ar'
strip = '$TC/bin/llvm-strip'
[host_machine]
system = 'android'
cpu_family = '$FAMILY'
cpu = '$CPU'
endian = 'little'
[built-in options]
c_args = [$(for f in $FLAGS -fPIC; do printf "'%s', " $f; done)]
INI
if [ ! -f "$PREFIX/lib/libdav1d.a" ]; then
  rm -rf "$W/out/dav1d-build"
  meson setup "$W/out/dav1d-build" "dav1d-$DAV1D_VER" --cross-file "$W/out/android-armv7.ini" \
    --default-library=static --buildtype=release --prefix="$PREFIX" --libdir=lib \
    -Denable_tools=false -Denable_tests=false -Denable_examples=false -Dbitdepths=8,16 -Dlogging=false
  ninja -C "$W/out/dav1d-build" install
fi

# ---- FFmpeg: demuxers + decoders only, LGPL ----------------------------------------
if [ ! -f "$PREFIX/lib/libavcodec.a" ]; then
  cd "$W/src/ffmpeg-$FFMPEG_VER"
  make distclean >/dev/null 2>&1 || true
  PKG_CONFIG_PATH=$PREFIX/lib/pkgconfig ./configure \
    --prefix="$PREFIX" --enable-cross-compile --target-os=android --arch=$ARCH --cpu=$CPU \
    --cc="$CC" --cxx="$CC++" --ar="$TC/bin/llvm-ar" --nm="$TC/bin/llvm-nm" --ranlib="$TC/bin/llvm-ranlib" \
    --strip="$TC/bin/llvm-strip" --pkg-config=pkg-config --pkg-config-flags=--static \
    --extra-cflags="$FLAGS -fPIC -O2" \
    --enable-neon --enable-pic --enable-static --disable-shared \
    --disable-programs --disable-doc --disable-avdevice --disable-avfilter --disable-network \
    --disable-everything --disable-debug --enable-small --disable-iconv --disable-jni --disable-mediacodec \
    --enable-libdav1d \
    --enable-protocol=file \
    --enable-demuxer=mov,matroska,webm_dash_manifest,avi,flv,mpegts,mpegps,ogg,mp3,aac,flac,wav,ac3,eac3,h264,hevc,ivf,obu,mxf,asf,3gp \
    --enable-decoder=hevc,h264,vp8,vp9,libdav1d,mpeg4,mpeg2video,mpeg1video,h263,mjpeg,prores,theora,wmv1,wmv2,wmv3,vc1,msmpeg4v3 \
    --enable-decoder=aac,aac_latm,ac3,eac3,alac,opus,flac,mp3,mp2,vorbis,wmav1,wmav2,amrnb,amrwb,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be,pcm_s32le,pcm_f32le,pcm_u8,pcm_alaw,pcm_mulaw \
    --enable-parser=hevc,h264,vp8,vp9,av1,mpeg4video,mpegvideo,aac,aac_latm,ac3,mpegaudio,opus,flac,vorbis \
    --enable-bsf=hevc_mp4toannexb,h264_mp4toannexb,vp9_superframe_split \
    --enable-swscale --enable-swresample
  make -j"$(nproc)"
  make install
fi

# ---- libfivecodec.so ----------------------------------------------------------------
cd "$W/out"
$CC -shared -fPIC -O2 $FLAGS -I"$PREFIX/include" \
  "$HERE/fivecodec.c" -o libfivecodec.so \
  -L"$PREFIX/lib" -lavformat -lavcodec -lswscale -lswresample -lavutil -ldav1d \
  -landroid -ljnigraphics -llog -lm -lz -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,noexecstack -Wl,-z,max-page-size=16384 -Wl,-soname,libfivecodec.so
$TC/bin/llvm-strip --strip-unneeded libfivecodec.so
ls -l libfivecodec.so

# ---- the downloadable pack (reproducible zip: fixed timestamp, no extra fields) -------
PACK=fivecodec-1-$ABI.zip
rm -rf pack "$PACK" && mkdir pack && cp libfivecodec.so pack/
touch -d '2026-12-01 00:00:00 UTC' pack/libfivecodec.so
(cd pack && TZ=UTC zip -q -X -9 "../$PACK" libfivecodec.so)
rm -rf pack
echo "pack: $PACK $(stat -c %s "$PACK") bytes"
sha256sum "$PACK" libfivecodec.so
echo "Pin these in app/src/main/java/com/fivecord/codec/Codecs.java (ZIP_SHA256, SO_SHA256, PACK_SIZE)."
