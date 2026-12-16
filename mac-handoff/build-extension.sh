#!/bin/bash
set -euo pipefail

src="$(cd "$(dirname "$0")" && pwd)"
destination="${1:-"$src/.build/extension"}"
if [[ -e "$destination" || -L "$destination" ]]; then
    printf 'Choose an unused path for the extension folder: %s\n' "$destination" >&2
    exit 1
fi

if [[ -z "${DEVELOPER_DIR:-}" ]] && [[ -d /Applications/Xcode.app/Contents/Developer ]]; then
    export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
fi
architectures=(arm64 x86_64)
if [[ "${DEVELOPER_DIR:-$(xcode-select -p)}" == */CommandLineTools ]]; then
    architectures=("$(uname -m)")
fi

scratch="$(mktemp -d "${TMPDIR:-/tmp}/search-handoff-extension.XXXXXXXX")"
trap 'rm -rf "$scratch"' EXIT

sources=("$src/NativeHost/Main.swift")
for source in "$src"/Sources/SearchHandoff/*.swift; do
    if [[ "${source##*/}" != App.swift ]]; then
        sources+=("$source")
    fi
done

binaries=()
for arch in "${architectures[@]}"; do
    binary="$scratch/SearchHandoffHost-$arch"
    xcrun swiftc -O -parse-as-library -target "$arch-apple-macos12.0" \
        -Xlinker -sectcreate -Xlinker __TEXT -Xlinker __info_plist -Xlinker "$src/NativeHost/Info.plist" \
        "${sources[@]}" -o "$binary"
    binaries+=("$binary")
done

extension="$scratch/extension"
cp -R "$src/extension" "$extension"
mkdir -p "$extension/support"
host="$extension/support/SearchHandoffHost"
xcrun lipo -create "${binaries[@]}" -output "$host"
codesign --force --sign - "$host"
codesign --verify --strict "$host"

mkdir -p "$(dirname "$destination")"
mv "$extension" "$destination"
printf '%s\n' "$destination"
