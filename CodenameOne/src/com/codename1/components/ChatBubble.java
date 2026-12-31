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
import com.codename1.ai.Role;
import com.codename1.l10n.SimpleDateFormat;
import com.codename1.messaging.Attachment;
import com.codename1.messaging.ChatEntry;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Reaction;
import com.codename1.ui.Button;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.Date;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.TextArea;
import com.codename1.ui.layouts.BorderLayout;

/// One row in a [ChatView]. Renders a [ChatEntry] (an AI [ChatMessage], or a
/// `com.codename1.messaging.ConversationMessage`) as a styled
/// container holding a `TextArea` for the body text. Defaults the
/// UIID based on the message [Role]: `ChatBubbleUser`,
/// `ChatBubbleAssistant`, `ChatBubbleSystem`.
///
/// The body `TextArea` is non-editable and uses native scrolling
/// behaviour off; it wraps within the bubble. Apps that want richer
/// rendering (markdown, code blocks) can subclass and override
/// [#renderBody] without rewriting the wrapper.
public class ChatBubble extends Container {
    /// The view this bubble belongs to, set when it is added. Package private:
    /// this is bookkeeping between ChatView and its bubbles, not API.
    ChatView owner;

    /// The part of the rendered body that is conversation. Annotations are
    /// shown in the bubble but never recorded here.
    private String conversation = "";

    private final TextArea body;
    /// Not final: when the bubble's conversational text changes, the owning
    /// view replaces this so getMessage() and ChatView#getHistory agree.
    private ChatEntry message;

    public ChatBubble(ChatMessage message) {
        this(new ChatMessageEntry(message));
    }

    /// Creates a bubble for any conversation entry. Entries that are not AI
    /// turns also show a footer with the time, an edited mark and the
    /// delivery state, and a row of reactions.
    ///
    /// #### Parameters
    ///
    /// - `message`: the entry to show
    public ChatBubble(ChatEntry message) {
        super(new BorderLayout());
        this.message = message;
        setUIID(message instanceof ChatMessageEntry
                ? defaultUiidFor(((ChatMessageEntry) message).getMessage().getRole())
                : defaultUiidFor(message.getDirection()));
        this.body = new TextArea(message.getText());
        // The bubble starts out showing the message's text, so that text is
        // already conversation. Leaving this empty would make the first append
        // record only the delta and drop everything the message came with.
        // getText() concatenates the text parts and never answers null.
        this.conversation = message.getText();
        body.setEditable(false);
        body.setUIID("ChatBubbleText");
        body.setGrowByContent(true);
        body.setActAsLabel(true);
        body.getAllStyles().setBgTransparency(0);
        add(BorderLayout.CENTER, body);
        if (!(message instanceof ChatMessageEntry)) {
            addEntryDecorations(message);
        }
    }

    private Label footer;
    private Container reactionsRow;
    private Container attachmentsBox;
    private Label quote;

    private void addEntryDecorations(ChatEntry e) {
        footer = new Label(footerText(e));
        footer.setUIID("ChatBubbleMeta");
        reactionsRow = new Container(new FlowLayout());
        reactionsRow.setUIID("ChatBubbleReactions");
        fillReactions(e);
        attachmentsBox = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        attachmentsBox.setUIID("ChatBubbleAttachments");
        fillAttachments(e);
        Container south = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        south.add(attachmentsBox);
        south.add(reactionsRow);
        south.add(footer);
        add(BorderLayout.SOUTH, south);
        quote = new Label();
        quote.setUIID("ChatBubbleQuote");
        quote.setHidden(true);
        add(BorderLayout.NORTH, quote);
        body.setHidden(e.getText().length() == 0 && !e.getAttachments().isEmpty());
    }

    /// Shows the entry this one replies to above its text, as `who: text`.
    /// [ChatView] calls it with the quoted entry when it is in the view.
    ///
    /// #### Parameters
    ///
    /// - `who`: the quoted sender's name, or null
    ///
    /// - `text`: the quoted text, shortened by the caller; null hides the quote
    public void setQuote(String who, String text) {
        if (quote == null) {
            return;
        }
        if (text == null) {
            quote.setHidden(true);
            return;
        }
        quote.setText(who == null || who.length() == 0 ? text : who + ": " + text);
        quote.setHidden(false);
    }

