#!/bin/sh
# Regenerates fixtures.ll, the committed input of
# check-ios-native-blocking-ir.py --self-test (which needs no compiler).
set -e
cd "$(dirname "$0")"
xcrun -sdk iphoneos clang -S -emit-llvm -O0 -arch arm64 -target arm64-apple-ios15.0 -fno-objc-arc -w fixtures.m -o fixtures.ll.tmp
# The self-test compares this stamp with fixtures.m and with the IR below it (no
# compiler needed), so an edit to the source that was never regenerated fails it,
# and so does an edit made to the IR by hand.
{ printf '; fixtures.m sha256: %s ir sha256: %s\n' "$(shasum -a 256 fixtures.m | cut -d' ' -f1)" \
    "$(shasum -a 256 fixtures.ll.tmp | cut -d' ' -f1)"; cat fixtures.ll.tmp; } > fixtures.ll
rm fixtures.ll.tmp
