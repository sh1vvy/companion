#!/usr/bin/env bash
# Run from the repo root. Keep all downloads and Android adaptations out of vendor/.
set -euo pipefail
revision=761f983d3670eebe3bd8c917dd642cb24f507a1c
work="$PWD/build/hey"
ndk=${ANDROID_NDK_HOME:-"${ANDROID_HOME:?Set ANDROID_HOME}/ndk/28.2.13676358"}
grep -q '28\.2\.13676358' "$ndk/source.properties"
case $(uname -s) in
    Darwin) host=darwin-x86_64 ;;
    Linux) host=linux-x86_64 ;;
    *) exit 1 ;;
esac
bin="$ndk/toolchains/llvm/prebuilt/$host/bin"
export CC="$bin/aarch64-linux-android26-clang"
export CXX="$CC++"
export STRIP="$bin/llvm-strip"
mkdir -p "$work"
curl -fsSL --retry 3 "https://codeload.github.com/facebookincubator/muse-gadget-sdk/tar.gz/$revision" |
    tar xz -C "$work" --strip-components=1 "muse-gadget-sdk-$revision/linux/wakeword" "muse-gadget-sdk-$revision/esp32/components/muse_wakeword"

# Android 8 has memalign, but aligned_alloc only arrived at API 28.
ww="$work/esp32/components/muse_wakeword"
for file in "$ww/host/esp_heap_caps.h" "$ww/ww_runner_espnn.cpp"; do
    { echo '#include <malloc.h>'; sed 's/std::aligned_alloc(/memalign(/g; s/ aligned_alloc(/ memalign(/g' "$file"; } > "$file.tmp"
    mv "$file.tmp" "$file"
done

# Reuse Meta's model embedding, source lists, dependency downloads and SHA checks.
# Bash 3 and BSD stat on macOS. Skip the Linux CLI and link libc++ statically.
runner="$work/linux/wakeword"
sed -E '
    s/^mapfile -t ([a-z_]+) < <\((.*)\)$/\1=($(\2))/
    s/"\$CXX" -shared/"$CXX" -shared -static-libstdc++ -Wl,-soname,libmuse_wakeword.so -Wl,-z,max-page-size=16384/
    /^mv .*libmuse_wakeword.so"$/q
' "$runner/build.sh" > "$runner/android.sh"
if [[ $host == darwin* ]]; then
    sed -i '' 's/stat -c %s/stat -f %z/g' "$runner/android.sh"
fi
bash "$runner/android.sh" --out "$work/out"
dest=build/wakeword/arm64-v8a
mkdir -p "$dest"
cp "$work/out/libmuse_wakeword.so" "$dest/"

licenses=build/wakeword-assets/licenses/hey-muse
mkdir -p "$licenses"
cp "$ww/models/ATTRIBUTION.md" "$licenses/"
cp vendor/muse-gadget-sdk/LICENSE "$licenses/Meta.txt"
cp "$bin/../NOTICE" "$licenses/NDK.txt"
for archive in "$work"/out/archives/*.zip; do
    unzip -p "$archive" LICENSE > "$licenses/$(basename "$archive" .zip).txt"
done
