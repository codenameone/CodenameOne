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
package com.codename1.components;

import com.codename1.l10n.SimpleDateFormat;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationKind;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.Folder;
import com.codename1.messaging.MessagingAccount;
import com.codename1.messaging.MessagingEvent;
import com.codename1.messaging.MessagingListener;
import com.codename1.messaging.Participant;
import com.codename1.messaging.Presence;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.SwipeableContainer;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/// An inbox: one row per [Conversation], newest activity first, each with an
/// [Avatar], the title, a preview of the last message, its time and an unread
/// count. It serves a mail folder, a chat service's direct messages and
/// channels, and AI conversations alike.
///
/// [#bind(MessagingAccount, Folder)] fills it from an account and keeps it
/// current as messages arrive; [#setConversations(List)] fills it by hand.
///
/// ```java
/// void showInbox(Form form, MessagingAccount account) {
///     ConversationList inbox = new ConversationList();
///     inbox.addSelectionListener(e -> System.out.println(inbox.getSelected().getTitle()));
///     inbox.bind(account, null);
///     form.add(inbox);
/// }
/// ```
///
/// While a bound list loads it shows [Skeleton] rows, and when there is
/// nothing to show an [EmptyState] ([#setEmptyState(Component)] replaces
/// it). On a bound list an unread row swipes open to a "Read" action.
///
/// UIIDs: `ConversationList`, `ConversationRow`, `ConversationTitle` (and
/// `ConversationTitleUnread`), `ConversationPreview`, `ConversationTime` and
/// `ConversationUnread`, the count badge, and `ConversationSwipeAction` for
/// the action a swipe reveals.
public class ConversationList extends Container {
    private final List<Conversation> conversations = new ArrayList<Conversation>();
    private final EventDispatcher selection = new EventDispatcher();
    private Conversation selected;
    private MessagingAccount account;
    private MessagingListener listener;
    private boolean loading;
    private Component emptyState;

    /// Creates an empty list.
    public ConversationList() {
        super(BoxLayout.y());
        setUIID("ConversationList");
        setScrollableY(true);
    }

    /// Replaces the rows with `list`, ordered newest activity first.
    ///
    /// #### Parameters
    ///
    /// - `list`: the conversations
    public void setConversations(List<Conversation> list) {
        conversations.clear();
        conversations.addAll(list);
        sort();
        rebuild();
    }

    /// What the list shows when it has no conversations, an [EmptyState] by
    /// default.
    ///
    /// #### Parameters
    ///
    /// - `c`: the component, or null for the default
    public void setEmptyState(Component c) {
        emptyState = c;
        rebuild();
    }

    private Component emptyState() {
        if (emptyState == null) {
            emptyState = new EmptyState(FontImage.MATERIAL_INBOX, "No conversations",
                    "New messages show up here.");
        }
        return emptyState;
    }

