# Shared QEMU feasibility build

This maintainer experiment builds private QEMU system and image libraries
for the [isolated JDK 25 probe](probe/README.md). The application plugin
does not fetch, load or distribute these libraries.

## Source and patch selection

[The lock](sources.ini) pins [Reims 11.1.90](https://github.com/steelbrain/qemu-reims-vgpu/tree/6770eb3195623444f7624ec2c86f2d998f54af14)
as the build input. [UTM 10.0.12](https://github.com/utmapp/qemu/tree/8ab298bc52158e52bbaf91b7f91b75d46d7384c9)
is the reference for the [local Meson port](shared-engine.patch).
The versions have different build graphs. The port reuses Reims's system
objects, target stubs, entry points and dependencies. The ordinary
executables keep their original link rules.

| UTM change | Goldberry choice |
|---|---|
| [Shared system library](https://github.com/utmapp/qemu/commit/e034ab0b4dd9ba3a5a70d9910ad5b863ef256616) | Build a position-independent library per system target with an explicit Ninja request. Include `system/main.c` so Reims owns startup, lock transfer, the event loop and shutdown. |
| [Disable plugins](https://github.com/utmapp/qemu/commit/3428101c02857456a68a59c93d195e4d89f1e845) | Disable plugins and modules. Restrict the export list to `main`. |
| [Shared qemu-img](https://github.com/utmapp/qemu/commit/cc24c9b7cbeae33b651e17819e447b9280119b19) | Build the image tool separately. Run each invocation in its own worker. |
| [Move RCU thread registration](https://github.com/utmapp/qemu/commit/fc43b65e0613ea629b64571db63fc17975fa173e) | Keep Reims's constructor registration. The same platform thread loads the library and invokes `main`. Verify the constructor thread on Darwin during qualification. |

The process is the lifetime boundary. Keep the library loaded until the
worker exits. Never re-enter `main` or load a second engine into the same
worker. This entry point is private to the probe. The versioned adapter,
signed macOS worker and Ambrosia boot need separate qualification.

## Prepare the source and output directories

Run from the repository root with Git, Bash, a C toolchain, pkg-config,
GLib and zlib development files, Ninja and Python with venv, pip,
setuptools and wheel. QEMU carries Meson and its Python support wheels.
The full probe also needs JDK 25 and NASM.

```sh
python3 -B -m unittest discover -s native/guest-engine -v
work=$(mktemp -d "${TMPDIR:-/tmp}/goldberry-engine.XXXXXXXX")
reims="$work/reims"
build="$work/build"
python3 -B native/guest-engine/prepare.py "$reims"
```

Source preparation fetches the exact Reims commit, applies the patch to
a new checkout and compares the resulting Git tree with the lock. It
then reads the pinned `dtc` and `keycodemapdb` commits from that tree's
Meson wraps. To repeat offline, use
`python3 -B native/guest-engine/prepare.py --local "$reims" "$work/copy"`
with a complete checkout and both subproject repositories. Local edits
are ignored. A pre-existing destination is refused.

[The build script](build.sh) runs
`python3 -B native/guest-engine/prepare.py --check "$reims"` before
configuring offline. It verifies the staged port, the two subproject
revisions and local changes. Choose an empty build directory outside the
source tree or reuse a previous build of that checkout. QEMU rejects
whitespace and colons in these paths. Set `JOBS` to change the default
of four Ninja jobs.

## Build on Linux

Use an x64 or arm64 shell. Both system targets use TCG. KVM, HVF and the
Reims virtual GPU are disabled. The script checks that each of the three
shared objects exports only `main`.

```sh
native/guest-engine/build.sh "$reims" "$build"
native/guest-engine/probe/run.sh "$build" "$reims/pc-bios"
```

The probe checks all three versions and boots the x86 guest. To boot
the [AArch64 guest](probe/README.md#optional-aarch64-guest) as well,
supply its assembled image as the third argument.

## Build on Apple Silicon

Use a native arm64 shell, Xcode command line tools with the macOS SDK,
and arm64 dependencies. Use the same prepared inputs as on Linux.

```sh
native/guest-engine/build.sh "$reims" "$build"
```

The script requires TCG for both targets and HVF for AArch64 only. It
checks the generated target headers, the arm64 slice of each dylib, its
single exported symbol `_main` and the AArch64 engine's link to
`Hypervisor.framework`. Review the printed `otool -L` output before
packaging. Check GLib and its transitive dependencies for references to
the build machine. The linker reserves space to rewrite install names in
staged copies. The script leaves the libraries in the build directory.

Use the [worker probe](probe/README.md) for execution. The
[Reims entry point](https://github.com/steelbrain/qemu-reims-vgpu/blob/6770eb3195623444f7624ec2c86f2d998f54af14/system/main.c)
keeps the Core Foundation run loop on the initial thread and hands the
emulator loop to a separate thread. Check that
[`rcu_init`](https://github.com/steelbrain/qemu-reims-vgpu/blob/6770eb3195623444f7624ec2c86f2d998f54af14/util/rcu.c#L488)
runs on the same thread as the entry point. Exercise the signed worker
with the [Hypervisor entitlement](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.hypervisor)
for HVF and [JIT entitlement](https://developer.apple.com/documentation/bundleresources/entitlements/com.apple.security.cs.allow-jit)
for executable memory under the hardened runtime. A successful link alone
leaves these runtime checks open.

## Rebase the port

1. Inspect the new Reims and UTM commits, including the dependency lists,
   PIC flags, plugin settings, RCU registration and thread handoff. Record
   full commit IDs in the lock and check each UTM reference with
   `git merge-base --is-ancestor <change> <utm-revision>` in the donor clone.
2. Reapply the port in a disposable Reims checkout. Review the staged
   changes with `git diff --cached --check` and `git diff --cached`.
   Regenerate the patch with `git diff --cached --full-index`, preserving
   its attribution, and update `port.tree` from `git write-tree`.
3. Repeat preparation in a fresh directory. Build both engines and the
   image tool, check exports, and rerun the process and boot probes.
   Record the tested host and outstanding platforms in
   [verification](../../docs/verification.md).

The patch header records its license and attribution. See the
[QEMU license and firmware notes](https://github.com/steelbrain/qemu-reims-vgpu/blob/6770eb3195623444f7624ec2c86f2d998f54af14/LICENSE)
in the pinned source. This experiment ships no QEMU binaries or firmware.
