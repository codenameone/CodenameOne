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
package com.codenameone.office.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/// An opened Google copy is named after the downloaded file, never after the browser tab.
class GoogleDocsCopyNameTest {

    @Test
    void tabTitleLosesTheProductName() {
        assertEquals("Q3 plan", GoogleDocsWindow.withoutGoogleSuffix("Q3 plan - Google Docs"));
        assertEquals("Budget", GoogleDocsWindow.withoutGoogleSuffix("Budget - Google Sheets"));
        assertEquals("Deck", GoogleDocsWindow.withoutGoogleSuffix("Deck - Google Slides"));
        assertEquals("Plain", GoogleDocsWindow.withoutGoogleSuffix("Plain"));
    }

    @Test
    void dispositionNameWins() {
        assertEquals("Q3 plan.docx", GoogleDocsWindow.fileNameFromDisposition(
                "attachment; filename=\"Q3 plan.docx\"; filename*=UTF-8''Q3%20plan.docx"));
        assertEquals("Caf\u00e9.xlsx", GoogleDocsWindow.fileNameFromDisposition(
                "attachment; filename*=UTF-8''Caf%C3%A9.xlsx"));
        assertEquals("a.pptx", GoogleDocsWindow.fileNameFromDisposition("attachment; filename=a.pptx"));
        assertNull(GoogleDocsWindow.fileNameFromDisposition("inline"));
        assertNull(GoogleDocsWindow.fileNameFromDisposition(null));
    }
}
