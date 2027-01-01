#!/usr/bin/env bash
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
#
# Holds the Apple ports' Font.stringWidth native (CN1StringWidth.h, used by
# stringWidthNativeImpl in CodenameOne_GLViewController.m) to the contract
# every other port keeps: a lone space has width, and a trailing space adds
# width -- for right-to-left text too, and left-to-right text keeps Apple's measure. Apple's own sizing drops an RTL
# string's trailing whitespace, which made Hebrew words touch in the Office
# app on the native macOS build while every JVM test passed.
#
# Compiles the port's own header against AppKit; needs only clang on macOS.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/cn1-string-width.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
cat > "$WORK/check.m" <<'EOF'
#import <AppKit/AppKit.h>
#define CN1_SW_SIZE(str, fnt) ([(str) sizeWithAttributes:@{NSFontAttributeName: (fnt)}].width)
#import "CN1StringWidth.h"
static int fails = 0;
static int w(NSFont* f, NSString* s) { return (int)CN1StringWidthOf(s, f); }
static void expectMore(NSFont* f, NSString* label, NSString* a, NSString* b) {
    int wa = w(f, a), wb = w(f, b);
    printf("%-28s %-10s %3d > %3d %s\n", [[f fontName] UTF8String], [label UTF8String], wa, wb,
        wa > wb ? "ok" : "FAIL");
    if (wa <= wb) { fails++; }
}
// Left-to-right text is laid out as Apple measures it, a kerned space included.
static void expectAsMeasured(NSFont* f, NSString* s) {
    CGFloat got = CN1StringWidthOf(s, f), want = CN1_SW_SIZE(s, f);
    printf("%-28s \"%s\" %.3f = %.3f %s\n", [[f fontName] UTF8String], [s UTF8String], got, want,
        got == want ? "ok" : "FAIL");
    if (got != want) { fails++; }
}
int main(void) {
    @autoreleasepool {
        NSString* he = @"שלום";
        NSString* ar = @"مرحبا";
        NSArray* fonts = @[[NSFont systemFontOfSize:14], [NSFont systemFontOfSize:11],
            [NSFont systemFontOfSize:29]];
        NSFont* arial = [NSFont fontWithName:@"Arial" size:14];
        if (arial != nil) { fonts = [fonts arrayByAddingObject:arial]; }
        for (NSFont* f in fonts) {
            expectMore(f, @"space", @" ", @"");
            expectMore(f, @"a+space", @"a ", @"a");
            expectMore(f, @"he+space", [he stringByAppendingString:@" "], he);
            expectMore(f, @"he+2space", [he stringByAppendingString:@"  "], [he stringByAppendingString:@" "]);
            expectMore(f, @"ar+space", [ar stringByAppendingString:@" "], ar);
            for (NSString* s in @[@"region, ", @"r. ", @"y  ", @"AV "]) {
                expectAsMeasured(f, s);
            }
        }
    }
    return fails == 0 ? 0 : 1;
}
EOF
clang -fno-objc-arc -I "$ROOT/Ports/iOSPort/nativeSources" -framework AppKit \
    "$WORK/check.m" -o "$WORK/check"
"$WORK/check"
