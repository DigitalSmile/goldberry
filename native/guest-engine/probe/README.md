# Shared engine probe

This test runs a trusted shared engine in a fresh JDK 25 process. Each
child uses FFM to load one library and call its C `main` on the same
platform thread. QEMU may call `exit` itself. The library and UTF-8
arguments live until the child exits. The parent checks serial responses
and exit status without loading QEMU.

QEMU's Tiny Code Generator (TCG) emulates the guest CPU in software.
On Apple Silicon, [Hypervisor.framework (HVF)](https://developer.apple.com/documentation/hypervisor)
can run an ARM guest on the host CPU with hardware virtualization.
The [packaged check](#run-the-packaged-worker) selects just one of these.

## Development checks

Run the fixture with a C compiler and Bash from the repository root.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"  # JDK 25
python3 -B -m unittest discover -s native/guest-engine/probe/macos -v
native/guest-engine/probe/run.sh
```

The fixture checks `argc`, `argv[0]`, spacing, empty and UTF-8 arguments,
the final null pointer and both ways of exiting. It needs no engine build.

For the PC test, install NASM and pass the [engine build](../README.md)
and the matching Reims PC firmware directory.

```sh
native/guest-engine/probe/run.sh "$build" "$reims/pc-bios"
```

The test also reads `--version` from the shared `qemu-img`, `qemu-system-x86_64`
and `qemu-system-aarch64` tools. It boots a read-only x86 floppy image with
TCG, checks the serial handshake and waits for the guest to power off via
ACPI. It starts two fresh workers, waits for both guests to announce
readiness and then checks a different echo from each. The second guest must
still respond after the first worker has exited. Each child has a 60-second
hang guard. The script removes the temporary classes, fixture and disk image.

## Optional AArch64 guest

Assemble [virt.S](virt.S) with an AArch64 assembler and extract its raw
text section. For example, with LLVM tools run the following commands.

```sh
probe=native/guest-engine/probe
llvm-mc -triple=aarch64-none-elf -filetype=obj "$probe/virt.S" -o "$build/virt.o"
llvm-objcopy -O binary -j .text "$build/virt.o" "$build/virt.bin"
"$probe/run.sh" "$build" "$reims/pc-bios" "$build/virt.bin"
```

The third argument repeats the lifecycle checks with AArch64 after x86. The
`virt` machine loads the 44-byte guest directly under TCG. It announces
readiness through the PL011 serial port, echoes a token and requests
power-off through PSCI. Success requires both the echo and a zero exit.

## Package the worker

Build the [three private libraries](../README.md) for the current host.
Assemble `virt.bin` as above. On Apple Silicon, use a native arm64 JDK
and the LLVM tools from `$(brew --prefix llvm)/bin` if needed. Use a new
output directory. The probe includes the engine libraries, test payloads,
PC firmware and a minimal Java runtime. Keep this local experiment private.

```sh
probe=native/guest-engine/probe
"$probe/package.sh" "$build" "$reims/pc-bios" "$build/virt.bin" "$work/image"
```

On Linux, keep the system libraries used by the build, including GLib,
available. On macOS the [staging script](macos/stage.py) copies the
non-system dylibs, replaces paths to the build machine with
`@loader_path` references and rechecks the resulting dependency graph.
It rejects ambiguous paths, name collisions and unsupported layouts.

On macOS the default is a local ad hoc signature. For a Developer ID
rehearsal, use a separate output directory and append
`--sign "<team or user name>"` to the command. This opts into
[jpackage signing](https://docs.oracle.com/en/java/javase/25/docs/specs/man/jpackage.html)
using the local keychain. Neither mode signs your installed JDK.
Record which signature you tested. Ad hoc testing leaves distribution
signing, notarization and validation on a clean Mac open.

## Run the packaged worker

Move the whole image out of its build directory. Run from the repository
root, substituting the path to the moved image. The verifier supplies an
empty working directory and a minimal environment without `JAVA_HOME`.
Each child starts through the same packaged launcher as its parent.

```sh
# Linux x64 or ARM64
"$probe/verify.sh" "/path/to/GoldberryProbe" tcg

# Apple Silicon
"$probe/verify.sh" "/path/to/GoldberryProbe.app" tcg
"$probe/verify.sh" "/path/to/GoldberryProbe.app" hvf
```

On the Mac, the verifier checks the signature and the actual launcher's
[hypervisor and JIT entitlements](macos/entitlements.plist). The worker
checks that the thread loading the library is the initial native thread.
For HVF, `sysctl -n kern.hv_support` must return `1`. The AArch64 profile
uses the host CPU and a userspace interrupt controller. A missing or
unusable hypervisor fails the check. There is no fallback to TCG.

Expect a version banner for each library and a successful restart and
concurrent run for `pc-tcg` and `arm-tcg` in software mode or `arm-hvf`
in hardware mode. These small guests exercise the entry point and worker
lifetime. Managed OS images, application builds and a versioned engine
ABI remain separate checks.
