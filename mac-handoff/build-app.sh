#!/bin/bash
set -euo pipefail

src="$(cd "$(dirname "$0")" && pwd)"
destination="${1:-"$src/.build/Search Handoff.app"}"
if [[ -e "$destination" ]]; then
    printf 'Choose an unused path for the .app bundle: %s\n' "$destination" >&2
    exit 1
fi

if [[ -z "${DEVELOPER_DIR:-}" ]] && [[ -d /Applications/Xcode.app/Contents/Developer ]]; then
    export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
fi
architectures=(arm64 x86_64)
if [[ "${DEVELOPER_DIR:-$(xcode-select -p)}" == */CommandLineTools ]]; then
    architectures=("$(uname -m)")
fi

scratch="$(mktemp -d "${TMPDIR:-/tmp}/search-handoff-build.XXXXXXXX")"
trap 'rm -rf "$scratch"' EXIT

binaries=()
for arch in "${architectures[@]}"; do
    binary="$scratch/SearchHandoff-$arch"
    xcrun swiftc -O -parse-as-library -target "$arch-apple-macos12.0" \
        "$src"/Sources/SearchHandoff/*.swift -o "$binary"
    binaries+=("$binary")
done

bundle="$scratch/Search Handoff.app"
mkdir -p "$bundle/Contents/MacOS"
cp "$src/Info.plist" "$bundle/Contents/Info.plist"
xcrun lipo -create "${binaries[@]}" \
    -output "$bundle/Contents/MacOS/SearchHandoff"
codesign --force --sign - "$bundle"
codesign --verify --strict "$bundle"
mkdir -p "$(dirname "$destination")"
mv "$bundle" "$destination"
printf '%s\n' "$destination"
