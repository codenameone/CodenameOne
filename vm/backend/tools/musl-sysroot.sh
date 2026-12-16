#!/bin/sh
# Builds the sysroot cn1:backend-package links a static Linux binary against when
# it cross-compiles (-Dcn1.backend.target=musl-x86_64 or musl-arm64).
#
#   musl-sysroot.sh <x86_64|arm64> <out-dir>
#
# NOTHING IS EMULATED. The container runs at the host's own architecture
# (arm64 on Apple silicon); apk installs the TARGET architecture's packages into
# <out-dir> with --arch, verifying them against Alpine's signing keys like any
# install, and runs none of them (--no-scripts). libcurl is then cross-compiled
# into the same tree with clang --target. The emulated route (package.sh under
# qemu) takes ~25 minutes per build and once took the podman VM down with it.
#
# The result is reusable: build it once per target, then point
# -Dcn1.backend.sysroot at it (default ~/.codenameone/sysroot/<target>).
#
# Contents: musl, the gcc runtime (crt objects, libgcc), static OpenSSL, zlib,
# nghttp2, and a minimal static libcurl WITH HTTP/2 -- FCM and APNs refuse
# HTTP/1.1, and a curl built without nghttp2 took every push delivery down
# (BuildCloud, 2026-12-07); the script fails rather than produce one.
set -eu
ARCH="${1:?usage: musl-sysroot.sh <x86_64|arm64> <out-dir>}"
OUT="${2:?usage: musl-sysroot.sh <x86_64|arm64> <out-dir>}"
case "$ARCH" in
    x86_64) APK_ARCH=x86_64; TRIPLE=x86_64-alpine-linux-musl ;;
    arm64|aarch64) APK_ARCH=aarch64; TRIPLE=aarch64-alpine-linux-musl ;;
    *) echo "unknown arch $ARCH (x86_64 or arm64)" >&2; exit 2 ;;
esac
ALPINE=3.20
CURL_VER=8.7.1
CURL_SHA256=f91249c87f68ea00cf27c44fdfa5a78423e41e71b7d408e5901a9896d905c495
ENGINE="${CN1_BACKEND_ENGINE:-$(command -v podman || command -v docker)}"
[ -n "$ENGINE" ] || { echo "podman or docker is required" >&2; exit 2; }
mkdir -p "$OUT"
OUT_ABS=$(cd "$OUT" && pwd -P)
# Pinned to this machine's architecture: a locally cached alpine image of the
# other one would otherwise be picked and run under emulation, without a word.
case "$(uname -m)" in arm64|aarch64) HOST_PLATFORM=linux/arm64 ;; *) HOST_PLATFORM=linux/amd64 ;; esac
# Capped: a sysroot is small work, and an uncapped build has taken the VM down.
"$ENGINE" run --rm --platform "$HOST_PLATFORM" --pull missing --memory 4g --cpus 4 -v "$OUT_ABS:/sysroot" "alpine:$ALPINE" sh -euc "
    apk add --no-cache clang lld make perl curl alpine-keys >/dev/null
    # The image trusts only its own architecture's signing keys; alpine-keys
    # carries every architecture's, so the target's packages verify too.
    KEYS=/usr/share/apk/keys/$APK_ARCH
    [ -d \$KEYS ] || { echo 'no signing keys for $APK_ARCH' >&2; exit 1; }
    rm -rf /sysroot/* /sysroot/.[!.]* 2>/dev/null || true
    mkdir -p /sysroot/etc/apk
    cp -r \$KEYS /sysroot/etc/apk/keys
    cp /etc/apk/repositories /sysroot/etc/apk/repositories
    apk --root /sysroot --arch $APK_ARCH --initdb --no-scripts --no-cache \
        --keys-dir \$KEYS --repositories-file /etc/apk/repositories \
        add musl-dev linux-headers gcc openssl-dev openssl-libs-static \
            zlib-dev zlib-static nghttp2-dev nghttp2-static >/dev/null
    GCCDIR=\$(ls -d /sysroot/usr/lib/gcc/$TRIPLE/* | head -1)
    [ -f \"\$GCCDIR/crtbeginT.o\" ] || { echo 'no gcc runtime in the sysroot' >&2; exit 1; }
    cd /tmp
    curl -fsSL --retry 5 https://curl.se/download/curl-$CURL_VER.tar.gz -o curl.tgz
    echo '$CURL_SHA256  curl.tgz' | sha256sum -c - >/dev/null
    tar xzf curl.tgz && cd curl-$CURL_VER
    # The CA bundle path compiled in is only a default: the runtime looks for the
    # host's own bundle when this one is missing (cn1_backend_web.c).
    ./configure --host=$TRIPLE CC=\"clang --target=$TRIPLE --sysroot=/sysroot\" \
        LDFLAGS=\"-fuse-ld=lld -B\$GCCDIR -L\$GCCDIR\" \
        --disable-shared --enable-static --with-openssl=/sysroot/usr \
        --with-nghttp2=/sysroot/usr --without-brotli --without-libpsl --without-libidn2 \
        --without-zstd --disable-ares --disable-ldap --disable-ldaps --disable-rtsp \
        --disable-dict --disable-telnet --disable-tftp --disable-pop3 --disable-imap \
        --disable-smtp --disable-gopher --disable-mqtt --disable-manual \
        --with-ca-bundle=/etc/ssl/certs/ca-certificates.crt --with-ca-fallback \
        --prefix=/sysroot/opt/curlstatic >/dev/null
    grep -q '^#define USE_NGHTTP2 1' lib/curl_config.h \
        || { echo 'libcurl configured without HTTP/2' >&2; exit 1; }
    make -s -j4 -C lib >/dev/null && make -s -C lib install >/dev/null \
        && make -s -C include install >/dev/null
    echo $TRIPLE > /sysroot/.cn1-sysroot
"
[ -f "$OUT_ABS/opt/curlstatic/lib/libcurl.a" ] || { echo "the libcurl build failed" >&2; exit 1; }
echo "sysroot for $ARCH ready at $OUT_ABS"
