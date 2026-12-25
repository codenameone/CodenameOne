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

import com.codename1.components.SpanLabel;
import com.codename1.components.ToastBar;
import com.codename1.io.rest.Response;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;
import com.codenameone.office.OfficeVersion;
import com.codenameone.office.api.SupportApi;
import com.codenameone.office.api.SupportConversationDto;
import com.codenameone.office.api.SupportMessageDto;
import com.codenameone.office.api.SupportStatusDto;
import java.util.List;

/// Help > Contact Us: a conversation with the people who run the server this device is signed
/// in to, kept on that server. For the hosted service those people are Quantum Office's own
/// support; for an organization's server, its administrators. Administrators answer every
/// conversation from the Support section of Administration, and may start one with any account.
public final class SupportChat {
    /// The title of a person's own conversation.
    public static final String TITLE = "Contact Us";
    /// The title of the administrators' list of conversations.
    public static final String INBOX_TITLE = "Support";

    // how often an open conversation asks for new messages: a reply is a person typing, not a
    // stream, and a phone should not wake its radio more than this for it
    private static final int REFRESH_MS = 15000;

    // the reply count the last "support answered" note was shown for, so it is said once
    private static int announced;

    // starts signing in, set by the app: the chat needs an account and cannot sign in itself
    private static Runnable signIn = () -> { };

    private SupportChat() {
    }

    /// Sets how the chat starts a sign-in when it is opened signed out.
    ///
    /// #### Parameters
    ///
    /// - `r`: starts signing in to a server
    public static void signInWith(Runnable r) {
        signIn = r == null ? () -> { } : r;
    }

    /// Opens this person's conversation, or, signed out, a page that explains why the chat needs
    /// an account and offers the sign-in.
    ///
    /// #### Returns
    ///
    /// the page shown
    public static Form show() {
        SupportApi api = OfficeServer.isSignedIn() ? OfficeServer.supportApi() : null;
        Form f = api == null ? signedOut() : conversation(api, null);
        f.show();
        return f;
    }

    /// The administrators' list of conversations, newest first, with a way to start one.
    ///
    /// #### Returns
    ///
    /// the page shown
    public static Form inbox() {
        Form f = inbox(OfficeServer.supportApi());
        f.show();
        return f;
    }

    static Form inbox(final SupportApi api) {
        final Form f = page(INBOX_TITLE, new BorderLayout());
        final Container list = new Container(BoxLayout.y());
        list.setName("support.inbox");
        list.setScrollableY(true);
        Container start = new Container(new BorderLayout());
        start.setUIID("PageCard");
        final TextField who = new TextField("", "Account to write to", 30, TextField.EMAILADDR);
        who.setName("support.startField");
        Button go = new Button("Write", "DialogButton");
        go.setName("support.start");
        go.addActionListener(e -> {
            String owner = who.getText().trim();
            if (owner.length() > 0 && api != null) {
                conversation(api, owner).show();
            }
        });
        start.add(BorderLayout.CENTER, who).add(BorderLayout.EAST, go);
        f.add(BorderLayout.NORTH, start);
        f.add(BorderLayout.CENTER, list);
        final Runnable load = () -> {
            if (api != null) {
                api.conversations(r -> CN.callSerially(() -> fillInbox(f, list, api, r)));
            }
        };
        load.run();
        UITimer.timer(REFRESH_MS, true, f, load);
        return f;
    }

    /// Says, once per new reply, that support has answered, with a way to open the conversation.
    /// Asked on reaching the file list; nothing happens signed out or when nothing is waiting.
    public static void checkForReplies() {
        SupportApi api = OfficeServer.isSignedIn() ? OfficeServer.supportApi() : null;
        if (api == null) {
            return;
        }
        api.status(r -> CN.callSerially(() -> {
            SupportStatusDto s = ok(r) ? r.getResponseData() : null;
            int unread = s == null ? 0 : s.unread();
            if (unread <= announced) {
                announced = Math.min(announced, unread);
                return;
            }
            announced = unread;
            ToastBar.Status st = ToastBar.getInstance().createStatus();
            st.setMessage(unread == 1 ? "Support answered your message. Tap to read it."
                    : "Support sent " + unread + " messages. Tap to read them.");
            st.setExpires(10000);
            st.setListener(e -> show());
            st.show();
        }));
    }

    static Form signedOut() {
        Form f = page(TITLE, BoxLayout.y());
        Container card = new Container(BoxLayout.y());
        card.setUIID("PageCard");
        Label head = new Label("Chat with us", "CardTitle");
        head.setMaterialIcon(FontImage.MATERIAL_CHAT);
        card.add(head);
        String why = "The chat lives on your Quantum Office server, so the answer reaches you on every "
                + "device you use. Sign in, and write to us from here.";
        SpanLabel text = new SpanLabel(why);
        text.setTextUIID("CardMeta");
        text.setName("support.signedOut");
        card.add(text);
        Button in = new Button("Sign in", "RaisedButton");
        in.setName("support.signIn");
        in.addActionListener(e -> signIn.run());
        card.add(in);
        f.add(card);
        return f;
    }

