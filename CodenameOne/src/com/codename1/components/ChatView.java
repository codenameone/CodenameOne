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
package com.codename1.components;

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatMessageEntry;
import com.codename1.ai.MessagePart;
import com.codename1.ai.Role;
import com.codename1.ai.TextPart;
import com.codename1.l10n.SimpleDateFormat;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.ChatEntry;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Participant;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.Container;
import com.codename1.ui.ContextMenu;
import com.codename1.ui.Display;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.ScrollListener;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/// A scrollable, theme-aware chat surface.
///
/// `ChatView` is a **pure UI component** -- it has no knowledge of
/// LLMs or any specific chat backend. It accepts [ChatMessage]
/// instances (the same data envelope the AI client uses, but
/// equally usable for peer-to-peer messaging) and renders them as
/// styled bubbles. Routing the user's input to a backend and
/// piping responses back into the view is the caller's job. For
/// LLM use there's a ready-made binding -- see
/// `com.codename1.ai.LlmChatBinding` -- but the same surface
/// trivially supports a WhatsApp-style peer chat:
///
/// ```
/// ChatView view = new ChatView();
/// view.setOnSend(evt -> {
///     String text = view.getInput().getText();
///     view.getInput().clear();
///     view.addMessage(ChatMessage.user(text));          // outgoing
///     chatService.send(text, peerReply -> {
///         // peer responses render as "assistant" bubbles
///         view.addMessage(ChatMessage.assistant(peerReply));
///     });
/// });
/// // System / "X joined the chat" notices use ChatMessage.system.
/// ```
///
/// The `USER` / `ASSISTANT` / `SYSTEM` roles map naturally to
/// self / peer / system-notice in a peer chat; rename via CSS
/// (the bubble UIIDs are `ChatBubbleUser`, `ChatBubbleAssistant`,
/// `ChatBubbleSystem`) if the visual treatment needs to differ.
/// Apps that need a totally different message data type can
/// subclass and override [#createBubble(ChatMessage)] to render
/// however they like while still using `ChatMessage` as the
/// transport.
///
/// #### Default UIIDs
///
/// `ChatView`, `ChatViewMessages`, `ChatBubbleUser`,
/// `ChatBubbleAssistant`, `ChatBubbleSystem`, `ChatBubbleText`,
/// `ChatTypingIndicator`, `ChatInput`, `ChatInputField`,
/// `ChatSendButton`, `ChatAttachButton`, `ChatVoiceButton`.
///
/// #### Messaging entries
///
/// Entries that are not AI turns -- chat and mail from a
/// `com.codename1.messaging.MessagingAccount` -- get more: a day separator
/// (`ChatDaySeparator`) above the first entry of each day, the sender's
/// name (`ChatSenderName`) and [Avatar] beside the first of a run of
/// entries from one sender (later ones use `ChatRowContinued`), the quoted
/// entry a reply answers (`ChatBubbleQuote`), attachments
/// (`ChatAttachment`, `ChatAttachmentImage`), reactions and a footer with
/// time and delivery ticks. Scrolling to the top asks
/// [#addLoadOlderListener(ActionListener)] for history, inserted with
/// [#prependMessages(List)] without moving the reader's place, and
/// [#setMaxRows(int)] bounds how many rows exist at once.
///
/// A long press or a secondary click on a bubble opens a [ContextMenu] of
/// the commands [#setMessageCommands(MessageCommands)] gives for that entry;
/// [MessagingBinding] supplies the ones its account can carry out.
public class ChatView extends Container {
    /// Consecutive entries from one sender closer together than this share
    /// one name and avatar.
    private static final long GROUP_GAP = 5 * 60 * 1000L;
    /// How much of the history becomes rows when the reader reaches the top.
    private static final int PAGE = 30;
    private static final int QUOTE_LENGTH = 80;

    private final MessageList messages;
    private final ChatInput input;
    private MessageCommands messageCommands;
    // One listener for every bubble, registered only while there are
    // commands: a context-menu listener makes the view hit-test pointers.
    private final ActionListener menuListener = new ActionListener() {
        @Override
        public void actionPerformed(ActionEvent evt) {
            showMessageMenu(evt);
        }
    };
    private final Label typing;
    private final List<ChatEntry> history = new ArrayList<ChatEntry>();
    /// Parallel to `history`; null where an entry has no row (yet, or any more).
    private final List<Row> rows = new ArrayList<Row>();
    /// Index of the oldest entry with a row; every later entry has one.
    private int first;
    private int maxRows;
    private boolean showAvatars = true;
    private boolean showSenders = true;
    private boolean hasMoreHistory = true;
    private boolean loadingOlder;
    private final EventDispatcher olderListeners = new EventDispatcher();
    private final EventDispatcher attachmentListeners = new EventDispatcher();
    private Attachment selectedAttachment;
    private ChatEntry selectedAttachmentEntry;

