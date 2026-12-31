#!/usr/bin/env bash
# 从固定源码编译 Android ARM64 独立进程，私钥与签名由后续独立任务处理。
set -euo pipefail
: "${ANDROID_NDK_ROOT:?请指定 NDK r27c 目录}"
root=$(cd "$(dirname "$0")/.." && pwd)
dest="$root/app/build/aria2"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
curl -fsSL --retry 3 https://github.com/aria2/aria2/releases/download/release-1.37.0/aria2-1.37.0.tar.xz -o aria.tar.xz
curl -fsSL --retry 3 https://github.com/openssl/openssl/releases/download/openssl-3.5.10/openssl-3.5.10.tar.gz -o ssl.tar.gz
sha256sum -c <<'SUMS'
60a420ad7085eb616cb6e2bdf0a7206d68ff3d37fb5a956dc44242eb2f79b66b  aria.tar.xz
809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03  ssl.tar.gz
SUMS
tar xf aria.tar.xz
tar xf ssl.tar.gz
# Android 可能没有 /dev/stdin 节点，直接使用继承的标准输入描述符。
sed -i 's@if (!f.exists() || f.isDir()) {@if (filename != "/dev/stdin" \&\& (!f.exists() || f.isDir())) {@' aria2-1.37.0/src/download_helper.cc
base=$PWD
export TMPDIR="$base/tmp"
mkdir -p "$TMPDIR"
export PATH="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
cd openssl-3.5.10
if [ ! -f libssl.a ]; then
  ./Configure android-arm64 -D__ANDROID_API__=24 no-shared no-tests no-apps no-module no-engine no-legacy no-dso no-docs no-asm -Os --prefix="$base/install"
  make -j3 build_libs > "$base/ssl.log" 2>&1 || { tail -60 "$base/ssl.log"; exit 1; }
fi
export CC=aarch64-linux-android24-clang CXX=aarch64-linux-android24-clang++ AR=llvm-ar RANLIB=llvm-ranlib STRIP=llvm-strip
export OPENSSL_CFLAGS="-I$PWD/include" OPENSSL_LIBS="$PWD/libssl.a $PWD/libcrypto.a -ldl"
export PKG_CONFIG_LIBDIR="$base/install/lib/pkgconfig"
cd ../aria2-1.37.0
if [ ! -f Makefile ]; then
  CXXFLAGS="-Os -fPIE -ffunction-sections -fdata-sections" CFLAGS="-Os -fPIE" LDFLAGS="-pie -static-libstdc++ -Wl,--gc-sections,-z,max-page-size=16384" ./configure --host=aarch64-linux-android --disable-nls --disable-shared --disable-bittorrent --disable-metalink --without-libxml2 --without-libexpat --without-libcares --without-gnutls --without-libssh2 --without-sqlite3 --with-openssl
  grep -q '^#define HAVE_OPENSSL 1' config.h
fi
make -j3 -C deps
make -j3 -C src aria2c
llvm-strip -o "$base/libaria2c.so" src/aria2c
llvm-readelf -d "$base/libaria2c.so" | grep NEEDED
cd "$base"
install -Dm755 libaria2c.so "$dest/jniLibs/arm64-v8a/libaria2c.so"
install -Dm644 aria2-1.37.0/COPYING "$dest/assets/licenses/aria2.txt"
install -Dm644 openssl-3.5.10/LICENSE.txt "$dest/assets/licenses/openssl.txt"
install -Dm644 "$root/tools/build-aria2.sh" "$dest/assets/licenses/aria2-build.txt"
