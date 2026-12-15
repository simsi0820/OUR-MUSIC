#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
app="$(realpath "$1")"
ndk="$ANDROID_HOME/ndk/27.2.12479018"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
cc="$bin/aarch64-linux-android24-clang"
test -x "$cc"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
dest="$app/src/main/jniLibs/arm64-v8a"
license="$app/src/main/assets/native-licenses"
relink="$root/native-relink"
mkdir -p "$dest" "$license" "$relink"
cd "$tmp"
download(){ curl --fail --location --proto '=https' --tlsv1.2 --retry 3 --output "$2" "$1"; }
ff=ffmpeg-7.1.6
download "https://ffmpeg.org/releases/$ff.tar.xz" "$ff.tar.xz"
download "https://ffmpeg.org/releases/$ff.tar.xz.asc" "$ff.tar.xz.asc"
download "https://ffmpeg.org/ffmpeg-devel.asc" ffmpeg-devel.asc
export GNUPGHOME="$tmp/gpg";mkdir -m 700 "$GNUPGHOME"
gpg --batch --import ffmpeg-devel.asc
gpg --batch --status-fd 1 --verify "$ff.tar.xz.asc" "$ff.tar.xz" > signature.txt
grep -Eq '^\[GNUPG:\] VALIDSIG FCF986EA15E6E293A5644F10B4322F04D67658D8 ' signature.txt
tar -xf "$ff.tar.xz"
cd "$ff"
./configure --target-os=android --arch=aarch64 --enable-cross-compile \
    --cc="$cc" --ar="$bin/llvm-ar" --nm="$bin/llvm-nm" --ranlib="$bin/llvm-ranlib" --strip="$bin/llvm-strip" \
    --enable-pic --enable-static --disable-shared --disable-autodetect --disable-network \
    --disable-programs --disable-doc --disable-avdevice --disable-avfilter --disable-swscale --disable-postproc \
    --disable-everything --enable-avformat --enable-avcodec --enable-avutil --enable-swresample \
    --enable-protocol=file \
    --enable-demuxer=iff,dsf,flac,wav,mp3,mov,matroska,ogg,aac,ape,wv,aiff,asf,ac3,eac3,dts,tta \
    --enable-decoder=dst,dsd_lsbf,dsd_msbf,dsd_lsbf_planar,dsd_msbf_planar,flac,alac,mp3,mp3float,aac,opus,vorbis,ape,wavpack,tta,ac3,eac3,dca,wmalossless,wmapro,wmav1,wmav2,pcm_s16le,pcm_s24le,pcm_s32le,pcm_f32le,pcm_s16be,pcm_s24be,pcm_s32be,pcm_f64le,pcm_u8 \
    --enable-parser=aac,ac3,dca,mpegaudio,flac,opus,vorbis \
    --extra-cflags="-O2 -fPIC"
make -j"$(nproc)" libavformat/libavformat.a libavcodec/libavcodec.a libswresample/libswresample.a libavutil/libavutil.a
"$cc" -O2 -fPIC -I. -c "$root/engine/native/audio_bridge.c" -o "$relink/audio_bridge.o"
"$cc" -shared -Wl,--no-undefined -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL \
    "$relink/audio_bridge.o" -Wl,--start-group libavformat/libavformat.a libavcodec/libavcodec.a libswresample/libswresample.a libavutil/libavutil.a -Wl,--end-group -lm -lz -ldl \
    -o "$dest/libourffmpeg.so"
cp COPYING.LGPLv2.1 "$license/FFmpeg-LGPL-2.1.txt"
cp "$tmp/$ff.tar.xz" "$tmp/$ff.tar.xz.asc" "$tmp/signature.txt" "$relink/"
cp ffbuild/config.mak "$relink/ffmpeg-config.mak"
cp libavformat/libavformat.a libavcodec/libavcodec.a libswresample/libswresample.a libavutil/libavutil.a "$relink/"
cp "$root/engine/native/audio_bridge.c" "$root/engine/native/build.sh" "$relink/"
cd "$tmp"
q=quickjs-2026-06-04
download "https://bellard.org/quickjs/$q.tar.xz" "$q.tar.xz"
echo "b376e839b322978313d929fd20663b11ba58b75df5a46c126dd19ea2fa70ad2a  $q.tar.xz" | sha256sum -c -
tar -xf "$q.tar.xz"
cd "$q"
"$cc" -O2 -fPIC -shared -fwrapv -D_GNU_SOURCE '-DCONFIG_VERSION="2026-06-04"' -I. \
    "$root/engine/native/preset_bridge.c" quickjs.c dtoa.c libregexp.c libunicode.c cutils.c \
    -Wl,--no-undefined -Wl,-z,max-page-size=16384 -lm -ldl -o "$dest/libourquickjs.so"
cp LICENSE "$license/QuickJS-MIT.txt"
cp "$tmp/$q.tar.xz" "$root/engine/native/preset_bridge.c" "$relink/"
cat > "$license/NOTICE.txt" <<'EOF'
OUR MUSIC uses FFmpeg 7.1.6 under LGPL-2.1-or-later (GPL and nonfree options disabled).
FFmpeg source: https://ffmpeg.org/releases/ffmpeg-7.1.6.tar.xz
QuickJS 2026-06-04 under MIT: https://bellard.org/quickjs/
Corresponding native sources, build script and relinkable object files are provided
with the native-relink artifact of the same GitHub Actions build.
You may replace/relink the LGPL component and reverse engineer for debugging such modifications.
No Laya binaries or code are used.
EOF
"$bin/llvm-readelf" -h "$dest/libourffmpeg.so" | grep AArch64
"$bin/llvm-readelf" -h "$dest/libourquickjs.so" | grep AArch64
