// Bare-metal AArch64 guest loaded directly by QEMU virt.
.text
.global _start
_start:
    mov x1, #0x09000000         // PL011 UART
    mov w0, #'R'
    str w0, [x1]
wait_for_byte:
    ldr w0, [x1, #24]           // UARTFR
    tbnz w0, #4, wait_for_byte  // Wait while the receive FIFO is empty.
    ldr w0, [x1]
    str w0, [x1]                // Echo the worker's token.
    mov w0, #0x84000000
    movk w0, #8                 // PSCI SYSTEM_OFF
    hvc #0
    b .                         // A failed shutdown trips the hang guard.
