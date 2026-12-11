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
package com.codename1.backend.support;

import com.codename1.backend.HttpServer;
import com.codename1.backend.HttpSession;
import com.codename1.backend.Json;
import com.codename1.backend.Sse;
import com.codename1.backend.security.ratelimit.InMemoryRateLimiter;
import com.codename1.backend.security.ratelimit.RateLimiter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Serves a [SupportService] over HTTP: the JSON API the app's `SupportChat`
/// and the agents' `SupportInbox` use, live updates as server-sent events, the
/// embeddable web widget and a web inbox for agents.
///
/// ```java
/// SupportHandler support = new SupportHandler(desk, "/support")
///         .addAgent(System.getenv("SUPPORT_AGENT_TOKEN"), "Dana");
/// Backend.builder().handler(support)...
/// ```
///
/// Add the widget to any page with one tag:
///
/// ```html
/// <script src="https://api.example.com/support/widget.js" async></script>
/// ```
///
/// Routes, under the prefix:
///
/// | Route | Who | What |
/// |---|---|---|
/// | `POST api/conversations` | visitor | start; answers the conversation id |
/// | `GET api/conversations/{id}?after=N` | visitor | state and new messages |
/// | `POST api/conversations/{id}/messages` | visitor | `{"text"}` |
/// | `POST api/conversations/{id}/email` | visitor | `{"email"}` |
/// | `POST api/conversations/{id}/push` | visitor | `{"deviceKey"}` |
/// | `POST api/conversations/{id}/human` | visitor | ask for a person |
/// | `POST api/conversations/{id}/transcript` | visitor | email the transcript |
/// | `GET api/conversations/{id}/events` | visitor | live messages (SSE) |
/// | `GET agent/conversations?status=` | agent | the inbox |
/// | `GET agent/conversations/{id}?after=N` | agent | messages and notes |
/// | `POST agent/conversations/{id}/messages` | agent | `{"text","internal"}` |
/// | `POST agent/conversations/{id}/{read,close,assistant,assign}` | agent | actions |
/// | `POST agent/devices` | agent | `{"deviceKey"}` for push |
/// | `POST agent/knowledge` | agent | `{"id","title","text","url"}` into the knowledge base |
/// | `GET agent/events?after=N` | agent | live messages of every conversation (SSE) |
/// | `GET widget.js`, `GET widget` | web | the widget |
/// | `GET admin` | web | the agents' web inbox |
///
/// A visitor proves which conversation is theirs by its id, which is 128
/// random bits. Agents authenticate with a bearer token from [#addAgent], or
/// in the web inbox by entering it once per session.
public class SupportHandler implements HttpServer.Handler {
    private final SupportService service;
    private final String prefix;
    private final Map<String, String> agents = new HashMap<String, String>();
    private final SupportWebPages pages;
    private long streamMillis = 5 * 60000L;
    private long pollMillis = 400;
    private RateLimiter startLimit = new InMemoryRateLimiter(20, 3600);
    private RateLimiter postLimit = new InMemoryRateLimiter(30, 60);
    private String frameAncestors = "*";

