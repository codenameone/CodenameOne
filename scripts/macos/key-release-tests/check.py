#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# SPDX-License-Identifier: GPL-2.0-only WITH Classpath-exception-2.0
"""Local macOS test: a key is released with the code its press was delivered with.

Compiles METALView.m's own CN1MacKeyCode, keyDown: and keyUp: into contract.m and feeds
them the events AppKit builds for each key sequence; nothing is posted and no window opens.
Pass a METALView.m path to test another copy of it. No CI integration."""
from pathlib import Path
import re
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[3]
source = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "Ports/MacPort/nativeSources/METALView.m"
view = source.read_text()


def method(text, signature):
    start = text.index(signature)
    end = text.index("\n}", start) + 2
    return text[start:end] + "\n"


with tempfile.TemporaryDirectory(prefix="cn1-key-release-") as directory:
    tmp = Path(directory)
    slots = re.search(r"^#define CN1_MAC_KEY_SLOTS .*$", view, re.M)
    (tmp / "keycode.h").write_text((slots.group(0) + "\n" if slots else "")
                                   + method(view, "static int CN1MacKeyCode("))
    (tmp / "view.h").write_text("".join(method(view, signature) for signature in [
        "- (NSMutableIndexSet *)cn1ConsumedKeys", "- (void)keyDown:", "- (void)keyUp:"]))
    executable = tmp / "contract"
    subprocess.run(["xcrun", "clang", "-fno-objc-arc", "-Wall", "-Wextra", "-Werror",
        "-Wno-unused-parameter", "-Wno-unused-function", "-framework", "AppKit",
        "-framework", "Carbon", "-I", str(tmp),
        str(Path(__file__).with_name("contract.m")), "-o", str(executable)], check=True, timeout=60)
    subprocess.run([str(executable)], check=True, timeout=15)
