#!/usr/bin/env bash
# Holds the Apple ports' Font.stringWidth native (CN1StringWidth.h, used by
# stringWidthNativeImpl in CodenameOne_GLViewController.m) to the contract
# every other port keeps: a lone space has width, and a trailing space adds
# width -- for right-to-left text too. Apple's own sizing drops an RTL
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
int main(void) {
    @autoreleasepool {
        NSString* he = @"שלום";
        NSString* ar = @"مرحبا";
        NSArray* fonts = @[[NSFont systemFontOfSize:14], [NSFont systemFontOfSize:11]];
        NSFont* arial = [NSFont fontWithName:@"Arial" size:14];
        if (arial != nil) { fonts = [fonts arrayByAddingObject:arial]; }
        for (NSFont* f in fonts) {
            expectMore(f, @"space", @" ", @"");
            expectMore(f, @"a+space", @"a ", @"a");
            expectMore(f, @"he+space", [he stringByAppendingString:@" "], he);
            expectMore(f, @"he+2space", [he stringByAppendingString:@"  "], [he stringByAppendingString:@" "]);
            expectMore(f, @"ar+space", [ar stringByAppendingString:@" "], ar);
        }
    }
    return fails == 0 ? 0 : 1;
}
EOF
clang -fno-objc-arc -I "$ROOT/Ports/iOSPort/nativeSources" -framework AppKit \
    "$WORK/check.m" -o "$WORK/check"
"$WORK/check"