    private void fillAttachments(ChatEntry e) {
        attachmentsBox.removeAll();
        for (Attachment a : e.getAttachments()) {
            attachmentsBox.add(createAttachment(a));
        }
        attachmentsBox.setHidden(e.getAttachments().isEmpty());
    }

    /// The component for one attachment: the picture for an image whose bytes
    /// are at hand, else a button naming the file. Tapping either tells
    /// [ChatView#addAttachmentListener(ActionListener)]. Override to render
    /// other kinds.
    ///
    /// #### Parameters
    ///
    /// - `a`: the attachment
    ///
    /// #### Returns
    ///
    /// the component
    protected com.codename1.ui.Component createAttachment(Attachment a) {
        Button b = new Button();
        b.addActionListener(new AttachmentTap(this, a));
        byte[] data = a.getData();
        Image img = null;
        if (a.isImage() && data != null) {
            try {
                img = EncodedImage.create(data);
            } catch (RuntimeException err) {
                img = null;
            }
        }
        if (img != null) {
            int max = Display.getInstance().getDisplayWidth() * 3 / 5;
            if (img.getWidth() > max) {
                img = img.scaledWidth(max);
            }
            b.setIcon(img);
            b.setUIID("ChatAttachmentImage");
        } else {
            b.setText(a.getName() == null ? "file" : a.getName());
            b.setUIID("ChatAttachment");
            FontImage.setMaterialIcon(b, FontImage.MATERIAL_ATTACH_FILE);
        }
        return b;
    }

    /// Hands a tapped attachment to the owning view.
    private static final class AttachmentTap implements ActionListener {
        private final ChatBubble bubble;
        private final Attachment attachment;

        AttachmentTap(ChatBubble bubble, Attachment attachment) {
            this.bubble = bubble;
            this.attachment = attachment;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            if (bubble.owner != null) {
                bubble.owner.attachmentTapped(bubble.message, attachment);
            }
        }
    }

    private void fillReactions(ChatEntry e) {
        reactionsRow.removeAll();
        for (Reaction r : e.getReactions()) {
            Label l = new Label(r.getCount() > 1 ? r.getEmoji() + " " + r.getCount() : r.getEmoji());
            l.setUIID(r.isMine() ? "ChatReactionMine" : "ChatReaction");
            reactionsRow.add(l);
        }
        reactionsRow.setHidden(e.getReactions().isEmpty());
    }

    /// The footer line under a non-AI entry: time, an edited mark, and for an
    /// outgoing entry its delivery state. Override to change the format.
    ///
    /// #### Parameters
    ///
    /// - `e`: the entry
    ///
    /// #### Returns
    ///
    /// the footer text
    protected String footerText(ChatEntry e) {
        StringBuilder sb = new StringBuilder();
        if (e.getTimestamp() > 0) {
            sb.append(new SimpleDateFormat("HH:mm").format(new Date(e.getTimestamp())));
        }
        if (e.isEdited()) {
            sb.append(sb.length() > 0 ? " " : "").append("edited");
        }
        if (e.getDirection() == Direction.OUTGOING) {
            sb.append(sb.length() > 0 ? " " : "").append(statusMark(e.getStatus()));
        }
        return sb.toString();
    }

    private static String statusMark(DeliveryStatus s) {
        switch (s) {
            case PENDING:
                return "\u23f1";
            case DELIVERED:
                return "\u2713\u2713";
            case READ:
                return "\u2713\u2713 read";
            case FAILED:
                return "!";
            default:
                return "\u2713";
        }
    }

    /// Shows a newer state of the same entry: its text, footer and reactions.
    ///
    /// #### Parameters
    ///
    /// - `entry`: the updated entry
    public void updateEntry(final ChatEntry entry) {
        Runnable r = new Runnable() {
            @Override
            public void run() {
                message = entry;
                conversation = entry.getText();
                body.setText(entry.getText());
                if (footer != null) {
                    footer.setText(footerText(entry));
                    fillReactions(entry);
                    fillAttachments(entry);
                    body.setHidden(entry.getText().length() == 0
                            && !entry.getAttachments().isEmpty());
                }
                revalidateLater();
            }
        };
        if (Display.getInstance().isEdt()) {
            r.run();
        } else {
            Display.getInstance().callSerially(r);
        }
    }

