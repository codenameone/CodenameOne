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
import com.codename1.ai.MessagePart;
import com.codename1.ai.Role;
import com.codename1.ai.TextPart;
import com.codename1.messaging.ChatEntry;
import com.codename1.messaging.Direction;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
public class ChatView extends Container {
    private final Container messages;
    private final ChatInput input;
    private final Label typing;
    private final List<ChatEntry> history = new ArrayList<ChatEntry>();
    private final List<ChatBubble> bubbles = new ArrayList<ChatBubble>();

    public ChatView() {
        super(new BorderLayout());
        setUIID("ChatView");
        messages = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        messages.setUIID("ChatViewMessages");
        messages.setScrollableY(true);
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
        return insert(message, -1);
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
    /// without scrolling. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `older`: the entries, oldest first
    public void prependMessages(final List<? extends ChatEntry> older) {
        for (int i = older.size() - 1; i >= 0; i--) {
            insert(older.get(i), 0);
        }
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
                    bubbles.get(i).updateEntry(entry);
                    found[0] = true;
                }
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
                    ChatBubble b = bubbles.remove(i);
                    history.remove(i);
                    b.getParent().remove();
                    messages.revalidateLater();
                    found[0] = true;
                }
            }
        });
        return found[0];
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
        Runnable r = new Runnable() {
            @Override
            public void run() {
                ChatBubble b = message instanceof ChatMessage
                        ? createBubble((ChatMessage) message) : createBubble(message);
                Container row = new Container(new FlowLayout(alignmentFor(message)));
                row.setUIID("ChatBubbleRow");
                row.add(b);
                b.owner = ChatView.this;
                if (index < 0) {
                    history.add(message);
                    bubbles.add(b);
                    messages.add(row);
                    messages.revalidateLater();
                    messages.scrollComponentToVisible(b);
                } else {
                    history.add(index, message);
                    bubbles.add(index, b);
                    messages.addComponent(index, row);
                    messages.revalidateLater();
                }
                out[0] = b;
            }
        };
        if (Display.getInstance().isEdt()) {
            r.run();
        } else {
            // Wait for the EDT to insert so we can return the bubble
            // synchronously to the caller.
            Display.getInstance().callSeriallyAndWait(r);
        }
        return out[0];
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
        if (bubbles.isEmpty()) {
            return;
        }
        bubbles.get(bubbles.size() - 1).appendText(delta);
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
        int i = bubbles.indexOf(bubble);
        if (i < 0 || i >= history.size()) {
            return;
        }
        if (!(history.get(i) instanceof ChatMessage)) {
            return;
        }
        ChatMessage existing = (ChatMessage) history.get(i);
        List<MessagePart> parts = existing.getParts();
        if (parts == null || parts.size() != 1 || !(parts.get(0) instanceof TextPart)) {
            return;
        }
        ChatMessage replacement = new ChatMessage(existing.getRole(),
                Arrays.<MessagePart>asList(new TextPart(text)),
                existing.getToolCalls(), existing.getName(),
                existing.getToolCallId());
        history.set(i, replacement);
        // The bubble hands the same message out through getMessage(), so it has
        // to move too -- otherwise the two answers to "what does this bubble
        // say" disagree the moment anything streams into it.
        bubble.setMessage(replacement);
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
            if (e instanceof ChatMessage) {
                out.add((ChatMessage) e);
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
        if (e instanceof ChatMessage) {
            return alignmentFor(((ChatMessage) e).getRole());
        }
        if (e.getDirection() == Direction.OUTGOING) {
            return com.codename1.ui.Component.RIGHT;
        }
        if (e.getDirection() == Direction.SYSTEM) {
            return com.codename1.ui.Component.CENTER;
        }
        return com.codename1.ui.Component.LEFT;
    }

    private static int alignmentFor(Role role) {
        if (role == Role.USER) {
            return com.codename1.ui.Component.RIGHT;
        }
        if (role == Role.SYSTEM) {
            return com.codename1.ui.Component.CENTER;
        }
        return com.codename1.ui.Component.LEFT;
    }
}
