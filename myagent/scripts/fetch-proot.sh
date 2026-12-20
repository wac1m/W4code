#!/usr/bin/env bash
# Pulls prebuilt arm64 proot + loader + talloc from Termux's package repo into jniLibs (run in CI before assemble).
# UNVERIFIED: if a path below changes, ask your AI to fix it from the log. Licences: PRoot GPL-2, talloc LGPL-3.
set -euo pipefail
BASE=https://packages.termux.dev/apt/termux-main
OUT=app/src/main/jniLibs/arm64-v8a; mkdir -p "$OUT" /tmp/px && cd /tmp/px
curl -fsSL "$BASE/dists/stable/main/binary-aarch64/Packages" -o Packages
for pkg in proot libtalloc; do
  f=$(awk -v p="$pkg" '$1=="Package:"{c=($2==p)} c&&$1=="Filename:"{print $2; exit}' Packages)
  curl -fsSL "$BASE/$f" -o "$pkg.deb"; mkdir -p "x-$pkg"; (cd "x-$pkg" && ar x "../$pkg.deb" && tar xf data.tar.*)
done
U=data/data/com.termux/files/usr
cp "x-proot/$U/bin/proot" "$OLDPWD/$OUT/libproot.so"
cp "x-proot/$U/libexec/proot/loader" "$OLDPWD/$OUT/libproot-loader.so"
cp -L "x-libtalloc/$U/lib/libtalloc.so" "$OLDPWD/$OUT/libtalloc.so"
