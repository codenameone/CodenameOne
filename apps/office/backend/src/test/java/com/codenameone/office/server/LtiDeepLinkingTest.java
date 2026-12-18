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
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockResponse;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.workflow.LtiLaunch;
import com.codenameone.office.server.workflow.LtiSubmissions;
import com.codenameone.office.server.workflow.LtiTool;
import com.codenameone.office.server.workflow.SubmitTarget;
import com.codenameone.office.server.workflow.SubmitTargetRepository;
import org.junit.jupiter.api.Test;

import java.security.KeyPairGenerator;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Submit through `/api/submit` after an LTI deep-linking launch: the answer carries the
/// auto-posting page whose `LtiDeepLinkingResponse` names a file item, that item's signed
/// link serves the file without sign-in, a tampered or expired link is refused, and a file
/// from an end-to-end encrypted document is never published.
@BackendTest
class LtiDeepLinkingTest {
    private static final String RETURN = "https://lms.test/courses/1/deep_linking_response";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    @Autowired
    private Documents documents;

    @Autowired
    private LtiSubmissions lti;

    @Autowired
    private SubmitTargetRepository targets;

    private static Jwk key() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return AuthorizationServerKeys.usable(Jwk.ofPrivateKey(g.generateKeyPair().getPrivate().getEncoded()),
                "k");
    }

    private static String deepLinkingLaunch(Jwk platform) {
        long now = System.currentTimeMillis() / 1000L;
        Map<String, Object> dl = new HashMap<>();
        dl.put("deep_link_return_url", RETURN);
        dl.put("data", "opaque-42");
        dl.put("accept_types", Collections.singletonList("file"));
        JwtClaimsSet c = JwtClaimsSet.builder().issuer("https://lms.test").subject("student-7")
                .audience("office-tool").issuedAt(now - 10).expiresAt(now + 300)
                .claim(LtiLaunch.CLAIM + "version", "1.3.0")
                .claim(LtiLaunch.CLAIM + "message_type", "LtiDeepLinkingRequest")
                .claim(LtiLaunch.CLAIM + "deployment_id", "dep-1")
                .claim(LtiLaunch.DEEP_LINKING, dl).build();
        return new DefaultJwtEncoder(AuthorizationServerKeys.of(Collections.singletonList(platform)))
                .encode(JwtEncoderParameters.from(c)).getTokenValue();
    }

    private static String between(String s, String start, String end) {
        int a = s.indexOf(start);
        assertTrue(a >= 0, s);
        a += start.length();
        return s.substring(a, s.indexOf(end, a));
    }

    private static String submit(String docId, String data) {
        return "{\"targetId\":\"lti-dl\",\"documentId\":\"" + docId + "\",\"fileName\":\"essay.pdf\","
                + "\"contentType\":\"application/pdf\",\"data\":\"" + data + "\"}";
    }

    @Test
    void deepLinkingSubmitReturnsASignedFileLink() throws Exception {
        String user = Http.account(accounts, "dlstudent");
        Jwk platform = key();
        Jwk toolKey = key();
        lti.setToolFactory(clientId -> new LtiTool(toolKey, clientId, (url, headers, body) ->
                new LtiTool.Reply(500, "no AGS call is expected on the deep-linking path")));
        SubmitTarget t = new SubmitTarget();
        t.setId("lti-dl");
        t.setKind("lti");
        t.setName("Course");
        t.setIssuer("https://lms.test");
        targets.insert(t);
        lti.record(user, t.getId(), new LtiLaunch(JwkSet.of(platform), "https://lms.test", "office-tool")
                .verify(deepLinkingLaunch(platform)));

        String plain = documents.create(user, "Essay", "e30=").id();
        byte[] pdf = "%PDF-1.4 the essay".getBytes("UTF-8");
        String event = Http.body(mvc, as(json(post("/api/submit"),
                submit(plain, java.util.Base64.getEncoder().encodeToString(pdf))), user));
        Map<?, ?> receipt = Json.parseObject(event);
        assertEquals("deep-linked", receipt.get("comment"), event);
        String page = (String) receipt.get("returnPage");
        assertTrue(page.indexOf("action=\"" + RETURN + "\"") >= 0, page);

        String jwt = between(page, "name=\"JWT\" value=\"", "\"");
        String payload = new String(java.util.Base64.getUrlDecoder().decode(jwt.substring(jwt.indexOf('.') + 1,
                jwt.lastIndexOf('.'))), "UTF-8");
        Map<?, ?> claims = Json.parseObject(payload);
        assertEquals("LtiDeepLinkingResponse", claims.get(LtiLaunch.CLAIM + "message_type"));
        assertEquals("opaque-42", claims.get("https://purl.imsglobal.org/spec/lti-dl/claim/data"));
        Map<?, ?> item = (Map<?, ?>) ((List<?>) claims.get(
                "https://purl.imsglobal.org/spec/lti-dl/claim/content_items")).get(0);
        assertEquals("file", item.get("type"));
        String url = (String) item.get("url");
        int at = url.indexOf("/lti/file/");
        assertTrue(at >= 0, url);
        String path = url.substring(at);

        // no sign-in: the link itself is the authorization
        MockResponse got = mvc.perform(get(path)).andReturn().getResponse();
        assertEquals(200, got.getStatus());
        assertArrayEquals(pdf, got.getContentAsByteArray());
        // the submitter chose the bytes and the type: saved, never shown on this origin
        assertEquals("attachment", got.getHeader("Content-Disposition"));
        assertEquals("nosniff", got.getHeader("X-Content-Type-Options"));

        char last = path.charAt(path.length() - 1);
        String tampered = path.substring(0, path.length() - 1) + (last == '0' ? '1' : '0');
        assertEquals(403, Http.status(mvc, get(tampered)));
        String token = path.substring("/lti/file/".length());
        assertNull(lti.file(token, System.currentTimeMillis() / 1000L + 2L * 24L * 3600L), "expired");
        assertEquals(403, Http.status(mvc, get("/lti/file/" + token.substring(0, token.indexOf('.'))
                + ".1.99.00")));

        // an end-to-end encrypted document is refused, and the earlier link still serves
        String sealed = documents.create(user, "Secret", "e30=", true).id();
        assertEquals(409, Http.status(mvc, as(json(post("/api/submit"), submit(sealed, "AAAA")), user)));
        assertEquals(200, Http.status(mvc, get(path)));
    }
}
