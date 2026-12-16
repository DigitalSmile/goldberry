# Shared engine probe

This standalone test runs a trusted shared engine in a fresh JDK 25 process.
The parent never loads native code from the build. Each child uses FFM to
load one library and call its C `main` on the same Java platform thread.
The library and UTF-8 argument vector live until the process exits. QEMU can
call `exit` itself, so the parent checks the process status in either case.

Run the fixture with a C compiler and Bash from the repository root.

```sh
export JAVA_HOME="$HOME/.sdkman/candidates/java/current"  # JDK 25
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

The third argument adds a fresh AArch64 worker after the PC checks. The
`virt` machine loads the 44-byte guest directly under TCG. It announces
readiness through the PL011 serial port, echoes a token and requests
power-off through PSCI. Success requires both the echo and a zero exit.

These small guests check the shared entry point and worker lifetime.
macOS entitlements, managed OS images, application builds and a versioned
engine ABI remain separate checks.
