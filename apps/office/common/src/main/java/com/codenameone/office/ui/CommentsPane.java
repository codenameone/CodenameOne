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
package com.codenameone.office.ui;

import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.components.SpanLabel;
import java.util.List;

/// The review sidebar every editor shows: the document's comment threads with their authors
/// and times, a filter between open and resolved ones, and reply, resolve, reopen and delete
/// on each. Clicking a thread's anchor moves the editor to it. It knows nothing of any editor;
/// everything goes through a [CommentStore], so Docs, Sheets, Slides and Draw look the same.
public final class CommentsPane extends Container {
    /// Shows open threads.
    public static final int OPEN = 0;
    /// Shows resolved threads.
    public static final int RESOLVED = 1;
    /// Shows every thread.
    public static final int ALL = 2;

    private static final String TITLE = "Comments";
    private static final String[] FILTERS = {"Open", "Resolved", "All"};
    private static final int[] AVATAR_COLORS = {0x3b63d1, 0x1f8a5b, 0xc2512b, 0x8a3fc2, 0xb5871a, 0x2b8fa8, 0xc23f78};

    private final CommentStore store;
    private final Container filters = new Container(new FlowLayout());
    private final Container list = new Container(BoxLayout.y());
    private final SpanLabel target = new SpanLabel();
    private final TextArea composer = new TextArea(2, 20);
    private final Button post = new Button("Comment");
    private int filter = OPEN;
    private String replying;

    /// Creates a pane over a store; it follows the store's changes.
    ///
    /// #### Parameters
    ///
    /// - `store`: the comments
    public CommentsPane(CommentStore store) {
        super(new BorderLayout());
        this.store = store;
        list.setScrollableY(true);
        // no scroll thumb: the app's other side panels (InfoPanel, the inspector) show none, and
        // here it drew a thick black bar down the pane's edge
        list.setScrollVisible(false);
        composer.setUIID("InspectorField");
        composer.setHint("Add a comment");
        target.setTextUIID("CardMeta");
        post.setUIID("CommentAction");
        post.addActionListener(e -> {
            String t = composer.getText().trim();
            if (t.length() > 0 && store.add(t) != null) {
                composer.setText("");
            }
        });
        Container south = BoxLayout.encloseY(target, BorderLayout.centerEastWest(composer, post, null));
        add(BorderLayout.NORTH, filters).add(BorderLayout.CENTER, list).add(BorderLayout.SOUTH, south);
        store.addChangeListener(this::refresh);
        refresh();
    }

    /// Opens the pane docked beside an editor, replacing any other docked panel.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `store`: the comments
    ///
    /// #### Returns
    ///
    /// the pane
    public static CommentsPane show(Form form, CommentStore store) {
        DockedPanel p = DockedPanel.open(form, TITLE, "The comments in this file, with their replies.");
        CommentsPane pane = new CommentsPane(store);
        p.setContent(pane);
        return pane;
    }

    /// The pane docked in a form, or null.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    ///
    /// #### Returns
    ///
    /// the pane or null
    public static CommentsPane current(Form form) {
        DockedPanel p = DockedPanel.current(form);
        if (p == null || !p.isOpen() || !TITLE.equals(p.getTitle())) {
            return null;
        }
        return find(p.getComponent());
    }

