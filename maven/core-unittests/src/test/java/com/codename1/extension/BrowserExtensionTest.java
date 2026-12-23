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
package com.codename1.extension;

import com.codename1.impl.ExtensionTransport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Guide and locator serialization, and the message exchange of BrowserExtension against a
/// fake bridge. Needs no Display: without one, messages are handled on the calling thread.
class BrowserExtensionTest {

    private static class FakeBridge extends ExtensionTransport {
        String version = "1.0";
        final List<String> posted = new ArrayList<String>();

        @Override
        public String call(String op, String body) {
            if ("probe".equals(op)) {
                return version;
            }
            if ("post".equals(op)) {
                posted.add(body);
            }
            return null;
        }
    }

    private static class Recorder implements GuideListener {
        final List<Integer> steps = new ArrayList<Integer>();
        Map<String, String> values;
        String reason;

        public void stepChanged(GuideSession session, int step) {
            steps.add(step);
        }

        public void completed(GuideSession session, Map<String, String> v) {
            values = v;
        }

        public void cancelled(GuideSession session, String r) {
            reason = r;
        }
    }

    @AfterEach
    void reset() {
        ExtensionTransport.install(null);
        BrowserExtension.reset();
    }

    private static Guide sample() {
        return new Guide("keys", "Create a key", "https://example.com/keys")
                .addStep(new GuideStep("open", "Open keys")
                        .setText("Click Keys")
                        .setUrlPattern("https://example.com/*")
                        .setHighlight(Locator.role("button", "Keys")))
                .addStep(new GuideStep("read", "Read the id")
                        .setWaitFor(Locator.text("Key created").partial())
                        .addExtract("keyId", Locator.label("Key ID").within(Locator.testId("panel")).nth(1),
                                null, "([A-Z0-9]+)")
                        .addInput("note", "Note", false)
                        .addFile("p8", "Drop the key", ".p8"));
    }

    @Test
    void guideRoundTripsThroughJson() throws IOException {
        Guide g = sample();
        Guide back = Guide.fromJson(g.toJson());
        assertEquals(g.toJson(), back.toJson());
        assertEquals(2, back.getSteps().size());
        GuideStep read = back.getSteps().get(1);
        assertEquals(Locator.BY_TEXT, read.getWaitFor().getBy());
        assertTrue(read.getWaitFor().isPartial());
        assertEquals("[keyId, note, p8]", read.getValueNames().toString());
        assertEquals("Keys", back.getSteps().get(0).getHighlight().getAccessibleName());
    }