    /// One entry's row: the component in the list, its bubble and, for a
    /// messaging entry, the parts grouping shows and hides.
    static final class Row {
        Container component;
        ChatBubble bubble;
        Label day;
        Avatar avatar;
        Label sender;
    }

    /// The scrolling list, with the scroll position the view adjusts as rows
    /// come and go above what the reader is looking at.
    static final class MessageList extends Container {
        MessageList() {
            super(new BoxLayout(BoxLayout.Y_AXIS));
        }

        // a scroll to the newest message asked for before the list was in a
        // form (history added before the chat is shown); done by the first
        // layout that has a height to scroll in
        boolean scrollToEndPending;

        void scrollBy(int dy) {
            setScrollY(Math.max(0, getScrollY() + dy));
        }

        @Override
        public void setWidth(int width) {
            if (width != getWidth()) {
                // rows measure their wrapped height at this width (RowBox);
                // sizes taken at another width, or before there was one,
                // are stale
                setShouldCalcPreferredSize(true);
            }
            super.setWidth(width);
        }

        @Override
        public void layoutContainer() {
            super.layoutContainer();
            if (scrollToEndPending && getHeight() > 0 && getComponentForm() != null) {
                scrollToEndPending = false;
                setScrollY(Math.max(0, getScrollDimension().getHeight() - getHeight()));
            }
        }
    }

    /// One row of the list. A bubble's text is a `TextArea`, which wraps to
    /// its current width, and a row that was never laid out has none, so its
    /// preferred height would come out one line high. Like
    /// `SpanLabel.calcPreferredSize()`, the row runs its real layout at the
    /// width the list's `BoxLayout` will give it before it reports a size.
    static final class RowBox extends Container {
        private boolean measuring;

        RowBox(com.codename1.ui.layouts.Layout layout) {
            super(layout);
        }

        @Override
        protected Dimension calcPreferredSize() {
            Container p = getParent();
            // the width BoxLayout.layoutContainer gives a child, scrollbar
            // gap included; measured wider, the text wraps to fewer lines
            // than it is laid out in and the row comes up short
            if (p == null || measuring) {
                // a layout during this row's own measuring layout gets the
                // plain size
                return super.calcPreferredSize();
            }
            // Container.getSideGap() before the list knows its content
            // height, without asking it (that measures every row): the list
            // always scrolls, so the gap is the scrollbar's. Measuring a few
            // pixels narrower than a list too short to scroll can only make a
            // bubble a line taller, never clip it.
            int gap = p.isScrollVisible() ? p.getUIManager().getLookAndFeel().getVerticalScrollWidth() : 0;
            // getWidth(), not getLayoutWidth(): before the list has a width
            // the latter answers its preferred width, which measures this
            // row again (endless recursion, seen on the JavaScript port).
            // Unsized, the row reports its plain size; the list's first
            // layout gives it a width and measures again.
            int w = p.getWidth() - gap
                    - p.getStyle().getHorizontalPadding() - getStyle().getHorizontalMargins();
            if (w <= 0) {
                return super.calcPreferredSize();
            }
            measuring = true;
            try {
                return measureAt(w);
            } finally {
                measuring = false;
            }
        }

        private Dimension measureAt(int w) {
            int ow = getWidth();
            int oh = getHeight();
            setWidth(w);
            if (oh <= 0) {
                setHeight(1);
            }
            // the first layout gives each text its width, which invalidates
            // the text; the containers above it are measured again after it
            layoutContainer();
            invalidateChildren(this);
            Dimension d = super.calcPreferredSize();
            setWidth(ow);
            setHeight(oh);
            // the list lays the row out again at its real height
            setShouldLayout(true);
            return d;
        }

        private static void invalidateChildren(Container c) {
            int n = c.getComponentCount();
            for (int i = 0; i < n; i++) {
                Component k = c.getComponentAt(i);
                if (k instanceof Container) {
                    k.setShouldCalcPreferredSize(true);
                    invalidateChildren((Container) k);
                }
            }
        }
    }

    /// Asks for older history when the list is scrolled to its top.
    private static final class TopWatcher implements ScrollListener {
        private final ChatView view;

