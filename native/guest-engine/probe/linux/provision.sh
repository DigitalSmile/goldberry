#!/bin/sh
# Runs once as cloud-init user data on the private Ubuntu Minimal disk.
set -eu
trap 'systemctl --no-block poweroff' EXIT
test "$(uname -m)" = @MACHINE@
. /etc/os-release
test "$ID:$VERSION_ID" = ubuntu:26.04
getconf GNU_LIBC_VERSION
if [ "$(uname -m)" = aarch64 ]; then
    # Early cloud-init sees /dev/block/253:0 before udev has resolved the ARM disk.
    growpart /dev/vda 1
    resize2fs /dev/vda1
fi
systemctl mask --now ssh.socket ssh.service systemd-networkd-wait-online.service
useradd -m -U -s /bin/sh build
tar --skip-old-files -xf /dev/vdb -C /
chown -R build:build /home/build

cat > /usr/local/bin/goldberry-job <<'JOB'
#!/bin/sh
set -eu
trap 'systemctl --no-block poweroff' EXIT
cd /home/build
set --
if [ "$(uname -m)" = x86_64 ]; then set -- "$(cat /sys/class/dmi/id/product_uuid)"; fi
until test -c /dev/vport0p1; do sleep 1; done
test "$(cat /sys/class/virtio-ports/vport0p1/name)" = dev.goldberry.agent
runuser -u build -- env JAVA_HOME=/jdk PATH=/jdk/bin:/usr/bin:/bin LANG=C.UTF-8 \
    JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1 /jdk/bin/java -cp /agent.jar \
    dev.goldberry.guest.probe.agent.GuestAgent "$@" <>/dev/vport0p1 >&0
JOB
chmod 755 /usr/local/bin/goldberry-job
cat > /etc/systemd/system/goldberry-job.service <<'UNIT'
[Unit]
Description=One Goldberry build

[Service]
ExecStart=/usr/local/bin/goldberry-job
StandardError=journal+console

[Install]
WantedBy=multi-user.target
UNIT
systemctl enable goldberry-job.service
touch /etc/cloud/cloud-init.disabled
runuser -u build -- sh -ec '
    cd /home/build
    test -r /agent.jar
    test -x .gradle/wrapper/dists/*/*/gradle-*/bin/gradle
    export JAVA_HOME=/jdk PATH=/jdk/bin:/usr/bin:/bin JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1
    native-image --version
    printf "%s\n" "#include <zlib.h>" "int main(void) { return !zlibVersion(); }" |
        gcc -x c - -lz -o check
    ./check
    rm check
'
sync
test -c /dev/vport0p1
test "$(cat /sys/class/virtio-ports/vport0p1/name)" = dev.goldberry.provision
printf 'READY\n' > /dev/vport0p1
echo 'Linux toolchain verified and readiness sent'
