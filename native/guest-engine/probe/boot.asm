; A PC boot sector for the shared-engine probe. Both workers can stay alive
; at the serial read until the parent has seen the ready byte from each.
bits 16
org 0x7c00

cli
mov dx, 0x3fb                   ; COM1 line control, 8N1, clear DLAB
mov al, 3
out dx, al
mov dx, 0x3f8
mov al, 'R'
out dx, al

mov dx, 0x3fd                   ; COM1 line status
wait_for_byte:
in al, dx
test al, 1
jz wait_for_byte
mov dx, 0x3f8
in al, dx
out dx, al                      ; echo this worker's token

mov dx, 0x604                   ; QEMU pc (PIIX4) ACPI PM1 control
mov ax, 0x2000                  ; enter S5
out dx, ax
hlt

times 510 - ($ - $$) db 0
dw 0xaa55
