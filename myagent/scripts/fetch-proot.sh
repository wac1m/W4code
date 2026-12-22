#!/usr/bin/env bash
# Pulls prebuilt arm64 proot + loader + talloc from Termux's package repo into jniLibs (run in CI before assemble).
# UNVERIFIED: if a path below changes, ask your AI to fix it from the log. Licences: PRoot GPL-2, talloc LGPL-3.
set -euo pipefail
BASE=https://packages.termux.dev/apt/termux-main
OUT=app/src/main/jniLibs/arm64-v8a; mkdir -p "$OUT" /tmp/px && cd /tmp/px
curl -fsSL "$BASE/dists/stable/main/binary-aarch64/Packages" -o Packages
for pkg in proot libtalloc libandroid-shmem; do
  f=$(awk -v p="$pkg" '$1=="Package:"{c=($2==p)} c&&$1=="Filename:"{print $2; exit}' Packages)
  curl -fsSL "$BASE/$f" -o "$pkg.deb"; mkdir -p "x-$pkg"; (cd "x-$pkg" && ar x "../$pkg.deb" && tar xf data.tar.*)
done
U=data/data/com.termux/files/usr
cp "x-proot/$U/bin/proot" "$OLDPWD/$OUT/libproot.so"
cp "x-proot/$U/libexec/proot/loader" "$OLDPWD/$OUT/libproot-loader.so"
cp -L "x-libtalloc/$U/lib/libtalloc.so" "$OLDPWD/$OUT/libtalloc.so"
# libproot.so links against libandroid-shmem.so (Termux helper); without it PRoot fails to load.
cp -L "x-libandroid-shmem/$U/lib/libandroid-shmem.so" "$OLDPWD/$OUT/libandroid-shmem.so"
# Android extracts bundled libs as libtalloc.so (Termux ships SONAME libtalloc.so.2) and
# ignores LD_LIBRARY_PATH for app-spawned binaries. Patch the two DT_* strings in .dynstr in
# place (same byte length, layout untouched) so the linker resolves libtalloc.so and searches
# $ORIGIN (the app's native library dir) via DT_RUNPATH.
python3 - "$OLDPWD/$OUT/libproot.so" <<'PY'
import sys
p = sys.argv[1]
b = open(p, 'rb').read()
def swap(old, new):
    global b
    assert len(old) == len(new), (old, new)
    assert b.count(old) == 1, f"expected exactly one {old!r}"
    b = b.replace(old, new)
swap(b'libtalloc.so.2\x00', b'libtalloc.so\x00\x00\x00')
rpath = b'/data/data/com.termux/files/usr/lib\x00'
swap(rpath, b'$ORIGIN\x00' + b'\x00' * (len(rpath) - len(b'$ORIGIN\x00')))
open(p, 'wb').write(b)
PY