    /// One conversation.
    ///
    /// #### Parameters
    ///
    /// - `api`: the client
    /// - `owner`: whose conversation an administrator is answering, or null for this person's own
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    static Form conversation(final SupportApi api, final String owner) {
        final boolean admin = owner != null;
        final Form f = page(admin ? owner : TITLE, new BorderLayout());
        final Container list = new Container(BoxLayout.y());
        list.setName("support.list");
        list.setScrollableY(true);
        f.add(BorderLayout.CENTER, list);

        final SpanLabel problem = new SpanLabel("");
        problem.setTextUIID("CardMeta");
        problem.setName("support.problem");
        problem.setHidden(true);
        final TextArea field = new TextArea("", 2, 30);
        field.setUIID("ChatInputField");
        field.setGrowByContent(true);
        field.setGrowLimit(5);
        field.setHint(admin ? "Reply to " + owner : "Write your message");
        field.setName("support.field");
        final Button send = new Button("Send", "ChatSendButton");
        send.setName("support.send");
        Container input = new Container(new BorderLayout(), "ChatInput");
        input.add(BorderLayout.NORTH, problem).add(BorderLayout.CENTER, field).add(BorderLayout.EAST, send);
        f.add(BorderLayout.SOUTH, input);

        final Runnable load = () -> {
            if (admin) {
                api.conversation(owner, r -> CN.callSerially(() -> fill(f, list, r, admin)));
            } else {
                api.messages(r -> CN.callSerially(() -> fill(f, list, r, admin)));
            }
        };
        send.addActionListener(e -> {
            final String body = field.getText().trim();
            if (body.length() == 0) {
                return;
            }
            send.setEnabled(false);
            SupportMessageDto m = new SupportMessageDto(null, owner, null, admin, body, null, client());
            com.codename1.util.OnComplete<Response<SupportMessageDto>> done = r -> CN.callSerially(() -> {
                send.setEnabled(true);
                if (ok(r) && r.getResponseData() != null) {
                    field.setText("");
                    problem.setHidden(true);
                    empty(list);
                    add(list, r.getResponseData(), admin);
                    list.animateLayout(150);
                    reveal(list);
                } else {
                    // the message stays in the box, to send again
                    String why = r == null || r.getResponseCode() == 0
                            ? "We could not reach the server. Your message is still here; send it again."
                            : "The server did not take the message (" + r.getResponseCode() + "): "
                            + reason(r) + " Your message is still here.";
                    problem.setText(why);
                    problem.setHidden(false);
                    f.revalidate();
                    CN.announceForAccessibility(problem, why);
                }
            });
            if (admin) {
                api.reply(m, done);
            } else {
                api.send(m, done);
            }
        });
        load.run();
        UITimer.timer(REFRESH_MS, true, f, load);
        return f;
    }

    private static void fill(Form f, Container list, Response<List<SupportMessageDto>> r, boolean admin) {
        List<SupportMessageDto> all = ok(r) ? r.getResponseData() : null;
        if (all == null) {
            if (list.getComponentCount() == 0) {
                list.add(note(r != null && r.getResponseCode() == 0 ? "We could not reach the server."
                        : "The conversation could not be read (" + (r == null ? 0 : r.getResponseCode())
                        + ").", "support.error"));
                f.revalidate();
            }
            return;
        }
        if (all.size() == countMessages(list) && all.size() > 0) {
            return;
        }
        list.removeAll();
        if (all.isEmpty()) {
            list.add(note(admin ? "No messages yet. Write the first one below."
                    : "Ask us anything about Quantum Office, or tell us what went wrong. The people who run "
                    + serverName() + " answer here, and we let you know when they do.", "support.empty"));
        }
        for (SupportMessageDto m : all) {
            add(list, m, admin);
        }
        f.revalidate();
        reveal(list);
    }

