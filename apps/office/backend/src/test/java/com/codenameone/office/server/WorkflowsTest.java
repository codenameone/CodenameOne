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

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.Jwt;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;
import com.codename1.backend.test.BackendTest;
import com.codenameone.office.api.DecisionDto;
import com.codenameone.office.api.StartWorkflowDto;
import com.codenameone.office.api.WorkflowDefinitionDto;
import com.codenameone.office.api.WorkflowDto;
import com.codenameone.office.api.WorkflowEventDto;
import com.codenameone.office.api.WorkflowStepDto;
import com.codenameone.office.server.workflow.LtiLaunch;
import com.codenameone.office.server.workflow.WebhookSigner;
import com.codenameone.office.server.workflow.Workflows;
import org.junit.jupiter.api.Test;

import java.security.KeyPairGenerator;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@BackendTest
class WorkflowsTest {
    private static final Predicate<String> NO_ROLES = r -> false;
    private static final Predicate<String> FINANCE = "finance"::equals;

    @Autowired
    private Workflows workflows;

    private void defineExpenses(String type) throws Exception {
        workflows.define("admin@office.test", new WorkflowDefinitionDto("", type, "Expenses", Arrays.asList(
                new WorkflowStepDto("Manager", "user:mgr@office.test", "", "", "", 48),
                new WorkflowStepDto("Director", "user:dir@office.test", "total", ">", "1000", 0),
                new WorkflowStepDto("Finance", "role:finance", "", "", "", 0))));
    }

    private static int status(ResponseStatusException e) {
        return e.getStatus();
    }

    @Test
    void conditionsAddAStepOnlyWhenTheyHold() throws Exception {
        defineExpenses("expense-a");
        WorkflowDto small = workflows.start("emp@office.test",
                new StartWorkflowDto("doc-small", "expense-a", "total=250\n", "h1"));
        assertEquals("user:mgr@office.test", small.assignee());
        assertTrue(small.due().length() > 0);
        WorkflowDto next = workflows.decide("mgr@office.test", NO_ROLES, small.id(),
                new DecisionDto("approve", "ok", "", ""));
        assertEquals("role:finance", next.assignee());

        WorkflowDto big = workflows.start("emp@office.test",
                new StartWorkflowDto("doc-big", "expense-a", "total=1500.50", "h2"));
        WorkflowDto afterMgr = workflows.decide("mgr@office.test", NO_ROLES, big.id(),
                new DecisionDto("approve", "", "", ""));
        assertEquals("user:dir@office.test", afterMgr.assignee());
        assertEquals("Director", afterMgr.stepName());
        workflows.decide("dir@office.test", NO_ROLES, big.id(), new DecisionDto("approve", "", "", ""));
        WorkflowDto done = workflows.decide("fin@office.test", FINANCE, big.id(),
                new DecisionDto("approve", "", "", "SIG"));
        assertEquals("approved", done.state());
        List<WorkflowEventDto> h = workflows.history("emp@office.test", NO_ROLES, big.id());
        assertEquals(4, h.size());
        assertEquals("SIG", h.get(3).signature());
    }

    @Test
    void onlyTheCurrentApproverDecides() throws Exception {
        defineExpenses("expense-b");
        WorkflowDto w = workflows.start("emp2@office.test", new StartWorkflowDto("d", "expense-b", "total=5", "h"));
        assertEquals(403, status(assertThrows(ResponseStatusException.class, () -> workflows.decide(
                "emp2@office.test", NO_ROLES, w.id(), new DecisionDto("approve", "", "", "")))));
        assertEquals(403, status(assertThrows(ResponseStatusException.class, () -> workflows.decide(
                "fin@office.test", FINANCE, w.id(), new DecisionDto("approve", "", "", "")))));
        assertTrue(workflows.pending("mgr@office.test", NO_ROLES).stream().anyMatch(p -> p.id().equals(w.id())));
        workflows.decide("mgr@office.test", NO_ROLES, w.id(), new DecisionDto("delegate", "", "dep@office.test", ""));
        assertEquals(403, status(assertThrows(ResponseStatusException.class, () -> workflows.decide(
                "mgr@office.test", NO_ROLES, w.id(), new DecisionDto("approve", "", "", "")))));
        WorkflowDto r = workflows.decide("dep@office.test", NO_ROLES, w.id(), new DecisionDto("reject", "no", "", ""));
        assertEquals("rejected", r.state());
        assertEquals(409, status(assertThrows(ResponseStatusException.class, () -> workflows.decide(
                "dep@office.test", NO_ROLES, w.id(), new DecisionDto("approve", "", "", "")))));
    }

    @Test
    void webhookSignatureCoversBodyAndTime() throws Exception {
        byte[] key = "s3cret".getBytes("UTF-8");
        byte[] body = "file-bytes".getBytes("UTF-8");
        String sig = WebhookSigner.sign(key, 1000, body);
        assertTrue(sig.startsWith("t=1000,v1="));
        assertTrue(WebhookSigner.verify(key, sig, body, 1100, 300));
        assertFalse(WebhookSigner.verify(key, sig, "file-bytez".getBytes("UTF-8"), 1100, 300));
        assertFalse(WebhookSigner.verify("other".getBytes("UTF-8"), sig, body, 1100, 300));
        assertFalse(WebhookSigner.verify(key, sig, body, 2000, 300));
        assertFalse(WebhookSigner.verify(key, "t=1001" + sig.substring(6), body, 1100, 300));
    }

    private static Jwk key() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return AuthorizationServerKeys.usable(Jwk.ofPrivateKey(g.generateKeyPair().getPrivate().getEncoded()),
                "platform");
    }

    private static String launch(Jwk key, String aud, long exp) {
        long now = System.currentTimeMillis() / 1000L;
        Map<String, Object> ags = new HashMap<>();
        ags.put("lineitem", "https://lms.test/api/lti/courses/1/line_items/7");
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("https://lms.test").subject("student-1")
                .audience(aud).issuedAt(now - 10).expiresAt(now + exp)
                .claim(LtiLaunch.CLAIM + "version", "1.3.0")
                .claim(LtiLaunch.CLAIM + "message_type", "LtiResourceLinkRequest")
                .claim(LtiLaunch.AGS, ags).build();
        return new DefaultJwtEncoder(AuthorizationServerKeys.of(Collections.singletonList(key)))
                .encode(JwtEncoderParameters.from(claims)).getTokenValue();
    }

    @Test
    void ltiLaunchIsVerifiedAgainstThePlatformKeys() throws Exception {
        Jwk platform = key();
        LtiLaunch verifier = new LtiLaunch(JwkSet.of(platform), "https://lms.test", "office-tool");
        Jwt good = verifier.verify(launch(platform, "office-tool", 300));
        assertEquals("https://lms.test/api/lti/courses/1/line_items/7", LtiLaunch.submissionUrl(good));
        assertThrows(RuntimeException.class, () -> verifier.verify(launch(platform, "office-tool", -600)));
        assertThrows(RuntimeException.class, () -> verifier.verify(launch(platform, "other-tool", 300)));
        assertThrows(RuntimeException.class, () -> verifier.verify(launch(key(), "office-tool", 300)));
        String t = launch(platform, "office-tool", 300);
        String tampered = t.substring(0, t.lastIndexOf('.') + 1) + "AAAA" + t.substring(t.lastIndexOf('.') + 5);
        assertThrows(RuntimeException.class, () -> verifier.verify(tampered));
    }
}
