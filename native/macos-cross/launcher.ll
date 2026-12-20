; Preserve argc, argv, the exit status and the initial thread for AppKit.
; GraalVM --shared exports this entry point when a Java main class is given.
declare i32 @run_main(i32, ptr)

define i32 @main(i32 %argc, ptr %argv) {
  %status = tail call i32 @run_main(i32 %argc, ptr %argv)
  ret i32 %status
}
