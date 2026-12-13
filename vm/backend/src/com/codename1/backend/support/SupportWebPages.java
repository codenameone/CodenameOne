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
import com.codename1.backend.Json;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.LinkedHashMap;
import java.util.Map;

/// The HTML side of [SupportHandler]: the chat widget a web site embeds.
///
/// This file is generated. The scripts and styles live in
/// `vm/backend/support-web`; edit them there and run its `gen.py`.
///
/// It is a static shell with inline styles and scripts that talks to the
/// visitor routes of [SupportHandler] with `fetch` and `EventSource`. Agents
/// answer from the Codename One inbox (`com.codename1.support.SupportInbox`),
/// never from a browser page. Every value from a visitor or agent is
/// put on the page as text by the scripts (never as markup), and the initial
/// state the server embeds is JSON with `<`, `>` and `&` escaped, so no data
/// can close the script element that carries it. Nothing loads from a CDN,
/// so there is nothing to deploy beside the server.
final class SupportWebPages {
    private static final String HTML = "text/html; charset=utf-8";

    private final SupportHandler handler;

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
            // The proactive rules ride on the loader, so a page that never
            // opens the chat makes no other request for them.
            String rules = "window.cn1SupportProactive=" + scriptJson(Json.write(service().proactiveJson()))
                    + ";";
            return new HttpServer.Response(200, "text/javascript; charset=utf-8",
                    utf8(rules + LOADER_JS)).header("Cache-Control", "public, max-age=300");
        }
        if ("widget/signed-in".equals(rest) && "GET".equals(method)) {
            return html(200, signedInPage());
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
        cfg.put("greeting", service().getGreeting());
        cfg.put("text", handler.getWidgetText());
        if (handler.getLoginUrl() != null) {
            cfg.put("login", handler.getLoginUrl());
        }
        if (service().isAway()) {
            cfg.put("away", Boolean.TRUE);
            if (service().backAt() > 0) {
                cfg.put("backAt", Long.valueOf(service().backAt()));
            }
        }
        // A signed-in visitor's conversation is never put in the page: the
        // frame's address carries no proof of the account, and the script
        // loads it with the visitor's token instead.
        if (c != null && c.getAccount() == null) {
            cfg.put("conv", handler.conversationJson(c, service().visitorMessages(c, 0), false));
        }
        StringBuilder b = new StringBuilder(40000);
        head(b, service().getTeamName(), COMMON_CSS + WIDGET_CSS);
        b.append("<body class=\"w\">");
        config(b, cfg);
        b.append("<header class=\"wh\" id=\"wh\"></header>")
                .append("<div class=\"trust\" id=\"trust\" role=\"note\" hidden></div>")
                .append("<div class=\"human\" id=\"human\" hidden></div>")
                .append("<main id=\"log\" aria-live=\"polite\"></main>")
                .append("<div class=\"emailbar\" id=\"emailbar\" hidden></div>")
                .append("<button type=\"button\" class=\"mailchip\" id=\"mailchip\" hidden>"
                        + "Get replies by email</button>")
                .append("<div class=\"werr\" id=\"werr\" role=\"alert\" hidden></div>")
                .append("<div class=\"editing\" id=\"editing\" hidden></div>")
                .append("<div class=\"emoji\" id=\"emoji\" role=\"group\" aria-label=\"Emoji\" hidden></div>")
                .append("<div class=\"wc\"><input type=\"file\" id=\"file\" hidden"
                        + " accept=\"image/*,application/pdf\">")
                .append("<button type=\"button\" class=\"ib\" id=\"attach\" aria-label=\"Attach a file\""
                        + " title=\"Attach a file\"><svg width=\"18\" height=\"18\" viewBox=\"0 0 24 24\""
                        + " fill=\"currentColor\" aria-hidden=\"true\"><path d=\"")
                .append(CLIP_PATH).append("\"/></svg></button>")
                .append("<button type=\"button\" class=\"ib\" id=\"emojibtn\" aria-label=\"Emoji\""
                        + " aria-expanded=\"false\" title=\"Emoji\"><svg width=\"18\" height=\"18\""
                        + " viewBox=\"0 0 24 24\" fill=\"currentColor\" aria-hidden=\"true\"><path d=\"")
                .append(SMILE_PATH).append("\"/></svg></button>")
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

    /// Where the login page returns to, in the sign-in popup. It is a page of
    /// this server, so the visitor's session with it is first-party here even
    /// where the widget's frame gets no cookies; it trades that session for a
    /// widget token and hands it to the frame, on this same origin only.
    String signedInPage() {
        StringBuilder b = new StringBuilder(2000);
        head(b, service().getTeamName(), COMMON_CSS);
        b.append("<body><p id=\"m\" style=\"font:15px system-ui;margin:32px;text-align:center\">"
                + "Signing you in\u2026</p>");
        Map<String, Object> cfg = new LinkedHashMap<String, Object>();
        cfg.put("prefix", p());
        config(b, cfg);
        script(b, SIGNED_IN_JS);
        b.append("</body></html>");
        return b.toString();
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

    private HttpServer.Response html(int status, String body) throws UnsupportedEncodingException {
        return new HttpServer.Response(status, HTML, utf8(body)).header("Cache-Control", "no-store");
    }

    private static byte[] utf8(String s) throws UnsupportedEncodingException {
        return s.getBytes("UTF-8");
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

    private static final String SMILE_PATH = "M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 18a8 8 0 1 1 0-16"
            + " 8 8 0 0 1 0 16zm-3.5-9a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zm7 0a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0"
            + " 0 3zM12 17.5a5.5 5.5 0 0 0 5.1-3.5H6.9a5.5 5.5 0 0 0 5.1 3.5z";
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
            + ".bub .text a{color:var(--brand);text-decoration:underline;word-break:break-all}\n"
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
            + ".werr{flex:none;color:var(--bad);font-size:12px;padding:4px 14px;background:#fff}\n"
            + ".trust{flex:none;display:flex;gap:8px;align-items:center;background:#fffbeb;color:#92400e;font-size:12px;padding:7px 12px;border-bottom:1px solid #fde68a}\n"
            + ".trust span{flex:1}.trust svg{flex:none;color:#b45309}\n"
            + "button.si{border:0;border-radius:999px;background:#b45309;color:#fff;font:600 12px/1 inherit;padding:6px 10px;cursor:pointer}\n"
            + ".emailbar button.si.big{background:var(--brand);font-size:13px;padding:8px 14px;margin:0 0 8px}\n"
            + ".bub .edited{font-size:11px;opacity:.7}.bub.del{font-style:italic;opacity:.6;background:transparent;border:1px dashed currentColor}\n"
            + ".bub .acts{display:none;gap:6px;margin-top:4px;font-size:11px}.bub:hover .acts,.bub:focus-within .acts{display:flex}\n"
            + ".bub .acts button{border:0;background:none;color:inherit;opacity:.8;text-decoration:underline;cursor:pointer;padding:0;font:inherit}\n"
            + ".editing{flex:none;display:flex;justify-content:space-between;align-items:center;font-size:12px;padding:6px 12px;background:var(--soft,#f1f5f9)}\n"
            + ".editing button{border:0;background:none;color:var(--brand);cursor:pointer;font:600 12px inherit}\n"
            + ".rate{align-self:center;text-align:center;background:#fff;border:1px solid #e5e7eb;border-radius:14px;padding:12px 14px;margin:8px auto;max-width:280px;display:flex;flex-direction:column;gap:8px;font-size:13px}\n"
            + ".rate .stars{display:flex;justify-content:center;gap:4px}.rate .stars button{border:0;background:none;color:#d1d5db;cursor:pointer;padding:2px}.rate .stars button.on,.rate .stars button:hover{color:#f59e0b}\n"
            + ".rate textarea{font:inherit;border:1px solid #e5e7eb;border-radius:8px;padding:6px;resize:none}.rate .si.big{margin:0;align-self:center}\n"
            + ".emoji{flex:none;display:grid;grid-template-columns:repeat(8,1fr);gap:2px;padding:6px 10px;max-height:150px;overflow:auto;border-top:1px solid #e5e7eb;background:#fff}\n"
            + ".emoji[hidden]{display:none}.emoji button{border:0;background:none;font-size:20px;line-height:1;padding:5px 0;border-radius:6px;cursor:pointer}.emoji button:hover{background:#f1f5f9}\n";
    static final String WIDGET_CSS = WIDGET_CSS_0;
    private static final String SHARED_JS_0 = "function T(k,d){var t=window.cn1Text&&window.cn1Text[k];return typeof t==='string'&&t?t:d;}\n"
            + "function el(tag,cls,text){var e=document.createElement(tag);if(cls)e.className=cls;if(text!=null)e.textContent=String(text);return e;}\n"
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
            + "unlock:'M12 17a2 2 0 1 0 0-4 2 2 0 0 0 0 4zm6-9h-1V6a5 5 0 0 0-9.9-1l1.9.5A3 3 0 0 1 15 6v2H6a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V10a2 2 0 0 0-2-2zm0 12H6V10h12z',star:'M12 17.3 18.2 21l-1.6-7 5.4-4.7-7.2-.6L12 2 9.2 8.7l-7.2.6 5.4 4.7-1.6 7z',smile:'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm0 18a8 8 0 1 1 0-16 8 8 0 0 1 0 16zm-3.5-9a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zm7 0a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3zM12 17.5a5.5 5.5 0 0 0 5.1-3.5H6.9a5.5 5.5 0 0 0 5.1 3.5z',mail:'M20 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2zm0 4-8 5-8-5V6l8 5 8-5z'};\n"
            + "function icon(n,s){var ns='http://www.w3.org/2000/svg',v=document.createElementNS(ns,'svg');s=s||16;v.setAttribute('width',s);v.setAttribute('height',s);v.setAttribute('viewBox','0 0 24 24');v.setAttribute('fill','currentColor');v.setAttribute('aria-hidden','true');var p=document.createElementNS(ns,'path');p.setAttribute('d',ICONS[n]);v.appendChild(p);return v;}\n"
            + "var PALETTE=['#1d6cf2','#0f9d8a','#e0592a','#c2338a','#5b5bd6','#2f8f3a','#b7791f','#0e7490','#9333ea','#d03a52'];\n"
            + "function colorFor(s){var h=0;s=String(s||'?');for(var i=0;i<s.length;i++){h=(h*31+s.charCodeAt(i))|0;}return PALETTE[Math.abs(h)%PALETTE.length];}\n"
            + "function initials(s){s=String(s||'').replace(/@.*/,'').trim();if(!s)return '?';var p=s.split(/[\\s._-]+/).filter(function(x){return x;});return ((p[0]||'?').charAt(0)+(p.length>1?p[p.length-1].charAt(0):'')).toUpperCase();}\n"
            + "function avatar(name,size,color){var a=el('span','av',initials(name));size=size||32;a.style.width=a.style.height=size+'px';a.style.fontSize=Math.round(size*.38)+'px';a.style.background=color||colorFor(name);a.title=name||'';return a;}\n"
            + "function botAvatar(size){var a=el('span','av');size=size||32;a.style.width=a.style.height=size+'px';a.style.background='linear-gradient(135deg,#8b5cf6,#6d28d9)';a.appendChild(icon('spark',Math.round(size*.55)));return a;}\n"
            + "function pad(n){return (n<10?'0':'')+n;}\n"
            + "function hhmm(t){var d=new Date(t);return pad(d.getHours())+':'+pad(d.getMinutes());}\n"
            + "var DAYS=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'],MONTHS=['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];\n"
            + "function dayLabel(t){var d=new Date(t),n=new Date();var a=new Date(d.getFullYear(),d.getMonth(),d.getDate()).getTime(),b=new Date(n.getFullYear(),n.getMonth(),n.getDate()).getTime();var diff=Math.round((b-a)/864e5);if(diff===0)return T('today','Today');if(diff===1)return T('yesterday','Yesterday');var L=document.documentElement.lang||undefined;try{if(diff<7)return d.toLocaleDateString(L,{weekday:'short'});return d.toLocaleDateString(L,d.getFullYear()!==n.getFullYear()?{month:'short',day:'numeric',year:'numeric'}:{month:'short',day:'numeric'});}catch(e){}if(diff<7)return DAYS[d.getDay()];return MONTHS[d.getMonth()]+' '+d.getDate()+(d.getFullYear()!==n.getFullYear()?', '+d.getFullYear():'');}\n"
            + "function rel(t){if(!t)return '';var s=(Date.now()-t)/1000;if(s<45)return 'now';if(s<3600)return Math.round(s/60)+'m';if(s<86400)return Math.round(s/3600)+'h';if(s<7*86400)return Math.round(s/86400)+'d';var d=new Date(t);return MONTHS[d.getMonth()]+' '+d.getDate();}\n"
            + "function size(n){n=+n||0;if(n<1024)return n+' B';if(n<1048576)return (n/1024).toFixed(n<10240?1:0)+' KB';return (n/1048576).toFixed(1)+' MB';}\n"
            + "function safeUrl(u){u=String(u||'');return /^https?:\\/\\//i.test(u)?u:null;}\n"
            + "function asciiName(n){return String(n||'file').replace(/[^\\x20-\\x7e]/g,'_').slice(0,120);}\n"
            + "function payloadNodes(m,base,onChoice){var p=m.payload,out=[];if(!p||!p.type)return out;\n"
            + " if(p.type==='file'&&p.id){var url=base+'/files/'+encodeURIComponent(p.id)+(window.cn1Auth?'?auth='+encodeURIComponent(window.cn1Auth):'');if(/^image\\/(png|jpe?g|gif|webp)$/i.test(p.mime||'')){var a=el('a','thumb');a.href=url;a.target='_blank';a.rel='noopener';var im=el('img');im.src=url;im.alt=p.name||'image';im.loading='lazy';a.appendChild(im);out.push(a);}\n"
            + "  else{var f=el('a','file');f.href=url;f.target='_blank';f.rel='noopener';var fi=el('span','fi');fi.appendChild(icon('doc',18));var t=el('span');t.style.minWidth='0';add(t,el('b',null,p.name||'file'),el('small',null,size(p.size)));add(f,fi,t);out.push(f);}}\n"
            + " else if(p.type==='choices'&&p.options&&p.options.length){var c=el('div','chips');p.options.forEach(function(o){var b=el('button','chip',o);b.type='button';if(onChoice){b.onclick=function(){onChoice(o,c,b);};}else{b.disabled=true;}c.appendChild(b);});out.push(c);}\n"
            + " else if(p.type==='card'){var k=el('div','card');if(p.title)k.appendChild(el('div','ct',p.title));if(p.body)k.appendChild(el('div','cb',p.body));var u=safeUrl(p.url);if(u){var l=el('a',null,p.button||T('open','Open'));l.href=u;l.target='_blank';l.rel='noopener noreferrer';k.appendChild(l);}out.push(k);}\n"
            + " return out;}\n"
            + "function isEvent(m){return m.author==='system'||(m.payload&&m.payload.type==='event');}\n";
    static final String SHARED_JS = SHARED_JS_0;
    private static final String WIDGET_JS_0 = "var cfg=JSON.parse(document.getElementById('cn1cfg').textContent);window.cn1Text=cfg.text||{};\n"
            + "if(cn1Text.lang&&/^[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*$/.test(cn1Text.lang))document.documentElement.lang=cn1Text.lang;\n"
            + "(function(){var t=document.getElementById('text');t.placeholder=T('placeholder',t.placeholder);t.setAttribute('aria-label',T('placeholder','Message'));var a=document.getElementById('attach');a.setAttribute('aria-label',T('attach','Attach a file'));a.title=T('attach','Attach a file');document.getElementById('send').setAttribute('aria-label',T('send','Send'));document.getElementById('mailchip').textContent=T('mailChip','Get replies by email');})();\n"
            + "var VAPI=cfg.prefix+'/api/conversations';\n"
            + "var TK='cn1support.token';function tok(){try{return localStorage.getItem(TK);}catch(e){return W&&W.tokMem||null;}}function setTok(v){if(W)W.tokMem=v;try{if(v)localStorage.setItem(TK,v);else localStorage.removeItem(TK);}catch(e){}window.cn1Auth=v||null;}window.cn1Auth=null;\n"
            + "var qs={};location.search.slice(1).split('&').forEach(function(p){var i=p.indexOf('=');if(i>0){try{qs[decodeURIComponent(p.slice(0,i))]=decodeURIComponent(p.slice(i+1).replace(/\\+/g,' '));}catch(e){}}});\n"
            + "if(/^#[0-9a-fA-F]{3,8}$/.test(qs.color||'')){document.documentElement.style.setProperty('--brand',qs.color);document.documentElement.style.setProperty('--brand-l',qs.color+'1a');}\n"
            + "var PO=/^https?:\\/\\/[^\\/?#]+$/.test(qs.o||'')?qs.o:null;\n"
            + "// messages go to the embedding page's own origin only, never '*'\n"
            + "function up(m){if(PO&&parent!==window)parent.postMessage(m,PO);}\n"
            + "var ctx=null;try{var h=location.hash.slice(1);if(h.indexOf('ctx=')===0&&h.length<6000){var o=JSON.parse(decodeURIComponent(h.slice(4)));if(o&&typeof o==='object'){ctx={};Object.keys(o).slice(0,30).forEach(function(k){if(o[k]!=null)ctx[String(k).slice(0,40)]=String(o[k]).slice(0,500);});}}}catch(e){}\n"
            + "var W={visible:false,ident:{},conv:cfg.conv||null,msgs:[],last:0,es:null,agentTyping:null,emailOpen:true,picked:{},sending:false,draftT:0,draftSent:''};\n"
            + "if(W.conv){W.msgs=W.conv.messages||[];W.msgs.forEach(function(m){W.last=Math.max(W.last,m.id);});W.conv.messages=null;W.agentTyping=W.conv.agentTyping||null;}\n"
            + "var $=function(id){return document.getElementById(id);};\n"
            + "function vapi(method,path,body,file){var o={method:method,headers:{}};var t=tok();if(t)o.headers.Authorization='Bearer '+t;if(file){o.body=file;o.headers['X-File-Name']=asciiName(file.name);o.headers['Content-Type']='application/octet-stream';}else if(body!==undefined){o.body=JSON.stringify(body);o.headers['Content-Type']='application/json';}\n"
            + " return fetch(VAPI+path,o).then(function(r){return r.text().then(function(t){var j={};try{j=t?JSON.parse(t):{};}catch(e){j={error:t};}if(r.status===401&&t&&path!=='/token'){setTok(null);}if(!r.ok)throw new Error(r.status===429?T('tooFast','You are sending messages too quickly. Try again in a moment.'):(j.error||T('error','Something went wrong.')));return j;});});}\n"
            + "function cid(){return '/'+encodeURIComponent(W.conv.id);}\n"
            + "function lastAgent(){for(var i=W.msgs.length-1;i>=0;i--){if(W.msgs[i].author==='agent')return W.msgs[i].name;}return null;}\n"
            + "function away(){return W.conv?!!W.conv.away:!!cfg.away;}\n"
            + "function awayText(){var b=W.conv?W.conv.backAt:cfg.backAt;if(!b)return T('away','The team is away. We\\u2019ll reply by email.');var d=new Date(b);return T('awayBack','Away \\u00b7 back {when}').replace('{when}',(function(){try{return d.toLocaleDateString(document.documentElement.lang||undefined,{weekday:'short'});}catch(e){return DAYS[d.getDay()];}})()+' '+hhmm(b));}\n"
            + "function renderHead(){var h=$('wh');h.textContent='';var c=W.conv;var ai=c?c.aiActive:cfg.ai;var agent=W.agentTyping||lastAgent();var tx=el('div','tx');tx.appendChild(el('b',null,cfg.team));var sub=el('small');\n"
            + " if(ai){add(sub,el('span','ai-badge','AI'),T('aiInstant','{name} \\u00b7 answers instantly').replace('{name}',cfg.assistantName||T('assistant','AI assistant')));h.appendChild(botAvatar(38));}\n"
            + " else if(agent&&c&&c.human){add(sub,el('span','ol'),T('helping','{name} is helping you').replace('{name}',agent));h.appendChild(avatar(agent,38));}\n"
            + " else{add(sub,away()?awayText():c&&c.human?T('personSoon','A person will reply soon'):T('replyTime','We usually reply in a few minutes'));var a=el('span','av');a.style.width=a.style.height='38px';a.style.background='rgba(255,255,255,.2)';a.appendChild(icon('chat',18));h.appendChild(a);}\n"
            + " tx.appendChild(sub);var x=el('button','x');x.type='button';x.setAttribute('aria-label',T('close','Close chat'));x.appendChild(icon('x',18));x.onclick=function(){up({cn1supportClose:true});};add(h,tx,x);\n"
            + " var hb=$('human');hb.textContent='';hb.hidden=!(c&&ai&&c.status!=='closed');if(!hb.hidden){var b=el('button',null,T('talkToPerson','Talk to a person'));b.type='button';b.onclick=function(){b.disabled=true;vapi('POST',cid()+'/human',{}).then(function(){refresh();}).catch(function(e){showErr(e.message);b.disabled=false;});};add(hb,icon('user',15),el('span',null,T('chattingWithAi','Chatting with our AI assistant.')),b);}}\n"
            + "function linkText(t){var d=el('div','text'),re=/https?:\\/\\/[^\\s<>\"]+/g,i=0,m;while((m=re.exec(t))){var u=m[0].replace(/[.,;:!?)\\]]+$/,'');d.appendChild(document.createTextNode(t.slice(i,m.index)));var a=el('a',null,u);a.href=u;a.target='_blank';a.rel='noopener noreferrer';d.appendChild(a);i=m.index+u.length;re.lastIndex=i;}d.appendChild(document.createTextNode(t.slice(i)));return d;}\n"
            + "var EDIT_MS=15*60000;\n"
            + "function msgActions(m,file){var a=el('span','acts');if(!file){var e=el('button',null,T('edit','Edit'));e.type='button';e.onclick=function(){W.editing=m;ta.value=m.text;grow();sync();ta.focus();renderEditing();};a.appendChild(e);}\n"
            + " var d=el('button',null,T('delete','Delete'));d.type='button';d.onclick=function(){if(!confirm(T('deleteConfirm','Delete this message?')))return;vapi('POST',cid()+'/messages/'+m.id+'/delete',{}).then(applyUpd).catch(function(x){showErr(x.message);});};a.appendChild(d);return a;}\n"
            + "function renderEditing(){var b=$('editing');if(!b)return;b.textContent='';b.hidden=!W.editing;if(!W.editing)return;var x=el('button',null,T('cancel','Cancel'));x.type='button';x.onclick=function(){W.editing=null;ta.value='';grow();sync();renderEditing();};add(b,el('span',null,T('editing','Editing your message')),x);}\n"
            + "function applyUpd(u){if(!u||!u.id)return;W.msgs.forEach(function(m,i){if(m.id===u.id)W.msgs[i]=u;});renderLog();}\n"
            + "function rateCard(){var c=el('div','rate');var r=W.conv.rating;if(r){c.appendChild(el('div',null,T('rated','Thanks for rating us {n} of 5.').replace('{n}',r)));return c;}\n"
            + " c.appendChild(el('b',null,T('rateAsk','How did we do?')));var row=el('div','stars');var pick=0;var note=el('textarea');note.rows=2;note.maxLength=1000;note.placeholder=T('ratePlaceholder','Anything to add? (optional)');note.hidden=true;var send=el('button','si big',T('rateSend','Send rating'));send.type='button';send.hidden=true;\n"
            + " for(var i=1;i<=5;i++)(function(n){var b=el('button',null);b.type='button';b.setAttribute('aria-label',T('rateStar','{n} of 5').replace('{n}',n));b.appendChild(icon('star',22));b.onclick=function(){pick=n;[].forEach.call(row.children,function(x,j){x.classList.toggle('on',j<n);});note.hidden=false;send.hidden=false;};row.appendChild(b);})(i);\n"
            + " send.onclick=function(){if(!pick)return;send.disabled=true;vapi('POST',cid()+'/rating',{rating:pick,comment:note.value}).then(function(){W.conv.rating=pick;renderLog();up({cn1rating:pick});}).catch(function(e){send.disabled=false;showErr(e.message);});};add(c,row,note,send);return c;}\n"
            + "var EMOJI='\\ud83d\\ude00 \\ud83d\\ude03 \\ud83d\\ude04 \\ud83d\\ude01 \\ud83d\\ude06 \\ud83d\\ude05 \\ud83d\\ude02 \\ud83d\\ude42 \\ud83d\\ude09 \\ud83d\\ude0a \\ud83d\\ude07 \\ud83d\\ude0d \\ud83e\\udd29 \\ud83d\\ude18 \\ud83d\\ude0b \\ud83e\\udd14 \\ud83e\\udd10 \\ud83d\\ude10 \\ud83d\\ude44 \\ud83d\\ude0c \\ud83d\\ude14 \\ud83d\\ude22 \\ud83d\\ude2d \\ud83d\\ude31 \\ud83d\\ude21 \\ud83d\\ude4f \\ud83d\\udc4d \\ud83d\\udc4e \\ud83d\\udc4c \\ud83d\\udc4b \\ud83d\\udc4f \\ud83d\\ude4c \\ud83d\\udcaa \\u2764\\ufe0f \\ud83d\\udc94 \\ud83d\\udd25 \\u2728 \\ud83c\\udf89 \\u2705 \\u274c \\u26a0\\ufe0f \\u2753 \\ud83d\\udca1 \\ud83d\\ude80 \\ud83d\\udc1b \\ud83d\\udcf1 \\ud83d\\udcbb \\u2615'.split(' ');\n"
            + "function emojiPanel(){var p=$('emoji');if(p.childNodes.length)return p;EMOJI.forEach(function(e){var b=el('button',null,e);b.type='button';b.setAttribute('aria-label',e);b.onclick=function(){var s=ta.selectionStart||ta.value.length,en=ta.selectionEnd||s;ta.value=ta.value.slice(0,s)+e+ta.value.slice(en);ta.selectionStart=ta.selectionEnd=s+e.length;grow();sync();ta.focus();};p.appendChild(b);});return p;}\n"
            + "function toggleEmoji(){var p=emojiPanel();p.hidden=!p.hidden;$('emojibtn').setAttribute('aria-expanded',String(!p.hidden));}\n"
            + "function renderLog(){var log=$('log');var near=log.scrollHeight-log.scrollTop-log.clientHeight<120;log.textContent='';var base=W.conv?VAPI+cid():'';\n"
            + " if(!W.conv||!W.msgs.length){var g=el('div','grp bot');var ai=cfg.ai&&!W.pro;g.className=ai?'grp bot':'grp';g.appendChild(ai?botAvatar(28):avatar(cfg.team,28));var st=el('div','stack');var nl=el('div','nmline');nl.appendChild(el('b',null,ai?(cfg.assistantName||T('assistant','AI assistant')):cfg.team));if(ai)nl.appendChild(el('span','ai-badge','AI'));add(st,nl,el('div','bub text',(W.pro||cfg.greeting||T('greeting','Hi! How can we help you today?'))));g.appendChild(st);log.appendChild(g);}\n"
            + " var lastDay='',prev=null,grp=null,lastMine=null;W.msgs.forEach(function(m){if(m.author==='visitor')lastMine=m;});\n"
            + " var answered=false;for(var i=W.msgs.length-1;i>=0;i--){if(W.msgs[i].author==='visitor'){answered=true;}W.msgs[i]._answered=answered;}\n"
            + " W.msgs.forEach(function(m){var day=dayLabel(m.time);if(day!==lastDay){log.appendChild(el('div','day',day));lastDay=day;prev=null;}\n"
            + "  if(isEvent(m)&&(m.payload||{}).event==='rate'){var old=log.querySelector('.rate');if(old)old.remove();log.appendChild(rateCard());prev=null;return;}\n"
            + "  if(isEvent(m)){log.appendChild(el('div','evt',m.text));prev=null;return;}\n"
            + "  var mine=m.author==='visitor';var same=prev&&prev.author===m.author&&prev.name===m.name&&m.time-prev.time<300000;\n"
            + "  if(!same){grp=el('div','grp'+(mine?' me':'')+(m.author==='bot'?' bot':''));if(!mine)grp.appendChild(m.author==='bot'?botAvatar(28):avatar(m.name||cfg.team,28));var stack=el('div','stack');\n"
            + "   if(!mine){var nl=el('div','nmline');nl.appendChild(el('b',null,m.name||(m.author==='bot'?T('assistant','AI assistant'):cfg.team)));if(m.author==='bot')nl.appendChild(el('span','ai-badge','AI'));stack.appendChild(nl);}grp.appendChild(stack);log.appendChild(grp);}\n"
            + "  var st=grp.lastChild;var p=m.payload||{};var pn=payloadNodes(m,base,m.author!=='visitor'&&p.type==='choices'&&!m._answered&&!W.picked[m.id]?function(o,box,b){choose(m,o,box,b);}:null);\n"
            + "  if(p.type==='choices'&&pn[0]&&W.picked[m.id]){[].forEach.call(pn[0].children,function(b){if(b.textContent===W.picked[m.id])b.classList.add('picked');});}\n"
            + "  if(m.deleted){var db=el('div','bub del',T('deleted','This message was deleted.'));st.appendChild(db);}else if((m.text&&p.type!=='card')||p.type==='file'||!pn.length){var bub=el('div','bub'+(p.type==='file'?' media':''));if(m.text&&p.type!=='file')bub.appendChild(linkText(m.text));if(m.edited)bub.appendChild(el('span','edited',' '+T('edited','(edited)')));if(mine&&Date.now()-m.time<EDIT_MS)bub.appendChild(msgActions(m,p.type==='file'));if(p.type==='file')pn.forEach(function(x){bub.appendChild(x);});bub.title=hhmm(m.time);st.appendChild(bub);}\n"
            + "  if(p.type==='choices'||p.type==='card')pn.forEach(function(x){st.appendChild(x);});\n"
            + "  prev=m;var nxt=W.msgs[W.msgs.indexOf(m)+1];if(!nxt||nxt.author!==m.author||nxt.name!==m.name||nxt.time-m.time>=300000||isEvent(nxt)){var meta=el('div','meta',hhmm(m.time));if(m===lastMine&&W.conv.seenAt&&W.conv.seenAt>=m.time){meta.appendChild(document.createTextNode(' \\u00b7 '+T('seen','Seen')));}st.appendChild(meta);}});\n"
            + " if(W.agentTyping){var t=el('div','typing');var g2=el('div','grp');g2.style.margin='0';g2.appendChild(avatar(W.agentTyping,28));var b2=el('div','bub');var d=el('span','dots');add(d,el('i'),el('i'),el('i'));b2.appendChild(d);g2.appendChild(b2);add(t,g2,el('span',null,T('typing','{name} is typing\\u2026').replace('{name}',W.agentTyping)));log.appendChild(t);}\n"
            + " if(near||!renderLog.done){log.scrollTop=log.scrollHeight;[].forEach.call(log.querySelectorAll('img'),function(i){if(!i.complete)i.addEventListener('load',function(){log.scrollTop=log.scrollHeight;});});}renderLog.done=true;}\n"
            + "function choose(m,o,box,b){if(W.sending)return;W.picked[m.id]=o;[].forEach.call(box.children,function(x){x.disabled=true;});b.classList.add('picked');post(o);}\n"
            + "function renderEmail(){var bar=$('emailbar');bar.textContent='';var need=W.conv&&W.conv.needsEmail;bar.hidden=true;$('mailchip').hidden=true;if(!need)return;\n"
            + " if(!W.emailOpen){$('mailchip').hidden=false;return;}\n"
            + " bar.hidden=false;var p=el('p');var si=cfg.login&&!W.conv.signedIn;var x=el('button');x.type='button';x.setAttribute('aria-label',T('notNow','Not now'));x.appendChild(icon('x',14));x.onclick=function(){W.emailOpen=false;renderEmail();};add(p,icon('mail',16),el('span',null,si?T('signInPrompt','Sign in so we know it\\'s you, or get notified by email when we reply.'):T('notifyPrompt','Get notified by email when we reply, even after you leave.')),x);\n"
            + " var f=el('form');var i=el('input');i.type='email';i.required=true;i.placeholder='you@example.com';i.setAttribute('aria-label',T('emailAddress','Email address'));var s=el('button',null,T('notify','Notify me'));var er=el('div','err');er.hidden=true;\n"
            + " f.onsubmit=function(e){e.preventDefault();s.disabled=true;vapi('POST',cid()+'/email',{email:i.value.trim()}).then(function(){W.conv.needsEmail=false;W.conv.email=i.value.trim();renderEmail();renderFoot();}).catch(function(){er.hidden=false;er.textContent=T('badEmail','That does not look like an email address.');s.disabled=false;});};add(f,i,s);add(bar,p);if(si)bar.appendChild(signInButton('si big'));add(bar,f,er);}\n"
            + "$('mailchip').onclick=function(){W.emailOpen=true;renderEmail();var i=document.querySelector('#emailbar input');if(i)i.focus();};\n"
            + "function renderFoot(){var f=$('foot');f.textContent='';if(W.conv&&W.conv.email){var b=el('button',null,T('transcript','Email me this conversation'));b.type='button';b.onclick=function(){vapi('POST',cid()+'/transcript',{}).then(function(){f.textContent=T('transcriptSent','Transcript sent to {email}').replace('{email}',W.conv.email);}).catch(function(){f.textContent=T('transcriptRecent','The transcript was sent recently.');});};f.appendChild(b);}}\n"
            + "function loginUrl(){var ret=location.origin+cfg.prefix+'/widget/signed-in';var u=cfg.login;return u.indexOf('{return}')>=0?u.replace('{return}',encodeURIComponent(ret)):u+(u.indexOf('?')>=0?'&':'?')+'return='+encodeURIComponent(ret);}\n"
            + "function signIn(){W.popup=window.open(loginUrl(),'cn1signin','width=480,height=640');}\n"
            + "function signInButton(cls){var b=el('button',cls,T('signIn','Sign in'));b.type='button';b.onclick=signIn;return b;}\n"
            + "function renderTrust(){var t=$('trust');t.textContent='';var c=W.conv;t.hidden=!(c&&!c.signedIn&&(c.human||c.email));if(t.hidden)return;add(t,icon('unlock',15),el('span',null,T('notSecure',\"You're not signed in, so we can't confirm who you are. Don't share passwords or payment details here.\")));if(cfg.login)t.appendChild(signInButton('si'));}\n"
            + "function signedIn(){if(!W.conv){renderAll();return;}vapi('POST',cid()+'/account',{}).then(function(){refresh();}).catch(function(e){showErr(e.message);});}\n"
            + "function renderAll(){renderHead();renderTrust();renderLog();renderEmail();renderFoot();}\n"
            + "function showErr(m){var e=$('werr');e.hidden=!m;e.textContent=m||'';}\n"
            + "function merge(list){var added=false;list.forEach(function(m){if(W.msgs.some(function(x){return x.id===m.id;}))return;W.msgs.push(m);W.last=Math.max(W.last,m.id);added=true;});if(added){W.msgs.sort(function(a,b){return a.id-b.id;});renderLog();renderHead();list.forEach(function(m){if(m.author!=='visitor'&&!isEvent(m))up({cn1message:{author:m.author,name:m.name||'',text:m.text||''}});});unread();}}\n"
            + "function rkey(){return 'cn1support.read.'+W.conv.id;}\n"
            + "function readMark(){try{var v=localStorage.getItem(rkey());return v==null?-1:+v;}catch(e){return W.readMem==null?-1:W.readMem;}}\n"
            + "function setRead(v){W.readMem=v;try{localStorage.setItem(rkey(),String(v));}catch(e){}}\n"
            + "function unread(){if(!W.conv)return;var r=readMark();if(r<0||W.visible&&!document.hidden){setRead(W.last);if(W.sentUnread!==0){W.sentUnread=0;up({cn1unread:0});}return;}\n"
            + " var n=0,lastM=null;W.msgs.forEach(function(m){if(m.id>r&&m.author!=='visitor'&&!isEvent(m)){n++;lastM=m;}});if(n===W.sentUnread)return;W.sentUnread=n;\n"
            + " var msg={cn1unread:n};if(lastM){var p=lastM.payload||{};msg.preview={name:lastM.name||(lastM.author==='bot'?(cfg.assistantName||T('assistant','AI assistant')):cfg.team),text:lastM.text||(p.type==='file'?T('sentFile','Sent a file'):T('newMessage','New message'))};ping();}up(msg);}\n"
            + "function ping(){try{var C=window.AudioContext||window.webkitAudioContext;if(!C)return;var a=W.audio||(W.audio=new C());var o=a.createOscillator(),g=a.createGain();o.frequency.value=880;g.gain.setValueAtTime(0.0001,a.currentTime);g.gain.exponentialRampToValueAtTime(0.08,a.currentTime+0.02);g.gain.exponentialRampToValueAtTime(0.0001,a.currentTime+0.25);o.connect(g);g.connect(a.destination);o.start();o.stop(a.currentTime+0.26);}catch(e){}}\n"
            + "function refresh(){if(!W.conv)return;vapi('GET',cid()+'?after='+W.last+(W.conv.rev!=null?'&rev='+W.conv.rev:'')).then(function(c){var msgs=c.messages||[];(c.updated||[]).forEach(applyUpd);c.messages=null;var em=W.conv.email;W.conv=c;if(em&&!c.email)c.email=em;W.agentTyping=c.agentTyping||null;merge(msgs);renderHead();renderTrust();renderEmail();renderFoot();renderLog();}).catch(function(){});}\n"
            + "function stream(){if(!W.conv||W.es)return;var t=tok();var es=new EventSource(VAPI+cid()+'/events?after='+W.last+(t?'&auth='+encodeURIComponent(t):''));W.es=es;\n"
            + " es.addEventListener('message',function(e){try{var m=JSON.parse(e.data);}catch(x){return;}merge([m]);if(m.author!=='visitor'){W.agentTyping=null;}if(isEvent(m)||m.author!=='visitor')refreshSoon();});\n"
            + " es.addEventListener('update',function(e){try{applyUpd(JSON.parse(e.data));}catch(x){}});\n"
            + " es.addEventListener('typing',function(e){try{var d=JSON.parse(e.data);}catch(x){return;}W.agentTyping=d.agent||null;renderLog();renderHead();});}\n"
            + "var rt=0;function refreshSoon(){clearTimeout(rt);rt=setTimeout(refresh,400);}\n"
            + "function ensure(){if(W.conv)return Promise.resolve(W.conv);var body={channel:'web',context:ctx||{}};if(W.proId)body.context.proactive=W.proId;if(qs.v)body.visitorId=qs.v.slice(0,64);if(W.ident.email)body.email=W.ident.email;if(W.ident.name)body.name=W.ident.name;\n"
            + " return vapi('POST','',body).then(function(c){var msgs=c.messages||[];c.messages=null;W.conv=c;up({cn1support:c.id});setRead(0);merge(msgs);stream();renderAll();return c;});}\n"
            + "function post(text){W.sending=true;showErr(null);sendDraft('');return ensure().then(function(){return vapi('POST',cid()+'/messages',{text:text});}).then(function(m){merge([m]);refreshSoon();}).catch(function(e){showErr(e.message);throw e;}).then(function(){W.sending=false;sync();},function(){W.sending=false;sync();});}\n"
            + "var ta=$('text'),sb=$('send');\n"
            + "function sync(){sb.disabled=W.sending||!ta.value.trim();}\n"
            + "function grow(){ta.style.height='auto';ta.style.height=Math.min(120,ta.scrollHeight)+'px';}\n"
            + "function sendDraft(v){if(!W.conv||v===W.draftSent)return;W.draftSent=v;vapi('POST',cid()+'/typing',{draft:v.slice(0,500)}).catch(function(){});}\n"
            + "ta.oninput=function(){grow();sync();clearTimeout(W.draftT);W.draftT=setTimeout(function(){sendDraft(ta.value);},300);};\n"
            + "ta.onblur=function(){clearTimeout(W.draftT);sendDraft('');};\n"
            + "ta.onkeydown=function(e){if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing){e.preventDefault();go();}};\n"
            + "sb.onclick=go;\n"
            + "function go(){var t=ta.value.trim();if(!t||W.sending)return;if(W.editing){var em=W.editing;W.editing=null;renderEditing();ta.value='';grow();vapi('POST',cid()+'/messages/'+em.id+'/edit',{text:t}).then(applyUpd).catch(function(x){showErr(x.message);ta.value=t;W.editing=em;renderEditing();sync();});return;}clearTimeout(W.draftT);ta.value='';grow();post(t).catch(function(){ta.value=t;sync();});}\n"
            + "$('attach').onclick=function(){$('file').click();};$('emojibtn').onclick=toggleEmoji;\n"
            + "$('file').onchange=function(){var f=this.files[0];this.value='';upload(f);};\n"
            + "function upload(f){if(!f)return;if(f.size>10*1024*1024){showErr(T('tooLarge','That file is larger than 10 MB.'));return;}W.sending=true;sync();showErr(null);ensure().then(function(){return vapi('POST',cid()+'/files',undefined,f);}).then(function(m){merge([m]);}).catch(function(e){showErr(e.message);}).then(function(){W.sending=false;sync();});}\n"
            + "$('log').addEventListener('scroll',function(){if(W.emailOpen&&W.conv&&W.conv.needsEmail&&this.scrollTop+this.clientHeight<this.scrollHeight-80){W.emailOpen=false;renderEmail();}},{passive:true});\n"
            + "window.addEventListener('message',function(e){if(W.popup&&e.source===W.popup&&e.origin===location.origin){var tk=e.data&&e.data.cn1token;if(typeof tk==='string'&&tk.indexOf('cn1s.')===0){setTok(tk);W.popup=null;signedIn();}return;}if(e.source!==parent||!PO||e.origin!==PO)return;var d=e.data||{};\n"
            + " if(typeof d.cn1visible==='boolean'){W.visible=d.cn1visible;unread();if(W.visible){var lg=$('log');lg.scrollTop=lg.scrollHeight;setTimeout(function(){lg.scrollTop=lg.scrollHeight;ta.focus();},50);}}\n"
            + " if(d.cn1identify&&typeof d.cn1identify==='object')identify(d.cn1identify);\n"
            + " if(d.cn1proactive&&typeof d.cn1proactive.text==='string'&&typeof d.cn1proactive.id==='string'&&!W.conv){W.pro=d.cn1proactive.text.slice(0,300);W.proId=d.cn1proactive.id.slice(0,40);renderLog();}});\n"
            + "document.addEventListener('visibilitychange',unread);\n"
            + "function identify(o){var em=typeof o.email==='string'?o.email.trim().slice(0,254):'',nm=typeof o.name==='string'?o.name.trim().slice(0,80):'';if(em)W.ident.email=em;if(nm)W.ident.name=nm;if(!W.conv)return;\n"
            + " if(em&&em!==W.conv.email)vapi('POST',cid()+'/email',{email:em}).then(function(){W.conv.email=em;W.conv.needsEmail=false;renderEmail();renderFoot();}).catch(function(){});\n"
            + " if(nm&&nm!==W.conv.name)vapi('POST',cid()+'/name',{name:nm}).then(function(){W.conv.name=nm;}).catch(function(){});}\n"
            + "document.addEventListener('keydown',function(e){if(e.key==='Escape'&&!e.defaultPrevented)up({cn1supportClose:true});});\n"
            + "ta.addEventListener('paste',function(e){var it=e.clipboardData&&e.clipboardData.files;if(it&&it.length){e.preventDefault();upload(it[0]);}});\n"
            + "document.body.addEventListener('dragover',function(e){e.preventDefault();});document.body.addEventListener('drop',function(e){e.preventDefault();var fl=e.dataTransfer&&e.dataTransfer.files;if(fl&&fl.length)upload(fl[0]);});\n"
            + "window.cn1Auth=tok();renderAll();sync();if(W.conv&&readMark()<0)setRead(W.last);unread();up({cn1ready:true});if(W.conv){up({cn1support:W.conv.id});stream();setInterval(refresh,10000);}else{setInterval(refresh,10000);}\n";
    static final String WIDGET_JS = WIDGET_JS_0;
    private static final String LOADER_JS_0 = "(function(){var s=document.currentScript;if(!s||window.__cn1SupportLoaded)return;window.__cn1SupportLoaded=true;\n"
            + "var base=s.src.replace(/\\/widget\\.js(\\?.*)?$/,'');var origin=new URL(base,location.href).origin;\n"
            + "var color=s.getAttribute('data-color')||'#1d6cf2';if(!/^#[0-9a-fA-F]{3,8}$/.test(color))color='#1d6cf2';\n"
            + "var label=s.getAttribute('data-label')||'Chat with us';var side=s.getAttribute('data-position')==='left'?'left':'right';\n"
            + "var key='cn1support.c',vkey='cn1support.v',okey='cn1support.open',id=null,vid=null;\n"
            + "function lsGet(k){try{return localStorage.getItem(k);}catch(e){return null;}}function lsSet(k,v){try{localStorage.setItem(k,v);}catch(e){}}\n"
            + "function ssGet(k){try{return sessionStorage.getItem(k);}catch(e){return null;}}function ssSet(k,v){try{if(v)sessionStorage.setItem(k,v);else sessionStorage.removeItem(k);}catch(e){}}\n"
            + "id=lsGet(key);vid=lsGet(vkey);\n"
            + "if(!vid){var r=new Uint8Array(12);(window.crypto||{getRandomValues:function(a){for(var i=0;i<a.length;i++)a[i]=Math.random()*256;return a;}}).getRandomValues(r);vid='';for(var i=0;i<r.length;i++)vid+=('0'+r[i].toString(16)).slice(-2);lsSet(vkey,vid);}\n"
            + "var api=window.cn1Support&&typeof window.cn1Support==='object'?window.cn1Support:{};window.cn1Support=api;\n"
            + "function cap(v,n){v=v==null?'':String(v);return v.length>n?v.slice(0,n):v;}\n"
            + "function context(){var c={page:cap(location.href,500),title:cap(flashOn?baseTitle:document.title,200),referrer:cap(document.referrer,500),language:cap(navigator.language,20),screen:screen.width+'x'+screen.height,userAgent:cap(navigator.userAgent,300)};\n"
            + " try{c.timezone=Intl.DateTimeFormat().resolvedOptions().timeZone;}catch(e){}\n"
            + " var d=api.context;if(d&&typeof d==='object'){var n=0;for(var k in d){if(Object.prototype.hasOwnProperty.call(d,k)&&d[k]!=null&&n<20){c[cap(k,40)]=cap(d[k],200);n++;}}}\n"
            + " var j=JSON.stringify(c);if(j.length>4000){delete c.userAgent;j=JSON.stringify(c).slice(0,4000);}return j;}\n"
            + "var NS='http://www.w3.org/2000/svg';function svg(d,sz,fill){var v=document.createElementNS(NS,'svg');v.setAttribute('viewBox','0 0 24 24');v.setAttribute('width',sz||'26');v.setAttribute('height',sz||'26');v.setAttribute('fill',fill||'#fff');var p=document.createElementNS(NS,'path');p.setAttribute('d',d);v.appendChild(p);return v;}\n"
            + "var CHAT='M12 3C6.5 3 2 6.6 2 11c0 2.4 1.3 4.6 3.4 6.1L4.5 21l4.3-2.3c1 .2 2.1.3 3.2.3 5.5 0 10-3.6 10-8s-4.5-8-10-8z',CLOSE='M19 6.4 17.6 5 12 10.6 6.4 5 5 6.4 10.6 12 5 17.6 6.4 19 12 13.4 17.6 19 19 17.6 13.4 12z';\n"
            + "var FONT='font:14px/1.4 -apple-system,BlinkMacSystemFont,\"Segoe UI\",Roboto,Helvetica,Arial,sans-serif;';\n"
            + "var b=document.createElement('button');b.type='button';b.setAttribute('aria-label',label);b.title=label;b.appendChild(svg(CHAT));\n"
            + "b.style.cssText='position:fixed;'+side+':20px;bottom:20px;width:58px;height:58px;border-radius:29px;border:0;padding:0;display:flex;align-items:center;justify-content:center;background:'+color+';box-shadow:0 6px 20px rgba(16,24,40,.25);cursor:pointer;z-index:2147483646;transition:transform .15s';\n"
            + "b.onmouseenter=function(){b.style.transform='scale(1.06)';};b.onmouseleave=function(){b.style.transform='';};\n"
            + "var badge=document.createElement('span');badge.setAttribute('aria-hidden','true');badge.style.cssText=FONT+'position:absolute;top:-3px;'+(side==='left'?'left':'right')+':-3px;min-width:20px;height:20px;padding:0 5px;box-sizing:border-box;border-radius:10px;background:#e5484d;color:#fff;font-size:11px;font-weight:700;line-height:20px;text-align:center;box-shadow:0 0 0 2px #fff;display:none';\n"
            + "var card=document.createElement('div');card.setAttribute('role','button');card.tabIndex=0;\n"
            + "card.style.cssText=FONT+'position:fixed;'+side+':20px;bottom:90px;width:280px;max-width:calc(100vw - 40px);box-sizing:border-box;background:#fff;color:#1f2937;border-radius:14px;padding:12px 34px 12px 14px;box-shadow:0 10px 32px rgba(16,24,40,.2);cursor:pointer;z-index:2147483646;display:none;text-align:left';\n"
            + "var cardName=document.createElement('div');cardName.style.cssText='font-size:12px;font-weight:650;color:#6b7280;margin-bottom:3px';\n"
            + "var cardText=document.createElement('div');cardText.style.cssText='display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden;word-break:break-word';\n"
            + "var cardX=document.createElement('button');cardX.type='button';cardX.setAttribute('aria-label','Dismiss');cardX.appendChild(svg(CLOSE,'14','#9ca3af'));cardX.style.cssText='position:absolute;top:6px;right:6px;width:24px;height:24px;border:0;background:transparent;border-radius:6px;cursor:pointer;display:flex;align-items:center;justify-content:center;padding:0';\n"
            + "card.appendChild(cardName);card.appendChild(cardText);card.appendChild(cardX);\n"
            + "cardX.onclick=function(e){e.stopPropagation();card.style.display='none';};\n"
            + "card.onclick=function(){if(pro){send({cn1proactive:pro});pro=null;}toggle(true);};card.onkeydown=function(e){if(e.key==='Enter'||e.key===' '){e.preventDefault();toggle(true);}};\n"
            + "var f=null,open=false,ready=false,queue=[],unread=0,baseTitle=document.title,flashT=0,flashOn=false,listeners=[],rateL=[],pro=null,locked=false,prevOverflow='';\n"
            + "function mobile(){return window.innerWidth<=480;}\n"
            + "function place(){if(!f)return;if(mobile()){f.style.cssText=f.dataset.base+'inset:0;width:100%;height:100%;max-width:none;max-height:none;border-radius:0;';}\n"
            + " else{f.style.cssText=f.dataset.base+side+':20px;bottom:90px;width:380px;height:620px;max-width:calc(100vw - 40px);max-height:calc(100vh - 110px);border-radius:16px;box-shadow:0 12px 40px rgba(16,24,40,.22);';}\n"
            + " f.style.display=open?'block':'none';b.style.display=open&&mobile()?'none':'flex';\n"
            + " var lock=open&&mobile();if(lock!==locked){locked=lock;if(lock){prevOverflow=document.documentElement.style.overflow;document.documentElement.style.overflow='hidden';}else{document.documentElement.style.overflow=prevOverflow;}}}\n"
            + "function send(m){if(f&&ready){f.contentWindow.postMessage(m,origin);}else{queue.push(m);}}\n"
            + "function frame(){if(f)return;f=document.createElement('iframe');f.title=label;f.setAttribute('allow','clipboard-write');\n"
            + " f.src=base+'/widget?v='+encodeURIComponent(vid)+'&color='+encodeURIComponent(color)+'&o='+encodeURIComponent(location.origin)+(id?'&c='+encodeURIComponent(id):'')+'#ctx='+encodeURIComponent(context());\n"
            + " f.dataset.base='position:fixed;border:0;background:#fff;z-index:2147483647;color-scheme:normal;';place();document.body.appendChild(f);}\n"
            + "function setUnread(n){unread=n;badge.textContent=n>9?'9+':String(n);badge.style.display=n>0&&!open?'block':'none';\n"
            + " if(n>0&&(!open||document.hidden)){if(!flashT){baseTitle=document.title;flashT=setInterval(function(){flashOn=!flashOn;document.title=flashOn?'('+unread+') New message':baseTitle;},1500);}}\n"
            + " else{clearInterval(flashT);flashT=0;if(flashOn){flashOn=false;document.title=baseTitle;}}}\n"
            + "function toggle(show){if(show===open&&f)return;open=show;ssSet(okey,show?'1':'');if(show){frame();card.style.display='none';badge.style.display='none';}\n"
            + " place();b.replaceChild(svg(show?CLOSE:CHAT),b.firstChild);b.setAttribute('aria-expanded',show?'true':'false');send({cn1visible:show});\n"
            + " if(show&&ready)f.focus();if(!show)b.focus({preventScroll:true});}\n"
            + "b.onclick=function(){toggle(!open);};\n"
            + "window.addEventListener('resize',place);\n"
            + "window.addEventListener('message',function(e){if(e.origin!==origin||!f||e.source!==f.contentWindow)return;var d=e.data||{};\n"
            + " if(d.cn1ready){ready=true;var q=queue;queue=[];f.contentWindow.postMessage({cn1visible:open},origin);q.forEach(function(m){f.contentWindow.postMessage(m,origin);});if(open)f.focus();}\n"
            + " if(typeof d.cn1support==='string'&&/^[A-Za-z0-9_-]{1,80}$/.test(d.cn1support)){id=d.cn1support;lsSet(key,id);}\n"
            + " if(typeof d.cn1unread==='number'&&d.cn1unread>=0){setUnread(Math.min(99,d.cn1unread|0));\n"
            + "  if(!open&&d.cn1unread>0&&d.preview&&typeof d.preview.text==='string'){cardName.textContent=cap(d.preview.name||label,60);cardText.textContent=cap(d.preview.text,300);card.style.display='block';}\n"
            + "  if(d.cn1unread===0)card.style.display='none';}\n"
            + " if(d.cn1message&&typeof d.cn1message==='object'){var m={author:cap(d.cn1message.author,20),name:cap(d.cn1message.name,80),text:cap(d.cn1message.text,2000)};listeners.slice().forEach(function(fn){try{fn(m);}catch(x){}});}\n"
            + " if(typeof d.cn1rating==='number'&&d.cn1rating>=1&&d.cn1rating<=5){var r=d.cn1rating|0;rateL.slice().forEach(function(fn){try{fn(r);}catch(x){}});}\n"
            + " if(d.cn1supportClose)toggle(false);});\n"
            + "api.open=function(){toggle(true);};api.close=function(){toggle(false);};api.toggle=function(){toggle(!open);};api.isOpen=function(){return open;};\n"
            + "api.identify=function(o){if(!o||typeof o!=='object')return;var m={};if(typeof o.email==='string')m.email=cap(o.email,254);if(typeof o.name==='string')m.name=cap(o.name,80);frame();send({cn1identify:m});};\n"
            + "api.onMessage=function(fn){if(typeof fn==='function')listeners.push(fn);};\n"
            + "api.onRating=function(fn){if(typeof fn==='function')rateL.push(fn);};\n"
            + "// Messages the team offers before the visitor writes, shown once each in\n"
            + "// the preview card; only to a visitor with no conversation yet.\n"
            + "function proactive(){var rs=window.cn1SupportProactive;if(!Array.isArray(rs)||id)return;rs.slice(0,20).forEach(function(r){\n"
            + " if(!r||typeof r.id!=='string'||typeof r.text!=='string')return;if(typeof r.page==='string'&&location.pathname.indexOf(r.page)<0)return;\n"
            + " var k='cn1support.proactive.'+r.id;if(lsGet(k))return;setTimeout(function(){if(open||unread>0||id||lsGet(k)||card.style.display==='block')return;\n"
            + " lsSet(k,'1');pro={id:r.id,text:cap(r.text,300)};cardName.textContent=label;cardText.textContent=pro.text;card.style.display='block';},Math.min(3600,Math.max(0,+r.after||0))*1000);});}\n"
            + "function boot(){document.body.appendChild(b);b.appendChild(badge);document.body.appendChild(card);\n"
            + " if(ssGet(okey)==='1'){toggle(true);}else if(id){frame();}\n"
            + " var q=api.q;function run(a){if(a&&typeof api[a[0]]==='function')api[a[0]].apply(null,a.slice(1));}\n"
            + " // calls queued before the tag loaded run now; later pushes run at once\n"
            + " proactive();api.q={push:run};if(q&&q.length){for(var i=0;i<q.length;i++)run(q[i]);}}\n"
            + "if(document.body){boot();}else{document.addEventListener('DOMContentLoaded',boot);}\n"
            + "})();\n";
    static final String LOADER_JS = LOADER_JS_0;
    private static final String SIGNED_IN_JS_0 = "(function(){var cfg=JSON.parse(document.getElementById('cn1cfg').textContent),m=document.getElementById('m');\n"
            + "fetch(cfg.prefix+'/api/token',{credentials:'same-origin'}).then(function(r){return r.ok?r.json():null;}).then(function(j){\n"
            + " if(!j||!j.token){m.textContent=\"You're not signed in yet. Close this window and try again.\";return;}\n"
            + " if(window.opener){window.opener.postMessage({cn1token:j.token},location.origin);}\n"
            + " m.textContent='Signed in. You can close this window.';setTimeout(function(){window.close();},300);\n"
            + "}).catch(function(){m.textContent='Sign-in failed. Close this window and try again.';});})();\n";
    static final String SIGNED_IN_JS = SIGNED_IN_JS_0;

}
