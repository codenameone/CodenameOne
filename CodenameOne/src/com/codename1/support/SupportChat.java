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

import com.codename1.components.ChatView;
import com.codename1.components.MessagingBinding;
import com.codename1.components.ToastBar;
import com.codename1.messaging.Message;
import com.codename1.messaging.MessagingEvent;
import com.codename1.messaging.MessagingListener;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.util.SuccessCallback;

/// A ready-made support chat: a `ChatView` over a [SupportAccount], with a
/// "talk to a person" action, a prompt for an email address when the team
/// needs one, and the transcript by email.
///
/// ```java
/// SupportChat.show(new SupportConfig("Acme Notes").server("https://api.acme.example/support"));
/// ```
///
/// [#createComponent(SupportConfig)] gives the same chat as a component to
/// place in a form of the app's own.
public final class SupportChat extends Container {
    private final SupportAccount account;
    private final ChatView view = new ChatView();
    private final Container banner = new Container(BoxLayout.y());
    private MessagingBinding binding;
    private boolean emailAsked;
    private final MessagingListener listener = new MessagingListener() {
        @Override
        public void messagingEvent(MessagingEvent e) {
            if (e.getType() == MessagingEvent.Type.CONVERSATION_UPDATED
                    || e.getType() == MessagingEvent.Type.MESSAGE_RECEIVED) {
                refreshBanner();
            }
        }
    };

    private SupportChat(SupportConfig config) {
        super(new BorderLayout());
        setUIID("Container");
        account = new SupportAccount(config);
        add(BorderLayout.NORTH, banner);
        add(BorderLayout.CENTER, view);
        account.addListener(listener);
        account.connect().ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean value) {
                binding = MessagingBinding.bind(view, account, account.getConversation());
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                banner.removeAll();
                banner.add(new Label("Support is not reachable right now. Try again later."));
                revalidateLater();
            }
        });
    }

    /// The chat as a component.
    public static SupportChat createComponent(SupportConfig config) {
        return new SupportChat(config);
    }

    /// Gives the form a toolbar when the app has not turned on the global
    /// one, so the menu and back commands have somewhere to go.
    static void ensureToolbar(Form f) {
        if (f.getToolbar() == null) {
            f.setToolbar(new com.codename1.ui.Toolbar());
        }
    }

    /// Shows the chat in a form of its own, with a back command to the current
    /// form; answers the form.
    public static Form show(SupportConfig config) {
        final Form previous = Display.getInstance().getCurrent();
        final SupportChat chat = new SupportChat(config);
        Form f = new Form(config.getAppName() + " Support", new BorderLayout());
        ensureToolbar(f);
        f.add(BorderLayout.CENTER, chat);
        f.getToolbar().addCommandToOverflowMenu(new Command("Talk to a person") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                chat.requestHuman();
            }
        });
        f.getToolbar().addCommandToOverflowMenu(new Command("Email the transcript") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                chat.emailTranscript();
            }
        });
        if (previous != null) {
            f.getToolbar().setBackCommand(new Command("Back") {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    chat.dispose();
                    previous.showBack();
                }
            });
        }
        f.show();
        return f;
    }

    /// The account behind the chat.
    public SupportAccount getAccount() {
        return account;
    }

    /// The chat view.
    public ChatView getChatView() {
        return view;
    }

    /// Asks for a person.
    public void requestHuman() {
        account.requestHuman();
    }

    /// Sends the transcript by email: from the backend to the user's address,
    /// asking for it first; on the device through the mail app to the
    /// configured support address.
    public void emailTranscript() {
        SupportConfig cfg = account.getConfig();
        if (cfg.getServer() == null) {
            if (cfg.getSupportEmail() == null) {
                ToastBar.showErrorMessage("There is no support address to send it to.");
                return;
            }
            Display.getInstance().sendMessage(new String[] {cfg.getSupportEmail()},
                    cfg.getAppName() + " support", new Message(account.transcriptText()));
            return;
        }
        if (account.getEmail() == null) {
            emailAsked = false;
            askForEmail("Where should we send it?", true);
            return;
        }
        account.emailTranscript().ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean ok) {
                ToastBar.showInfoMessage(ok.booleanValue() ? "Sent to " + account.getEmail()
                        : "The transcript could not be sent.");
            }
        });
    }

    /// Stops polling and releases the view.
    public void dispose() {
        account.removeListener(listener);
        if (binding != null) {
            binding.unbind();
        }
        account.disconnect();
    }

    void refreshBanner() {
        SupportConfig cfg = account.getConfig();
        if (cfg.getServer() == null) {
            if (account.isHandedOff() && cfg.getSupportEmail() != null && banner.getComponentCount() == 0) {
                Button b = new Button("Email the team");
                b.addActionListener(new com.codename1.ui.events.ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        emailTranscript();
                    }
                });
                banner.add(b);
                revalidateLater();
            }
            return;
        }
        if (account.isEmailNeeded() && !emailAsked) {
            askForEmail("Leave your email so we can reply even after you close the app.", false);
        }
    }

    private void askForEmail(String prompt, final boolean thenSendTranscript) {
        emailAsked = true;
        banner.removeAll();
        final TextField field = new TextField("", "you@example.com", 20, TextField.EMAILADDR);
        Button save = new Button("Save");
        Container row = BorderLayout.centerEastWest(field, save, null);
        banner.add(new com.codename1.components.SpanLabel(prompt)).add(row);
        save.addActionListener(new com.codename1.ui.events.ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                account.setEmail(field.getText()).ready(new SuccessCallback<Boolean>() {
                    @Override
                    public void onSucess(Boolean ok) {
                        if (!ok.booleanValue()) {
                            ToastBar.showErrorMessage("That doesn't look like an email address.");
                            return;
                        }
                        banner.removeAll();
                        revalidateLater();
                        if (thenSendTranscript) {
                            emailTranscript();
                        }
                    }
                });
            }
        });
        revalidateLater();
    }
}