    private static void fillInbox(Form f, Container list, final SupportApi api,
            Response<List<SupportConversationDto>> r) {
        List<SupportConversationDto> all = ok(r) ? r.getResponseData() : null;
        list.removeAll();
        if (all == null) {
            list.add(note(r != null && r.getResponseCode() == 403 ? "Only an administrator of this server "
                    + "can read support conversations." : "The conversations could not be read ("
                    + (r == null ? 0 : r.getResponseCode()) + ").", "support.error"));
        } else if (all.isEmpty()) {
            list.add(note("Nobody has written yet. A message someone sends from Help > Contact Us appears "
                    + "here.", "support.empty"));
        } else {
            for (final SupportConversationDto c : all) {
                Container row = new Container(new BorderLayout());
                row.setUIID("PageCard");
                row.setName("support.row-" + c.owner());
                // the whole row opens the conversation; its name is the button a reader lands on
                Button who = new Button(c.owner(), "CardTitle");
                who.setName("support.open-" + c.owner());
                who.setAccessibilityText("Open the conversation with " + c.owner()
                        + (c.unread() > 0 ? ", " + c.unread() + " unread" : ""));
                who.addActionListener(e -> conversation(api, c.owner()).show());
                SpanLabel last = new SpanLabel((c.lastFromSupport() ? "You: " : "") + clip(c.lastBody(), 140));
                last.setTextUIID("CardMeta");
                row.add(BorderLayout.CENTER, BoxLayout.encloseY(who, last));
                if (c.unread() > 0) {
                    Label badge = new Label(String.valueOf(c.unread()), "BetaBadge");
                    badge.setName("support.unread-" + c.owner());
                    row.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(badge));
                }
                row.setLeadComponent(who);
                list.add(row);
            }
        }
        f.revalidate();
    }

    // a message as a bubble: this side's on the right, the other side's on the left
    private static void add(Container list, SupportMessageDto m, boolean admin) {
        boolean mine = m.fromSupport() == admin;
        SpanLabel bubble = new SpanLabel(m.body());
        bubble.setUIID(mine ? "ChatBubbleUser" : "ChatBubbleAssistant");
        bubble.setTextUIID("ChatBubbleText");
        bubble.setName("support.message");
        String who = m.fromSupport() ? (admin ? "You" : "Support") : (admin ? m.owner() : "You");
        StringBuilder meta = new StringBuilder(who == null ? "" : who);
        if (m.createdAt() != null && m.createdAt().length() >= 16) {
            meta.append(", ").append(m.createdAt().substring(0, 10)).append(' ')
                    .append(m.createdAt().substring(11, 16));
        }
        if (admin && !m.fromSupport() && m.client() != null && m.client().length() > 0) {
            // what the person was running, for the answer
            meta.append(" - ").append(m.client());
        }
        Label line = new Label(meta.toString(), "ChatBubbleSystem");
        Container row = new Container(new FlowLayout(mine ? Component.RIGHT : Component.LEFT), "ChatBubbleRow");
        row.add(BoxLayout.encloseY(bubble, line));
        row.putClientProperty("support.message", Boolean.TRUE);
        bubble.setAccessibilityText(who + ": " + m.body());
        list.add(row);
    }

    private static int countMessages(Container list) {
        int n = 0;
        for (int i = 0; i < list.getComponentCount(); i++) {
            if (list.getComponentAt(i).getClientProperty("support.message") != null) {
                n++;
            }
        }
        return n;
    }

    // removes the "no messages yet" or error note before the first message goes in
    private static void empty(Container list) {
        if (countMessages(list) == 0) {
            list.removeAll();
        }
    }

    private static void reveal(Container list) {
        if (list.getComponentCount() > 0) {
            list.scrollComponentToVisible(list.getComponentAt(list.getComponentCount() - 1));
        }
    }

    private static SpanLabel note(String text, String name) {
        SpanLabel s = new SpanLabel(text);
        s.setTextUIID("CardMeta");
        s.setName(name);
        return s;
    }

    // a page whose Back returns to the page it was opened from
    private static Form page(String title, com.codename1.ui.layouts.Layout layout) {
        final Form previous = CN.getCurrentForm();
        Form f = new Form(title, layout);
        if (previous != null) {
            if (f.getToolbar() != null) {
                f.getToolbar().setBackCommand("Back", e -> previous.showBack());
            } else {
                f.setBackCommand(com.codename1.ui.Command.create("Back", null, e -> previous.showBack()));
            }
        }
        return f;
    }

    // what this person runs, sent with every message so the answer can address it
    static String client() {
        return "Quantum Office " + OfficeVersion.describe() + " on " + CN.getPlatformName();
    }

    private static String serverName() {
        String n = OfficeServer.name();
        return n == null ? "your server" : n;
    }

    private static String reason(Response<?> r) {
        Object d = r.getResponseData();
        String s = d instanceof String ? (String) d : null;
        if (s != null) {
            // the server's error JSON carries a "message"; anything else is shown as it is
            int at = s.indexOf("\"message\":\"");
            if (at >= 0) {
                int end = s.indexOf('"', at + 11);
                s = end > at ? s.substring(at + 11, end) : null;
            }
        }
        if (s == null || s.length() == 0 || s.length() > 200) {
            return "try again in a moment.";
        }
        return s.endsWith(".") ? s : s + ".";
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }

    private static boolean ok(Response<?> r) {
        return r != null && r.getResponseCode() >= 200 && r.getResponseCode() < 300;
    }
}
