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
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codename1.backend.test.BackendTest;
import com.codenameone.office.server.workflow.LtiLaunch;
import com.codenameone.office.server.workflow.LtiSubmissions;
import com.codenameone.office.server.workflow.LtiTool;
import com.codenameone.office.server.workflow.SubmitTarget;
import org.junit.jupiter.api.Test;

import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Submit to an `lti` target: launch, then submit, and the fake platform (configured by
/// issuer in application-test.properties) receives the token request and a score for the
/// launched user on the launched line item. A launch without AGS is refused clearly.
@BackendTest
class LtiSubmissionTest {
    private static final String TOKEN = "https://lms.test/login/oauth2/token";
    private static final String LINE_ITEM = "https://lms.test/api/lti/courses/1/line_items/9";

    @Autowired
    private LtiSubmissions lti;

    private static Jwk key() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return AuthorizationServerKeys.usable(Jwk.ofPrivateKey(g.generateKeyPair().getPrivate().getEncoded()),
                "k");
    }

    private static String launch(Jwk platform, Map<String, Object> ags) {
        long now = System.currentTimeMillis() / 1000L;
        JwtClaimsSet.Builder b = JwtClaimsSet.builder().issuer("https://lms.test").subject("student-42")
                .audience("office-tool").issuedAt(now - 10).expiresAt(now + 300)
                .claim(LtiLaunch.CLAIM + "version", "1.3.0")
                .claim(LtiLaunch.CLAIM + "message_type", "LtiResourceLinkRequest")
                .claim(LtiLaunch.CLAIM + "deployment_id", "dep-1");
        if (ags != null) {
            b.claim(LtiLaunch.AGS, ags);
        }
        return new DefaultJwtEncoder(AuthorizationServerKeys.of(Collections.singletonList(platform)))
                .encode(JwtEncoderParameters.from(b.build())).getTokenValue();
    }

    private static SubmitTarget target(String id) {
        SubmitTarget t = new SubmitTarget();
        t.setId(id);
        t.setKind("lti");
        t.setIssuer("https://lms.test");
        return t;
    }

    @Test
    void submitScoresTheLaunchedLineItemForTheLaunchedUser() throws Exception {
        Jwk platform = key();
        Jwk toolKey = key();
        List<String[]> seen = new ArrayList<>();
        lti.setToolFactory(clientId -> new LtiTool(toolKey, clientId, (url, headers, body) -> {
            seen.add(new String[] {url, String.join("\n", headers), new String(body, "UTF-8")});
            return TOKEN.equals(url) ? new LtiTool.Reply(200, "{\"access_token\":\"tok-9\"}")
                    : new LtiTool.Reply(200, "");
        }));
        Map<String, Object> ags = new HashMap<>();
        ags.put("lineitem", LINE_ITEM);
        ags.put("scope", java.util.Arrays.asList(LtiTool.SCORE_SCOPE,
                "https://purl.imsglobal.org/spec/lti-ags/scope/lineitem"));
        SubmitTarget t = target("lti-a");
        lti.record("alice@office.test", t.getId(),
                new LtiLaunch(JwkSet.of(platform), "https://lms.test", "office-tool").verify(launch(platform, ags)));

        assertEquals("scored 200", lti.submit("alice@office.test", t, "essay.docx"));
        assertEquals(2, seen.size());
        assertEquals(TOKEN, seen.get(0)[0]);
        assertTrue(seen.get(0)[2].indexOf("grant_type=client_credentials") >= 0, seen.get(0)[2]);
        assertEquals(LINE_ITEM + "/scores", seen.get(1)[0]);
        assertTrue(seen.get(1)[1].indexOf("Authorization: Bearer tok-9") >= 0, seen.get(1)[1]);
        Map<?, ?> score = Json.parseObject(seen.get(1)[2]);
        assertEquals("student-42", score.get("userId"));
        assertEquals("Submitted", score.get("activityProgress"));
        assertEquals("PendingManual", score.get("gradingProgress"));
        assertFalse(score.containsKey("scoreGiven"), "a pending submission carries no grade");

        // another user never launched: refused before anything reaches the platform
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> lti.submit("bob@office.test", t, "essay.docx")).getStatus());
        assertEquals(2, seen.size());
    }

    @Test
    void launchWithoutAgsIsRefusedClearly() throws Exception {
        Jwk platform = key();
        Jwk toolKey = key();
        List<String> seen = new ArrayList<>();
        lti.setToolFactory(clientId -> new LtiTool(toolKey, clientId, (url, headers, body) -> {
            seen.add(url);
            return new LtiTool.Reply(200, "{\"access_token\":\"x\"}");
        }));
        SubmitTarget t = target("lti-b");
        lti.record("carol@office.test", t.getId(),
                new LtiLaunch(JwkSet.of(platform), "https://lms.test", "office-tool").verify(launch(platform, null)));
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> lti.submit("carol@office.test", t, "essay.docx"));
        assertEquals(409, e.getStatus());
        assertTrue(e.getMessage().indexOf("Assignment and Grade Services") >= 0, e.getMessage());
        assertTrue(seen.isEmpty());
    }
}
