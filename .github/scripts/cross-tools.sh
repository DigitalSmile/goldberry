#!/usr/bin/env bash
# Configure one disposable hosted builder. Never install a target package on the host.
set -euo pipefail

tools=native/cross/e2e/build/tools
mkdir -p "$tools"
case "$TARGET_ID" in
    linux-aarch64) arch=arm64; triple=aarch64-linux-gnu ;;
    linux-x64) arch=x64; triple=x86_64-linux-gnu ;;
    windows-x64|macos-aarch64) ;;
    *) echo "Unexpected target $TARGET_ID" >&2; exit 1 ;;
esac

case "$HOST_ID" in
    linux-*)
        sudo apt-get update
        if [[ "$TARGET_ID" == linux-* ]]; then
            # Ubuntu serves ARM64 and x64 from different archives. Extract the
            # pinned target zlib without adding a foreign architecture to apt.
            if [[ "$arch" == arm64 ]]; then
                mirror=https://ports.ubuntu.com/ubuntu-ports
                packages=(gcc-aarch64-linux-gnu libc6-dev-arm64-cross)
            else
                mirror=https://archive.ubuntu.com/ubuntu
                packages=(gcc-x86-64-linux-gnu libc6-dev-amd64-cross)
            fi
            sudo apt-get install -y "${packages[@]}"
            read -r sha package < <(grep '/zlib1g-dev_' "native/linux-cross/sysroot-$arch.sha256")
            curl -qfsSL --retry 3 --proto '=https' "$mirror/$package" -o "$tools/zlib.deb"
            echo "$sha  $tools/zlib.deb" | sha256sum --check -
            dpkg-deb -x "$tools/zlib.deb" "$tools/zlib"
            sudo install -m 644 "$tools/zlib/usr/lib/$triple/libz.a" "/usr/$triple/lib/"
        else
            sudo apt-get install -y lld-18
            echo /usr/lib/llvm-18/bin >> "$GITHUB_PATH"
        fi
        ;;
    macos-aarch64)
        brew install llvm lld zstd
        echo "$(brew --prefix llvm)/bin" >> "$GITHUB_PATH"
        echo "$(brew --prefix lld)/bin" >> "$GITHUB_PATH"
        if [[ "$TARGET_ID" == linux-* ]]; then
            bash native/linux-cross/prepare-sysroot.sh "$arch" "$tools/sysroot"
        fi
        ;;
    windows-x64)
        if [[ "$TARGET_ID" == linux-* ]]; then
            # Select Windows bsdtar ahead of the GNU tar in Git Bash.
            export PATH="$(cygpath -S):$PATH"
            python native/linux-cross/prepare-windows-sysroot.py "$arch" "$tools/sysroot"
        fi
        ;;
    *) echo "Unexpected host $HOST_ID" >&2; exit 1 ;;
esac

if [[ "$TARGET_ID" == windows-x64 ]]; then
    # The plugin checks both SHA-256 pins before extracting the import libraries.
    curl -qfsSL --retry 3 --proto '=https' -o "$tools/crt.vsix" \
        'https://download.visualstudio.microsoft.com/download/pr/67cf767c-5e71-47c2-a54a-cd5631e28942/9135b03c0df53c7a0aa9bef7230a1c2ff4263a0ee7baa7e419d034f484f6bb56/Microsoft.VC.14.44.17.14.CRT.x64.Store.base.vsix'
    curl -qfsSL --retry 3 --proto '=https' -o "$tools/sdk.nupkg" \
        'https://api.nuget.org/v3-flatcontainer/microsoft.windows.sdk.cpp.x64/10.0.26100.9457/microsoft.windows.sdk.cpp.x64.10.0.26100.9457.nupkg'
fi
