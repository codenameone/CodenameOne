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
package com.codename1.wordprocessing;

/// A field: an instruction such as `PAGE`, `DATE \@ "d MMMM yyyy"` or `=SUM(ABOVE)` with the
/// result it last produced. Readers keep the result a file stored, so a document shows what its
/// author saw even when this library cannot evaluate the instruction.
public final class Field implements Inline {
    /// The instruction, without the surrounding braces.
    public final String instruction;

    /// The last computed result.
    public final String result;

    /// Whether the result is frozen against updates.
    public final boolean locked;

    /// Whether the field shows its code, `{ PAGE }`, in place of its result. A view setting
    /// that no file format stores.
    public final boolean showCode;

    // the OpenDocument data style that formats the result (style:data-style-name) and its
    // markup as the file gave it, both null when none; dropped with a new instruction
    final String odfDataStyleName;
    final String odfDataStyle;
    // the form field data (w:ffData) of a Word field as the file wrote it, null when none;
    // dropped with a new instruction, since it describes the form field the old one made
    final String docxFormData;
    // the attributes of an OpenDocument variable or document field (a variable's name, value
    // type, value, display and formula) as the file wrote them, each with its leading space,
    // null when none; dropped with a new instruction, which names the variable afresh
    final String odfAttributes;
    // the OpenDocument element a field was read from when the writer would otherwise name a
    // different one (a placeholder, a sender field, a chapter, a note reference...), written
    // back with `odfAttributes`; null when none, dropped with a new instruction
    final String odfElement;
    // the child markup of that element written before its result, as the file gave it: the
    // macro binding (office:event-listeners) of a text:execute-macro field, kept as data and
    // never run. Null when none; dropped with a new instruction like `odfElement`
    final String odfContent;
    // true for a Word field read from w:fldSimple, which a save writes the same way while it
    // has no form data and shows its result; the instruction and result are the model's own
    final boolean docxSimple;
    // the formatting of a Word field's own runs (begin, instruction and separator) when it is
    // not the result's: a w:lang or caps on the code runs only; null when the same. Dropped
    // with a new instruction, which writes its runs in the result's formatting
    final TextStyle docxCodeStyle;

    // the result as the file gave it, run by run with each run's formatting, when it has more
    // than one style; null when none. Written in place of `result` only while its text is
    // still `result`, so a field updated or edited is written from the model
    final RichText resultRuns;

    /// Creates a field.
    ///
    /// #### Parameters
    ///
    /// - `instruction`: the instruction
    ///
    /// - `result`: the cached result, or null for none
    ///
    /// - `locked`: whether updates leave it alone
    public Field(String instruction, String result, boolean locked) {
        this(instruction, result, locked, false);
    }

    /// Creates a field that may show its code.
    ///
    /// #### Parameters
    ///
    /// - `instruction`: the instruction
    ///
    /// - `result`: the cached result, or null for none
    ///
    /// - `locked`: whether updates leave it alone
    ///
    /// - `showCode`: whether it displays its instruction instead of its result
    public Field(String instruction, String result, boolean locked, boolean showCode) {
        this(instruction, result, locked, showCode, null, null, null, null, null, null, false, null, null);
    }

    private Field(String instruction, String result, boolean locked, boolean showCode, String dataStyleName,
            String dataStyle, String formData, String odfAttributes, String odfElement, String odfContent,
            boolean docxSimple, TextStyle docxCodeStyle, RichText resultRuns) {
        this.docxCodeStyle = docxCodeStyle;
        this.resultRuns = resultRuns;
        this.docxSimple = docxSimple;
        this.odfElement = odfElement;
        this.odfContent = odfContent;
        this.docxFormData = formData;
        this.odfAttributes = odfAttributes;
        this.odfDataStyleName = dataStyleName == null || dataStyle == null ? null : dataStyleName;
        this.odfDataStyle = this.odfDataStyleName == null ? null : dataStyle;
        this.instruction = instruction == null ? "" : instruction.trim();
        this.result = result == null ? "" : result;
        this.locked = locked;
        this.showCode = showCode;
    }

    /// A copy locked or unlocked against updates.
    ///
    /// #### Parameters
    ///
    /// - `value`: whether it is locked
    ///
    /// #### Returns
    ///
    /// the field
    public Field withLocked(boolean value) {
        return new Field(instruction, result, value, showCode,
                odfDataStyleName, odfDataStyle, docxFormData, odfAttributes, odfElement, odfContent, docxSimple, docxCodeStyle, resultRuns);
    }

    /// A copy that shows its code, or its result.
    ///
    /// #### Parameters
    ///
    /// - `value`: whether the code shows
    ///
    /// #### Returns
    ///
    /// the field
    public Field withShowCode(boolean value) {
        return new Field(instruction, result, locked, value,
                odfDataStyleName, odfDataStyle, docxFormData, odfAttributes, odfElement, odfContent, docxSimple, docxCodeStyle, resultRuns);
    }

