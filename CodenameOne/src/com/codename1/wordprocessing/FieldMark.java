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

    FieldMark(String instruction, boolean locked, String formData) {
        this(instruction, locked, formData, null);
    }

    FieldMark(String instruction, boolean locked, String formData, String odfXml) {
        this.instruction = instruction;
        this.locked = locked;
        this.formData = formData;
        this.odfXml = odfXml;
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
