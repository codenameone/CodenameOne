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
package com.codename1.support;

import com.codename1.components.Avatar;
import com.codename1.components.ChatBubble;
import com.codename1.messaging.ChatEntry;
import com.codename1.components.ChatView;
import com.codename1.components.MessagingBinding;
import com.codename1.components.SpanLabel;
import com.codename1.components.ToastBar;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Preferences;
import com.codename1.io.Util;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Draft;
import com.codename1.messaging.Participant;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Sheet;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.RoundRectBorder;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.UITimer;
import com.codename1.util.SuccessCallback;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The screens of [SupportInbox#show(String, String)]: the conversation list
/// with its views, and a conversation with the desk's actions, the visitor's
/// details and their live draft.
final class SupportInboxScreen {
    static final int BRAND = 0x2563eb;
    static final int AI = SupportChat.AI_COLOR;
    static final int AI_BG = 0xf1ecfe;
    static final int LINE = 0xe5e7eb;
    static final int MUTED = 0x6b7280;
    static final int INK = 0x111827;
    static final int NOTE_BG = 0xfef9c3;
    static final int NOTE_LINE = 0xfacc15;
    static final int SOFT = 0xf3f4f6;
    private static final String CANNED_KEY = "cn1.supportInbox.canned";
    private static final String[][] VIEWS = {{"open", "Open"}, {"mine", "Mine"},
        {"unassigned", "Unassigned"}, {"snoozed", "Snoozed"}, {"resolved", "Resolved"}};

    private final SupportInbox inbox;
    private final Form listForm = new Form("Inbox", new BorderLayout());
    private final Container tabs = new Container(BoxLayout.x());
    private final Container rows = new Container(BoxLayout.y());
    private final Button aiSwitch = new Button();
    private final Button quietSwitch = new Button();
    private final TextField search = new TextField("", "Search conversations", 20, TextField.ANY);
    private String view = "open";
    private String query = "";
    private int listSeq;
    private boolean reloadPending;
    private UITimer searchTimer;

    // the open conversation
    private Conversation open;
    private Form chatForm;
    private InboxView chat;
    private MessagingBinding binding;
    private final Label titleName = new Label();
    private final Label titleSub = new Label();
    private final Avatar titleAvatar = new Avatar();
    private final Container draftBox = new Container(BoxLayout.y());
    private final SpanLabel draftText = new SpanLabel();
    private final Container cannedBar = new Container(new FlowLayout());
    private final Button replyMode = new Button("Reply");
    private final Button noteMode = new Button("Internal note");
    private boolean note;
    private long typingAt;
    private UITimer typingStop;
    private long seenAt;

    // tablets and desktops show the list and the open conversation side by side
    private final boolean wide;
    private final Container listPane = new Container(new BorderLayout()) {
        @Override
        protected Dimension calcPreferredSize() {
            Dimension d = super.calcPreferredSize();
            if (wide) {
                d.setWidth(Display.getInstance().convertToPixels(95));
            }
            return d;
        }
    };
    private final Container convPane = new Container(new BorderLayout());

    private SupportInboxScreen(SupportInbox inbox) {
        this.inbox = inbox;
        // decided once, when the inbox opens; rotating a tablet keeps the layout
        // it opened with until the inbox is shown again
        Display d = Display.getInstance();
        wide = d.getDisplayWidth() >= d.convertToPixels(160);
    }

    static Form show(SupportInbox inbox) {
        final SupportInboxScreen s = new SupportInboxScreen(inbox);
        s.buildList();
        inbox.setChangeListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                s.changed(String.valueOf(evt.getSource()));
            }
        });
        inbox.connect().ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean value) {
                s.reload();
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                ToastBar.showErrorMessage(err.getMessage());
            }
        });
        s.listForm.show();
        return s.listForm;
    }

    // ------------------------------------------------------------- styling

    static Style box(Component c, int bg, int stroke, float radius) {
        Style s = c.getAllStyles();
        s.setBgColor(bg);
        s.setBgTransparency(255);
        s.setBorder(RoundRectBorder.create().cornerRadius(radius).strokeColor(stroke)
                .strokeOpacity(stroke < 0 ? 0 : 255));
        return s;
    }

    static void pad(Component c, int top, int bottom, int left, int right) {
        Style s = c.getAllStyles();
        s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        s.setPadding(top, bottom, left, right);
    }

    static void margin(Component c, int top, int bottom, int left, int right) {
        Style s = c.getAllStyles();
        s.setMarginUnit(Style.UNIT_TYPE_DIPS);
        s.setMargin(top, bottom, left, right);
    }

    static Font font(int style, int size) {
        return Font.createSystemFont(Font.FACE_SYSTEM, style, size);
    }

    /// Whether the visitor proved who they are. A signed-in visitor's name
    /// and address come from your server; anything else is what the visitor
    /// typed, which anyone can type, so the agent must not discuss an
    /// account on its strength.
    static Container identityBadge(Map d) {
        boolean signedIn = SupportJson.bool(d, "signedIn");
        boolean verified = SupportJson.bool(d, "emailVerified");
        Label icon = new Label();
        FontImage.setMaterialIcon(icon, signedIn ? FontImage.MATERIAL_VERIFIED_USER
                : FontImage.MATERIAL_GPP_MAYBE, 3);
        int fg = signedIn ? 0x166534 : 0x92400e;
        icon.getAllStyles().setFgColor(fg);
        String account = SupportJson.str(d, "account");
        String t = signedIn ? "Signed in" + (account == null ? "" : " as account " + account)
                + (verified ? ". The email is the account's." : ".")
                : SupportJson.str(d, "email") == null ? "Not signed in. We don't know who this is."
                : "Not signed in. The email was typed by the visitor and isn't verified;"
                + " don't discuss their account on its strength.";
        SpanLabel l = new SpanLabel(t);
        l.getTextAllStyles().setFgColor(fg);
        l.getTextAllStyles().setFont(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN,
                Font.SIZE_SMALL));
        Container row = BorderLayout.centerEastWest(l, null, icon);
        Style st = row.getAllStyles();
        st.setBgColor(signedIn ? 0xf0fdf4 : 0xfffbeb);
        st.setBgTransparency(255);
        st.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        st.setPadding(1, 1, 2, 2);
        st.setMarginUnit(Style.UNIT_TYPE_DIPS);
        st.setMargin(0, 1, 3, 3);
        row.setName("identity");
        return row;
    }

    static Label text(String t, int color, int style, int size) {
        Label l = new Label(t == null ? "" : t);
        l.getAllStyles().setFgColor(color);
        l.getAllStyles().setFont(font(style, size));
        pad(l, 0, 0, 0, 0);
        margin(l, 0, 0, 0, 0);
        return l;
    }

    static Label chip(String t, int bg, int fg) {
        Label l = text(t, fg, Font.STYLE_BOLD, Font.SIZE_SMALL);
        box(l, bg, -1, 2);
        pad(l, 0, 0, 1, 1);
        margin(l, 0, 0, 0, 1);
        return l;
    }

    static Button iconButton(char icon, int color, String label, ActionListener l) {
        Button b = new Button();
        b.setUIID("Label");
        b.getAllStyles().setFgColor(color);
        FontImage.setMaterialIcon(b, icon, 3.2f);
        b.setAccessibilityText(label);
        pad(b, 1, 1, 1, 1);
        b.addActionListener(l);
        return b;
    }

    static String who(Map s) {
        String n = SupportJson.str(s, "name");
        if (n == null) {
            n = SupportJson.str(s, "email");
        }
        if (n == null) {
            String v = SupportJson.str(s, "visitorId");
            if (v == null) {
                v = SupportJson.str(s, "id");
            }
            n = "Visitor " + (v == null ? "" : v.substring(0, Math.min(6, v.length())));
        }
        return n;
    }

    static String rel(long t) {
        if (t <= 0) {
            return "";
        }
        long d = (System.currentTimeMillis() - t) / 1000;
        if (d < 60) {
            return "now";
        }
        if (d < 3600) {
            return (d / 60) + "m";
        }
        if (d < 86400) {
            return (d / 3600) + "h";
        }
        if (d < 7 * 86400) {
            return (d / 86400) + "d";
        }
        // past a week a date says more than "41d", as the chat's day labels do
        java.util.Calendar c = java.util.Calendar.getInstance();
        int year = c.get(java.util.Calendar.YEAR);
        c.setTime(new java.util.Date(t));
        return new com.codename1.l10n.SimpleDateFormat(c.get(java.util.Calendar.YEAR) == year ? "MMM d"
                : "MMM d, yyyy").format(new java.util.Date(t));
    }

    /// "Last seen 5m ago", "Last seen now", "Last seen Mar 4".
    static String lastSeen(long t) {
        String r = rel(t);
        char last = r.length() == 0 ? ' ' : r.charAt(r.length() - 1);
        boolean ago = r.length() > 1 && r.charAt(0) >= '0' && r.charAt(0) <= '9'
                && (last == 'm' || last == 'h' || last == 'd');
        return "Last seen " + r + (ago ? " ago" : "");
    }

    static String status(Map c) {
        String st = SupportJson.str(c, "status");
        if ("closed".equals(st)) {
            return "Resolved";
        }
        if (SupportJson.num(c, "snoozedUntil") > 0) {
            return "Snoozed";
        }
        if ("pending".equals(st)) {
            return "Waiting";
        }
        if (!SupportJson.bool(c, "human")) {
            return "AI answering";
        }
        return "Open";
    }

    static void edt(Runnable r) {
        if (CN.isEdt()) {
            r.run();
        } else {
            CN.callSerially(r);
        }
    }

    /// Reports the outcome of a desk action with a toast.
    /// The last 30 days at a glance.
    private void insights() {
        inbox.metrics(30).ready(new SuccessCallback<Map>() {
            @Override
            public void onSucess(Map m) {
                if (m == null) {
                    ToastBar.showErrorMessage("That did not work; try again.");
                    return;
                }
                Container c = BoxLayout.encloseY(
                        stat("Conversations", SupportJson.num(m, "conversations") + " ("
                                + SupportJson.num(m, "web") + " web, " + SupportJson.num(m, "app") + " app)"),
                        stat("Reached a person", String.valueOf(SupportJson.num(m, "handedOff"))),
                        stat("First answer", duration(SupportJson.num(m, "firstResponseMedianMs"))),
                        stat("First answer by a person", duration(SupportJson.num(m, "firstHumanResponseMedianMs"))),
                        stat("Time to resolve", duration(SupportJson.num(m, "resolutionMedianMs"))),
                        stat("Satisfaction", SupportJson.num(m, "ratings") == 0 ? "No ratings yet"
                                : SupportJson.num(m, "csat") + "% happy, " + SupportJson.num(m, "ratings")
                                + " ratings"));
                com.codename1.ui.Dialog.show("Last 30 days", c, new Command[] {new Command("Close")});
            }
        });
    }

    private static Component stat(String label, String value) {
        Label l = new Label(label);
        l.getAllStyles().setFgColor(MUTED);
        Label v = new Label(value);
        return BorderLayout.centerEastWest(l, v, null);
    }

    /// A median as people say it: "4 min", "2 h", "under a minute".
    static String duration(long ms) {
        if (ms < 0) {
            return "-";
        }
        long min = ms / 60000;
        if (min < 1) {
            return "under a minute";
        }
        if (min < 120) {
            return min + " min";
        }
        long h = min / 60;
        return h < 48 ? h + " h" : h / 24 + " days";
    }

    /// Asks for a campaign: the text, who gets it and whether to mail it.
    private void campaign() {
        final com.codename1.ui.TextArea text = new com.codename1.ui.TextArea(4, 30);
        text.setHint("What everyone should hear");
        final com.codename1.ui.TextField subject = new com.codename1.ui.TextField();
        subject.setHint("Email subject (verified addresses only)");
        final com.codename1.ui.CheckBox recent = new com.codename1.ui.CheckBox("Active in the last 90 days");
        recent.setSelected(true);
        final com.codename1.ui.CheckBox signed = new com.codename1.ui.CheckBox("Signed-in visitors only");
        Container body = BoxLayout.encloseY(text, subject, recent, signed);
        Command send = new Command("Send");
        Command pick = com.codename1.ui.Dialog.show("Send to many", body,
                new Command[] {new Command("Cancel"), send});
        if (pick != send || text.getText().trim().length() == 0) { // NOPMD CompareObjectsWithEquals - the same command
            return;
        }
        String subj = subject.getText().trim();
        inbox.sendCampaign(text.getText().trim(), subj.length() == 0 ? null : subj,
                recent.isSelected() ? 90 : 0, signed.isSelected()).ready(new SuccessCallback<Map>() {
                    @Override
                    public void onSucess(Map r) {
                        if (r == null) {
                            ToastBar.showErrorMessage("That did not work; try again.");
                            return;
                        }
                        ToastBar.showInfoMessage("Sent to " + SupportJson.num(r, "chats")
                                + " conversations and " + SupportJson.num(r, "emails") + " addresses");
                    }
                });
    }

    static void report(com.codename1.util.AsyncResource<Boolean> r, final String done) {
        r.ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean ok) {
                if (ok.booleanValue()) {
                    if (done != null) {
                        ToastBar.showInfoMessage(done);
                    }
                } else {
                    ToastBar.showErrorMessage("That did not work; try again.");
                }
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                ToastBar.showErrorMessage(err.getMessage());
            }
        });
    }

    // ---------------------------------------------------------------- list

    private void buildList() {
        SupportChat.ensureToolbar(listForm);
        listForm.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_INSIGHTS,
                new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        insights();
                    }
                });
        listForm.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_CAMPAIGN,
                new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        campaign();
                    }
                });
        listForm.getContentPane().getAllStyles().setBgColor(0xffffff);
        listForm.getContentPane().getAllStyles().setBgTransparency(255);
        Container north = new Container(BoxLayout.y());
        pad(north, 1, 1, 2, 2);
        box(search, SOFT, -1, 2);
        pad(search, 1, 1, 2, 2);
        search.addDataChangedListener(new DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                if (searchTimer != null) {
                    searchTimer.cancel();
                }
                searchTimer = UITimer.timer(300, false, listForm, new Runnable() {
                    @Override
                    public void run() {
                        query = search.getText().trim();
                        reload();
                    }
                });
            }
        });
        tabs.setScrollableX(true);
        aiSwitch.setVisible(false);
        aiSwitch.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                final boolean on = !assistantOn();
                report(inbox.setAssistantEnabled(on), on ? "The AI assistant is on" : "The AI assistant is off");
            }
        });
        quietSwitch.setName("quiet");
        quietSwitch.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                final boolean on = !SupportJson.bool(inbox.listInfo(), "quiet");
                report(inbox.setQuietMode(on), on ? "Quiet mode is on: visitors see the team is away"
                        + " and nobody is alerted" : "Quiet mode is off");
            }
        });
        north.add(BorderLayout.centerEastWest(search, BoxLayout.encloseX(quietSwitch, aiSwitch), null));
        north.add(tabs);
        listPane.add(BorderLayout.NORTH, north);
        rows.setScrollableY(true);
        listPane.add(BorderLayout.CENTER, rows);
        if (wide) {
            listPane.getAllStyles().setBorder(Border.createCompoundBorder(null, null, null,
                    Border.createLineBorder(1, LINE)));
            listForm.add(BorderLayout.WEST, listPane);
            listForm.add(BorderLayout.CENTER, convPane);
            emptyConversation();
        } else {
            listForm.add(BorderLayout.CENTER, listPane);
        }
        renderTabs();
    }

    private boolean assistantOn() {
        return SupportJson.bool(inbox.listInfo(), "assistant");
    }

    private void renderTabs() {
        tabs.removeAll();
        Map counts = SupportJson.sub(inbox.listInfo(), "counts");
        for (final String[] v : VIEWS) {
            long n = counts == null ? 0 : SupportJson.num(counts, v[0]);
            Button b = new Button(v[1] + (n > 0 ? "  " + n : ""));
            boolean on = v[0].equals(view);
            SupportChat.pill(b, on ? BRAND : SOFT, on ? 0xffffff : INK);
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    view = v[0];
                    renderTabs();
                    reload();
                }
            });
            tabs.add(b);
        }
        Map info = inbox.listInfo();
        boolean configured = SupportJson.bool(info, "assistantConfigured");
        aiSwitch.setVisible(configured);
        if (configured) {
            boolean on = assistantOn();
            aiSwitch.setText(on ? "AI on" : "AI off");
            SupportChat.pill(aiSwitch, on ? AI : SOFT, on ? 0xffffff : MUTED);
            FontImage.setMaterialIcon(aiSwitch, FontImage.MATERIAL_AUTO_AWESOME, 3);
        }
        boolean quiet = SupportJson.bool(info, "quiet");
        quietSwitch.setText(quiet ? "Quiet" : SupportJson.bool(info, "away") ? "Away" : "Available");
        SupportChat.pill(quietSwitch, quiet ? 0x92400e : SOFT, quiet ? 0xffffff : MUTED);
        FontImage.setMaterialIcon(quietSwitch, quiet ? FontImage.MATERIAL_DO_NOT_DISTURB_ON
                : FontImage.MATERIAL_NOTIFICATIONS_ACTIVE, 3);
        tabs.setScrollableX(true);
        tabs.setScrollVisible(false);
        tabs.revalidateLater();
        listForm.revalidateLater();
    }

    void changed(String what) {
        if ("list".equals(what)) {
            if (open != null) {
                Map s = inbox.summary(open.getId());
                if (s != null && SupportJson.num(s, "unread") > 0) {
                    inbox.markRead(open, null);
                }
            }
            reloadSoon();
        } else if (open != null && what.equals(open.getId())) {
            renderConversation();
        }
    }

    private void reloadSoon() {
        if (reloadPending) {
            return;
        }
        reloadPending = true;
        UITimer.timer(400, false, new Runnable() {
            @Override
            public void run() {
                reloadPending = false;
                reload();
            }
        });
    }

    void reload() {
        final int seq = ++listSeq;
        inbox.listView(view, query).ready(new SuccessCallback<List<Map>>() {
            @Override
            public void onSucess(final List<Map> list) {
                edt(new Runnable() {
                    @Override
                    public void run() {
                        if (seq == listSeq) {
                            renderRows(list);
                        }
                    }
                });
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                ToastBar.showErrorMessage(err.getMessage());
            }
        });
    }

    private void renderRows(List<Map> list) {
        renderTabs();
        rows.removeAll();
        if (list.isEmpty()) {
            Container e = new Container(BoxLayout.yCenter());
            pad(e, 8, 8, 2, 2);
            Label i = new Label();
            FontImage.setMaterialIcon(i, FontImage.MATERIAL_INBOX, 8);
            i.getAllStyles().setFgColor(MUTED);
            i.getAllStyles().setAlignment(Component.CENTER);
            Label t = text(query.length() > 0 ? "No matches" : "All caught up", INK, Font.STYLE_BOLD,
                    Font.SIZE_MEDIUM);
            t.getAllStyles().setAlignment(Component.CENTER);
            e.add(i).add(t);
            rows.add(e);
        }
        for (Map s : list) {
            rows.add(row(s));
        }
        rows.revalidateLater();
    }

    private Component row(final Map s) {
        final String id = SupportJson.str(s, "id");
        final String name = who(s);
        long unread = SupportJson.num(s, "unread");
        Container r = new Container(new BorderLayout());
        Style rs = r.getAllStyles();
        rs.setBgColor(open != null && open.getId().equals(id) ? 0xeff6ff : 0xffffff);
        rs.setBgTransparency(255);
        rs.setBorder(Border.createCompoundBorder(null, Border.createLineBorder(1, LINE), null, null));
        pad(r, 2, 2, 2, 2);

        Avatar av = new Avatar(name, null);
        av.setSize(9);
        if (unread > 0) {
            av.setStatusColor(BRAND);
        }
        Container left = new Container(BoxLayout.y());
        left.add(av);
        boolean web = "web".equals(SupportJson.str(s, "channel"));
        Label ch = new Label();
        FontImage.setMaterialIcon(ch, web ? FontImage.MATERIAL_LANGUAGE : FontImage.MATERIAL_SMARTPHONE, 2.5f);
        ch.getAllStyles().setFgColor(MUTED);
        ch.getAllStyles().setAlignment(Component.CENTER);
        left.add(ch);
        margin(left, 0, 0, 0, 2);

        Button title = new Button(name);
        title.setUIID("Label");
        title.getAllStyles().setFgColor(INK);
        title.setEndsWith3Points(true);
        title.getAllStyles().setFont(font(unread > 0 ? Font.STYLE_BOLD : Font.STYLE_PLAIN, Font.SIZE_MEDIUM));
        pad(title, 0, 0, 0, 0);
        title.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                Conversation c = inbox.conversation(id);
                c.setTitle(name);
                openConversation(c);
            }
        });
        Label when = text(rel(SupportJson.num(s, "updated")), unread > 0 ? BRAND : MUTED,
                Font.STYLE_PLAIN, Font.SIZE_SMALL);
        Component east = when;
        if (unread > 0) {
            // a compact count beside the time, as mail and chat apps show it
            Label count = text(unread > 99 ? "99+" : String.valueOf(unread), 0xffffff, Font.STYLE_BOLD,
                    Font.SIZE_SMALL);
            box(count, BRAND, -1, 1.5f);
            pad(count, 0, 0, 1, 1);
            margin(count, 0, 0, 1, 0);
            east = BoxLayout.encloseXCenter(when, count);
        }
        Container l1 = BorderLayout.centerEastWest(title, east, null);

        String draft = null;
        Map d = inbox.details(id);
        if (d != null && open != null && open.getId().equals(id)) {
            draft = SupportJson.str(d, "draft");
        }
        String preview = SupportJson.str(s, "preview");
        Label pv = draft != null && draft.length() > 0
                ? text("typing\u2026", BRAND, Font.STYLE_ITALIC, Font.SIZE_SMALL)
                : text(preview == null ? "No messages yet" : preview, unread > 0 ? INK : MUTED,
                        Font.STYLE_PLAIN, Font.SIZE_SMALL);
        pv.setEndsWith3Points(true);

        Container l3 = new Container(new FlowLayout());
        String pr = SupportJson.str(s, "priority");
        if ("urgent".equals(pr)) {
            l3.add(chip("Urgent", 0xfee2e2, 0xc4262c));
        } else if ("high".equals(pr)) {
            l3.add(chip("High", 0xffedd5, 0xb45d00));
        }
        if (!SupportJson.bool(s, "human") && !"closed".equals(SupportJson.str(s, "status"))) {
            l3.add(chip("AI", AI_BG, AI));
        }
        if (SupportJson.num(s, "snoozedUntil") > 0) {
            l3.add(chip("Snoozed", 0xe0e7ff, 0x4f46e5));
        }
        List tags = SupportJson.list(s, "tags");
        if (tags != null) {
            for (int i = 0; i < tags.size() && i < 3; i++) {
                l3.add(chip(String.valueOf(tags.get(i)), SOFT, 0x374151));
            }
        }
        String assigned = SupportJson.str(s, "assigned");
        if (assigned != null) {
            l3.add(text("\u2192 " + assigned, MUTED, Font.STYLE_PLAIN, Font.SIZE_SMALL));
        }
        Container body = BoxLayout.encloseY(l1, pv, l3);
        r.add(BorderLayout.WEST, left);
        r.add(BorderLayout.CENTER, body);
        // the whole row answers a tap
        r.setLeadComponent(title);
        return r;
    }

    // ------------------------------------------------------- conversation

    void openConversation(final Conversation c) {
        closeConversation();
        open = c;
        Container tc = new Container(new BorderLayout());
        titleAvatar.setPersonName(c.getTitle());
        titleAvatar.setSize(7);
        margin(titleAvatar, 0, 0, 0, 1);
        titleName.setText(c.getTitle());
        titleName.getAllStyles().setFont(font(Font.STYLE_BOLD, Font.SIZE_MEDIUM));
        titleName.setEndsWith3Points(true);
        titleSub.setEndsWith3Points(true);
        titleSub.getAllStyles().setFont(font(Font.STYLE_PLAIN, Font.SIZE_SMALL));
        titleSub.getAllStyles().setFgColor(MUTED);
        pad(titleName, 0, 0, 0, 0);
        pad(titleSub, 0, 0, 0, 0);
        if (titleAvatar.getParent() != null) {
            titleAvatar.remove();
        }
        if (titleName.getParent() != null) {
            titleName.getParent().removeAll();
        }
        tc.add(BorderLayout.WEST, titleAvatar);
        tc.add(BorderLayout.CENTER, BoxLayout.encloseY(titleName, titleSub));
        ActionListener actions = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                showActions();
            }
        };
        ActionListener info = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                showDetails();
            }
        };
        final Form f;
        Container host;
        if (wide) {
            // the conversation fills the pane beside the list, with its own header
            f = listForm;
            host = convPane;
            convPane.removeAll();
            Container header = new Container(new BorderLayout());
            header.getAllStyles().setBorder(Border.createCompoundBorder(null, Border.createLineBorder(1, LINE),
                    null, null));
            header.getAllStyles().setBgColor(0xffffff);
            header.getAllStyles().setBgTransparency(255);
            pad(header, 1, 1, 2, 1);
            header.add(BorderLayout.CENTER, tc);
            header.add(BorderLayout.EAST, BoxLayout.encloseX(
                    iconButton(FontImage.MATERIAL_TUNE, MUTED, "Actions", actions),
                    iconButton(FontImage.MATERIAL_INFO_OUTLINE, MUTED, "Visitor details", info)));
            convPane.add(BorderLayout.NORTH, header);
        } else {
            f = new Form(new BorderLayout());
            SupportChat.ensureToolbar(f);
            host = f.getContentPane();
            f.getToolbar().setTitleComponent(tc);
            f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_TUNE, actions);
            f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_INFO_OUTLINE, info);
            f.getToolbar().setBackCommand(new Command("Inbox") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    closeConversation();
                    listForm.showBack();
                    reload();
                }
            });
        }
        chatForm = f;

        chat = new InboxView(this);
        chat.setShowSenders(true);
        host.add(BorderLayout.CENTER, chat);
        binding = MessagingBinding.bind(chat, inbox, c);
        chat.setOnSend(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                send();
            }
        });
        chat.setOnAttach(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                pickFile();
            }
        });
        buildComposer();
        inbox.watch(c);
        inbox.refresh(c);
        inbox.markRead(c, null);
        renderConversation();
        if (wide) {
            // the selected row is highlighted on the next render of the list
            listForm.revalidate();
            reload();
        } else {
            f.show();
        }
    }

    private void emptyConversation() {
        convPane.removeAll();
        Label l = text("Select a conversation", MUTED, Font.STYLE_PLAIN, Font.SIZE_MEDIUM);
        l.getAllStyles().setAlignment(Component.CENTER);
        convPane.add(BorderLayout.CENTER, l);
        convPane.getAllStyles().setBgColor(0xf9fafb);
        convPane.getAllStyles().setBgTransparency(255);
    }

    private void closeConversation() {
        if (open == null) {
            return;
        }
        stopTyping();
        if (binding != null) {
            binding.unbind();
        }
        inbox.watch(null);
        binding = null;
        open = null;
        chat = null;
        chatForm = null;
        seenAt = 0;
        draftBox.remove();
        cannedBar.remove();
    }

    private Map details() {
        Map d = open == null ? null : inbox.details(open.getId());
        if (d == null && open != null) {
            d = inbox.summary(open.getId());
        }
        return d == null ? new HashMap() : d;
    }

    /// Brings the header, the visitor's draft and the seen mark up to date.
    void renderConversation() {
        if (open == null) {
            return;
        }
        Map d = details();
        String name = who(d);
        if (SupportJson.str(d, "id") != null) {
            titleName.setText(name);
            titleAvatar.setPersonName(name);
            open.setTitle(name);
        }
        long seen = SupportJson.num(d, "visitorSeenAt");
        boolean online = seen > 0 && System.currentTimeMillis() - seen < 60000;
        titleAvatar.setStatusColor(online ? 0x16a34a : -1);
        StringBuilder sub = new StringBuilder(status(d));
        sub.append(" \u00b7 ").append("web".equals(SupportJson.str(d, "channel")) ? "Website" : "App");
        String assigned = SupportJson.str(d, "assigned");
        if (assigned != null) {
            sub.append(" \u00b7 ").append(assigned);
        }
        if (SupportJson.bool(d, "aiActive") && !"closed".equals(SupportJson.str(d, "status"))) {
            sub.append(" \u00b7 AI on");
        }
        titleSub.setText(sub.toString());

        String draft = SupportJson.str(d, "draft");
        boolean showDraft = draft != null && draft.trim().length() > 0;
        draftText.setText(showDraft ? draft : "");
        draftBox.setHidden(!showDraft);
        draftBox.setVisible(showDraft);

        if (seen != seenAt && chat != null) {
            seenAt = seen;
            List<ChatEntry> entries = chat.getEntries();
            for (int i = entries.size() - 1; i >= 0; i--) {
                if (entries.get(i).getDirection() == Direction.OUTGOING) {
                    chat.updateMessage(entries.get(i));
                    break;
                }
            }
        }
        if (chatForm != null) {
            chatForm.revalidateLater();
        }
    }

    long seenAt() {
        return seenAt;
    }

    // ------------------------------------------------------------ composer

    private void buildComposer() {
        if (chat == null) {
            return;
        }
        chat.getInput().setEmojiEnabled(true);
        final TextField field = chat.getInput().getField();
        Container bottom = chat.getInput().getParent();

        draftBox.removeAll();
        Label lbl = text("typing\u2026  live preview, not sent yet", BRAND, Font.STYLE_ITALIC, Font.SIZE_SMALL);
        draftText.getTextAllStyles().setFgColor(0x4b5563);
        draftText.getTextAllStyles().setFont(font(Font.STYLE_ITALIC, Font.SIZE_MEDIUM));
        Container bubble = BoxLayout.encloseY(draftText);
        bubble.getAllStyles().setBorder(Border.createDashedBorder(1, 0xb9c1cf));
        pad(bubble, 1, 1, 2, 2);
        draftBox.add(lbl).add(FlowLayout.encloseIn(bubble));
        pad(draftBox, 1, 1, 2, 2);
        draftBox.setHidden(true);
        draftBox.setVisible(false);
        bottom.addComponent(0, draftBox);

        cannedBar.removeAll();
        cannedBar.setHidden(true);
        bottom.addComponent(1, cannedBar);

        note = false;
        styleModes(field);
        replyMode.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                note = false;
                styleModes(field);
            }
        });
        noteMode.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                note = true;
                stopTyping();
                styleModes(field);
            }
        });
        Container tools = new Container(new FlowLayout(Component.RIGHT));
        tools.add(iconButton(FontImage.MATERIAL_QUICKREPLY, MUTED, "Quick replies", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                quickReplies();
            }
        }));
        tools.add(iconButton(FontImage.MATERIAL_WEB_ASSET, MUTED, "Card", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                card();
            }
        }));
        tools.add(iconButton(FontImage.MATERIAL_BOOKMARKS, MUTED, "Saved replies", new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                savedReplies();
            }
        }));
        Container strip = BorderLayout.centerEastWest(null, tools, BoxLayout.encloseXCenter(replyMode, noteMode));
        pad(strip, 1, 0, 2, 1);
        bottom.addComponent(2, strip);

        field.addDataChangedListener(new DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                if (open == null || field != chat.getInput().getField()) { // NOPMD CompareObjectsWithEquals - the same field instance
                    return;
                }
                String t = field.getText() == null ? "" : field.getText();
                updateCanned(t);
                if (!note && t.length() > 0) {
                    typing();
                }
            }
        });
    }

    private void styleModes(TextField field) {
        SupportChat.pill(replyMode, note ? SOFT : BRAND, note ? INK : 0xffffff);
        SupportChat.pill(noteMode, note ? NOTE_LINE : SOFT, INK);
        // a compact segmented switch above the field, not two large buttons
        for (Button b : new Button[] {replyMode, noteMode}) {
            b.getAllStyles().setFont(font(Font.STYLE_BOLD, Font.SIZE_SMALL));
            pad(b, 1, 1, 2, 2);
            margin(b, 0, 0, 0, 1);
        }
        field.setHint(note ? "Note for the team" : "Reply");
        Style s = field.getAllStyles();
        if (note) {
            s.setBgColor(NOTE_BG);
            s.setBgTransparency(255);
        } else {
            s.setBgTransparency(0);
        }
        field.repaint();
        Container p = replyMode.getParent();
        if (p != null) {
            p.revalidateLater();
        }
    }

    private void typing() {
        final Conversation c = open;
        long now = System.currentTimeMillis();
        if (now - typingAt > 3000) {
            typingAt = now;
            inbox.sendTyping(c, true);
        }
        if (typingStop != null) {
            typingStop.cancel();
        }
        typingStop = UITimer.timer(5000, false, new Runnable() {
            @Override
            public void run() {
                stopTyping();
            }
        });
    }

    private void stopTyping() {
        if (typingStop != null) {
            typingStop.cancel();
            typingStop = null;
        }
        if (typingAt != 0 && open != null) {
            typingAt = 0;
            inbox.sendTyping(open, false);
        }
    }

    private void send() {
        if (open == null || chat == null) {
            return;
        }
        String t = chat.getInput().getText().trim();
        if (t.length() == 0) {
            return;
        }
        if (t.startsWith("/save ")) {
            String rest = t.substring(6).trim();
            int sp = rest.indexOf(' ');
            if (sp > 0) {
                Map<String, String> m = canned();
                m.put(rest.substring(0, sp), rest.substring(sp + 1).trim());
                saveCanned(m);
                chat.getInput().clear();
                ToastBar.showInfoMessage("Saved /" + rest.substring(0, sp));
                return;
            }
        }
        chat.getInput().clear();
        stopTyping();
        final String text = t;
        if (note) {
            inbox.sendNote(open, text).except(failed(text));
        } else {
            inbox.send(open, new Draft(text)).except(failed(text));
        }
    }

    private SuccessCallback<Throwable> failed(final String text) {
        // the agent may have moved to another conversation by the time the
        // send fails; the text goes back only into the composer it came from
        final InboxView from = chat;
        final Conversation to = open;
        return new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                ToastBar.showErrorMessage("Not sent: " + err.getMessage());
                if (chat != null && chat == from && open == to // NOPMD CompareObjectsWithEquals
                        && chat.getInput().getText().length() == 0) {
                    chat.getInput().setText(text);
                }
            }
        };
    }

    private void pickFile() {
        final Conversation c = open;
        Display.getInstance().openGallery(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (evt == null || !(evt.getSource() instanceof String) || c == null) {
                    return;
                }
                String path = (String) evt.getSource();
                try {
                    FileSystemStorage fs = FileSystemStorage.getInstance();
                    if (fs.getLength(path) > 5L * 1024 * 1024) {
                        ToastBar.showErrorMessage("That file is larger than 5MB.");
                        return;
                    }
                    InputStream in = fs.openInputStream(path); //NOPMD CloseResource - closed in the finally below
                    byte[] data;
                    try {
                        data = Util.readInputStream(in);
                    } finally {
                        Util.cleanup(in);
                    }
                    String name = path.substring(path.lastIndexOf('/') + 1);
                    report(inbox.sendFile(c, name, data), null);
                } catch (java.io.IOException e) {
                    ToastBar.showErrorMessage("The file could not be read.");
                }
            }
        }, Display.GALLERY_IMAGE);
    }

    // ------------------------------------------------------- saved replies

    static Map<String, String> canned() {
        Map<String, String> out = new java.util.TreeMap<String, String>();
        String json = Preferences.get(CANNED_KEY, null);
        if (json == null || json.length() == 0) {
            return out;
        }
        try {
            Map m = new com.codename1.io.JSONParser().parseJSON(
                    new com.codename1.io.CharArrayReader(json.toCharArray()));
            for (Object o : m.entrySet()) {
                Map.Entry en = (Map.Entry) o;
                Object k = en.getKey();
                Object v = en.getValue();
                if (k instanceof String && v instanceof String) {
                    out.put((String) k, (String) v);
                }
            }
        } catch (java.io.IOException e) {
            // a damaged list starts over
        }
        return out;
    }

    static void saveCanned(Map<String, String> m) {
        Preferences.set(CANNED_KEY, SupportJson.map(m));
    }

    private void updateCanned(String t) {
        cannedBar.removeAll();
        boolean show = !note && t.startsWith("/") && t.indexOf('\n') < 0 && !t.startsWith("/save");
        if (show) {
            String k = t.substring(1);
            int n = 0;
            for (Map.Entry<String, String> e : canned().entrySet()) {
                if (n < 6 && (e.getKey().startsWith(k) || e.getValue().indexOf(k) >= 0)) {
                    cannedBar.add(cannedPill(e.getKey(), e.getValue()));
                    n++;
                }
            }
            if (n == 0) {
                cannedBar.add(text("No saved reply matches. Type /save name text to save one.", MUTED,
                        Font.STYLE_PLAIN, Font.SIZE_SMALL));
            }
        }
        cannedBar.setHidden(!show);
        cannedBar.getParent().revalidateLater();
    }

    private Button cannedPill(String name, final String value) {
        Button b = new Button("/" + name);
        SupportChat.pill(b, 0xeef2ff, 0x3730a3);
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (chat != null) {
                    chat.getInput().setText(value);
                    updateCanned(value);
                }
            }
        });
        return b;
    }

    private void savedReplies() {
        final Sheet sh = new Sheet(null, "Saved replies");
        Container c = sh.getContentPane();
        c.setLayout(BoxLayout.y());
        c.setScrollableY(true);
        Map<String, String> m = canned();
        if (m.isEmpty()) {
            c.add(new SpanLabel("None yet. Type /save name followed by the reply and send it to save one."));
        }
        for (final Map.Entry<String, String> e : m.entrySet()) {
            Button b = new Button("/" + e.getKey() + "   " + e.getValue());
            sheetItem(b);
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    sh.back();
                    if (chat != null) {
                        chat.getInput().setText(e.getValue());
                    }
                }
            });
            Button del = iconButton(FontImage.MATERIAL_DELETE_OUTLINE, MUTED, "Delete", new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    Map<String, String> all = canned();
                    all.remove(e.getKey());
                    saveCanned(all);
                    sh.back();
                }
            });
            c.add(BorderLayout.centerEastWest(b, del, null));
        }
        sh.show();
    }

    // ------------------------------------------------------- quick replies

    private static TextField input(String hint) {
        TextField t = new TextField("", hint, 30, TextField.ANY);
        box(t, 0xffffff, LINE, 2);
        pad(t, 1, 1, 2, 2);
        margin(t, 1, 1, 0, 0);
        return t;
    }

    private void quickReplies() {
        if (chat == null) {
            return;
        }
        final Conversation c = open;
        final Sheet sh = new Sheet(null, "Quick replies");
        Container p = sh.getContentPane();
        p.setLayout(BoxLayout.y());
        pad(p, 1, 2, 3, 3);
        final TextField q = input("Question (optional)");
        q.setText(chat.getInput().getText().trim());
        final TextField o = input("Options, separated by commas");
        Button send = new Button("Send options");
        SupportChat.pill(send, BRAND, 0xffffff);
        send.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                List<String> opts = new ArrayList<String>();
                for (String x : com.codename1.util.StringUtil.tokenize(o.getText(), ',')) {
                    if (x.trim().length() > 0 && opts.size() < 8) {
                        opts.add(x.trim());
                    }
                }
                if (opts.isEmpty()) {
                    o.startEditingAsync();
                    return;
                }
                String question = q.getText().trim();
                sh.back();
                if (chat != null) {
                    chat.getInput().clear();
                }
                report(inbox.sendChoices(c, question.length() == 0 ? "Choose an option:" : question, opts), null);
            }
        });
        p.add(q).add(o).add(FlowLayout.encloseRight(send));
        sh.show();
    }

    private void card() {
        final Conversation c = open;
        final Sheet sh = new Sheet(null, "Send a card");
        Container p = sh.getContentPane();
        p.setLayout(BoxLayout.y());
        pad(p, 1, 2, 3, 3);
        final TextField title = input("Title");
        final TextArea body = new TextArea(3, 30);
        body.setHint("Text");
        box(body, 0xffffff, LINE, 2);
        pad(body, 1, 1, 2, 2);
        final TextField url = input("Link (https://...)");
        url.setConstraint(TextField.URL);
        final TextField button = input("Button label (optional)");
        Button send = new Button("Send card");
        SupportChat.pill(send, BRAND, 0xffffff);
        send.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                String t = title.getText().trim();
                String u = url.getText().trim();
                if (t.length() == 0) {
                    title.startEditingAsync();
                    return;
                }
                if (u.length() > 0 && !u.startsWith("https://") && !u.startsWith("http://")) {
                    ToastBar.showErrorMessage("The link must start with https://");
                    return;
                }
                sh.back();
                String b = button.getText().trim();
                report(inbox.sendCard(c, t, body.getText().trim(), u.length() == 0 ? null : u,
                        b.length() == 0 ? null : b), null);
            }
        });
        p.add(title).add(body).add(url).add(button).add(FlowLayout.encloseRight(send));
        sh.show();
    }

    // -------------------------------------------------------------- actions

    static void sheetItem(Button b) {
        b.setUIID("Label");
        Style s = b.getAllStyles();
        s.setAlignment(Component.LEFT);
        s.setFgColor(INK);
        s.setFont(font(Font.STYLE_PLAIN, Font.SIZE_MEDIUM));
        pad(b, 2, 2, 3, 3);
    }

    private static Label sectionHead(String t) {
        Label l = text(t.toUpperCase(), MUTED, Font.STYLE_BOLD, Font.SIZE_SMALL);
        pad(l, 2, 1, 3, 3);
        return l;
    }

    private Button action(final Sheet sh, char icon, String label, final Runnable r) {
        Button b = new Button(label);
        sheetItem(b);
        FontImage.setMaterialIcon(b, icon, 3.5f);
        b.setGap(CN.convertToPixels(2));
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                sh.back();
                r.run();
            }
        });
        return b;
    }

    private void showActions() {
        final Conversation c = open;
        if (c == null) {
            return;
        }
        final Map d = details();
        boolean closed = "closed".equals(SupportJson.str(d, "status"));
        final String assigned = SupportJson.str(d, "assigned");
        final Sheet sh = new Sheet(null, "Conversation");
        Container p = sh.getContentPane();
        p.setLayout(BoxLayout.y());
        p.setScrollableY(true);

        p.add(sectionHead("Assign"));
        p.add(action(sh, FontImage.MATERIAL_PERSON, "Assign to me", new Runnable() {
            @Override
            public void run() {
                report(inbox.assignToMe(c), "Assigned to you");
            }
        }));
        List agents = SupportJson.list(d, "agents");
        if (agents != null) {
            for (Object a : agents) {
                final String name = String.valueOf(a);
                String me = inbox.getSelf() == null ? null : inbox.getSelf().getDisplayName();
                if (name.equals(me)) {
                    continue;
                }
                p.add(action(sh, name.equals(assigned) ? FontImage.MATERIAL_CHECK : FontImage.MATERIAL_PERSON_OUTLINE,
                        name, new Runnable() {
                            @Override
                            public void run() {
                                report(inbox.assign(c, name), "Assigned to " + name);
                            }
                        }));
            }
        }
        if (assigned != null) {
            p.add(action(sh, FontImage.MATERIAL_PERSON_REMOVE, "Unassign", new Runnable() {
                @Override
                public void run() {
                    report(inbox.unassign(c), "Unassigned");
                }
            }));
        }

        if (!closed && SupportJson.bool(inbox.listInfo(), "assistantConfigured")) {
            final boolean on = SupportJson.bool(d, "aiActive");
            p.add(sectionHead("AI assistant"));
            p.add(action(sh, FontImage.MATERIAL_AUTO_AWESOME, on ? "AI on here - pause it and take over"
                    : "AI paused here - let it answer", new Runnable() {
                        @Override
                        public void run() {
                            report(on ? inbox.pauseAssistant(c) : inbox.returnToAssistant(c),
                                    on ? "AI assistant paused here" : "AI assistant answers again");
                        }
                    }));
        }

        p.add(sectionHead("Priority"));
        p.add(priorityRow(c, d, sh));

        if (!closed) {
            p.add(sectionHead("Snooze"));
            p.add(action(sh, FontImage.MATERIAL_SCHEDULE, "For 1 hour", snoozer(c, 60)));
            p.add(action(sh, FontImage.MATERIAL_WB_SUNNY, "Until tomorrow 9:00", snoozer(c, untilDays(1))));
            p.add(action(sh, FontImage.MATERIAL_DATE_RANGE, "Until next Monday 9:00",
                    snoozer(c, untilDays(nextMonday()))));
            if (SupportJson.num(d, "snoozedUntil") > 0) {
                p.add(action(sh, FontImage.MATERIAL_ALARM_OFF, "Unsnooze", snoozer(c, 0)));
            }
        }

        p.add(sectionHead("Organize"));
        p.add(action(sh, FontImage.MATERIAL_LABEL, "Tags and details", new Runnable() {
            @Override
            public void run() {
                showDetails();
            }
        }));
        if (closed) {
            p.add(action(sh, FontImage.MATERIAL_REPLAY, "Reopen", new Runnable() {
                @Override
                public void run() {
                    report(inbox.reopen(c), "Reopened");
                }
            }));
        } else {
            p.add(action(sh, FontImage.MATERIAL_CHECK_CIRCLE, "Resolve", new Runnable() {
                @Override
                public void run() {
                    report(inbox.close(c), "Resolved");
                    if (wide) {
                        // a resolved conversation leaves the pane, as it leaves the Open view
                        closeConversation();
                        emptyConversation();
                        listForm.revalidate();
                    }
                }
            }));
        }
        sh.show();
    }

    private Container priorityRow(final Conversation c, Map d, final Sheet sh) {
        Container row = new Container(new FlowLayout());
        pad(row, 0, 1, 3, 3);
        String cur = SupportJson.str(d, "priority");
        if (cur == null) {
            cur = "normal";
        }
        String[][] ps = {{"normal", "Normal"}, {"high", "High"}, {"urgent", "Urgent"}};
        for (final String[] p : ps) {
            Button b = new Button(p[1]);
            boolean on = p[0].equals(cur);
            SupportChat.pill(b, on ? ("urgent".equals(p[0]) ? 0xc4262c : "high".equals(p[0]) ? 0xb45d00 : BRAND)
                    : SOFT, on ? 0xffffff : INK);
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    if (sh != null) {
                        sh.back();
                    }
                    report(inbox.setPriority(c, p[0]), "Priority: " + p[1]);
                }
            });
            row.add(b);
        }
        return row;
    }

    private Runnable snoozer(final Conversation c, final int minutes) {
        return new Runnable() {
            @Override
            public void run() {
                report(inbox.snooze(c, minutes), minutes == 0 ? "Unsnoozed" : "Snoozed");
            }
        };
    }

    private static int nextMonday() {
        int dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK);
        int days = (Calendar.MONDAY - dow + 7) % 7;
        return days == 0 ? 7 : days;
    }

    /// Minutes from now until 9:00, `days` days from today.
    static int untilDays(int days) {
        Calendar cal = Calendar.getInstance();
        cal.setTime(new java.util.Date(System.currentTimeMillis() + days * 86400000L));
        cal.set(Calendar.HOUR_OF_DAY, 9);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long m = (cal.getTime().getTime() - System.currentTimeMillis()) / 60000L;
        return (int) Math.max(1, m);
    }

    // -------------------------------------------------------------- details

    private static void kv(Container p, String k, Object v) {
        Label key = text(k, MUTED, Font.STYLE_PLAIN, Font.SIZE_SMALL);
        key.setPreferredW(CN.convertToPixels(24));
        Component val;
        if (v instanceof Component) {
            val = (Component) v;
        } else {
            SpanLabel s = new SpanLabel(String.valueOf(v));
            s.getTextAllStyles().setFgColor(INK);
            s.getTextAllStyles().setFont(font(Font.STYLE_PLAIN, Font.SIZE_SMALL));
            val = s;
        }
        Container row = BorderLayout.centerEastWest(val, null, key);
        pad(row, 1, 1, 3, 3);
        p.add(row);
    }

    private void showDetails() {
        final Conversation c = open;
        if (c == null) {
            return;
        }
        final Map d = details();
        final Sheet sh = new Sheet(null, "Details");
        Container p = sh.getContentPane();
        p.setLayout(BoxLayout.y());
        p.setScrollableY(true);

        String name = who(d);
        Avatar av = new Avatar(name, null);
        av.setSize(12);
        long seen = SupportJson.num(d, "visitorSeenAt");
        boolean online = seen > 0 && System.currentTimeMillis() - seen < 60000;
        if (online) {
            av.setStatusColor(0x16a34a);
        }
        String email = SupportJson.str(d, "email");
        Container head = BoxLayout.encloseY(text(name, INK, Font.STYLE_BOLD, Font.SIZE_LARGE),
                text(email == null ? "No email yet" : email, MUTED, Font.STYLE_PLAIN, Font.SIZE_SMALL),
                text(online ? "Online now" : seen > 0 ? lastSeen(seen) : "", online ? 0x16a34a : MUTED,
                        Font.STYLE_PLAIN, Font.SIZE_SMALL));
        Container top = BorderLayout.centerEastWest(head, null, av);
        margin(av, 0, 0, 0, 2);
        pad(top, 2, 2, 3, 3);
        p.add(top);
        p.add(identityBadge(d));

        p.add(sectionHead("Conversation"));
        kv(p, "Status", status(d));
        String assigned = SupportJson.str(d, "assigned");
        kv(p, "Assignee", assigned == null ? "Nobody" : assigned);
        kv(p, "Channel", "web".equals(SupportJson.str(d, "channel")) ? "Website" : "App");
        long snoozed = SupportJson.num(d, "snoozedUntil");
        if (snoozed > 0) {
            kv(p, "Snoozed until", new com.codename1.l10n.SimpleDateFormat("EEE HH:mm")
                    .format(new java.util.Date(snoozed)));
        }
        kv(p, "Priority", priorityRow(c, d, sh));
        long stars = SupportJson.num(d, "rating");
        if (stars > 0) {
            String comment = SupportJson.str(d, "ratingComment");
            kv(p, "Rating", stars + " of 5" + (comment == null ? "" : ": " + comment));
        }

        p.add(sectionHead("Tags"));
        Container tags = new Container(new FlowLayout());
        pad(tags, 0, 1, 3, 3);
        List tl = SupportJson.list(d, "tags");
        if (tl != null) {
            for (Object o : tl) {
                final String t = String.valueOf(o);
                Button b = new Button(t);
                SupportChat.pill(b, SOFT, 0x374151);
                FontImage.setMaterialIcon(b, FontImage.MATERIAL_CLOSE, 2.5f);
                b.setTextPosition(Component.LEFT);
                b.setAccessibilityText("Remove tag " + t);
                b.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        sh.back();
                        report(inbox.tag(c, t, false), "Removed " + t);
                    }
                });
                tags.add(b);
            }
        }
        p.add(tags);
        final TextField add = input("+ Add tag");
        add.setMaxSize(40);
        add.setDoneListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                String t = add.getText().trim();
                if (t.length() > 0) {
                    sh.back();
                    report(inbox.tag(c, t, true), "Tagged " + t);
                }
            }
        });
        Container addRow = BoxLayout.encloseY(add);
        pad(addRow, 0, 1, 3, 3);
        p.add(addRow);

        Map ctx = SupportJson.sub(d, "context");
        if (ctx != null && !ctx.isEmpty()) {
            p.add(sectionHead("web".equals(SupportJson.str(d, "channel")) ? "Visitor" : "Device"));
            String[] order = {"page", "title", "referrer", "app", "appVersion", "platform", "os", "device",
                "screen", "currentScreen", "locale", "language", "timezone", "reason", "userAgent"};
            List<String> keys = new ArrayList<String>();
            for (String k : order) {
                if (ctx.containsKey(k)) {
                    keys.add(k);
                }
            }
            List<String> rest = new ArrayList<String>();
            for (Object k : ctx.keySet()) {
                if (k instanceof String && !keys.contains(k)) {
                    rest.add((String) k);
                }
            }
            java.util.Collections.sort(rest);
            keys.addAll(rest);
            for (String k : keys) {
                Object v = ctx.get(k);
                if (v != null && String.valueOf(v).length() > 0) {
                    kv(p, label(k), String.valueOf(v));
                }
            }
        }

        p.add(sectionHead("Previous conversations"));
        List hist = SupportJson.list(d, "history");
        if (hist == null || hist.isEmpty()) {
            Label none = text("None", MUTED, Font.STYLE_PLAIN, Font.SIZE_SMALL);
            pad(none, 0, 2, 3, 3);
            p.add(none);
        } else {
            for (Object o : hist) {
                if (!(o instanceof Map)) {
                    continue;
                }
                final Map h = (Map) o;
                String pv = SupportJson.str(h, "preview");
                Button b = new Button(status(h) + " \u00b7 " + rel(SupportJson.num(h, "updated")) + "   "
                        + (pv == null ? "No messages" : pv));
                sheetItem(b);
                b.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        sh.back();
                        Conversation hc = inbox.conversation(SupportJson.str(h, "id"));
                        hc.setTitle(who(h));
                        openConversation(hc);
                    }
                });
                p.add(b);
            }
        }
        sh.show();
    }

    private static String label(String k) {
        String[][] names = {{"page", "Page"}, {"title", "Page title"}, {"referrer", "Referrer"},
            {"app", "App"}, {"appVersion", "App version"}, {"platform", "Platform"}, {"os", "OS"},
            {"device", "Device"}, {"screen", "Screen"}, {"currentScreen", "Current screen"},
            {"locale", "Locale"}, {"language", "Language"}, {"timezone", "Time zone"},
            {"userAgent", "Browser"}, {"reason", "Reason"}, {"email", "Email"}};
        for (String[] n : names) {
            if (n[0].equals(k)) {
                return n[1];
            }
        }
        return k.length() == 0 ? k : k.substring(0, 1).toUpperCase() + k.substring(1);
    }

    // ------------------------------------------------------------ the chat

    /// The conversation, styled by author: the visitor on the left in white,
    /// agents on the right in blue, the AI assistant in purple with an "AI"
    /// label, notes as yellow full-width lines and events as grey lines.
    static final class InboxView extends ChatView {
        private final SupportInboxScreen screen;

        InboxView(SupportInboxScreen screen) {
            this.screen = screen;
        }

        private static boolean bot(Participant p) {
            return p != null && "assistant".equals(p.getId());
        }

        @Override
        protected Avatar createAvatar(Participant sender) {
            Avatar a = super.createAvatar(sender);
            if (bot(sender)) {
                a.setInitials("AI");
                a.setRingColor(AI);
            }
            return a;
        }

        @Override
        protected String senderLabel(ChatEntry entry) {
            Participant p = entry.getSender();
            if (entry.getDirection() == Direction.SYSTEM || p == null) {
                return "";
            }
            String name = p.getDisplayName() == null ? "" : p.getDisplayName();
            return bot(p) ? name + "  \u00b7  AI" : name;
        }

        @Override
        protected ChatBubble createBubble(ChatEntry entry) {
            InboxBubble b = new InboxBubble(entry, screen);
            Style s = b.getAllStyles();
            Participant p = entry.getSender();
            boolean isNote = screen.inbox.isNote(entry.getId());
            if (isNote) {
                b.fullWidth = true;
                box(b, NOTE_BG, NOTE_LINE, 1.5f);
                b.textColor(0x713f12);
            } else if (entry.getDirection() == Direction.SYSTEM) {
                s.setBgTransparency(0);
                s.setBorder(Border.createEmpty());
                b.textColor(MUTED);
                b.getBodyStyles().setFont(font(Font.STYLE_ITALIC, Font.SIZE_SMALL));
            } else if (entry.getDirection() == Direction.OUTGOING) {
                box(b, BRAND, -1, 3);
                b.textColor(0xffffff);
            } else if (bot(p)) {
                box(b, AI_BG, 0xddd6fe, 3);
                b.textColor(INK);
            } else {
                box(b, 0xffffff, LINE, 3);
                b.textColor(INK);
            }
            Map payload = screen.inbox.payload(entry.getId());
            String type = SupportJson.str(payload, "type");
            if ("choices".equals(type)) {
                Container row = new Container(new FlowLayout());
                List options = SupportJson.list(payload, "options");
                if (options != null) {
                    for (Object o : options) {
                        row.add(chip(String.valueOf(o), 0xffffff, BRAND));
                    }
                }
                b.addExtra(row);
            } else if ("card".equals(type)) {
                Container card = new Container(BoxLayout.y());
                box(card, 0xffffff, LINE, 2);
                pad(card, 1, 1, 2, 2);
                card.add(text(SupportJson.str(payload, "title"), INK, Font.STYLE_BOLD, Font.SIZE_MEDIUM));
                String body = SupportJson.str(payload, "body");
                if (body != null && body.length() > 0) {
                    card.add(new SpanLabel(body));
                }
                String url = SupportJson.str(payload, "url");
                if (url != null) {
                    String btn = SupportJson.str(payload, "button");
                    card.add(chip((btn == null ? "Open" : btn) + "  \u2197", BRAND, 0xffffff));
                }
                b.addExtra(card);
                // the card carries its own title; the message text repeats it
                b.hideBody();
            }
            return b;
        }
    }

    /// A bubble that can carry quick replies or a card, a note's full width
    /// and the visitor's "Seen" mark.
    static final class InboxBubble extends ChatBubble {
        private final SupportInboxScreen screen;
        boolean fullWidth;

        InboxBubble(ChatEntry entry, SupportInboxScreen screen) {
            super(entry);
            this.screen = screen;
        }

        Style getBodyStyles() {
            return getBody().getAllStyles();
        }

        void textColor(int rgb) {
            getBody().getAllStyles().setFgColor(rgb);
        }

        void hideBody() {
            getBody().setHidden(true);
        }

        void addExtra(Component extra) {
            Component body = getBody();
            if (body.getParent() != this) { // NOPMD CompareObjectsWithEquals - identity of the parent
                return;
            }
            Container column = new Container(BoxLayout.y());
            replace(body, column, null);
            column.add(body);
            column.add(extra);
        }

        @Override
        protected Dimension calcPreferredSize() {
            Dimension d = super.calcPreferredSize();
            if (fullWidth && screen.chat != null && screen.chat.getWidth() > 0) {
                d.setWidth(Math.max(d.getWidth(), screen.chat.getWidth() - CN.convertToPixels(6)));
            }
            return d;
        }

        @Override
        protected String footerText(ChatEntry e) {
            String f = super.footerText(e);
            long seen = screen == null ? 0 : screen.seenAt();
            if (e.getDirection() == Direction.OUTGOING && seen > 0 && e.getTimestamp() > 0
                    && seen >= e.getTimestamp()) {
                return f + "  Seen";
            }
            return f;
        }
    }
}
