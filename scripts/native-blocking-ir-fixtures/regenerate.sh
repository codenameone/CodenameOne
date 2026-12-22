#!/bin/sh
# Regenerates fixtures.ll, the committed input of
# check-ios-native-blocking-ir.py --self-test (which needs no compiler).
set -e
cd "$(dirname "$0")"
xcrun -sdk iphoneos clang -S -emit-llvm -O0 -arch arm64 -target arm64-apple-ios15.0 -fno-objc-arc -w fixtures.m -o fixtures.ll
