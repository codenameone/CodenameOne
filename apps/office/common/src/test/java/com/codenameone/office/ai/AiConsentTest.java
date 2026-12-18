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
package com.codenameone.office.ai;

import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What the assistant may do unasked: a document it reads can carry instructions, so
/// a call that reaches past the open file is the person's to allow.
@CodenameOneTest
public class AiConsentTest {
    @Test
    public void editingTheOpenFileIsNotAskedAbout() {
        assertNull(AiPanel.consentFor("office_run_command", "{\"id\":\"format.bold\"}"));
        assertNull(AiPanel.consentFor("office_run_command", "{\"id\":\"chart.edit\",\"value\":\"Title...=Q1\"}"));
        assertNull(AiPanel.consentFor("office_list_commands", "{}"));
    }

    @Test
    public void reachingPastTheOpenFileIsAskedAboutAndSaysWhat() {
        String share = AiPanel.consentFor("office_run_command",
                "{\"id\":\"file.share\",\"value\":\"mallory@example.com\"}");
        assertNotNull(share);
        assertTrue(share.contains("file.share") && share.contains("mallory@example.com"), share);
        assertNotNull(AiPanel.consentFor("office_run_command", "{\"id\":\"file.submit\"}"));
        assertNotNull(AiPanel.consentFor("office_run_command", "{\"id\":\"file.exportPdf\"}"));
        String open = AiPanel.consentFor("office_open_path", "{\"path\":\"/Users/a/taxes.xlsx\"}");
        assertTrue(open != null && open.contains("/Users/a/taxes.xlsx"), open);
        String search = AiPanel.consentFor("searchDocuments", "{\"query\":\"password\"}");
        assertTrue(search != null && search.contains("password"), search);
    }

    @Test
    public void aCommandThatCannotBeReadIsAskedAbout() {
        assertNotNull(AiPanel.consentFor("office_run_command", "not json"));
        assertNotNull(AiPanel.consentFor("office_run_command", "{}"));
    }
}
