/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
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
package com.codename1.builders;

/// The `ios.optimizationLevel` build hint: the clang optimization level of the
/// generated project's optimized configurations.
///
/// Every `GCC_OPTIMIZATION_LEVEL` the project sets to something other than `0`
/// is replaced, so Release (and any other optimized configuration) changes
/// while Debug stays unoptimized. `z` is the one that matters in practice: the
/// device runtime, whose thousands of generated interpreter shims pushed its
/// executable past the App Store's 500 MB limit, builds with it. It is slower
/// code, which an app that spends its time elsewhere never notices.
///
/// Editing the project, rather than asking the translator, means it works with
/// whichever ParparVM produced the project.
final class XcodeOptimizationLevel {
    private static final String KEY = "GCC_OPTIMIZATION_LEVEL = ";

    private XcodeOptimizationLevel() {
    }

    /// The levels clang accepts as `-O<level>`.
    static boolean isValid(String level) {
        return "0".equals(level) || "1".equals(level) || "2".equals(level) || "3".equals(level)
                || "s".equals(level) || "z".equals(level) || "fast".equals(level);
    }

    /// Returns the project text with every non-zero `GCC_OPTIMIZATION_LEVEL`
    /// set to `level`.
    static String apply(String pbx, String level) {
        StringBuilder out = new StringBuilder(pbx.length());
        int from = 0;
        while (true) {
            int at = pbx.indexOf(KEY, from);
            if (at < 0) {
                out.append(pbx, from, pbx.length());
                return out.toString();
            }
            int valueStart = at + KEY.length();
            int valueEnd = pbx.indexOf(';', valueStart);
            if (valueEnd < 0) {
                out.append(pbx, from, pbx.length());
                return out.toString();
            }
            String value = pbx.substring(valueStart, valueEnd).trim();
            out.append(pbx, from, valueStart);
            out.append("0".equals(value) ? value : level);
            from = valueEnd;
        }
    }
}
