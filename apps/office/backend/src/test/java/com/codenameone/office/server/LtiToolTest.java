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
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtDecoder;
import com.codename1.backend.security.oauth2.jwt.Jwt;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codenameone.office.server.workflow.LtiLaunch;
import com.codenameone.office.server.workflow.LtiTool;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// LTI 1.3 Advantage against a fake platform: the client assertion verifies with the
/// published JWKS, the token exchange, the score POST, and the deep-linking response.
class LtiToolTest {
    private static final String TOKEN = "https://lms.test/login/oauth2/token";
    private static final String LINE_ITEM = "https://lms.test/api/lti/courses/1/line_items/7?x=1";

    private static Jwk key() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return AuthorizationServerKeys.usable(Jwk.ofPrivateKey(g.generateKeyPair().getPrivate().getEncoded()),
                "tool");
    }

    @Test
    void scoreGoesThroughATokenFromASignedAssertion() throws Exception {
        List<String[]> seen = new ArrayList<>();
        LtiTool[] holder = new LtiTool[1];
        LtiTool tool = new LtiTool(key(), "office-tool", (url, headers, body) -> {
            String text = new String(body, "UTF-8");
            seen.add(new String[] {url, String.join("\n", headers), text});
            if (TOKEN.equals(url)) {
                Map<String, String> form = form(text);
                assertEquals("client_credentials", form.get("grant_type"));
                assertEquals(LtiTool.ASSERTION_TYPE, form.get("client_assertion_type"));
                assertEquals(LtiTool.SCORE_SCOPE, form.get("scope"));
                // the platform verifies the assertion with the tool's published keys
                Jwt a = DefaultJwtDecoder.withJwkSource(JwkSet.parse(holder[0].jwks())).build()
                        .decode(form.get("client_assertion"));
                assertEquals("office-tool", a.getIssuer());
                assertEquals("office-tool", a.getSubject());
                assertEquals(TOKEN, a.getAudience().get(0));
                assertTrue(a.getId() != null && a.getId().length() == 32);
                assertEquals("RS256", a.getHeaders().get("alg"));
                return new LtiTool.Reply(200, "{\"access_token\":\"tok-1\",\"token_type\":\"Bearer\"}");
            }
            return new LtiTool.Reply(200, "");
        });
        holder[0] = tool;
        assertTrue(tool.jwks().indexOf("\"d\"") < 0, "the JWKS is public only");

        assertEquals(200, tool.postScore(TOKEN, LINE_ITEM, "student-1", 0, 10, "essay.docx", "2026-12-04T10:00:00Z"));
        assertEquals(2, seen.size());
        String[] score = seen.get(1);
        assertEquals("https://lms.test/api/lti/courses/1/line_items/7/scores?x=1", score[0]);
        assertTrue(score[1].indexOf("Content-Type: application/vnd.ims.lis.v1.score+json") >= 0, score[1]);
        assertTrue(score[1].indexOf("Authorization: Bearer tok-1") >= 0, score[1]);
        Map<?, ?> body = Json.parseObject(score[2]);
        assertEquals("student-1", body.get("userId"));
        assertEquals(10.0, ((Number) body.get("scoreMaximum")).doubleValue());
        assertEquals("Submitted", body.get("activityProgress"));
        assertEquals("2026-12-04T10:00:00Z", body.get("timestamp"));
    }

    @Test
    void refusedTokenFailsTheScore() throws Exception {
        LtiTool tool = new LtiTool(key(), "office-tool", (url, headers, body) -> new LtiTool.Reply(401, "{}"));
        assertThrows(RuntimeException.class, () -> tool.postScore(TOKEN, LINE_ITEM, "s", 1, 1, "", "t"));
    }

    @Test
    void deepLinkingResponseCarriesTheFile() throws Exception {
        LtiTool tool = new LtiTool(key(), "office-tool", (url, headers, body) -> new LtiTool.Reply(500, ""));
        String jwt = tool.deepLinkingResponse("https://lms.test", "dep-1", "opaque", "https://office.test/f/1",
                "Essay", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        Jwt dl = DefaultJwtDecoder.withJwkSource(JwkSet.parse(tool.jwks())).build().decode(jwt);
        assertEquals("office-tool", dl.getIssuer());
        assertEquals("https://lms.test", dl.getAudience().get(0));
        assertEquals("LtiDeepLinkingResponse", dl.getClaimAsString(LtiLaunch.CLAIM + "message_type"));
        assertEquals("1.3.0", dl.getClaimAsString(LtiLaunch.CLAIM + "version"));
        assertEquals("dep-1", dl.getClaimAsString(LtiLaunch.CLAIM + "deployment_id"));
        assertEquals("opaque", dl.getClaimAsString("https://purl.imsglobal.org/spec/lti-dl/claim/data"));
        assertTrue(dl.getClaimAsString("nonce").length() > 0);
        Object items = dl.getClaim("https://purl.imsglobal.org/spec/lti-dl/claim/content_items");
        assertTrue(items instanceof List, String.valueOf(items));
        Map<?, ?> item = (Map<?, ?>) ((List<?>) items).get(0);
        assertEquals("file", item.get("type"));
        assertEquals("https://office.test/f/1", item.get("url"));
        assertEquals("Essay", item.get("title"));

        String page = LtiTool.autoPostForm("https://lms.test/dl?a=1&b=2", jwt);
        assertTrue(page.indexOf("action=\"https://lms.test/dl?a=1&amp;b=2\"") > 0, page);
        assertTrue(page.indexOf("name=\"JWT\" value=\"" + jwt + "\"") > 0);
        assertTrue(page.indexOf("document.forms[0].submit()") > 0);
    }

    private static Map<String, String> form(String body) throws java.io.IOException {
        Map<String, String> out = new HashMap<>();
        int from = 0;
        while (from <= body.length()) {
            int amp = body.indexOf('&', from);
            String pair = amp < 0 ? body.substring(from) : body.substring(from, amp);
            int eq = pair.indexOf('=');
            out.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            if (amp < 0) {
                break;
            }
            from = amp + 1;
        }
        return out;
    }

    private static String page(String userId) {
        return "{\"members\":[{\"user_id\":\"" + userId + "\",\"status\":\"Active\"}]}";
    }

    @Test
    void aRosterFollowsTheNextLinkAcrossPages() throws Exception {
        List<String> asked = new ArrayList<>();
        LtiTool tool = new LtiTool(key(), "office-tool", new LtiTool.Http() {
            @Override
            public LtiTool.Reply post(String url, List<String> headers, byte[] body) {
                return new LtiTool.Reply(200, "{\"access_token\":\"t-1\"}");
            }

            @Override
            public LtiTool.Reply get(String url, List<String> headers) {
                asked.add(url);
                if (url.endsWith("/nrps")) {
                    return new LtiTool.Reply(200, page("u1"),
                            "<https://lms.test/nrps?p=1>; rel=\"prev\", <https://lms.test/nrps?p=2>; rel=\"next\"");
                }
                if (url.endsWith("p=2")) {
                    return new LtiTool.Reply(200, page("u2"), "<https://lms.test/nrps?p=3>; rel=\"next\"");
                }
                return new LtiTool.Reply(200, page("u3"), "<https://lms.test/nrps>; rel=\"first\"");
            }
        });
        List<com.codenameone.office.api.MemberDto> all = tool.roster(TOKEN, "https://lms.test/nrps");
        assertEquals(3, all.size());
        assertEquals("u3", all.get(2).externalId());
        assertEquals(3, asked.size());
    }

    @Test
    void aRosterNeverFollowsALinkOffTheOriginOrInACycle() throws Exception {
        List<String> asked = new ArrayList<>();
        LtiTool tool = new LtiTool(key(), "office-tool", new LtiTool.Http() {
            @Override
            public LtiTool.Reply post(String url, List<String> headers, byte[] body) {
                return new LtiTool.Reply(200, "{\"access_token\":\"t-1\"}");
            }

            @Override
            public LtiTool.Reply get(String url, List<String> headers) {
                asked.add(url);
                return new LtiTool.Reply(200, page("u" + asked.size()),
                        "<https://evil.test/nrps>; rel=\"next\"");
            }
        });
        assertEquals(1, tool.roster(TOKEN, "https://lms.test/nrps").size());
        assertEquals(1, asked.size(), "the service token stays on the platform's origin");
        asked.clear();
        LtiTool loop = new LtiTool(key(), "office-tool", new LtiTool.Http() {
            @Override
            public LtiTool.Reply post(String url, List<String> headers, byte[] body) {
                return new LtiTool.Reply(200, "{\"access_token\":\"t-1\"}");
            }

            @Override
            public LtiTool.Reply get(String url, List<String> headers) {
                asked.add(url);
                return new LtiTool.Reply(200, page("u" + asked.size()),
                        "<https://lms.test/nrps>; rel=\"next\"");
            }
        });
        assertEquals(1, loop.roster(TOKEN, "https://lms.test/nrps").size());
        assertEquals(1, asked.size(), "a next link back to a page already read ends the walk");
    }
}
