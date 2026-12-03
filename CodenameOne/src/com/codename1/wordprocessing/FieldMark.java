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

/// One end of a Word field whose result runs over several paragraphs (a table of contents,
/// an index), as the file wrote it. The model holds such a result as the paragraphs it showed,
/// so a [Field] cannot hold it; the begin mark carries the field's code in the paragraph it
/// starts in and the end mark sits where it ends, and the Word writer puts the field
/// characters back around the paragraphs between. Both read as nothing: the result's text is
/// the paragraphs themselves.
final class FieldMark implements Inline {
    // the field code, for the begin mark; null for the end mark
    final String instruction;
    // the begin mark's w:fldLock
    final boolean locked;
    // the begin mark's form field data (w:ffData) as written, or null
    final String formData;

    // the OpenDocument field mark element this end was read from (a field:fieldmark-start
    // with its parameters, a field:fieldmark-end, or the empty string for the end of a point
    // field:fieldmark, which writes nothing), null when not read from OpenDocument
    final String odfXml;

    // the Word runs carried verbatim for a field whose code runs past its paragraph: on a
    // begin mark the code runs after the begin run, on a code continuation mark (no
    // instruction) the runs of the next paragraph up to and including the field's separator.
    // Null on any other mark
    final String docxXml;

    // the marks of one field whose code runs past its paragraph share this; null otherwise
    final Span span;

    // this mark's place in its span: 0 the begin, 1 the code continuation, 2 the end
    final int spanIndex;

    /// The marks of one field whose code runs over two paragraphs. The writer gives the
    /// carried runs back only while every mark of the span is still in place, in order and
    /// where it was read; otherwise it writes none of them and the field's result stays as
    /// the plain text the paragraphs hold.
    static final class Span {
        // the number of marks the span ended with once read, 0 while it is incomplete
        int count;
    }

    FieldMark(String instruction, boolean locked, String formData) {
        this(instruction, locked, formData, null);
    }

    FieldMark(String instruction, boolean locked, String formData, String docxXml, Span span,
            int spanIndex) {
        this.instruction = instruction;
        this.locked = locked;
        this.formData = formData;
        this.odfXml = null;
        this.docxXml = docxXml;
        this.span = span;
        this.spanIndex = spanIndex;
    }

    FieldMark(String instruction, boolean locked, String formData, String odfXml) {
        this.instruction = instruction;
        this.locked = locked;
        this.formData = formData;
        this.odfXml = odfXml;
        this.docxXml = null;
        this.span = null;
        this.spanIndex = 0;
    }

    /// Whether this is the begin mark.
    boolean isBegin() {
        return instruction != null;
    }

    /// Reads as nothing; see the class description.
    ///
    /// #### Returns
    ///
    /// the empty string
    @Override
    public String displayText() {
        return "";
    }
}
