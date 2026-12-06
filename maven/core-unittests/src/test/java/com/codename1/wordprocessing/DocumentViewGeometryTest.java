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

import com.codename1.junit.UITestBase;
import com.codename1.ui.TextInputGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/// The native keyboard asks a focused document for its caret geometry. DocumentView is a
/// TextInputGeometry.Provider whose snapshot once called capture, which calls the provider
/// back: a stack overflow here, and on the Mac and iOS builds a loop that froze the app as
/// soon as any document took focus.
class DocumentViewGeometryTest extends UITestBase {
    @Test
    void geometrySnapshotReturns() {
        DocumentView v = new DocumentView(DocumentEditingTest.doc(
                new Paragraph("a", RichText.of("\u05de\u05d1\u05d7\u05df 4 text"))));
        v.setMeasurer(new PdfMeasurer());
        v.setWidth(800);
        v.setHeight(600);
        assertNotNull(TextInputGeometry.capture(v));
        assertNotNull(v.getGeometrySnapshot());
    }
}
