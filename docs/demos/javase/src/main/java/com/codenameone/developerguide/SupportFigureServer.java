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
package com.codenameone.developerguide;

import com.codename1.backend.Backend;
import com.codename1.backend.Config;
import com.codename1.backend.messaging.support.InMemorySupportStore;
import com.codename1.backend.messaging.support.SupportConversation;
import com.codename1.backend.messaging.support.SupportHandler;
import com.codename1.backend.messaging.support.SupportMessage;
import com.codename1.backend.messaging.support.SupportProactive;
import com.codename1.backend.messaging.support.SupportService;
import com.codenameone.developerguide.screenshots.SupportFigureData;

import java.io.File;
import java.net.ServerSocket;
import java.util.Properties;

/// A real support desk for the Support Chat chapter's figures: the backend's
/// own SupportHandler on a local port, seeded straight into its store with
/// fixed times in the past, so the app's chat and the team's inbox render real
/// data and the picture is the same on every run.
final class SupportFigureServer {
    /// 2025-03-04 09:00 UTC; a past year, so every date renders the same.
    private static final long T0 = 1741078800000L;
    private static final long MIN = 60000L;
    /// Visitor ids look like the random ones clients make.
    private static final String[] VISITORS = {"3f9a2c71d0be", "8c41e6a93b27", "d27b05f4c8e1", "5e8d3a1f62c9"};
    private static int n;

    private SupportFigureServer() {
    }

    static void start() throws Exception {
        ServerSocket s = new ServerSocket(0);
        int port = s.getLocalPort();
        s.close();
        InMemorySupportStore store = new InMemorySupportStore();
        SupportService desk = new SupportService(store).setTeamName("Acme Notes")
                .setAssistantName("Acme assistant");
        desk.addProactive(new SupportProactive("pricing", "Questions about plans? We're here.")
                .page("/pricing"));

        SupportConversation sam = conversation(store, "c-sam", "Sam Rivera", "sam@example.com", "app", 0);
        msg(store, sam, SupportMessage.Author.VISITOR, "Sam Rivera",
                "My notes stopped syncing on my iPad.", 0);
        msg(store, sam, SupportMessage.Author.BOT, "Acme assistant",
                "Notes sync each time the app opens. Pull down on the list to sync now.", 1);
        msg(store, sam, SupportMessage.Author.VISITOR, "Sam Rivera", "Tried that, still stuck.", 3);
        event(store, sam, "handoff", "Dana joined the conversation.", 4);
        msg(store, sam, SupportMessage.Author.AGENT, "Dana",
                "Thanks Sam. I reset the sync on your account; pull down once more?", 9);
        msg(store, sam, SupportMessage.Author.VISITOR, "Sam Rivera", "That fixed it, thank you!", 11);
        sam.setHumanMode(true);
        sam.setAssignedAgent("Dana");
        finish(store, sam, "That fixed it, thank you!", 11);

        SupportConversation leo = conversation(store, "c-leo", "Leo Park", "leo@example.com", "web", 40);
        leo.putContext("page", "https://www.example.com/pricing");
        msg(store, leo, SupportMessage.Author.AGENT, "Acme Notes", "Questions about plans? We're here.", 40);
        msg(store, leo, SupportMessage.Author.VISITOR, "Leo Park", "Do you have a plan for a team of 12?", 42);
        leo.setUnreadForAgents(1);
        finish(store, leo, "Do you have a plan for a team of 12?", 42);

        SupportConversation ana = conversation(store, "c-ana", "Ana Silva", "ana@example.com", "app", 75);
        ana.setAccount("u-ana");
        ana.setVerifiedEmail("ana@example.com");
        msg(store, ana, SupportMessage.Author.VISITOR, "Ana Silva", "Can I export a notebook as PDF?", 75);
        msg(store, ana, SupportMessage.Author.BOT, "Acme assistant",
                "Yes: open the notebook, tap Share and choose PDF.", 76);
        ana.setStatus(SupportConversation.Status.CLOSED);
        ana.setClosedAt(T0 + 80 * MIN);
        ana.setRating(5, null);
        finish(store, ana, "Yes: open the notebook, tap Share and choose PDF.", 80);

        SupportConversation web = conversation(store, "c-web", null, null, "web", 120);
        msg(store, web, SupportMessage.Author.VISITOR, null, "Is there a Linux version?", 120);
        web.setUnreadForAgents(1);
        finish(store, web, "Is there a Linux version?", 120);

        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty(Config.SERVER_ADDRESS, "127.0.0.1");
        Backend.builder(Config.of(settings, "guide")).quiet()
                .handler(new SupportHandler(desk, "/support").addAgent(SupportFigureData.AGENT_TOKEN, "Dana"))
                .start();
        SupportFigureData.server = "http://127.0.0.1:" + port + "/support";
        SupportFigureData.appConversation = sam.getId();
    }

    private static SupportConversation conversation(InMemorySupportStore store, String id, String name,
            String email, String channel, int minute) {
        SupportConversation c = new SupportConversation(id, VISITORS[n++ % VISITORS.length], channel, T0 + minute * MIN);
        c.setVisitorName(name);
        c.setEmail(email);
        c.putContext("app", "Acme Notes 3.2");
        store.save(c);
        return c;
    }

    private static void msg(InMemorySupportStore store, SupportConversation c, SupportMessage.Author a,
            String name, String text, int minute) {
        store.append(c.getId(), a, name, text, null, T0 + minute * MIN);
    }

    private static void event(InMemorySupportStore store, SupportConversation c, String event, String text,
            int minute) {
        store.append(c.getId(), SupportMessage.Author.SYSTEM, "Acme Notes", text,
                "{\"type\":\"event\",\"event\":\"" + event + "\"}", T0 + minute * MIN);
    }

    private static void finish(InMemorySupportStore store, SupportConversation c, String preview, int minute) {
        c.setLastPreview(preview);
        c.setUpdatedAt(T0 + minute * MIN);
        c.setVisitorSeenAt(T0 + minute * MIN);
        c.setAgentSeenAt(T0 + minute * MIN);
        store.save(c);
    }

    /// The website widget, as a visitor's browser shows it, taken with the
    /// Playwright the repository pins in scripts/package.json (`npm ci` there,
    /// then `npx playwright install chromium`). Without it the figure is not
    /// produced, and the comparison names it as missing.
    static void captureWidget(File out) throws Exception {
        File pw = playwright();
        if (pw == null) {
            System.out.println("support-widget.png not produced: no scripts/node_modules/.bin/playwright");
            return;
        }
        ProcessBuilder b = new ProcessBuilder(pw.getAbsolutePath(), "screenshot", "--browser", "chromium",
                "--viewport-size", "400,640", "--color-scheme", "light", "--wait-for-timeout", "1500",
                SupportFigureData.server + "/widget?c=c-leo",
                new File(out, "support-widget.png").getAbsolutePath());
        // the widget prints times in the browser's zone
        b.environment().put("TZ", "UTC");
        b.inheritIO();
        int code = b.start().waitFor();
        if (code != 0) {
            throw new IllegalStateException("playwright screenshot exited with " + code);
        }
    }

    private static File playwright() {
        String p = System.getProperty("guide.playwright");
        if (p != null) {
            return new File(p);
        }
        File dir = new File(".").getAbsoluteFile();
        for (int i = 0; i < 5 && dir != null; i++, dir = dir.getParentFile()) {
            File f = new File(dir, "scripts/node_modules/.bin/playwright");
            if (f.isFile()) {
                return f;
            }
        }
        return null;
    }
}
