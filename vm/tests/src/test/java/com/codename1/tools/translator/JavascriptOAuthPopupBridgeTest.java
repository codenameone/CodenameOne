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
package com.codename1.tools.translator;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Runs the `__cn1_oauth_popup__` host bridge (SystemBrowser's popup sign-in on the
/// web) and the `oauth-redirect.js` page it pairs with in node, against a stubbed
/// window: the redirect is accepted only from this origin with the sign-in's own state,
/// a severed opener still delivers through the channel, a blocked popup opens from the
/// next tap, and a closed popup or the timeout cancels.
class JavascriptOAuthPopupBridgeTest {

    private static final String BEGIN = "// CN1_OAUTH_POPUP_BEGIN";
    private static final String END = "// CN1_OAUTH_POPUP_END";

    private static final List<String> SCENARIOS = Arrays.asList("supported", "refusesNonHttps",
            "openerMessage", "listenersReleased", "pageThroughChannel", "pageTargetsOwnOrigin",
            "timeout", "closedIsCancel", "redirectBeatsGrace", "blockedReported", "tapOpens",
            "awaitAfterTap", "awaitAfterTheEnd", "refusesNoState", "enterOpens", "awaitBeforeTap",
            "blockedTwiceThenRetry");

    @Test
    void bridgeAndRedirectPageBehave() throws Exception {
        String source = read(Paths.get("..", "ByteCodeTranslator", "src", "javascript", "browser_bridge.js"));
        int begin = source.indexOf(BEGIN);
        int end = source.indexOf(END);
        assertTrue(begin >= 0 && end > begin, "the oauth popup markers are missing from browser_bridge.js");
        String sliced = source.substring(begin, end);
        assertTrue(sliced.indexOf("hostBridge.register('__cn1_oauth_popup__'") >= 0,
                "the sliced region does not contain the oauth popup bridge");
        Path webapp = Paths.get("..", "..", "Ports", "JavaScriptPort", "src", "main", "webapp");
        String page = read(webapp.resolve("oauth-redirect.js"));
        assertTrue(read(webapp.resolve("oauth-redirect.html")).indexOf("src=\"oauth-redirect.js\"") >= 0,
                "the redirect page must load its script from a file of its own");

        String harness = read(Paths.get("src", "test", "resources", "javascript", "oauth-popup-harness.js"));
        assertTrue(harness.indexOf("// CN1_OAUTH_POPUP_SOURCE") >= 0);
        harness = harness.replace("// CN1_OAUTH_POPUP_SOURCE",
                sliced + "\nconst PAGE_SOURCE = " + jsString(page) + ";\n");
        Path script = Files.createTempFile("cn1-oauth-popup", ".js");
        Files.write(script, harness.getBytes(StandardCharsets.UTF_8));
        Process process = new ProcessBuilder("node", script.toString()).start();
        String out = readAll(process.getInputStream());
        String err = readAll(process.getErrorStream());
        int rc = process.waitFor();
        assertEquals(0, rc, "stdout: " + out + " stderr: " + err);
        List<String> passed = new ArrayList<String>();
        for (String line : out.split("\n")) {
            line = line.trim();
            if (line.length() == 0) {
                continue;
            }
            assertTrue(line.endsWith("=PASS"), line);
            passed.add(line.substring(0, line.length() - 5));
        }
        assertEquals(SCENARIOS, passed, "every scenario must run, in order: " + out);
    }

    /// The bundle writer ships the page beside port.js.
    @Test
    void bundleWriterCopiesTheRedirectPage() throws Exception {
        String writer = read(Paths.get("..", "ByteCodeTranslator", "src", "com", "codename1", "tools",
                "translator", "JavascriptBundleWriter.java"));
        assertTrue(writer.indexOf("\"oauth-redirect.html\"") >= 0 && writer.indexOf("\"oauth-redirect.js\"") >= 0);
    }

    private static String jsString(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c == '\n') {
                b.append("\\n");
            } else if (c == '\r') {
                b.append("\\r");
            } else {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private static String read(Path p) throws Exception {
        Path abs = p.toAbsolutePath().normalize();
        assertTrue(Files.exists(abs), "missing " + abs);
        return new String(Files.readAllBytes(abs), StandardCharsets.UTF_8);
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
