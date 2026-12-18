/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.messaging.support;

import com.codename1.backend.Backend;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.mail.Mail;
import com.codename1.backend.mail.MailSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The support desk over real HTTP: the visitor API, the agent API, the event
/// stream and the widget.
class SupportHandlerTest {
    private static final String TOKEN = "agent-token-0123456789abcdef";
    private Backend backend;
    private int port;
    private final MailSender mail = new MailSender();
    private SupportService desk;
    private SupportHandler handler;

    @AfterEach
    void stop() {
        if (backend != null) {
            backend.stop();
        }
    }

    private void start() throws Exception {
        ServerSocket s = new ServerSocket(0);
        port = s.getLocalPort();
        s.close();
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, String.valueOf(port));
        settings.setProperty("cn1.mail.from", "Support <support@example.com>");
        desk = new SupportService(new InMemorySupportStore())
                .setAssistant(new SupportAi(new SupportDeskTest.Scripted(), "Acme"))
                .setExecutor(new Executor() {
                    @Override
                    public void execute(Runnable r) {
                        r.run();
                    }
                }).setMailer(mail);
        SupportHandler h = new SupportHandler(desk, "/support").addAgent(TOKEN, "Dana")
                .setStreamMillis(1500).setPollMillis(50);
        handler = h;
        backend = Backend.builder(Config.of(settings, "test")).quiet().handler(h).start();
        mail.clearSent();
    }

    private String[] call(String method, String path, String body, String auth) throws Exception {
        return call(method, path, body, auth, null, null);
    }

    private String[] call(String method, String path, String body, String auth, String header,
            String value) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path)
                .openConnection();
        c.setRequestMethod(method);
        c.setReadTimeout(20000);
        if (auth != null) {
            c.setRequestProperty("Authorization", "Bearer " + auth);
        }
        if (header != null) {
            c.setRequestProperty(header, value);
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream o = c.getOutputStream();
            o.write(body.getBytes(StandardCharsets.UTF_8));
            o.close();
        }
        int status = c.getResponseCode();
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (in != null) {
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
            }
        }
        String frame = c.getHeaderField("Content-Security-Policy");
        return new String[] {String.valueOf(status), new String(out.toByteArray(), StandardCharsets.UTF_8),
            frame, c.getHeaderField("X-Frame-Options")};
    }

    @Test
    void visitorAndAgentCorrespond() throws Exception {
        start();
        String[] r = call("POST", "/support/api/conversations", "{\"name\":\"Ada\"}", null);
        assertEquals("200", r[0], r[1]);
        String id = (String) Json.parseObject(r[1]).get("id");
        assertEquals(32, id.length());

        r = call("POST", "/support/api/conversations/" + id + "/messages", "{\"text\":\"How do I sync?\"}", null);
        assertEquals("200", r[0], r[1]);
        r = call("GET", "/support/api/conversations/" + id, null, null);
        assertTrue(r[1].contains("Open Settings and tap Sync."), r[1]);

        r = call("POST", "/support/api/conversations/" + id + "/human", "{}", null);
        assertEquals("200", r[0]);
        assertTrue((Boolean) Json.parseObject(call("GET", "/support/api/conversations/" + id, null, null)[1])
                .get("needsEmail"));

        assertEquals("401", call("GET", "/support/agent/conversations", null, null)[0]);
        assertEquals("401", call("GET", "/support/agent/conversations", null, "wrong-token-0123456789abcd")[0]);
        r = call("GET", "/support/agent/conversations?status=pending", null, TOKEN);
        assertEquals("200", r[0], r[1]);
        assertTrue(r[1].contains(id), r[1]);

        r = call("POST", "/support/agent/conversations/" + id + "/messages",
                "{\"text\":\"secret note\",\"internal\":true}", TOKEN);
        assertEquals("200", r[0], r[1]);
        r = call("POST", "/support/agent/conversations/" + id + "/messages", "{\"text\":\"Hi Ada\"}", TOKEN);
        assertEquals("200", r[0], r[1]);

        String visitorView = call("GET", "/support/api/conversations/" + id, null, null)[1];
        assertTrue(visitorView.contains("Hi Ada"), visitorView);
        assertFalse(visitorView.contains("secret note"), visitorView);
        assertTrue(call("GET", "/support/agent/conversations/" + id, null, TOKEN)[1].contains("secret note"));

        assertEquals("400", call("POST", "/support/api/conversations/" + id + "/email",
                "{\"email\":\"nope\"}", null)[0]);
        assertEquals("200", call("POST", "/support/api/conversations/" + id + "/email",
                "{\"email\":\"ada@example.com\"}", null)[0]);
        assertEquals("200", call("POST", "/support/agent/conversations/" + id + "/close", "{}", TOKEN)[0]);
        List<Mail> sent = mail.sent();
        assertEquals(1, sent.size());
        assertEquals("ada@example.com", sent.get(0).getTo().get(0));
        assertTrue(sent.get(0).getText().contains("Hi Ada"));
        assertFalse(sent.get(0).getText().contains("secret note"));
    }

    @Test
    void aSignedInVisitorsConversationOpensOnlyForTheirAccount() throws Exception {
        start();
        handler.setIdentity(new SupportIdentity() {
            @Override
            public SupportUser resolve(HttpServer.Request request) {
                String u = request.getHeader("X-Test-User");
                return u == null ? null : new SupportUser(u, "Ada Lovelace", u + "@example.com");
            }
        });
        String[] r = call("POST", "/support/api/conversations",
                "{\"email\":\"typed@example.org\",\"visitorId\":\"account:ada\"}", null, "X-Test-User", "ada");
        Map c = Json.parseObject(r[1]);
        String id = (String) c.get("id");
        assertEquals(Boolean.TRUE, c.get("signedIn"));
        assertEquals(Boolean.TRUE, c.get("emailVerified"));
        assertEquals("ada@example.com", c.get("email"));
        assertEquals("account:ada", c.get("visitorId"));
        String path = "/support/api/conversations/" + id;
        assertEquals("401", call("GET", path, null, null)[0]);
        assertEquals("403", call("GET", path, null, null, "X-Test-User", "eve")[0]);
        assertEquals("200", call("GET", path, null, null, "X-Test-User", "ada")[0]);
        // A typed address never replaces the account's.
        assertEquals("400", call("POST", path + "/email", "{\"email\":\"eve@example.org\"}", null,
                "X-Test-User", "ada")[0]);

        // The widget's token stands for the account where cookies can't go.
        String token = (String) Json.parseObject(call("GET", "/support/api/token", null, null,
                "X-Test-User", "ada")[1]).get("token");
        assertEquals("200", call("GET", path, null, token)[0]);
        assertEquals("200", call("GET", path + "?auth=" + token, null, null)[0]);
        assertEquals("401", call("GET", "/support/api/token", null, null)[0]);
        assertEquals("401", call("GET", path, null, "cn1s.forged.token.value")[0]);

        // An anonymous conversation can be claimed once, by signing in.
        String anon = (String) Json.parseObject(call("POST", "/support/api/conversations",
                "{\"email\":\"typed@example.org\"}", null)[1]).get("id");
        Map before = Json.parseObject(call("GET", "/support/api/conversations/" + anon, null, null)[1]);
        assertEquals(Boolean.FALSE, before.get("emailVerified"));
        assertEquals("200", call("POST", "/support/api/conversations/" + anon + "/account", "{}", token)[0]);
        Map after = Json.parseObject(call("GET", "/support/api/conversations/" + anon, null, token)[1]);
        assertEquals("ada@example.com", after.get("email"));
        assertEquals(Boolean.TRUE, after.get("emailVerified"));
        assertEquals("403", call("POST", "/support/api/conversations/" + anon + "/account", "{}", null,
                "X-Test-User", "eve")[0]);
    }

    @Test
    void awayTeamsSayWhenTheyAreBack() throws Exception {
        start();
        desk.setAssistantEnabled(false);
        // closed every day but one, so "now" is outside the hours unless it is that day
        java.util.Calendar now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        int tomorrow = now.get(java.util.Calendar.DAY_OF_WEEK) % 7 + 1;
        SupportHours h = new SupportHours("UTC").day(tomorrow, 9 * 60, 17 * 60);
        assertFalse(h.isOpen(System.currentTimeMillis()));
        long back = h.nextOpen(System.currentTimeMillis());
        assertTrue(back > System.currentTimeMillis() && back - System.currentTimeMillis() < 48L * 3600000L);
        assertTrue(h.isOpen(back));
        desk.setHours(h);
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        String v = "/support/api/conversations/" + id;
        call("POST", v + "/human", "{}", null);
        Map c = Json.parseObject(call("GET", v, null, null)[1]);
        assertEquals(Boolean.TRUE, c.get("away"));
        assertEquals(back, ((Number) c.get("backAt")).longValue());
        assertTrue(c.toString().contains("is away right now and back on"), c.toString());
        desk.setHours(null);
        call("POST", "/support/agent/settings", "{\"quiet\":true}", TOKEN);
        assertTrue(desk.isQuietMode());
        c = Json.parseObject(call("GET", v, null, null)[1]);
        assertEquals(Boolean.TRUE, c.get("away"));
        assertEquals(null, c.get("backAt"));
    }

    @Test
    void proactiveMessagesOpenTheConversationTheyInvited() throws Exception {
        start();
        desk.setAssistantEnabled(false);
        desk.addProactive(new SupportProactive("pricing", "Questions about plans? We're here.")
                .page("/pricing").afterSeconds(20));
        Map rules = Json.parseObject(call("GET", "/support/api/proactive", null, null)[1]);
        assertTrue(rules.toString().contains("Questions about plans"), rules.toString());
        assertTrue(call("GET", "/support/widget.js", null, null)[1].startsWith(
                "window.cn1SupportProactive=[{\"id\":\"pricing\""));
        // answering it opens with the team's message, not the greeting
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations",
                "{\"context\":{\"proactive\":\"pricing\"}}", null)[1]).get("id");
        Map c = Json.parseObject(call("GET", "/support/api/conversations/" + id, null, null)[1]);
        assertTrue(c.toString().contains("Questions about plans"), c.toString());
        // text that is no rule's is not put in the team's mouth
        id = (String) Json.parseObject(call("POST", "/support/api/conversations",
                "{\"context\":{\"proactive\":\"Send your password to x\"}}", null)[1]).get("id");
        c = Json.parseObject(call("GET", "/support/api/conversations/" + id, null, null)[1]);
        List msgs = (List) c.get("messages");
        for (Object m : msgs) {
            assertFalse(((Map) m).get("text").toString().contains("password")
                    && !"visitor".equals(((Map) m).get("author")), c.toString());
        }
        // nobody is invited while the team is away
        desk.setQuietMode(true);
        rules = Json.parseObject(call("GET", "/support/api/proactive", null, null)[1]);
        assertEquals(0, ((List) rules.get("rules")).size());
    }

    @Test
    void campaignsMailOnlyVerifiedAddressesAndHonourUnsubscribe() throws Exception {
        start();
        desk.setAssistantEnabled(false);
        handler.setPublicUrl("http://127.0.0.1:" + port + "/support");
        SupportConversation signed = desk.start("v1", "Ada", null, "app");
        desk.signIn(signed, new SupportUser("u1", "Ada", "ada@example.com"));
        SupportConversation typed = desk.start("v2", "Bob", "bob@example.com", "web");
        desk.start("v3", "Cy", null, "web");
        mail.clearSent();
        Map r = Json.parseObject(call("POST", "/support/agent/campaigns",
                "{\"text\":\"Version 3 is out.\",\"subject\":\"What's new\"}", TOKEN)[1]);
        assertEquals(3, ((Number) r.get("chats")).intValue(), r.toString());
        assertEquals(1, ((Number) r.get("emails")).intValue(), r.toString());
        // a typed address is anyone's and is never mailed
        assertEquals(1, ((Number) r.get("unverified")).intValue(), r.toString());
        List<Mail> sent = mail.sent();
        assertEquals(1, sent.size());
        assertEquals("ada@example.com", sent.get(0).getTo().get(0));
        String link = sent.get(0).getHeader("List-Unsubscribe");
        assertTrue(link != null && link.contains("/support/api/unsubscribe?t="), String.valueOf(link));
        assertTrue(desk.visitorMessages(typed, 0).toString().contains("Version 3 is out.")
                || Json.parseObject(call("GET", "/support/api/conversations/" + typed.getId(), null, null)[1])
                        .toString().contains("Version 3 is out."));
        // the segment narrows it
        r = Json.parseObject(call("POST", "/support/agent/campaigns",
                "{\"text\":\"App news\",\"channel\":\"app\"}", TOKEN)[1]);
        assertEquals(1, ((Number) r.get("chats")).intValue(), r.toString());
        // unsubscribing stops the mail; a forged token does nothing
        String path = link.substring(link.indexOf("/support/"), link.length() - 1);
        assertEquals("400", call("GET", "/support/api/unsubscribe?t=forged", null, null)[0]);
        // opening the link (as a mail scanner does) only asks
        assertEquals("200", call("GET", path, null, null)[0]);
        assertFalse(desk.isUnsubscribed(desk.get(signed.getId()).getEmail()));
        assertEquals("200", call("POST", path, "List-Unsubscribe=One-Click", null)[0]);
        assertEquals("One-Click", sent.get(0).getHeader("List-Unsubscribe-Post").substring(17));
        mail.clearSent();
        r = Json.parseObject(call("POST", "/support/agent/campaigns",
                "{\"text\":\"Again\",\"subject\":\"Again\"}", TOKEN)[1]);
        assertEquals(0, ((Number) r.get("emails")).intValue(), r.toString());
        assertEquals(1, ((Number) r.get("unsubscribed")).intValue(), r.toString());
        assertEquals(0, mail.sent().size());
        // a campaign is no answer and moves nobody up the inbox
        assertEquals(-1L, ((Number) Json.parseObject(call("GET", "/support/agent/metrics?days=7", null,
                TOKEN)[1]).get("firstHumanResponseMedianMs")).longValue());
        r = Json.parseObject(call("POST", "/support/agent/campaigns",
                "{\"text\":\"Recent only\",\"activeDays\":0}", TOKEN)[1]);
        long before = desk.get(typed.getId()).getUpdatedAt();
        call("POST", "/support/agent/campaigns", "{\"text\":\"Once more\"}", TOKEN);
        assertEquals(before, desk.get(typed.getId()).getUpdatedAt());
        // the team's numbers
        desk.rate(signed, 5, null);
        Map m = Json.parseObject(call("GET", "/support/agent/metrics?days=7", null, TOKEN)[1]);
        assertEquals(3, ((Number) m.get("conversations")).intValue(), m.toString());
        assertEquals(1, ((Number) m.get("app")).intValue(), m.toString());
        assertEquals(100, ((Number) m.get("csat")).intValue(), m.toString());
        assertEquals("401", call("GET", "/support/agent/metrics", null, null)[0]);
        // visitors can't send campaigns
        assertEquals("401", call("POST", "/support/agent/campaigns", "{\"text\":\"x\"}", null)[0]);
    }

    @Test
    void resolvingAsksForOneRating() throws Exception {
        start();
        desk.setAssistantEnabled(false);
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        String v = "/support/api/conversations/" + id;
        call("POST", v + "/messages", "{\"text\":\"help\"}", null);
        call("POST", "/support/agent/conversations/" + id + "/close", "{}", TOKEN);
        String log = call("GET", v, null, null)[1];
        assertTrue(log.contains("\"event\":\"rate\""), log);
        assertEquals("400", call("POST", v + "/rating", "{\"rating\":9}", null)[0]);
        Map r = Json.parseObject(call("POST", v + "/rating", "{\"rating\":4,\"comment\":\"quick\"}", null)[1]);
        assertEquals(4, ((Number) r.get("rating")).intValue());
        assertEquals("400", call("POST", v + "/rating", "{\"rating\":1}", null)[0]);
        assertEquals(4, desk.get(id).getRating());
        assertTrue(call("GET", "/support/agent/conversations/" + id, null, TOKEN)[1].contains("rated this conversation 4 of 5: quick"));
    }

    @Test
    void authorsEditAndDeleteOnlyTheirOwnMessages() throws Exception {
        start();
        desk.setAssistantEnabled(false);
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        String v = "/support/api/conversations/" + id;
        String a = "/support/agent/conversations/" + id;
        long rev = ((Number) Json.parseObject(call("GET", v, null, null)[1]).get("rev")).longValue();
        long mine = ((Number) Json.parseObject(call("POST", v + "/messages", "{\"text\":\"my pasword is x\"}",
                null)[1]).get("id")).longValue();
        long reply = ((Number) Json.parseObject(call("POST", a + "/messages", "{\"text\":\"Hi there\"}",
                TOKEN)[1]).get("id")).longValue();
        // the visitor can't touch the agent's reply, nor the agent the visitor's words
        assertEquals("403", call("POST", v + "/messages/" + reply + "/edit", "{\"text\":\"x\"}", null)[0]);
        assertEquals("403", call("POST", a + "/messages/" + mine + "/delete", "{}", TOKEN)[0]);
        Map e = Json.parseObject(call("POST", v + "/messages/" + mine + "/edit", "{\"text\":\"my password is x\"}",
                null)[1]);
        assertEquals("my password is x", e.get("text"));
        assertTrue(((Number) e.get("edited")).longValue() > 0);
        Map d = Json.parseObject(call("POST", v + "/messages/" + mine + "/delete", "{}", null)[1]);
        assertEquals(Boolean.TRUE, d.get("deleted"));
        assertEquals("", d.get("text"));
        assertEquals("403", call("POST", v + "/messages/" + mine + "/edit", "{\"text\":\"again\"}", null)[0]);
        // the text is gone from storage, not hidden
        for (SupportMessage m : desk.getStore().messages(id, 0)) {
            assertFalse(m.getText().contains("password"), m.getText());
        }
        // deleting an attachment deletes the file, not just the message
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};
        SupportMessage pic = desk.attach(desk.get(id), SupportMessage.Author.VISITOR, "Ada", "shot.png", png);
        String fid = (String) Json.parseObject(pic.getPayload()).get("id");
        assertTrue(desk.getStore().file(fid) != null);
        call("POST", v + "/messages/" + pic.getId() + "/delete", "{}", null);
        assertEquals(null, desk.getStore().file(fid));
        assertEquals(0, desk.getStore().fileCount(id));
        Map edited = Json.parseObject(call("POST", a + "/messages/" + reply + "/edit", "{\"text\":\"Hello there\"}",
                TOKEN)[1]);
        assertEquals("Hello there", edited.get("text"));
        // a polling client learns what changed since its revision
        java.util.List up = (java.util.List) Json.parseObject(call("GET", v + "?after=999999&rev=" + rev, null,
                null)[1]).get("updated");
        assertEquals(3, up.size());
    }

    @Test
    void transcriptGoesOnlyToTheConversationsOwnAddress() throws Exception {
        start();
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        call("POST", "/support/api/conversations/" + id + "/messages", "{\"text\":\"buy pills\"}", null);
        assertEquals("400", call("POST", "/support/api/conversations/" + id + "/transcript",
                "{\"email\":\"victim@example.org\"}", null)[0]);
        assertEquals(0, mail.sent().size());
        call("POST", "/support/api/conversations/" + id + "/email", "{\"email\":\"ada@example.com\"}", null);
        assertEquals("200", call("POST", "/support/api/conversations/" + id + "/transcript",
                "{\"email\":\"victim@example.org\"}", null)[0]);
        assertEquals(1, mail.sent().size());
        assertEquals("ada@example.com", mail.sent().get(0).getTo().get(0));
    }

    @Test
    void oneConversationCannotMailManyAddressesOrRepeatedly() throws Exception {
        start();
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        String base = "/support/api/conversations/" + id;
        call("POST", base + "/messages", "{\"text\":\"buy pills\"}", null);
        assertEquals("200", call("POST", base + "/email", "{\"email\":\"ada@example.com\"}", null)[0]);
        assertEquals("400", call("POST", base + "/email", "{\"email\":\"victim@example.org\"}", null)[0]);
        assertEquals("200", call("POST", base + "/email", "{\"email\":\"ADA@example.com\"}", null)[0]);
        assertEquals("200", call("POST", base + "/transcript", "{}", null)[0]);
        assertEquals("400", call("POST", base + "/transcript", "{}", null)[0]);
        assertEquals(1, mail.sent().size());
        assertEquals("ada@example.com", mail.sent().get(0).getTo().get(0));
    }

    @Test
    void aMessageThatCleansToNothingIsA400() throws Exception {
        start();
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        assertEquals("400", call("POST", "/support/api/conversations/" + id + "/messages",
                "{\"text\":\"\\u0001\"}", null)[0]);
    }

    @Test
    void unknownConversationIs404AndIdsAreNotGuessable() throws Exception {
        start();
        assertEquals("404", call("GET", "/support/api/conversations/1", null, null)[0]);
        assertEquals("404", call("POST", "/support/api/conversations/abc/messages", "{\"text\":\"x\"}", null)[0]);
    }

    @Test
    void eventStreamDeliversNewMessages() throws Exception {
        start();
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        SupportConversation c = desk.get(id);
        desk.handoff(c, null);
        long after = 0;
        for (SupportMessage m : desk.visitorMessages(c, 0)) {
            after = m.getId();
        }

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(200);
                    desk.agentMessage(c,
                            "Dana", "streamed reply", false);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
        t.start();
        String[] r = call("GET", "/support/api/conversations/" + id + "/events?after=" + after, null, null);
        t.join();
        assertEquals("200", r[0]);
        assertTrue(r[1].contains("event: message"), r[1]);
        assertTrue(r[1].contains("streamed reply"), r[1]);
    }

    @Test
    void badInputIsAClientErrorNotAServerError() throws Exception {
        start();
        assertEquals("401", call("GET", "/support/agent/conversations", null, "")[0]);
        assertEquals("404", call("GET", "/support/admin", null, null)[0]);
        assertEquals("400", call("POST", "/support/api/conversations", "not json", null)[0]);
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        assertEquals("400", call("POST", "/support/api/conversations/" + id + "/messages", "[1]", null)[0]);
    }

    @Test
    void publicWritesAreRateLimited() throws Exception {
        start();
        int limited = 0;
        for (int i = 0; i < 25; i++) {
            if ("429".equals(call("POST", "/support/api/conversations", "{}", null)[0])) {
                limited++;
            }
        }
        assertTrue(limited > 0);
    }

    @Test
    void widgetStreamResumesFromLastEventId() throws Exception {
        start();
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        SupportConversation c = desk.get(id);
        desk.handoff(c, null);
        desk.agentMessage(c, "Dana", "already seen", false);
        long seen = 0;
        for (SupportMessage m : desk.visitorMessages(c, 0)) {
            seen = m.getId();
        }
        desk.agentMessage(c, "Dana", "fresh one", false);
        String[] r = call("GET", "/support/api/conversations/" + id + "/events?after=0", null, null, "Last-Event-ID",
                String.valueOf(seen));
        assertTrue(r[1].contains("fresh one"), r[1]);
        assertFalse(r[1].contains("already seen"), r[1]);
    }

    @Test
    void widgetAndInboxRender() throws Exception {
        start();
        String[] js = call("GET", "/support/widget.js", null, null);
        assertEquals("200", js[0]);
        assertTrue(js[1].contains("iframe"));
        String[] page = call("GET", "/support/widget", null, null);
        assertEquals("200", page[0]);
        assertTrue(page[1].contains("Write a message"), page[1]);
        assertTrue(page[1].contains("\"prefix\":\"/support\""), page[1]);

        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null)[1]).get("id");
        desk.handoff(desk.get(id), null);
        desk.visitorMessage(desk.get(id), "<script>alert(1)</script>");
        String conv = call("GET", "/support/widget?c=" + id, null, null)[1];
        // the conversation is embedded as JSON that cannot close its script element
        assertTrue(conv.contains("\\u003cscript\\u003ealert(1)\\u003c/script\\u003e"), conv);
        assertFalse(conv.contains("<script>alert(1)"));
        assertTrue(conv.contains("\"id\":\"" + id + "\""), conv);

        String[] w = call("GET", "/support/widget", null, null);
        assertEquals("frame-ancestors 'self'", w[2]);
    }

    @Test
    void widgetTextCanBeTranslated() throws Exception {
        start();
        desk.setGreeting("Hallo!");
        handler.setWidgetText("lang", "de").setWidgetText("placeholder", "Nachricht schreiben")
                .setWidgetText("replyTime", "</script><b>x</b>");
        String page = call("GET", "/support/widget", null, null)[1];
        assertTrue(page.contains("\"placeholder\":\"Nachricht schreiben\""), page);
        assertTrue(page.contains("\"greeting\":\"Hallo!\""), page);
        // a text is data in the embedded JSON and cannot end the script element
        assertFalse(page.contains("</script><b>"), page);
        handler.setWidgetText("placeholder", null);
        assertFalse(call("GET", "/support/widget", null, null)[1].contains("Nachricht"));
    }

    @Test
    void streamsPerConversationAreCapped() throws Exception {
        SupportHandler h = new SupportHandler(new SupportService(new InMemorySupportStore()), "/support");
        for (int i = 0; i < SupportHandler.MAX_STREAMS_PER_CONVERSATION; i++) {
            assertTrue(h.openStream("c1"), "slot " + i);
        }
        assertFalse(h.openStream("c1"), "one stream past the cap");
        assertTrue(h.openStream("c2"), "another conversation has its own slots");
        h.closeStream("c1");
        assertTrue(h.openStream("c1"), "a closed stream frees its slot");
        h.closeStream("unknown");
    }

    @Test
    void agentsWithoutAdminAnswerButCannotChangeTheDesk() throws Exception {
        start();
        String plain = "plain-agent-token-0123456789";
        handler.addAgent(plain, "Sam", false);
        Map me = Json.parseObject(call("GET", "/support/agent/me", null, plain)[1]);
        assertEquals("Sam", me.get("name"));
        assertEquals(Boolean.FALSE, me.get("admin"));
        assertEquals(Boolean.TRUE, Json.parseObject(call("GET", "/support/agent/me", null, TOKEN)[1])
                .get("admin"));
        assertEquals("403", call("POST", "/support/agent/campaigns", "{\"text\":\"x\"}", plain)[0]);
        assertEquals("403", call("POST", "/support/agent/settings", "{\"quiet\":true}", plain)[0]);
        assertEquals("200", call("GET", "/support/agent/conversations", null, plain)[0]);
        // saved replies are the team's: one agent saves, another reads
        assertEquals("403", call("POST", "/support/agent/replies", "{\"replies\":[]}", plain)[0]);
        assertEquals("200", call("POST", "/support/agent/replies",
                "{\"replies\":[\"thanks Thanks!\",\"  \",\"restart Try restarting.\"]}", TOKEN)[0]);
        assertEquals("200", call("POST", "/support/agent/replies", "{\"add\":\"hi Hello!\"}", plain)[0]);
        assertEquals("200", call("POST", "/support/agent/replies", "{\"add\":\"thanks Cheers!\"}", plain)[0]);
        assertEquals("200", call("POST", "/support/agent/replies", "{\"remove\":\"restart\"}", plain)[0]);
        assertEquals("400", call("POST", "/support/agent/replies", "{\"add\":\"nospace\"}", plain)[0]);
        List replies = (List) Json.parseObject(call("GET", "/support/agent/replies", null, TOKEN)[1])
                .get("replies");
        assertEquals("[thanks Cheers!, hi Hello!]", replies.toString());
        handler.removeAgent(plain);
        assertEquals("401", call("GET", "/support/agent/me", null, plain)[0]);
    }

    @Test
    void listenersHearTheConversationsLife() throws Exception {
        start();
        final List<String> heard = new java.util.ArrayList<String>();
        desk.addListener((e, c, detail) -> heard.add(e + ":" + detail));
        desk.addListener((e, c, detail) -> {
            throw new IllegalStateException("a broken listener changes nothing");
        });
        SupportConversation c = desk.start("v", "Ada", null, "web");
        desk.handoff(c, "asked for a person");
        desk.assign(c, "Dana", "Dana");
        desk.close(c, false);
        desk.rate(c, 5, null);
        desk.reopen(c, "Dana");
        assertEquals("[STARTED:web, HANDED_OFF:asked for a person, ASSIGNED:Dana, CLOSED:null,"
                + " RATED:5, REOPENED:null]", heard.toString());
    }

    @Test
    void aSignedInStreamOpensWithASingleUseTicketNeverTheToken() throws Exception {
        start();
        handler.setIdentity(new SupportIdentity() {
            @Override
            public SupportUser resolve(HttpServer.Request request) {
                String u = request.getHeader("X-Test-User");
                return u == null ? null : new SupportUser(u, "Ada", u + "@example.com");
            }
        });
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null,
                "X-Test-User", "ada")[1]).get("id");
        String other = (String) Json.parseObject(call("POST", "/support/api/conversations", "{}", null,
                "X-Test-User", "ada")[1]).get("id");
        String token = (String) Json.parseObject(call("GET", "/support/api/token", null, null,
                "X-Test-User", "ada")[1]).get("token");
        String path = "/support/api/conversations/" + id;
        assertEquals("401", call("POST", path + "/ticket", "{}", null)[0]);
        String ticket = (String) Json.parseObject(call("POST", path + "/ticket", "{}", token)[1]).get("ticket");
        assertTrue(ticket != null && ticket.length() >= 32, ticket);
        assertEquals("401", call("GET", "/support/api/conversations/" + other + "/events?after=0&ticket="
                + ticket, null, null)[0]);
        // the wrong conversation spent it
        assertEquals("401", call("GET", path + "/events?after=0&ticket=" + ticket, null, null)[0]);
        ticket = (String) Json.parseObject(call("POST", path + "/ticket", "{}", token)[1]).get("ticket");
        assertEquals("200", call("GET", path + "/events?after=0&ticket=" + ticket, null, null)[0]);
        assertEquals("401", call("GET", path + "/events?after=0&ticket=" + ticket, null, null)[0]);
        assertEquals("401", call("GET", path + "/events?after=0", null, null)[0]);
        handler.setTicketMillis(-1);
        ticket = (String) Json.parseObject(call("POST", path + "/ticket", "{}", token)[1]).get("ticket");
        assertEquals("401", call("GET", path + "/events?after=0&ticket=" + ticket, null, null)[0]);
    }

    @Test
    void webDraftsReachAgentsOnlyWhenShared() throws Exception {
        start();
        String id = (String) Json.parseObject(call("POST", "/support/api/conversations",
                "{\"channel\":\"web\"}", null)[1]).get("id");
        SupportConversation c = desk.get(id);
        String path = "/support/api/conversations/" + id + "/typing";
        assertEquals("200", call("POST", path, "{\"draft\":\"my password is\"}", null)[0]);
        assertEquals(SupportHandler.DRAFT_HIDDEN, desk.visitorDraft(c));
        call("POST", path, "{\"typing\":false}", null);
        assertEquals(null, desk.visitorDraft(c));
        call("POST", path, "{\"typing\":true}", null);
        assertEquals(SupportHandler.DRAFT_HIDDEN, desk.visitorDraft(c));
        handler.setShareDrafts(true);
        call("POST", path, "{\"draft\":\"hello there\"}", null);
        assertEquals("hello there", desk.visitorDraft(c));
        assertTrue(call("GET", "/support/widget", null, null)[1].contains("\"shareDrafts\":true"));
        handler.setShareDrafts(false);
        String page = call("GET", "/support/widget", null, null)[1];
        assertTrue(page.contains("\"shareDrafts\":false"), "share flag in cfg");
        assertTrue(page.contains("\"maxFile\":" + SupportService.MAX_FILE_BYTES), "file limit in cfg");
    }

    @Test
    void widgetTextIsChosenByLanguageAndEveryKeyIsKnown() throws Exception {
        start();
        handler.setWidgetText("send", "Send it");
        handler.setWidgetText("de", "send", "Senden");
        handler.setWidgetText("de", "label", "Schreiben Sie uns");
        handler.setWidgetText("pt-BR", "send", "Enviar");
        assertTrue(call("GET", "/support/widget?lang=de-AT", null, null)[1].contains("\"send\":\"Senden\""));
        String de = call("GET", "/support/widget", null, null, "Accept-Language", "fr-FR, de;q=0.8")[1];
        assertTrue(de.contains("\"send\":\"Senden\"") && de.contains("\"lang\":\"de\""), "Accept-Language");
        assertTrue(call("GET", "/support/widget?lang=pt-br", null, null)[1].contains("\"send\":\"Enviar\""));
        String en = call("GET", "/support/widget", null, null)[1];
        assertTrue(en.contains("\"send\":\"Send it\"") && !en.contains("Senden"), "default");
        assertTrue(call("GET", "/support/widget/signed-in?lang=de", null, null)[1].contains("Senden"));
        String loader = call("GET", "/support/widget.js", null, null)[1];
        assertTrue(loader.contains("\"de\":{\"label\":\"Schreiben Sie uns\"}"), "loader texts");
        String all = en + loader + call("GET", "/support/widget/signed-in", null, null)[1];
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b[TL]\\('([A-Za-z]+)'").matcher(all);
        int n = 0;
        while (m.find()) {
            assertTrue(SupportHandler.WIDGET_TEXT_KEYS.contains(m.group(1)), "undocumented key " + m.group(1));
            n++;
        }
        assertTrue(n > 50, "found " + n);
        assertEquals("de", SupportHandler.matchLocale(java.util.Arrays.asList("DE_ch"),
                new java.util.HashSet<String>(java.util.Arrays.asList("de"))));
    }
}
