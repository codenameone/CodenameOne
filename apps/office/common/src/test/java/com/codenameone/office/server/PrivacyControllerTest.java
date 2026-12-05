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
package com.codenameone.office.server;

import com.codename1.io.rest.Response;
import com.codename1.io.rest.TestResponses;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.util.OnComplete;
import com.codenameone.office.api.AuditDto;
import com.codenameone.office.api.AuditQueryDto;
import com.codenameone.office.api.ExportDto;
import com.codenameone.office.api.LabelDto;
import com.codenameone.office.api.PrivacyApi;
import com.codenameone.office.api.PrivacyDto;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The privacy flows behind the screens: label, DLP warn and block, audit search.
@CodenameOneTest
public class PrivacyControllerTest {
    /// A server that answers from fields and records what it was sent.
    static final class FakeApi implements PrivacyApi {
        final List<String> calls = new ArrayList<String>();
        int dlpCode = 200;
        String found = "";
        String label = "Internal";
        int labelCode = 200;
        List<AuditDto> audit = new ArrayList<AuditDto>();
        AuditQueryDto lastQuery;

        @Override
        public void privacy(OnComplete<Response<PrivacyDto>> callback) {
        }

        @Override
        public void update(PrivacyDto privacy, OnComplete<Response<PrivacyDto>> callback) {
            calls.add("update " + privacy.preset());
            callback.completed(TestResponses.of(200, privacy));
        }

        @Override
        public void label(String id, OnComplete<Response<LabelDto>> callback) {
            callback.completed(TestResponses.of(200, new LabelDto(label)));
        }

        @Override
        public void setLabel(String id, LabelDto l, OnComplete<Response<LabelDto>> callback) {
            calls.add("label " + id + " " + l.value());
            callback.completed(TestResponses.of(labelCode, labelCode == 200 ? l : null));
        }

        @Override
        public void export(String id, OnComplete<Response<ExportDto>> callback) {
        }

        @Override
        public void dlpCheck(String id, LabelDto action, OnComplete<Response<LabelDto>> callback) {
            calls.add("check " + action.value());
            callback.completed(TestResponses.of(dlpCode, dlpCode == 200 ? new LabelDto(found) : null));
        }

        @Override
        public void dlpChoice(String id, LabelDto choice, OnComplete<Response<LabelDto>> callback) {
            calls.add("choice " + choice.value());
            callback.completed(TestResponses.of(200, choice));
        }

        @Override
        public void ai(String id, LabelDto level, OnComplete<Response<LabelDto>> callback) {
        }

        @Override
        public void roster(OnComplete<Response<List<LabelDto>>> callback) {
        }

        @Override
        public void searchAudit(AuditQueryDto query, OnComplete<Response<List<AuditDto>>> callback) {
            lastQuery = query;
            callback.completed(TestResponses.of(200, audit));
        }
    }

    /// Answers every confirm with `answer` and records what it was shown.
    static final class FakePrompts implements PrivacyController.Prompts {
        final List<String> shown = new ArrayList<String>();
        boolean answer;

        @Override
        public void confirm(String message, PrivacyController.Answer a) {
            shown.add("confirm " + message);
            a.chosen(answer);
        }

        @Override
        public void block(String message) {
            shown.add("block " + message);
        }
    }

    private static PrivacyDto dlp(String mode) {
        return new PrivacyDto("custom", "students", true, "server", "server", true, true, false, mode, false,
                false, true, false);
    }

    private final FakeApi api = new FakeApi();
    private final FakePrompts prompts = new FakePrompts();
    private final PrivacyController c = new PrivacyController(api, prompts);
    private final int[] ran = {0};
    private final Runnable proceed = () -> ran[0]++;

    @AfterEach
    public void reset() {
        OrgPolicy.setPrivacy(null);
        OrgPolicy.setLabel("d1", null);
    }

    @Test
    public void withDlpOffTheActionRunsWithoutAskingTheServer() {
        OrgPolicy.setPrivacy(dlp("off"));
        c.guard("d1", "share", proceed);
        assertEquals(1, ran[0]);
        assertTrue(api.calls.isEmpty());
    }

    @Test
    public void aWarningTheUserAcceptsIsRecordedThenRuns() {
        OrgPolicy.setPrivacy(dlp("warn"));
        api.found = "a credit card number";
        prompts.answer = true;
        c.guard("d1", "export", proceed);
        assertEquals(Arrays.asList("check export", "choice export:proceed"), api.calls);
        assertEquals("confirm This document holds a credit card number. Send it anyway?", prompts.shown.get(0));
        assertEquals(1, ran[0]);
    }

    @Test
    public void aWarningTheUserCancelsIsRecordedAndNothingRuns() {
        OrgPolicy.setPrivacy(dlp("warn"));
        api.found = "a passport number";
        prompts.answer = false;
        c.guard("d1", "submit", proceed);
        assertEquals(Arrays.asList("check submit", "choice submit:cancel"), api.calls);
        assertEquals(0, ran[0]);
    }

    @Test
    public void nothingFoundRunsWithoutAPrompt() {
        OrgPolicy.setPrivacy(dlp("warn"));
        c.guard("d1", "share", proceed);
        assertEquals(1, ran[0]);
        assertTrue(prompts.shown.isEmpty());
    }