    /// A copy with a new instruction, keeping the result until the next update.
    ///
    /// #### Parameters
    ///
    /// - `value`: the instruction
    ///
    /// #### Returns
    ///
    /// the field
    public Field withInstruction(String value) {
        return new Field(value, result, locked, showCode).withDocxSimple(docxSimple);
    }

    /// A copy formatted by an OpenDocument data style; see `odfDataStyle`.
    /// A copy carrying a Word form field's data; see `docxFormData`.
    Field withDocxFormData(String markup) {
        return new Field(instruction, result, locked, showCode,
                odfDataStyleName, odfDataStyle, markup, odfAttributes, odfElement, odfContent, docxSimple, docxCodeStyle, resultRuns);
    }

    /// A copy written back as a Word simple field (w:fldSimple); see `docxSimple`.
    Field withDocxSimple(boolean value) {
        return new Field(instruction, result, locked, showCode, odfDataStyleName, odfDataStyle,
                docxFormData, odfAttributes, odfElement, odfContent, value, docxCodeStyle, resultRuns);
    }

    /// A copy whose result keeps the formatting of each of `runs`; see `resultRuns`.
    Field withResultRuns(RichText runs) {
        return new Field(instruction, result, locked, showCode, odfDataStyleName, odfDataStyle,
                docxFormData, odfAttributes, odfElement, odfContent, docxSimple, docxCodeStyle, runs);
    }

    /// The result run by run, or null when it is written as one run: only while the runs
    /// read still spell the result, hold no object and differ in formatting.
    RichText styledResult() {
        RichText r = resultRuns;
        if (r == null || r.runCount() < 2 || !result.equals(r.displayText())) {
            return null;
        }
        for (int i = 0; i < r.runCount(); i++) {
            if (r.runObject(i) != null) {
                return null;
            }
        }
        return r;
    }

    /// A copy whose code runs are written in `style`; see `docxCodeStyle`.
    Field withDocxCodeStyle(TextStyle style) {
        return new Field(instruction, result, locked, showCode, odfDataStyleName, odfDataStyle,
                docxFormData, odfAttributes, odfElement, odfContent, docxSimple, style, resultRuns);
    }

    Field withOdfDataStyle(String name, String markup) {
        return new Field(instruction, result, locked, showCode, name, markup, docxFormData, odfAttributes, odfElement, odfContent, docxSimple, docxCodeStyle, resultRuns);
    }

    /// A copy carrying the OpenDocument attributes of its field element; see `odfAttributes`.
    Field withOdfAttributes(String markup) {
        return new Field(instruction, result, locked, showCode, odfDataStyleName, odfDataStyle, docxFormData,
                markup, odfElement, odfContent, docxSimple, docxCodeStyle, resultRuns);
    }

    /// A copy written back as OpenDocument element `element` with attributes `markup`; see
    /// `odfElement`.
    Field withOdfElement(String element, String markup) {
        return withOdfElement(element, markup, null);
    }

    /// A copy written back as OpenDocument element `element` with attributes `markup` and
    /// child markup `content` before its result; see `odfContent`.
    Field withOdfElement(String element, String markup, String content) {
        return new Field(instruction, result, locked, showCode, odfDataStyleName, odfDataStyle, docxFormData,
                markup, element, content, docxSimple, docxCodeStyle, resultRuns);
    }

    /// The first word of the instruction, upper-cased in ASCII: `PAGE`, `DATE`, `=` ...
    ///
    /// #### Returns
    ///
    /// the field type
    public String type() {
        String s = instruction;
        if (s.startsWith("=")) {
            return "=";
        }
        int end = 0;
        while (end < s.length() && s.charAt(end) > ' ') {
            end++;
        }
        char[] c = s.substring(0, end).toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] >= 'a' && c[i] <= 'z') {
                c[i] = (char) (c[i] - ('a' - 'A'));
            }
        }
        return new String(c);
    }

    /// A copy with a new result.
    ///
    /// #### Parameters
    ///
    /// - `value`: the result
    ///
    /// #### Returns
    ///
    /// the field
    public Field withResult(String value) {
        return new Field(instruction, value, locked, showCode,
                odfDataStyleName, odfDataStyle, docxFormData, odfAttributes, odfElement, odfContent, docxSimple, docxCodeStyle,
                value != null && value.equals(result) ? resultRuns : null);
    }

    @Override
    public String displayText() {
        if (showCode) {
            return "{ " + instruction + " }";
        }
        return result;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Field)) {
            return false;
        }
        Field f = (Field) o;
        return instruction.equals(f.instruction) && result.equals(f.result) && locked == f.locked
                && showCode == f.showCode;
    }

    @Override
    public int hashCode() {
        return instruction.hashCode() * 31 + result.hashCode() + (locked ? 1 : 0) + (showCode ? 2 : 0);
    }

    @Override
    public String toString() {
        return "{" + instruction + "}";
    }
}
