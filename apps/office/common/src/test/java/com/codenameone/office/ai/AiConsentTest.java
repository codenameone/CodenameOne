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

    @Test
    public void nothingIsSentToAServiceThePersonDidNotAgreeTo() {
        final boolean[] agree = {false};
        final int[] asked = {0};
        com.codenameone.office.commands.Ask.Answers before = com.codenameone.office.commands.Ask.getAnswers();
        String kind = com.codename1.io.Preferences.get("office.ai.kind", null);
        String url = com.codename1.io.Preferences.get("office.ai.url", null);
        com.codenameone.office.commands.Ask.setAnswers(new com.codenameone.office.commands.Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                asked[0]++;
                return agree[0] ? 0 : 1;
            }

            @Override
            public void told(String title, String text) {
            }
        });
        try {
            AiSettings.useEndpoint("https://ai.example.com/v1", "", "some-model");
            com.codename1.io.Preferences.delete("office.ai.consentFor");
            assertTrue(AiSettings.needsConsent());
            assertNull(AiSettings.client(), "a client for a service nobody agreed to");
            assertTrue(!AiSettings.ensureConsent() && asked[0] == 1);
            assertNull(AiSettings.client());
            agree[0] = true;
            assertTrue(AiSettings.ensureConsent());
            assertNotNull(AiSettings.client());
            // agreed once; not asked again, until the service changes
            assertTrue(AiSettings.ensureConsent() && asked[0] == 2);
            AiSettings.useEndpoint("https://other.example.org/v1", "", "some-model");
            assertTrue(AiSettings.needsConsent(), "agreeing to one service covered another");
            // a model server on this machine sends nothing anywhere
            AiSettings.useEndpoint("http://localhost:11434/v1", "", "some-model");
            assertTrue(!AiSettings.needsConsent());
            AiSettings.useEndpoint("http://127.0.0.1:8080/v1", "", "some-model");
            assertTrue(!AiSettings.needsConsent());
            // addresses that only look like this machine
            for (String far : new String[] {"http://127.evil.com/v1", "http://127.0.0.1.evil.com/v1",
                "http://localhost:x@evil.com/v1", "http://127.0.0.1:1@evil.com/v1", "http://[::1].evil.com/v1",
                "http://localhost.evil.com/v1", "http://127.0.0.1@evil.com", "http://1270.0.0.1/v1"}) {
                assertTrue(!AiSettings.onThisDevice(far), far);
            }
            assertTrue(AiSettings.onThisDevice("http://[::1]:11434/v1") && AiSettings.onThisDevice("localhost:8080"));
            assertTrue(AiSettings.consentText("https://ai.example.com/v1").contains("https://ai.example.com/v1"));
        } finally {
            com.codenameone.office.commands.Ask.setAnswers(before);
            com.codename1.io.Preferences.delete("office.ai.consentFor");
            if (kind == null) {
                com.codename1.io.Preferences.delete("office.ai.kind");
            } else {
                com.codename1.io.Preferences.set("office.ai.kind", kind);
            }
            if (url == null) {
                com.codename1.io.Preferences.delete("office.ai.url");
            } else {
                com.codename1.io.Preferences.set("office.ai.url", url);
            }
        }
    }
}
