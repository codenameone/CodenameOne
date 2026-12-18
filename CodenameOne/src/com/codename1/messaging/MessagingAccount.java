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
package com.codename1.messaging;

import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import com.codename1.util.EasyThread;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// One signed-in account on a messaging service: a mailbox, a Matrix or XMPP
/// login, an IRC network, a Slack workspace, an AI model.
///
/// Every service is driven through the same calls, so a mail client, a chat
/// client and a "universal inbox" are written once against this class. What a
/// service cannot do is reported by [#getCapabilities()]; calling it anyway
/// fails the returned resource with an `UnsupportedOperationException`.
///
/// Every operation returns at once with an `AsyncResource` and runs on the
/// account's own worker thread, so it is safe to call from the EDT. Events
/// ([#addListener(MessagingListener)]) are delivered on the EDT.
///
/// #### Writing an account
///
/// Subclass it and implement the `do...` methods as plain blocking code; they
/// run on the worker thread. Report what arrives on its own with
/// [#fireMessageReceived(Conversation, ConversationMessage)] and the other
/// `fire` methods, from any thread.
public abstract class MessagingAccount {
    private final String name;
    private final Set<Capability> capabilities;
    private final List<MessagingListener> listeners = new ArrayList<MessagingListener>();
    private EasyThread worker;
    private MessagingEvent.State state = MessagingEvent.State.DISCONNECTED;
    private Participant self;

    /// A blocking operation run on the worker thread.
    ///
    /// #### Parameters
    ///
    /// - `<T>`: what it produces
    protected interface Task<T> {
        /// Does the work.
        ///
        /// #### Returns
        ///
        /// the result
        ///
        /// #### Throws
        ///
        /// - `Exception`: to fail the resource
        T run() throws Exception;
    }

    /// Creates an account.
    ///
    /// #### Parameters
    ///
    /// - `name`: a name for the account, shown to the user ("Work mail")
    ///
    /// - `capabilities`: what the service can do beyond list, read and send
    protected MessagingAccount(String name, Capability... capabilities) {
        this.name = name;
        Set<Capability> caps = new HashSet<Capability>();
        Collections.addAll(caps, capabilities);
        this.capabilities = Collections.unmodifiableSet(caps);
    }

    /// The account's name.
    ///
    /// #### Returns
    ///
    /// the name
    public String getName() {
        return name;
    }

    /// What the service can do beyond listing, reading and sending.
    ///
    /// #### Returns
    ///
    /// the capabilities
    public Set<Capability> getCapabilities() {
        return capabilities;
    }

    /// Shorthand for `getCapabilities().contains(c)`.
    ///
    /// #### Parameters
    ///
    /// - `c`: the capability
    ///
    /// #### Returns
    ///
    /// true if the service has it
    public boolean supports(Capability c) {
        return capabilities.contains(c);
    }

    /// The signed-in user, once connected.
    ///
    /// #### Returns
    ///
    /// the user, or null before [#connect()] completes
    public Participant getSelf() {
        return self;
    }

    /// Records the signed-in user. Call it from [#doConnect()].
    ///
    /// #### Parameters
    ///
    /// - `self`: the user
    protected void setSelf(Participant self) {
        if (self != null) {
            self.setSelf(true);
        }
        this.self = self;
    }

    /// The connection state.
    ///
    /// #### Returns
    ///
    /// the state
    public MessagingEvent.State getState() {
        return state;
    }

    /// Adds a listener for what the account reports.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addListener(MessagingListener l) {
        synchronized (listeners) {
            listeners.add(l);
        }
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeListener(MessagingListener l) {
        synchronized (listeners) {
            listeners.remove(l);
        }
    }

    // ---------------------------------------------------------------- public API

