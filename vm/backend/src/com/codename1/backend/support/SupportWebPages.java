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

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

/// The HTML side of [SupportHandler]: the embeddable widget and the agents'
/// web inbox.
///
/// Both are static shells with inline styles and scripts that talk to the
/// JSON API of [SupportHandler] with `fetch` and `EventSource` -- the widget
/// to the visitor routes, the inbox to the agent routes, authenticated by the
/// inbox session and a CSRF header. Every value from a visitor or agent is
/// put on the page as text by the scripts (never as markup), and the initial
/// state the server embeds is JSON with `<`, `>` and `&` escaped, so no data
/// can close the script element that carries it. Nothing loads from a CDN,
/// so there is nothing to deploy beside the server.
final class SupportWebPages {
    private static final String CSRF = "cn1.support.csrf";
    private static final String AGENT = "cn1.support.agent";
    private static final String CSRF_HEADER = "X-Support-Csrf";
    private static final String HTML = "text/html; charset=utf-8";

    private final SupportHandler handler;
    private final SecureRandom random = new SecureRandom();

    SupportWebPages(SupportHandler handler) {
        this.handler = handler;
    }

    private SupportService service() {
        return handler.getService();
    }

    private String p() {
        return handler.getPrefix();
    }

    // ------------------------------------------------------------------ widget

    HttpServer.Response widget(HttpServer.Request request, String method, String rest)
            throws IOException {
        if ("widget.js".equals(rest) && "GET".equals(method)) {
            return new HttpServer.Response(200, "text/javascript; charset=utf-8",
                    utf8(LOADER_JS)).header("Cache-Control", "public, max-age=300");
        }
        if ("widget".equals(rest) && "GET".equals(method)) {
            return framable(html(200, widgetPage(service().get(request.param("c")))));
        }
        return html(404, "");
    }

    /// The script a site includes; kept for callers that render it themselves.
    String loaderScript() {
        return LOADER_JS;
    }

    String widgetPage(SupportConversation c) {
        Map<String, Object> cfg = new LinkedHashMap<String, Object>();
        cfg.put("prefix", p());
        cfg.put("team", service().getTeamName());
        cfg.put("assistantName", service().getAssistantName());
        cfg.put("ai", Boolean.valueOf(service().getAssistant() != null && service().isAssistantEnabled()));
        if (c != null) {
            cfg.put("conv", handler.conversationJson(c, service().visitorMessages(c, 0), false));
        }
        StringBuilder b = new StringBuilder(40000);
        head(b, service().getTeamName(), COMMON_CSS + WIDGET_CSS);
        b.append("<body class=\"w\">");
        config(b, cfg);
        b.append("<header class=\"wh\" id=\"wh\"></header>")
                .append("<div class=\"human\" id=\"human\" hidden></div>")
                .append("<main id=\"log\" aria-live=\"polite\"></main>")
                .append("<div class=\"emailbar\" id=\"emailbar\" hidden></div>")
                .append("<button type=\"button\" class=\"mailchip\" id=\"mailchip\" hidden>"
                        + "Get replies by email</button>")
                .append("<div class=\"werr\" id=\"werr\" role=\"alert\" hidden></div>")
                .append("<div class=\"wc\"><input type=\"file\" id=\"file\" hidden"
                        + " accept=\"image/*,application/pdf\">")
                .append("<button type=\"button\" class=\"ib\" id=\"attach\" aria-label=\"Attach a file\""
                        + " title=\"Attach a file\"><svg width=\"18\" height=\"18\" viewBox=\"0 0 24 24\""
                        + " fill=\"currentColor\" aria-hidden=\"true\"><path d=\"")
                .append(CLIP_PATH).append("\"/></svg></button>")
                .append("<textarea id=\"text\" rows=\"1\" maxlength=\"4000\" aria-label=\"Message\""
                        + " placeholder=\"Write a message...\"></textarea>")
                .append("<button type=\"button\" class=\"sb\" id=\"send\" aria-label=\"Send\">"
                        + "<svg width=\"16\" height=\"16\" viewBox=\"0 0 24 24\" fill=\"currentColor\""
                        + " aria-hidden=\"true\"><path d=\"M3.4 20.4 21 12 3.4 3.6 3.4 10l12.6 2-12.6 2z\"/>"
                        + "</svg></button></div><div class=\"foot\" id=\"foot\"></div>");
        script(b, SHARED_JS + WIDGET_JS);
        b.append("</body></html>");
        return b.toString();
    }

    // ------------------------------------------------------------------ admin

    HttpServer.Response admin(HttpServer.Request request, String method, String rest)
            throws IOException {
        return unframable(adminRoute(request, method, rest));
    }

    private HttpServer.Response adminRoute(HttpServer.Request request, String method, String rest)
            throws IOException {
        if ("admin/login".equals(rest) && "POST".equals(method)) {
            HttpServer.Response no = handler.limited(request, true);
            if (no != null) {
                return no;
            }
            String agent = handler.agentForToken(request.param("token"));
            if (agent == null) {
                return html(401, loginPage("That token is not valid."));
            }
            HttpSession s = request.getSession(true);
            s.changeSessionId();
            s.setAttribute(AGENT, agent);
            s.setAttribute(CSRF, token());
            return HttpServer.Response.text(303, "").header("Location", p() + "/admin");
        }
        String agent = handler.agentFromSession(request);
        if (agent == null) {
            return html("admin".equals(rest) ? 200 : 401, loginPage(null));
        }
        HttpSession session = request.getSession(false);
        if ("admin/logout".equals(rest) && "POST".equals(method)) {
            if (!csrfOk(request)) {
                return html(403, "<p>Session expired; reload the page.</p>");
            }
            session.invalidate();
            return html(200, "");
        }
        if ("admin".equals(rest) && "GET".equals(method)) {
            return html(200, adminPage(agent, (String) session.getAttribute(CSRF)));
        }
        return html(404, "");
    }

    /// The agent of the inbox session, for the agent JSON API: reads need the
    /// session cookie, writes also the session's CSRF token in a header.
    /// Null when the request carries neither.
    String sessionAgent(HttpServer.Request request, String method) {
        String agent = handler.agentFromSession(request);
        if (agent == null) {
            return null;
        }
        if ("GET".equals(method) || "HEAD".equals(method)) {
            return agent;
        }
        return csrfOk(request) ? agent : null;
    }

