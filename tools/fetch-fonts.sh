#!/usr/bin/env bash
# The brand's fonts are not in this public repository. This puts them into both apps before a build, from the website.
# Without them the apps use the phone's own fonts, which is enough for tests.
set -uo pipefail
cd "$(dirname "$0")/.."
site=https://workspace.violakrd.com/fonts
targets=(android/app/src/main/assets/fonts ios/Workspace/Fonts)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

missing=0
for name in ViolaEng-Light ViolaEng-Regular ViolaEng-Medium ViolaEng-SemiBold ViolaEng-Bold ViolaKrd-Regular ViolaKrd-Bold; do
    file=$work/$name.ttf
    curl --fail --silent --show-error --location --max-time 20 --output "$file" "$site/$name.ttf"
    # A font starts with one of these four bytes. The host's check page does not.
    case "$(head -c 4 "$file" 2>/dev/null | od -An -tx1 | tr -d ' ')" in
        00010000 | 4f54544f | 74727565) ;;
        *) echo "$name: no font came back"; missing=1 ;;
    esac
done
[ "$missing" = 0 ] || exit 1

for target in "${targets[@]}"; do
    mkdir -p "$target"
    cp "$work"/*.ttf "$target/"
done
echo "The brand fonts are in place."
