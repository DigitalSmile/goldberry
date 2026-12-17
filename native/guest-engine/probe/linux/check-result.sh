#!/usr/bin/env bash
# Boot the relocated native fixture without a compiler, JDK or host mount.
set -euo pipefail
if [[ $# != 2 || $(uname -sm) != "Linux x86_64" ]]; then
    echo "Usage: $0 <GoldberryProbe> <completed-job-dir>" >&2
    exit 2
fi
worker=$(cd "$1" && pwd -P)/bin/GoldberryProbe
job=$(cd "$2" && pwd -P)
scratch=$(mktemp -d "${TMPDIR:-/tmp}/goldberry-native-smoke.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
cd "$scratch"
cp "$job"/{vmlinuz,linuxboot.bin,linuxboot_dma.bin} .
mkdir -p root/{bin,dev,proc,sys,tmp,lib,lib64} 'root/moved counter'
cp "$(command -v busybox)" root/bin
cp -L /lib64/ld-linux-x86-64.so.2 root/lib64/
cp -L /lib/x86_64-linux-gnu/{libc.so.6,libz.so.1} root/lib/
for name in counter goldberry-native-libraries.tsv libcounter.so libsupport.so; do
    file=$job/result/$name
    [[ -f $file && ! -L $file && -s $file ]]
    cp "$file" 'root/moved counter/'
done
cat > root/init <<'INIT'
#!/bin/busybox sh
export PATH=/bin
/bin/busybox --install -s /bin
mount -t devtmpfs devtmpfs /dev
exec </dev/console >/dev/console 2>&1
mount -t proc proc /proc
mount -t sysfs sysfs /sys
cd /tmp || exit 1
exe='/moved counter/counter'
descriptor='/moved counter/goldberry-native-libraries.tsv'
support='/moved counter/libsupport.so'
# A descriptor in the working directory cannot stand in for the installed one.
if "$exe" --test && "$exe" &&
    mv "$descriptor" /tmp/ && ! "$exe" 2>/missing-descriptor.log &&
    mv /tmp/goldberry-native-libraries.tsv "$descriptor" && "$exe" &&
    mv "$support" /tmp/absent && ! "$exe" 2>/failure.log &&
    mv /tmp/absent "$support" && "$exe"; then
    echo 'Native counter verified'
fi
poweroff -f
INIT
chmod 755 root/init
(cd root && find . -print0 | cpio --quiet -0o -H newc --owner=0:0) > initramfs
# Use the smaller PC profile. This guest needs only the console.
timeout -k 5s 180s "$worker" linux-engine "$(cat /proc/sys/kernel/random/uuid)" JVM </dev/null
tr -d '\r' < console.log
tr -d '\r' < console.log | grep -Fx 'Native counter verified' >/dev/null