    private static boolean csrfOk(HttpServer.Request request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return false;
        }
        Object expected = session.getAttribute(CSRF);
        String got = request.getHeader(CSRF_HEADER);
        return expected instanceof String && got != null
                && SupportHandler.constantTimeEquals((String) expected, got);
    }

    String loginPage(String error) {
        StringBuilder b = new StringBuilder();
        head(b, service().getTeamName() + " inbox", COMMON_CSS + ADMIN_CSS);
        b.append("<body class=\"login\"><form method=\"post\" action=\"").append(p())
                .append("/admin/login\"><div class=\"logo\"><svg width=\"22\" height=\"22\""
                        + " viewBox=\"0 0 24 24\" fill=\"currentColor\" aria-hidden=\"true\"><path d=\"")
                .append(CHAT_PATH).append("\"/></svg></div><h1>").append(esc(service().getTeamName()))
                .append("</h1><p>Sign in to the support inbox.</p>");
        if (error != null) {
            b.append("<div class=\"error\" role=\"alert\">").append(esc(error)).append("</div>");
        }
        b.append("<label>Agent token <input type=\"password\" name=\"token\" required autofocus"
                + " autocomplete=\"current-password\"></label><button>Sign in</button></form></body></html>");
        return b.toString();
    }

    String adminPage(String agent, String csrf) {
        Map<String, Object> cfg = new LinkedHashMap<String, Object>();
        cfg.put("prefix", p());
        cfg.put("csrf", csrf);
        cfg.put("me", agent);
        cfg.put("team", service().getTeamName());
        StringBuilder b = new StringBuilder(80000);
        head(b, service().getTeamName() + " inbox", COMMON_CSS + ADMIN_CSS);
        b.append("<body class=\"app\">");
        config(b, cfg);
        b.append("<aside class=\"rail\"><div class=\"brand\"><span class=\"logo\"><svg width=\"16\""
                + " height=\"16\" viewBox=\"0 0 24 24\" fill=\"currentColor\" aria-hidden=\"true\"><path d=\"")
                .append(CHAT_PATH).append("\"/></svg></span><span>").append(esc(service().getTeamName()))
                .append("</span></div><h6>Inbox</h6><nav id=\"views\"></nav>")
                .append("<button type=\"button\" class=\"aisw\" id=\"aisw\" hidden></button>")
                .append("<div class=\"me\"><span class=\"av\" style=\"width:28px;height:28px;font-size:11px;"
                        + "background:#1d6cf2\">").append(esc(initials(agent))).append("</span><span class=\"nm\">")
                .append(esc(agent)).append("</span><button type=\"button\" id=\"signout\">Sign out</button></div>")
                .append("</aside>")
                .append("<section class=\"list\"><div class=\"lh\"><h2 id=\"listTitle\">Open <small id=\"listCount\">"
                        + "</small></h2><label class=\"search\"><svg width=\"15\" height=\"15\" viewBox=\"0 0 24 24\""
                        + " fill=\"currentColor\" aria-hidden=\"true\"><path d=\"M11 4a7 7 0 1 0 4.2 12.6l4.1 4.1"
                        + " 1.4-1.4-4.1-4.1A7 7 0 0 0 11 4zm0 2a5 5 0 1 1 0 10 5 5 0 0 1 0-10z\"/></svg>"
                        + "<input id=\"q\" type=\"search\" placeholder=\"Search name, email or message  (/)\""
                        + " aria-label=\"Search conversations\"></label></div><div id=\"rows\"></div></section>")
                .append("<main class=\"conv\" id=\"conv\"></main><aside class=\"side\" id=\"side\""
                        + " aria-label=\"Visitor details\"></aside>");
        script(b, SHARED_JS + ADMIN_JS);
        b.append("</body></html>");
        return b.toString();
    }

    static String initials(String name) {
        StringBuilder b = new StringBuilder(2);
        boolean start = true;
        for (int i = 0; i < name.length() && b.length() < 2; i++) {
            char ch = name.charAt(i);
            if (ch == '@') {
                break;
            }
            boolean letter = Character.isLetterOrDigit(ch);
            if (letter && start) {
                b.append(Character.toUpperCase(ch));
            }
            start = !letter;
        }
        return b.length() == 0 ? "?" : b.toString();
    }

    // ------------------------------------------------------------------ shared

    private static void head(StringBuilder b, String title, String css) {
        b.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<meta name=\"referrer\" content=\"same-origin\">")
                .append("<title>").append(esc(title)).append("</title>")
                .append("<style>").append(css).append("</style></head>");
    }

    /// Embeds the page's initial state for its script to read.
    private static void config(StringBuilder b, Map<String, Object> cfg) {
        b.append("<script type=\"application/json\" id=\"cn1cfg\">").append(scriptJson(Json.write(cfg)))
                .append("</script>");
    }

    private static void script(StringBuilder b, String js) {
        b.append("<script>(function(){'use strict';").append(js).append("})();</script>");
    }

    /// JSON made safe inside a script element: nothing in it can form `</script`
    /// or `<!--`, and the two line separators JavaScript once rejected are escaped.
    static String scriptJson(String json) {
        StringBuilder b = new StringBuilder(json.length() + 32);
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            switch (c) {
                case '<':
                    b.append("\\u003c");
                    break;
                case '>':
                    b.append("\\u003e");
                    break;
                case '&':
                    b.append("\\u0026");
                    break;
                case (char) 0x2028:
                    b.append("\\u2028");
                    break;
                case (char) 0x2029:
                    b.append("\\u2029");
                    break;
                default:
                    b.append(c);
            }
        }
        return b.toString();
    }

    private HttpServer.Response framable(HttpServer.Response r) {
        return r.header("Content-Security-Policy", "frame-ancestors " + handler.getFrameAncestors());
    }

    private static HttpServer.Response unframable(HttpServer.Response r) {
        return r.header("X-Frame-Options", "DENY")
                .header("Content-Security-Policy", "frame-ancestors 'none'");
    }

    private HttpServer.Response html(int status, String body) throws UnsupportedEncodingException {
        return new HttpServer.Response(status, HTML, utf8(body)).header("Cache-Control", "no-store");
    }

    private static byte[] utf8(String s) throws UnsupportedEncodingException {
        return s.getBytes("UTF-8");
    }

    private String token() {
        byte[] b = new byte[18];
        synchronized (random) {
            random.nextBytes(b);
        }
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            s.append("0123456789abcdef".charAt((x >> 4) & 15)).append("0123456789abcdef".charAt(x & 15));
        }
        return s.toString();
    }

    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<':
                    b.append("&lt;");
                    break;
                case '>':
                    b.append("&gt;");
                    break;
                case '&':
                    b.append("&amp;");
                    break;
                case '"':
                    b.append("&quot;");
                    break;
                case '\'':
                    b.append("&#39;");
                    break;
                default:
                    b.append(c);
            }
        }
        return b.toString();
    }

    /// Escaped, with line breaks kept as `<br>`.
    static String escMultiline(String s) {
        String e = esc(s);
        StringBuilder b = new StringBuilder(e.length());
        for (int i = 0; i < e.length(); i++) {
            char c = e.charAt(i);
            if (c == '\n') {
                b.append("<br>");
            } else if (c != '\r') {
                b.append(c);
            }
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ assets
    //
    // The styles and scripts below are plain ASCII; characters beyond it are
    // written as JavaScript or CSS escapes. Each is split across several
    // constants because the compiler folds a concatenation of literals into
    // one constant, and a class file constant holds at most 64KB.

    private static final String CHAT_PATH = "M20 2H4a2 2 0 0 0-2 2v18l4-4h14a2 2 0 0 0 2-2V4a2 2 0 0 0-2-2z";
    private static final String CLIP_PATH = "M16.5 6.5v9.6a4.5 4.5 0 0 1-9 0V5.6a3 3 0 0 1 6 0v9.9a1.5 1.5 0"
            + " 0 1-3 0V6.5H9v9a3 3 0 0 0 6 0V5.6a4.5 4.5 0 0 0-9 0v10.5a6 6 0 0 0 12 0V6.5z";

    private static final String COMMON_CSS_0 = ":root{--brand:#1d6cf2;--brand-d:#1557c7;--brand-l:#eaf1fe;--bot:#7c3aed;--bot-l:#f3edff;--fg:#1c2433;--fg2:#4b5565;--muted:#8a93a3;--line:#e6e9ef;--line2:#f0f2f5;--bg:#fff;--bg2:#f6f7f9;--bg3:#eef0f4;--note:#fff7d6;--note-line:#f2dc84;--ok:#12a150;--warn:#e8890c;--bad:#e5484d;--r:8px;--shadow:0 1px 2px rgba(16,24,40,.06),0 1px 3px rgba(16,24,40,.08);--pop:0 10px 30px rgba(16,24,40,.16),0 2px 6px rgba(16,24,40,.08)}\n"
            + "*{box-sizing:border-box}\n"
            + "[hidden]{display:none!important}\n"
            + "html,body{height:100%}\n"
            + "body{margin:0;font:14px/1.45 -apple-system,BlinkMacSystemFont,\"Segoe UI\",Roboto,\"Helvetica Neue\",Arial,sans-serif;color:var(--fg);background:var(--bg);-webkit-font-smoothing:antialiased}\n"
            + "button{font:inherit;color:inherit;cursor:pointer;border:0;background:none;padding:0}\n"
            + "button:disabled{cursor:default;opacity:.55}\n"
            + "input,textarea{font:inherit;color:inherit}\n"
            + "a{color:var(--brand)}\n"
            + "svg{display:block;flex:none}\n"
            + ".av{flex:none;display:inline-grid;place-items:center;border-radius:50%;color:#fff;font-weight:600;letter-spacing:.02em;text-transform:uppercase;position:relative}\n"
            + ".ai-badge{display:inline-block;font-size:10px;font-weight:700;line-height:1;padding:3px 5px;border-radius:4px;background:var(--bot);color:#fff;letter-spacing:.04em;vertical-align:1px}\n"
            + ".text{white-space:pre-wrap;overflow-wrap:anywhere;word-break:normal}\n"
            + ".file{display:flex;align-items:center;gap:10px;padding:8px 10px;border-radius:8px;background:rgba(255,255,255,.7);border:1px solid var(--line);color:var(--fg);text-decoration:none;max-width:260px}\n"
            + ".file b{display:block;font-weight:600;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n"
            + ".file small{color:var(--muted)}\n"
            + ".file .fi{width:32px;height:32px;border-radius:6px;background:var(--bg3);display:grid;place-items:center;color:var(--fg2);flex:none}\n"
            + ".thumb{display:block;border-radius:8px;overflow:hidden;line-height:0;max-width:240px}\n"
            + ".thumb img{max-width:240px;max-height:200px;object-fit:cover}\n"
            + ".chips{display:flex;flex-wrap:wrap;gap:6px;margin-top:8px}\n"
            + ".chip{border:1px solid var(--brand);color:var(--brand);background:#fff;border-radius:999px;padding:5px 12px;font-size:13px;font-weight:500}\n"
            + ".chip:not(:disabled):hover{background:var(--brand-l)}\n"
            + ".chip.picked{background:var(--brand);color:#fff}\n"
            + ".card{margin-top:6px;border:1px solid var(--line);border-radius:10px;background:#fff;overflow:hidden;max-width:280px;color:var(--fg)}\n"
            + ".card .ct{font-weight:600;padding:10px 12px 2px}\n"
            + ".card .cb{padding:2px 12px 10px;color:var(--fg2);font-size:13px;white-space:pre-wrap;overflow-wrap:anywhere}\n"
            + ".card a{display:block;text-align:center;border-top:1px solid var(--line);padding:8px;font-weight:600;text-decoration:none}\n"
            + ".dots{display:inline-flex;gap:3px;align-items:center}\n"
            + ".dots i{width:6px;height:6px;border-radius:50%;background:currentColor;opacity:.35;animation:dot 1.2s infinite}\n"
            + ".dots i:nth-child(2){animation-delay:.15s}.dots i:nth-child(3){animation-delay:.3s}\n"
            + "@keyframes dot{0%,60%,100%{opacity:.25;transform:none}30%{opacity:.9;transform:translateY(-2px)}}\n"
            + ".bub a.file{color:var(--fg)!important}\n";
    static final String COMMON_CSS = COMMON_CSS_0;
    private static final String ADMIN_CSS_0 = "body.app{display:grid;grid-template-columns:200px 320px minmax(0,1fr) 290px;grid-template-rows:100vh;height:100vh;overflow:hidden;background:var(--bg)}\n"
            + "body.app>*{min-height:0}\n"
            + ".rail{background:#151b2b;color:#c9d0dd;display:flex;flex-direction:column;padding:14px 10px;gap:4px;min-width:0}\n"
            + ".brand{display:flex;align-items:center;gap:10px;padding:4px 8px 14px;color:#fff;font-weight:650;font-size:15px}\n"
            + ".brand .logo{width:28px;height:28px;border-radius:8px;background:var(--brand);display:grid;place-items:center;color:#fff}\n"
            + ".brand span{overflow:hidden;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;line-height:1.25;font-size:14px}\n"
            + ".rail h6{margin:12px 10px 6px;font-size:11px;text-transform:uppercase;letter-spacing:.08em;color:#6f7a90;font-weight:600}\n"
            + ".view{display:flex;align-items:center;gap:10px;padding:8px 10px;border-radius:7px;color:#c9d0dd;text-align:left;width:100%}\n"
            + ".view:hover{background:rgba(255,255,255,.06);color:#fff}\n"
            + ".view.on{background:rgba(255,255,255,.1);color:#fff}\n"
            + ".view .vl{flex:1}\n"
            + ".view .n{font-size:12px;color:#8e98ad;font-variant-numeric:tabular-nums}\n"
            + ".view.on .n{color:#fff}\n"
            + ".view .n.hot{background:var(--brand);color:#fff;border-radius:999px;padding:0 7px;font-weight:600}\n"
            + ".aisw{margin-top:auto;display:flex;align-items:center;gap:10px;padding:10px;border-radius:8px;background:rgba(255,255,255,.05);text-align:left;width:100%}\n"
            + ".aisw .t{flex:1;font-size:13px;color:#fff}.aisw .t small{display:block;color:#8e98ad;font-size:11px}\n"
            + ".tog{width:32px;height:18px;border-radius:9px;background:#475069;position:relative;flex:none;transition:background .15s}\n"
            + ".tog::after{content:\"\";position:absolute;left:2px;top:2px;width:14px;height:14px;border-radius:50%;background:#fff;transition:left .15s}\n"
            + ".tog.on{background:var(--bot)}.tog.on::after{left:16px}\n"
            + ".me{display:flex;align-items:center;gap:10px;padding:10px 8px 2px;border-top:1px solid rgba(255,255,255,.08);margin-top:8px}\n"
            + ".me .nm{flex:1;color:#fff;font-size:13px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n"
            + ".me button{color:#8e98ad;font-size:12px}.me button:hover{color:#fff}\n"
            + ".av .dot{position:absolute;right:-1px;bottom:-1px;width:10px;height:10px;border-radius:50%;background:var(--ok);border:2px solid #fff}\n"
            + ".list{border-right:1px solid var(--line);display:flex;flex-direction:column;min-width:0;background:var(--bg)}\n"
            + ".lh{padding:14px 14px 10px;border-bottom:1px solid var(--line)}\n"
            + ".lh h2{margin:0 0 10px;font-size:16px;font-weight:650;display:flex;align-items:center;gap:8px}\n"
            + ".lh h2 small{font-size:12px;color:var(--muted);font-weight:500}\n"
            + ".search{position:relative;display:block}\n"
            + ".search svg{position:absolute;left:10px;top:9px;color:var(--muted)}\n"
            + ".search input{width:100%;height:34px;border:1px solid var(--line);border-radius:8px;padding:0 10px 0 32px;background:var(--bg2);outline:none}\n"
            + ".search input:focus{border-color:var(--brand);background:#fff;box-shadow:0 0 0 3px var(--brand-l)}\n"
            + "#rows{flex:1;overflow-y:auto}\n"
            + ".row{display:flex;gap:11px;width:100%;text-align:left;padding:12px 14px;border-bottom:1px solid var(--line2);position:relative}\n"
            + ".row:hover{background:var(--bg2)}\n"
            + ".row.sel{background:var(--brand-l)}\n"
            + ".row.sel::before{content:\"\";position:absolute;left:0;top:0;bottom:0;width:3px;background:var(--brand)}\n"
            + ".row .bd{flex:1;min-width:0}\n"
            + ".row .l1{display:flex;align-items:baseline;gap:6px}\n"
            + ".row .nm{flex:1;min-width:0;font-weight:500;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n"
            + ".row.unread .nm{font-weight:700}\n"
            + ".row time{font-size:12px;color:var(--muted);flex:none}\n"
            + ".row.unread time{color:var(--brand);font-weight:600}\n"
            + ".row .pv{color:var(--fg2);font-size:13px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;margin-top:1px}\n"
            + ".row.unread .pv{color:var(--fg)}\n"
            + ".row .pv.typing{color:var(--brand);font-style:italic}\n"
            + ".row .l3{display:flex;align-items:center;gap:5px;margin-top:6px;min-height:18px}\n"
            + ".row .l3 .sp{flex:1}\n"
            + ".row .cnt{background:var(--brand);color:#fff;border-radius:999px;font-size:11px;font-weight:700;min-width:18px;height:18px;padding:0 5px;display:inline-grid;place-items:center}\n"
            + ".ch{position:absolute;right:-3px;bottom:-3px;width:16px;height:16px;border-radius:50%;background:#fff;display:grid;place-items:center;color:var(--fg2);box-shadow:0 0 0 1px var(--line)}\n"
            + ".tag{display:inline-block;font-size:11px;padding:1px 7px;border-radius:999px;background:var(--bg3);color:var(--fg2);max-width:100px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n"
            + ".pri{display:inline-flex;align-items:center;gap:3px;font-size:11px;font-weight:600;padding:1px 6px;border-radius:999px}\n"
            + ".pri.high{background:#fff1e0;color:#b45d00}.pri.urgent{background:#ffe4e4;color:#c4262c}\n"
            + ".st{display:inline-flex;align-items:center;gap:5px;font-size:12px;font-weight:600;padding:2px 9px;border-radius:999px;background:var(--bg3);color:var(--fg2)}\n"
            + ".st::before{content:\"\";width:6px;height:6px;border-radius:50%;background:currentColor}\n"
            + ".st.open{background:#e6f6ec;color:#0f7a3d}.st.pending{background:#fff4e0;color:#a35b00}.st.resolved{background:var(--bg3);color:var(--muted)}.st.snoozed{background:#eef0ff;color:#4f46e5}.st.ai{background:var(--bot-l);color:var(--bot)}\n"
            + ".empty{flex:1;display:grid;place-items:center;text-align:center;color:var(--muted);padding:30px}\n"
            + ".empty svg{margin:0 auto 10px;color:#c4cad4}\n"
            + ".empty b{display:block;color:var(--fg2);font-size:15px;margin-bottom:4px}\n"
            + ".conv{display:flex;flex-direction:column;min-width:0;min-height:0;background:var(--bg2)}\n"
            + ".ch2{display:flex;align-items:center;gap:12px;padding:10px 16px;background:#fff;border-bottom:1px solid var(--line);min-height:62px}\n"
            + ".ch2 .who{flex:1 1 150px;min-width:120px}\n"
            + ".ch2 .who small .st{font-size:11px;padding:1px 7px;margin-right:6px}\n"
            + ".tools{flex:none}\n"
            + ".ch2 .who b{font-size:15px;display:flex;align-items:center;gap:8px}\n"
            + ".ch2 .who b span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n"
            + ".ch2 .who small{display:block;color:var(--muted);font-size:12px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n"
            + ".tools{display:flex;align-items:center;gap:6px}\n"
            + ".tb{display:inline-flex;align-items:center;gap:6px;height:32px;padding:0 9px;border-radius:8px;border:1px solid var(--line);background:#fff;color:var(--fg2);font-size:13px;font-weight:500;white-space:nowrap}\n"
            + ".tb:hover{background:var(--bg2);color:var(--fg)}\n"
            + ".tb.ai-on{border-color:#d9c8fb;background:var(--bot-l);color:var(--bot)}\n"
            + ".tb.primary{background:var(--ok);border-color:var(--ok);color:#fff}\n"
            + ".tb.primary:hover{background:#0e8a44}\n"
            + ".tb .av{width:20px;height:20px;font-size:9px}\n"
            + ".tb.icon{width:32px;padding:0;justify-content:center}\n"
            + ".menu{position:fixed;z-index:50;background:#fff;border:1px solid var(--line);border-radius:10px;box-shadow:var(--pop);padding:5px;min-width:200px;max-height:60vh;overflow:auto}\n"
            + ".menu .mi{display:flex;align-items:center;gap:9px;width:100%;padding:7px 10px;border-radius:6px;text-align:left;font-size:13px}\n"
            + ".menu .mi:hover,.menu .mi:focus{background:var(--bg2);outline:none}\n"
            + ".menu .mi .ck{margin-left:auto;color:var(--brand)}\n"
            + ".menu .mi small{color:var(--muted);margin-left:auto;font-size:12px}\n"
            + ".menu hr{border:0;border-top:1px solid var(--line);margin:4px 0}\n"
            + ".menu .mh{font-size:11px;text-transform:uppercase;letter-spacing:.06em;color:var(--muted);padding:6px 10px 3px;font-weight:600}\n"
            + "#log{flex:1;min-height:0;overflow-y:auto;padding:18px 22px 8px}\n"
            + ".day{text-align:center;margin:14px 0 10px;font-size:12px;color:var(--muted);font-weight:500}\n"
            + ".grp{display:flex;gap:10px;margin:12px 0;align-items:flex-end}\n"
            + ".grp.out{flex-direction:row-reverse}\n"
            + ".grp .av{width:30px;height:30px;font-size:11px}\n"
            + ".grp .stack{display:flex;flex-direction:column;align-items:flex-start;gap:3px;max-width:70%;min-width:0}\n"
            + ".grp.out .stack{align-items:flex-end}\n"
            + ".grp .nmline{font-size:12px;color:var(--muted);margin:0 4px 2px;display:flex;align-items:center;gap:6px}\n"
            + ".grp .nmline b{color:var(--fg2);font-weight:600}\n"
            + ".bub{display:inline-block;max-width:100%;padding:8px 12px;border-radius:var(--r);background:#fff;color:var(--fg);box-shadow:var(--shadow);min-width:0}\n"
            + ".grp.in .bub{border-bottom-left-radius:3px;border:1px solid var(--line);box-shadow:none;background:#fff}\n"
            + ".grp.out .bub{background:var(--brand);color:#fff;border-bottom-right-radius:3px;box-shadow:none}\n"
            + ".grp.bot .bub{background:var(--bot-l);color:#2e1065;border:1px solid #e2d6fc}\n"
            + ".grp.out .bub a{color:inherit}\n"
            + ".grp.out .bub .file{background:rgba(255,255,255,.95)}\n"
            + ".bub.media{padding:4px;background:transparent!important;border:0!important}\n"
            + ".bub.draft{background:transparent!important;border:1px dashed #b9c1cf!important;color:var(--fg2);font-style:italic}\n"
            + ".draftlbl{font-size:11px;color:var(--brand);display:flex;align-items:center;gap:6px;margin:0 4px}\n"
            + ".meta{font-size:11px;color:var(--muted);margin:1px 4px 0}\n"
            + ".seen{font-size:11px;color:var(--muted);margin:2px 4px 0;display:flex;align-items:center;gap:3px}\n"
            + ".guard{display:flex;gap:5px;align-items:center;font-size:12px;color:var(--bad);margin:2px 4px 0}\n"
            + ".evt{display:flex;align-items:center;gap:10px;margin:14px 0;color:var(--muted);font-size:12px}\n"
            + ".evt::before,.evt::after{content:\"\";flex:1;border-top:1px solid var(--line)}\n"
            + ".evt span{max-width:70%;text-align:center}\n"
            + ".note{margin:12px 0;padding:10px 14px;border-radius:var(--r);background:var(--note);border:1px solid var(--note-line)}\n"
            + ".note .nh{font-size:12px;color:#8a6d00;font-weight:600;margin-bottom:3px;display:flex;gap:6px;align-items:center}\n"
            + ".note .nh small{font-weight:400;color:#a08a3a}\n"
            + ".composer{margin:0 16px 14px;background:#fff;border:1px solid var(--line);border-radius:10px;box-shadow:var(--shadow);position:relative}\n"
            + ".composer:focus-within{border-color:#b7cdf8;box-shadow:0 0 0 3px var(--brand-l)}\n"
            + ".composer.note{background:var(--note);border-color:var(--note-line)}\n"
            + ".composer.note:focus-within{box-shadow:0 0 0 3px #fdf0b5}\n"
            + ".tabs{display:flex;gap:2px;padding:6px 8px 0}\n"
            + ".tabs button{padding:5px 10px;border-radius:6px;font-size:13px;font-weight:500;color:var(--muted)}\n"
            + ".tabs button.on{color:var(--fg);background:var(--bg3)}\n"
            + ".composer.note .tabs button.on{background:#f6e7a1;color:#6b5400}\n"
            + ".composer textarea{display:block;width:100%;border:0;outline:none;resize:none;background:transparent;padding:8px 14px;min-height:60px;max-height:220px;line-height:1.45}\n"
            + ".cbar{display:flex;align-items:center;gap:4px;padding:4px 8px 8px}\n"
            + ".cbar .ib{white-space:nowrap;display:inline-flex;align-items:center;gap:6px;height:30px;padding:0 8px;border-radius:6px;color:var(--fg2);font-size:13px}\n"
            + ".cbar .ib:hover{background:var(--bg3);color:var(--fg)}\n"
            + ".cbar .hint{color:var(--muted);font-size:12px;margin-left:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;min-width:0}\n"
            + ".cbar .sp{flex:1}\n"
            + ".send{height:32px;padding:0 14px;border-radius:8px;background:var(--brand);color:#fff;font-weight:600;display:inline-flex;align-items:center;gap:6px}\n"
            + ".send:hover{background:var(--brand-d)}\n"
            + ".composer.note .send{background:#a37f00}\n"
            + ".canned{position:absolute;left:8px;right:8px;bottom:100%;margin-bottom:6px;background:#fff;border:1px solid var(--line);border-radius:10px;box-shadow:var(--pop);padding:5px;max-height:240px;overflow:auto;z-index:5}\n"
            + ".canned .mi{display:block;width:100%;text-align:left;padding:7px 10px;border-radius:6px}\n"
            + ".canned .mi.on,.canned .mi:hover{background:var(--brand-l)}\n"
            + ".canned .mi b{font-weight:600;margin-right:8px}.canned .mi span{color:var(--fg2)}\n"
            + ".canned .mh{display:flex;justify-content:space-between;padding:4px 10px;font-size:11px;color:var(--muted);text-transform:uppercase;letter-spacing:.06em}\n"
            + ".qr{padding:10px 14px;border-top:1px solid var(--line);display:grid;gap:8px}\n"
            + ".qr input{height:32px;border:1px solid var(--line);border-radius:7px;padding:0 10px;outline:none}\n"
            + ".qr input:focus{border-color:var(--brand)}\n"
            + ".qr .qa{display:flex;gap:8px;justify-content:flex-end}\n"
            + ".btn2{height:30px;padding:0 12px;border-radius:7px;border:1px solid var(--line);background:#fff;font-weight:500}\n"
            + ".err{color:var(--bad);font-size:12px;padding:0 14px 8px}\n"
            + ".side{border-left:1px solid var(--line);overflow-y:auto;background:#fff;min-width:0}\n"
            + ".vh{padding:22px 18px 16px;text-align:center;border-bottom:1px solid var(--line)}\n"
            + ".vh .av{width:56px;height:56px;font-size:20px;margin-bottom:8px}\n"
            + ".vh b{display:block;font-size:15px;overflow-wrap:anywhere}\n"
            + ".vh small{display:block;color:var(--muted);overflow-wrap:anywhere}\n"
            + ".sec{padding:14px 18px;border-bottom:1px solid var(--line)}\n"
            + ".sec h4{margin:0 0 10px;font-size:11px;text-transform:uppercase;letter-spacing:.08em;color:var(--muted);font-weight:600}\n"
            + ".kv{display:grid;grid-template-columns:84px minmax(0,1fr);gap:7px 10px;font-size:13px}\n"
            + ".kv dt{color:var(--muted)}\n"
            + ".kv dd{margin:0;overflow-wrap:anywhere;color:var(--fg)}\n"
            + ".tags{display:flex;flex-wrap:wrap;gap:6px;align-items:center}\n"
            + ".tags .tag{display:inline-flex;align-items:center;gap:4px;max-width:none;font-size:12px;padding:3px 4px 3px 9px}\n"
            + ".tags .tag button{width:16px;height:16px;border-radius:50%;display:grid;place-items:center;color:var(--muted)}\n"
            + ".tags .tag button:hover{background:#dfe3ea;color:var(--fg)}\n"
            + ".tags input{border:1px dashed var(--line);border-radius:999px;padding:3px 10px;font-size:12px;width:110px;outline:none}\n"
            + ".tags input:focus{border-style:solid;border-color:var(--brand)}\n"
            + ".seg{display:inline-flex;border:1px solid var(--line);border-radius:8px;overflow:hidden}\n"
            + ".seg button{white-space:nowrap;padding:4px 9px;font-size:12px;border-left:1px solid var(--line)}\n"
            + ".seg button:first-child{border-left:0}\n"
            + ".seg button.on{background:var(--brand-l);color:var(--brand);font-weight:600}\n"
            + ".hist{display:block;width:100%;text-align:left;padding:8px 10px;border-radius:8px;border:1px solid var(--line);margin-bottom:6px}\n"
            + ".hist:hover{border-color:#c5d6f8;background:var(--brand-l)}\n"
            + ".hist .l1{display:flex;justify-content:space-between;gap:6px;font-size:12px;color:var(--muted)}\n"
            + ".hist .pv{font-size:13px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n"
            + ".toast{position:fixed;left:50%;bottom:22px;transform:translateX(-50%);background:#151b2b;color:#fff;padding:9px 16px;border-radius:8px;font-size:13px;box-shadow:var(--pop);z-index:60}\n"
            + ".sidetoggle{display:none}\n"
            + "@media (max-width:1280px){body.app{grid-template-columns:200px 300px minmax(0,1fr)}.side{display:none;position:fixed;right:0;top:0;bottom:0;width:300px;z-index:40;box-shadow:var(--pop)}body.showside .side{display:block}.sidetoggle{display:inline-flex}}\n"
            + "@media (max-width:1000px){body.app{grid-template-columns:60px 280px minmax(0,1fr)}.rail .brand span,.rail h6,.view .vl,.aisw .t,.me .nm{display:none}.view{justify-content:center;position:relative}.view .n{position:absolute;top:2px;right:4px;font-size:10px}.aisw{justify-content:center;padding:10px 4px}.aisw svg{display:none}.me{flex-direction:column}.me button{display:block;font-size:11px}.tb .lbl{display:none}}\n"
            + ".login{min-height:100vh;display:grid;place-items:center;background:linear-gradient(160deg,#f3f6fc,#e9eef8)}\n"
            + ".login form{width:min(380px,calc(100% - 32px));background:#fff;border:1px solid var(--line);border-radius:14px;box-shadow:var(--pop);padding:30px 28px;display:grid;gap:16px}\n"
            + ".login .logo{width:40px;height:40px;border-radius:10px;background:var(--brand);color:#fff;display:grid;place-items:center}\n"
            + ".login h1{margin:0;font-size:20px}\n"
            + ".login p{margin:-8px 0 0;color:var(--muted)}\n"
            + ".login label{display:grid;gap:6px;font-weight:500;font-size:13px}\n"
            + ".login input{height:40px;border:1px solid var(--line);border-radius:8px;padding:0 12px;outline:none}\n"
            + ".login input:focus{border-color:var(--brand);box-shadow:0 0 0 3px var(--brand-l)}\n"
            + ".login button{height:40px;border-radius:8px;background:var(--brand);color:#fff;font-weight:600}\n"
            + ".login .error{background:#fdecec;color:#b42318;padding:8px 12px;border-radius:8px;font-size:13px}\n";
    static final String ADMIN_CSS = ADMIN_CSS_0;
    private static final String WIDGET_CSS_0 = "body.w{display:flex;flex-direction:column;height:100vh;overflow:hidden;background:var(--bg2)}\n"
            + ".wh{background:linear-gradient(135deg,rgba(255,255,255,.1),rgba(0,0,0,.14)),var(--brand);color:#fff;padding:14px 14px 14px 16px;display:flex;align-items:center;gap:11px;flex:none}\n"
            + ".wh .av{width:38px;height:38px;font-size:14px;box-shadow:0 0 0 2px rgba(255,255,255,.35)}\n"
            + ".wh .tx{flex:1;min-width:0}\n"
            + ".wh b{display:block;font-size:15px;font-weight:650;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n"
            + ".wh small{display:flex;align-items:center;gap:6px;font-size:12px;opacity:.92;overflow:hidden;white-space:nowrap}\n"
            + ".wh small .ai-badge{background:#fff;color:var(--bot)}\n"
            + ".wh .ol{width:7px;height:7px;border-radius:50%;background:#4ade80;flex:none}\n"
            + ".wh .x{width:32px;height:32px;border-radius:8px;display:grid;place-items:center;color:#fff;opacity:.85}\n"
            + ".wh .x:hover{background:rgba(255,255,255,.15);opacity:1}\n"
            + ".human{flex:none;display:flex;align-items:center;gap:8px;padding:8px 14px;background:#fff;border-bottom:1px solid var(--line);font-size:13px;color:var(--fg2)}\n"
            + ".human span{flex:1}\n"
            + ".human button{color:var(--brand);font-weight:600;padding:4px 8px;border-radius:6px}\n"
            + ".human button:hover{background:var(--brand-l)}\n"
            + "#log{flex:1;overflow-y:auto;padding:14px 14px 6px}\n"
            + ".day{text-align:center;margin:10px 0;font-size:11px;color:var(--muted);font-weight:500}\n"
            + ".grp{display:flex;gap:8px;margin:10px 0;align-items:flex-end}\n"
            + ".grp.me{justify-content:flex-end}\n"
            + ".grp .av{width:28px;height:28px;font-size:11px}\n"
            + ".grp .stack{display:flex;flex-direction:column;align-items:flex-start;gap:3px;max-width:78%;min-width:0}\n"
            + ".grp.me .stack{align-items:flex-end}\n"
            + ".nmline{font-size:11px;color:var(--muted);margin:0 4px 1px;display:flex;align-items:center;gap:5px}\n"
            + ".nmline b{color:var(--fg2);font-weight:600}\n"
            + ".bub{display:inline-block;max-width:100%;padding:8px 12px;border-radius:14px;background:#fff;color:var(--fg);border:1px solid var(--line);min-width:0}\n"
            + ".grp:not(.me) .bub{border-bottom-left-radius:4px}\n"
            + ".grp.me .bub{background:var(--brand);color:#fff;border-color:var(--brand);border-bottom-right-radius:4px}\n"
            + ".grp.bot .bub{background:var(--bot-l);border-color:#e2d6fc;color:#2e1065}\n"
            + ".grp.me .bub a{color:inherit}\n"
            + ".bub.media{padding:3px;background:transparent!important;border:0!important}\n"
            + ".meta{font-size:11px;color:var(--muted);margin:1px 4px 0;display:flex;gap:4px;align-items:center}\n"
            + ".evt{text-align:center;margin:12px 20px;color:var(--muted);font-size:12px}\n"
            + ".typing{display:flex;align-items:center;gap:8px;margin:8px 0 4px;color:var(--muted);font-size:12px}\n"
            + ".typing .bub{padding:10px 12px;color:var(--fg2)}\n"
            + ".emailbar{flex:none;margin:0 12px 8px;background:#fff;border:1px solid var(--line);border-radius:12px;padding:10px 12px;box-shadow:var(--shadow)}\n"
            + ".emailbar p{margin:0 0 8px;font-size:13px;color:var(--fg2);display:flex;gap:8px;align-items:flex-start}\n"
            + ".emailbar p span{flex:1}\n"
            + ".emailbar p button{color:var(--muted)}\n"
            + ".emailbar form{display:flex;gap:6px}\n"
            + ".emailbar input{flex:1;min-width:0;height:34px;border:1px solid var(--line);border-radius:8px;padding:0 10px;outline:none}\n"
            + ".emailbar input:focus{border-color:var(--brand)}\n"
            + ".emailbar form button{height:34px;padding:0 12px;border-radius:8px;background:var(--brand);color:#fff;font-weight:600}\n"
            + ".emailbar .err{color:var(--bad);font-size:12px;margin-top:5px}\n"
            + ".mailchip{flex:none;align-self:center;margin:0 0 6px;display:inline-flex;align-items:center;gap:6px;font-size:12px;color:var(--fg2);background:#fff;border:1px solid var(--line);border-radius:999px;padding:4px 10px}\n"
            + ".mailchip:hover{border-color:var(--brand);color:var(--brand)}\n"
            + ".wc{flex:none;background:#fff;border-top:1px solid var(--line);padding:8px 8px 8px 12px;display:flex;align-items:flex-end;gap:4px}\n"
            + ".wc textarea{flex:1;border:0;outline:none;resize:none;padding:8px 2px;max-height:120px;line-height:1.4;background:transparent}\n"
            + ".wc .ib{width:34px;height:34px;border-radius:8px;display:grid;place-items:center;color:var(--muted)}\n"
            + ".wc .ib:hover{background:var(--bg3);color:var(--fg)}\n"
            + ".wc .sb{width:34px;height:34px;border-radius:50%;display:grid;place-items:center;background:var(--brand);color:#fff}\n"
            + ".wc .sb:disabled{background:#c9d3e3;opacity:1}\n"
            + ".foot{flex:none;text-align:center;font-size:11px;color:var(--muted);padding:0 0 6px;background:#fff}\n"
            + ".foot button{color:var(--muted);text-decoration:underline}\n"
            + ".werr{flex:none;color:var(--bad);font-size:12px;padding:4px 14px;background:#fff}\n";
    static final String WIDGET_CSS = WIDGET_CSS_0;
    private static final String SHARED_JS_0 = "function el(tag,cls,text){var e=document.createElement(tag);if(cls)e.className=cls;if(text!=null)e.textContent=String(text);return e;}\n"
            + "function add(p){for(var i=1;i<arguments.length;i++){var c=arguments[i];if(c!=null&&c!==false)p.appendChild(typeof c==='string'?document.createTextNode(c):c);}return p;}\n"
            + "var ICONS={search:'M11 4a7 7 0 1 0 4.2 12.6l4.1 4.1 1.4-1.4-4.1-4.1A7 7 0 0 0 11 4zm0 2a5 5 0 1 1 0 10 5 5 0 0 1 0-10z',\n"
            + "clip:'M16.5 6.5v9.6a4.5 4.5 0 0 1-9 0V5.6a3 3 0 0 1 6 0v9.9a1.5 1.5 0 0 1-3 0V6.5H9v9a3 3 0 0 0 6 0V5.6a4.5 4.5 0 0 0-9 0v10.5a6 6 0 0 0 12 0V6.5z',\n"
            + "send:'M3.4 20.4 21 12 3.4 3.6 3.4 10l12.6 2-12.6 2z',\n"
            + "check:'M9 16.2 4.8 12l-1.4 1.4L9 19 21 7l-1.4-1.4z',\n"
            + "x:'M19 6.4 17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z',\n"
            + "inbox:'M19 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zm0 12h-4a3 3 0 0 1-6 0H5V5h14z',\n"
            + "user:'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm0 2c-2.7 0-8 1.3-8 4v2h16v-2c0-2.7-5.3-4-8-4z',\n"
            + "users:'M16 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6zm-8 0a3 3 0 1 0 0-6 3 3 0 0 0 0 6zm0 2c-2.3 0-7 1.2-7 3.5V19h14v-2.5C15 14.2 10.3 13 8 13zm8 0c-.3 0-.6 0-1 .1 1.2.8 2 2 2 3.4V19h6v-2.5c0-2.3-4.7-3.5-7-3.5z',\n"
            + "clock:'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 18a8 8 0 1 1 0-16 8 8 0 0 1 0 16zm.5-13H11v6l5.2 3.2.8-1.3-4.5-2.7z',\n"
            + "done:'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-2 15-5-5 1.4-1.4 3.6 3.6 7.6-7.6L19 8z',\n"
            + "flag:'M14.4 6 14 4H5v17h2v-7h5.6l.4 2h7V6z',\n"
            + "bolt:'M7 2v11h3v9l7-12h-4l4-8z',\n"
            + "globe:'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm6.9 6h-3a15.7 15.7 0 0 0-1.4-3.6A8 8 0 0 1 18.9 8zM12 4c.8 1.2 1.5 2.5 1.9 4h-3.8c.4-1.5 1.1-2.8 1.9-4zM4.3 14a8.2 8.2 0 0 1 0-4h3.4a16.5 16.5 0 0 0 0 4zm.8 2h3c.3 1.3.8 2.5 1.4 3.6A8 8 0 0 1 5.1 16zm3-8h-3a8 8 0 0 1 4.3-3.6C8.9 5.5 8.4 6.7 8.1 8zM12 20c-.8-1.2-1.5-2.5-1.9-4h3.8c-.4 1.5-1.1 2.8-1.9 4zm2.3-6H9.7a14.7 14.7 0 0 1 0-4h4.6a14.7 14.7 0 0 1 0 4zm.3 5.6c.6-1.1 1.1-2.3 1.4-3.6h3a8 8 0 0 1-4.4 3.6zm1.8-5.6a16.5 16.5 0 0 0 0-4h3.4a8.2 8.2 0 0 1 0 4z',\n"
            + "phone:'M16 1H8a2.5 2.5 0 0 0-2.5 2.5v17A2.5 2.5 0 0 0 8 23h8a2.5 2.5 0 0 0 2.5-2.5v-17A2.5 2.5 0 0 0 16 1zm-4 21a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm4.5-4h-9V4h9z',\n"
            + "doc:'M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zm4 18H6V4h7v5h5z',\n"
            + "note:'M3 17.2V21h3.8l11-11-3.8-3.8zM20.7 7a1 1 0 0 0 0-1.4l-2.3-2.3a1 1 0 0 0-1.4 0l-1.8 1.8 3.8 3.8z',\n"
            + "list:'M3 13h2v-2H3zm0 4h2v-2H3zm0-8h2V7H3zm4 4h14v-2H7zm0 4h14v-2H7zM7 7v2h14V7z',\n"
            + "reply:'M10 9V5l-7 7 7 7v-4.1c5 0 8.5 1.6 11 5.1-1-5-4-10-11-11z',\n"
            + "warn:'M1 21h22L12 2zm12-3h-2v-2h2zm0-4h-2v-4h2z',\n"
            + "chev:'M7 10l5 5 5-5z',\n"
            + "panel:'M3 5v14h18V5zm16 12h-5V7h5z',\n"
            + "out:'M10 17v-3H3v-4h7V7l5 5zm9-14H11v2h8v14h-8v2h8a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2z',\n"
            + "chat:'M20 2H4a2 2 0 0 0-2 2v18l4-4h14a2 2 0 0 0 2-2V4a2 2 0 0 0-2-2z',\n"
            + "spark:'M12 2l2.4 6.6L21 11l-6.6 2.4L12 20l-2.4-6.6L3 11l6.6-2.4z',\n"
            + "mail:'M20 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2zm0 4-8 5-8-5V6l8 5 8-5z'};\n"
            + "function icon(n,s){var ns='http://www.w3.org/2000/svg',v=document.createElementNS(ns,'svg');s=s||16;v.setAttribute('width',s);v.setAttribute('height',s);v.setAttribute('viewBox','0 0 24 24');v.setAttribute('fill','currentColor');v.setAttribute('aria-hidden','true');var p=document.createElementNS(ns,'path');p.setAttribute('d',ICONS[n]);v.appendChild(p);return v;}\n"
            + "var PALETTE=['#1d6cf2','#0f9d8a','#e0592a','#c2338a','#5b5bd6','#2f8f3a','#b7791f','#0e7490','#9333ea','#d03a52'];\n"
            + "function colorFor(s){var h=0;s=String(s||'?');for(var i=0;i<s.length;i++){h=(h*31+s.charCodeAt(i))|0;}return PALETTE[Math.abs(h)%PALETTE.length];}\n"
            + "function initials(s){s=String(s||'').replace(/@.*/,'').trim();if(!s)return '?';var p=s.split(/[\\s._-]+/).filter(function(x){return x;});return ((p[0]||'?').charAt(0)+(p.length>1?p[p.length-1].charAt(0):'')).toUpperCase();}\n"
            + "function avatar(name,size,color){var a=el('span','av',initials(name));size=size||32;a.style.width=a.style.height=size+'px';a.style.fontSize=Math.round(size*.38)+'px';a.style.background=color||colorFor(name);a.title=name||'';return a;}\n"
            + "function botAvatar(size){var a=el('span','av');size=size||32;a.style.width=a.style.height=size+'px';a.style.background='linear-gradient(135deg,#8b5cf6,#6d28d9)';a.appendChild(icon('spark',Math.round(size*.55)));return a;}\n"
            + "function pad(n){return (n<10?'0':'')+n;}\n"
            + "function hhmm(t){var d=new Date(t);return pad(d.getHours())+':'+pad(d.getMinutes());}\n"
            + "var DAYS=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'],MONTHS=['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];\n"
            + "function dayLabel(t){var d=new Date(t),n=new Date();var a=new Date(d.getFullYear(),d.getMonth(),d.getDate()).getTime(),b=new Date(n.getFullYear(),n.getMonth(),n.getDate()).getTime();var diff=Math.round((b-a)/864e5);if(diff===0)return 'Today';if(diff===1)return 'Yesterday';if(diff<7)return DAYS[d.getDay()];return MONTHS[d.getMonth()]+' '+d.getDate()+(d.getFullYear()!==n.getFullYear()?', '+d.getFullYear():'');}\n"
            + "function rel(t){if(!t)return '';var s=(Date.now()-t)/1000;if(s<45)return 'now';if(s<3600)return Math.round(s/60)+'m';if(s<86400)return Math.round(s/3600)+'h';if(s<7*86400)return Math.round(s/86400)+'d';var d=new Date(t);return MONTHS[d.getMonth()]+' '+d.getDate();}\n"
            + "function size(n){n=+n||0;if(n<1024)return n+' B';if(n<1048576)return (n/1024).toFixed(n<10240?1:0)+' KB';return (n/1048576).toFixed(1)+' MB';}\n"
            + "function safeUrl(u){u=String(u||'');return /^https?:\\/\\//i.test(u)?u:null;}\n"
            + "function asciiName(n){return String(n||'file').replace(/[^\\x20-\\x7e]/g,'_').slice(0,120);}\n"
            + "function payloadNodes(m,base,onChoice){var p=m.payload,out=[];if(!p||!p.type)return out;\n"
            + " if(p.type==='file'&&p.id){var url=base+'/files/'+encodeURIComponent(p.id);if(/^image\\/(png|jpe?g|gif|webp)$/i.test(p.mime||'')){var a=el('a','thumb');a.href=url;a.target='_blank';a.rel='noopener';var im=el('img');im.src=url;im.alt=p.name||'image';im.loading='lazy';a.appendChild(im);out.push(a);}\n"
            + "  else{var f=el('a','file');f.href=url;f.target='_blank';f.rel='noopener';var fi=el('span','fi');fi.appendChild(icon('doc',18));var t=el('span');t.style.minWidth='0';add(t,el('b',null,p.name||'file'),el('small',null,size(p.size)));add(f,fi,t);out.push(f);}}\n"
            + " else if(p.type==='choices'&&p.options&&p.options.length){var c=el('div','chips');p.options.forEach(function(o){var b=el('button','chip',o);b.type='button';if(onChoice){b.onclick=function(){onChoice(o,c,b);};}else{b.disabled=true;}c.appendChild(b);});out.push(c);}\n"
            + " else if(p.type==='card'){var k=el('div','card');if(p.title)k.appendChild(el('div','ct',p.title));if(p.body)k.appendChild(el('div','cb',p.body));var u=safeUrl(p.url);if(u){var l=el('a',null,p.button||'Open');l.href=u;l.target='_blank';l.rel='noopener noreferrer';k.appendChild(l);}out.push(k);}\n"
            + " return out;}\n"
            + "function isEvent(m){return m.author==='system'||(m.payload&&m.payload.type==='event');}\n";
    static final String SHARED_JS = SHARED_JS_0;
    private static final String ADMIN_JS_0 = "var cfg=JSON.parse(document.getElementById('cn1cfg').textContent);\n"
            + "var API=cfg.prefix+'/agent/';\n"
            + "var VIEWS=[['open','Open','inbox'],['mine','Mine','user'],['unassigned','Unassigned','users'],['snoozed','Snoozed','clock'],['resolved','Resolved','done']];\n"
            + "var S={view:'open',q:'',list:[],counts:{},agents:[],assistant:false,assistantConfigured:false,sel:null,conv:null,msgs:[],last:0,es:null,draft:null,mode:'reply',sending:false,typingAt:0,typingTimer:0,loadedAt:Date.now(),unread:0};\n"
            + "var $=function(id){return document.getElementById(id);};\n"
            + "function api(method,path,body,file){var h={'X-Support-Csrf':cfg.csrf},o={method:method,headers:h,credentials:'same-origin'};\n"
            + " if(file){o.body=file;h['X-File-Name']=asciiName(file.name);h['Content-Type']='application/octet-stream';}else if(body!==undefined){o.body=JSON.stringify(body);h['Content-Type']='application/json';}\n"
            + " return fetch(API+path,o).then(function(r){if(r.status===401){location.reload();throw new Error('Signed out');}\n"
            + "  return r.text().then(function(t){var j={};try{j=t?JSON.parse(t):{};}catch(e){j={error:t};}if(!r.ok)throw new Error(j.error||('Request failed ('+r.status+')'));return j;});});}\n"
            + "function toast(msg){var t=el('div','toast',msg);document.body.appendChild(t);setTimeout(function(){t.remove();},2600);}\n"
            + "function who(c){return c.name||c.email||('Visitor '+String(c.visitorId||c.id||'').slice(0,6));}\n"
            + "function statusOf(c){if(c.status==='closed')return ['resolved','Resolved'];if(c.snoozedUntil)return ['snoozed','Snoozed'];if(c.status==='pending')return ['pending','Waiting'];if(!c.human)return ['ai','AI answering'];return ['open','Open'];}\n"
            + "// ---------------------------------------------------------------- rail\n"
            + "function renderRail(){var nav=$('views');nav.textContent='';VIEWS.forEach(function(v){var b=el('button','view'+(S.view===v[0]?' on':''));b.type='button';var n=S.counts[v[0]];\n"
            + " add(b,icon(v[2],17),el('span','vl',v[1]),n!=null?el('span','n'+((v[0]==='mine'||v[0]==='unassigned')&&n>0?' hot':''),String(n)):null);b.title=v[1];b.onclick=function(){S.view=v[0];loadList();renderRail();};nav.appendChild(b);});\n"
            + " var ai=$('aisw');ai.hidden=!S.assistantConfigured;if(S.assistantConfigured){ai.textContent='';var tg=el('span','tog'+(S.assistant?' on':''));var t=el('span','t',S.assistant?'AI assistant on':'AI assistant off');t.appendChild(el('small',null,S.assistant?'Answers new chats first':'People answer every chat'));add(ai,icon('spark',17),t,tg);ai.title='Turn the AI assistant '+(S.assistant?'off':'on')+' for every conversation';}\n"
            + " $('listTitle').firstChild.nodeValue=VIEWS.filter(function(v){return v[0]===S.view;})[0][1]+' ';}\n"
            + "$('aisw').onclick=function(){api('POST','settings',{assistant:!S.assistant}).then(function(r){S.assistant=!!r.assistant;renderRail();toast(S.assistant?'AI assistant is on':'AI assistant is off');if(S.sel)openConv(S.sel,true);}).catch(function(e){toast(e.message);});};\n"
            + "// ---------------------------------------------------------------- list\n"
            + "var listSeq=0;\n"
            + "function loadList(){var seq=++listSeq;return api('GET','conversations?view='+S.view+(S.q?'&q='+encodeURIComponent(S.q):'')).then(function(r){if(seq!==listSeq)return;S.list=r.conversations||[];S.counts=r.counts||{};S.agents=r.agents||[];S.assistant=!!r.assistant;S.assistantConfigured=!!r.assistantConfigured;\n"
            + " renderRail();renderList();updateTitle();if(!S.sel&&S.list.length&&window.innerWidth>700&&!S.autoOpened){S.autoOpened=true;var hm=/^#c=([A-Za-z0-9_-]+)/.exec(location.hash);openConv(hm?hm[1]:S.list[0].id);}\n"
            + " if(S.conv){var s=S.list.filter(function(x){return x.id===S.conv.id;})[0];if(s&&s.updated!==S.conv.updated){refreshConv();}}}).catch(function(e){toast(e.message);});}\n"
            + "var listTimer=0;function loadListSoon(){clearTimeout(listTimer);listTimer=setTimeout(loadList,250);}\n"
            + "function renderList(){var box=$('rows');box.textContent='';$('listCount').textContent=S.list.length?String(S.list.length):'';\n"
            + " if(!S.list.length){var e=el('div','empty');var d=el('div');add(d,icon('inbox',40),el('b',null,S.q?'No matches':'All caught up'),el('span',null,S.q?'Try another search.':'Nothing in this view right now.'));e.appendChild(d);box.appendChild(e);return;}\n"
            + " S.list.forEach(function(c){var r=el('button','row'+(c.id===S.sel?' sel':'')+(c.unread>0?' unread':''));r.type='button';r.dataset.id=c.id;\n"
            + "  var av=avatar(who(c),40);var ch=el('span','ch');ch.title=c.channel==='web'?'Website':'App';ch.appendChild(icon(c.channel==='web'?'globe':'phone',11));av.appendChild(ch);\n"
            + "  var bd=el('div','bd');var l1=el('div','l1');add(l1,el('span','nm',who(c)),el('time',null,rel(c.updated)));if(c.updated)l1.lastChild.title=new Date(c.updated).toLocaleString();\n"
            + "  var typing=c.id===S.sel&&S.draft;var pv=el('div','pv'+(typing?' typing':''),typing?'typing\\u2026':(c.preview||'No messages yet'));\n"
            + "  var l3=el('div','l3');if(c.priority&&c.priority!=='normal'){var pr=el('span','pri '+c.priority);add(pr,icon('flag',11),c.priority==='urgent'?'Urgent':'High');l3.appendChild(pr);}\n"
            + "  if(!c.human&&c.status!=='closed'){var ab=el('span','ai-badge','AI');ab.title='The AI assistant is answering';l3.appendChild(ab);}\n"
            + "  (c.tags||[]).slice(0,3).forEach(function(t){l3.appendChild(el('span','tag',t));});l3.appendChild(el('span','sp'));\n"
            + "  if(c.unread>0)l3.appendChild(el('span','cnt',c.unread>99?'99+':String(c.unread)));\n"
            + "  if(c.assigned){var aa=avatar(c.assigned,18);aa.title='Assigned to '+c.assigned;l3.appendChild(aa);}\n"
            + "  add(bd,l1,pv,l3);add(r,av,bd);r.onclick=function(){openConv(c.id);};box.appendChild(r);});}\n"
            + "function updateTitle(){var n=0;S.list.forEach(function(c){n+=c.unread||0;});document.title=(n?'('+n+') ':'')+cfg.team+' inbox';}\n"
            + "var st;$('q').oninput=function(){var v=this.value;clearTimeout(st);st=setTimeout(function(){S.q=v.trim();loadList();},200);};\n"
            + "// ---------------------------------------------------------------- conversation\n"
            + "function openConv(id,keepScroll){if(S.sel!==id){closeStream();S.sel=id;S.msgs=[];S.last=0;S.draft=null;S.conv=null;renderConvShell(true);}\n"
            + " document.body.classList.remove('showside');\n"
            + " return api('GET','conversations/'+encodeURIComponent(id)).then(function(c){if(S.sel!==id)return;S.conv=c;S.msgs=c.messages||[];S.last=0;S.msgs.forEach(function(m){S.last=Math.max(S.last,m.id);});S.draft=c.draft||null;\n"
            + "  renderConvShell(false);renderMessages(true);renderSide();openStream();api('POST','conversations/'+encodeURIComponent(id)+'/read',{}).then(function(){var s=S.list.filter(function(x){return x.id===id;})[0];if(s){s.unread=0;renderList();updateTitle();}});\n"
            + "  renderList();}).catch(function(e){toast(e.message);});}\n"
            + "function refreshConv(){if(!S.sel)return;var id=S.sel;api('GET','conversations/'+encodeURIComponent(id)+'?after='+S.last).then(function(c){if(S.sel!==id)return;var msgs=c.messages||[];c.messages=null;S.conv=c;merge(msgs);renderHeader();renderSide();});}\n"
            + "function closeStream(){if(S.es){S.es.close();S.es=null;}}\n"
            + "function openStream(){closeStream();var id=S.sel;var es=new EventSource(API+'conversations/'+encodeURIComponent(id)+'/events?after='+S.last);S.es=es;\n"
            + " es.addEventListener('message',function(e){var m;try{m=JSON.parse(e.data);}catch(x){return;}if(S.sel!==id)return;merge([m]);if(m.author==='visitor'&&document.hidden)ping();if(m.author==='visitor'){api('POST','conversations/'+encodeURIComponent(id)+'/read',{}).catch(function(){});}\n"
            + "  if(isEvent(m))refreshConv();});\n"
            + " es.addEventListener('typing',function(e){var d;try{d=JSON.parse(e.data);}catch(x){return;}if(S.sel!==id)return;S.draft=d.draft||null;renderDraft();var r=document.querySelector('.row.sel .pv');if(r){r.className='pv'+(S.draft?' typing':'');var s=S.list.filter(function(x){return x.id===id;})[0];r.textContent=S.draft?'typing\\u2026':(s&&s.preview)||'';}});}\n"
            + "function merge(msgs){var added=false;msgs.forEach(function(m){if(m.id>S.last||!S.msgs.some(function(x){return x.id===m.id;})){if(S.msgs.some(function(x){return x.id===m.id;}))return;S.msgs.push(m);S.last=Math.max(S.last,m.id);added=true;if(m.author==='visitor')S.draft=null;}});if(added)renderMessages(false);}\n"
            + "function renderConvShell(loading){var c=$('conv');c.textContent='';if(!S.sel){var e=el('div','empty');var d=el('div');add(d,icon('chat',44),el('b',null,'No conversation selected'),el('span',null,'Pick a conversation from the list.'));e.appendChild(d);c.appendChild(e);$('side').textContent='';return;}\n"
            + " add(c,el('header','ch2'),el('div',null));c.firstChild.id='head';c.lastChild.id='log';\n"
            + " if(loading){$('log').appendChild(el('div','day','Loading\\u2026'));return;}\n"
            + " c.appendChild(composer());}\n"
            + "function renderHeader(){var h=$('head');if(!h||!S.conv)return;var c=S.conv;h.textContent='';var s=statusOf(c);\n"
            + " var w=el('div','who');var b=el('b');add(b,el('span',null,who(c)));var sub=[];if(c.email&&c.email!==who(c))sub.push(c.email);sub.push(c.channel==='web'?'Website':'App');if(c.source)sub.push(c.source);\n"
            + " var sm=el('small');add(sm,el('span','st '+s[0],s[1]),sub.join(' \\u00b7 '));add(w,b,sm);\n"
            + " var t=el('div','tools');\n"
            + " var asg=tb(c.assigned?null:'user',c.assigned||'Assign',c.assigned?'Assigned to '+c.assigned+'. Change the assignee':'Assign this conversation');if(c.assigned)asg.insertBefore(avatar(c.assigned,20),asg.firstChild);asg.appendChild(icon('chev',14));\n"
            + " asg.onclick=function(){var items=[{label:'Assign to me',icon:'user',fn:function(){act('assign',{agent:cfg.me},'Assigned to you');}}];if(S.agents.length)items.push('-','Agents');S.agents.forEach(function(a){items.push({label:a,av:a,check:a===c.assigned,fn:function(){act('assign',{agent:a},'Assigned to '+a);}});});if(c.assigned){items.push('-');items.push({label:'Unassign',icon:'x',fn:function(){act('unassign',{},'Unassigned');}});}menu(asg,items);};\n"
            + " t.appendChild(asg);\n"
            + " if(S.assistantConfigured&&c.status!=='closed'){var on=!!c.aiActive;var ai=tb('spark',on?'AI on':'AI paused',on?'The AI assistant answers this visitor. Click to take over':'People answer this conversation. Click to let the AI assistant answer');if(on)ai.classList.add('ai-on');\n"
            + "  ai.onclick=function(){act(on?'pause-assistant':'assistant',{},on?'AI assistant paused here':'AI assistant answers again');};t.appendChild(ai);}\n"
            + " var pr=tb('flag',null,'Priority: '+(c.priority||'normal'));if(c.priority==='urgent')pr.style.color='#c4262c';else if(c.priority==='high')pr.style.color='#b45d00';pr.classList.add('icon');\n"
            + " pr.onclick=function(){menu(pr,['Priority'].concat([['normal','Normal'],['high','High'],['urgent','Urgent']].map(function(p){return {label:p[1],check:(c.priority||'normal')===p[0],fn:function(){act('priority',{priority:p[0]},'Priority: '+p[1]);}};})));};t.appendChild(pr);\n"
            + " if(c.status!=='closed'){var sn=tb('clock',null,c.snoozedUntil?'Snoozed until '+new Date(c.snoozedUntil).toLocaleString():'Snooze');sn.classList.add('icon');if(c.snoozedUntil)sn.style.color='#4f46e5';\n"
            + "  sn.onclick=function(){var items=['Snooze until',{label:'In 1 hour',sub:hhmm(Date.now()+36e5),fn:function(){snooze(60);}},{label:'Tomorrow',sub:'9:00',fn:function(){snooze(until(1));}},{label:'Next week',sub:'Mon 9:00',fn:function(){snooze(until(8-((new Date().getDay()+6)%7+1)));}}];if(c.snoozedUntil){items.push('-',{label:'Unsnooze',icon:'x',fn:function(){act('snooze',{minutes:0},'Unsnoozed');}});}menu(sn,items);};t.appendChild(sn);\n"
            + "  var rs=tb('check','Resolve','Resolve (e)');rs.classList.add('primary');rs.onclick=resolve;t.appendChild(rs);}\n"
            + " else{var ro=tb('reply','Reopen','Reopen this conversation');ro.onclick=function(){act('reopen',{},'Reopened');};t.appendChild(ro);}\n"
            + " var sd=tb('panel',null,'Visitor details');sd.classList.add('icon','sidetoggle');sd.onclick=function(){document.body.classList.toggle('showside');};t.appendChild(sd);\n"
            + " add(h,avatar(who(c),38),w,t);}\n"
            + "function until(days){var d=new Date();d.setDate(d.getDate()+days);d.setHours(9,0,0,0);return Math.max(1,Math.round((d.getTime()-Date.now())/6e4));}\n"
            + "function snooze(m){act('snooze',{minutes:m},'Snoozed');}\n"
            + "function resolve(){if(S.conv&&S.conv.status!=='closed')act('close',{transcript:true},'Resolved');}\n"
            + "function tb(ic,label,title){var b=el('button','tb');b.type='button';if(ic)b.appendChild(icon(ic,15));if(label)b.appendChild(el('span','lbl',label));if(title){b.title=title;b.setAttribute('aria-label',title);}return b;}\n"
            + "function act(action,body,msg){var id=S.sel;return api('POST','conversations/'+encodeURIComponent(id)+'/'+action,body).then(function(){if(msg)toast(msg);refreshConv();loadList();}).catch(function(e){toast(e.message);});}\n"
            + "var openMenu=null;function closeMenu(){if(openMenu){openMenu.remove();openMenu=null;}}\n"
            + "function menu(anchor,items){closeMenu();var m=el('div','menu');m.setAttribute('role','menu');items.forEach(function(it){if(it==='-'){m.appendChild(el('hr'));return;}if(typeof it==='string'){m.appendChild(el('div','mh',it));return;}\n"
            + "  var b=el('button','mi');b.type='button';b.setAttribute('role','menuitem');if(it.av)b.appendChild(avatar(it.av,20));else if(it.icon)b.appendChild(icon(it.icon,15));b.appendChild(el('span',null,it.label));if(it.sub)b.appendChild(el('small',null,it.sub));if(it.check){var k=el('span','ck');k.appendChild(icon('check',15));b.appendChild(k);}\n"
            + "  b.onclick=function(){closeMenu();it.fn();};m.appendChild(b);});document.body.appendChild(m);var r=anchor.getBoundingClientRect();var left=Math.min(r.left,window.innerWidth-m.offsetWidth-8);m.style.left=Math.max(8,left)+'px';m.style.top=(r.bottom+6)+'px';openMenu=m;var f=m.querySelector('.mi');if(f)f.focus();}\n"
            + "document.addEventListener('mousedown',function(e){if(openMenu&&!openMenu.contains(e.target))closeMenu();});\n"
            + "// ---------------------------------------------------------------- messages\n"
            + "function renderMessages(jump){var log=$('log');if(!log||!S.conv)return;renderHeader();var near=log.scrollHeight-log.scrollTop-log.clientHeight<120;log.textContent='';\n"
            + " var base=API+'conversations/'+encodeURIComponent(S.sel);var lastDay='',prev=null,grp=null;var lastOut=null;\n"
            + " S.msgs.forEach(function(m){if(m.author==='agent'||m.author==='bot')lastOut=m;});\n"
            + " S.msgs.forEach(function(m){var day=dayLabel(m.time);if(day!==lastDay){log.appendChild(el('div','day',day));lastDay=day;prev=null;}\n"
            + "  if(isEvent(m)){var e=el('div','evt');var sp=el('span',null,m.text);sp.title=new Date(m.time).toLocaleString();e.appendChild(sp);log.appendChild(e);prev=null;return;}\n"
            + "  if(m.author==='note'){var n=el('div','note');var nh=el('div','nh');add(nh,icon('note',13),'Internal note',el('small',null,(m.name||'')+' \\u00b7 '+hhmm(m.time)));add(n,nh,el('div','text',m.text));log.appendChild(n);prev=null;return;}\n"
            + "  var side=m.author==='visitor'?'in':'out';var same=prev&&prev.author===m.author&&prev.name===m.name&&m.time-prev.time<300000;\n"
            + "  if(!same){grp=el('div','grp '+side+(m.author==='bot'?' bot':''));var name=m.author==='visitor'?who(S.conv):(m.name||(m.author==='bot'?'AI assistant':'Agent'));\n"
            + "   grp.appendChild(m.author==='bot'?botAvatar(30):avatar(name,30));var stack=el('div','stack');var nl=el('div','nmline');nl.appendChild(el('b',null,name));if(m.author==='bot')nl.appendChild(el('span','ai-badge','AI'));nl.appendChild(el('span',null,hhmm(m.time)));stack.appendChild(nl);grp.appendChild(stack);log.appendChild(grp);}\n"
            + "  var st=grp.lastChild;var pn=payloadNodes(m,base,null);var media=m.payload&&m.payload.type==='file'&&!m.text;\n"
            + "  if((m.text&&!(m.payload&&m.payload.type==='card'))||!pn.length||m.payload.type==='file'){var bub=el('div','bub'+(m.payload&&m.payload.type==='file'?' media':''));if(m.text&&!(m.payload&&m.payload.type==='file'))bub.appendChild(el('div','text',m.text));if(m.payload&&m.payload.type!=='choices'&&m.payload.type!=='card')pn.forEach(function(x){bub.appendChild(x);});bub.title=new Date(m.time).toLocaleString();st.appendChild(bub);}\n"
            + "  if(m.payload&&(m.payload.type==='choices'||m.payload.type==='card'))pn.forEach(function(x){st.appendChild(x);});\n"
            + "  if(m.guard){var g=el('div','guard');add(g,icon('warn',13),'Prompt guard: '+m.guard);st.appendChild(g);}\n"
            + "  if(m===lastOut&&S.conv.visitorSeenAt&&S.conv.visitorSeenAt>=m.time){var sn=el('div','seen');add(sn,icon('check',12),'Seen');st.appendChild(sn);}\n"
            + "  prev=m;});\n"
            + " var dr=el('div');dr.id='draft';log.appendChild(dr);renderDraft(true);\n"
            + " if(jump||near){log.scrollTop=log.scrollHeight;[].forEach.call(log.querySelectorAll('img'),function(i){if(!i.complete)i.addEventListener('load',function(){log.scrollTop=log.scrollHeight;});});}}\n"
            + "function renderDraft(quiet){var d=$('draft');if(!d)return;d.textContent='';if(S.draft){var g=el('div','grp in');g.appendChild(avatar(who(S.conv||{}),30));var st=el('div','stack');var lb=el('div','draftlbl');var dots=el('span','dots');add(dots,el('i'),el('i'),el('i'));add(lb,dots,'typing\\u2026 (live preview, not sent yet)');add(st,lb,el('div','bub draft text',S.draft));g.appendChild(st);d.appendChild(g);}\n"
            + " var log=$('log');if(!quiet&&log&&log.scrollHeight-log.scrollTop-log.clientHeight<200)log.scrollTop=log.scrollHeight;}\n"
            + "// ---------------------------------------------------------------- composer\n"
            + "var CANNED_KEY='cn1support.canned';\n"
            + "var CANNED_DEFAULT=[['hi','Hi there! Thanks for reaching out. How can I help?'],['moment','Give me a moment while I look into this for you.'],['thanks','Thanks for your patience!'],['email','Could you share the email address on your account?'],['bye','Glad I could help. Have a great day!']];\n"
            + "function canned(){try{var c=JSON.parse(localStorage.getItem(CANNED_KEY)||'null');if(Array.isArray(c))return c;}catch(e){}return CANNED_DEFAULT;}\n"
            + "function composer(){var box=el('div','composer'+(S.mode==='note'?' note':''));box.id='composer';\n"
            + " var tabs=el('div','tabs');[['reply','Reply'],['note','Internal note']].forEach(function(t){var b=el('button',S.mode===t[0]?'on':'',t[1]);b.type='button';b.title=t[0]==='reply'?'Reply to the visitor (r)':'Only your team sees notes (n)';b.onclick=function(){setMode(t[0]);};tabs.appendChild(b);});\n"
            + " var ta=el('textarea');ta.id='reply';ta.rows=2;ta.placeholder=S.mode==='note'?'Write a note only your team can see\\u2026':'Reply to '+(S.conv?who(S.conv):'the visitor')+'\\u2026';ta.setAttribute('aria-label',S.mode==='note'?'Internal note':'Reply');\n"
            + " ta.oninput=function(){grow(ta);typing();cannedUpdate(ta);};ta.onkeydown=function(e){if(cannedKey(e,ta))return;if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing){e.preventDefault();send();}};\n"
            + " var bar=el('div','cbar');var fi=el('input');fi.type='file';fi.hidden=true;fi.onchange=function(){if(fi.files[0])upload(fi.files[0]);fi.value='';};\n"
            + " var at=el('button','ib');at.type='button';add(at,icon('clip',16),el('span','lbl','Attach'));at.title='Attach a file';at.onclick=function(){fi.click();};\n"
            + " var qr=el('button','ib');qr.type='button';add(qr,icon('list',16),el('span','lbl','Quick replies'));qr.title='Send buttons the visitor can tap';qr.onclick=quickReplies;\n"
            + " var sb=el('button','send');sb.type='button';sb.id='sendBtn';add(sb,S.mode==='note'?'Add note':'Send',icon('send',14));sb.onclick=send;\n"
            + " add(bar,fi,at,S.mode==='reply'?qr:null,el('span','hint',S.mode==='reply'?'Type / for saved replies':'Notes are never shown to the visitor'),el('span','sp'),sb);\n"
            + " add(box,tabs,ta,bar);var er=el('div','err');er.id='cerr';er.hidden=true;box.appendChild(er);return box;}\n"
            + "function grow(ta){ta.style.height='auto';ta.style.height=Math.min(220,ta.scrollHeight)+'px';}\n"
            + "function setMode(m){var ta=$('reply');var v=ta?ta.value:'';S.mode=m;var old=$('composer');if(!old)return;var n=composer();old.replaceWith(n);$('reply').value=v;grow($('reply'));$('reply').focus();}\n"
            + "function typing(){if(S.mode!=='reply'||!S.sel)return;var now=Date.now();if(now-S.typingAt>3000){S.typingAt=now;api('POST','conversations/'+encodeURIComponent(S.sel)+'/typing',{typing:true}).catch(function(){});}\n"
            + " clearTimeout(S.typingTimer);S.typingTimer=setTimeout(stopTyping,5000);}\n"
            + "function stopTyping(){clearTimeout(S.typingTimer);if(S.typingAt&&S.sel){S.typingAt=0;api('POST','conversations/'+encodeURIComponent(S.sel)+'/typing',{typing:false}).catch(function(){});}}\n"
            + "function busy(on,label){S.sending=on;var b=$('sendBtn');if(b){b.disabled=on;if(label)b.firstChild.nodeValue=label;}}\n"
            + "function err(msg){var e=$('cerr');if(e){e.hidden=!msg;e.textContent=msg||'';}}\n"
            + "function send(){var ta=$('reply');if(!ta||S.sending)return;var text=ta.value.trim();if(!text)return;var id=S.sel;var lbl=S.mode==='note'?'Add note':'Send';busy(true,'Sending\\u2026');err(null);\n"
            + " api('POST','conversations/'+encodeURIComponent(id)+'/messages',{text:text,internal:S.mode==='note'}).then(function(m){ta.value='';grow(ta);stopTyping();if(S.sel===id)merge([m]);loadListSoon();}).catch(function(e){err(e.message);}).then(function(){busy(false,lbl);});}\n"
            + "function upload(f){var id=S.sel;if(f.size>10*1024*1024){err('That file is larger than 10 MB.');return;}busy(true,'Uploading\\u2026');err(null);\n"
            + " api('POST','conversations/'+encodeURIComponent(id)+'/files',undefined,f).then(function(m){if(S.sel===id)merge([m]);loadListSoon();}).catch(function(e){err(e.message);}).then(function(){busy(false,S.mode==='note'?'Add note':'Send');});}\n"
            + "function quickReplies(){var box=$('composer');if(box.querySelector('.qr'))return;var ta=$('reply');var f=el('div','qr');var q=el('input');q.placeholder='Question (optional)';q.value=ta.value.trim();var o=el('input');o.placeholder='Options, separated by commas \\u2014 e.g. Billing, Bug report, Something else';\n"
            + " var a=el('div','qa');var c=el('button','btn2','Cancel');c.type='button';c.onclick=function(){f.remove();};var s=el('button','send','Send options');s.type='button';\n"
            + " s.onclick=function(){var opts=o.value.split(',').map(function(x){return x.trim();}).filter(function(x){return x;}).slice(0,8);if(!opts.length){o.focus();return;}var id=S.sel;s.disabled=true;\n"
            + "  api('POST','conversations/'+encodeURIComponent(id)+'/choices',{text:q.value.trim()||'Choose an option:',options:opts}).then(function(m){f.remove();ta.value='';grow(ta);if(S.sel===id)merge([m]);}).catch(function(e){s.disabled=false;err(e.message);});};\n"
            + " o.onkeydown=function(e){if(e.key==='Enter'){e.preventDefault();s.click();}};add(a,c,s);add(f,q,o,a);box.appendChild(f);o.focus();}\n"
            + "var cn={box:null,items:[],i:0};\n"
            + "function cannedUpdate(ta){var v=ta.value;if(cn.box){cn.box.remove();cn.box=null;}if(S.mode!=='reply'||v.charAt(0)!=='/'||v.indexOf('\\n')>=0)return;var k=v.slice(1).toLowerCase();\n"
            + " cn.items=canned().filter(function(c){return c[0].indexOf(k)===0||c[1].toLowerCase().indexOf(k)>=0;});cn.i=0;var b=el('div','canned');var h=el('div','mh');add(h,el('span',null,'Saved replies'),el('span',null,'\\u2191\\u2193 pick \\u00b7 Enter insert'));b.appendChild(h);\n"
            + " if(!cn.items.length){b.appendChild(el('div','mi','No saved reply matches. Type \"/save name\" to save the text after it.'));}\n"
            + " cn.items.forEach(function(c,i){var m=el('button','mi'+(i===0?' on':''));m.type='button';add(m,el('b',null,'/'+c[0]),el('span',null,c[1]));m.onmousedown=function(e){e.preventDefault();pick(i);};b.appendChild(m);});\n"
            + " $('composer').appendChild(b);cn.box=b;}\n"
            + "function pick(i){var ta=$('reply');var c=cn.items[i];if(!c)return;ta.value=c[1];if(cn.box){cn.box.remove();cn.box=null;}grow(ta);ta.focus();}\n"
            + "function cannedKey(e,ta){var v=ta.value;if(e.key==='Enter'&&!e.shiftKey&&/^\\/save\\s+\\S+\\s+\\S/.test(v)){e.preventDefault();var m=v.match(/^\\/save\\s+(\\S+)\\s+([\\s\\S]+)$/);var list=canned().filter(function(c){return c[0]!==m[1].toLowerCase();});list.push([m[1].toLowerCase(),m[2].trim()]);try{localStorage.setItem(CANNED_KEY,JSON.stringify(list));}catch(x){}ta.value='';if(cn.box){cn.box.remove();cn.box=null;}toast('Saved /'+m[1].toLowerCase());return true;}\n"
            + " if(!cn.box||!cn.items.length)return false;var rows=cn.box.querySelectorAll('.mi');\n"
            + " if(e.key==='ArrowDown'||e.key==='ArrowUp'){e.preventDefault();rows[cn.i].classList.remove('on');cn.i=(cn.i+(e.key==='ArrowDown'?1:cn.items.length-1))%cn.items.length;rows[cn.i].classList.add('on');return true;}\n"
            + " if(e.key==='Enter'||e.key==='Tab'){e.preventDefault();pick(cn.i);return true;}if(e.key==='Escape'){cn.box.remove();cn.box=null;return true;}return false;}\n"
            + "// ---------------------------------------------------------------- side\n";
    private static final String ADMIN_JS_1 = "var LABELS={email:'Email',page:'Page',title:'Page title',referrer:'Referrer',app:'App',appVersion:'App version',platform:'Platform',os:'OS',device:'Device',screen:'Screen',currentScreen:'Current screen',locale:'Locale',language:'Language',timezone:'Time zone',userAgent:'Browser',reason:'Reason'};\n"
            + "var ORDER=['page','title','referrer','app','appVersion','platform','os','device','screen','currentScreen','locale','language','timezone','reason','userAgent'];\n"
            + "function renderSide(){var s=$('side');s.textContent='';var c=S.conv;if(!c)return;\n"
            + " var vh=el('div','vh');var av=avatar(who(c),56);var online=c.visitorSeenAt&&Date.now()-c.visitorSeenAt<60000;if(online){var dt=el('span','dot');dt.title='Online now';av.appendChild(dt);}\n"
            + " add(vh,av,el('b',null,who(c)),el('small',null,c.email||'No email yet'),el('small',null,online?'Online now':(c.visitorSeenAt?'Last seen '+rel(c.visitorSeenAt)+(rel(c.visitorSeenAt)==='now'?'':' ago'):'')));s.appendChild(vh);\n"
            + " var cs=el('div','sec');cs.appendChild(el('h4',null,'Conversation'));var kv=el('dl','kv');var stt=statusOf(c);\n"
            + " kvRow(kv,'Status',el('span','st '+stt[0],stt[1]));kvRow(kv,'Assignee',c.assigned||'Nobody');kvRow(kv,'Channel',c.channel==='web'?'Website':'App');\n"
            + " var seg=el('div','seg');[['normal','Normal'],['high','High'],['urgent','Urgent']].forEach(function(p){var b=el('button',(c.priority||'normal')===p[0]?'on':'',p[1]);b.type='button';b.onclick=function(){act('priority',{priority:p[0]});};seg.appendChild(b);});kvRow(kv,'Priority',seg);\n"
            + " cs.appendChild(kv);var tg=el('div','tags');tg.style.marginTop='12px';(c.tags||[]).forEach(function(t){var x=el('span','tag',t);var rm=el('button');rm.type='button';rm.title='Remove tag '+t;rm.appendChild(icon('x',11));rm.onclick=function(){act('tag',{tag:t,add:false});};x.appendChild(rm);tg.appendChild(x);});\n"
            + " var ti=el('input');ti.placeholder='+ Add tag';ti.maxLength=40;ti.onkeydown=function(e){if(e.key==='Enter'&&ti.value.trim()){act('tag',{tag:ti.value.trim(),add:true});ti.value='';}};tg.appendChild(ti);cs.appendChild(tg);s.appendChild(cs);\n"
            + " var ctx=c.context||{};var keys=Object.keys(ctx);if(keys.length){var vs=el('div','sec');vs.appendChild(el('h4',null,c.channel==='web'?'Visitor':'Device'));var k2=el('dl','kv');\n"
            + "  ORDER.concat(keys.filter(function(k){return ORDER.indexOf(k)<0;}).sort()).forEach(function(k){if(ctx[k]==null||ctx[k]==='')return;var v=String(ctx[k]);var node=v;\n"
            + "   if((k==='page'||k==='referrer')&&safeUrl(v)){var a=el('a',null,v.replace(/^https?:\\/\\//i,''));a.href=v;a.target='_blank';a.rel='noopener noreferrer';node=a;}\n"
            + "   kvRow(k2,LABELS[k]||(k.charAt(0).toUpperCase()+k.slice(1)),node);});vs.appendChild(k2);s.appendChild(vs);}\n"
            + " var hs=el('div','sec');hs.appendChild(el('h4',null,'Previous conversations'));var hist=c.history||[];if(!hist.length)hs.appendChild(el('div','meta','None'));\n"
            + " hist.forEach(function(h){var b=el('button','hist');b.type='button';var l1=el('div','l1');var st=statusOf(h);add(l1,el('span',null,st[1]),el('span',null,rel(h.updated)));add(b,l1,el('div','pv',h.preview||'No messages'));b.onclick=function(){openConv(h.id);};hs.appendChild(b);});s.appendChild(hs);}\n"
            + "function kvRow(kv,k,v){var d=el('dd');if(typeof v==='string')d.textContent=v;else d.appendChild(v);add(kv,el('dt',null,k),d);}\n"
            + "// ---------------------------------------------------------------- live\n"
            + "var audio=null;function ping(){try{audio=audio||new (window.AudioContext||window.webkitAudioContext)();var o=audio.createOscillator(),g=audio.createGain();o.type='sine';o.frequency.value=880;g.gain.setValueAtTime(0.0001,audio.currentTime);g.gain.exponentialRampToValueAtTime(0.08,audio.currentTime+0.02);g.gain.exponentialRampToValueAtTime(0.0001,audio.currentTime+0.35);o.connect(g);g.connect(audio.destination);o.start();o.stop(audio.currentTime+0.4);}catch(e){}}\n"
            + "function firehose(){var es=new EventSource(API+'events');es.addEventListener('inbox',loadListSoon);\n"
            + " es.addEventListener('message',function(e){var m;try{m=JSON.parse(e.data);}catch(x){return;}if(m.author==='visitor'&&m.time>S.loadedAt&&(m.conversation!==S.sel||document.hidden))ping();});}\n"
            + "document.addEventListener('keydown',function(e){if(e.key==='Escape'){closeMenu();document.body.classList.remove('showside');}var t=e.target;if(e.metaKey||e.ctrlKey||e.altKey||(t&&(t.tagName==='INPUT'||t.tagName==='TEXTAREA'||t.isContentEditable)))return;\n"
            + " var i=-1;S.list.forEach(function(c,k){if(c.id===S.sel)i=k;});\n"
            + " if(e.key==='j'||e.key==='k'){var n=S.list[Math.max(0,Math.min(S.list.length-1,i+(e.key==='j'?1:-1)))];if(n){openConv(n.id);var r=document.querySelector('.row[data-id=\"'+CSS.escape(n.id)+'\"]');if(r)r.scrollIntoView({block:'nearest'});}e.preventDefault();}\n"
            + " else if(e.key==='r'||e.key==='n'){if($('reply')){setMode(e.key==='r'?'reply':'note');e.preventDefault();}}\n"
            + " else if(e.key==='e'){resolve();e.preventDefault();}\n"
            + " else if(e.key==='/'){$('q').focus();e.preventDefault();}});\n"
            + "$('signout').onclick=function(){fetch(cfg.prefix+'/admin/logout',{method:'POST',headers:{'X-Support-Csrf':cfg.csrf},credentials:'same-origin'}).then(function(){location.reload();});};\n"
            + "document.addEventListener('visibilitychange',function(){if(!document.hidden&&S.sel)refreshConv();});\n"
            + "setInterval(function(){if(S.list.length)renderList();if(S.conv)renderSide();},30000);\n"
            + "renderRail();renderConvShell(false);loadList();firehose();\n";
    static final String ADMIN_JS = join(ADMIN_JS_0, ADMIN_JS_1);
    private static final String WIDGET_JS_0 = "var cfg=JSON.parse(document.getElementById('cn1cfg').textContent);\n"
            + "var VAPI=cfg.prefix+'/api/conversations';\n"
            + "var qs={};location.search.slice(1).split('&').forEach(function(p){var i=p.indexOf('=');if(i>0){try{qs[decodeURIComponent(p.slice(0,i))]=decodeURIComponent(p.slice(i+1).replace(/\\+/g,' '));}catch(e){}}});\n"
            + "if(/^#[0-9a-fA-F]{3,8}$/.test(qs.color||'')){document.documentElement.style.setProperty('--brand',qs.color);document.documentElement.style.setProperty('--brand-l',qs.color+'1a');}\n"
            + "var ctx=null;try{var h=location.hash.slice(1);if(h.indexOf('ctx=')===0&&h.length<6000){var o=JSON.parse(decodeURIComponent(h.slice(4)));if(o&&typeof o==='object'){ctx={};Object.keys(o).slice(0,30).forEach(function(k){if(o[k]!=null)ctx[String(k).slice(0,40)]=String(o[k]).slice(0,500);});}}}catch(e){}\n"
            + "var W={conv:cfg.conv||null,msgs:[],last:0,es:null,agentTyping:null,emailOpen:true,picked:{},sending:false,draftT:0,draftSent:''};\n"
            + "if(W.conv){W.msgs=W.conv.messages||[];W.msgs.forEach(function(m){W.last=Math.max(W.last,m.id);});W.conv.messages=null;W.agentTyping=W.conv.agentTyping||null;}\n"
            + "var $=function(id){return document.getElementById(id);};\n"
            + "function vapi(method,path,body,file){var o={method:method,headers:{}};if(file){o.body=file;o.headers['X-File-Name']=asciiName(file.name);o.headers['Content-Type']='application/octet-stream';}else if(body!==undefined){o.body=JSON.stringify(body);o.headers['Content-Type']='application/json';}\n"
            + " return fetch(VAPI+path,o).then(function(r){return r.text().then(function(t){var j={};try{j=t?JSON.parse(t):{};}catch(e){j={error:t};}if(!r.ok)throw new Error(r.status===429?'You are sending messages too quickly. Try again in a moment.':(j.error||'Something went wrong.'));return j;});});}\n"
            + "function cid(){return '/'+encodeURIComponent(W.conv.id);}\n"
            + "function lastAgent(){for(var i=W.msgs.length-1;i>=0;i--){if(W.msgs[i].author==='agent')return W.msgs[i].name;}return null;}\n"
            + "function renderHead(){var h=$('wh');h.textContent='';var c=W.conv;var ai=c?c.aiActive:cfg.ai;var agent=W.agentTyping||lastAgent();var tx=el('div','tx');tx.appendChild(el('b',null,cfg.team));var sub=el('small');\n"
            + " if(ai){add(sub,el('span','ai-badge','AI'),(cfg.assistantName||'AI assistant')+' \\u00b7 answers instantly');h.appendChild(botAvatar(38));}\n"
            + " else if(agent&&c&&c.human){add(sub,el('span','ol'),agent+' is helping you');h.appendChild(avatar(agent,38));}\n"
            + " else{add(sub,c&&c.human?'A person will reply soon':'We usually reply in a few minutes');var a=el('span','av');a.style.width=a.style.height='38px';a.style.background='rgba(255,255,255,.2)';a.appendChild(icon('chat',18));h.appendChild(a);}\n"
            + " tx.appendChild(sub);var x=el('button','x');x.type='button';x.setAttribute('aria-label','Close chat');x.appendChild(icon('x',18));x.onclick=function(){parent.postMessage({cn1supportClose:true},'*');};add(h,tx,x);\n"
            + " var hb=$('human');hb.textContent='';hb.hidden=!(c&&ai&&c.status!=='closed');if(!hb.hidden){var b=el('button',null,'Talk to a person');b.type='button';b.onclick=function(){b.disabled=true;vapi('POST',cid()+'/human',{}).then(function(){refresh();}).catch(function(e){showErr(e.message);b.disabled=false;});};add(hb,icon('user',15),el('span',null,'Chatting with our AI assistant.'),b);}}\n"
            + "function renderLog(){var log=$('log');var near=log.scrollHeight-log.scrollTop-log.clientHeight<120;log.textContent='';var base=W.conv?VAPI+cid():'';\n"
            + " if(!W.conv||!W.msgs.length){var g=el('div','grp bot');var ai=cfg.ai;g.className=ai?'grp bot':'grp';g.appendChild(ai?botAvatar(28):avatar(cfg.team,28));var st=el('div','stack');var nl=el('div','nmline');nl.appendChild(el('b',null,ai?(cfg.assistantName||'AI assistant'):cfg.team));if(ai)nl.appendChild(el('span','ai-badge','AI'));add(st,nl,el('div','bub text','Hi! How can we help you today?'));g.appendChild(st);log.appendChild(g);}\n"
            + " var lastDay='',prev=null,grp=null,lastMine=null;W.msgs.forEach(function(m){if(m.author==='visitor')lastMine=m;});\n"
            + " var answered=false;for(var i=W.msgs.length-1;i>=0;i--){if(W.msgs[i].author==='visitor'){answered=true;}W.msgs[i]._answered=answered;}\n"
            + " W.msgs.forEach(function(m){var day=dayLabel(m.time);if(day!==lastDay){log.appendChild(el('div','day',day));lastDay=day;prev=null;}\n"
            + "  if(isEvent(m)){log.appendChild(el('div','evt',m.text));prev=null;return;}\n"
            + "  var mine=m.author==='visitor';var same=prev&&prev.author===m.author&&prev.name===m.name&&m.time-prev.time<300000;\n"
            + "  if(!same){grp=el('div','grp'+(mine?' me':'')+(m.author==='bot'?' bot':''));if(!mine)grp.appendChild(m.author==='bot'?botAvatar(28):avatar(m.name||cfg.team,28));var stack=el('div','stack');\n"
            + "   if(!mine){var nl=el('div','nmline');nl.appendChild(el('b',null,m.name||(m.author==='bot'?'AI assistant':cfg.team)));if(m.author==='bot')nl.appendChild(el('span','ai-badge','AI'));stack.appendChild(nl);}grp.appendChild(stack);log.appendChild(grp);}\n"
            + "  var st=grp.lastChild;var p=m.payload||{};var pn=payloadNodes(m,base,m.author!=='visitor'&&p.type==='choices'&&!m._answered&&!W.picked[m.id]?function(o,box,b){choose(m,o,box,b);}:null);\n"
            + "  if(p.type==='choices'&&pn[0]&&W.picked[m.id]){[].forEach.call(pn[0].children,function(b){if(b.textContent===W.picked[m.id])b.classList.add('picked');});}\n"
            + "  if((m.text&&p.type!=='card')||p.type==='file'||!pn.length){var bub=el('div','bub'+(p.type==='file'?' media':''));if(m.text&&p.type!=='file')bub.appendChild(el('div','text',m.text));if(p.type==='file')pn.forEach(function(x){bub.appendChild(x);});bub.title=hhmm(m.time);st.appendChild(bub);}\n"
            + "  if(p.type==='choices'||p.type==='card')pn.forEach(function(x){st.appendChild(x);});\n"
            + "  prev=m;var nxt=W.msgs[W.msgs.indexOf(m)+1];if(!nxt||nxt.author!==m.author||nxt.name!==m.name||nxt.time-m.time>=300000||isEvent(nxt)){var meta=el('div','meta',hhmm(m.time));if(m===lastMine&&W.conv.seenAt&&W.conv.seenAt>=m.time){meta.appendChild(document.createTextNode(' \\u00b7 Seen'));}st.appendChild(meta);}});\n"
            + " if(W.agentTyping){var t=el('div','typing');var g2=el('div','grp');g2.style.margin='0';g2.appendChild(avatar(W.agentTyping,28));var b2=el('div','bub');var d=el('span','dots');add(d,el('i'),el('i'),el('i'));b2.appendChild(d);g2.appendChild(b2);add(t,g2,el('span',null,W.agentTyping+' is typing\\u2026'));log.appendChild(t);}\n"
            + " if(near||!renderLog.done){log.scrollTop=log.scrollHeight;[].forEach.call(log.querySelectorAll('img'),function(i){if(!i.complete)i.addEventListener('load',function(){log.scrollTop=log.scrollHeight;});});}renderLog.done=true;}\n"
            + "function choose(m,o,box,b){if(W.sending)return;W.picked[m.id]=o;[].forEach.call(box.children,function(x){x.disabled=true;});b.classList.add('picked');post(o);}\n"
            + "function renderEmail(){var bar=$('emailbar');bar.textContent='';var need=W.conv&&W.conv.needsEmail;bar.hidden=true;$('mailchip').hidden=true;if(!need)return;\n"
            + " if(!W.emailOpen){$('mailchip').hidden=false;return;}\n"
            + " bar.hidden=false;var p=el('p');var x=el('button');x.type='button';x.setAttribute('aria-label','Not now');x.appendChild(icon('x',14));x.onclick=function(){W.emailOpen=false;renderEmail();};add(p,icon('mail',16),el('span',null,'Get notified by email when we reply, even after you leave.'),x);\n"
            + " var f=el('form');var i=el('input');i.type='email';i.required=true;i.placeholder='you@example.com';i.setAttribute('aria-label','Email address');var s=el('button',null,'Notify me');var er=el('div','err');er.hidden=true;\n"
            + " f.onsubmit=function(e){e.preventDefault();s.disabled=true;vapi('POST',cid()+'/email',{email:i.value.trim()}).then(function(){W.conv.needsEmail=false;W.conv.email=i.value.trim();renderEmail();renderFoot();}).catch(function(){er.hidden=false;er.textContent='That does not look like an email address.';s.disabled=false;});};add(f,i,s);add(bar,p,f,er);}\n"
            + "$('mailchip').onclick=function(){W.emailOpen=true;renderEmail();var i=document.querySelector('#emailbar input');if(i)i.focus();};\n"
            + "function renderFoot(){var f=$('foot');f.textContent='';if(W.conv&&W.conv.email){var b=el('button',null,'Email me this conversation');b.type='button';b.onclick=function(){vapi('POST',cid()+'/transcript',{}).then(function(){f.textContent='Transcript sent to '+W.conv.email;}).catch(function(){f.textContent='The transcript was sent recently.';});};f.appendChild(b);}}\n"
            + "function renderAll(){renderHead();renderLog();renderEmail();renderFoot();}\n"
            + "function showErr(m){var e=$('werr');e.hidden=!m;e.textContent=m||'';}\n"
            + "function merge(list){var added=false;list.forEach(function(m){if(W.msgs.some(function(x){return x.id===m.id;}))return;W.msgs.push(m);W.last=Math.max(W.last,m.id);added=true;});if(added){W.msgs.sort(function(a,b){return a.id-b.id;});renderLog();renderHead();}}\n"
            + "function refresh(){if(!W.conv)return;vapi('GET',cid()+'?after='+W.last).then(function(c){var msgs=c.messages||[];c.messages=null;var em=W.conv.email;W.conv=c;if(em&&!c.email)c.email=em;W.agentTyping=c.agentTyping||null;merge(msgs);renderHead();renderEmail();renderFoot();renderLog();}).catch(function(){});}\n"
            + "function stream(){if(!W.conv||W.es)return;var es=new EventSource(VAPI+cid()+'/events?after='+W.last);W.es=es;\n"
            + " es.addEventListener('message',function(e){try{var m=JSON.parse(e.data);}catch(x){return;}merge([m]);if(m.author!=='visitor'){W.agentTyping=null;}if(isEvent(m)||m.author!=='visitor')refreshSoon();});\n"
            + " es.addEventListener('typing',function(e){try{var d=JSON.parse(e.data);}catch(x){return;}W.agentTyping=d.agent||null;renderLog();renderHead();});}\n"
            + "var rt=0;function refreshSoon(){clearTimeout(rt);rt=setTimeout(refresh,400);}\n"
            + "function ensure(){if(W.conv)return Promise.resolve(W.conv);var body={channel:'web',context:ctx||{}};if(qs.v)body.visitorId=qs.v.slice(0,64);\n"
            + " return vapi('POST','',body).then(function(c){var msgs=c.messages||[];c.messages=null;W.conv=c;parent.postMessage({cn1support:c.id},'*');merge(msgs);stream();renderAll();return c;});}\n"
            + "function post(text){W.sending=true;showErr(null);sendDraft('');return ensure().then(function(){return vapi('POST',cid()+'/messages',{text:text});}).then(function(m){merge([m]);refreshSoon();}).catch(function(e){showErr(e.message);throw e;}).then(function(){W.sending=false;sync();},function(){W.sending=false;sync();});}\n"
            + "var ta=$('text'),sb=$('send');\n"
            + "function sync(){sb.disabled=W.sending||!ta.value.trim();}\n"
            + "function grow(){ta.style.height='auto';ta.style.height=Math.min(120,ta.scrollHeight)+'px';}\n"
            + "function sendDraft(v){if(!W.conv||v===W.draftSent)return;W.draftSent=v;vapi('POST',cid()+'/typing',{draft:v.slice(0,500)}).catch(function(){});}\n"
            + "ta.oninput=function(){grow();sync();clearTimeout(W.draftT);W.draftT=setTimeout(function(){sendDraft(ta.value);},300);};\n"
            + "ta.onblur=function(){clearTimeout(W.draftT);sendDraft('');};\n"
            + "ta.onkeydown=function(e){if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing){e.preventDefault();go();}};\n"
            + "sb.onclick=go;\n"
            + "function go(){var t=ta.value.trim();if(!t||W.sending)return;clearTimeout(W.draftT);ta.value='';grow();post(t).catch(function(){ta.value=t;sync();});}\n"
            + "$('attach').onclick=function(){$('file').click();};\n"
            + "$('file').onchange=function(){var f=this.files[0];this.value='';if(!f)return;if(f.size>10*1024*1024){showErr('That file is larger than 10 MB.');return;}W.sending=true;sync();showErr(null);ensure().then(function(){return vapi('POST',cid()+'/files',undefined,f);}).then(function(m){merge([m]);}).catch(function(e){showErr(e.message);}).then(function(){W.sending=false;sync();});};\n"
            + "$('log').addEventListener('scroll',function(){if(W.emailOpen&&W.conv&&W.conv.needsEmail&&this.scrollTop+this.clientHeight<this.scrollHeight-80){W.emailOpen=false;renderEmail();}},{passive:true});\n"
            + "renderAll();sync();if(W.conv){parent.postMessage({cn1support:W.conv.id},'*');stream();setInterval(refresh,10000);}else{setInterval(refresh,10000);}\n";
    static final String WIDGET_JS = WIDGET_JS_0;
    private static final String LOADER_JS_0 = "(function(){var s=document.currentScript;if(!s)return;\n"
            + "var base=s.src.replace(/\\/widget\\.js(\\?.*)?$/,'');var origin=new URL(base,location.href).origin;\n"
            + "var color=s.getAttribute('data-color')||'#1d6cf2';if(!/^#[0-9a-fA-F]{3,8}$/.test(color))color='#1d6cf2';\n"
            + "var label=s.getAttribute('data-label')||'Chat with us';\n"
            + "var key='cn1support.c',vkey='cn1support.v',id=null,vid=null;\n"
            + "try{id=localStorage.getItem(key);vid=localStorage.getItem(vkey);}catch(e){}\n"
            + "if(!vid){var r=new Uint8Array(12);(window.crypto||{getRandomValues:function(a){for(var i=0;i<a.length;i++)a[i]=Math.random()*256;return a;}}).getRandomValues(r);vid='';for(var i=0;i<r.length;i++)vid+=('0'+r[i].toString(16)).slice(-2);try{localStorage.setItem(vkey,vid);}catch(e){}}\n"
            + "function cap(v,n){v=v==null?'':String(v);return v.length>n?v.slice(0,n):v;}\n"
            + "function context(){var c={page:cap(location.href,500),title:cap(document.title,200),referrer:cap(document.referrer,500),language:cap(navigator.language,20),screen:screen.width+'x'+screen.height,userAgent:cap(navigator.userAgent,300)};\n"
            + " try{c.timezone=Intl.DateTimeFormat().resolvedOptions().timeZone;}catch(e){}\n"
            + " var d=window.cn1Support&&window.cn1Support.context;if(d&&typeof d==='object'){var n=0;for(var k in d){if(Object.prototype.hasOwnProperty.call(d,k)&&d[k]!=null&&n<20){c[cap(k,40)]=cap(d[k],200);n++;}}}\n"
            + " var j=JSON.stringify(c);if(j.length>4000){delete c.userAgent;j=JSON.stringify(c).slice(0,4000);}return j;}\n"
            + "var NS='http://www.w3.org/2000/svg';function svg(d){var v=document.createElementNS(NS,'svg');v.setAttribute('viewBox','0 0 24 24');v.setAttribute('width','26');v.setAttribute('height','26');v.setAttribute('fill','#fff');var p=document.createElementNS(NS,'path');p.setAttribute('d',d);v.appendChild(p);return v;}\n"
            + "var CHAT='M12 3C6.5 3 2 6.6 2 11c0 2.4 1.3 4.6 3.4 6.1L4.5 21l4.3-2.3c1 .2 2.1.3 3.2.3 5.5 0 10-3.6 10-8s-4.5-8-10-8z',CLOSE='M19 6.4 17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z';\n"
            + "var b=document.createElement('button');b.type='button';b.setAttribute('aria-label',label);b.title=label;b.appendChild(svg(CHAT));\n"
            + "b.style.cssText='position:fixed;right:20px;bottom:20px;width:58px;height:58px;border-radius:29px;border:0;padding:0;display:flex;align-items:center;justify-content:center;background:'+color+';box-shadow:0 6px 20px rgba(16,24,40,.25);cursor:pointer;z-index:2147483646;transition:transform .15s';\n"
            + "b.onmouseenter=function(){b.style.transform='scale(1.06)';};b.onmouseleave=function(){b.style.transform='';};\n"
            + "var f=null,open=false;\n"
            + "function toggle(show){open=show;if(show&&!f){f=document.createElement('iframe');f.title=label;\n"
            + " f.src=base+'/widget?v='+encodeURIComponent(vid)+'&color='+encodeURIComponent(color)+(id?'&c='+encodeURIComponent(id):'')+'#ctx='+encodeURIComponent(context());\n"
            + " f.style.cssText='position:fixed;right:20px;bottom:90px;width:380px;height:600px;max-width:calc(100vw - 40px);max-height:calc(100vh - 110px);border:0;border-radius:16px;box-shadow:0 12px 40px rgba(16,24,40,.22);background:#fff;z-index:2147483647';document.body.appendChild(f);}\n"
            + " if(f)f.style.display=show?'block':'none';b.replaceChild(svg(show?CLOSE:CHAT),b.firstChild);}\n"
            + "b.onclick=function(){toggle(!open);};\n"
            + "window.addEventListener('message',function(e){if(e.origin!==origin||e.source!==(f&&f.contentWindow))return;var d=e.data||{};\n"
            + " if(typeof d.cn1support==='string'&&/^[A-Za-z0-9_-]{1,80}$/.test(d.cn1support)){id=d.cn1support;try{localStorage.setItem(key,id);}catch(x){}}\n"
            + " if(d.cn1supportClose)toggle(false);});\n"
            + "if(document.body){document.body.appendChild(b);}else{document.addEventListener('DOMContentLoaded',function(){document.body.appendChild(b);});}\n"
            + "})();\n";
    static final String LOADER_JS = LOADER_JS_0;

    /// Joins at run time, so the parts stay separate constants.
    private static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String s : parts) {
            b.append(s);
        }
        return b.toString();
    }

}
