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

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.account.FederatedAccounts;
import com.codenameone.office.server.account.FederatedRefusal;
import com.codenameone.office.server.policy.Dlp;
import com.codenameone.office.server.policy.Privacy;
import com.codenameone.office.server.settings.ServerSettings;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The school and business privacy guards, enforced by the server whatever the
/// client does.
@BackendTest
class PrivacyGuardsTest {
    private static final String ADMIN = "root-privacy@office.test";
    private static final String OPEN_POLICY = "{\"orgName\":\"\",\"logoUrl\":\"\",\"logoData\":\"\","
            + "\"primaryColor\":\"\",\"accentColor\":\"\",\"fontFamily\":\"\",\"sharing\":\"open\","
            + "\"allowedDomains\":\"\",\"publicLinks\":true,\"macros\":\"allowed\",\"ai\":\"any\","
            + "\"aiEndpoint\":\"\",\"endToEndDefault\":false,\"retentionDays\":0,\"legalHold\":false,"
            + "\"residency\":\"\"}";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private FederatedAccounts federated;
    @Autowired
    private ServerSettings settings;

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject(ADMIN)
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    private static MockRequestBuilder student(MockRequestBuilder request, String name) {
        return request.with(jwt().subject(name)
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Privacy.STUDENT_ROLE));
    }

    private static String preset(String name) {
        return "{\"preset\":\"" + name + "\",\"studentGroup\":\"students\",\"studentPublicLinks\":true,"
                + "\"studentAi\":\"server\",\"staffAi\":\"cloud\",\"studentExport\":true,"
                + "\"studentPrint\":true,\"watermark\":true,\"dlp\":\"block\",\"minimalProfile\":false,"
                + "\"classOnlyNearby\":false,\"staffViewSubmissions\":false,\"student\":false}";
    }

    private String create(String owner, String text) throws Exception {
        String data = Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.ISO_8859_1));
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Privacy\",\"data\":\"" + data + "\"}"), owner)));
        return "/api/documents/" + made.get("id");
    }

    private static String share(String who) {
        return "{\"username\":\"" + who + "\",\"role\":\"reader\"}";
    }

    @Test
    void aStudentCannotCreateAPublicLinkAndThePresetDecides() throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/policy"), OPEN_POLICY))));
        String kid = Http.account(accounts, "kid-privacy");
        String base = create(kid, "my essay");
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset(Privacy.SCHOOL)))));
        assertEquals(403, status(mvc, student(json(post(base + "/links"), "{\"role\":\"reader\"}"), kid)));
        assertEquals(403, status(mvc, student(json(post(base + "/ai"), "{\"value\":\"cloud\"}"), kid)));
        assertEquals(403, status(mvc, student(post(base + "/export"), kid)));

        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset(Privacy.BUSINESS)))));
        assertEquals(200, status(mvc, student(json(post(base + "/links"), "{\"role\":\"reader\"}"), kid)));
        assertEquals(200, status(mvc, student(post(base + "/export"), kid)));
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset(Privacy.CUSTOM)))));
    }

    @Test
    void aRestrictedDocumentIsNeverExportedSentToAiOrSharedOutside() throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/policy"), OPEN_POLICY))));
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset(Privacy.BUSINESS)))));
        String alice = Http.account(accounts, "alice-restricted");
        String outsider = "out-" + System.nanoTime() + "@elsewhere.test";
        accounts.createFederated(outsider);
        String base = create(alice, "plans");
        assertEquals(200, status(mvc, as(json(put(base + "/label"), "{\"value\":\"Restricted\"}"), alice)));
        assertEquals(403, status(mvc, as(post(base + "/export"), alice)));
        assertEquals(403, status(mvc, as(json(post(base + "/ai"), "{\"value\":\"server\"}"), alice)));
        assertEquals(403, status(mvc, as(json(put(base + "/shares"), share(outsider)), alice)));
        assertEquals(403, status(mvc, as(json(post(base + "/links"), "{\"role\":\"reader\"}"), alice)));
        assertEquals(200, status(mvc, as(json(post(base + "/ai"), "{\"value\":\"local\"}"), alice)));
        String bob = Http.account(accounts, "bob-restricted");
        assertEquals(404, status(mvc, as(json(put(base + "/label"), "{\"value\":\"Public\"}"), bob)));
    }

    @Test
    void dlpBlocksACardNumberOnShareAndAuditsIt() throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/policy"), OPEN_POLICY))));
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset(Privacy.SCHOOL)))));
        String alice = Http.account(accounts, "alice-dlp");
        String bob = Http.account(accounts, "bob-dlp");
        String base = create(alice, "Pay with 4111 1111 1111 1111 please");
        assertEquals(403, status(mvc, as(json(put(base + "/shares"), share(bob)), alice)));
        String clean = create(alice, "Nothing to see, order 4111 1111 1111 1112");
        assertEquals(200, status(mvc, as(json(put(clean + "/shares"), share(bob)), alice)));
        List log = (List) Json.parse(Http.body(mvc, admin(json(post("/api/audit/search"),
                "{\"user\":\"" + alice + "\",\"action\":\"" + Privacy.DLP_BLOCKED + "\",\"from\":\"\",\"to\":\"\"}"))));
        assertEquals(1, log.size(), log.toString());
        assertTrue(((Map) log.get(0)).get("detail").toString().contains("payment card"));
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset(Privacy.CUSTOM)))));
    }

    private static String dlpPreset(String mode) {
        return preset(Privacy.CUSTOM).replace("\"dlp\":\"block\"", "\"dlp\":\"" + mode + "\"");
    }

    private List auditOf(String user, String action) throws Exception {
        return (List) Json.parse(Http.body(mvc, admin(json(post("/api/audit/search"),
                "{\"user\":\"" + user + "\",\"action\":\"" + action + "\",\"from\":\"\",\"to\":\"\"}"))));
    }

    @Test
    void dlpCheckWarnsOrBlocksAsThePolicySays() throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/policy"), OPEN_POLICY))));
        String alice = Http.account(accounts, "alice-dlpcheck");
        String card = create(alice, "Pay with 4111 1111 1111 1111 please");
        String clean = create(alice, "Nothing here");
        try {
            assertEquals(200, status(mvc, admin(json(put("/api/privacy"), dlpPreset("warn")))));
            Map warned = Json.parseObject(Http.body(mvc, as(json(post(card + "/dlp"),
                    "{\"value\":\"share\"}"), alice)));
            assertTrue(warned.get("value").toString().contains("payment card"), warned.toString());
            Map none = Json.parseObject(Http.body(mvc, as(json(post(clean + "/dlp"),
                    "{\"value\":\"export\"}"), alice)));
            assertEquals("", none.get("value"));
            assertEquals(400, status(mvc, as(json(post(card + "/dlp"), "{\"value\":\"print\"}"), alice)));
            assertEquals(0, auditOf(alice, Privacy.DLP_BLOCKED).size(), "a warning is not a block");

            assertEquals(200, status(mvc, admin(json(put("/api/privacy"), dlpPreset("block")))));
            assertEquals(403, status(mvc, as(json(post(card + "/dlp"), "{\"value\":\"share\"}"), alice)));
            assertEquals(1, auditOf(alice, Privacy.DLP_BLOCKED).size());

            assertEquals(200, status(mvc, admin(json(put("/api/privacy"), dlpPreset("off")))));
            Map off = Json.parseObject(Http.body(mvc, as(json(post(card + "/dlp"),
                    "{\"value\":\"share\"}"), alice)));
            assertEquals("", off.get("value"));
        } finally {
            assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset(Privacy.CUSTOM)))));
        }
    }

    @Test
    void dlpChoiceIsAuditedAndNeedsAccess() throws Exception {
        String alice = Http.account(accounts, "alice-dlpchoice");
        String eve = Http.account(accounts, "eve-dlpchoice");
        String doc = create(alice, "Pay with 4111 1111 1111 1111 please");
        Map back = Json.parseObject(Http.body(mvc, as(json(post(doc + "/dlp-choice"),
                "{\"value\":\"share:proceed\"}"), alice)));
        assertEquals("share:proceed", back.get("value"));
        assertEquals(200, status(mvc, as(json(post(doc + "/dlp-choice"), "{\"value\":\"export:cancel\"}"),
                alice)));
        List proceeded = auditOf(alice, Privacy.DLP_PROCEEDED);
        assertEquals(1, proceeded.size(), proceeded.toString());
        assertTrue(((Map) proceeded.get(0)).get("detail").toString().contains("share"));
        assertEquals(1, auditOf(alice, Privacy.DLP_CANCELLED).size());
        assertEquals(400, status(mvc, as(json(post(doc + "/dlp-choice"), "{\"value\":\"share:maybe\"}"),
                alice)));
        int choice = status(mvc, as(json(post(doc + "/dlp-choice"), "{\"value\":\"share:proceed\"}"), eve));
        assertTrue(choice == 403 || choice == 404, "a stranger recorded a choice: " + choice);
        int check = status(mvc, as(json(post(doc + "/dlp"), "{\"value\":\"share\"}"), eve));
        assertTrue(check == 403 || check == 404, "a stranger scanned the document: " + check);
        assertEquals(0, auditOf(eve, Privacy.DLP_PROCEEDED).size());
    }

    @Test
    void aConfidentialExportCarriesTheWatermark() throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), preset(Privacy.BUSINESS)))));
        String alice = Http.account(accounts, "alice-mark");
        String base = create(alice, "board minutes");
        assertEquals(200, status(mvc, as(json(put(base + "/label"), "{\"value\":\"Confidential\"}"), alice)));
        Map out = Json.parseObject(Http.body(mvc, as(post(base + "/export"), alice)));
        String mark = (String) out.get("watermark");
        assertTrue(mark.contains(alice) && mark.contains("T"), mark);
        assertEquals("Confidential", out.get("label"));
    }

    @Test
    void aDisabledProviderIsRefused() throws Exception {
        settings.set(ADMIN, ServerSettings.SIGNIN_PROVIDERS, "google", false);
        try {
            FederatedRefusal r = assertThrows(FederatedRefusal.class,
                    () -> federated.localAccount("corp", "sub-1", "x@corp.test", true));
            assertEquals(FederatedAccounts.PROVIDER_DISABLED, r.code());
        } finally {
            settings.set(ADMIN, ServerSettings.SIGNIN_PROVIDERS, "", false);
        }
    }

    @Test
    void theScannerFindsCardsIdsAndBulkContactsWithoutRegex() {
        assertEquals("a payment card number", Dlp.scan("card 4111-1111-1111-1111."));
        assertNull(Dlp.scan("card 4111-1111-1111-1112"));
        assertEquals("a national identity number", Dlp.scan("id 123-45-6789"));
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < Dlp.BULK; i++) {
            many.append("p").append(i).append("@school.test ");
        }
        assertFalse(Dlp.scan(many.toString()) == null);
        assertNull(Dlp.scan("one@school.test and 555 1234"));
        assertEquals("ab", Dlp.base64Text("YWI="));
    }
}
