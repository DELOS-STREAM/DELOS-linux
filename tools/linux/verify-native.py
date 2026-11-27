#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Verify existing Linux libraries without starting a streaming session."""
import argparse
import ctypes
from pathlib import Path
import subprocess
import time


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--roundtrip", action="store_true", help="also run the Intel PyroWave GPU roundtrip (needs /dev/dri)")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    libraries = [root / "build-linux/core/libmoonlight-common-c.so", root / "build-linux/pyrowave/libpyrowave-shared.so"]
    for library in libraries:
        info = subprocess.check_output(["file", "-L", str(library)], text=True)
        if "ELF 64-bit" not in info or "x86-64" not in info or "shared object" not in info:
            raise RuntimeError(f"Not an x86-64 ELF shared object: {info}")
        deps = subprocess.check_output(["ldd", str(library)], text=True)
        if "not found" in deps:
            raise RuntimeError(f"Unresolved dependencies for {library}:\n{deps}")
        print(info.strip())
        print("PASS: all shared dependencies resolved")

    core = ctypes.CDLL(str(libraries[0]))
    core.LiGetStageName.argtypes = [ctypes.c_int]
    core.LiGetStageName.restype = ctypes.c_char_p
    for stage in (1, 2, 3):
        name = core.LiGetStageName(stage)
        if not name:
            raise RuntimeError(f"No stage name for {stage}")
        print(f"Core stage {stage}: {name.decode()}")
    core.LiGetMillis.restype = ctypes.c_uint64
    before = core.LiGetMillis()  # Implementation-defined epoch: the first call can be zero.
    time.sleep(.02)
    after = core.LiGetMillis()
    if after <= before:
        raise RuntimeError(f"Core clock did not advance: {before} -> {after}")

    pyro = ctypes.CDLL(str(libraries[1]))
    for symbol in ("pyrowave_create_default_device", "pyrowave_decoder_create", "pyrowave_decoder_push_packet", "pyrowave_decoder_destroy"):
        getattr(pyro, symbol)
    print(f"PASS: core functions called (clock {before} -> {after} ms); PyroWave decoder API symbols loaded")

    if args.roundtrip:
        subprocess.run([str(root / "build-linux/pyrowave/pyrowave-device-validation"), "--vid", "8086", "--roundtrip", "--timeout", "30"], check=True, timeout=40)
        print("PASS: Intel PyroWave device initialization and codec roundtrip (not real-time streaming)")


if __name__ == "__main__":
    main()