    /// The conversations in the order shown.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<Conversation> getConversations() {
        return new ArrayList<Conversation>(conversations);
    }

    /// Adds `c`, or redraws its row when one with its id is shown, moving it to
    /// where its last activity places it.
    ///
    /// #### Parameters
    ///
    /// - `c`: the conversation
    public void updateConversation(Conversation c) {
        for (int i = 0; i < conversations.size(); i++) {
            if (conversations.get(i).getId().equals(c.getId())) {
                conversations.remove(i);
                break;
            }
        }
        conversations.add(c);
        sort();
        rebuild();
    }

    /// Removes the conversation with `id`.
    ///
    /// #### Parameters
    ///
    /// - `id`: the conversation id
    public void removeConversation(String id) {
        for (int i = 0; i < conversations.size(); i++) {
            if (conversations.get(i).getId().equals(id)) {
                conversations.remove(i);
                rebuild();
                return;
            }
        }
    }

    /// Called when a row is pressed; [#getSelected()] then answers which.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addSelectionListener(ActionListener l) {
        selection.addListener(l);
    }

    /// Stops calling `l`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeSelectionListener(ActionListener l) {
        selection.removeListener(l);
    }

    /// The conversation last pressed.
    ///
    /// #### Returns
    ///
    /// the conversation, or null
    public Conversation getSelected() {
        return selected;
    }

    /// Fills the list from `account` and keeps it current: a received or
    /// changed message, or a changed conversation, moves its row up.
    ///
    /// #### Parameters
    ///
    /// - `account`: the account; it should be connected
    ///
    /// - `folder`: the folder to show, or null for the account's default
    ///
    /// #### Returns
    ///
    /// the request that loads the conversations
    public AsyncResource<List<Conversation>> bind(MessagingAccount account, Folder folder) {
        unbind();
        this.account = account;
        final BindingListener bound = new BindingListener();
        listener = bound;
        account.addListener(listener);
        loading = true;
        rebuild();
        AsyncResource<List<Conversation>> r = account.listConversations(folder);
        r.except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        if (listener == bound) { // NOPMD CompareObjectsWithEquals - is this binding still the current one
                            loading = false;
                            rebuild();
                        }
                    }
                });
            }
        });
        r.ready(new SuccessCallback<List<Conversation>>() {
            @Override
            public void onSucess(final List<Conversation> value) {
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        // A rebind while this list loaded makes it stale.
                        if (listener == bound) { // NOPMD CompareObjectsWithEquals - is this binding still the current one
                            loading = false;
                            setConversations(value);
                        }
                    }
                });
            }
        });
        return r;
    }

    /// Stops following the account bound last.
    public void unbind() {
        if (account != null && listener != null) {
            account.removeListener(listener);
        }
        boolean wasBound = account != null;
        account = null;
        listener = null;
        loading = false;
        if (wasBound) {
            // Rows built while bound swipe to mark read through that account.
            rebuild();
        }
    }

    private final class BindingListener implements MessagingListener {
        @Override
        public void messagingEvent(MessagingEvent e) {
            Conversation c = e.getConversation();
            // An event queued before unbind or a rebind belongs to the old account.
            if (c == null || listener != this) { // NOPMD CompareObjectsWithEquals - is this binding still the current one
                return;
            }
            if (e.getType() == MessagingEvent.Type.MESSAGE_RECEIVED
                    && e.getMessage() != null) {
                c.setLastMessage(e.getMessage());
            }
            if (e.getType() == MessagingEvent.Type.MESSAGE_RECEIVED
                    || e.getType() == MessagingEvent.Type.MESSAGE_UPDATED
                    || e.getType() == MessagingEvent.Type.CONVERSATION_UPDATED) {
                updateConversation(c);
            }
        }
    }

    private void sort() {
        // Insertion sort: stable, and the list is short and nearly ordered.
        for (int i = 1; i < conversations.size(); i++) {
            Conversation c = conversations.get(i);
            long t = lastActivity(c);
            int j = i - 1;
            while (j >= 0 && lastActivity(conversations.get(j)) < t) {
                conversations.set(j + 1, conversations.get(j));
                j--;
            }
            conversations.set(j + 1, c);
        }
    }

    private static long lastActivity(Conversation c) {
        ConversationMessage m = c.getLastMessage();
        return m == null ? 0 : m.getTimestamp();
    }

    private void rebuild() {
        removeAll();
        if (conversations.isEmpty()) {
            add(loading ? Skeleton.rows(6) : emptyState());
        }
        for (Conversation c : conversations) {
            add(createRow(c));
        }
        revalidateLater();
    }

    /// Builds the row for `c`. Override to change how a row looks; call
    /// [#select(Conversation)] when it is pressed.
    ///
    /// #### Parameters
    ///
    /// - `c`: the conversation
    ///
    /// #### Returns
    ///
    /// the row
    protected Component createRow(final Conversation c) {
        Container row = new Container(new BorderLayout());
        row.setUIID("ConversationRow");
        Participant peer = peer(c);
        String name = c.getTitle() == null ? "" : c.getTitle();
        Avatar avatar = new Avatar(name, peer == null ? null : peer.getAvatar());
        if (peer != null && c.getKind() == ConversationKind.DIRECT
                && peer.getPresence() != null && peer.getPresence() != Presence.UNKNOWN) {
            avatar.setStatusColor(peer.getPresence().getStatusColor());
        }
        row.add(BorderLayout.WEST, avatar);

        boolean unread = c.getUnreadCount() > 0;
        Button title = new Button(name, unread ? "ConversationTitleUnread" : "ConversationTitle");
        Label preview = new Label(preview(c), "ConversationPreview");
        row.add(BorderLayout.CENTER, BoxLayout.encloseY(title, preview));

        Container side = new Container(BoxLayout.y());
        ConversationMessage last = c.getLastMessage();
        side.add(new Label(last == null ? "" : time(last.getTimestamp()), "ConversationTime"));
        if (unread) {
            side.add(new Label(c.getUnreadCount() > 99 ? "99+"
                    : String.valueOf(c.getUnreadCount()), "ConversationUnread"));
        }
        row.add(BorderLayout.EAST, side);
        row.setLeadComponent(title);
        title.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                select(c);
            }
        });
        final MessagingAccount bound = account;
        if (!unread || bound == null) {
            return row;
        }
        Button read = new Button("Read", "ConversationSwipeAction");
        FontImage.setMaterialIcon(read, FontImage.MATERIAL_MARK_EMAIL_READ);
        read.setTextPosition(Component.BOTTOM);
        final SwipeableContainer swipe = new SwipeableContainer(null, read, row);
        read.addActionListener(new MarkRead(swipe, bound, c));
        return swipe;
    }

    private static final class MarkRead implements ActionListener {
        private final SwipeableContainer swipe;
        private final MessagingAccount account;
        private final Conversation conversation;

        MarkRead(SwipeableContainer swipe, MessagingAccount account, Conversation conversation) {
            this.swipe = swipe;
            this.account = account;
            this.conversation = conversation;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            swipe.close();
            account.markRead(conversation, null);
        }
    }

    /// Makes `c` the selection and notifies the selection listeners.
    ///
    /// #### Parameters
    ///
    /// - `c`: the conversation
    protected void select(Conversation c) {
        selected = c;
        selection.fireActionEvent(new ActionEvent(this));
    }

    /// The other side of a direct conversation, or the first other participant.
    private static Participant peer(Conversation c) {
        for (Participant p : c.getParticipants()) {
            if (!p.isSelf()) {
                return p;
            }
        }
        return null;
    }

    /// The first line of the last message's text, with the sender's name in a
    /// group. A mail thread's title is already its subject, so its preview is
    /// the body, falling back to the subject only for a mail with no text.
    static String preview(Conversation c) {
        ConversationMessage m = c.getLastMessage();
        if (m == null) {
            return c.getTopic() == null ? "" : c.getTopic();
        }
        String text = firstLine(m.getText());
        if (text == null && c.getKind() == ConversationKind.MAIL_THREAD) {
            text = m.getSubject();
        }
        if (text == null) {
            text = m.getAttachments().isEmpty() ? "" : m.getAttachments().get(0).getName();
        }
        Participant s = m.getSender();
        if (s != null && !s.isSelf() && c.getKind() != ConversationKind.DIRECT
                && c.getKind() != ConversationKind.MAIL_THREAD && s.getDisplayName() != null) {
            return s.getDisplayName() + ": " + text;
        }
        return text == null ? "" : text;
    }

    /// The first line of `text` that is not blank, or null.
    private static String firstLine(String text) {
        if (text == null) {
            return null;
        }
        int start = 0;
        int len = text.length();
        while (start < len) {
            int nl = text.indexOf('\n', start);
            int end = nl < 0 ? len : nl;
            String line = text.substring(start, end).trim();
            if (line.length() > 0) {
                return line;
            }
            start = end + 1;
        }
        return null;
    }

    /// The time of day for today, otherwise the date.
    static String time(long millis) {
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTime(new Date(millis));
        boolean today = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                && now.get(Calendar.MONTH) == then.get(Calendar.MONTH)
                && now.get(Calendar.DAY_OF_MONTH) == then.get(Calendar.DAY_OF_MONTH);
        return new SimpleDateFormat(today ? "HH:mm" : "MMM d").format(new Date(millis));
    }
}
