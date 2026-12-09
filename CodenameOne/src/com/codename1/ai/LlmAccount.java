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
package com.codename1.ai;

import com.codename1.messaging.Capability;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationKind;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Draft;
import com.codename1.messaging.Folder;
import com.codename1.messaging.MessagePage;
import com.codename1.messaging.MessagingAccount;
import com.codename1.messaging.Participant;
import com.codename1.util.AsyncResource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// An AI model as a `com.codename1.messaging.MessagingAccount`, so a chat with
/// a model is one more conversation next to mail and chat accounts.
///
/// The account holds a single conversation. Sending a draft streams the
/// model's reply: it arrives as a `MESSAGE_RECEIVED` event and then grows
/// through `MESSAGE_UPDATED` events as text streams in. Images attached to
/// the draft go to the model as image parts.
///
/// For a single `com.codename1.components.ChatView` wired to a model,
/// [LlmChatBinding] is simpler; use this class when the AI conversation lives
/// in a list with other accounts.
public class LlmAccount extends MessagingAccount {
    private final LlmClient client;
    private final ChatRequest baseRequest;
    private final Conversation conversation;
    private final Participant model;
    private final List<ChatMessage> history = new ArrayList<ChatMessage>();
    private final List<ConversationMessage> transcript = new ArrayList<ConversationMessage>();
    private int nextId;

    /// Creates the account.
    ///
    /// #### Parameters
    ///
    /// - `name`: the conversation title ("Assistant")
    ///
    /// - `client`: the model client
    ///
    /// - `baseRequest`: model, system prompt and settings for each request;
    /// its messages are sent before the conversation
    public LlmAccount(String name, LlmClient client, ChatRequest baseRequest) {
        super(name, Capability.HISTORY, Capability.ATTACHMENTS);
        this.client = client;
        this.baseRequest = baseRequest;
        this.conversation = new Conversation("llm", ConversationKind.AI, name);
        this.model = new Participant("assistant", name);
        conversation.addParticipant(model);
    }

    /// The one conversation this account holds.
    ///
    /// #### Returns
    ///
    /// the conversation
    public Conversation getConversation() {
        return conversation;
    }

    @Override
    protected void doConnect() {
        Participant me = new Participant("user", "You");
        setSelf(me);
        conversation.addParticipant(me);
    }

    @Override
    protected void doDisconnect() {
    }

    @Override
    protected List<Conversation> doListConversations(Folder folder) {
        return Collections.singletonList(conversation);
    }

    @Override
    protected synchronized MessagePage doLoadMessages(Conversation c, String olderCursor, int limit) {
        int end = olderCursor == null ? transcript.size() : Integer.parseInt(olderCursor);
        int start = Math.max(0, end - Math.max(1, limit));
        return new MessagePage(new ArrayList<ConversationMessage>(transcript.subList(start, end)),
                start > 0 ? String.valueOf(start) : null);
    }

    @Override
    protected ConversationMessage doSend(Conversation c, Draft draft) throws Exception {
        List<MessagePart> parts = new ArrayList<MessagePart>();
        if (draft.getText().length() > 0) {
            parts.add(new TextPart(draft.getText()));
        }
        for (com.codename1.messaging.Attachment a : draft.getAttachments()) {
            if (a.isImage() && a.getData() != null) {
                parts.add(new ImagePart(a.getData(), a.getMimeType()));
            }
        }
        final ConversationMessage sent;
        final ConversationMessage reply;
        List<ChatMessage> request;
        synchronized (this) {
            history.add(new ChatMessage(Role.USER, parts));
            sent = record(getSelf(), Direction.OUTGOING, draft.getText());
            reply = record(model, Direction.INCOMING, "");
            reply.setStatus(DeliveryStatus.PENDING);
            request = LlmChatBinding.mergeOutgoing(new ArrayList<ChatMessage>(history), baseRequest);
        }
        // The question first: a view adds entries in the order they arrive, and
        // send() itself resolves only after the whole reply has streamed.
        fireMessageReceived(conversation, sent);
        fireMessageReceived(conversation, snapshot(reply));
        final ChatMessage userTurn;
        synchronized (this) {
            userTurn = history.get(history.size() - 1);
        }
        final boolean[] failed = new boolean[1];
        final StringBuilder text = new StringBuilder();
        ChatRequest req = (baseRequest == null ? ChatRequest.builder() : baseRequest.toBuilder())
                .messages(request).build();
        // Read as Object inside the try, cast after it: on iOS a failed cast
        // never throws, so a handler around one would not run.
        StreamingListener listener = new StreamingListener() {
            @Override
            public void onContentDelta(String textDelta) {
                synchronized (text) {
                    text.append(textDelta);
                    reply.setText(text.toString());
                }
                // A copy per event: the view reads it on the EDT while this
                // thread keeps writing the reply.
                fireMessageUpdated(conversation, snapshot(reply));
            }

            @Override
            public void onToolCallDelta(int index, String id, String name, String argumentsFragment) {
            }

            @Override
            public void onUsage(Usage usage) {
            }

            @Override
            public void onError(Throwable t) {
                synchronized (failed) {
                    failed[0] = true;
                }
            }
        };
        Object result;
        try {
            AsyncResource<?> stream = client.chatStream(req, listener);
            result = stream.get();
        } catch (RuntimeException e) {
            result = null;
            synchronized (failed) {
                failed[0] = true;
            }
        }
        ChatResponse response = result instanceof ChatResponse ? (ChatResponse) result : null;
        boolean err;
        synchronized (failed) {
            err = failed[0];
        }
        synchronized (this) {
            if (err) {
                // No answer to pair the question with: drop it from what the
                // next request sends, so the model never sees a dangling turn.
                history.remove(userTurn);
                reply.setStatus(DeliveryStatus.FAILED);
            } else {
                if (response != null) {
                    reply.setText(response.getText());
                }
                history.add(ChatMessage.assistant(reply.getText()));
                reply.setStatus(DeliveryStatus.SENT);
            }
        }
        fireMessageUpdated(conversation, snapshot(reply));
        return sent;
    }

    private static ConversationMessage snapshot(ConversationMessage m) {
        ConversationMessage c = new ConversationMessage(m.getId(), m.getConversationId(),
                m.getSender(), m.getDirection(), m.getText());
        c.setTimestamp(m.getTimestamp());
        c.setStatus(m.getStatus());
        return c;
    }

    private ConversationMessage record(Participant who, Direction d, String text) {
        ConversationMessage m = new ConversationMessage("m" + (nextId++), conversation.getId(),
                who, d, text);
        m.setTimestamp(System.currentTimeMillis());
        transcript.add(m);
        return m;
    }
}
