#!/usr/bin/env bash
# Disposable, offline Linux x64 probe built from a trusted JDK and Wrapper distribution.
set -euo pipefail
umask 022
if [[ $(uname -sm) != "Linux x86_64" || $# -lt 2 || $# -gt 3 || -L $2 ||
      ($# == 2 && -e $2) || ($# == 3 && (($3 != --native && $3 != --cloud) || (-e $2 && ! -d $2))) ]]; then
    echo "Usage on Linux x64: $0 <agent.jar> <new-initramfs-path>" >&2
    echo "                     $0 <agent.jar> <cache-directory> (--native|--cloud)" >&2
    exit 2
fi
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 25 installation}"
JAVA_HOME=$(realpath -e -- "$JAVA_HOME")
agent=$(realpath -e -- "$1")
if ! grep -q '^JAVA_VERSION="25[."]' "$JAVA_HOME/release"; then
    echo "The Linux probe needs JDK 25." >&2
    exit 1
fi
if [[ $# == 3 ]]; then
    for property in 'IMPLEMENTOR="GraalVM Community"' 'GRAALVM_VERSION="25.4.4.1.1"' \
        'JAVA_RUNTIME_VERSION="25.0.4.1.1+1-jvmci-25.4-b23"' 'OS_NAME="Linux"' 'OS_ARCH="x86_64"' 'LIBC="gnu"'; do
        if ! grep -Fxq "$property" "$JAVA_HOME/release"; then
            echo "The native probe needs GraalVM Community 25.4.4.1.1 with $property." >&2
            exit 1
        fi
    done
    if [[ ! -x $JAVA_HOME/bin/native-image ]]; then
        echo "Missing executable $JAVA_HOME/bin/native-image" >&2
        exit 1
    fi
fi
here=$(cd "$(dirname "$0")" && pwd -P)
properties=${GOLDBERRY_WRAPPER_PROPERTIES:-$here/../../../../gradle/wrapper/gradle-wrapper.properties}
dist=$(sed -nE 's#^distributionUrl=.*/(gradle-[0-9.]+-(bin|all))\.zip\r?$#\1#p' "$properties")
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists
markers=("$cache/$dist"/*/"$dist.zip.ok")
if [[ -z $dist || ${#markers[@]} != 1 || ! -f ${markers[0]} ]]; then
    echo "Expected one cached $dist distribution in $cache. Run ./gradlew --version first." >&2
    exit 1
fi
source_dir=$(realpath -e -- "$(dirname "${markers[0]}")")
distribution=("$source_dir/${dist%-*}" "$source_dir/$dist.zip.ok")
jdk=("$JAVA_HOME"/{bin,conf,lib,release})
if [[ ${3-} == --cloud ]]; then
    output=toolchain.tar
    runtime=()
else
    output=initramfs
    busybox=$(command -v busybox)
    libraries=(/lib/x86_64-linux-gnu/{libc.so.6,libdl.so.2,libpthread.so.0,librt.so.1,libm.so.6}
        /lib/x86_64-linux-gnu/{libgcc_s.so.1,libstdc++.so.6,libz.so.1})
    runtime=("$busybox" /lib64/ld-linux-x86-64.so.2 "${libraries[@]}" /usr/lib/locale/C.utf8)
fi
parent=$(dirname "$2")
if [[ $# == 3 ]]; then
    mkdir -p -m 700 -- "$2"
    parent=$(cd "$2" && pwd -P)
    if [[ ! -O $parent ]] || (( 8#$(stat -c %a "$parent") & 0022 )); then
        echo "Use an owned image cache directory without group or other write access." >&2
        exit 1
    fi
fi
scratch=$(mktemp -d "$parent/.goldberry-linux.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
root=$scratch/root
if [[ $# == 3 ]]; then
    jdk+=("$JAVA_HOME"/{include,jmods})
    major=$(/usr/bin/gcc -dumpversion)
    gcc_dir=gcc/x86_64-linux-gnu/$major
    tools=(/usr/bin/{gcc,cc,as,ld,ar,nm,ranlib,objcopy,objdump,readelf,strip,strings}
        /usr/libexec/"$gcc_dir"/{cc1,collect2,lto-wrapper,liblto_plugin.so})
    # Restrict headers and linker inputs to the installed development packages.
    {
        printf '%s\n' "${tools[@]}" /usr/lib/x86_64-linux-gnu/{libmvec.so.1,libgcc_s.so.1} \
            /usr/lib/"$gcc_dir"/{crt*.o,libgcc*,liblto_plugin.so,libatomic.so,libstdc++.so}
        dpkg-query -L libc6-dev linux-libc-dev zlib1g-dev "libgcc-$major-dev" |
            grep -E '^/usr/((lib/gcc/[^/]+/[0-9]+/)?include/.+\.h|lib/x86_64-linux-gnu/[^/]+\.(a|o|so))$' || exit 1
        env -i PATH=/usr/bin:/bin LC_ALL=C ldd "${tools[@]}" |
            awk '$2 == "=>" { sub("^/lib/", "/usr/lib/", $3); if ($3 !~ "^/usr/lib/x86_64-linux-gnu/") exit 1; print $3 }'
    } | LC_ALL=C sort -u > "$scratch/compiler"
    if [[ $3 == --cloud ]]; then
        # Keep the cloud image's runtime and dynamic loader together.
        sed -i -E '/\/lib(c|m|mvec|gcc_s|z|zstd|gmp)\.so\.[0-9]+$/d' "$scratch/compiler"
    fi

    # Hash exactly the selected inputs, including file modes but ignoring timestamps.
    archive=(tar -cP --format=gnu --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner)
    key=$({
        echo "$output"
        "${archive[@]}" --exclude='*/lib/src.zip' -- "${jdk[@]}" "${distribution[@]}" || exit 1
        "${archive[@]}" -h -T "$scratch/compiler" -C "$here" -- image.sh "$agent" "${runtime[@]}"
    } | sha256sum | cut -d' ' -f1)
    entry="$parent/$key"
    # Lock the cache directory without creating or truncating a lock file.
    exec 9<"$parent"
    flock 9
    if [[ -e $entry || -L $entry ]]; then
        if [[ -L $entry || -L $entry/$output || ! -f $entry/$output ||
              -L $entry/SHA256SUMS || ! -f $entry/SHA256SUMS ]] ||
                ! (cd "$entry" && sha256sum "$output" | cmp -s - SHA256SUMS); then
            echo "Damaged native image cache entry: $entry" >&2
            exit 1
        fi
        echo "$entry/$output"
        exit 0
    fi
fi

publish() {
    mkdir -m 700 "$scratch/entry"
    mv "$scratch/image" "$scratch/entry/$output"
    (cd "$scratch/entry" && sha256sum "$output" > SHA256SUMS && chmod 400 "$output" SHA256SUMS)
    mv -T "$scratch/entry" "$entry"
    echo "$entry/$output"
}

wrapper=$root/home/build/.gradle/wrapper/dists/$dist/${source_dir##*/}
mkdir -p "$root/jdk" "$wrapper"
cp -R "${distribution[@]}" "$wrapper/"
cp -R "${jdk[@]}" "$root/jdk/"
install -m 644 "$agent" "$root/agent.jar"
if [[ $# == 3 ]]; then
    xargs -d '\n' cp -L --parents -t "$root/" < "$scratch/compiler"
    if [[ $3 == --cloud ]]; then
        "${archive[@]}" -C "$root" --exclude='*/lib/src.zip' -- agent.jar home/build/.gradle jdk usr > "$scratch/image"
        publish
        exit 0
    fi
fi
mkdir -p "$root"/{bin,dev,etc,lib,lib64,proc,sys,tmp,usr/lib/locale}
cp -R /usr/lib/locale/C.utf8 "$root/usr/lib/locale/"
cp -L /lib64/ld-linux-x86-64.so.2 "$root/lib64/"
cp -L "${libraries[@]}" "$root/lib/"
cp "$busybox" "$root/bin/busybox"
if [[ $# == 3 ]]; then
    ln -s ../../bin/env "$root/usr/bin/env"
    ln -s ../usr/lib/x86_64-linux-gnu "$root/lib/x86_64-linux-gnu"
else
    ln -s ../bin "$root/usr/bin"
fi
echo 'build:x:1000:1000:Build:/home/build:/bin/sh' > "$root/etc/passwd"
echo 'build:x:1000:' > "$root/etc/group"
echo '127.0.0.1 localhost guest' > "$root/etc/hosts"
cat > "$root/init" <<'INIT'
#!/bin/busybox sh
set -eu
export PATH=/bin:/jdk/bin JAVA_HOME=/jdk LANG=C.UTF-8
if [ -x /usr/bin/gcc ]; then export PATH=/usr/bin:$PATH; fi
/bin/busybox --install -s /bin
mount -t devtmpfs devtmpfs /dev
exec </dev/console >/dev/console 2>&1
mount -t proc proc /proc
mount -t sysfs sysfs /sys
hostname guest
ip link set lo up
chmod 1777 /tmp
chown -R build:build /home/build
cd /home/build
until [ -c /dev/vport0p1 ]; do sleep 1; done
# Limit JIT work under TCG for the agent, Wrapper, daemon and application.
su build -c 'export JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1; exec java -cp /agent.jar dev.goldberry.guest.probe.agent.GuestAgent' \
    <>/dev/vport0p1 >&0 || echo "Guest agent failed" >&2
poweroff -f
INIT
chmod 755 "$root/init"
(
    cd "$root"
    find . ! -path ./jdk/lib/src.zip -print0 | cpio --quiet --null -o -H newc --owner=0:0
) > "$scratch/image"
if [[ $# == 3 ]]; then
    publish
else
    chmod 600 "$scratch/image"
    ln -T "$scratch/image" "$2"
fi