    /// Connects and signs in, then starts receiving if the service pushes.
    ///
    /// #### Returns
    ///
    /// completes when connected
    public final AsyncResource<Boolean> connect() {
        setState(MessagingEvent.State.CONNECTING, null);
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() throws Exception {
                try {
                    doConnect();
                } catch (Exception err) {
                    setState(MessagingEvent.State.FAILED, err);
                    throw err;
                }
                setState(MessagingEvent.State.CONNECTED, null);
                return Boolean.TRUE;
            }
        });
    }

    /// Disconnects. The account can connect again later.
    ///
    /// #### Returns
    ///
    /// completes when disconnected
    public final AsyncResource<Boolean> disconnect() {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() throws Exception {
                try {
                    doDisconnect();
                } finally {
                    setState(MessagingEvent.State.DISCONNECTED, null);
                }
                return Boolean.TRUE;
            }
        });
    }

    /// Lists the folders, for services with [Capability#FOLDERS].
    ///
    /// #### Returns
    ///
    /// the folders
    public final AsyncResource<List<Folder>> listFolders() {
        return run(Capability.FOLDERS, new Task<List<Folder>>() {
            @Override
            public List<Folder> run() throws Exception {
                return doListFolders();
            }
        });
    }

    /// Lists conversations, newest activity first.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the folder to list, or null for the service's default (the
    /// inbox, or every joined room)
    ///
    /// #### Returns
    ///
    /// the conversations
    public final AsyncResource<List<Conversation>> listConversations(final Folder folder) {
        return run(new Task<List<Conversation>>() {
            @Override
            public List<Conversation> run() throws Exception {
                return doListConversations(folder);
            }
        });
    }

    /// Loads a page of a conversation's history, oldest first.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation
    ///
    /// - `olderCursor`: null for the newest page, else [MessagePage#getOlderCursor()]
    /// of the page after the one wanted
    ///
    /// - `limit`: the most messages to return
    ///
    /// #### Returns
    ///
    /// the page
    public final AsyncResource<MessagePage> loadMessages(final Conversation conversation,
            final String olderCursor, final int limit) {
        return run(new Task<MessagePage>() {
            @Override
            public MessagePage run() throws Exception {
                return doLoadMessages(conversation, olderCursor, limit);
            }
        });
    }

    /// Sends a message.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: where to send it; for mail, null to start a new thread
    /// with the draft's recipients
    ///
    /// - `draft`: what to send
    ///
    /// #### Returns
    ///
    /// the sent message, as the service recorded it
    public final AsyncResource<ConversationMessage> send(final Conversation conversation,
            final Draft draft) {
        if (!draft.getAttachments().isEmpty() && !supports(Capability.ATTACHMENTS)) {
            return unsupported(Capability.ATTACHMENTS);
        }
        return run(new Task<ConversationMessage>() {
            @Override
            public ConversationMessage run() throws Exception {
                return doSend(conversation, draft);
            }
        });
    }

    /// Marks a conversation read up to and including `upTo`.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation
    ///
    /// - `upTo`: the newest message read, or null for all of them
    ///
    /// #### Returns
    ///
    /// completes when the service has recorded it
    public final AsyncResource<Boolean> markRead(final Conversation conversation,
            final ConversationMessage upTo) {
        return run(new Task<Boolean>() {
            @Override
            public Boolean run() throws Exception {
                doMarkRead(conversation, upTo);
                conversation.setUnreadCount(0);
                return Boolean.TRUE;
            }
        });
    }

    /// Adds or removes the user's reaction.
    ///
    /// #### Parameters
    ///
    /// - `message`: the message
    ///
    /// - `emoji`: the emoji
    ///
    /// - `add`: true to add, false to remove
    ///
    /// #### Returns
    ///
    /// completes when the service has recorded it
    public final AsyncResource<Boolean> react(final ConversationMessage message,
            final String emoji, final boolean add) {
        return run(Capability.REACTIONS, new Task<Boolean>() {
            @Override
            public Boolean run() throws Exception {
                doReact(message, emoji, add);
                return Boolean.TRUE;
            }
        });
    }

    /// Changes the text of a message the user sent.
    ///
    /// #### Parameters
    ///
    /// - `message`: the message
    ///
    /// - `newText`: the replacement text
    ///
    /// #### Returns
    ///
    /// completes when the service has recorded it
    public final AsyncResource<Boolean> edit(final ConversationMessage message,
            final String newText) {
        return run(Capability.EDIT, new Task<Boolean>() {
            @Override
            public Boolean run() throws Exception {
                doEdit(message, newText);
                message.setText(newText);
                message.setEdited(true);
                return Boolean.TRUE;
            }
        });
    }

    /// Removes a message: unsends a chat message, or deletes a mail.
    ///
    /// #### Parameters
    ///
    /// - `message`: the message
    ///
    /// #### Returns
    ///
    /// completes when the service has removed it
    public final AsyncResource<Boolean> delete(final ConversationMessage message) {
        return run(Capability.DELETE, new Task<Boolean>() {
            @Override
            public Boolean run() throws Exception {
                doDelete(message);
                return Boolean.TRUE;
            }
        });
    }

    /// Tells the others whether the user is typing. Services without
    /// [Capability#TYPING] ignore it.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation
    ///
    /// - `typing`: true while typing
    public final void setTyping(final Conversation conversation, final boolean typing) {
        if (!supports(Capability.TYPING)) {
            return;
        }
        run(new Task<Boolean>() {
            @Override
            public Boolean run() throws Exception {
                doSetTyping(conversation, typing);
                return Boolean.TRUE;
            }
        });
    }

    /// Fetches an attachment's bytes from the service.
    ///
    /// #### Parameters
    ///
    /// - `attachment`: the attachment
    ///
    /// #### Returns
    ///
    /// the content
    public final AsyncResource<byte[]> downloadAttachment(final Attachment attachment) {
        if (attachment.getData() != null) {
            AsyncResource<byte[]> out = new AsyncResource<byte[]>();
            out.complete(attachment.getData());
            return out;
        }
        return run(new Task<byte[]>() {
            @Override
            public byte[] run() throws Exception {
                return doDownloadAttachment(attachment);
            }
        });
    }

    // ------------------------------------------------------- for implementations

    /// Connects and signs in. Runs on the worker thread.
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected abstract void doConnect() throws Exception;

    /// Disconnects. Runs on the worker thread.
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected abstract void doDisconnect() throws Exception;

    /// Lists conversations. Runs on the worker thread.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the folder, or null for the default
    ///
    /// #### Returns
    ///
    /// the conversations
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected abstract List<Conversation> doListConversations(Folder folder) throws Exception;

    /// Loads history. Runs on the worker thread.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation
    ///
    /// - `olderCursor`: null for the newest page
    ///
    /// - `limit`: the most messages to return
    ///
    /// #### Returns
    ///
    /// the page
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected abstract MessagePage doLoadMessages(Conversation conversation, String olderCursor,
            int limit) throws Exception;

    /// Sends. Runs on the worker thread.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation, or null for a new mail thread
    ///
    /// - `draft`: what to send
    ///
    /// #### Returns
    ///
    /// the sent message
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the service cannot be reached or the account is
    ///   not connected, so [MessageStore#flush(MessagingAccount)] keeps the
    ///   message queued and retries it
    ///
    /// - `Exception`: any other failure, which the queue treats as permanent
    ///   and marks the message failed
    protected abstract ConversationMessage doSend(Conversation conversation, Draft draft)
            throws Exception;

    /// Lists folders. Override for [Capability#FOLDERS].
    ///
    /// #### Returns
    ///
    /// the folders
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected List<Folder> doListFolders() throws Exception {
        throw new UnsupportedOperationException("folders");
    }

    /// Records a read marker. The default does nothing, for services that
    /// track nothing.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation
    ///
    /// - `upTo`: the newest message read, or null
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected void doMarkRead(Conversation conversation, ConversationMessage upTo)
            throws Exception {
    }

    /// Adds or removes a reaction. Override for [Capability#REACTIONS].
    ///
    /// #### Parameters
    ///
    /// - `message`: the message
    ///
    /// - `emoji`: the emoji
    ///
    /// - `add`: true to add
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected void doReact(ConversationMessage message, String emoji, boolean add)
            throws Exception {
        throw new UnsupportedOperationException("reactions");
    }

    /// Whether the user may still edit or delete this message of theirs; an
    /// account whose service limits that (a time window, a deleted message)
    /// overrides it so the menu doesn't offer what the service will refuse.
    ///
    /// #### Parameters
    ///
    /// - `message`: an outgoing message
    ///
    /// #### Returns
    ///
    /// true by default
    public boolean canChange(ConversationMessage message) {
        return true;
    }

    /// Edits a message. Override for [Capability#EDIT].
    ///
    /// #### Parameters
    ///
    /// - `message`: the message
    ///
    /// - `newText`: the replacement
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected void doEdit(ConversationMessage message, String newText) throws Exception {
        throw new UnsupportedOperationException("edit");
    }

    /// Deletes a message. Override for [Capability#DELETE].
    ///
    /// #### Parameters
    ///
    /// - `message`: the message
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected void doDelete(ConversationMessage message) throws Exception {
        throw new UnsupportedOperationException("delete");
    }

    /// Sends a typing notice. Override for [Capability#TYPING].
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation
    ///
    /// - `typing`: true while typing
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected void doSetTyping(Conversation conversation, boolean typing) throws Exception {
    }

    /// Downloads an attachment that is not held in memory.
    ///
    /// #### Parameters
    ///
    /// - `attachment`: the attachment
    ///
    /// #### Returns
    ///
    /// the bytes
    ///
    /// #### Throws
    ///
    /// - `Exception`: if it fails
    protected byte[] doDownloadAttachment(Attachment attachment) throws Exception {
        throw new UnsupportedOperationException("download");
    }

    /// Runs `task` on the account's worker thread. Implementations use it for
    /// their own extra operations.
    ///
    /// #### Parameters
    ///
    /// - `task`: the blocking work
    ///
    /// #### Returns
    ///
    /// completes with the task's result, or fails with what it threw
    protected final <T> AsyncResource<T> run(final Task<T> task) {
        final AsyncResource<T> out = new AsyncResource<T>();
        worker().run(new TaskRunner<T>(task, out));
        return out;
    }

    private <T> AsyncResource<T> run(Capability needed, Task<T> task) {
        if (!supports(needed)) {
            return unsupported(needed);
        }
        return run(task);
    }

    private static <T> AsyncResource<T> unsupported(Capability c) {
        AsyncResource<T> out = new AsyncResource<T>();
        out.error(new UnsupportedOperationException("This account does not support " + c));
        return out;
    }

    /// Whether the caller is running on this account's worker thread, where
    /// every `do` method runs.
    ///
    /// #### Returns
    ///
    /// true on the worker thread
    public final synchronized boolean isWorkerThread() {
        return worker != null && worker.isThisIt();
    }

    private synchronized EasyThread worker() {
        if (worker == null || worker.isFinished()) {
            worker = EasyThread.start("Messaging " + name);
        }
        return worker;
    }

    // ------------------------------------------------------------------- events

    private void setState(MessagingEvent.State s, Throwable error) {
        state = s;
        fire(new MessagingEvent(MessagingEvent.Type.CONNECTION, this, null, null, null, false,
                s, error));
    }

    /// Reports a new message. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: where it arrived
    ///
    /// - `message`: the message
    protected void fireMessageReceived(Conversation conversation, ConversationMessage message) {
        conversation.setLastMessage(message);
        fire(new MessagingEvent(MessagingEvent.Type.MESSAGE_RECEIVED, this, conversation,
                message, message.getSender(), false, null, null));
    }

    /// Reports a changed message. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation, or null
    ///
    /// - `message`: the message, already updated
    protected void fireMessageUpdated(Conversation conversation, ConversationMessage message) {
        fire(new MessagingEvent(MessagingEvent.Type.MESSAGE_UPDATED, this, conversation,
                message, null, false, null, null));
    }

    /// Reports a removed message. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation, or null
    ///
    /// - `message`: the message
    protected void fireMessageDeleted(Conversation conversation, ConversationMessage message) {
        fire(new MessagingEvent(MessagingEvent.Type.MESSAGE_DELETED, this, conversation,
                message, null, false, null, null));
    }

    /// Reports a new or changed conversation. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation
    protected void fireConversationUpdated(Conversation conversation) {
        fire(new MessagingEvent(MessagingEvent.Type.CONVERSATION_UPDATED, this, conversation,
                null, null, false, null, null));
    }

    /// Reports a typing notice. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `conversation`: the conversation
    ///
    /// - `who`: who is typing
    ///
    /// - `typing`: true while typing
    protected void fireTyping(Conversation conversation, Participant who, boolean typing) {
        fire(new MessagingEvent(MessagingEvent.Type.TYPING, this, conversation, null, who,
                typing, null, null));
    }

    /// Reports a presence change; set it on the participant first. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `who`: the participant
    protected void firePresence(Participant who) {
        fire(new MessagingEvent(MessagingEvent.Type.PRESENCE, this, null, null, who, false,
                null, null));
    }

    /// Reports that a live connection dropped. Safe from any thread.
    ///
    /// #### Parameters
    ///
    /// - `error`: why, or null for an orderly close
    protected void fireDisconnected(Throwable error) {
        setState(error == null ? MessagingEvent.State.DISCONNECTED : MessagingEvent.State.FAILED,
                error);
    }

    private void fire(final MessagingEvent e) {
        final MessagingListener[] ls;
        synchronized (listeners) {
            if (listeners.isEmpty()) {
                return;
            }
            ls = listeners.toArray(new MessagingListener[listeners.size()]);
        }
        Runnable r = new Dispatch(ls, e);
        if (CN.isEdt()) {
            r.run();
        } else {
            CN.callSerially(r);
        }
    }

    private static final class TaskRunner<T> implements Runnable {
        private final Task<T> task;
        private final AsyncResource<T> out;

        TaskRunner(Task<T> task, AsyncResource<T> out) {
            this.task = task;
            this.out = out;
        }

        @Override
        public void run() {
            try {
                out.complete(task.run());
            } catch (Throwable t) {
                out.error(t);
            }
        }
    }

    private static final class Dispatch implements Runnable {
        private final MessagingListener[] listeners;
        private final MessagingEvent event;

        Dispatch(MessagingListener[] listeners, MessagingEvent event) {
            this.listeners = listeners;
            this.event = event;
        }

        @Override
        public void run() {
            for (MessagingListener l : listeners) {
                l.messagingEvent(event);
            }
        }
    }
}
