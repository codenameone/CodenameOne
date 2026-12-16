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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Two real Office apps editing together through the real server: each a JavaSE port
/// in a JVM of its own (`CollabClient`, under Xvfb), signed in as a different user who
/// registered through the API. Alice makes a document, a sheet and a deck on the server
/// and shares them with Bob; both open them from their home screens and type, edit
/// cells and add slides at the same time, and every scenario ends with both models
/// written out identically. Bob reaches the server through a [TcpCut], so his network
/// can be pulled while both go on editing. A third client, with no account at all,
/// opens the document's public link and must not be able to change it.
///
/// Latencies (an edit on one side to the other side's model holding it) are printed
/// and written to `target/collab-latency.txt`; screenshots of both windows showing the
/// other's caret go to `-Djourney.out` (default `target/collab-shots`).
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class TwoClientCollabTest {
    private static final long CONVERGE_MS = 15000;
    private static ForkedBackend backend;
    private static TcpCut bobsNetwork;
    private static ClientProcess alice;
    private static ClientProcess bob;
    private static ClientProcess anonymous;
    private static String aliceUser;
    private static String bobUser;
    private static String docId;
    private static String sheetId;
    private static String deckId;
    private static File shots;
    /// The document's text once both sides converged for the last time.
    private static String finalDocument;
    private static final List<String> REPORT = new ArrayList<String>();

    @BeforeAll
    public static void startServerAndClients() throws Exception {
        backend = ForkedBackend.start();
        String port = backend.base.substring(backend.base.lastIndexOf(':') + 1);
        bobsNetwork = new TcpCut(Integer.parseInt(port));
        String bobsOrigin = "http://127.0.0.1:" + bobsNetwork.port;
        aliceUser = backend.register("alice");
        bobUser = backend.register("bob");
        File homes = Files.createTempDirectory("office-collab").toFile();
        shots = new File(System.getProperty("journey.out", "target/collab-shots"));
        shots.mkdirs();
        // three JVMs boot their displays side by side
        alice = ClientProcess.start("alice", new File(homes, "alice"));
        bob = ClientProcess.start("bob", new File(homes, "bob"));
        anonymous = ClientProcess.start("anonymous", new File(homes, "anonymous"));
        CompletableFuture<String> a = alice.later("signin", backend.base, "alice@office.test",
                ForkedBackend.PASSWORD);
        CompletableFuture<String> b = bob.later("signin", bobsOrigin, "bob@office.test", ForkedBackend.PASSWORD);
        // "<user> 3": each is its account's first device, which made the recovery key
        assertTrue(a.get(60, TimeUnit.SECONDS).endsWith(" 3"), "Alice's device set up");
        assertTrue(b.get(60, TimeUnit.SECONDS).endsWith(" 3"), "Bob's device set up");
        // the document is processed by the server, so it can have a public link; the sheet
        // and the deck stay end-to-end encrypted, so their live channel is sealed
        docId = alice.send("create", "DOCUMENT", "Plan", "1");
        sheetId = alice.send("create", "SHEET", "Budget", "0");
        deckId = alice.send("create", "DECK", "Pitch", "0");
        for (String id : new String[]{docId, sheetId, deckId}) {
            assertEquals(String.valueOf(ServerStorageProvider.SHARED), alice.send("share", id, bobUser, "editor"),
                    "sharing " + id + " with Bob");
        }
        a = alice.later("start");
        b = bob.later("start");
        a.get(90, TimeUnit.SECONDS);
        b.get(90, TimeUnit.SECONDS);
    }

    @AfterAll
    public static void stopAll() throws Exception {
        for (ClientProcess c : new ClientProcess[]{alice, bob, anonymous}) {
            if (c != null) {
                c.stop();
            }
        }
        if (bobsNetwork != null) {
            bobsNetwork.cut();
        }
        if (backend != null) {
            backend.stop();
        }
        if (!REPORT.isEmpty()) {
            File out = new File("target/collab-latency.txt");
            Files.write(out.toPath(), String.join("\n", REPORT).concat("\n").getBytes(StandardCharsets.UTF_8));
            System.out.println(String.join("\n", REPORT));
        }
    }

    // both sides' models written out identically, within the bound
    private static String converge(String what) throws Exception {
        long t0 = System.currentTimeMillis();
        String a = null;
        String b = null;
        while (System.currentTimeMillis() - t0 < CONVERGE_MS) {
            CompletableFuture<String> fa = alice.later("dump");
            CompletableFuture<String> fb = bob.later("dump");
            a = fa.get(30, TimeUnit.SECONDS);
            b = fb.get(30, TimeUnit.SECONDS);
            if (a.equals(b)) {
                REPORT.add(what + ": converged in " + (System.currentTimeMillis() - t0) + " ms");
                return a;
            }
            Thread.sleep(50);
        }
        fail(what + ": the two models did not converge in " + CONVERGE_MS + " ms\n--- Alice ---\n" + a
                + "\n--- Bob ---\n" + b);
        return null;
    }

    // one edit's way from one app to the other: `from` types `marker` at the end of
    // paragraph 0, `to` waits for it
    private static long docLatency(ClientProcess from, ClientProcess to, String marker) throws Exception {
        CompletableFuture<String> seen = to.later("await", marker, "10000");
        String typed = from.send("type", "0", marker, "0");
        long sent = Long.parseLong(typed.substring(typed.indexOf(' ') + 1));
        return Long.parseLong(seen.get(15, TimeUnit.SECONDS)) - sent;
    }

    // back to the home screen on both sides, as File > Close does
    private static void closeBoth() throws Exception {
        CompletableFuture<String> a = alice.later("close");
        CompletableFuture<String> b = bob.later("close");
        a.get(40, TimeUnit.SECONDS);
        b.get(40, TimeUnit.SECONDS);
    }

    private static String stats(List<Long> l) {
        List<Long> s = new ArrayList<Long>(l);
        Collections.sort(s);
        return "median " + s.get(s.size() / 2) + " ms, max " + s.get(s.size() - 1) + " ms over " + s.size();
    }

    private static String paragraph0(String dump) {
        for (String line : dump.split("\n")) {
            if (line.startsWith("P ")) {
                return line.substring(line.indexOf('|') + 1, line.lastIndexOf('|'));
            }
        }
        return null;
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    @Test
    @Order(1)
    public void aDocumentConvergesUnderInterleavedTypingPresenceOfflineAndConflicts() throws Exception {
        REPORT.add("open document: Alice " + alice.send("open", docId) + " ms, Bob " + bob.send("open", docId)
                + " ms");
        assertTrue(converge("document opened").indexOf("Shared from the start.") >= 0);

        List<Long> latencies = new ArrayList<Long>();
        for (int i = 0; i < 5; i++) {
            latencies.add(docLatency(alice, bob, " a" + i + "x"));
            latencies.add(docLatency(bob, alice, " b" + i + "y"));
        }
        REPORT.add("document keystroke latency: " + stats(latencies));
        converge("document after the latency rounds");

        // both type into the same paragraph at once, a key every 15 ms each; letters the
        // latency markers do not use, which the typing corrector capitalises at a sentence start
        CompletableFuture<String> ta = alice.later("type", "0", " QQQQQQQQQQQQQQQQQQQQ", "15");
        CompletableFuture<String> tb = bob.later("type", "0", " ZZZZZZZZZZZZZZZZZZZZ", "15");
        ta.get(30, TimeUnit.SECONDS);
        tb.get(30, TimeUnit.SECONDS);
        String typed = paragraph0(converge("document after interleaved typing"));
        assertEquals(20, count(typed, 'Q'), "every key Alice pressed is kept: " + typed);
        assertEquals(20, count(typed, 'Z'), "every key Bob pressed is kept: " + typed);

        // presence: each places a caret; each sees the other's
        alice.send("caret", "0", "3");
        bob.send("caret", "0", "9");
        long until = System.currentTimeMillis() + 10000;
        String seenByAlice = "";
        String seenByBob = "";
        while (System.currentTimeMillis() < until) {
            seenByAlice = alice.send("presence");
            seenByBob = bob.send("presence");
            if ("9".equals(alice.send("caretOf", bobUser)) && "3".equals(bob.send("caretOf", aliceUser))) {
                break;
            }
            Thread.sleep(100);
        }
        assertTrue(seenByAlice.indexOf(bobUser + "={") >= 0 && seenByAlice.indexOf("anchor=") >= 0,
                "Alice sees where Bob's caret is: " + seenByAlice);
        assertTrue(seenByBob.indexOf(aliceUser + "={") >= 0 && seenByBob.indexOf("anchor=") >= 0,
                "Bob sees where Alice's caret is: " + seenByBob);
        assertEquals("9", alice.send("caretOf", bobUser), "Alice draws Bob's caret where he put it");
        assertEquals("3", bob.send("caretOf", aliceUser), "Bob draws Alice's caret where she put it");
        REPORT.add("screenshot " + alice.send("shot", new File(shots, "collab-alice-document.png").getAbsolutePath()));
        REPORT.add("screenshot " + bob.send("shot", new File(shots, "collab-bob-document.png").getAbsolutePath()));

        // conflict: both delete overlapping ranges at once; what either deleted is gone
        String before = paragraph0(converge("document before the conflicting deletes"));
        CompletableFuture<String> da = alice.later("delete", "0", "0", "10");
        CompletableFuture<String> db = bob.later("delete", "0", "5", "15");
        da.get(30, TimeUnit.SECONDS);
        db.get(30, TimeUnit.SECONDS);
        assertEquals(before.substring(15), paragraph0(converge("document after conflicting deletes")),
                "the union of both deletes is gone, nothing else");

        // offline: Bob's network goes; both keep typing; it comes back
        bobsNetwork.cut();
        until = System.currentTimeMillis() + 15000;
        String state = "";
        while (System.currentTimeMillis() < until && !"offline".equals(state)) {
            state = bob.send("state");
            Thread.sleep(50);
        }
        assertEquals("offline", state, "Bob's app notices it is offline");
        alice.send("type", "0", " ONLINE-ALICE", "10");
        bob.send("type", "0", " OFFLINE-BOB", "10");
        assertTrue(Integer.parseInt(bob.send("unacked")) > 0, "Bob's offline edits wait on his device");
        long back = System.currentTimeMillis();
        bobsNetwork.restore();
        String merged = converge("document after Bob reconnects");
        REPORT.add("offline: reconnect to converged " + (System.currentTimeMillis() - back) + " ms");
        assertTrue(merged.indexOf("ONLINE-ALICE") >= 0 && merged.indexOf("OFFLINE-BOB") >= 0,
                "both sides' edits survive the outage: " + merged);
        until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && !"0".equals(bob.send("unacked"))) {
            Thread.sleep(50);
        }
        assertEquals("0", bob.send("unacked"), "the server confirmed every edit Bob made offline");
        finalDocument = paragraph0(merged);
    }

    @Test
    @Order(2)
    public void aSheetConvergesUnderOverlappingCellEdits() throws Exception {
        closeBoth();
        REPORT.add("open sheet: Alice " + alice.send("open", sheetId) + " ms, Bob " + bob.send("open", sheetId)
                + " ms");
        converge("sheet opened");
        List<Long> latencies = new ArrayList<Long>();
        for (int i = 0; i < 5; i++) {
            CompletableFuture<String> seen = bob.later("await", "cell-a" + i, "10000");
            long sent = Long.parseLong(alice.send("cell", String.valueOf(20 + i), "0", "cell-a" + i));
            latencies.add(Long.parseLong(seen.get(15, TimeUnit.SECONDS)) - sent);
        }
        REPORT.add("sheet cell latency: " + stats(latencies));
        // rows 1-6 by Alice and 4-9 by Bob in column 0, both at once; B3 by both
        CompletableFuture<Void> ea = CompletableFuture.runAsync(() -> {
            try {
                for (int r = 1; r <= 6; r++) {
                    alice.send("cell", String.valueOf(r), "0", "alice-" + r);
                }
                alice.send("cell", "2", "1", "=1+1");
            } catch (Exception e) { // NOPMD AvoidCatchingGenericException - rethrown to the test thread
                throw new IllegalStateException(e);
            }
        });
        CompletableFuture<Void> eb = CompletableFuture.runAsync(() -> {
            try {
                for (int r = 4; r <= 9; r++) {
                    bob.send("cell", String.valueOf(r), "0", "bob-" + r);
                }
                bob.send("cell", "2", "1", "40");
            } catch (Exception e) { // NOPMD AvoidCatchingGenericException - rethrown to the test thread
                throw new IllegalStateException(e);
            }
        });
        ea.get(30, TimeUnit.SECONDS);
        eb.get(30, TimeUnit.SECONDS);
        String sheet = converge("sheet after overlapping edits");
        for (int r = 1; r <= 9; r++) {
            assertTrue(sheet.indexOf(r + ",0 ") >= 0, "row " + r + " holds one of the edits: " + sheet);
        }
        assertTrue(sheet.indexOf("2,1 =1+1 -> 2") >= 0 || sheet.indexOf("2,1 40") >= 0,
                "B3 holds one of the two edits: " + sheet);
    }

    @Test
    @Order(3)
    public void aDeckConvergesWhenBothAddAndEditSlides() throws Exception {
        closeBoth();
        REPORT.add("open deck: Alice " + alice.send("open", deckId) + " ms, Bob " + bob.send("open", deckId)
                + " ms");
        String opened = converge("deck opened");
        int before = opened.split("\nS |^S ").length - 1;
        CompletableFuture<String> aa = alice.later("addSlide", "1");
        CompletableFuture<String> ab = bob.later("addSlide", "1");
        String added = "Alice added " + aa.get(30, TimeUnit.SECONDS) + ", Bob " + ab.get(30, TimeUnit.SECONDS);
        CompletableFuture<String> sa = alice.later("slideText", "0", "Title by Alice");
        CompletableFuture<String> sb = bob.later("slideText", "0", "Title by Bob");
        sa.get(30, TimeUnit.SECONDS);
        sb.get(30, TimeUnit.SECONDS);
        String deck = converge("deck after both added and edited slides");
        assertEquals(before + 2, deck.split("\nS |^S ").length - 1, "both new slides are there (" + added + "): " + deck);
        assertTrue(deck.indexOf("Title by Alice") >= 0 || deck.indexOf("Title by Bob") >= 0,
                "the title holds one of the two edits: " + deck);
    }

    @Test
    @Order(4)
    public void aPublicLinkOpensReadOnlyForAnAnonymousClient() throws Exception {
        closeBoth();
        String link = alice.send("link", docId, "reader");
        String seen = anonymous.send("anon", backend.base, link, docId);
        assertTrue(seen.startsWith("get 200"), seen);
        assertTrue(seen.indexOf("put 403") >= 0, "a reader link cannot save: " + seen);
        assertTrue(seen.indexOf("ticket 401") >= 0, "no live channel without an account: " + seen);
        assertTrue(seen.indexOf("document 401") >= 0, "the API is closed to a link holder: " + seen);
        // What the link serves is the content stored on the server, and a live document's
        // edits go to its operation log, never back into that content (OfficeApp.OpenDoc's
        // edited() and flush() stop for a live file): the link shows the text as it was
        // when the document went live, not finalDocument. Nothing in the tree renders a
        // link yet; a viewer needs the server to fold the log into the content first.
        assertEquals("Shared from the start.", paragraph0(seen), "the link opens and decodes the stored document");
        REPORT.add("public link: the stored content, " + (paragraph0(seen).equals(finalDocument) ? "current"
                : "older than the live edits"));
    }
}