        TopWatcher(ChatView view) {
            this.view = view;
        }

        @Override
        public void scrollChanged(int x, int y, int oldX, int oldY) {
            if (y <= 0 && oldY > 0) {
                view.reachedTop();
            }
        }
    }

    public ChatView() {
        super(new BorderLayout());
        setUIID("ChatView");
        messages = new MessageList();
        messages.setUIID("ChatViewMessages");
        messages.setScrollableY(true);
        messages.addScrollListener(new TopWatcher(this));
        typing = new Label("...");
        typing.setUIID("ChatTypingIndicator");
        typing.setVisible(false);
        input = new ChatInput();

        Container bottom = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        bottom.add(typing);
        bottom.add(input);

        add(BorderLayout.CENTER, messages);
        add(BorderLayout.SOUTH, bottom);
    }

    /// Renders `message` as a new [ChatBubble] at the bottom of the
    /// list and scrolls into view. Safe to call from any thread.
    ///
    /// The bubble itself is laid out inside a single-row FlowLayout
    /// container whose alignment is driven by the message role:
    /// USER -> right, ASSISTANT -> left, SYSTEM -> centre. That keeps
    /// the bubble's *visible width* anchored to its text content
    /// rather than stretching across the full chat surface, which is
    /// what makes a chat bubble actually look like a bubble.
    public ChatBubble addMessage(final ChatMessage message) {
        return insert(new ChatMessageEntry(message), -1);
    }

    /// Appends any conversation entry -- a chat message or mail from a
    /// `com.codename1.messaging.MessagingAccount`, or an AI turn -- and
    /// scrolls to it. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `entry`: the entry
    ///
    /// #### Returns
    ///
    /// the bubble created for it
    public ChatBubble addMessage(ChatEntry entry) {
        return insert(entry, -1);
    }

    /// Inserts older entries above everything shown, as a history page loads,
    /// keeping what the reader is looking at in place. Safe from any thread.
    /// Ends the request [#addLoadOlderListener(ActionListener)] made; pass an
    /// empty list, or call [#setHasMoreHistory(boolean)], when there is no more.
    ///
    /// #### Parameters
    ///
    /// - `older`: the entries, oldest first
    public void prependMessages(final List<? extends ChatEntry> older) {
        onEdt(new Runnable() {
            @Override
            public void run() {
                loadingOlder = false;
                if (older.isEmpty()) {
                    hasMoreHistory = false;
                    return;
                }
                int before = contentHeight();
                for (int i = older.size() - 1; i >= 0; i--) {
                    insertNow(older.get(i), 0, false);
                }
                keepPlace(before);
            }
        });
    }

    /// Shows a page of history in the order of the page, keeping what the reader is looking at
    /// in place. An entry that is shown already stays as it is, and the rest of the page goes
    /// before and after it. Ends the request for older history like `prependMessages`.
    void mergeHistory(final List<? extends ChatEntry> page) {
        onEdt(new Runnable() {
            @Override
            public void run() {
                loadingOlder = false;
                int before = contentHeight();
                int size = history.size();
                int at = 0;
                for (ChatEntry e : page) {
                    int shown = indexOfId(e.getId());
                    if (shown < 0) {
                        insertNow(e, at, false);
                        at++;
                    } else {
                        at = Math.max(at, shown + 1);
                    }
                }
                if (history.size() > size) {
                    keepPlace(before);
                }
            }
        });
    }

