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
package com.codename1.cloud.firebase;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ListenResilienceTest extends UITestBase {

    private static String frame(String json) {
        return json.length() + "\n" + json;
    }

    private static final String HANDSHAKE = frame("[[0,[\"c\",\"SID\",\"\",8,12,30000]]]");

    @Test
    void anAcceptedHandshakeAloneDoesNotResetTheBackoff() {
        FirestoreTest.FakeTransport t = new FirestoreTest.FakeTransport();
        FirestoreTest.FakeScheduler s = new FirestoreTest.FakeScheduler();
        FirestoreTest.RecordingListener l = new FirestoreTest.RecordingListener();
        Firestore db = new Firestore("p");
        db.setTransport(t);
        ListenController c = new ListenController(db, "c/d", null, l);
        c.setScheduler(s);
        c.setTimings(1000, 5000, 200, 800);

        // Handshake accepted, back channel refused; the poll stays pending.
        t.answer(200, HANDSHAKE, "gs");
        t.answer(503, "down");
        c.start();
        assertEquals(400, c.getBackoff());
        t.answer(200, HANDSHAKE, "gs");
        t.answer(503, "down");
        s.run(200);
        assertEquals(800, c.getBackoff());
        assertTrue(s.has(400));
        c.remove();
    }

    @Test
    void anyBrokenFrameFailsTheChannelInsteadOfEscaping() {
        FirestoreTest.FakeTransport t = new FirestoreTest.FakeTransport();
        FirestoreTest.FakeScheduler s = new FirestoreTest.FakeScheduler();
        FirestoreTest.RecordingListener l = new FirestoreTest.RecordingListener();
        Firestore db = new Firestore("p");
        db.setTransport(t);
        ListenController c = new ListenController(db, "c/d", null, l);
        c.setScheduler(s);
        c.setTimings(1000, 5000, 200, 800);
        t.answer(200, HANDSHAKE, "gs");
        // Used to escape as a NumberFormatException.
        t.answer(200, "98765432109\n[]");
        c.start();
        assertFalse(c.isLive());
        assertEquals(1, l.errors.size());
        c.remove();
    }

    @Test
    void parserCapsTheLengthDigitsAndTheFrameSize() {
        assertThrows(IllegalStateException.class, () -> new WebChannelParser().feed("1234567890\n[]"));
        assertThrows(IllegalStateException.class, () -> new WebChannelParser().feed("12345678901"));
        assertThrows(IllegalStateException.class, () -> new WebChannelParser().feed("99999999\n[]"));
        WebChannelParser p = new WebChannelParser();
        assertTrue(p.feed("123456").isEmpty());
        assertEquals(1, new WebChannelParser().feed(frame("[[1,[\"noop\"]]]")).size());
    }
}
