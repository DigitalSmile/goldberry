#!/bin/sh
# Runs once as cloud-init user data on the private Ubuntu Minimal disk.
set -eu
trap 'systemctl --no-block poweroff' EXIT
test "$(uname -m)" = x86_64
. /etc/os-release
test "$ID:$VERSION_ID" = ubuntu:26.04
getconf GNU_LIBC_VERSION
systemctl mask --now ssh.socket ssh.service systemd-networkd-wait-online.service
useradd -m -U -s /bin/sh build
tar --skip-old-files -xf /dev/vdb -C /
chown -R build:build /home/build

cat > /usr/local/bin/goldberry-job <<'JOB'
#!/bin/sh
set -eu
trap 'systemctl --no-block poweroff' EXIT
cd /home/build
boot=$(cat /sys/class/dmi/id/product_uuid)
until test -c /dev/virtio-ports/dev.goldberry.agent; do sleep 1; done
runuser -u build -- env JAVA_HOME=/jdk PATH=/jdk/bin:/usr/bin:/bin LANG=C.UTF-8 \
    JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1 /jdk/bin/java -cp /agent.jar \
    dev.goldberry.guest.probe.agent.GuestAgent "$boot" <>/dev/virtio-ports/dev.goldberry.agent >&0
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
printf 'READY\n' > /dev/virtio-ports/dev.goldberry.provision
