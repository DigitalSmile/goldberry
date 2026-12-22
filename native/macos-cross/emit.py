"""Compile the small entry point with Clang or a system libLLVM on Linux."""

import ctypes as c
import ctypes.util
import os
from pathlib import Path
import shutil
import subprocess


DARWIN = "arm64-apple-macosx14.0.0"
LINUX = {"x86_64": "x86_64-unknown-linux-gnu", "aarch64": "aarch64-unknown-linux-gnu"}
IR = Path(__file__).with_name("launcher.ll")


def emit(triple, output):
    clang = shutil.which("clang")
    if clang:
        subprocess.run([clang, "-target", triple, "-O2", "-fPIC", "-c", IR,
                        "-o", output], check=True)
        return
    library = os.environ.get("LIBLLVM") or ctypes.util.find_library("LLVM-21")
    if not library:
        raise RuntimeError("Install clang or set LIBLLVM to the path to libLLVM-21.so")
    llvm = c.CDLL(library)
    backend = {DARWIN: "AArch64", LINUX["x86_64"]: "X86", LINUX["aarch64"]: "AArch64"}[triple]
    for component in ("TargetInfo", "Target", "TargetMC", "AsmPrinter"):
        getattr(llvm, "LLVMInitialize" + backend + component)()

    ptr, string, integer = c.c_void_p, c.c_char_p, c.c_int
    ref, message = c.POINTER(ptr), c.POINTER(string)

    def call(name, result, *args):
        fn = getattr(llvm, "LLVM" + name)
        fn.restype, fn.argtypes = result, args
        return fn

    error = string()

    def check(status):
        if status:
            reason = error.value.decode(errors="replace")
            call("DisposeMessage", None, string)(error)
            raise RuntimeError(reason)

    target, module = ptr(), ptr()
    name = triple.encode()
    check(call("GetTargetFromTriple", integer, string, ref, message)(
        name, c.byref(target), c.byref(error)))
    # Default optimization, position-independent relocations, default code model.
    machine = call("CreateTargetMachine", ptr, ptr, string, string, string, integer,
                   integer, integer)(target, name, b"generic", b"", 2, 2, 0)
    if not machine:
        raise RuntimeError("Cannot create LLVM target " + triple)
    context = call("ContextCreate", ptr)()
    try:
        source = IR.read_bytes()
        buf = call("CreateMemoryBufferWithMemoryRangeCopy", ptr, string, c.c_size_t,
                   string)(source, len(source), b"launcher.ll")
        check(call("ParseIRInContext", integer, ptr, ptr, ref, message)(
            context, buf, c.byref(module), c.byref(error)))
        call("SetTarget", None, ptr, string)(module, name)
        check(call("TargetMachineEmitToFile", integer, ptr, ptr, string, integer, message)(
            machine, module, os.fsencode(output), 1, c.byref(error)))
    finally:
        if module:
            call("DisposeModule", None, ptr)(module)
        call("ContextDispose", None, ptr)(context)
        call("DisposeTargetMachine", None, ptr)(machine)
