/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
#ifndef CN1StringWidth_h
#define CN1StringWidth_h

#import <Foundation/Foundation.h>

// Width of a string as Font.stringWidth reports it on every other platform:
// the advance of EVERY character, trailing whitespace included.
//
// Apple's string sizing (-sizeWithAttributes:, -sizeWithFont:) measures a
// string as a one-line paragraph, and a paragraph's trailing whitespace hangs
// outside its width. For a left-to-right string that whitespace happens to be
// counted, but for a right-to-left one (Hebrew, Arabic) it is not:
// "שלום " measured exactly as wide as the word without the
// space, so a layout that measures word-plus-space items placed RTL words
// touching, and typing a space at the end of an RTL word moved nothing.
// scripts/check-apple-string-width.sh compiles this header and holds it to
// that contract. When the sizing dropped the trailing whitespace run, that run
// is therefore measured on its own (a whitespace-only string is counted) and
// added. A string it was counted in is left as measured: the font may kern the
// space against the letter before it, which two separate measures lose.
//
// CN1_SW_SIZE(string, font) is the platform's raw sizing call, returning a
// CGFloat; the caller defines it before including this header.
//
// On iOS that call is the deprecated -sizeWithFont:, kept because the text is
// drawn with the calls it was made for, and both must agree on the width.
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
static inline CGFloat CN1StringWidthOf(NSString* s, id font) {
    if (s == nil) {
        return 0;
    }
    NSUInteger len = [s length];
    NSUInteger end = len;
    NSCharacterSet* ws = [NSCharacterSet whitespaceCharacterSet];
    while (end > 0 && [ws characterIsMember:[s characterAtIndex:end - 1]]) {
        end--;
    }
    if (end == len || end == 0) {
        return CN1_SW_SIZE(s, font);
    }
    CGFloat all = CN1_SW_SIZE(s, font);
    CGFloat text = CN1_SW_SIZE([s substringToIndex:end], font);
    return all > text ? all : text + CN1_SW_SIZE([s substringFromIndex:end], font);
}
#pragma clang diagnostic pop

#endif