    @Test
    void guideRejectsInvalidDefinitions() {
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() {
                new Guide("g", "t", "javascript:alert(1)");
            }
        });
        final Guide g = new Guide("g", "t", "https://example.com/");
        g.addStep(new GuideStep("a", "A").addInput("x", "X", true));
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() {
                g.addStep(new GuideStep("a", "Again"));
            }
        });
        assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() {
                g.addStep(new GuideStep("b", "B").addInput("x", "X again", false));
            }
        });
        assertThrows(Exception.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() throws IOException {
                Guide.fromJson("{\"v\":1,\"id\":\"g\",\"title\":\"t\",\"start\":\"https://e.com/\",\"steps\":"
                        + "[{\"id\":\"s\",\"title\":\"S\",\"highlight\":{\"by\":\"xpath\",\"value\":\"//a\"}}]}");
            }
        });
    }

    @Test
    void notInstalledCancelsAtOnce() {
        FakeBridge b = new FakeBridge();
        b.version = null;
        ExtensionTransport.install(b);
        BrowserExtension.reset();
        assertFalse(BrowserExtension.isInstalled());
        Recorder r = new Recorder();
        GuideSession s = BrowserExtension.startGuide(sample(), r);
        assertEquals("unavailable", r.reason);
        assertEquals(GuideSession.STATE_CANCELLED, s.getState());
        assertTrue(b.posted.isEmpty());
    }

    @Test
    void guideLifecycleFollowsExtensionMessages() {
        FakeBridge b = new FakeBridge();
        ExtensionTransport.install(b);
        BrowserExtension.reset();
        assertTrue(BrowserExtension.isInstalled());
        assertEquals("1.0", BrowserExtension.getVersion());

        BrowserExtension.setBadge("3", 0xff2367f1);
        assertTrue(b.posted.get(0).contains("\"type\":\"badge\""), b.posted.get(0));
        assertTrue(b.posted.get(0).contains("#2367f1"), b.posted.get(0));

        Recorder r = new Recorder();
        GuideSession s = BrowserExtension.startGuide(sample(), r);
        String start = b.posted.get(1);
        assertTrue(start.contains("\"type\":\"guide.start\""), start);
        assertTrue(start.contains(s.getId()), start);

        BrowserExtension.dispatchMessage("{\"type\":\"guide.step\",\"session\":\"" + s.getId() + "\",\"step\":1}");
        assertEquals(1, s.getStep());
        assertEquals("[1]", r.steps.toString());

        // Messages for another session are ignored.
        BrowserExtension.dispatchMessage("{\"type\":\"guide.complete\",\"session\":\"other\",\"values\":{}}");
        assertNull(r.values);

        BrowserExtension.dispatchMessage("{\"type\":\"guide.complete\",\"session\":\"" + s.getId()
                + "\",\"values\":{\"keyId\":\"ABC123\",\"note\":\"\"}}");
        assertEquals(GuideSession.STATE_COMPLETED, s.getState());
        assertEquals("ABC123", r.values.get("keyId"));

        // A finished session ignores later messages, and cancelling it posts nothing.
        int before = b.posted.size();
        s.cancel();
        assertEquals(before, b.posted.size());
        assertNull(r.reason);
    }

    @Test
    void appCancelNotifiesExtensionAndListener() {
        FakeBridge b = new FakeBridge();
        ExtensionTransport.install(b);
        BrowserExtension.reset();
        Recorder r = new Recorder();
        GuideSession s = BrowserExtension.startGuide(sample(), r);
        s.cancel();
        assertTrue(b.posted.get(b.posted.size() - 1).contains("\"type\":\"guide.cancel\""));
        assertEquals("app", r.reason);
        assertEquals(GuideSession.STATE_CANCELLED, s.getState());
        // A Send the worker committed before it saw the cancel is the outcome: cancel() already
        // reported, so the completion reaches the recovery listener, once.
        Recorder recovery = new Recorder();
        BrowserExtension.setRecoveryListener(recovery);
        BrowserExtension.dispatchMessage("{\"type\":\"guide.complete\",\"session\":\"" + s.getId()
                + "\",\"values\":{\"a\":\"b\"}}");
        assertEquals("b", recovery.values.get("a"));
        Recorder again = new Recorder();
        BrowserExtension.setRecoveryListener(again);
        BrowserExtension.dispatchMessage("{\"type\":\"guide.complete\",\"session\":\"" + s.getId()
                + "\",\"values\":{\"a\":\"c\"}}");
        assertNull(again.values);
        BrowserExtension.setRecoveryListener(null);
    }

    @Test
    void deeplyNestedLocatorsAreRejected() throws IOException {
        StringBuilder json = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            json.append("{\"by\":\"text\",\"value\":\"x\",\"within\":");
        }
        json.append("null");
        for (int i = 0; i < 20; i++) {
            json.append('}');
        }
        Map<String, Object> parsed = com.codename1.io.JSONParser.parseJSON(json.toString());
        assertThrows(IllegalArgumentException.class, () -> Locator.fromMap(parsed));
    }

    @Test
    void outcomesOfAnEarlierRunGoToTheRecoveryListener() {
        Recorder held = new Recorder();
        BrowserExtension.setRecoveryListener(held);
        BrowserExtension.setRecoveryListener(null);
        BrowserExtension.dispatchMessage("{\"type\":\"guide.complete\",\"session\":\"earlier\","
                + "\"values\":{\"keyId\":\"K1\"}}");
        Recorder r = new Recorder();
        BrowserExtension.setRecoveryListener(r);
        assertEquals("K1", r.values.get("keyId"));
        BrowserExtension.dispatchMessage("{\"type\":\"guide.cancelled\",\"session\":\"later\",\"reason\":\"closed\"}");
        assertEquals("closed", r.reason);
        // The same ending delivered again is not recovered twice.
        Recorder again = new Recorder();
        BrowserExtension.setRecoveryListener(again);
        BrowserExtension.dispatchMessage("{\"type\":\"guide.complete\",\"session\":\"earlier\","
                + "\"values\":{\"keyId\":\"K2\"}}");
        assertNull(again.values);
        BrowserExtension.setRecoveryListener(null);
    }
}
