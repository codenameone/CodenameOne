#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# SPDX-License-Identifier: GPL-2.0-only WITH Classpath-exception-2.0
"""Local Linux test: a key is released with the code its press was delivered with.

Compiles the production cn1_linux_window.c into linux.c and runs it under xvfb-run. Needs GCC,
GTK 3 development headers, pkg-config and xvfb-run. Pass a directory holding another copy of the
Linux port's native sources to test that one instead. No CI integration."""
import pathlib
import subprocess
import sys
import tempfile

root = pathlib.Path(__file__).resolve().parents[3]
sources = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else root / "Ports/LinuxPort/nativeSources"
with tempfile.TemporaryDirectory(prefix="cn1-linux-key-release-") as directory:
    out = pathlib.Path(directory)
    # Never translates or runs Java: the runtime header needs only this declaration.
    (out / "cn1_class_method_index.h").write_text("extern int classNameLookup[];\n")
    flags = subprocess.check_output(["pkg-config", "--cflags", "--libs", "gtk+-3.0", "pangocairo"],
                                    text=True).split()
    binary = out / "linux"
    subprocess.run(["gcc", "-std=c11", "-ffunction-sections", "-fdata-sections",
                    "-I" + str(sources), "-I" + str(root / "vm/ByteCodeTranslator/src"), "-I" + str(out),
                    str(pathlib.Path(__file__).with_name("linux.c")), "-Wl,--gc-sections"] + flags
                   + ["-lpthread", "-lm", "-o", str(binary)], check=True)
    subprocess.run(["xvfb-run", "-a", str(binary)], check=True, timeout=60)
