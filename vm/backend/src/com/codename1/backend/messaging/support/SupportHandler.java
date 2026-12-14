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

import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.Jwt;
import com.codename1.backend.Sse;
import com.codename1.backend.log.Logger;
import com.codename1.backend.security.ratelimit.InMemoryRateLimiter;
import com.codename1.backend.security.ratelimit.RateLimiter;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Serves a [SupportService] over HTTP: the JSON API the app's `SupportChat`
/// and the agents' `SupportInbox` use, live updates as server-sent events, the
/// embeddable web widget. Agents answer from `SupportInbox`, a Codename One
/// app, with a bearer token.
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
/// | `POST api/conversations/{id}/ticket` | visitor | a single-use, one-minute ticket that opens the events stream of a signed-in conversation (`events?ticket=`) |
/// | `GET agent/conversations?status=` | agent | the inbox |
/// | `GET agent/conversations/{id}?after=N` | agent | messages and notes |
/// | `POST agent/conversations/{id}/messages` | agent | `{"text","internal"}` |
/// | `POST agent/conversations/{id}/{read,close,assistant,assign}` | agent | actions |
/// | `POST agent/devices` | agent | `{"deviceKey"}` for push |
/// | `POST agent/knowledge` | agent | `{"id","title","text","url"}` into the knowledge base |
/// | `GET agent/events?after=N` | agent | live messages of every conversation (SSE) |
/// | `GET widget.js`, `GET widget` | web | the widget |
///
/// A visitor proves which conversation is theirs by its id, which is 128
/// random bits. Agents authenticate with a bearer token from [#addAgent]; they
/// work in the Codename One inbox, `com.codename1.messaging.support.SupportInbox`.
public class SupportHandler implements HttpServer.Handler {
    private final SupportService service;
    private final String prefix;
    private final Map<String, String> agents = new HashMap<String, String>();
    private final Set<String> adminTokens = new HashSet<String>();
    private final java.util.concurrent.atomic.AtomicReference<SupportAgents> agentResolver =
            new java.util.concurrent.atomic.AtomicReference<SupportAgents>();
    private final SupportWebPages pages;
    private long streamMillis = 5 * 60000L;
    /// Live streams per conversation, visitor and agent side together.
    static final int MAX_STREAMS_PER_CONVERSATION = 6;
    /// How far below the newest id the inbox feed looks again for messages
    /// whose transactions committed late.
    static final int FEED_OVERLAP = 50;
    private final Map<String, int[]> openStreams = new HashMap<String, int[]>();
    private long pollMillis = 400;
    private RateLimiter startLimit = new InMemoryRateLimiter(20, 3600);
    private RateLimiter postLimit = new InMemoryRateLimiter(30, 60);
    private String frameAncestors = "'self'";
    /// Widget texts by locale; the empty locale holds the defaults.
    private final Map<String, Map<String, String>> widgetText =
            new LinkedHashMap<String, Map<String, String>>();
    private boolean shareDrafts;
    /// Single-use event stream tickets.
    private final Map<String, Ticket> tickets = new LinkedHashMap<String, Ticket>();
    private long ticketMillis = 60000L;
    /// The most tickets outstanding at once; past it new ones are refused
    /// until old ones expire, so a flood cannot push out real visitors' tickets.
    static final int MAX_TICKETS = 10000;
    /// What agents see as the draft of a visitor whose drafts are not shared.
    static final String DRAFT_HIDDEN = "...";
    private static final Logger LOG = Logger.getLogger(SupportHandler.class);
    /// The texts the loader script (the bubble, its preview card and the
    /// title flash) uses; they ride on `widget.js` for every locale.
    static final String[] LOADER_TEXT_KEYS = {"label", "dismiss", "titleFlash", "unreadLabel"};
    /// Every key [#setWidgetText(String, String, String)] knows.
    static final Set<String> WIDGET_TEXT_KEYS = new HashSet<String>(Arrays.asList(
            "lang", "greeting", "replyTime", "personSoon", "helping", "typing", "aiInstant", "assistant",
            "chattingWithAi", "talkToPerson", "placeholder", "send", "attach", "emoji", "close",
            "notifyPrompt", "notify", "notNow", "emailAddress", "mailChip", "badEmail", "signIn",
            "signInPrompt", "notSecure", "transcript", "transcriptSent", "transcriptRecent", "seen", "today",
            "yesterday", "open", "newMessage", "sentFile", "tooLarge", "tooFast", "error", "offline",
            "away", "awayBack", "edit", "edited", "editing", "cancel", "delete", "deleteConfirm", "deleted",
            "rateAsk", "ratePlaceholder", "rateSend", "rateStar", "rated", "newFrom",
            "label", "dismiss", "titleFlash", "unreadLabel",
            "signingIn", "signedIn", "notSignedIn", "signInFailed"));
    private SupportIdentity identity;
    private String loginUrl;
    private byte[] tokenSecret;
    /// How long a widget sign-in lasts.
    static final long TOKEN_SECONDS = 7 * 24 * 3600L;
    /// What marks the handler's own widget tokens apart from your app's.
    static final String TOKEN_PREFIX = "cn1s.";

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
        return addAgent(token, name, true);
    }

    /// Lets an agent in by token, as an administrator or not.
    ///
    /// #### Parameters
    ///
    /// - `token`: a long random secret; at least 24 characters
    ///
    /// - `name`: the name visitors see on the agent's replies
    ///
    /// - `admin`: whether the agent may change the desk's settings, send
    ///   campaigns and feed the knowledge base
    public SupportHandler addAgent(String token, String name, boolean admin) {
        if (token == null || token.length() < 24) {
            throw new IllegalArgumentException("an agent token must be at least 24 characters");
        }
        synchronized (agents) {
            agents.put(token, name);
            if (admin) {
                adminTokens.add(token);
            } else {
                adminTokens.remove(token);
            }
        }
        return this;
    }

    /// Removes a token added with [#addAgent], at run time.
    public SupportHandler removeAgent(String token) {
        synchronized (agents) {
            agents.remove(token);
            adminTokens.remove(token);
        }
        return this;
    }

    /// Lets your own signed-in users into the inbox by role; see
    /// [SupportAgents#securityContext]. Tokens from [#addAgent] still work.
    public SupportHandler setAgents(SupportAgents resolver) {
        agentResolver.set(resolver);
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
    /// source list, for instance `https://www.acme.example`. The default is
    /// `'self'`: the widget hands each reply to the page that frames it, so
    /// only the sites you list may frame it.
    public SupportHandler setFrameAncestors(String sources) {
        frameAncestors = sources == null || sources.trim().length() == 0 ? "'none'" : sources.trim();
        return this;
    }

    /// Replaces one text of the web widget, in every language that does not
    /// set its own; a null or empty text restores the English default. Same
    /// as `setWidgetText(null, key, text)`.
    public SupportHandler setWidgetText(String key, String text) {
        return setWidgetText(null, key, text);
    }

    /// Replaces one text of the web widget for one language, to translate it
    /// or reword it; a null or empty text restores the default. `locale` is
    /// a language tag such as `de` or `pt-BR`, or null for the default every
    /// language falls back to. Each visitor gets the locale named by the
    /// tag's `data-lang`, else the browser's language (`navigator.language`,
    /// then `Accept-Language`): first the exact tag, then its language
    /// alone (`pt-BR` falls back to `pt`), then the default. A locale's
    /// `lang` defaults to the locale itself. `{name}`, `{email}`, `{n}`,
    /// `{when}` and `{size}` in a text are filled in where the default has
    /// them. An unknown key is kept but logged as a warning: it is most
    /// likely a typo, and the widget never reads it.
    ///
    /// | Key | Default |
    /// |---|---|
    /// | `lang` | the page's language tag, such as `de`, which also picks how dates are written |
    /// | `greeting` | the service's greeting, shown before the first message |
    /// | `label` | Chat with us (the bubble and the frame's title; the tag's `data-label` wins) |
    /// | `unreadLabel` | {n} unread (added to the bubble's label while replies are unread) |
    /// | `titleFlash` | ({n}) New message (the page title flash) |
    /// | `dismiss` | Dismiss (the preview card's close button) |
    /// | `replyTime` | We usually reply in a few minutes |
    /// | `personSoon` | A person will reply soon |
    /// | `away`, `awayBack` | The team is away. We'll reply by email., Away - back {when} |
    /// | `helping` | {name} is helping you |
    /// | `typing` | {name} is typing... |
    /// | `aiInstant` | {name} - answers instantly |
    /// | `assistant` | AI assistant |
    /// | `chattingWithAi` | Chatting with our AI assistant. |
    /// | `talkToPerson` | Talk to a person |
    /// | `placeholder` | Write a message... |
    /// | `send`, `attach`, `emoji`, `close` | Send, Attach a file, Emoji, Close chat |
    /// | `newFrom` | New message from {name}: (read to screen readers before a reply) |
    /// | `notifyPrompt` | Get notified by email when we reply, even after you leave. |
    /// | `notify`, `notNow`, `emailAddress`, `mailChip` | Notify me, Not now, Email address, Get replies by email |
    /// | `badEmail` | That does not look like an email address. |
    /// | `signIn`, `signInPrompt` | Sign in, Sign in so we know it's you, or get notified by email when we reply. |
    /// | `notSecure` | You're not signed in, so we can't confirm who you are. Don't share passwords or payment details here. |
    /// | `signingIn`, `signedIn`, `notSignedIn`, `signInFailed` | the sign-in window's messages |
    /// | `transcript` | Email me this conversation |
    /// | `transcriptSent`, `transcriptRecent` | Transcript sent to {email}, The transcript was sent recently. |
    /// | `edit`, `edited`, `editing`, `cancel` | Edit, (edited), Editing your message, Cancel |
    /// | `delete`, `deleteConfirm`, `deleted` | Delete, Delete this message?, This message was deleted. |
    /// | `rateAsk`, `ratePlaceholder`, `rateSend`, `rateStar`, `rated` | How did we do?, Anything to add? (optional), Send rating, {n} of 5, Thanks for rating us {n} of 5. |
    /// | `seen`, `today`, `yesterday`, `open` | Seen, Today, Yesterday, Open |
    /// | `newMessage`, `sentFile` | New message, Sent a file |
    /// | `tooLarge` | That file is larger than {size}. |
    /// | `offline` | Can't connect. Trying again... |
    /// | `tooFast`, `error` | the rate limit and generic error messages |
    public SupportHandler setWidgetText(String locale, String key, String text) {
        if (key == null) {
            return this;
        }
        if (!WIDGET_TEXT_KEYS.contains(key)) {
            LOG.warn("Unknown support widget text key: " + key);
        }
        String loc = locale == null ? "" : asciiLower(locale.trim());
        synchronized (widgetText) {
            Map<String, String> m = widgetText.get(loc);
            if (text == null || text.length() == 0) {
                if (m != null) {
                    m.remove(key);
                }
            } else {
                if (m == null) {
                    m = new LinkedHashMap<String, String>();
                    widgetText.put(loc, m);
                }
                m.put(key, text);
            }
        }
        return this;
    }

    /// The default widget texts.
    Map<String, String> getWidgetText() {
        return widgetText(null);
    }

    /// The widget texts for a request: its `lang` parameter, else its
    /// `Accept-Language`, else the defaults.
    Map<String, String> widgetText(HttpServer.Request request) {
        List<String> wanted = new ArrayList<String>();
        if (request != null) {
            String q = request.queryParam("lang");
            if (q != null) {
                wanted.add(q);
            }
            String al = request.getHeader("Accept-Language");
            if (al != null) {
                // no String.split on the device class library (vm/JavaAPI)
                int start = 0;
                while (start <= al.length()) {
                    int comma = al.indexOf(',', start);
                    int end = comma < 0 ? al.length() : comma;
                    String part = al.substring(start, end);
                    int semi = part.indexOf(';');
                    wanted.add(semi >= 0 ? part.substring(0, semi) : part);
                    start = end + 1;
                }
            }
        }
        synchronized (widgetText) {
            Map<String, String> out = new LinkedHashMap<String, String>();
            Map<String, String> d = widgetText.get("");
            if (d != null) {
                out.putAll(d);
            }
            String loc = matchLocale(wanted, widgetText.keySet());
            if (loc != null) {
                out.put("lang", loc);
                out.putAll(widgetText.get(loc));
            }
            return out;
        }
    }

    /// The first of `wanted` with texts: the exact tag, else its language.
    static String matchLocale(List<String> wanted, Set<String> have) {
        for (String w : wanted) {
            String t = asciiLower(w.trim().replace('_', '-'));
            if (t.length() == 0 || "*".equals(t)) {
                continue;
            }
            if (have.contains(t)) {
                return t;
            }
            int dash = t.indexOf('-');
            if (dash > 0 && have.contains(t.substring(0, dash))) {
                return t.substring(0, dash);
            }
        }
        return null;
    }

    /// The loader's texts of every locale, for the loader to pick from on
    /// the visitor's side: `widget.js` is cached and shared, so it cannot be
    /// chosen by the request.
    Map<String, Object> loaderText() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        synchronized (widgetText) {
            for (Map.Entry<String, Map<String, String>> e : widgetText.entrySet()) {
                Map<String, String> m = new LinkedHashMap<String, String>();
                for (String k : LOADER_TEXT_KEYS) {
                    String v = e.getValue().get(k);
                    if (v != null) {
                        m.put(k, v);
                    }
                }
                if (!m.isEmpty()) {
                    out.put(e.getKey(), m);
                }
            }
        }
        return out;
    }

    /// ASCII lower case; locale tags are ASCII, and `toLowerCase` folds by
    /// the server's locale.
    static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    /// Whether agents see what web visitors type before they send it; off by
    /// default. Off, the widget still says that the visitor is typing, and
    /// the server replaces any draft text a web visitor sends with `...`.
    /// The tag's `data-share-draft="false"` can turn it off for one site;
    /// it can never turn it on where this is off.
    public SupportHandler setShareDrafts(boolean share) {
        shareDrafts = share;
        return this;
    }

    boolean isShareDrafts() {
        return shareDrafts;
    }

    /// How long an event stream ticket stays valid; one minute by default.
    SupportHandler setTicketMillis(long millis) {
        ticketMillis = millis;
        return this;
    }

    /// A single-use ticket that opens one event stream of `c` as `user`.
    String issueTicket(SupportConversation c, SupportUser user) {
        byte[] r = new byte[18];
        RANDOM.nextBytes(r);
        StringBuilder b = new StringBuilder(36);
        for (byte x : r) {
            b.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        String t = b.toString();
        long now = System.currentTimeMillis();
        synchronized (tickets) {
            // insertion order is expiry order, so the expired ones lead
            Iterator<Ticket> it = tickets.values().iterator();
            while (it.hasNext() && it.next().expires < now) {
                it.remove();
            }
            if (tickets.size() >= MAX_TICKETS) {
                return null;
            }
            tickets.put(t, new Ticket(c.getId(), user, now + ticketMillis));
        }
        return t;
    }

    /// The user a ticket was issued to, once; null when it is unknown,
    /// spent, expired or for another conversation.
    SupportUser redeemTicket(String ticket, String conversationId) {
        if (ticket == null) {
            return null;
        }
        Ticket v;
        synchronized (tickets) {
            v = tickets.remove(ticket);
        }
        if (v == null || !conversationId.equals(v.conversation) || v.expires < System.currentTimeMillis()) {
            return null;
        }
        return v.user;
    }

    /// What one stream ticket opens, for whom and until when.
    private static final class Ticket {
        final String conversation;
        final SupportUser user;
        final long expires;

        Ticket(String conversation, SupportUser user, long expires) {
            this.conversation = conversation;
            this.user = user;
            this.expires = expires;
        }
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

    /// Tells the handler who is signed in, so signed-in visitors chat as
    /// their account. Without one every visitor is anonymous.
    ///
    /// #### Parameters
    ///
    /// - `identity`: reads the account from a request, such as
    ///   `SupportIdentity.securityContext()`
    public SupportHandler setIdentity(SupportIdentity identity) {
        this.identity = identity;
        return this;
    }

    /// Where the web widget sends a visitor to sign in, on your own site.
    /// The page opens in a popup; once the visitor is signed in it must
    /// redirect to the address in its `return` parameter, which the handler
    /// serves. `{return}` in the URL is replaced with that address instead
    /// of appending the parameter.
    public SupportHandler setLoginUrl(String url) {
        this.loginUrl = url;
        return this;
    }

    /// The login page for the widget, or null.
    String getLoginUrl() {
        return loginUrl;
    }

    /// The key that signs the widget's sign-in tokens. By default a random
    /// one is made at start, so a restart signs widget visitors out; give
    /// every server behind one address the same key of at least 32 bytes.
    public synchronized SupportHandler setTokenSecret(byte[] secret) {
        if (secret == null || secret.length < 32) {
            throw new IllegalArgumentException("the token secret must be at least 32 bytes");
        }
        this.tokenSecret = secret.clone();
        return this;
    }

    /// The address this handler is reached at from outside, as
    /// `https://acme.example/support`; campaign mail is sent only once it is
    /// set, since every mail needs an unsubscribe link. The links are signed
    /// with the [#setTokenSecret(byte[])] key, so they outlive a restart only
    /// when that key is set.
    public SupportHandler setPublicUrl(final String url) {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            throw new IllegalArgumentException("the public address must be an http(s) URL");
        }
        final String base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        service.setUnsubscribeLinks(new SupportService.UnsubscribeLinks() {
            @Override
            public String link(String email) {
                Map<String, Object> claims = new HashMap<String, Object>();
                claims.put("use", "unsubscribe");
                claims.put("email", email);
                try {
                    return base + "/api/unsubscribe?t=" + Jwt.issue(claims, secret(), 5L * 365 * 86400);
                } catch (IOException e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
            }
        });
        return this;
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private synchronized byte[] secret() {
        if (tokenSecret == null) {
            tokenSecret = new byte[32];
            RANDOM.nextBytes(tokenSecret);
        }
        return tokenSecret;
    }

    /// The signed-in visitor behind a request: the widget's own token, in
    /// the `Authorization` header or, where a browser can't send headers
    /// (live updates, images), the `auth` parameter; otherwise whatever
    /// the identity says.
    SupportUser user(HttpServer.Request request) {
        String t = Jwt.bearer(request.getHeader("Authorization"));
        if (t == null) {
            // Kept for callers that cannot send a header. The web widget
            // itself never puts its token in a URL: its live stream opens
            // with a single-use ticket (see issueTicket) and it fetches a
            // signed-in conversation's files with the header. Keep access
            // logs off these routes all the same.
            t = request.queryParam("auth");
        }
        if (t != null && t.startsWith(TOKEN_PREFIX)) {
            try {
                Map c = Jwt.verify(t.substring(TOKEN_PREFIX.length()), secret());
                Object sub = c.get("sub");
                if (sub instanceof String) {
                    return new SupportUser((String) sub, str(c, "name"), str(c, "email"));
                }
            } catch (IOException bad) {
                return null;
            }
            return null;
        }
        return identity == null ? null : identity.resolve(request);
    }

    /// A widget token for a signed-in visitor.
    String token(SupportUser u) throws IOException {
        Map<String, Object> claims = new HashMap<String, Object>();
        claims.put("sub", u.getId());
        if (u.getName() != null) {
            claims.put("name", u.getName());
        }
        if (u.getEmail() != null) {
            claims.put("email", u.getEmail());
        }
        return TOKEN_PREFIX + Jwt.issue(claims, secret(), TOKEN_SECONDS);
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
            SupportAgent agent = agent(request);
            if (agent == null) {
                return request.respondJson(401, error("agent sign-in required"));
            }
            String a = rest.substring(6);
            if ("me".equals(a) && "GET".equals(method)) {
                Map<String, Object> me = new LinkedHashMap<String, Object>();
                me.put("name", agent.getName());
                me.put("admin", Boolean.valueOf(agent.isAdmin()));
                return request.respondJson(200, me);
            }
            // changing the desk itself is for administrators; every agent
            // answers conversations
            boolean deskChange = "POST".equals(method) && ("settings".equals(a)
                    || "campaigns".equals(a) || "knowledge".equals(a));
            if (deskChange && !agent.isAdmin()) {
                return request.respondJson(403, error("only an administrator can do that"));
            }
            if ("replies".equals(a)) {
                // the team's saved replies, shared across agents and devices
                if ("POST".equals(method)) {
                    // one reply at a time, so agents saving at once each keep
                    // theirs; replacing the whole list is an administrator's
                    Map b = body(request);
                    Object list = b.get("replies");
                    if (b.get("add") instanceof String) {
                        service.addSavedReply((String) b.get("add"));
                    } else if (b.get("remove") instanceof String) {
                        service.removeSavedReply((String) b.get("remove"));
                    } else if (list instanceof List) {
                        if (!agent.isAdmin()) {
                            return request.respondJson(403, error("only an administrator can do that"));
                        }
                        List<String> replies = new ArrayList<String>();
                        for (Object x : (List) list) {
                            if (x instanceof String) {
                                replies.add((String) x);
                            }
                        }
                        service.setSavedReplies(replies);
                    } else {
                        return request.respondJson(400, error("add, remove or replies expected"));
                    }
                }
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("replies", service.getSavedReplies());
                return request.respondJson(200, out);
            }
            return agentApi(request, method, a, agent.getName());
        }
        if ("widget.js".equals(rest) || "widget".equals(rest) || rest.startsWith("widget/")) {
            return pages.widget(request, method, rest);
        }
        return null;
    }

    // ------------------------------------------------------------------ visitor

    private HttpServer.Response visitorApi(HttpServer.Request request, String method, String rest)
            throws IOException {
        if ("POST".equals(method) && !rest.endsWith("/typing")) {
            HttpServer.Response no = limited(request, "conversations".equals(rest));
            if (no != null) {
                return no;
            }
        }
        if ("unsubscribe".equals(rest)) {
            // GET from the mail's link, POST from a mail client's one-click
            // List-Unsubscribe; either way the signed token names the address.
            String t = request.queryParam("t");
            String email = null;
            if (t != null) {
                try {
                    Map claims = Jwt.verify(t, secret());
                    if ("unsubscribe".equals(claims.get("use"))) {
                        email = str(claims, "email");
                    }
                } catch (IOException bad) {
                    email = null;
                }
            }
            if (email == null) {
                return new HttpServer.Response(400, "text/html; charset=utf-8",
                        "<!doctype html><p>This unsubscribe link is not valid.</p>".getBytes("UTF-8"));
            }
            if (!"POST".equals(method)) {
                // Mail scanners and link previews open every link in a
                // message; only the button (or a mail client's RFC 8058
                // one-click POST) unsubscribes.
                return new HttpServer.Response(200, "text/html; charset=utf-8",
                        ("<!doctype html><meta name=\"viewport\" content=\"width=device-width\">"
                                + "<form method=\"post\" style=\"font:16px system-ui;margin:40px;text-align:center\">"
                                + "<p>Stop mail like this from " + SupportWebPages.esc(service.getTeamName())
                                + "?</p><button type=\"submit\" style=\"font:inherit;padding:8px 18px\">"
                                + "Unsubscribe</button></form>").getBytes("UTF-8"))
                        .header("Cache-Control", "no-store");
            }
            service.unsubscribe(email);
            return new HttpServer.Response(200, "text/html; charset=utf-8",
                    ("<!doctype html><meta name=\"viewport\" content=\"width=device-width\"><p style=\""
                            + "font:16px system-ui;margin:40px;text-align:center\">You won't get more mail like"
                            + " this from " + SupportWebPages.esc(service.getTeamName()) + ".</p>")
                            .getBytes("UTF-8"));
        }
        if ("proactive".equals(rest) && "GET".equals(method)) {
            Map<String, Object> out = ok();
            out.put("rules", service.proactiveJson());
            return request.respondJson(200, out);
        }
        if ("token".equals(rest) && "GET".equals(method)) {
            // Asked from the sign-in popup, a top-level page on this origin
            // where the site's own session reaches the identity.
            SupportUser u = identity == null ? null : identity.resolve(request);
            if (u == null) {
                return request.respondJson(401, error("not signed in"));
            }
            Map<String, Object> out = ok();
            out.put("token", token(u));
            out.put("name", u.getName());
            return request.respondJson(200, out);
        }
        if ("conversations".equals(rest) && "POST".equals(method)) {
            Map body = body(request);
            SupportConversation c = service.start(str(body, "visitorId"), str(body, "name"),
                    str(body, "email"), "web".equals(str(body, "channel")) ? "web" : "app",
                    context(body.get("context")), user(request));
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
        SupportUser user = c.getAccount() == null && !"account".equals(action) ? null
                : user(request);
        if (user == null && "events".equals(action) && c.getAccount() != null) {
            // EventSource cannot send a header, and a token in its URL would
            // land in logs and history: the widget trades its token for a
            // one-minute, single-use ticket bound to this conversation.
            user = redeemTicket(request.queryParam("ticket"), c.getId());
        }
        if (c.getAccount() != null && (user == null || !c.getAccount().equals(user.getId()))) {
            // Knowing a signed-in visitor's conversation id is not enough:
            // the request must come from the same account.
            return request.respondJson(user == null ? 401 : 403, error("sign in to open this conversation"));
        }
        // Binding an anonymous conversation needs only its id, as reading it
        // does: the random id is the anonymous visitor's whole credential, so
        // whoever holds it can already read it, and binding adds no access.
        // Keep the id out of URLs that leave the frame (it travels after '#').
        if ("account".equals(action) && "POST".equals(method)) {
            if (user == null) {
                return request.respondJson(401, error("not signed in"));
            }
            return service.signIn(c, user) ? request.respondJson(200, ok())
                    : request.respondJson(403, error("this conversation belongs to another account"));
        }
        if (action.length() == 0 && "GET".equals(method)) {
            return request.respondJson(200, revised(request, c, conversationJson(c,
                    service.visitorMessages(c, after(request)), false), false));
        }
        if ("events".equals(action) && "GET".equals(method)) {
            return stream(request, c, false);
        }
        if (action.startsWith("files/") && "GET".equals(method)) {
            return file(request, service.file(c, action.substring(6)));
        }
        if (!"POST".equals(method)) {
            return request.respondJson(405, error("method not allowed"));
        }
        if ("ticket".equals(action)) {
            // only a signed-in visitor's stream needs one; an anonymous
            // stream opens with the conversation id alone
            if (user == null) {
                return request.respondJson(401, error("not signed in"));
            }
            String t = issueTicket(c, user);
            if (t == null) {
                return request.respondJson(503, error("try again shortly"));
            }
            Map<String, Object> out = ok();
            out.put("ticket", t);
            return request.respondJson(200, out);
        }
        if ("files".equals(action)) {
            return request.respondJson(200, messageJson(service.attach(c,
                    SupportMessage.Author.VISITOR, null, request.getHeader("X-File-Name"),
                    request.getBodyBytes()), false));
        }
        Map body = body(request);
        if ("typing".equals(action)) {
            String draft = str(body, "draft");
            if (!shareDrafts && "web".equals(c.getChannel())) {
                // Agents learn that the visitor is typing, never what.
                boolean typing = Boolean.TRUE.equals(body.get("typing"))
                        || draft != null && draft.trim().length() > 0;
                draft = typing ? DRAFT_HIDDEN : "";
            }
            service.visitorTyping(c, draft);
            return request.respondJson(200, ok());
        }
        if (action.startsWith("messages/")) {
            return change(request, c, action.substring(9), body, null);
        }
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
        if ("rating".equals(action)) {
            Object n = body.get("rating");
            boolean ok = n instanceof Number && service.rate(c, ((Number) n).intValue(),
                    str(body, "comment"));
            return ok ? request.respondJson(200, conversationJson(c, java.util.Collections
                    .<SupportMessage>emptyList(), false)) : request.respondJson(400,
                    error("a rating is a number from 1 to 5"));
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
            SupportService.View view = view(request.queryParam("view"), request.queryParam("status"));
            List<Object> list = new ArrayList<Object>();
            for (SupportConversation c : service.inbox(view, agent, request.queryParam("q"), 200)) {
                list.add(summaryJson(c));
            }
            Map<String, Object> out = new HashMap<String, Object>();
            out.put("conversations", list);
            out.put("agent", agent);
            out.put("counts", counts(agent));
            out.put("agents", agentNames());
            out.put("assistant", Boolean.valueOf(service.isAssistantEnabled()));
            out.put("assistantConfigured", Boolean.valueOf(service.getAssistant() != null));
            out.put("quiet", Boolean.valueOf(service.isQuietMode()));
            out.put("away", Boolean.valueOf(service.isAway()));
            return request.respondJson(200, out);
        }
        if ("settings".equals(rest) && "POST".equals(method)) {
            Map sb = body(request);
            Object on = sb.get("assistant");
            if (on instanceof Boolean) {
                service.setAssistantEnabled(((Boolean) on).booleanValue());
            }
            Object quiet = sb.get("quiet");
            if (quiet instanceof Boolean) {
                service.setQuietMode(((Boolean) quiet).booleanValue());
            }
            Map<String, Object> out = ok();
            out.put("assistant", Boolean.valueOf(service.isAssistantEnabled()));
            out.put("quiet", Boolean.valueOf(service.isQuietMode()));
            return request.respondJson(200, out);
        }
        if ("metrics".equals(rest) && "GET".equals(method)) {
            int days = 30;
            try {
                String d = request.queryParam("days");
                if (d != null) {
                    days = Math.max(0, Math.min(3650, Integer.parseInt(d)));
                }
            } catch (NumberFormatException e) {
                return request.respondJson(400, error("days must be a number"));
            }
            Map<String, Object> out = ok();
            out.putAll(service.metrics(days));
            return request.respondJson(200, out);
        }
        if ("campaigns".equals(rest) && "POST".equals(method)) {
            Map cb = body(request);
            String text = str(cb, "text");
            if (text == null || text.trim().length() == 0 || text.length() > 4000) {
                return request.respondJson(400, error("a campaign needs text of at most 4000 characters"));
            }
            SupportCampaign camp = new SupportCampaign(text);
            String st = str(cb, "status");
            if (st != null) {
                for (SupportConversation.Status s : SupportConversation.Status.values()) {
                    if (s.name().equalsIgnoreCase(st)) {
                        camp.status(s);
                    }
                }
            }
            if (str(cb, "channel") != null) {
                camp.channel(str(cb, "channel"));
            }
            if (Boolean.TRUE.equals(cb.get("signedIn"))) {
                camp.signedInOnly();
            }
            if (str(cb, "tag") != null) {
                camp.tag(str(cb, "tag"));
            }
            if (cb.get("activeDays") instanceof Number) {
                camp.activeWithinDays(((Number) cb.get("activeDays")).intValue());
            }
            if (str(cb, "subject") != null) {
                camp.email(str(cb, "subject"));
            }
            SupportCampaign.Result r = service.sendCampaign(camp);
            Map<String, Object> out = ok();
            out.put("chats", Integer.valueOf(r.getChats()));
            out.put("emails", Integer.valueOf(r.getEmails()));
            out.put("unverified", Integer.valueOf(r.getUnverified()));
            out.put("unsubscribed", Integer.valueOf(r.getUnsubscribed()));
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
            return request.respondJson(200, revised(request, c, agentConversationJson(c,
                    service.agentMessages(c, after(request))), true));
        }
        if ("events".equals(action) && "GET".equals(method)) {
            return stream(request, c, true);
        }
        if (action.startsWith("files/") && "GET".equals(method)) {
            return file(request, service.file(c, action.substring(6)));
        }
        if (!"POST".equals(method)) {
            return request.respondJson(405, error("method not allowed"));
        }
        if ("files".equals(action)) {
            return request.respondJson(200, messageJson(service.attach(c,
                    SupportMessage.Author.AGENT, agent, request.getHeader("X-File-Name"),
                    request.getBodyBytes()), true));
        }
        Map body = body(request);
        if (action.startsWith("messages/")) {
            return change(request, c, action.substring(9), body, agent);
        }
        if ("typing".equals(action)) {
            service.agentTyping(c, agent, !Boolean.FALSE.equals(body.get("typing")));
            return request.respondJson(200, ok());
        }
        if ("choices".equals(action)) {
            List<String> options = new ArrayList<String>();
            Object o = body.get("options");
            if (o instanceof List) {
                for (Object x : (List) o) {
                    if (x != null) {
                        options.add(x.toString());
                    }
                }
            }
            return request.respondJson(200, messageJson(service.agentChoices(c, agent,
                    str(body, "text"), options), true));
        }
        if ("card".equals(action)) {
            return request.respondJson(200, messageJson(service.agentCard(c, agent,
                    str(body, "title"), str(body, "body"), str(body, "url"), str(body, "button")),
                    true));
        }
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
            service.assign(c, to == null ? agent : to, agent);
        } else if ("unassign".equals(action)) {
            service.assign(c, null, agent);
        } else if ("pause-assistant".equals(action)) {
            service.pauseAssistant(c, agent);
        } else if ("reopen".equals(action)) {
            service.reopen(c, agent);
        } else if ("snooze".equals(action)) {
            Object m = body.get("minutes");
            long minutes = m instanceof Number ? ((Number) m).longValue() : 60;
            service.snooze(c, minutes <= 0 ? 0 : System.currentTimeMillis()
                    + Math.min(minutes, 60L * 24 * 30) * 60000L, agent);
        } else if ("tag".equals(action)) {
            service.tag(c, str(body, "tag"), !Boolean.FALSE.equals(body.get("add")));
        } else if ("priority".equals(action)) {
            service.setPriority(c, str(body, "priority"));
        } else {
            return request.respondJson(404, error("not found"));
        }
        return request.respondJson(200, summaryJson(c));
    }

    // ------------------------------------------------------------------ streams

    HttpServer.Response stream(HttpServer.Request request, final SupportConversation c,
            final boolean agentView) {
        // The inbox feed only announces what happens from now on; without a
        // position it would replay every message the desk ever had.
        final long start = c == null && request.queryParam("after") == null
                ? service.getStore().lastMessageId() : after(request);
        final long until = System.currentTimeMillis() + streamMillis;
        final long poll = pollMillis;
        // Each stream polls the store until it expires, so a visitor's
        // conversation may hold only a few at once (a tab or two per device);
        // a script opening hundreds would otherwise tie up the server.
        final String key = c == null ? null : c.getId();
        if (key != null && !openStream(key)) {
            return HttpServer.Response.text(429, "Too many open streams.");
        }
        return Sse.stream(request, new Sse.Producer() {
            @Override
            public void produce(Sse.Events events) throws IOException {
                try {
                    produceEvents(events);
                } finally {
                    if (key != null) {
                        closeStream(key);
                    }
                }
            }

            private void produceEvents(Sse.Events events) throws IOException {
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
                long rev = service.revision();
                String typingSent = "";
                Set<Long> sent = new HashSet<Long>();
                // what a reconnect already had is not sent again
                final long resumedAt = last;
                while (System.currentTimeMillis() < until) {
                    if (c != null) {
                        // Visitors see who is typing; agents see the draft
                        // itself. Sent only when it changes.
                        String now = agentView ? service.visitorDraft(c)
                                : service.agentTypingName(c, true);
                        String key = now == null ? "" : now;
                        if (!key.equals(typingSent)) {
                            Map<String, Object> t = new LinkedHashMap<String, Object>();
                            t.put(agentView ? "draft" : "agent", now);
                            events.event("typing").json(t);
                            typingSent = key;
                            idle = 0;
                        }
                    }
                    List<SupportMessage> fresh;
                    if (c == null) {
                        // A database hands out ids before the transactions
                        // that hold them commit, so a lower id can appear
                        // after a higher one was read. Look back over a
                        // window and skip what was already sent.
                        fresh = new ArrayList<SupportMessage>();
                        long floor = Math.max(start, last - FEED_OVERLAP);
                        for (SupportMessage m : service.getStore().messagesAfter(floor, 100 + FEED_OVERLAP)) {
                            if (m.getId() > resumedAt && sent.add(Long.valueOf(m.getId()))) {
                                fresh.add(m);
                            }
                        }
                        Iterator<Long> old = sent.iterator();
                        while (old.hasNext()) {
                            if (old.next().longValue() <= floor) {
                                old.remove();
                            }
                        }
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
                    if (c != null && service.revision() > rev) {
                        long now = service.revision();
                        for (Long id : service.revisedSince(c.getId(), rev)) {
                            SupportMessage m = service.message(c, id.longValue());
                            if (m != null && (agentView || m.isVisibleToVisitor())) {
                                events.event("update").json(messageJson(m, agentView));
                            }
                        }
                        rev = now;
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

    /// Adds what was edited or deleted since the client's `rev`, so a client
    /// that polls sees changes to messages it already has.
    private Map<String, Object> revised(HttpServer.Request request, SupportConversation c,
            Map<String, Object> o, boolean agentView) {
        String since = request.queryParam("rev");
        if (since != null) {
            long r;
            try {
                r = Long.parseLong(since);
            } catch (NumberFormatException e) {
                r = Long.MAX_VALUE;
            }
            List<Object> list = new ArrayList<Object>();
            for (Long id : service.revisedSince(c.getId(), r)) {
                SupportMessage m = service.message(c, id.longValue());
                if (m != null && (agentView || m.isVisibleToVisitor())) {
                    list.add(messageJson(m, agentView));
                }
            }
            o.put("updated", list);
        }
        return o;
    }

    /// `messages/<id>/edit` and `messages/<id>/delete`, for the author.
    private HttpServer.Response change(HttpServer.Request request, SupportConversation c,
            String rest, Map body, String agent) {
        String[] p = segments(rest);
        long id;
        try {
            id = Long.parseLong(p[0]);
        } catch (NumberFormatException e) {
            return request.respondJson(404, error("no such message"));
        }
        String op = p.length > 1 ? p[1] : "";
        SupportMessage m;
        if ("edit".equals(op)) {
            m = service.editMessage(c, id, agent, str(body, "text"));
        } else if ("delete".equals(op)) {
            m = service.deleteMessage(c, id, agent);
        } else {
            return request.respondJson(404, error("not found"));
        }
        if (m == null) {
            return request.respondJson(403, error("you can only change your own messages"));
        }
        return request.respondJson(200, messageJson(m, agent != null));
    }

    synchronized boolean openStream(String id) {
        int[] n = openStreams.get(id);
        if (n == null) {
            n = new int[1];
            openStreams.put(id, n);
        }
        if (n[0] >= MAX_STREAMS_PER_CONVERSATION) {
            return false;
        }
        n[0]++;
        return true;
    }

    synchronized void closeStream(String id) {
        int[] n = openStreams.get(id);
        if (n == null) {
            return;
        }
        n[0]--;
        if (n[0] <= 0) {
            openStreams.remove(id);
        }
    }

    // ------------------------------------------------------------------ helpers

    /// Serves an attached file: raster images inline, everything else as a
    /// download, never sniffed by the browser and never framed or scripted.
    HttpServer.Response file(HttpServer.Request request, SupportFile f) {
        if (f == null) {
            return request.respondJson(404, error("no such file"));
        }
        String name = f.getName();
        StringBuilder ascii = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            ascii.append(ch >= ' ' && ch < 127 && ch != '"' && ch != '\\' ? ch : '_');
        }
        return new HttpServer.Response(200, f.getMime(), f.getData())
                .header("Content-Disposition", (f.isImage() ? "inline" : "attachment")
                        + "; filename=\"" + ascii + "\"")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .header("Cache-Control", "private, max-age=86400");
    }

    static Map<String, String> context(Object o) {
        if (!(o instanceof Map)) {
            return null;
        }
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Object e : ((Map) o).entrySet()) {
            Map.Entry en = (Map.Entry) e;
            if (en.getKey() instanceof String && en.getValue() != null
                    && out.size() < SupportConversation.MAX_CONTEXT) {
                out.put((String) en.getKey(), en.getValue().toString());
            }
        }
        return out;
    }

    static SupportService.View view(String v, String legacyStatus) {
        if (v == null || v.length() == 0) {
            if ("closed".equals(legacyStatus)) {
                return SupportService.View.RESOLVED;
            }
            return "all".equals(legacyStatus) ? SupportService.View.ALL : SupportService.View.OPEN;
        }
        for (SupportService.View x : SupportService.View.values()) {
            if (x.name().equalsIgnoreCase(v)) {
                return x;
            }
        }
        return SupportService.View.OPEN;
    }

    Map<String, Object> counts(String agent) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        SupportService.View[] vs = {SupportService.View.OPEN, SupportService.View.MINE,
            SupportService.View.UNASSIGNED, SupportService.View.SNOOZED};
        for (SupportService.View v : vs) {
            m.put(v == SupportService.View.OPEN ? "open" : v == SupportService.View.MINE ? "mine"
                    : v == SupportService.View.UNASSIGNED ? "unassigned" : "snoozed", Integer.valueOf(
                    service.inbox(v, agent, null, 500).size()));
        }
        return m;
    }

    /// The names of the agents this handler knows, sorted.
    public List<String> agentNames() {
        java.util.TreeSet<String> names = new java.util.TreeSet<String>();
        synchronized (agents) {
            names.addAll(agents.values());
        }
        return new ArrayList<String>(names);
    }

    Map<String, Object> agentConversationJson(SupportConversation c, List<SupportMessage> messages) {
        Map<String, Object> o = conversationJson(c, messages, true);
        o.put("context", c.getContext());
        o.put("draft", service.visitorDraft(c));
        if (c.getVisitorSeenAt() > 0) {
            // when the visitor's widget or app last fetched the conversation:
            // the inbox's "seen" and "online" both read it
            o.put("visitorSeenAt", Long.valueOf(c.getVisitorSeenAt()));
        }
        List<Object> history = new ArrayList<Object>();
        // Grouped by the visitorId the client claims, never verified: the
        // inbox shows it as context for the agent, not as proof of identity.
        for (SupportConversation h : service.visitorHistory(c, 11)) {
            if (!h.getId().equals(c.getId()) && history.size() < 10) {
                history.add(summaryJson(h));
            }
        }
        o.put("history", history);
        o.put("agents", agentNames());
        o.put("assistant", Boolean.valueOf(service.isAssistantEnabled()));
        return o;
    }

    /// The agent a request comes from: a token from [#addAgent], else the
    /// resolver from [#setAgents]; null for none.
    SupportAgent agent(HttpServer.Request request) {
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = auth.substring(7).trim();
            String name = agentForToken(token);
            if (name != null) {
                boolean admin;
                synchronized (agents) {
                    admin = adminTokens.contains(token);
                }
                return new SupportAgent(name, admin);
            }
        }
        SupportAgents r = agentResolver.get();
        return r == null ? null : r.resolve(request);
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
        if (m.getEditedAt() > 0) {
            o.put("edited", Long.valueOf(m.getEditedAt()));
        }
        if (m.isDeleted()) {
            o.put("deleted", Boolean.TRUE);
        }
        if (m.getPayload() != null) {
            try {
                o.put("payload", Json.parseObject(m.getPayload()));
            } catch (IOException e) {
                // a damaged payload leaves a plain message
            }
        }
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
        o.put("signedIn", Boolean.valueOf(c.getAccount() != null));
        o.put("emailVerified", Boolean.valueOf(c.isEmailVerified()));
        if (c.getRating() > 0) {
            o.put("rating", Integer.valueOf(c.getRating()));
        }
        o.put("channel", c.getChannel());
        o.put("status", "OPEN".equals(c.getStatus().name()) ? "open"
                : "PENDING".equals(c.getStatus().name()) ? "pending" : "closed");
        o.put("human", Boolean.valueOf(c.isHumanMode()));
        o.put("assigned", c.getAssignedAgent());
        o.put("unread", Integer.valueOf(c.getUnreadForAgents()));
        o.put("updated", Long.valueOf(c.getUpdatedAt()));
        o.put("preview", c.getLastPreview());
        o.put("tags", c.getTags());
        if (c.getPriority() != null) {
            o.put("priority", c.getPriority());
        }
        if (c.getSnoozedUntil() > System.currentTimeMillis()) {
            o.put("snoozedUntil", Long.valueOf(c.getSnoozedUntil()));
        }
        String where = c.getContext().get("page");
        if (where == null) {
            where = c.getContext().get("app");
        }
        if (where != null) {
            o.put("source", where);
        }
        return o;
    }

    Map<String, Object> conversationJson(SupportConversation c, List<SupportMessage> messages,
            boolean agentView) {
        Map<String, Object> o = summaryJson(c);
        if (!agentView) {
            o.remove("assigned");
            o.remove("unread");
        }
        o.put("needsEmail", Boolean.valueOf(c.getEmail() == null && c.isHumanMode()));
        if (service.isAway()) {
            o.put("away", Boolean.TRUE);
            if (service.backAt() > 0) {
                o.put("backAt", Long.valueOf(service.backAt()));
            }
        }
        o.put("aiActive", Boolean.valueOf(service.assistantAnswers(c)));
        o.put("assistantName", service.getAssistantName());
        o.put("team", service.getTeamName());
        o.put("rev", Long.valueOf(service.revision()));
        if (c.getRating() > 0) {
            o.put("rating", Integer.valueOf(c.getRating()));
        }
        if (c.getAccount() != null) {
            o.put("account", c.getAccount());
        }
        if (c.getRatingComment() != null) {
            o.put("ratingComment", c.getRatingComment());
        }
        if (!agentView && loginUrl != null && c.getAccount() == null) {
            o.put("canSignIn", Boolean.TRUE);
        }
        if (c.getAgentSeenAt() > 0) {
            o.put("seenAt", Long.valueOf(c.getAgentSeenAt()));
        }
        if (!agentView) {
            o.remove("tags");
            o.remove("priority");
            o.remove("snoozedUntil");
            o.remove("source");
            o.put("agentTyping", service.agentTypingName(c, true));
        }
        List<Object> list = new ArrayList<Object>();
        for (SupportMessage m : messages) {
            list.add(messageJson(m, agentView));
        }
        o.put("messages", list);
        return o;
    }
}
