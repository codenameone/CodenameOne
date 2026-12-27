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

import com.codename1.messaging.Capability;
import com.codename1.messaging.ChatEntry;
import com.codename1.messaging.Conversation;
import com.codename1.messaging.ConversationMessage;
import com.codename1.messaging.DeliveryStatus;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Draft;
import com.codename1.messaging.MessagePage;
import com.codename1.messaging.MessagingAccount;
import com.codename1.messaging.MessagingEvent;
import com.codename1.messaging.MessagingListener;
import com.codename1.ui.Command;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Wires a [ChatView] to one conversation of a
/// `com.codename1.messaging.MessagingAccount`: it loads the newest history,
/// shows messages as they arrive and change, sends what the user types, and
/// shows the typing indicator. It works the same for every account -- mail,
/// chat services, or an `com.codename1.ai.LlmAccount`.
///
/// A bubble's menu offers what the account can do: Copy always, a few
/// reactions when it supports [Capability#REACTIONS], and Delete on the
/// user's own messages when it supports [Capability#DELETE].
///
/// ```java
/// void showConversation(ChatView chatView, MessagingAccount account,
///         Conversation conversation) {
///     MessagingBinding b = MessagingBinding.bind(chatView, account, conversation);
///     // later, when leaving the screen
///     b.unbind();
/// }
/// ```
public final class MessagingBinding {
    /// Quick reactions: thumbs up, heart, face with tears of joy.
    private static final String[] REACTIONS = {"\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02"};

    private final ChatView view;
    private final MessagingAccount account;
    private final Conversation conversation;
    private final MessagingListener listener;
    private String olderCursor;
    private boolean bound = true;
    private boolean loading;
    private boolean firstPageLoaded;
    private int sendCount;
    private ActionListener older;

    private MessagingBinding(ChatView view, MessagingAccount account, Conversation conversation) {
        this.view = view;
        this.account = account;
        this.conversation = conversation;
        this.listener = new MessagingListener() {
            @Override
            public void messagingEvent(MessagingEvent e) {
                onEvent(e);
            }
        };
    }

    /// Binds `view` to `conversation`. The account should be connected.
    ///
    /// #### Parameters
    ///
    /// - `view`: the chat view
    ///
    /// - `account`: the account
    ///
    /// - `conversation`: the conversation to show
    ///
    /// #### Returns
    ///
    /// the binding, to [#unbind()] later
    public static MessagingBinding bind(ChatView view, MessagingAccount account,
            Conversation conversation) {
        return bind(view, account, conversation, 30);
    }