    /// Replace the bubble's body text and re-render. Safe to call
    /// from any thread; the actual mutation is marshalled to the
    /// EDT.
    public void setText(final String text) {
        if (Display.getInstance().isEdt()) {
            applyText(text);
            return;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                applyText(text);
            }
        });
    }

    private void applyText(String text) {
        // A full replace makes everything shown conversational again: whatever
        // annotation was on the bubble is gone from the body too.
        conversation = text == null ? "" : text; // NOPMD LateCallback - texts of one bubble arrive in the order sent
        applyText(text, true);
    }

    /// Sets the body text, and tells the owning view about it when the text is
    /// part of the conversation.
    ///
    /// `sync` travels with the work rather than living in a field: appendText
    /// hops to the EDT when called from another thread, and a field cleared by
    /// the caller as soon as it returns is already back to its old value by the
    /// time the queued update runs.
    ///
    /// #### Parameters
    ///
    /// - `text`: the new body text
    /// - `sync`: true to record it in the view's history
    private void applyText(String text, boolean sync) {
        body.setText(text == null ? "" : text);
        // Keep the view's history in step with what the bubble shows. A streamed
        // reply is otherwise only ever painted: the ChatMessage the view stored
        // when this bubble was created stays empty, and anything building a
        // request from getHistory() sends a blank assistant turn.
        if (sync && owner != null) {
            // The conversation, not the body: the body may also carry
            // annotations, and those are not something the model said.
            owner.bubbleTextChanged(this, conversation);
        }
        revalidateLater();
    }

    /// Appends text that is shown but is not part of the conversation -- a
    /// stream error, say. It reaches the bubble like `#appendText` and is
    /// deliberately kept out of the owning view's history, so a later turn does
    /// not replay a network failure back to the model as if the assistant had
    /// written it.
    ///
    /// #### Parameters
    ///
    /// - `note`: the annotation to show
    public void appendAnnotation(final String note) {
        append(note, false);
    }

    /// Append a token-sized delta to the bubble's body. Used by
    /// [ChatView#appendToLastMessage] during LLM streaming.
    public void appendText(final String delta) {
        append(delta, true);
    }

    private void append(final String delta, final boolean sync) {
        if (delta == null || delta.length() == 0) {
            return;
        }
        Runnable r = new Runnable() {
            @Override
            public void run() {
                // Track the conversation separately from what is rendered. An
                // annotation already on the bubble is part of the body, so
                // deriving the conversation from the body would fold it in on
                // the next delta -- and the note would reach history after all,
                // one append later than the case this guards.
                if (sync) {
                    conversation = conversation + delta;
                }
                applyText(body.getText() + delta, sync);
            }
        };
        if (Display.getInstance().isEdt()) {
            r.run();
            return;
        }
        Display.getInstance().callSerially(r);
    }

    public ChatMessage getMessage() {
        return message instanceof ChatMessageEntry ? ((ChatMessageEntry) message).getMessage() : null;
    }

    /// The entry this bubble shows.
    ///
    /// #### Returns
    ///
    /// the entry
    public ChatEntry getEntry() {
        return message;
    }

    /// Called by [ChatView] when it rebuilds this bubble's message after the
    /// text changed, so the accessor never answers a stale one.
    void setMessage(ChatEntry message) {
        this.message = message;
    }

    public String getBubbleText() {
        return body.getText();
    }

    /// Returns the inner `TextArea` for styling tweaks beyond the
    /// UIID hooks (e.g. setting a custom font).
    protected TextArea getBody() {
        return body;
    }

    private static String defaultUiidFor(Role role) {
        if (role == Role.USER) {
            return "ChatBubbleUser";
        }
        if (role == Role.ASSISTANT) {
            return "ChatBubbleAssistant";
        }
        if (role == Role.SYSTEM) {
            return "ChatBubbleSystem";
        }
        return "ChatBubble";
    }

    private static String defaultUiidFor(Direction d) {
        if (d == Direction.OUTGOING) {
            return "ChatBubbleUser";
        }
        if (d == Direction.INCOMING) {
            return "ChatBubbleAssistant";
        }
        return "ChatBubbleSystem";
    }

    /// Subclass hook for custom rendering of the body. Default
    /// behaviour is to keep the inner TextArea in sync with whatever
    /// text has been set; override to swap in a different child
    /// component.
    protected void renderBody() {
        // Default: nothing to do -- the wrapper already adds the
        // TextArea in the constructor.
    }

    // No initComponent() override needed -- the framework consults
    // UIManager for the bubble's UIID-driven styles during the
    // default attach lifecycle.
}