    /// Replaces the shown entry with the same id by `entry`: an edit, a
    /// receipt, a reaction. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `entry`: the updated entry
    ///
    /// #### Returns
    ///
    /// true if an entry with that id was shown
    public boolean updateMessage(final ChatEntry entry) {
        final boolean[] found = new boolean[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                int i = indexOfId(entry.getId());
                if (i >= 0) {
                    history.set(i, entry);
                    Row row = rows.get(i);
                    if (row != null) {
                        row.bubble.updateEntry(entry);
                    }
                    // A new time or sender can change the separator and grouping.
                    decorate(i);
                    decorate(i + 1);
                    requote(entry.getId());
                    found[0] = true;
                }
            }
        });
        return found[0];
    }

    /// Replaces the shown entry with id `id` by `entry`, which may carry a
    /// different id: a pending message becoming the one the service sent.
    /// Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id of the entry to replace
    ///
    /// - `entry`: its replacement
    ///
    /// #### Returns
    ///
    /// true if an entry with that id was shown
    public boolean replaceMessage(final String id, final ChatEntry entry) {
        final boolean[] found = new boolean[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                int i = indexOfId(id);
                if (i < 0) {
                    return;
                }
                history.set(i, entry);
                Row row = rows.get(i);
                if (row != null) {
                    row.component.remove();
                    rows.set(i, null);
                    materialize(i);
                    decorate(i + 1);
                    relayout(null);
                }
                requote(id);
                requote(entry.getId());
                found[0] = true;
            }
        });
        return found[0];
    }

    /// Removes the shown entry with this id. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `id`: the entry id
    ///
    /// #### Returns
    ///
    /// true if one was removed
    public boolean removeMessage(final String id) {
        final boolean[] found = new boolean[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                int i = indexOfId(id);
                if (i >= 0) {
                    Row row = rows.remove(i);
                    history.remove(i);
                    if (row != null) {
                        row.component.remove();
                        relayout(null);
                    }
                    if (i < first) {
                        first--;
                    }
                    decorate(i);
                    requote(id);
                    found[0] = true;
                }
            }
        });
        return found[0];
    }

    /// Whether incoming entries show their sender's avatar beside the first
    /// bubble of each run. On by default; a one-to-one conversation may turn it
    /// off. Affects entries added afterwards and those re-decorated.
    ///
    /// #### Parameters
    ///
    /// - `show`: true to show avatars
    public void setShowAvatars(boolean show) {
        showAvatars = show;
    }

    /// Whether incoming entries show their sender's name above the first
    /// bubble of each run. On by default.
    ///
    /// #### Parameters
    ///
    /// - `show`: true to show names
    public void setShowSenders(boolean show) {
        showSenders = show;
    }

    /// Bounds how many entries have rows at once, so a long conversation does
    /// not keep thousands of components alive. Rows scrolled far above are
    /// released as new entries arrive and rebuilt from the kept entries when
    /// the reader scrolls back up. 0, the default, keeps every row.
    ///
    /// #### Parameters
    ///
    /// - `max`: the most rows, 0 for no limit
    public void setMaxRows(int max) {
        maxRows = Math.max(0, max);
    }

    /// Whether older history may exist beyond the first entry. While true,
    /// reaching the top of the list asks the listeners of
    /// [#addLoadOlderListener(ActionListener)] for more.
    ///
    /// #### Parameters
    ///
    /// - `more`: false once the start of the conversation is shown
    public void setHasMoreHistory(boolean more) {
        hasMoreHistory = more;
        loadingOlder = false;
    }

    /// Called, on the EDT, when the reader scrolls to the top and older
    /// history may exist. Load a page and hand it to
    /// [#prependMessages(List)]; no further request comes until then.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addLoadOlderListener(ActionListener l) {
        olderListeners.addListener(l);
    }

    /// Removes a listener added with [#addLoadOlderListener(ActionListener)].
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeLoadOlderListener(ActionListener l) {
        olderListeners.removeListener(l);
    }

    /// Called when an attachment in a bubble is tapped; read it with
    /// [#getSelectedAttachment()].
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addAttachmentListener(ActionListener l) {
        attachmentListeners.addListener(l);
    }

    /// Removes a listener added with [#addAttachmentListener(ActionListener)].
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeAttachmentListener(ActionListener l) {
        attachmentListeners.removeListener(l);
    }

    /// The attachment last tapped.
    ///
    /// #### Returns
    ///
    /// the attachment, or null
    public Attachment getSelectedAttachment() {
        return selectedAttachment;
    }

    /// The entry holding the attachment last tapped.
    ///
    /// #### Returns
    ///
    /// the entry, or null
    public ChatEntry getSelectedAttachmentEntry() {
        return selectedAttachmentEntry;
    }

    /// Entry `i`'s row, or null when it has none; for tests.
    Row row(int i) {
        return rows.get(i);
    }

    void attachmentTapped(ChatEntry entry, Attachment a) {
        selectedAttachment = a;
        selectedAttachmentEntry = entry;
        attachmentListeners.fireActionEvent(new ActionEvent(this));
    }

    void reachedTop() {
        if (first > 0) {
            int before = contentHeight();
            int from = Math.max(0, first - PAGE);
            for (int i = first - 1; i >= from; i--) {
                materialize(i);
            }
            keepPlace(before);
            return;
        }
        if (hasMoreHistory && !loadingOlder && olderListeners.hasListeners()) {
            loadingOlder = true;
            olderListeners.fireActionEvent(new ActionEvent(this));
        }
    }

    /// Lays the rows out again after a change and, when `scrollTo` is given,
    /// scrolls it into view. Without a form there is nothing to scroll; a
    /// view shown later calls [#scrollToLatest()].
    private void relayout(Component scrollTo) {
        if (scrollTo == null || messages.getComponentForm() == null) {
            if (scrollTo != null) {
                messages.scrollToEndPending = true;
            }
            messages.revalidateLater();
            return;
        }
        messages.revalidate();
        if (scrollTo.getParent() != null) {
            messages.scrollComponentToVisible(scrollTo);
        }
    }

    /// Scrolls to the newest message once the view is on a form. Messages
    /// that arrive while the view is off screen cannot scroll it, so a view
    /// that is shown again (a chat panel reopened over a form) calls this.
    public void scrollToLatest() {
        if (messages.getComponentCount() == 0) {
            return;
        }
        relayout(messages.getComponentAt(messages.getComponentCount() - 1));
    }

    private int contentHeight() {
        return messages.getComponentForm() == null ? -1 : messages.getScrollDimension().getHeight();
    }

    /// After rows were added above the view, moves the scroll position down by
    /// their height so the reader's place stays put.
    private void keepPlace(int before) {
        if (before < 0) {
            relayout(null);
            return;
        }
        messages.revalidate();
        messages.scrollBy(messages.getScrollDimension().getHeight() - before);
    }

    private int indexOfId(String id) {
        if (id == null) {
            return -1;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            if (id.equals(history.get(i).getId())) {
                return i;
            }
        }
        return -1;
    }

    private static void onEdt(Runnable r) {
        if (Display.getInstance().isEdt()) {
            r.run();
        } else {
            Display.getInstance().callSeriallyAndWait(r);
        }
    }

    private ChatBubble insert(final ChatEntry message, final int index) {
        final ChatBubble[] out = new ChatBubble[1];
        onEdt(new Runnable() {
            @Override
            public void run() {
                out[0] = insertNow(message, index, true);
            }
        });
        return out[0];
    }

    private ChatBubble insertNow(ChatEntry message, int index, boolean scroll) {
        int at = index < 0 ? history.size() : index;
        history.add(at, message);
        rows.add(at, null);
        if (at < first) {
            first++;
            return null;
        }
        Row row = materialize(at);
        decorate(at + 1);
        // A newly shown entry may be the one a later entry quotes.
        for (int i = at + 1; i < history.size(); i++) {
            if (message.getId() != null && message.getId().equals(history.get(i).getReplyToId())) {
                quote(i);
            }
        }
        if (index < 0) {
            trim();
            relayout(scroll ? row.bubble : null);
        }
        return row.bubble;
    }

    /// Builds the row for entry `i`, whose neighbours below already have rows.
    private Row materialize(int i) {
        ChatEntry message = history.get(i);
        Row row = new Row();
        ChatBubble b = message instanceof ChatMessageEntry
                ? createBubble(((ChatMessageEntry) message).getMessage()) : createBubble(message);
        b.owner = this;
        row.bubble = b;
        Container line = message instanceof ChatMessageEntry
                ? new RowBox(new FlowLayout(alignmentFor(message))) : new Container(new FlowLayout(alignmentFor(message)));
        line.setUIID("ChatBubbleRow");
        if (message instanceof ChatMessageEntry) {
            line.add(b);
            row.component = line;
        } else {
            row.day = new Label();
            row.day.setUIID("ChatDaySeparator");
            row.day.getAllStyles().setAlignment(CENTER);
            Container column = new Container(new BoxLayout(BoxLayout.Y_AXIS));
            row.sender = new Label(senderLabel(message));
            row.sender.setUIID("ChatSenderName");
            column.add(row.sender);
            if (message.getDirection() == Direction.INCOMING) {
                // The avatar beside a column that takes the rest of the row. In
                // one flow the column wrapped below the avatar whenever the
                // text was wider than what was left, and the row kept a band
                // of empty space under the bubble.
                row.avatar = createAvatar(message.getSender());
                line.setLayout(new BorderLayout());
                Container avatarCell = new Container(new BoxLayout(BoxLayout.Y_AXIS));
                avatarCell.add(row.avatar);
                line.add(BorderLayout.WEST, avatarCell);
                Container bubbleLine = new Container(new FlowLayout(alignmentFor(message)));
                bubbleLine.add(b);
                column.add(bubbleLine);
                line.add(BorderLayout.CENTER, column);
            } else {
                column.add(b);
                line.add(column);
            }
            Container stack = new RowBox(new BoxLayout(BoxLayout.Y_AXIS));
            stack.setUIID("Container");
            stack.add(row.day);
            stack.add(line);
            row.component = stack;
        }
        rows.set(i, row);
        messages.addComponent(i - first < 0 ? 0 : i - first, row.component);
        if (i < first) {
            first = i;
        }
        decorate(i);
        quote(i);
        return row;
    }

    /// Releases rows from the top while more than [#setMaxRows(int)] exist.
    private void trim() {
        if (maxRows <= 0) {
            return;
        }
        int removed = 0;
        while (history.size() - first > maxRows) {
            Row row = rows.get(first);
            removed += row.component.getOuterHeight();
            row.component.remove();
            rows.set(first, null);
            first++;
        }
        if (removed > 0) {
            messages.scrollBy(-removed);
        }
    }

    /// The avatar beside an incoming entry. Override to load pictures from
    /// [Participant#getAvatarUrl()].
    ///
    /// #### Parameters
    ///
    /// - `sender`: the sender, possibly null
    ///
    /// #### Returns
    ///
    /// the avatar
    protected Avatar createAvatar(Participant sender) {
        Avatar a = new Avatar(senderName(sender), sender == null ? null : sender.getAvatar());
        a.setSize(8);
        return a;
    }

    /// The name shown above an incoming entry's bubble; the sender's display
    /// name by default. Override to add a role, such as "AI" or "Support".
    ///
    /// #### Parameters
    ///
    /// - `entry`: the entry
    ///
    /// #### Returns
    ///
    /// the label text, empty for none
    protected String senderLabel(ChatEntry entry) {
        return senderName(entry.getSender());
    }

    /// Listens to the message list scrolling, e.g. to collapse a banner
    /// once the reader scrolls.
    public void addMessagesScrollListener(ScrollListener l) {
        messages.addScrollListener(l);
    }

    /// Stops listening to the message list scrolling.
    public void removeMessagesScrollListener(ScrollListener l) {
        messages.removeScrollListener(l);
    }

    private static String senderName(Participant p) {
        if (p == null) {
            return "";
        }
        return p.getDisplayName() != null ? p.getDisplayName() : p.getId();
    }

    /// Shows or hides entry `i`'s day separator, name and avatar from the
    /// entry before it.
    private void decorate(int i) {
        if (i < 0 || i >= history.size() || rows.get(i) == null || rows.get(i).day == null) {
            return;
        }
        Row row = rows.get(i);
        ChatEntry e = history.get(i);
        ChatEntry prev = i > 0 ? history.get(i - 1) : null;
        boolean newDay = e.getTimestamp() > 0 && (prev == null || prev.getTimestamp() <= 0
                || !sameDay(prev.getTimestamp(), e.getTimestamp()));
        row.day.setText(newDay ? dayLabel(e.getTimestamp()) : "");
        row.day.setHidden(!newDay);
        boolean continues = !newDay && prev != null && !(prev instanceof ChatMessageEntry)
                && prev.getDirection() == e.getDirection() && sameSender(prev, e)
                && (e.getTimestamp() <= 0 || prev.getTimestamp() <= 0
                || Math.abs(e.getTimestamp() - prev.getTimestamp()) < GROUP_GAP);
        boolean incoming = e.getDirection() == Direction.INCOMING;
        row.sender.setHidden(!incoming || !showSenders || continues
                || row.sender.getText().length() == 0);
        if (row.avatar != null) {
            row.avatar.setHidden(!showAvatars);
            // A continuation keeps the avatar's space, so bubbles line up.
            row.avatar.setVisible(!continues);
        }
        row.component.setUIID(continues ? "ChatRowContinued" : "Container");
    }

    private static boolean sameSender(ChatEntry a, ChatEntry b) {
        Participant x = a.getSender();
        Participant y = b.getSender();
        if (x == null || y == null) {
            return x == y; // NOPMD CompareObjectsWithEquals - same instance, ids are checked next
        }
        return x.getId() != null && x.getId().equals(y.getId());
    }

    /// Refreshes every shown quote of the entry with this id, and of the
    /// entry itself, after it changed, went or took a new id.
    private void requote(String id) {
        for (int j = 0; j < history.size(); j++) {
            ChatEntry e = history.get(j);
            if (id != null && (id.equals(e.getReplyToId()) || id.equals(e.getId()))) {
                quote(j);
            }
        }
    }

    /// Shows the quote of the entry `i` replies to, when that entry is here.
    private void quote(int i) {
        Row row = rows.get(i);
        ChatEntry e = history.get(i);
        if (row == null || e.getReplyToId() == null || e instanceof ChatMessageEntry) {
            return;
        }
        int q = indexOfId(e.getReplyToId());
        if (q < 0) {
            row.bubble.setQuote(null, UIManager.getInstance().localize("ChatView.earlierMessage",
                    "Earlier message"));
            return;
        }
        ChatEntry quoted = history.get(q);
        String text = quoted.getText();
        if (text == null) {
            text = "";
        }
        if (text.length() == 0 && !quoted.getAttachments().isEmpty()) {
            text = quoted.getAttachments().get(0).getName();
        }
        text = text.replace('\n', ' ');
        if (text.length() > QUOTE_LENGTH) {
            text = text.substring(0, QUOTE_LENGTH - 3) + "...";
        }
        row.bubble.setQuote(senderName(quoted.getSender()), text);
    }

    static boolean sameDay(long a, long b) {
        Calendar x = Calendar.getInstance();
        x.setTime(new Date(a));
        Calendar y = Calendar.getInstance();
        y.setTime(new Date(b));
        return x.get(Calendar.YEAR) == y.get(Calendar.YEAR)
                && x.get(Calendar.MONTH) == y.get(Calendar.MONTH)
                && x.get(Calendar.DAY_OF_MONTH) == y.get(Calendar.DAY_OF_MONTH);
    }

    /// The text of the separator above the first entry of a day: Today,
    /// Yesterday, or the date. Override to change it.
    ///
    /// #### Parameters
    ///
    /// - `time`: a time on that day
    ///
    /// #### Returns
    ///
    /// the label
    protected String dayLabel(long time) {
        long now = System.currentTimeMillis();
        if (sameDay(time, now)) {
            return UIManager.getInstance().localize("ChatView.today", "Today");
        }
        if (sameDay(time, now - 24L * 60 * 60 * 1000)) {
            return UIManager.getInstance().localize("ChatView.yesterday", "Yesterday");
        }
        Calendar c = Calendar.getInstance();
        int year = c.get(Calendar.YEAR);
        c.setTime(new Date(time));
        String pattern = c.get(Calendar.YEAR) == year ? "EEE, MMM d" : "MMM d, yyyy";
        return new SimpleDateFormat(pattern).format(new Date(time));
    }

    /// Appends an empty assistant/peer bubble that subsequent
    /// [ChatBubble#appendText] calls (or [#appendToLastMessage]) can
    /// stream tokens into. Returns the bubble so the caller can
    /// retain the reference -- the typical pattern is to capture it
    /// before opening a streaming network call.
    public ChatBubble beginAssistantStream() {
        return addMessage(new ChatMessage(Role.ASSISTANT,
                Arrays.<MessagePart>asList(new TextPart(""))));
    }

    /// Append a streaming token delta to the most recently added
    /// bubble. Safe to call off-EDT. No-op when there is no
    /// bubble yet.
    public void appendToLastMessage(String delta) {
        if (rows.isEmpty() || rows.get(rows.size() - 1) == null) {
            return;
        }
        rows.get(rows.size() - 1).bubble.appendText(delta);
    }

    /// Replaces the stored message for a bubble whose text has changed, so
    /// `#getHistory` reflects a streamed reply rather than the empty
    /// placeholder `#beginAssistantStream` created. Only the text is replaced:
    /// a message may be a single text part and still carry tool calls, a
    /// participant name or a tool call id, and dropping those breaks the replay
    /// that a following tool result belongs to. A message whose content is not
    /// a single text part -- one holding an image, say -- is left alone
    /// entirely. Called on the EDT by [ChatBubble].
    void bubbleTextChanged(ChatBubble bubble, String text) {
        int i = -1;
        for (int j = rows.size() - 1; j >= first; j--) {
            if (rows.get(j) != null && rows.get(j).bubble == bubble) { // NOPMD CompareObjectsWithEquals - finding this exact bubble
                i = j;
                break;
            }
        }
        if (i < 0) {
            return;
        }
        if (!(history.get(i) instanceof ChatMessageEntry)) {
            return;
        }
        ChatMessage existing = ((ChatMessageEntry) history.get(i)).getMessage();
        List<MessagePart> parts = existing.getParts();
        if (parts == null || parts.size() != 1 || !(parts.get(0) instanceof TextPart)) {
            return;
        }
        ChatMessage replacement = new ChatMessage(existing.getRole(),
                Arrays.<MessagePart>asList(new TextPart(text)),
                existing.getToolCalls(), existing.getName(),
                existing.getToolCallId());
        ChatMessageEntry entry = new ChatMessageEntry(replacement);
        history.set(i, entry);
        // The bubble hands the same message out through getMessage(), so it has
        // to move too -- otherwise the two answers to "what does this bubble
        // say" disagree the moment anything streams into it.
        bubble.setMessage(entry);
    }

    public void setTypingIndicatorVisible(final boolean v) {
        Runnable r = new Runnable() {
            @Override
            public void run() {
                typing.setVisible(v);
                typing.getParent().revalidateLater();
            }
        };
        if (Display.getInstance().isEdt()) {
            r.run();
        } else {
            Display.getInstance().callSerially(r);
        }
    }

    /// Gives the commands a bubble's menu offers.
    public interface MessageCommands {
        /// The commands for `entry`, or null or none for no menu.
        ///
        /// #### Parameters
        ///
        /// - `entry`: the entry whose bubble was pressed
        ///
        /// #### Returns
        ///
        /// the commands
        Command[] commandsFor(ChatEntry entry);
    }

    /// Sets what a long press or secondary click on a bubble offers.
    ///
    /// #### Parameters
    ///
    /// - `commands`: the source of each bubble's commands, or null for no menu
    public void setMessageCommands(MessageCommands commands) {
        if (commands != null && messageCommands == null) {
            addContextMenuListener(menuListener);
        } else if (commands == null && messageCommands != null) {
            removeContextMenuListener(menuListener);
        }
        messageCommands = commands;
    }

    /// The source of each bubble's menu.
    ///
    /// #### Returns
    ///
    /// the source, or null
    public MessageCommands getMessageCommands() {
        return messageCommands;
    }

    private void showMessageMenu(ActionEvent e) {
        MessageCommands source = messageCommands;
        Component hit = getComponentAt(e.getX(), e.getY());
        while (hit != null && hit != this && !(hit instanceof ChatBubble)) { // NOPMD CompareObjectsWithEquals - stop at this view
            hit = hit.getParent();
        }
        if (source == null || !(hit instanceof ChatBubble) || ((ChatBubble) hit).getEntry() == null) {
            return;
        }
        ChatBubble b = (ChatBubble) hit;
        Command[] commands = source.commandsFor(b.getEntry());
        if (commands != null && commands.length > 0) {
            e.consume();
            ContextMenu.show(b, e.getX(), e.getY(), commands);
        }
    }

    public void setOnSend(ActionListener listener) {
        input.setOnSend(listener);
    }

    public void setOnAttach(ActionListener listener) {
        input.setOnAttach(listener);
    }

    public void setOnVoice(ActionListener listener) {
        input.setOnVoice(listener);
    }

    public ChatInput getInput() {
        return input;
    }

    public List<ChatMessage> getHistory() {
        List<ChatMessage> out = new ArrayList<ChatMessage>();
        for (ChatEntry e : history) {
            if (e instanceof ChatMessageEntry) {
                out.add(((ChatMessageEntry) e).getMessage());
            }
        }
        return Collections.unmodifiableList(out);
    }

    /// Every entry shown, oldest first, AI turns and messaging entries alike.
    ///
    /// #### Returns
    ///
    /// the entries
    public List<ChatEntry> getEntries() {
        return Collections.unmodifiableList(new ArrayList<ChatEntry>(history));
    }

    /// Override to swap in a custom bubble renderer (e.g. one that
    /// understands markdown, shows avatars, or formats peer
    /// messages differently from LLM responses). Default delegates
    /// to [ChatBubble].
    protected ChatBubble createBubble(ChatMessage message) {
        return new ChatBubble(message);
    }

    /// Creates the bubble for an entry that is not an AI turn. Override for
    /// custom rendering.
    ///
    /// #### Parameters
    ///
    /// - `entry`: the entry
    ///
    /// #### Returns
    ///
    /// the bubble
    protected ChatBubble createBubble(ChatEntry entry) {
        return new ChatBubble(entry);
    }

    private static int alignmentFor(ChatEntry e) {
        if (e instanceof ChatMessageEntry) {
            return alignmentFor(((ChatMessageEntry) e).getMessage().getRole());
        }
        if (e.getDirection() == Direction.OUTGOING) {
            return Component.RIGHT;
        }
        if (e.getDirection() == Direction.SYSTEM) {
            return Component.CENTER;
        }
        return Component.LEFT;
    }

    private static int alignmentFor(Role role) {
        if (role == Role.USER) {
            return Component.RIGHT;
        }
        if (role == Role.SYSTEM) {
            return Component.CENTER;
        }
        return Component.LEFT;
    }
}