    private static CommentsPane find(Component c) {
        if (c instanceof CommentsPane) {
            return (CommentsPane) c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                CommentsPane p = find(k.getComponentAt(i));
                if (p != null) {
                    return p;
                }
            }
        }
        return null;
    }

    /// Closes the comments pane docked in a form, if one is.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    public static void hide(Form form) {
        if (current(form) != null) {
            DockedPanel.current(form).close();
        }
    }

    /// The filter: [#OPEN], [#RESOLVED] or [#ALL].
    ///
    /// #### Returns
    ///
    /// the filter
    public int getFilter() {
        return filter;
    }

    /// Picks which threads show.
    ///
    /// #### Parameters
    ///
    /// - `value`: [#OPEN], [#RESOLVED] or [#ALL]
    public void setFilter(int value) {
        filter = value;
        refresh();
    }

    /// Starts a reply in a thread, showing the reply field under it.
    ///
    /// #### Parameters
    ///
    /// - `threadId`: the thread
    public void startReply(String threadId) {
        replying = threadId;
        CommentStore.Thread t = CommentStore.find(store, threadId);
        if (t != null && t.resolved && filter == OPEN) {
            filter = ALL;
        }
        refresh();
    }

    /// The threads the filter shows now.
    ///
    /// #### Returns
    ///
    /// the number of thread cards
    public int getShownCount() {
        return list.getComponentCount();
    }

    /// Rebuilds the pane from the store.
    public void refresh() {
        filters.removeAll();
        List<CommentStore.Thread> all = store.threads();
        int open = 0;
        for (CommentStore.Thread t : all) {
            if (!t.resolved) {
                open++;
            }
        }
        int[] counts = {open, all.size() - open, all.size()};
        for (int i = 0; i < FILTERS.length; i++) {
            final int f = i;
            Button b = new Button(FILTERS[i] + " " + counts[i]);
            b.setUIID(i == filter ? "CommentAnchor" : "CommentAction");
            b.addActionListener(e -> setFilter(f));
            filters.add(b);
        }
        list.removeAll();
        String current = store.current();
        for (CommentStore.Thread t : all) {
            if (filter == OPEN && t.resolved || filter == RESOLVED && !t.resolved) {
                continue;
            }
            list.add(card(t, t.id.equals(current)));
        }
        if (list.getComponentCount() == 0) {
            SpanLabel none = new SpanLabel(all.isEmpty() ? "No comments yet. Select something and add one below."
                    : filter == OPEN ? "No open comments." : "No resolved comments.");
            none.setTextUIID("CardMeta");
            list.add(none);
        }
        String where = store.target();
        target.setText(where == null ? "Select something to comment on." : "Comment on " + where);
        composer.setEnabled(where != null);
        post.setEnabled(where != null);
        revalidateLater();
    }

    private Container card(final CommentStore.Thread t, boolean current) {
        Container c = new Container(BoxLayout.y());
        c.setUIID((t.resolved ? "CommentCardResolved" : "CommentCard") + (current ? "Current" : ""));
        Button anchor = new Button(t.anchor + (t.resolved ? "  -  Resolved" : ""));
        anchor.setUIID("CommentAnchor");
        anchor.addActionListener(e -> store.reveal(t.id));
        // the thread's actions sit in its header, beside the anchor, as Pages and Numbers put a
        // comment's menu at its top: at the foot of a tall thread they fell below the list's
        // visible end, under the composer, whenever the pane was short (800x480)
        Container actions = new Container(new FlowLayout());
        actions.add(action("Reply", () -> startReply(t.id)));
        actions.add(action(t.resolved ? "Reopen" : "Resolve", () -> store.setResolved(t.id, !t.resolved)));
        actions.add(action("Delete", () -> store.delete(t.id)));
        c.add(BorderLayout.centerEastWest(anchor, actions, null));
        for (CommentStore.Entry e : t.entries) {
            Container head = BorderLayout.centerEastWest(label(e.author.length() == 0 ? "Unknown" : e.author, "CardTitle"),
                    null, new Avatar(e.author));
            c.add(head);
            if (e.date.length() > 0) {
                c.add(label(time(e.date), "CardMeta"));
            }
            SpanLabel text = new SpanLabel(e.text);
            text.setTextUIID("CommentText");
            c.add(text);
        }
        if (t.id.equals(replying)) {
            final TextArea r = new TextArea(2, 20);
            r.setUIID("InspectorField");
            r.setHint("Reply");
            Button send = new Button("Reply");
            send.setUIID("CommentAction");
            send.addActionListener(ev -> {
                String s = r.getText().trim();
                if (s.length() > 0) {
                    replying = null;
                    store.reply(t.id, s);
                }
            });
            c.add(BorderLayout.centerEastWest(r, send, null));
        }
        return c;
    }

    private static Label label(String text, String uiid) {
        Label l = new Label(text);
        l.setUIID(uiid);
        return l;
    }

    private static Button action(String text, Runnable r) {
        Button b = new Button(text);
        b.setAccessibilityText(text + " comment");
        b.setUIID("CommentAction");
        b.addActionListener(e -> r.run());
        return b;
    }

    // an ISO stamp as "2026-12-13 10:42" in the reader's time zone; anything else as written.
    // Comments are stamped in UTC, as the file formats want: printing the stamp's digits put a
    // comment made at 14:30 in a UTC+2 zone at 12:30
    static String time(String date) {
        if (date.length() < 16 || date.charAt(10) != 'T') {
            return date;
        }
        String local = date.substring(0, 10) + " " + date.substring(11, 16);
        int zone = zoneStart(date);
        int[] f = {digits(date, 0, 4), digits(date, 5, 2), digits(date, 8, 2), digits(date, 11, 2), digits(date, 14, 2)};
        for (int v : f) {
            if (v < 0) {
                return date;
            }
        }
        if (zone < 0) {
            // no zone: a local time already
            return local;
        }
        int offsetMinutes = 0;
        if (date.charAt(zone) != 'Z') {
            int h = digits(date, zone + 1, 2);
            int m = date.length() >= zone + 6 ? digits(date, zone + 4, 2) : 0;
            if (h < 0 || m < 0) {
                return local;
            }
            offsetMinutes = (h * 60 + m) * (date.charAt(zone) == '-' ? -1 : 1);
        }
        java.util.Calendar utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        utc.setTime(new java.util.Date(0));
        utc.set(java.util.Calendar.YEAR, f[0]);
        utc.set(java.util.Calendar.MONTH, f[1] - 1);
        utc.set(java.util.Calendar.DAY_OF_MONTH, f[2]);
        utc.set(java.util.Calendar.HOUR_OF_DAY, f[3]);
        utc.set(java.util.Calendar.MINUTE, f[4]);
        long at = utc.getTime().getTime() - offsetMinutes * 60000L;
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getDefault());
        c.setTime(new java.util.Date(at));
        StringBuilder b = new StringBuilder();
        b.append(c.get(java.util.Calendar.YEAR)).append('-');
        two(b, c.get(java.util.Calendar.MONTH) + 1).append('-');
        two(b, c.get(java.util.Calendar.DAY_OF_MONTH)).append(' ');
        two(b, c.get(java.util.Calendar.HOUR_OF_DAY)).append(':');
        return two(b, c.get(java.util.Calendar.MINUTE)).toString();
    }

    // where the zone of an ISO stamp starts (Z, + or -, after the time), or -1 for none
    private static int zoneStart(String date) {
        for (int i = 16; i < date.length(); i++) {
            char ch = date.charAt(i);
            if (ch == 'Z' || ch == '+' || ch == '-') {
                return i;
            }
        }
        return -1;
    }

    private static int digits(String s, int from, int count) {
        if (from + count > s.length()) {
            return -1;
        }
        int v = 0;
        for (int i = from; i < from + count; i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9') {
                return -1;
            }
            v = v * 10 + (ch - '0');
        }
        return v;
    }

    private static StringBuilder two(StringBuilder b, int v) {
        if (v < 10) {
            b.append('0');
        }
        return b.append(v);
    }

    /// The initials an author's avatar shows.
    ///
    /// #### Parameters
    ///
    /// - `author`: the name
    ///
    /// #### Returns
    ///
    /// one or two capital letters, or "?"
    public static String initials(String author) {
        StringBuilder b = new StringBuilder();
        boolean start = true;
        for (int i = 0; i < author.length() && b.length() < 2; i++) {
            char ch = author.charAt(i);
            if (ch == ' ' || ch == '.' || ch == '-' || ch == '_' || ch == '@') {
                start = true;
            } else if (start) {
                b.append(Character.toUpperCase(ch));
                start = false;
            }
        }
        return b.length() == 0 ? "?" : b.toString();
    }

    /// The colour an author's avatar and markers are drawn in, the same in every editor.
    ///
    /// #### Parameters
    ///
    /// - `author`: the name
    ///
    /// #### Returns
    ///
    /// an RGB colour
    public static int color(String author) {
        int h = 0;
        for (int i = 0; i < author.length(); i++) {
            h = h * 31 + author.charAt(i);
        }
        return AVATAR_COLORS[(h & 0x7fffffff) % AVATAR_COLORS.length];
    }

    // a filled circle with the author's initials
    static final class Avatar extends Component {
        private final String author;

        Avatar(String author) {
            this.author = author;
            Style s = getAllStyles();
            s.setPadding(0, 0, 0, 0);
            s.setMargin(0, 0, 0, 1);
            s.setBgTransparency(0);
        }

        @Override
        protected Dimension calcPreferredSize() {
            int d = com.codename1.ui.CN.convertToPixels(5.5f);
            return new Dimension(d, d);
        }

        @Override
        public void paint(Graphics g) {
            int d = Math.min(getWidth(), getHeight());
            g.setAntiAliased(true);
            g.setColor(color(author));
            g.fillArc(getX(), getY(), d, d, 0, 360);
            g.setColor(0xffffff);
            Font f = Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL);
            g.setFont(f);
            String s = initials(author);
            g.drawString(s, getX() + (d - f.stringWidth(s)) / 2, getY() + (d - f.getHeight()) / 2);
        }
    }
}