    @Test
    public void aBlockShowsTheRefusalAndNothingRuns() {
        OrgPolicy.setPrivacy(dlp("block"));
        api.dlpCode = 403;
        c.guard("d1", "share", proceed);
        assertEquals(0, ran[0]);
        assertEquals(1, prompts.shown.size());
        assertTrue(prompts.shown.get(0).startsWith("block "));
        assertFalse(api.calls.contains("choice share:proceed"));
    }

    @Test
    public void settingALabelMakesOrgPolicySeeIt() {
        assertEquals("Internal", OrgPolicy.labelOf("d1"));
        String[] got = {null};
        c.setLabel("d1", "Restricted", v -> got[0] = v);
        assertEquals("Restricted", got[0]);
        assertEquals("Restricted", OrgPolicy.labelOf("d1"));
        assertTrue(OrgPolicy.exportRefusal(OrgPolicy.labelOf("d1")) != null);
    }

    @Test
    public void aRefusedLabelLeavesThePolicyAndSaysSo() {
        api.labelCode = 403;
        c.setLabel("d1", "Public", v -> { });
        assertEquals("Internal", OrgPolicy.labelOf("d1"));
        assertTrue(prompts.shown.get(0).startsWith("block "));
    }

    @Test
    public void loadingALabelFillsOrgPolicy() {
        api.label = "Confidential";
        c.loadLabel("d1", v -> { });
        assertEquals("Confidential", OrgPolicy.labelOf("d1"));
    }

    @Test
    public void onlyTheOwnerOrAnAdministratorSetsALabel() {
        assertTrue(PrivacyController.canSetLabel(true, false));
        assertTrue(PrivacyController.canSetLabel(false, true));
        assertFalse(PrivacyController.canSetLabel(false, false));
    }

    @Test
    public void theAuditSearchSendsTheFiltersAndTheRowsExportAsCsv() {
        api.audit.add(new AuditDto("2026-12-01T10:00:00Z", "ann", "dlp-warn", "d1", "share: an \"IBAN\""));
        List<List<AuditDto>> got = new ArrayList<List<AuditDto>>();
        c.searchAudit("ann", "dlp-warn", "2026-12-01", "2026-12-31", got::add);
        assertEquals("ann", api.lastQuery.user());
        assertEquals("dlp-warn", api.lastQuery.action());
        assertEquals("2026-12-01", api.lastQuery.from());
        assertEquals("2026-12-31", api.lastQuery.to());
        assertEquals("time,user,action,subject,detail\n"
                + "\"2026-12-01T10:00:00Z\",\"ann\",\"dlp-warn\",\"d1\",\"share: an \"\"IBAN\"\"\"\n",
                PrivacyModel.auditCsv(got.get(0)));
    }

    @Test
    public void watermarkStampsOnlyConfidentialExportsWhenSwitchedOn() {
        PrivacyDto on = new PrivacyDto("school", "students", false, "local", "server", false, false, true,
                "off", false, false, false, false);
        assertEquals("Confidential - ada - now", PrivacyModel.exportWatermark(on, "Confidential", "ada", "now"));
        assertEquals("", PrivacyModel.exportWatermark(on, "Internal", "ada", "now"));
        assertEquals("", PrivacyModel.exportWatermark(dlp("off"), "Confidential", "ada", "now"));
        assertEquals("", PrivacyModel.exportWatermark(null, "Confidential", "ada", "now"));
        // the exported copy carries the stamp; the open document does not
        try {
            com.codenameone.office.edit.PartEditor ed = com.codenameone.office.edit.PartEditors.open(
                    com.codenameone.office.model.PartKind.DOCUMENT, "hello".getBytes("UTF-8"), "md", null);
            byte[] marked = com.codenameone.office.edit.Imports.exportMarked(ed, "docx", "Confidential - ada - now");
            com.codename1.wordprocessing.Document back = com.codename1.wordprocessing.Document.read(
                    new java.io.ByteArrayInputStream(marked), com.codename1.wordprocessing.Document.Format.DOCX);
            assertEquals("Confidential - ada - now", back.watermark);
            byte[] plain = com.codenameone.office.edit.Imports.export(ed, "docx");
            assertEquals("", com.codename1.wordprocessing.Document.read(new java.io.ByteArrayInputStream(plain),
                    com.codename1.wordprocessing.Document.Format.DOCX).watermark);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void togglesAndDlpModeMakeThePolicyCustom() {
        PrivacyDto school = new PrivacyDto("school", "students", false, "local", "server", false, false, true,
                "block", true, true, true, false);
        assertTrue(PrivacyController.isOn(school, "watermark"));
        assertFalse(PrivacyController.isOn(school, "studentExport"));
        PrivacyDto warn = PrivacyController.withDlp(school, "warn");
        assertEquals("custom", warn.preset());
        assertEquals("warn", warn.dlp());
        assertEquals("off", PrivacyController.withDlp(school, "nonsense").dlp());
        assertEquals("school", PrivacyController.withDlp(school, "block").preset());
    }
}