    /// A handler.
    ///
    /// #### Parameters
    ///
    /// - `service`: the desk
    ///
    /// - `prefix`: where it is mounted, such as `/support`
    public SupportHandler(SupportService service, String prefix) {
        if (service == null) {
            throw new NullPointerException("service");
        }
        String p = prefix == null ? "" : prefix;
        while (p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        this.service = service;
        this.prefix = p;
        this.pages = new SupportWebPages(this);
    }

    /// Lets an agent in by token.
    ///
    /// #### Parameters
    ///
    /// - `token`: a long random secret; at least 24 characters
    ///
    /// - `name`: the name visitors see on the agent's replies
    public SupportHandler addAgent(String token, String name) {
        if (token == null || token.length() < 24) {
            throw new IllegalArgumentException("an agent token must be at least 24 characters");
        }
        synchronized (agents) {
            agents.put(token, name);
        }
        return this;
    }

    /// How long one event stream stays open before the client reconnects;
    /// five minutes by default.
    public SupportHandler setStreamMillis(long millis) {
        streamMillis = millis;
        return this;
    }

    /// How often an event stream checks for new messages; 400ms by default.
    public SupportHandler setPollMillis(long millis) {
        pollMillis = millis;
        return this;
    }

    /// Limits the public routes by client address: `starts` for new
    /// conversations (20 an hour by default) and `posts` for every other write
    /// (30 a minute). Each visitor message can cost a model call, so these are
    /// what keep an anonymous endpoint from running up the bill. Behind a
    /// proxy, configure the server's forwarded-address handling so the
    /// address is the client's.
    public SupportHandler setRateLimits(RateLimiter starts, RateLimiter posts) {
        if (starts == null || posts == null) {
            throw new NullPointerException("limiters");
        }
        startLimit = starts;
        postLimit = posts;
        return this;
    }

    /// The pages allowed to frame the web widget, as a CSP `frame-ancestors`
    /// source list: `*` by default, or for instance
    /// `https://www.acme.example`. The agents' inbox can never be framed.
    public SupportHandler setFrameAncestors(String sources) {
        frameAncestors = sources == null || sources.trim().length() == 0 ? "'none'" : sources.trim();
        return this;
    }

    long getStreamMillis() {
        return streamMillis;
    }

    long getPollMillis() {
        return pollMillis;
    }

    String getFrameAncestors() {
        return frameAncestors;
    }

    /// Takes a permit for a public write; null when allowed, else the 429.
    HttpServer.Response limited(HttpServer.Request request, boolean start) {
        RateLimiter l = start ? startLimit : postLimit;
        String key = request.getRemoteAddress();
        if (key == null) {
            key = "unknown";
        }
        if (l.tryAcquire(key)) {
            return null;
        }
        return HttpServer.Response.text(429, "Too many requests; try again shortly.")
                .header("Retry-After", String.valueOf(Math.max(1, l.retryAfterSeconds(key))));
    }

    /// The desk.
    public SupportService getService() {
        return service;
    }

    /// The mount prefix.
    public String getPrefix() {
        return prefix;
    }

    @Override
    public HttpServer.Response handle(HttpServer.Request request) throws Exception {
        String target = request.getTarget();
        int q = target.indexOf('?');
        String path = q >= 0 ? target.substring(0, q) : target;
        if (!path.startsWith(prefix + "/")) {
            return null;
        }
        String rest = path.substring(prefix.length() + 1);
        String method = request.getMethod();
        try {
            return route(request, method, rest);
        } catch (BadRequest e) {
            return request.respondJson(400, error(e.getMessage()));
        } catch (IllegalArgumentException e) {
            return request.respondJson(400, error(e.getMessage()));
        }
    }

    /// A request body that is not a JSON object.
    static final class BadRequest extends RuntimeException {
        BadRequest(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private HttpServer.Response route(HttpServer.Request request, String method, String rest)
            throws Exception {
        if (rest.startsWith("api/")) {
            return visitorApi(request, method, rest.substring(4));
        }
        if (rest.startsWith("agent/")) {
            String agent = agentFromBearer(request);
            if (agent == null) {
                return request.respondJson(401, error("agent token required"));
            }
            return agentApi(request, method, rest.substring(6), agent);
        }
        if ("widget.js".equals(rest) || "widget".equals(rest) || rest.startsWith("widget/")) {
            return pages.widget(request, method, rest);
        }
        if ("admin".equals(rest) || rest.startsWith("admin/")) {
            return pages.admin(request, method, rest);
        }
        return null;
    }

    // ------------------------------------------------------------------ visitor

    private HttpServer.Response visitorApi(HttpServer.Request request, String method, String rest)
            throws IOException {
        if ("POST".equals(method)) {
            HttpServer.Response no = limited(request, "conversations".equals(rest));
            if (no != null) {
                return no;
            }
        }
        if ("conversations".equals(rest) && "POST".equals(method)) {
            Map body = body(request);
            SupportConversation c = service.start(str(body, "visitorId"), str(body, "name"),
                    str(body, "email"), "web".equals(str(body, "channel")) ? "web" : "app");
            return request.respondJson(200, conversationJson(c, service.visitorMessages(c, 0), false));
        }
        if (!rest.startsWith("conversations/")) {
            return request.respondJson(404, error("not found"));
        }
        String[] parts = segments(rest.substring("conversations/".length()));
        SupportConversation c = service.get(parts[0]);
        if (c == null) {
            return request.respondJson(404, error("no such conversation"));
        }
        String action = parts.length > 1 ? parts[1] : "";
        if (action.length() == 0 && "GET".equals(method)) {
            return request.respondJson(200, conversationJson(c,
                    service.visitorMessages(c, after(request)), false));
        }
        if ("events".equals(action) && "GET".equals(method)) {
            return stream(request, c, false);
        }
        if (!"POST".equals(method)) {
            return request.respondJson(405, error("method not allowed"));
        }
        Map body = body(request);
        if ("messages".equals(action)) {
            String text = str(body, "text");
            if (text == null || text.trim().length() == 0) {
                return request.respondJson(400, error("text required"));
            }
            try {
                return request.respondJson(200, messageJson(service.visitorMessage(c, text), false));
            } catch (IllegalArgumentException full) {
                return request.respondJson(400, error(full.getMessage()));
            }
        }
        if ("email".equals(action)) {
            if (!service.setEmail(c, str(body, "email"))) {
                return request.respondJson(400, error("not an email address"));
            }
            return request.respondJson(200, ok());
        }
        if ("name".equals(action)) {
            service.setVisitorName(c, str(body, "name"));
            return request.respondJson(200, ok());
        }
        if ("push".equals(action)) {
            service.setPushTarget(c, str(body, "deviceKey"));
            return request.respondJson(200, ok());
        }
        if ("human".equals(action)) {
            service.handoff(c, "The visitor asked for a person.");
            return request.respondJson(200, ok());
        }
        if ("transcript".equals(action)) {
            // Only ever to the address on the conversation: taking one from the
            // body would let anyone start a conversation, type anything and
            // have the desk mail it to any address under its own sender.
            boolean sentOk = service.visitorTranscript(c);
            return request.respondJson(sentOk ? 200 : 400,
                    sentOk ? ok() : error("the transcript could not be emailed"));
        }
        return request.respondJson(404, error("not found"));
    }

    // ------------------------------------------------------------------ agent

    private HttpServer.Response agentApi(HttpServer.Request request, String method, String rest,
            String agent) throws IOException {
        if ("conversations".equals(rest) && "GET".equals(method)) {
            SupportConversation.Status status = status(request.queryParam("status"));
            List<Object> list = new ArrayList<Object>();
            for (SupportConversation c : service.inbox(status, 200)) {
                list.add(summaryJson(c));
            }
            Map<String, Object> out = new HashMap<String, Object>();
            out.put("conversations", list);
            out.put("agent", agent);
            return request.respondJson(200, out);
        }
        if ("events".equals(rest) && "GET".equals(method)) {
            return stream(request, null, true);
        }
        if ("devices".equals(rest) && "POST".equals(method)) {
            String key = str(body(request), "deviceKey");
            if (key != null && service.getNotifier() instanceof MailAndPushNotifier) {
                ((MailAndPushNotifier) service.getNotifier()).addAgentDevice(key);
            }
            return request.respondJson(200, ok());
        }
        if ("knowledge".equals(rest) && "POST".equals(method)) {
            Map body = body(request);
            SupportAi ai = service.getAssistant();
            if (ai == null || ai.getKnowledgeBase() == null) {
                return request.respondJson(409, error("no knowledge base configured"));
            }
            String id = str(body, "id");
            String text = str(body, "text");
            if (id == null || text == null) {
                return request.respondJson(400, error("id and text required"));
            }
            int n = ai.getKnowledgeBase().addDocument(id, str(body, "title"), text, str(body, "url"));
            Map<String, Object> out = ok();
            out.put("passages", Integer.valueOf(n));
            return request.respondJson(200, out);
        }
        if (!rest.startsWith("conversations/")) {
            return request.respondJson(404, error("not found"));
        }
        String[] parts = segments(rest.substring("conversations/".length()));
        SupportConversation c = service.get(parts[0]);
        if (c == null) {
            return request.respondJson(404, error("no such conversation"));
        }
        String action = parts.length > 1 ? parts[1] : "";
        if (action.length() == 0 && "GET".equals(method)) {
            return request.respondJson(200, conversationJson(c,
                    service.agentMessages(c, after(request)), true));
        }
        if (!"POST".equals(method)) {
            return request.respondJson(405, error("method not allowed"));
        }
        Map body = body(request);
        if ("messages".equals(action)) {
            String text = str(body, "text");
            if (text == null || text.trim().length() == 0) {
                return request.respondJson(400, error("text required"));
            }
            boolean internal = Boolean.TRUE.equals(body.get("internal"));
            return request.respondJson(200, messageJson(service.agentMessage(c, agent, text,
                    internal), true));
        }
        if ("read".equals(action)) {
            service.markReadByAgents(c);
        } else if ("close".equals(action)) {
            service.close(c, !Boolean.FALSE.equals(body.get("transcript")));
        } else if ("assistant".equals(action)) {
            service.returnToAssistant(c);
        } else if ("assign".equals(action)) {
            String to = str(body, "agent");
            service.assign(c, to == null ? agent : to);
        } else {
            return request.respondJson(404, error("not found"));
        }
        return request.respondJson(200, summaryJson(c));
    }

    // ------------------------------------------------------------------ streams

    HttpServer.Response stream(HttpServer.Request request, final SupportConversation c,
            final boolean agentView) {
        final long start = after(request);
        final long until = System.currentTimeMillis() + streamMillis;
        final long poll = pollMillis;
        return Sse.stream(request, new Sse.Producer() {
            @Override
            public void produce(Sse.Events events) throws IOException {
                long last = start;
                String resume = events.lastEventId();
                if (resume != null) {
                    try {
                        last = Long.parseLong(resume);
                    } catch (NumberFormatException e) {
                        // a malformed id restarts from the query's position
                    }
                }
                events.retry(2000);
                long idle = 0;
                while (System.currentTimeMillis() < until) {
                    List<SupportMessage> fresh;
                    if (c == null) {
                        fresh = service.getStore().messagesAfter(last, 100);
                    } else if (agentView) {
                        fresh = service.agentMessages(c, last);
                    } else {
                        fresh = service.visitorMessages(c, last);
                    }
                    for (SupportMessage m : fresh) {
                        events.event("message").id(String.valueOf(m.getId()))
                                .json(messageJson(m, agentView));
                        last = Math.max(last, m.getId());
                    }
                    if (c == null && !fresh.isEmpty()) {
                        // the inbox also needs to know a message moved a
                        // conversation up the list
                        events.event("inbox").data("changed");
                    }
                    if (fresh.isEmpty()) {
                        idle += poll;
                        if (idle >= 15000) {
                            events.ping();
                            idle = 0;
                        }
                    } else {
                        idle = 0;
                    }
                    // Thread.sleep, never Object.wait: the handler may run on a
                    // virtual thread, and wait() blocks its whole host.
                    try {
                        Thread.sleep(poll);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        });
    }

    // ------------------------------------------------------------------ helpers

    String agentFromBearer(HttpServer.Request request) {
        String auth = request.getHeader("Authorization");
        if (auth == null || !auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        return agentForToken(auth.substring(7).trim());
    }

    /// The agent a token names, compared in constant time; null for none.
    String agentForToken(String token) {
        if (token == null) {
            return null;
        }
        String found = null;
        synchronized (agents) {
            for (Map.Entry<String, String> e : agents.entrySet()) {
                if (constantTimeEquals(e.getKey(), token)) {
                    found = e.getValue();
                }
            }
        }
        return found;
    }

    String agentFromSession(HttpServer.Request request) {
        HttpSession s = request.getSession(false);
        if (s == null) {
            return null;
        }
        Object a = s.getAttribute("cn1.support.agent");
        return a instanceof String ? (String) a : null;
    }

    static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() == 0 || b.length() == 0) {
            return false;
        }
        int diff = a.length() ^ b.length();
        for (int i = 0; i < a.length(); i++) {
            diff |= a.charAt(i) ^ b.charAt(i % Math.max(1, b.length()));
        }
        return diff == 0;
    }

    static Map body(HttpServer.Request request) {
        String b = request.getBody();
        if (b == null || b.trim().length() == 0) {
            return new HashMap();
        }
        try {
            return Json.parseObject(b);
        } catch (IOException e) {
            throw new BadRequest("the body is not a JSON object", e);
        }
    }

    static String str(Map body, String key) {
        Object v = body.get(key);
        return v == null ? null : v.toString();
    }

    static long after(HttpServer.Request request) {
        String a = request.queryParam("after");
        if (a == null) {
            return 0;
        }
        try {
            return Math.max(0, Long.parseLong(a));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static SupportConversation.Status status(String s) {
        if (s == null || s.length() == 0 || "all".equals(s)) {
            return null;
        }
        if ("open".equalsIgnoreCase(s)) {
            return SupportConversation.Status.OPEN;
        }
        if ("pending".equalsIgnoreCase(s)) {
            return SupportConversation.Status.PENDING;
        }
        if ("closed".equalsIgnoreCase(s)) {
            return SupportConversation.Status.CLOSED;
        }
        return null;
    }

    static String[] segments(String s) {
        int slash = s.indexOf('/');
        if (slash < 0) {
            return new String[] {s};
        }
        return new String[] {s.substring(0, slash), s.substring(slash + 1)};
    }

    static Map<String, Object> ok() {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("ok", Boolean.TRUE);
        return m;
    }

    static Map<String, Object> error(String message) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("error", message);
        return m;
    }

    static String authorName(SupportMessage.Author a) {
        switch (a) {
            case VISITOR:
                return "visitor";
            case BOT:
                return "bot";
            case AGENT:
                return "agent";
            case NOTE:
                return "note";
            default:
                return "system";
        }
    }

    static Map<String, Object> messageJson(SupportMessage m, boolean agentView) {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("id", Long.valueOf(m.getId()));
        o.put("conversation", m.getConversationId());
        o.put("author", authorName(m.getAuthor()));
        o.put("name", m.getAuthorName());
        o.put("text", m.getText());
        o.put("time", Long.valueOf(m.getTimestamp()));
        if (agentView && m.getGuardNote() != null) {
            o.put("guard", m.getGuardNote());
        }
        return o;
    }

    static Map<String, Object> summaryJson(SupportConversation c) {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("id", c.getId());
        o.put("visitorId", c.getVisitorId());
        o.put("name", c.getVisitorName());
        o.put("email", c.getEmail());
        o.put("channel", c.getChannel());
        o.put("status", "OPEN".equals(c.getStatus().name()) ? "open"
                : "PENDING".equals(c.getStatus().name()) ? "pending" : "closed");
        o.put("human", Boolean.valueOf(c.isHumanMode()));
        o.put("assigned", c.getAssignedAgent());
        o.put("unread", Integer.valueOf(c.getUnreadForAgents()));
        o.put("updated", Long.valueOf(c.getUpdatedAt()));
        o.put("preview", c.getLastPreview());
        return o;
    }

    static Map<String, Object> conversationJson(SupportConversation c, List<SupportMessage> messages,
            boolean agentView) {
        Map<String, Object> o = summaryJson(c);
        if (!agentView) {
            o.remove("assigned");
            o.remove("unread");
        }
        o.put("needsEmail", Boolean.valueOf(c.getEmail() == null && c.isHumanMode()));
        List<Object> list = new ArrayList<Object>();
        for (SupportMessage m : messages) {
            list.add(messageJson(m, agentView));
        }
        o.put("messages", list);
        return o;
    }
}
