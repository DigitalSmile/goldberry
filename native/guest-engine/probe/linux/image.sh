#!/usr/bin/env bash
# Disposable, offline Linux x64 probe built from a trusted JDK and Wrapper distribution.
set -euo pipefail
umask 022
if [[ $# != 2 || $(uname -sm) != "Linux x86_64" || -e $2 || -L $2 ]]; then
    echo "Usage on Linux x64: $0 <agent.jar> <new-initramfs-path>" >&2
    exit 2
fi
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 25 installation}"
if ! grep -q '^JAVA_VERSION="25[."]' "$JAVA_HOME/release"; then
    echo "The Linux probe needs JDK 25." >&2
    exit 1
fi
here=$(cd "$(dirname "$0")" && pwd -P)
dist=$(sed -n 's|^distributionUrl=.*/\(gradle-[0-9.]*-bin\)\.zip$|\1|p' \
    "$here/../../../../gradle/wrapper/gradle-wrapper.properties")
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists
markers=("$cache/$dist"/*/"$dist.zip.ok")
if [[ -z $dist || ${#markers[@]} != 1 || ! -f ${markers[0]} ]]; then
    echo "Expected one cached $dist distribution in $cache. Run ./gradlew --version first." >&2
    exit 1
fi
source_dir=$(dirname "${markers[0]}")
scratch=$(mktemp -d "$(dirname "$2")/.goldberry-linux.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
root=$scratch/root
wrapper=$root/home/build/.gradle/wrapper/dists/$dist/${source_dir##*/}
mkdir -p "$root"/{bin,dev,etc,jdk,lib,lib64,proc,sys,tmp,usr/lib/locale} "$wrapper"
cp -R "$source_dir/${dist%-bin}" "${markers[0]}" "$wrapper/"
cp -R "$JAVA_HOME"/{bin,conf,lib,release} "$root/jdk/"
cp -R /usr/lib/locale/C.utf8 "$root/usr/lib/locale/"
cp -L /lib64/ld-linux-x86-64.so.2 "$root/lib64/"
cp -L /lib/x86_64-linux-gnu/{libc.so.6,libdl.so.2,libpthread.so.0,librt.so.1,libm.so.6} \
    /lib/x86_64-linux-gnu/{libgcc_s.so.1,libstdc++.so.6,libz.so.1} "$root/lib/"
cp "$(command -v busybox)" "$root/bin/busybox"
ln -s ../bin "$root/usr/bin"
install -m 644 "$1" "$root/agent.jar"
echo 'build:x:1000:1000:Build:/home/build:/bin/sh' > "$root/etc/passwd"
echo 'build:x:1000:' > "$root/etc/group"
echo '127.0.0.1 localhost guest' > "$root/etc/hosts"
cat > "$root/init" <<'INIT'
#!/bin/busybox sh
set -eu
export PATH=/bin:/jdk/bin JAVA_HOME=/jdk LANG=C.UTF-8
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
chmod 600 "$scratch/image"
ln -T "$scratch/image" "$2"
