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
package com.codenameone.office.script;

/// What the assistant is always told about writing or converting a macro, and the marker
/// that keeps a draft from running until a person has reviewed it.
public final class MacroGuidelines {
    /// The security rules every macro the assistant writes or converts must follow.
    public static final String TEXT = "Macro security rules (always apply when you write, edit or convert a macro):\n"
            + "1. Least privilege: use only the office API the task needs; touch no other file or document.\n"
            + "2. No network or file access unless the user explicitly grants it for this macro.\n"
            + "3. Nothing runs on open: never add auto-run entry points.\n"
            + "4. No dynamic code: no eval, no building code from strings.\n"
            + "5. No secrets, passwords or keys in the source.\n"
            + "6. Validate every input, cell value and argument before using it.\n"
            + "7. Before saving, explain to the user in plain words what the macro does.\n"
            + "8. Flag anything the original did that is dangerous (shell commands, downloads, "
            + "file deletion, native API calls, registry, other applications, obfuscation), drop it, and "
            + "say what was dropped and why.\n"
            + "Never run legacy VBA or Basic code. A converted macro is saved disabled; the user enables it "
            + "after reviewing it.".trim(); // not a compile-time constant, so callers share one copy instead of inlining it

    /// The first line of a macro saved for review. A macro starting with it never runs.
    public static final String DISABLED = "cn1-macro-disabled: review this draft, then delete this line to enable it";

    private MacroGuidelines() {
    }

    /// Whether a macro's source is a draft awaiting review.
    ///
    /// #### Parameters
    ///
    /// - `source`: the macro's source
    ///
    /// #### Returns
    ///
    /// true when it must not run
    public static boolean isDisabled(String source) {
        if (source == null) {
            return false;
        }
        int i = 0;
        while (i < source.length() && (source.charAt(i) == ' ' || source.charAt(i) == '\t'
                || source.charAt(i) == '\r' || source.charAt(i) == '\n' || source.charAt(i) == 0xFEFF)) {
            i++;
        }
        if (source.startsWith("//", i)) {
            i += 2;
        } else if (source.startsWith("#", i)) {
            i += 1;
        } else {
            return false;
        }
        while (i < source.length() && source.charAt(i) == ' ') {
            i++;
        }
        return source.startsWith(DISABLED, i);
    }

    /// Marks a draft so it does not run.
    ///
    /// #### Parameters
    ///
    /// - `source`: the draft
    /// - `python`: whether it is Python
    ///
    /// #### Returns
    ///
    /// the draft with the marker as its first line
    public static String disable(String source, boolean python) {
        if (isDisabled(source)) {
            return source;
        }
        return (python ? "# " : "// ") + DISABLED + "\n" + source;
    }

    /// Removes the review marker, so the macro runs.
    ///
    /// #### Parameters
    ///
    /// - `source`: the macro
    ///
    /// #### Returns
    ///
    /// the macro without its marker line, unchanged when it has none
    public static String enable(String source) {
        if (!isDisabled(source)) {
            return source;
        }
        int at = source.indexOf(DISABLED);
        int nl = source.indexOf('\n', at);
        int lineStart = source.lastIndexOf('\n', at) + 1;
        return source.substring(0, lineStart) + (nl < 0 ? "" : source.substring(nl + 1));
    }
}