    /// Binds `view` to `conversation`, loading `pageSize` messages of history
    /// first. The account should be connected.
    ///
    /// #### Parameters
    ///
    /// - `view`: the chat view
    ///
    /// - `account`: the account
    ///
    /// - `conversation`: the conversation to show
    ///
    /// - `pageSize`: how many messages of history to load first
    ///
    /// #### Returns
    ///
    /// the binding, to [#unbind()] later
    public static MessagingBinding bind(ChatView view, MessagingAccount account,
            Conversation conversation, final int pageSize) {
        final MessagingBinding b = new MessagingBinding(view, account, conversation);
        account.addListener(b.listener);
        view.setOnSend(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                b.sendInput();
            }
        });
        view.setMessageCommands(new ChatView.MessageCommands() {
            @Override
            public Command[] commandsFor(ChatEntry entry) {
                return b.commandsFor(entry);
            }
        });
        // Scrolling to the top of the view pages back through history.
        b.older = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                b.loadOlder(pageSize);
            }
        };
        view.addLoadOlderListener(b.older);
        b.loadOlder(pageSize);
        return b;
    }

    /// Loads the page of history before what is shown and puts it above.
    ///
    /// #### Parameters
    ///
    /// - `limit`: the most messages to load
    public void loadOlder(int limit) {
        // One page at a time: a second request would ask for the same cursor
        // and prepend the same page twice.
        if (loading || !bound) {
            return;
        }
        final boolean first = !firstPageLoaded;
        if (!first && olderCursor == null) {
            view.setHasMoreHistory(false);
            return;
        }
        loading = true;
        AsyncResource<MessagePage> r = account.loadMessages(conversation, olderCursor, limit);
        r.except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                loading = false;
                if (bound) {
                    // Let the next scroll to the top try again.
                    view.setHasMoreHistory(true);
                }
            }
        });
        r.ready(new SuccessCallback<MessagePage>() {
            @Override
            public void onSucess(MessagePage page) {
                loading = false;
                if (!bound) {
                    return;
                }
                firstPageLoaded = true;
                olderCursor = page.getOlderCursor();
                view.prependMessages(notShown(page.getMessages()));
                view.setHasMoreHistory(olderCursor != null);
                if (first && !page.getMessages().isEmpty()) {
                    account.markRead(conversation, null);
                }
            }
        });
    }

    /// A message that arrives while its page is being loaded is in both, and the
    /// listener has shown it already. What is shown stays: an edit may have reached it
    /// after the page was read. Unless it is only the announcement of a message, as mail
    /// sends one with no body: then the page has the message itself.
    private List<ConversationMessage> notShown(List<ConversationMessage> page) {
        Map<String, ChatEntry> shown = new HashMap<String, ChatEntry>();
        for (ChatEntry e : view.getEntries()) {
            if (e.getId() != null) {
                shown.put(e.getId(), e);
            }
        }
        List<ConversationMessage> out = new ArrayList<ConversationMessage>(page.size());
        for (ConversationMessage m : page) {
            ChatEntry e = shown.get(m.getId());
            if (e == null && m.getClientId() != null && shown.containsKey(m.getClientId())) {
                // Sent from here, and in the page before the service confirmed it.
                view.replaceMessage(m.getClientId(), m);
            } else if (e == null) {
                out.add(m);
            } else if (!hasContent(e) && hasContent(m)) {
                view.replaceMessage(m.getId(), m);
            }
        }
        return out;
    }

    private static boolean hasContent(ChatEntry e) {
        return e.getText() != null && e.getText().length() > 0 || !e.getAttachments().isEmpty()
                || e instanceof ConversationMessage && ((ConversationMessage) e).getHtml() != null;
    }

    /// Whether `m` only announces a message that is shown whole, because the page that has
    /// it was loaded first.
    private boolean isShownWhole(ConversationMessage m) {
        if (!hasContent(m)) {
            for (ChatEntry e : view.getEntries()) {
                if (m.getId() != null && m.getId().equals(e.getId())) {
                    return hasContent(e);
                }
            }
        }
        return false;
    }

    /// True if older history can be loaded.
    ///
    /// #### Returns
    ///
    /// whether [#loadOlder(int)] has more to fetch
    public boolean hasOlder() {
        return olderCursor != null;
    }

    /// Stops following the conversation and releases the view's send action.
    public void unbind() {
        bound = false;
        account.removeListener(listener);
        view.setOnSend(null);
        view.setMessageCommands(null);
        if (older != null) {
            view.removeLoadOlderListener(older);
        }
    }

    private static final class CopyText implements ActionListener {
        private final String text;

        CopyText(String text) {
            this.text = text;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            Display.getInstance().copyToClipboard(text);
        }
    }

    Command[] commandsFor(final ChatEntry entry) {
        List<Command> out = new ArrayList<Command>();
        final String text = entry.getText();
        if (text != null && text.length() > 0) {
            out.add(Command.createMaterial("Copy", FontImage.MATERIAL_CONTENT_COPY, new CopyText(text)));
        }
        // A message not yet on the service has nothing to react to or delete.
        if (!(entry instanceof ConversationMessage) || !bound
                || entry.getStatus() == DeliveryStatus.PENDING
                || entry.getStatus() == DeliveryStatus.FAILED) {
            return out.toArray(new Command[out.size()]);
        }
        final ConversationMessage m = (ConversationMessage) entry;
        if (account.supports(Capability.REACTIONS)) {
            for (final String emoji : REACTIONS) {
                out.add(Command.create(emoji, null, new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        account.react(m, emoji, true);
                    }
                }));
            }
        }
        if (account.supports(Capability.EDIT) && m.getDirection() == Direction.OUTGOING
                && account.canChange(m) && text != null && text.length() > 0 && m.getAttachments().isEmpty()) {
            out.add(Command.createMaterial("Edit", FontImage.MATERIAL_EDIT, new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    com.codename1.ui.TextArea field = new com.codename1.ui.TextArea(text, 3, 30);
                    Command save = new Command("Save");
                    Command picked = com.codename1.ui.Dialog.show("Edit message", field,
                            new Command[] {new Command("Cancel"), save});
                    String t = field.getText();
                    if (picked == save && t != null //NOPMD CompareObjectsWithEquals - identity of the pressed command
                            && t.trim().length() > 0 && !t.equals(text)) {
                        account.edit(m, t).ready(new SuccessCallback<Boolean>() {
                            @Override
                            public void onSucess(Boolean ok) {
                                if (bound) {
                                    view.updateMessage(m);
                                }
                            }
                        });
                    }
                }
            }));
        }
        if (account.supports(Capability.DELETE) && m.getDirection() == Direction.OUTGOING
                && account.canChange(m)) {
            out.add(Command.createMaterial("Delete", FontImage.MATERIAL_DELETE,
                    new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent evt) {
                            account.delete(m);
                        }
                    }));
        }
        return out.toArray(new Command[out.size()]);
    }

    private void sendInput() {
        String text = view.getInput().getText();
        if (text == null || text.length() == 0) {
            return;
        }
        view.getInput().clear();
        account.setTyping(conversation, false);
        // The text shows at once as pending, so nothing typed vanishes: it
        // becomes the sent message, or is marked failed where it stands.
        String clientId = "local-" + (++sendCount) + "-" + System.currentTimeMillis();
        final ConversationMessage pending = new ConversationMessage(clientId,
                conversation.getId(), account.getSelf(), Direction.OUTGOING, text);
        pending.setClientId(clientId);
        pending.setTimestamp(System.currentTimeMillis());
        pending.setStatus(DeliveryStatus.PENDING);
        view.addMessage(pending);
        AsyncResource<ConversationMessage> r = account.send(conversation, new Draft(text).setClientId(clientId));
        r.except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                if (bound) {
                    pending.setStatus(DeliveryStatus.FAILED);
                    view.updateMessage(pending);
                }
            }
        });
        r.ready(new SuccessCallback<ConversationMessage>() {
            @Override
            public void onSucess(ConversationMessage sent) {
                if (!bound || sent == null) {
                    return;
                }
                // The service's echo may already have added it.
                if (view.updateMessage(sent)) {
                    view.removeMessage(pending.getId());
                } else if (!view.replaceMessage(pending.getId(), sent)) {
                    view.addMessage(sent);
                }
            }
        });
    }

    private void onEvent(MessagingEvent e) {
        // A dispatch already queued when unbind ran must not reach the view,
        // which may be bound to another conversation by now.
        if (!bound) {
            return;
        }
        Conversation c = e.getConversation();
        ConversationMessage m = e.getMessage();
        boolean ours = c != null ? c.getId().equals(conversation.getId())
                : m != null && conversation.getId().equals(m.getConversationId());
        if (!ours) {
            return;
        }
        switch (e.getType()) {
            case MESSAGE_RECEIVED:
                if (isShownWhole(m)) {
                    break;
                }
                // An echo of what this binding sent replaces its pending bubble, unless the
                // history already brought the message.
                if (view.updateMessage(m)) {
                    if (m.getClientId() != null && !m.getClientId().equals(m.getId())) {
                        view.removeMessage(m.getClientId());
                    }
                } else if (m.getClientId() == null || !view.replaceMessage(m.getClientId(), m)) {
                    view.addMessage(m);
                }
                break;
            case MESSAGE_UPDATED:
                view.updateMessage(m);
                break;
            case MESSAGE_DELETED:
                view.removeMessage(m.getId());
                break;
            case TYPING:
                view.setTypingIndicatorVisible(e.isTyping());
                break;
            default:
                break;
        }
    }
}
