#!/usr/bin/env bash
# Stage the Ubuntu 26.04 ARM64 kernel and compiler payload without running target programs.
set -euo pipefail
export LC_ALL=C
umask 022
if [[ $# -lt 2 || $# -gt 3 || ($# == 3 && $3 != --offline) || -L $2 ]]; then
    echo "Usage: $0 <agent.jar> <private-cache> [--offline]" >&2
    exit 2
fi
: "${JAVA_HOME:?Set JAVA_HOME to an unpacked Linux ARM64 GraalVM Community installation}"
jdk=$(realpath -e -- "$JAVA_HOME")
agent=$(realpath -e -- "$1")
for property in 'IMPLEMENTOR="GraalVM Community"' 'GRAALVM_VERSION="25.4.4.1.1"' \
        'JAVA_RUNTIME_VERSION="25.0.4.1.1+1-jvmci-25.4-b23"' 'OS_NAME="Linux"' 'OS_ARCH="aarch64"' 'LIBC="gnu"'; do
    if ! grep -Fxq "$property" "$jdk/release"; then
        echo "Expected Linux ARM64 GraalVM Community 25.4.4.1.1 with $property." >&2
        exit 1
    fi
done
if [[ ! -x $jdk/bin/native-image || ! -f $agent || ! -s $agent ]]; then
    echo "Missing Native Image or guest agent." >&2
    exit 1
fi

here=$(cd "$(dirname "$0")" && pwd -P)
properties=${GOLDBERRY_WRAPPER_PROPERTIES:-$here/../../../../gradle/wrapper/gradle-wrapper.properties}
dist=$(sed -nE 's#^distributionUrl=.*/(gradle-[0-9.]+-(bin|all))\.zip\r?$#\1#p' "$properties")
markers=("${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/$dist"/*/"$dist.zip.ok")
if [[ -z $dist || ${#markers[@]} != 1 || ! -f ${markers[0]} ]]; then
    echo "Expected a single cached $dist Wrapper distribution." >&2
    exit 1
fi
source_dir=$(realpath -e -- "$(dirname "${markers[0]}")")
if [[ ! -x $source_dir/${dist%-*}/bin/gradle ]]; then
    echo "Incomplete $dist Wrapper distribution." >&2
    exit 1
fi
mkdir -p -m 700 -- "$2"
cache=$(cd "$2" && pwd -P)
if [[ ! -O $cache ]] || (( 8#$(stat -c %a "$cache") & 0077 )); then
    echo "Use a private cache directory owned by the current user." >&2
    exit 1
fi
exec 9<"$cache"
flock 9
scratch=$(mktemp -d "$cache/.arm64.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
root=$scratch/root

offline=${3-}
fetch_verified() {
    local digest=$1 url=$2 archive=$3 file=$3
    if [[ ! -e $archive && ! -L $archive ]]; then
        if [[ $offline == --offline ]]; then
            echo "Missing offline ARM64 package: $archive" >&2
            exit 1
        fi
        file=$scratch/download
        curl --disable --proto '=https' --fail --silent --show-error --retry 2 --max-time 300 \
            --max-filesize 33554432 "$url" -o "$file"
    fi
    if [[ ! -f $file || -L $file || $(sha256sum < "$file" | cut -d' ' -f1) != "$digest" ]]; then
        echo "Damaged ARM64 package: $archive" >&2
        exit 1
    fi
    if [[ $file != "$archive" ]]; then mv -T "$file" "$archive"; fi
}

# From the signed Ubuntu resolute release, main/binary-arm64/Packages.xz.
while read -r digest path; do
    archive=$cache/${path##*/}
    fetch_verified "$digest" "https://ports.ubuntu.com/ubuntu-ports/$path" "$archive"
    dpkg-deb --extract "$archive" "$root"
done <<'PACKAGES'
e3483ce05b22e201393a40a8cea4414144dc73f45ca902dcc026123f76312d6a pool/main/g/gcc-15/gcc-15-aarch64-linux-gnu_15.2.0-16ubuntu1_arm64.deb
57e316dfd840b2483a7e9db8af05f240712afa0f15f2d0f3a4426723c11646a7 pool/main/g/gcc-15/cpp-15-aarch64-linux-gnu_15.2.0-16ubuntu1_arm64.deb
26ff0ce39c131c35432e07cf62120ca784c6d08f881c40d0b0cd7196c06a705a pool/main/b/binutils/binutils-aarch64-linux-gnu_2.46-3ubuntu2_arm64.deb
26060610ffbcb3e7260d113e659dbedfe0bacd5dd116affa3bde72431184d328 pool/main/g/glibc/libc6-dev_2.43-2ubuntu2_arm64.deb
d088c97ff459ab243eb369666dfc43b92f278556e45d72c2def4d7657d728fe4 pool/main/g/gcc-15/libgcc-15-dev_15.2.0-16ubuntu1_arm64.deb
e86f6bbf7bebdc1958241b546ca9467c35fc29f57c01d4f0336c1908ca21f2fe pool/main/l/linux/linux-libc-dev_7.0.0-14.14_arm64.deb
6225185052192b092a309911f2f831d61d945e7ae17b13a63f4a5494319e4ea7 pool/main/z/zlib/zlib1g-dev_1.3.dfsg+really1.3.1-1ubuntu3_arm64.deb
7330868538614d28d452624846a30c8f253322b32de3630a4674dd7852fa5aa4 pool/main/i/isl/libisl23_0.27-1build1_arm64.deb
cfe352c39da9744f0c06666a788d6a6f624e97cc279d84a18c2f7f9f9b72f6bc pool/main/m/mpfr4/libmpfr6_4.2.2-3_arm64.deb
514b0bd679855353b1b72cba66f3fe880e53ce40ebbd98b7f04d812b79a07358 pool/main/m/mpclib3/libmpc3_1.3.1-3_arm64.deb
292c5ba71f96e31ebdda5b82f445d85a0aea3ae71cdf52b8d4730eb7cb89dcdc pool/main/b/binutils/libbinutils_2.46-3ubuntu2_arm64.deb
07fc52f17e42cb4006c16981e006e14afc5d0fba016946b271bafcc8a51820e0 pool/main/b/binutils/libctf0_2.46-3ubuntu2_arm64.deb
e1c8d7aea62a809c06c57f692d126ae161835b5ab4923c271c26d29d8f954b48 pool/main/b/binutils/libctf-nobfd0_2.46-3ubuntu2_arm64.deb
8f423b964f7f77946eca229256ebaef5e260546f5b458a1438ee2ab86e6ac689 pool/main/b/binutils/libsframe3_2.46-3ubuntu2_arm64.deb
ac36a808bb47c2f21337c131b5ae2510ced2efdcfe8a471073d335f4e9ad5098 pool/main/j/jansson/libjansson4_2.14-2build4_arm64.deb
PACKAGES

# This exact EFI image contains a zstd-compressed arm64 Image in its .linux section.
kernel=ubuntu-26.04-minimal-cloudimg-arm64-vmlinuz-generic
if [[ ! -e $cache/Image && ! -L $cache/Image ]]; then
    fetch_verified e5158ae0a8fe66c649b77e036632c1327d3b199a8a17debeea3f3b66dd010ea9 \
        "https://cloud-images.ubuntu.com/minimal/releases/resolute/release-20261215/unpacked/$kernel" "$cache/$kernel"
    dd if="$cache/$kernel" bs=1M skip=6441800B count=17445636B status=none | zstd -dc > "$scratch/Image"
    chmod 400 "$scratch/Image"
    mv -T "$scratch/Image" "$cache/Image"
fi
if [[ -L $cache/Image || ! -f $cache/Image ||
      $(sha256sum < "$cache/Image" | cut -d' ' -f1) != 3bd668ebdb4c934c86eaddb023e44502dab97ea4ed3d038386009e34bd5cbef5 ]]; then
    echo "Damaged ARM64 kernel: $cache/Image" >&2
    exit 1
fi

wrapper=$root/home/build/.gradle/wrapper/dists/$dist/${source_dir##*/}
mkdir -p "$root/jdk" "$wrapper"
cp -R "$source_dir/${dist%-*}" "${markers[0]}" "$wrapper/"
cp -R "$jdk"/{bin,conf,lib,release,include,jmods} "$root/jdk/"
install -m 644 "$agent" "$root/agent.jar"

# Link against the cloud image's own loader, glibc, libstdc++ and zlib.
(
    cd "$root"
    target=aarch64-linux-gnu
    gcc=gcc/$target/15
    ln -s "$target-gcc-15" usr/bin/gcc
    ln -s gcc usr/bin/cc
    ln -s libstdc++.so.6 "usr/lib/$target/libstdc++.so"
    binaries=(usr/bin/{cc,gcc} usr/bin/"$target"-{gcc-15,ld.bfd})
    for tool in as ld ar nm ranlib objcopy objdump readelf strip strings; do
        ln -s "$target-$tool" "usr/bin/$tool"
        binaries+=("usr/bin/$tool" "usr/bin/$target-$tool")
    done
    tar --format=gnu --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner --exclude='*/lib/src.zip' \
        -cf "$scratch/toolchain.tar" -- agent.jar home/build/.gradle jdk \
        usr/include "${binaries[@]}" \
        usr/libexec/"$gcc"/{cc1,collect2,lto-wrapper,liblto_plugin.so} \
        usr/lib/"$gcc"/{include,crt*.o,libgcc*,libatomic.so,liblto_plugin.so} \
        usr/lib/"$target"/{*.a,*.o,*.so,*.so.*}
)
digest=$(sha256sum "$scratch/toolchain.tar" | cut -d' ' -f1)
entry=$cache/$digest
if [[ -e $entry || -L $entry ]]; then
    if [[ -L $entry || -L $entry/toolchain.tar || ! -f $entry/toolchain.tar ]] ||
            ! cmp -s "$scratch/toolchain.tar" "$entry/toolchain.tar"; then
        echo "Damaged ARM64 toolchain: $entry" >&2
        exit 1
    fi
else
    mkdir -m 700 "$scratch/entry"
    chmod 400 "$scratch/toolchain.tar"
    mv "$scratch/toolchain.tar" "$scratch/entry/"
    mv -T "$scratch/entry" "$entry"
fi
echo "$entry/toolchain.tar"
