package dev.goldberry.guest.probe.ambrosia;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

/// Headless VMApple with either zero-filled media or one private restore.
/// The firmware and any restored files belong to the private working directory.
public record Ambrosia(boolean hvf, OptionalLong restoredId) {
    private static final long TEST_ID = 0x47424d41;

    public Ambrosia {
        if (restoredId.isPresent() && restoredId.getAsLong() == 0) {
            throw new IllegalArgumentException("A first boot needs a nonzero machine ID.");
        }
    }

    public String command() {
        return hvf ? "vmapple-hvf" : "vmapple-tcg";
    }

    private String ecid() {
        return "0x" + Long.toHexString(restoredId.orElse(TEST_ID));
    }

    /// Supply the same auxiliary and root disks to firmware and the OS, in that order.
    /// First boot must persist the Data volume and stop on the first reset.
    public String[] arguments() {
        return arguments(false);
    }

    /// A finalized disk needs an independent display check on its disposable
    /// copy. Reserve standard I/O for QMP and keep guest output off that pipe.
    public String[] setupArguments() {
        if (restoredId.isEmpty()) {
            throw new IllegalArgumentException("Setup requires a finalized VM.");
        }
        return arguments(true);
    }

    private String[] arguments(boolean setup) {
        var args = new ArrayList<>(List.of("qemu-system-aarch64", "-machine", "vmapple,uuid=" + ecid(),
                "-accel", hvf ? "hvf,kernel-irqchip=on" : "tcg,thread=multi", "-smp", "4", "-m", "8G",
                "-nodefaults", "-display", "none", "-no-reboot", "-bios", "ambrosia.bin"));
        if (setup) {
            args.addAll(List.of("-qmp", "stdio", "-serial", "file:serial.log", "-nic", "none"));
        } else {
            args.addAll(List.of("-chardev", "stdio,id=console,mux=on", "-serial", "chardev:console"));
        }
        if (restoredId.isPresent()) {
            args.addAll(List.of("-device", "loader,file=config.cpio,addr=0x120000000,force-raw=on"));
            if (!hvf && !setup) {
                args.addAll(List.of("-trace", "enable=arm_psci_call"));
            }
        }
        for (var id : List.of("aux", "root")) {
            var aux = id.equals("aux");
            var media = restoredId.isPresent()
                    ? "file=" + (aux ? "aux.img.trimmed" : "disk.img")
                    : "file.driver=null-co,file.read-zeroes=on,file.size=" + (aux ? "64M" : "64G");
            args.addAll(List.of("-drive", "if=pflash,format=raw," + media,
                    "-drive", "if=none,id=" + id + ",format=raw," + media,
                    "-device", "vmapple-virtio-blk-pci,variant=" + id + ",drive=" + id));
        }
        return args.toArray(String[]::new);
    }

    /// Distinguish a guest-requested PSCI SYSTEM_RESET from SYSTEM_OFF.
    /// Both stop an emulated VM with a zero status under `-no-reboot`.
    /// Drain stderr to EOF, forwarding diagnostics without retaining register values.
    public static void checkReset(BufferedReader trace) throws IOException {
        boolean reset = false;
        for (String line; (line = trace.readLine()) != null;) {
            if (line.startsWith("arm_psci_call ")) {
                reset |= line.startsWith("arm_psci_call PSCI Call x0=0x0000000084000009 ");
            } else {
                System.err.println(line);
            }
        }
        if (!reset) {
            throw new IOException("The emulated worker exited without a guest reset request.");
        }
    }

    /// Require evidence from this machine. A blank disk can only qualify firmware startup.
    public void checkSerial(BufferedReader serial) throws IOException {
        expect(serial, "ambrosia: Ambrosia 0.1.3");
        expect(serial, "ambrosia: 4 CPUs, RAM 0x100000000-0x300000000, ECID " + ecid());
        if (restoredId.isEmpty()) {
            expect(serial, "ambrosia: can't read the boot objects: GPT: no header signature at LBA 1");
            return;
        }
        boolean configured = false;
        boolean kernel = false;
        for (String line; (line = serial.readLine()) != null;) {
            if (line.startsWith("ambrosia: configuration: ")) {
                configured = true;
            } else if (configured && line.startsWith("ambrosia: kernel collection: ")) {
                kernel = true;
            } else if (kernel && line.matches("ambrosia: entering the kernel at 0x[0-9a-fA-F]+")) {
                return;
            } else if (line.startsWith("ambrosia: can't ") || line.startsWith("ambrosia: bad ")
                    || line.startsWith("ambrosia: boot failed:")) {
                throw new IOException(line);
            }
        }
        throw new IOException("Ambrosia stopped before kernel handoff.");
    }

    private static void expect(BufferedReader serial, String expected) throws IOException {
        if (!expected.equals(serial.readLine())) {
            throw new IOException("Unexpected Ambrosia output. Check the firmware, VM layout and machine ID.");
        }
    }
}
