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
import com.codename1.backend.Sse;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/// The HTML side of [SupportHandler]: the embeddable widget and the agents'
/// web inbox, both server-rendered fragments driven by htmx.
///
/// The pages load htmx and its SSE extension from a pinned CDN URL. Everything
/// else -- markup, styles, the loader script -- is generated here, so there is
/// nothing to deploy beside the server.
final class SupportWebPages {
    static final String HTMX = "https://unpkg.com/htmx.org@1.9.12/dist/htmx.min.js";
    static final String HTMX_SSE = "https://unpkg.com/htmx.org@1.9.12/dist/ext/sse.js";
    private static final String CSRF = "cn1.support.csrf";
    private static final String AGENT = "cn1.support.agent";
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
        if ("widget.js".equals(rest)) {
            return new HttpServer.Response(200, "text/javascript; charset=utf-8",
                    utf8(loaderScript())).header("Cache-Control", "public, max-age=300");
        }
        SupportConversation c = service().get(request.param("c"));
        if ("widget".equals(rest) && "GET".equals(method)) {
            return framable(html(200, widgetPage(c)));
        }
        if ("POST".equals(method)) {
            HttpServer.Response no = handler.limited(request, "widget/start".equals(rest));
            if (no != null) {
                return no;
            }
        }
        if ("widget/start".equals(rest) && "POST".equals(method)) {
            String text = request.param("text");
            if (text == null || text.trim().length() == 0) {
                return html(400, "");
            }
            SupportConversation fresh = service().start(null, request.param("name"),
                    request.param("email"), "web");
            service().visitorMessage(fresh, text);
            return HttpServer.Response.text(200, "").header("HX-Redirect",
                    p() + "/widget?c=" + fresh.getId());
        }
        if (c == null) {
            return html(404, "<p class=\"note\">This conversation has ended.</p>");
        }
        if ("widget/events".equals(rest) && "GET".equals(method)) {
            return htmlStream(request, c);
        }
        if ("widget/extra".equals(rest) && "GET".equals(method)) {
            return html(200, extra(c, null));
        }
        if (!"POST".equals(method)) {
            return html(405, "");
        }
        if ("widget/send".equals(rest)) {
            String text = request.param("text");
            if (text != null && text.trim().length() > 0) {
                try {
                    service().visitorMessage(c, text);
                } catch (IllegalArgumentException full) {
                    return html(400, extra(c, full.getMessage()));
                }
            }
            return html(200, "");
        }
        if ("widget/email".equals(rest)) {
            boolean ok = service().setEmail(c, request.param("email"));
            return html(200, extra(c, ok ? null : "That doesn't look like an email address."));
        }
        if ("widget/human".equals(rest)) {
            service().handoff(c, "The visitor asked for a person.");
            return html(200, extra(c, null));
        }
        if ("widget/transcript".equals(rest)) {
            boolean ok = service().visitorTranscript(c);
            return html(200, extra(c, ok ? "We emailed you the transcript."
                    : c.getEmail() == null ? "Leave your email address first."
                    : "The transcript was sent a few minutes ago."));
        }
        return html(404, "");
    }

    String loaderScript() {
        return "(function(){var s=document.currentScript;if(!s)return;"
                + "var base=s.src.replace(/\\/widget\\.js(\\?.*)?$/,'');"
                + "var origin=new URL(base,location.href).origin;"
                + "var color=s.getAttribute('data-color')||'#2563eb';"
                + "var label=s.getAttribute('data-label')||'Chat with us';"
                + "var key='cn1support.c';var id=null;try{id=localStorage.getItem(key);}catch(e){}"
                + "var b=document.createElement('button');b.type='button';b.setAttribute('aria-label',label);"
                + "b.textContent='\\u2709';b.title=label;"
                + "b.style.cssText='position:fixed;right:20px;bottom:20px;width:56px;height:56px;"
                + "border-radius:28px;border:0;background:'+color+';color:#fff;font-size:24px;"
                + "box-shadow:0 4px 14px rgba(0,0,0,.25);cursor:pointer;z-index:2147483646';"
                + "var f=null;b.onclick=function(){if(!f){f=document.createElement('iframe');"
                + "f.title=label;f.src=base+'/widget'+(id?'?c='+encodeURIComponent(id):'');"
                + "f.style.cssText='position:fixed;right:20px;bottom:88px;width:370px;height:540px;"
                + "max-width:calc(100vw - 40px);max-height:calc(100vh - 110px);border:0;"
                + "border-radius:14px;box-shadow:0 8px 30px rgba(0,0,0,.25);background:#fff;"
                + "z-index:2147483647';document.body.appendChild(f);}"
                + "else{f.style.display=f.style.display==='none'?'block':'none';}};"
                + "window.addEventListener('message',function(e){if(e.origin!==origin)return;"
                + "var d=e.data||{};if(d.cn1support){id=d.cn1support;try{localStorage.setItem(key,id);}catch(x){}}"
                + "if(d.cn1supportClose&&f){f.style.display='none';}});"
                + "if(document.body){document.body.appendChild(b);}else{"
                + "document.addEventListener('DOMContentLoaded',function(){document.body.appendChild(b);});}"
                + "})();";
    }

    String widgetPage(SupportConversation c) {
        StringBuilder b = new StringBuilder(4096);
        head(b, service().getTeamName());
        b.append("<body hx-ext=\"sse\" class=\"widget\">");
        b.append("<header><strong>").append(esc(service().getTeamName()))
                .append("</strong><button type=\"button\" class=\"x\" aria-label=\"Close\""
                        + " onclick=\"parent.postMessage({cn1supportClose:true},'*')\">&times;</button></header>");
        long last = 0;
        if (c == null) {
            b.append("<main id=\"log\">");
            b.append(bubble("bot", service().getAssistant() == null ? service().getTeamName()
                    : service().getAssistantName(), "Hi! How can we help?", 0));
            b.append("</main>");
            b.append("<form class=\"send\" hx-post=\"").append(p()).append("/widget/start\">")
                    .append("<input name=\"text\" autocomplete=\"off\" aria-label=\"Message\""
                            + " placeholder=\"Write a message...\" required maxlength=\"4000\">")
                    .append("<button>Send</button></form>");
        } else {
            List<SupportMessage> list = service().visitorMessages(c, 0);
            b.append("<main id=\"log\" sse-connect=\"").append(p()).append("/widget/events?c=")
                    .append(c.getId());
            for (SupportMessage m : list) {
                last = Math.max(last, m.getId());
            }
            b.append("&amp;after=").append(last).append("\" sse-swap=\"message\" hx-swap=\"beforeend\">");
            for (SupportMessage m : list) {
                b.append(messageHtml(m));
            }
            b.append("</main>");
            b.append("<div id=\"extra\" hx-get=\"").append(p()).append("/widget/extra?c=")
                    .append(c.getId()).append("\" hx-trigger=\"every 6s\">").append(extra(c, null))
                    .append("</div>");
            b.append("<form class=\"send\" hx-post=\"").append(p()).append("/widget/send\" hx-swap=\"none\""
                    + " hx-on::after-request=\"this.reset()\">")
                    .append("<input type=\"hidden\" name=\"c\" value=\"").append(c.getId()).append("\">")
                    .append("<input name=\"text\" autocomplete=\"off\" aria-label=\"Message\""
                            + " placeholder=\"Write a message...\" required maxlength=\"4000\">")
                    .append("<button>Send</button></form>");
            b.append("<script>parent.postMessage({cn1support:'").append(c.getId()).append("'},'*');</script>");
        }
        b.append("<script>(function(){var l=document.getElementById('log');l.scrollTop=l.scrollHeight;"
                + "document.body.addEventListener('htmx:sseMessage',function(){l.scrollTop=l.scrollHeight;});})();"
                + "</script></body></html>");
        return b.toString();
    }

    String extra(SupportConversation c, String notice) {
        StringBuilder b = new StringBuilder();
        if (notice != null) {
            b.append("<p class=\"note\">").append(esc(notice)).append("</p>");
        }
        if (c.getEmail() == null && c.isHumanMode()) {
            b.append("<form class=\"email\" hx-post=\"").append(p()).append("/widget/email\""
                    + " hx-target=\"#extra\"><input type=\"hidden\" name=\"c\" value=\"")
                    .append(c.getId()).append("\"><input type=\"email\" name=\"email\" required"
                            + " aria-label=\"Email\" placeholder=\"you@example.com\"><button>Notify me</button></form>");
        }
        b.append("<div class=\"actions\">");
        if (!c.isHumanMode()) {
            b.append(actionButton(c, "human", "Talk to a person"));
        }
        if (c.getEmail() != null) {
            b.append(actionButton(c, "transcript", "Email me this conversation"));
        }
        b.append("</div>");
        return b.toString();
    }

    private String actionButton(SupportConversation c, String action, String label) {
        return "<button type=\"button\" class=\"link\" hx-post=\"" + p() + "/widget/" + action
                + "\" hx-vals='{\"c\":\"" + c.getId() + "\"}' hx-target=\"#extra\">" + esc(label)
                + "</button>";
    }

    private HttpServer.Response htmlStream(HttpServer.Request request, final SupportConversation c) {
        final long start = SupportHandler.after(request);
        final long life = handler.getStreamMillis();
        final long poll = handler.getPollMillis();
        return Sse.stream(request, new Sse.Producer() {
            @Override
            public void produce(Sse.Events events) throws IOException {
                long last = start;
                String resume = events.lastEventId();
                if (resume != null) {
                    // EventSource reconnects to the same URL after the stream
                    // ends; without this every message since the page loaded
                    // would arrive again.
                    try {
                        last = Math.max(last, Long.parseLong(resume));
                    } catch (NumberFormatException e) {
                        // keep the query's position
                    }
                }
                long until = System.currentTimeMillis() + life;
                long idle = 0;
                while (System.currentTimeMillis() < until) {
                    for (SupportMessage m : service().visitorMessages(c, last)) {
                        events.event("message").id(String.valueOf(m.getId())).data(messageHtml(m));
                        last = m.getId();
                        idle = 0;
                    }
                    idle += poll;
                    if (idle >= 15000) {
                        events.ping();
                        idle = 0;
                    }
                    try {
                        // never Object.wait: see SupportHandler.stream
                        Thread.sleep(poll);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        });
    }

    String messageHtml(SupportMessage m) {
        return bubble(SupportHandler.authorName(m.getAuthor()), m.getAuthorName(), m.getText(),
                m.getTimestamp());
    }

    static String bubble(String kind, String name, String text, long time) {
        StringBuilder b = new StringBuilder();
        b.append("<div class=\"msg ").append(kind).append("\">");
        if (!"visitor".equals(kind) && !"system".equals(kind)) {
            b.append("<span class=\"who\">").append(esc(name)).append("</span>");
        }
        b.append("<div class=\"text\">").append(escMultiline(text)).append("</div>");
        if (time > 0 && !"system".equals(kind)) {
            b.append("<time>").append(new SimpleDateFormat("HH:mm").format(new Date(time)))
                    .append("</time>");
        }
        b.append("</div>");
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
        if ("POST".equals(method)) {
            Object expected = session.getAttribute(CSRF);
            String got = request.getHeader("X-Support-Csrf");
            if (!(expected instanceof String) || got == null
                    || !SupportHandler.constantTimeEquals((String) expected, got)) {
                return html(403, "<p>Session expired; reload the page.</p>");
            }
            if ("admin/logout".equals(rest)) {
                session.invalidate();
                return HttpServer.Response.text(200, "").header("HX-Redirect", p() + "/admin");
            }
        }
        if ("admin".equals(rest)) {
            return html(200, adminPage(agent, (String) session.getAttribute(CSRF)));
        }
        if ("admin/list".equals(rest)) {
            return html(200, adminList(request.param("status")));
        }
        if (!rest.startsWith("admin/c/")) {
            return html(404, "");
        }
        String[] parts = SupportHandler.segments(rest.substring("admin/c/".length()));
        SupportConversation c = service().get(parts[0]);
        if (c == null) {
            return html(404, "<p>No such conversation.</p>");
        }
        String action = parts.length > 1 ? parts[1] : "";
        if ("GET".equals(method)) {
            if ("messages".equals(action)) {
                return html(200, adminMessages(c));
            }
            service().markReadByAgents(c);
            return html(200, adminConversation(c));
        }
        if ("reply".equals(action)) {
            String text = request.param("text");
            if (text != null && text.trim().length() > 0) {
                service().agentMessage(c, agent, text, request.param("internal") != null);
            }
        } else if ("close".equals(action)) {
            service().close(c, true);
        } else if ("assistant".equals(action)) {
            service().returnToAssistant(c);
        } else if ("assign".equals(action)) {
            service().assign(c, agent);
        } else if ("transcript".equals(action)) {
            service().emailTranscript(c, c.getEmail());
        }
        return html(200, adminConversation(c));
    }

    String loginPage(String error) {
        StringBuilder b = new StringBuilder();
        head(b, service().getTeamName() + " inbox");
        b.append("<body class=\"login\"><form method=\"post\" action=\"").append(p())
                .append("/admin/login\"><h1>").append(esc(service().getTeamName()))
                .append(" inbox</h1>");
        if (error != null) {
            b.append("<p class=\"error\">").append(esc(error)).append("</p>");
        }
        b.append("<label>Agent token <input type=\"password\" name=\"token\" required"
                + " autocomplete=\"current-password\"></label><button>Sign in</button></form></body></html>");
        return b.toString();
    }

    String adminPage(String agent, String csrf) {
        StringBuilder b = new StringBuilder();
        head(b, service().getTeamName() + " inbox");
        b.append("<body class=\"admin\" hx-headers='{\"X-Support-Csrf\":\"").append(esc(csrf))
                .append("\"}'>");
        b.append("<header><strong>").append(esc(service().getTeamName()))
                .append(" inbox</strong><span>").append(esc(agent))
                .append(" <button class=\"link\" hx-post=\"").append(p())
                .append("/admin/logout\">Sign out</button></span></header>");
        b.append("<div class=\"panes\"><nav><div class=\"filters\">");
        String[][] filters = {{"pending", "Waiting"}, {"open", "Open"}, {"closed", "Closed"},
            {"all", "All"}};
        for (String[] f : filters) {
            b.append("<button class=\"link\" hx-get=\"").append(p()).append("/admin/list?status=")
                    .append(f[0]).append("\" hx-target=\"#list\">").append(f[1]).append("</button>");
        }
        b.append("</div><div id=\"list\" hx-get=\"").append(p())
                .append("/admin/list?status=all\" hx-trigger=\"load, every 4s\"></div></nav>")
                .append("<section id=\"conv\"><p class=\"empty\">Pick a conversation.</p></section></div>")
                .append("</body></html>");
        return b.toString();
    }

    String adminList(String status) {
        StringBuilder b = new StringBuilder();
        List<SupportConversation> list = service().inbox(SupportHandler.status(status), 200);
        if (list.isEmpty()) {
            b.append("<p class=\"empty\">No conversations.</p>");
        }
        for (SupportConversation c : list) {
            b.append("<a class=\"item ").append("PENDING".equals(c.getStatus().name()) ? "pending" : "")
                    .append("\" hx-get=\"").append(p()).append("/admin/c/").append(c.getId())
                    .append("\" hx-target=\"#conv\"><strong>").append(esc(who(c))).append("</strong>");
            if (c.getUnreadForAgents() > 0) {
                b.append("<span class=\"badge\">").append(c.getUnreadForAgents()).append("</span>");
            }
            b.append("<small>").append(esc(c.getChannel())).append(" &middot; ")
                    .append(statusLabel(c)).append("</small><span class=\"preview\">")
                    .append(esc(c.getLastPreview())).append("</span></a>");
        }
        return b.toString();
    }

    String adminConversation(SupportConversation c) {
        StringBuilder b = new StringBuilder();
        b.append("<div class=\"convhead\"><div><strong>").append(esc(who(c))).append("</strong><small>");
        if (c.getEmail() != null) {
            b.append(esc(c.getEmail())).append(" &middot; ");
        }
        b.append(esc(c.getChannel())).append(" &middot; ").append(statusLabel(c));
        if (c.getAssignedAgent() != null) {
            b.append(" &middot; ").append(esc(c.getAssignedAgent()));
        }
        b.append("</small></div><div class=\"actions\">");
        String base = p() + "/admin/c/" + c.getId();
        b.append("<button class=\"link\" hx-post=\"").append(base).append("/assign\" hx-target=\"#conv\">Assign to me</button>");
        if (c.isHumanMode() && service().getAssistant() != null) {
            b.append("<button class=\"link\" hx-post=\"").append(base)
                    .append("/assistant\" hx-target=\"#conv\">Back to assistant</button>");
        }
        if (c.getEmail() != null) {
            b.append("<button class=\"link\" hx-post=\"").append(base)
                    .append("/transcript\" hx-target=\"#conv\">Email transcript</button>");
        }
        if (c.getStatus() != SupportConversation.Status.CLOSED) {
            b.append("<button class=\"link danger\" hx-post=\"").append(base)
                    .append("/close\" hx-target=\"#conv\">Close</button>");
        }
        b.append("</div></div>");
        b.append("<div id=\"msgs\" class=\"log\" hx-get=\"").append(base)
                .append("/messages\" hx-trigger=\"every 3s\">").append(adminMessages(c)).append("</div>");
        b.append("<form class=\"send\" hx-post=\"").append(base).append("/reply\" hx-target=\"#conv\">")
                .append("<textarea name=\"text\" required aria-label=\"Reply\" placeholder=\"Reply...\"></textarea>")
                .append("<label><input type=\"checkbox\" name=\"internal\"> Internal note</label>")
                .append("<button>Send</button></form>");
        return b.toString();
    }

    String adminMessages(SupportConversation c) {
        StringBuilder b = new StringBuilder();
        for (SupportMessage m : service().agentMessages(c, 0)) {
            String kind = SupportHandler.authorName(m.getAuthor());
            // In the inbox the visitor is on the left and the team on the right,
            // the mirror of the widget.
            b.append("<div class=\"msg ").append(kind).append(" admin\"><span class=\"who\">")
                    .append(esc(m.getAuthorName())).append("</span><div class=\"text\">")
                    .append(escMultiline(m.getText())).append("</div>");
            if (m.getGuardNote() != null) {
                b.append("<div class=\"guard\" title=\"Prompt guard\">").append(esc(m.getGuardNote()))
                        .append("</div>");
            }
            b.append("<time>").append(new SimpleDateFormat("MMM d HH:mm").format(new Date(m.getTimestamp())))
                    .append("</time></div>");
        }
        return b.toString();
    }

    private static String who(SupportConversation c) {
        if (c.getVisitorName() != null && c.getVisitorName().length() > 0) {
            return c.getVisitorName();
        }
        if (c.getEmail() != null) {
            return c.getEmail();
        }
        return "Visitor " + c.getVisitorId().substring(0, Math.min(6, c.getVisitorId().length()));
    }

    private static String statusLabel(SupportConversation c) {
        switch (c.getStatus()) {
            case PENDING:
                return "waiting";
            case CLOSED:
                return "closed";
            default:
                return c.isHumanMode() ? "open" : "assistant";
        }
    }

    // ------------------------------------------------------------------ shared

    private void head(StringBuilder b, String title) {
        b.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>").append(esc(title)).append("</title>")
                .append("<script src=\"").append(HTMX).append("\"></script>")
                .append("<script src=\"").append(HTMX_SSE).append("\"></script>")
                .append("<style>").append(CSS).append("</style></head>");
    }

    static final String CSS = ":root{--bg:#fff;--fg:#111827;--muted:#6b7280;--line:#e5e7eb;"
            + "--me:#2563eb;--me-fg:#fff;--them:#f3f4f6;--note:#fef3c7;--danger:#dc2626}"
            + "@media (prefers-color-scheme:dark){:root{--bg:#111827;--fg:#f9fafb;--muted:#9ca3af;"
            + "--line:#374151;--them:#1f2937;--note:#422006}}"
            + "*{box-sizing:border-box}body{margin:0;font:15px/1.4 system-ui,-apple-system,Segoe UI,"
            + "Roboto,sans-serif;background:var(--bg);color:var(--fg)}"
            + "header{display:flex;justify-content:space-between;align-items:center;padding:12px 16px;"
            + "border-bottom:1px solid var(--line)}"
            + "button{font:inherit;cursor:pointer;border:0;border-radius:8px;padding:8px 14px;"
            + "background:var(--me);color:var(--me-fg)}button.link{background:none;color:var(--me);"
            + "padding:4px 6px}button.danger{color:var(--danger)}button.x{background:none;"
            + "color:var(--muted);font-size:22px;padding:0 6px}"
            + "input,textarea{font:inherit;padding:8px 10px;border:1px solid var(--line);"
            + "border-radius:8px;background:var(--bg);color:var(--fg);min-width:0}"
            + ".widget{display:flex;flex-direction:column;height:100vh}"
            + "#log,.log{flex:1;overflow-y:auto;padding:12px 16px;display:flex;flex-direction:column;gap:8px}"
            + ".msg{max-width:80%;padding:8px 12px;border-radius:14px;background:var(--them);"
            + "align-self:flex-start;min-width:0;overflow-wrap:anywhere}"
            + ".msg.visitor{align-self:flex-end;background:var(--me);color:var(--me-fg)}"
            + ".msg.system{align-self:center;background:none;color:var(--muted);font-size:13px;text-align:center}"
            + ".msg.note{background:var(--note);align-self:flex-end}"
            + ".msg.admin.visitor{align-self:flex-start;background:var(--them);color:var(--fg)}"
            + ".msg.admin.agent,.msg.admin.bot{align-self:flex-end}"
            + ".who{display:block;font-size:12px;font-weight:600;color:var(--muted)}"
            + ".msg.visitor .who{color:inherit}time{display:block;font-size:11px;opacity:.7;margin-top:2px}"
            + ".guard{font-size:12px;color:var(--danger);margin-top:4px}"
            + "form.send{display:flex;gap:8px;padding:10px 12px;border-top:1px solid var(--line)}"
            + "form.send input[name=text],form.send textarea{flex:1}"
            + "#extra{padding:0 12px}#extra .actions{display:flex;gap:4px;flex-wrap:wrap}"
            + "form.email{display:flex;gap:6px;margin:6px 0}form.email input{flex:1}"
            + ".note{color:var(--muted);font-size:13px;margin:6px 0}"
            + ".login{display:grid;place-items:center;min-height:100vh}.login form{display:grid;gap:12px;"
            + "width:min(360px,100% - 32px)}.login label{display:grid;gap:4px}.error{color:var(--danger)}"
            + ".admin{display:flex;flex-direction:column;height:100vh}.panes{flex:1;display:flex;min-height:0}"
            + "nav{width:320px;border-right:1px solid var(--line);overflow-y:auto}"
            + ".filters{display:flex;gap:2px;padding:8px;border-bottom:1px solid var(--line)}"
            + ".item{display:block;padding:10px 14px;border-bottom:1px solid var(--line);cursor:pointer;"
            + "color:inherit;text-decoration:none}.item:hover{background:var(--them)}"
            + ".item.pending strong::after{content:' \\2022';color:var(--danger)}"
            + ".item small,.convhead small{display:block;color:var(--muted)}"
            + ".preview{display:block;color:var(--muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
            + ".badge{float:right;background:var(--danger);color:#fff;border-radius:10px;padding:0 7px;font-size:12px}"
            + "#conv{flex:1;display:flex;flex-direction:column;min-width:0}"
            + ".convhead{display:flex;justify-content:space-between;gap:8px;padding:10px 16px;"
            + "border-bottom:1px solid var(--line);flex-wrap:wrap}.empty{color:var(--muted);padding:16px}"
            + "#conv form.send{flex-wrap:wrap}#conv textarea{min-height:60px;width:100%}"
            + "@media (max-width:700px){.panes{flex-direction:column}nav{width:auto;max-height:40vh;"
            + "border-right:0;border-bottom:1px solid var(--line)}}";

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

    /// Escaped, with line breaks kept as `<br>`; also keeps a fragment on one
    /// line, which an SSE data field needs.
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
}
