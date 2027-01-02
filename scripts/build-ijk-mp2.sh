#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_HOME:?ANDROID_HOME is required}"
export ANDROID_SDK="${ANDROID_HOME}"
export ANDROID_NDK="${ANDROID_HOME}/ndk/16.1.4479499"

if [ ! -x "${ANDROID_NDK}/ndk-build" ]; then
  echo "NDK r16b not found at ${ANDROID_NDK}" >&2
  exit 1
fi

git clone --depth 1 --branch k0.8.8 https://github.com/bilibili/ijkplayer.git ijkplayer-src
cd ijkplayer-src

# Fetch the exact FFmpeg fork/revision used by IJKPlayer 0.8.8.
./init-android.sh

# IJK's lite profile disables MP2 by default. Enable both integer and float
# MP2 decoders while preserving all other codec and MediaCodec settings.
sed -i '/--enable-decoder=mp3\*/a export COMMON_FF_CFG_FLAGS="$COMMON_FF_CFG_FLAGS --enable-decoder=mp2"\nexport COMMON_FF_CFG_FLAGS="$COMMON_FF_CFG_FLAGS --enable-decoder=mp2float"' config/module.sh

grep -q -- '--enable-decoder=mp2"' config/module.sh
grep -q -- '--enable-decoder=mp2float"' config/module.sh

cd android/contrib
./compile-ffmpeg.sh arm64
./compile-ffmpeg.sh armv7a
cd ..

./compile-ijk.sh arm64
./compile-ijk.sh armv7a

cd ..
cd ..

copy_abi() {
  local source="$1"
  local abi="$2"
  local destination="app/src/main/jniLibs/$abi"
  mkdir -p "$destination"
  mapfile -t libs < <(find "$source" -type f -name '*.so' | sort)
  if [ "${#libs[@]}" -eq 0 ]; then
    echo "No native IJK libraries found for $abi in $source" >&2
    exit 1
  fi
  cp "${libs[@]}" "$destination/"
  echo "Copied ${#libs[@]} IJK shared libraries for $abi"
}

copy_abi ijkplayer-src/android/ijkplayer/ijkplayer-arm64/src/main/libs/arm64-v8a arm64-v8a
copy_abi ijkplayer-src/android/ijkplayer/ijkplayer-armv7a/src/main/libs/armeabi-v7a armeabi-v7a

echo "Custom IJKPlayer native libraries with MP2 support are ready."
