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
package com.codename1.messaging.support;

import com.codename1.components.Avatar;
import com.codename1.components.ChatBubble;
import com.codename1.components.ChatView;
import com.codename1.components.MessagingBinding;
import com.codename1.components.SpanLabel;
import com.codename1.components.ToastBar;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.messaging.ChatEntry;
import com.codename1.messaging.Direction;
import com.codename1.messaging.Message;
import com.codename1.messaging.MessagingEvent;
import com.codename1.messaging.MessagingListener;
import com.codename1.messaging.Participant;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.events.ScrollListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.Style;
import com.codename1.util.SuccessCallback;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

/// A ready-made support chat: a `ChatView` over a [SupportAccount].
///
/// The header always says who is answering: the AI assistant (with an AI
/// badge and a "Talk to a person" button), a named member of the team, or
/// "waiting for a person". Every message shows who wrote it: the user's own on
/// the right, the team's on the left with the agent's name, the assistant's
/// in its own colour with an AI label, and changes such as "Dana joined" as a
/// centred line. When the team needs an address to reply to, a card asks for
/// it and folds into a small chip once the user scrolls or dismisses it.
///
/// ```java
/// SupportChat.show(new SupportConfig("Acme Notes").server("https://api.acme.example/support"));
/// ```
///
/// [#createComponent(SupportConfig)] gives the same chat as a component to
/// place in a form of the app's own.
public final class SupportChat extends Container {
    /// The assistant's colour, behind its avatar and its bubbles' edge.
    static final int AI_COLOR = 0x7c3aed;

    private final SupportAccount account;
    private final SupportView view;
    private final Container header = new Container(new BorderLayout());
    private final Avatar headerAvatar = new Avatar();
    private final Label headerTitle = new Label();
    private final Label headerSubtitle = new Label();
    private final Button human = new Button(SupportUi.t("support.chat.talkToPerson", "Talk to a person"));
    private final Container banner = new Container(BoxLayout.y());
    private final Container trust = new Container(new BorderLayout());
    private boolean trustShown;
    private final Button emailChip = new Button(SupportUi.t("support.chat.emailChip",
            "Get replies by email"));
    private MessagingBinding binding;
    // set by dispose(); the connect callbacks run later on the EDT and check it
    private boolean disposed;
    private boolean ready;
    private boolean emailAsked;
    private boolean emailCollapsed;
    private boolean emailWanted;
    private final MessagingListener listener = new MessagingListener() {
        @Override
        public void messagingEvent(MessagingEvent e) {
            if (e.getType() == MessagingEvent.Type.CONVERSATION_UPDATED
                    || e.getType() == MessagingEvent.Type.MESSAGE_RECEIVED
                    || e.getType() == MessagingEvent.Type.TYPING) {
                Display.getInstance().callSerially(new Runnable() {
                    @Override
                    public void run() {
                        refreshHeader();
                        refreshBanner();
                    }
                });
            }
        }
    };

    private SupportChat(SupportConfig config) {
        super(new BorderLayout());
        if (SupportUi.use(this, "SupportChat", "Container") && SupportUi.dark()) {
            getAllStyles().setBgColor(SupportUi.surface());
            getAllStyles().setBgTransparency(255);
        }
        account = new SupportAccount(config);
        view = new SupportView(account, this);
        buildHeader();
        Container north = BoxLayout.encloseY(header, trust, banner);
        add(BorderLayout.NORTH, north);
        add(BorderLayout.CENTER, view);
        account.addListener(listener);
        view.addMessagesScrollListener(new ScrollListener() {
            @Override
            public void scrollChanged(int x, int y, int oldX, int oldY) {
                if (y != oldY && oldY > 0 && emailWanted && !emailCollapsed) {
                    collapseEmail();
                }
            }
        });
        view.addAttachmentListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                SupportJson.openAttachment(view.getSelectedAttachment(), account.bearer());
            }
        });
        account.connect().ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean value) {
                // left while the connect was pending: dispose() found no
                // binding, so one made now would never be unbound
                if (disposed) {
                    return;
                }
                binding = MessagingBinding.bind(view, account, account.getConversation());
                ready = true;
                String push = account.getConfig().getPushKey();
                if (push != null) {
                    account.registerPush(push);
                }
                wireComposer();
                refreshHeader();
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                if (disposed) {
                    return;
                }
                banner.removeAll();
                banner.add(new SpanLabel(SupportUi.t("support.chat.unreachable",
                        "Support is not reachable right now. Try again later.")));
                revalidateLater();
            }
        });
    }

    private void buildHeader() {
        if (SupportUi.use(header, "SupportHeader", "Container")) {
            Style hs = header.getAllStyles();
            hs.setBgColor(SupportUi.surface());
            hs.setBgTransparency(255);
            hs.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            hs.setPadding(2, 2, 3, 3);
            hs.setBorder(Border.createCompoundBorder(null, Border.createLineBorder(1, SupportUi.line()), null,
                    null));
        }
        headerAvatar.setSize(9);
        if (SupportUi.use(headerTitle, "SupportHeaderTitle", "Label")) {
            headerTitle.getAllStyles().setFont(com.codename1.ui.Font.createSystemFont(
                    com.codename1.ui.Font.FACE_SYSTEM, com.codename1.ui.Font.STYLE_BOLD,
                    com.codename1.ui.Font.SIZE_MEDIUM));
            if (SupportUi.dark()) {
                headerTitle.getAllStyles().setFgColor(SupportUi.ink());
            }
        }
        headerSubtitle.setEndsWith3Points(true);
        headerTitle.setEndsWith3Points(true);
        if (SupportUi.use(headerSubtitle, "SupportHeaderSubtitle", "Label")) {
            headerSubtitle.getAllStyles().setFgColor(SupportUi.muted());
            headerSubtitle.getAllStyles().setFont(com.codename1.ui.Font.createSystemFont(
                    com.codename1.ui.Font.FACE_SYSTEM, com.codename1.ui.Font.STYLE_PLAIN,
                    com.codename1.ui.Font.SIZE_SMALL));
        }
        Container text = BoxLayout.encloseY(headerTitle, headerSubtitle,
                FlowLayout.encloseIn(human));
        pill(human, "SupportHumanButton", SupportUi.ai(), 0xffffff);
        human.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                requestHuman();
            }
        });
        Container west = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
        west.add(headerAvatar);
        header.add(BorderLayout.WEST, west);
        header.add(BorderLayout.CENTER, text);
        pill(emailChip, "SupportSecondaryButton", SupportUi.indigoBg(), SupportUi.indigoInk());
        FontImage.setMaterialIcon(emailChip, FontImage.MATERIAL_MAIL_OUTLINE);
        emailChip.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                emailCollapsed = false;
                showEmailCard();
            }
        });
    }

    /// A rounded button in the built-in look, or the theme's `uiid` when the
    /// theme defines it.
    static void pill(Button b, String uiid, int bg, int fg) {
        if (!SupportUi.use(b, uiid, "Button")) {
            return;
        }
        Style s = b.getAllStyles();
        s.setBgColor(bg);
        s.setBgTransparency(255);
        s.setFgColor(fg);
        s.setBorder(com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(3)
                .strokeOpacity(0));
        s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        s.setPadding(1, 1, 3, 3);
        s.setMarginUnit(Style.UNIT_TYPE_DIPS);
        s.setMargin(1, 1, 1, 1);
        s.setFont(com.codename1.ui.Font.createSystemFont(com.codename1.ui.Font.FACE_SYSTEM,
                com.codename1.ui.Font.STYLE_BOLD, com.codename1.ui.Font.SIZE_SMALL));
    }

    private void wireComposer() {
        view.getInput().setEmojiEnabled(true);
        final TextField field = view.getInput().getField();
        field.addDataChangedListener(new DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                account.updateDraft(field.getText());
            }
        });
        if (account.getConfig().getServer() != null) {
            view.setOnAttach(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    pickFile();
                }
            });
        }
    }

    private void pickFile() {
        Display.getInstance().openGallery(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (evt == null || !(evt.getSource() instanceof String)) {
                    return;
                }
                String path = (String) evt.getSource();
                try {
                    FileSystemStorage fs = FileSystemStorage.getInstance();
                    if (fs.getLength(path) > 5L * 1024 * 1024) {
                        ToastBar.showErrorMessage(SupportUi.t("support.chat.fileTooLarge",
                                "That file is larger than 5MB."));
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
                    account.sendFile(name, data).ready(new SuccessCallback<Boolean>() {
                        @Override
                        public void onSucess(Boolean ok) {
                            if (!ok.booleanValue()) {
                                ToastBar.showErrorMessage(SupportUi.t("support.chat.fileNotSent",
                                        "The file could not be sent."));
                            }
                        }
                    });
                } catch (java.io.IOException e) {
                    ToastBar.showErrorMessage(SupportUi.t("support.chat.fileNotRead",
                            "The file could not be read."));
                }
            }
        }, Display.GALLERY_IMAGE);
    }

    /// The chat as a component.
    public static SupportChat createComponent(SupportConfig config) {
        return new SupportChat(config);
    }

    /// Gives the form a toolbar when the app has not turned on the global
    /// one, so the back and header commands have somewhere to go.
    static void ensureToolbar(Form f) {
        if (f.getToolbar() == null) {
            // a toolbar installed after the title would show none
            String title = f.getTitle();
            f.setToolbar(new com.codename1.ui.Toolbar());
            if (title != null && title.length() > 0) {
                f.getToolbar().setTitle(title);
            }
        }
    }

    /// Shows the chat in a form of its own, with a back command to the current
    /// form and an email-transcript action; answers the form.
    public static Form show(SupportConfig config) {
        final Form previous = Display.getInstance().getCurrent();
        final SupportChat chat = new SupportChat(config);
        SupportAnalytics.opened("form");
        Form f = new Form(SupportUi.f("support.chat.formTitle", "{0} Support", config.getAppName()),
                new BorderLayout());
        ensureToolbar(f);
        f.add(BorderLayout.CENTER, chat);
        Command transcript = new Command("") {
            @Override
            public void actionPerformed(ActionEvent evt) {
                chat.emailTranscript();
            }
        };
        transcript.putClientProperty("TitleCommand", Boolean.TRUE);
        f.getToolbar().addMaterialCommandToRightBar("", FontImage.MATERIAL_FORWARD_TO_INBOX,
                new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        chat.emailTranscript();
                    }
                });
        if (previous != null) {
            f.getToolbar().setBackCommand(new Command(SupportUi.t("support.chat.back", "Back")) {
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

    /// True once the conversation is loaded; messages before that are history.
    boolean isReady() {
        return ready;
    }

    /// Adds a button at the end of the header, which [SupportLauncher] uses to
    /// fold the chat back into its bubble.
    void addHeaderAction(char icon, String label, ActionListener action) {
        Button b = new Button();
        if (SupportUi.use(b, "SupportHeaderAction", "Label")) {
            b.getAllStyles().setFgColor(SupportUi.muted());
        }
        FontImage.setMaterialIcon(b, icon, 4);
        b.setAccessibilityText(label);
        b.addActionListener(action);
        Container east = new Container(new FlowLayout(Component.RIGHT, Component.CENTER));
        east.add(b);
        header.add(BorderLayout.EAST, east);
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
        human.setEnabled(false);
        account.requestHuman();
    }

    /// Sends the transcript by email: from the backend to the user's address,
    /// asking for it first; on the device through the mail app to the
    /// configured support address.
    public void emailTranscript() {
        SupportConfig cfg = account.getConfig();
        if (cfg.getServer() == null) {
            if (cfg.getSupportEmail() == null) {
                ToastBar.showErrorMessage(SupportUi.t("support.chat.noSupportAddress",
                        "There is no support address to send it to."));
                return;
            }
            Display.getInstance().sendMessage(new String[] {cfg.getSupportEmail()},
                    SupportUi.f("support.chat.mailSubject", "{0} support", cfg.getAppName()), new Message(account.transcriptText()));
            return;
        }
        if (account.getEmail() == null) {
            emailAsked = false;
            askForEmail(SupportUi.t("support.chat.transcriptWhere", "Where should we send the transcript?"), true);
            return;
        }
        account.emailTranscript().ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean ok) {
                ToastBar.showInfoMessage(ok.booleanValue()
                        ? SupportUi.f("support.chat.transcriptSent", "Transcript sent to {0}", account.getEmail())
                        : SupportUi.t("support.chat.transcriptFailed", "The transcript could not be sent."));
            }
        });
    }

    /// Stops polling and releases the view.
    public void dispose() {
        disposed = true;
        account.removeListener(listener);
        if (binding != null) {
            binding.unbind();
        }
        account.disconnect();
    }

    void refreshHeader() {
        String team = account.getTeamName();
        Participant agent = null;
        List<Participant> agents = account.getAgents();
        if (!agents.isEmpty()) {
            agent = agents.get(agents.size() - 1);
        }
        boolean ai = account.isAssistantActive();
        if (ai) {
            headerAvatar.setPersonName(account.getAssistantName());
            headerAvatar.setInitials("AI");
            headerAvatar.setRingColor(AI_COLOR);
            headerTitle.setText(account.getAssistantName());
            headerSubtitle.setText(SupportUi.f("support.chat.assistantSubtitle", "AI assistant \u00b7 {0}", team));
        } else if (agent != null) {
            headerAvatar.setPersonName(agent.getDisplayName());
            headerAvatar.setInitials(Avatar.initials(agent.getDisplayName()));
            headerAvatar.setRingColor(0x16a34a);
            headerTitle.setText(agent.getDisplayName());
            headerSubtitle.setText(SupportUi.f("support.chat.teamSubtitle", "{0} team", team));
        } else {
            headerAvatar.setPersonName(team);
            headerAvatar.setInitials(Avatar.initials(team));
            headerAvatar.setRingColor(0xf59e0b);
            headerTitle.setText(team);
            headerSubtitle.setText(account.isAway() ? awayText(account.getBackAt())
                    : account.isHandedOff()
                    ? SupportUi.t("support.chat.waiting", "Waiting for a person. We'll reply here.")
                    : SupportUi.t("support.chat.replyTime", "We typically reply in a few minutes."));
        }
        human.setHidden(!ai || account.getConfig().getServer() == null
                && account.getConfig().getSupportEmail() == null);
        human.setEnabled(true);
        header.revalidateLater();
    }

    /// The line under the header that tells a signed-out user the team can't
    /// tell who they are, so the chat is no place for passwords or account
    /// details. Shown once a person is involved or an address was typed.
    void refreshTrust() {
        SupportConfig cfg = account.getConfig();
        boolean show = cfg.getServer() != null && !account.isSignedIn()
                && (account.isHandedOff() || account.getEmail() != null);
        if (show == trustShown) {
            return;
        }
        trustShown = show;
        trust.removeAll();
        if (show) {
            boolean builtIn = SupportUi.use(trust, "SupportTrustBanner", "Container");
            if (builtIn) {
                Style ts = trust.getAllStyles();
                ts.setBgColor(SupportUi.warnBg());
                ts.setBgTransparency(255);
                ts.setPaddingUnit(Style.UNIT_TYPE_DIPS);
                ts.setPadding(1, 1, 3, 3);
            }
            Label icon = new Label();
            FontImage.setMaterialIcon(icon, FontImage.MATERIAL_LOCK_OPEN, 3);
            icon.getAllStyles().setFgColor(SupportUi.c(0xb45309, 0xfbbf24));
            SpanLabel text = new SpanLabel(SupportUi.t("support.chat.notSignedIn",
                    "You're not signed in, so we can't confirm who you are."
                    + " Don't share passwords or payment details here."));
            text.getTextAllStyles().setFgColor(SupportUi.warnInk());
            text.getTextAllStyles().setFont(com.codename1.ui.Font.createSystemFont(
                    com.codename1.ui.Font.FACE_SYSTEM, com.codename1.ui.Font.STYLE_PLAIN,
                    com.codename1.ui.Font.SIZE_SMALL));
            trust.add(BorderLayout.WEST, icon).add(BorderLayout.CENTER, text);
            if (cfg.hasSignIn()) {
                Button b = new Button(SupportUi.t("support.chat.signIn", "Sign in"));
                pill(b, "SupportSignInButton", SupportUi.c(0xb45309, 0xd97706), 0xffffff);
                b.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        signIn();
                    }
                });
                trust.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(b));
            }
        } else {
            trust.getAllStyles().setPadding(0, 0, 0, 0);
        }
        revalidateLater();
    }

    void refreshBanner() {
        refreshTrust();
        SupportConfig cfg = account.getConfig();
        if (cfg.getServer() == null) {
            if (account.isHandedOff() && cfg.getSupportEmail() != null && banner.getComponentCount() == 0) {
                Button b = new Button(SupportUi.t("support.chat.emailTeam", "Email the team"));
                pill(b, "SupportSecondaryButton", SupportUi.indigoBg(), SupportUi.indigoInk());
                b.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        emailTranscript();
                    }
                });
                banner.add(FlowLayout.encloseCenter(b));
                revalidateLater();
            }
            return;
        }
        if (account.isEmailNeeded() && account.getEmail() == null && !emailAsked) {
            askForEmail(SupportUi.t("support.chat.leaveEmail", "Leave your email and we'll let you know when"
                    + " the team replies, even if you close the app."), false);
        }
    }

    private boolean pendingTranscript;
    private String emailPrompt;

    private void askForEmail(String prompt, boolean thenSendTranscript) {
        emailAsked = true;
        emailWanted = true;
        emailCollapsed = false;
        emailPrompt = prompt;
        pendingTranscript = thenSendTranscript;
        showEmailCard();
    }

    void collapseEmail() {
        emailCollapsed = true;
        banner.removeAll();
        if (emailWanted) {
            banner.add(FlowLayout.encloseCenter(emailChip));
        }
        revalidateLater();
    }

    private void showEmailCard() {
        banner.removeAll();
        Container card = new Container(new BorderLayout());
        if (SupportUi.use(card, "SupportEmailCard", "Container")) {
            Style cs = card.getAllStyles();
            cs.setBgColor(SupportUi.c(0xf8fafc, 0x1f2937));
            cs.setBgTransparency(255);
            cs.setBorder(com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(2)
                    .strokeColor(SupportUi.line()).strokeOpacity(255));
            cs.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            cs.setPadding(2, 2, 3, 2);
            cs.setMarginUnit(Style.UNIT_TYPE_DIPS);
            cs.setMargin(1, 1, 2, 2);
        }
        SpanLabel text = new SpanLabel(emailPrompt);
        text.getTextAllStyles().setFgColor(SupportUi.body());
        text.getTextAllStyles().setFont(com.codename1.ui.Font.createSystemFont(
                com.codename1.ui.Font.FACE_SYSTEM, com.codename1.ui.Font.STYLE_PLAIN,
                com.codename1.ui.Font.SIZE_SMALL));
        Button close = new Button();
        if (SupportUi.use(close, "SupportHeaderAction", "Label") && SupportUi.dark()) {
            close.getAllStyles().setFgColor(SupportUi.muted());
        }
        close.setAccessibilityText(SupportUi.t("support.launcher.close", "Close"));
        FontImage.setMaterialIcon(close, FontImage.MATERIAL_CLOSE);
        close.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                collapseEmail();
            }
        });
        final TextField field = new TextField("", SupportUi.t("support.chat.emailHint", "you@example.com"), 20,
                TextField.EMAILADDR);
        Button save = new Button(SupportUi.t("support.chat.save", "Save"));
        pill(save, "SupportPrimaryButton", SupportUi.brand(), 0xffffff);
        save.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                account.setEmail(field.getText()).ready(new SuccessCallback<Boolean>() {
                    @Override
                    public void onSucess(Boolean ok) {
                        if (!ok.booleanValue()) {
                            ToastBar.showErrorMessage(SupportUi.t("support.chat.badEmail",
                                    "That doesn't look like an email address."));
                            return;
                        }
                        emailWanted = false;
                        banner.removeAll();
                        revalidateLater();
                        if (pendingTranscript) {
                            pendingTranscript = false;
                            emailTranscript();
                        }
                    }
                });
            }
        });
        Container body = BoxLayout.encloseY(text);
        if (account.getConfig().hasSignIn() && !account.isSignedIn()) {
            Button in = new Button(SupportUi.t("support.chat.signIn", "Sign in"));
            pill(in, "SupportPrimaryButton", SupportUi.brand(), 0xffffff);
            in.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    signIn();
                }
            });
            body.add(FlowLayout.encloseIn(in));
            SpanLabel or = new SpanLabel(SupportUi.t("support.chat.orEmail", "Or leave an email address."
                    + " Anyone can type one, so we won't discuss your account by email alone."));
            or.getTextAllStyles().setFgColor(SupportUi.muted());
            or.getTextAllStyles().setFont(text.getTextAllStyles().getFont());
            body.add(or);
        }
        body.add(BorderLayout.centerEastWest(field, save, null));
        card.add(BorderLayout.CENTER, body);
        card.add(BorderLayout.EAST, close);
        banner.add(card);
        revalidateLater();
    }

    static String awayText(long back) {
        if (back <= 0) {
            return SupportUi.t("support.chat.away", "The team is away. We'll reply by email.");
        }
        return SupportUi.f("support.chat.awayUntil", "Away, back {0}",
                new com.codename1.l10n.SimpleDateFormat("EEE HH:mm").format(new java.util.Date(back)));
    }

    /// Runs the configuration's sign-in action, handing a one-argument
    /// action this chat's account.
    void signIn() {
        SupportConfig cfg = account.getConfig();
        if (cfg.getSignInCallback() != null) {
            cfg.getSignInCallback().onSucess(account);
        } else if (cfg.getSignInAction() != null) {
            cfg.getSignInAction().run();
        }
    }

    /// Sends a quick reply the team offered, as the user's message.
    void choose(String option) {
        view.getInput().setText(option);
        Button send = view.getInput().getSendButton();
        send.pressed();
        send.released();
    }

    /// The conversation view, styled by who wrote each message.
    static final class SupportView extends ChatView {
        private final SupportAccount account;
        private final SupportChat chat;

        SupportView(SupportAccount account, SupportChat chat) {
            this.account = account;
            this.chat = chat;
        }

        @Override
        protected Avatar createAvatar(Participant sender) {
            Avatar a = super.createAvatar(sender);
            if (sender != null && SupportAccount.ASSISTANT_ID.equals(sender.getId())) {
                a.setInitials("AI");
                a.setRingColor(AI_COLOR);
            }
            return a;
        }

        @Override
        protected String senderLabel(ChatEntry entry) {
            Participant p = entry.getSender();
            if (p == null) {
                return "";
            }
            String name = p.getDisplayName() == null ? "" : p.getDisplayName();
            if (SupportAccount.ASSISTANT_ID.equals(p.getId())) {
                return name + "  \u00b7  " + SupportUi.t("support.chat.aiLabel", "AI assistant");
            }
            if (p.getId() != null && p.getId().startsWith(SupportAccount.AGENT_PREFIX)) {
                return agentLabel(name, account.getTeamName());
            }
            return name;
        }

        @Override
        protected ChatBubble createBubble(ChatEntry entry) {
            SupportBubble b = new SupportBubble(entry);
            Participant p = entry.getSender();
            if (entry.getDirection() == Direction.SYSTEM) {
                // An event line: no bubble, small grey centred text.
                Style s = b.getAllStyles();
                s.setBgTransparency(0);
                s.setBorder(Border.createEmpty());
                com.codename1.ui.TextArea body = b.body();
                body.setAlignment(Component.CENTER);
                Style bs = body.getAllStyles();
                if (SupportUi.themed("SupportEventText")) {
                    body.setUIID("SupportEventText");
                } else {
                    bs.setFgColor(SupportUi.muted());
                    bs.setAlignment(Component.CENTER);
                    bs.setFont(com.codename1.ui.Font.createSystemFont(com.codename1.ui.Font.FACE_SYSTEM,
                            com.codename1.ui.Font.STYLE_PLAIN, com.codename1.ui.Font.SIZE_SMALL));
                }
                b.hideFooter();
                Map ev = account.getPayload(entry.getId());
                if (ev != null && "rate".equals(SupportJson.str(ev, "event"))
                        && entry.getId().equals(account.getLastRatePrompt())) {
                    b.addExtra(rating());
                }
                return b;
            }
            if (entry.getDirection() == Direction.INCOMING && p != null) {
                boolean ai = SupportAccount.ASSISTANT_ID.equals(p.getId());
                String uiid = ai ? "SupportAssistantBubble" : "SupportAgentBubble";
                if (SupportUi.themed(uiid)) {
                    b.setUIID(uiid);
                } else {
                    Style s = b.getAllStyles();
                    s.setBgColor(ai ? SupportUi.aiBg() : SupportUi.surface());
                    s.setBgTransparency(255);
                    s.setBorder(com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(3)
                            .strokeColor(ai ? SupportUi.aiLine() : SupportUi.c(0xd1d5db, 0x4b5563))
                            .strokeOpacity(255).stroke(1, false));
                    b.textColor(SupportUi.ink());
                }
                b.clearInnerBackgrounds();
            }
            Map payload = account.getPayload(entry.getId());
            if (payload != null) {
                String type = SupportJson.str(payload, "type");
                if ("choices".equals(type)) {
                    b.addExtra(choices(SupportJson.list(payload, "options")));
                } else if ("card".equals(type)) {
                    // the card carries its own title; the text repeats it
                    b.body().setHidden(true);
                    b.addExtra(card(payload));
                }
            }
            return b;
        }

        /// One to five stars and an optional comment, after the team resolves
        /// the conversation. Rated once; then it thanks the user.
        private Component rating() {
            final Container box = BoxLayout.encloseY();
            box.setName("rating");
            if (account.getRating() > 0) {
                box.add(new Label(SupportUi.f("support.chat.rated", "Thanks for rating us {0} of 5.",
                        String.valueOf(account.getRating()))));
                return box;
            }
            final Container stars = new Container(new FlowLayout(Component.CENTER));
            final com.codename1.ui.TextArea note = new com.codename1.ui.TextArea(2, 20);
            note.setHint(SupportUi.t("support.chat.ratingNote", "Anything to add? (optional)"));
            note.setMaxSize(1000);
            final Button send = new Button(SupportUi.t("support.chat.sendRating", "Send rating"));
            pill(send, "SupportPrimaryButton", SupportUi.brand(), 0xffffff);
            note.setHidden(true);
            send.setHidden(true);
            final int[] picked = {0};
            for (int i = 1; i <= 5; i++) {
                final int n = i;
                final Button star = new Button();
                FontImage.setMaterialIcon(star, FontImage.MATERIAL_STAR_BORDER, 4);
                star.getAllStyles().setFgColor(0xf59e0b);
                star.getAllStyles().setBgTransparency(0);
                star.getAllStyles().setBorder(Border.createEmpty());
                star.setAccessibilityText(SupportUi.f("support.chat.starOf", "{0} of 5", String.valueOf(n)));
                star.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        picked[0] = n;
                        for (int j = 0; j < stars.getComponentCount(); j++) {
                            FontImage.setMaterialIcon((Button) stars.getComponentAt(j), j < n
                                    ? FontImage.MATERIAL_STAR : FontImage.MATERIAL_STAR_BORDER, 4);
                        }
                        note.setHidden(false);
                        send.setHidden(false);
                        box.getParent().revalidateLater();
                    }
                });
                stars.add(star);
            }
            send.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    send.setEnabled(false);
                    account.rate(picked[0], note.getText()).ready(new SuccessCallback<Boolean>() {
                        @Override
                        public void onSucess(Boolean ok) {
                            box.removeAll();
                            box.add(new Label(ok.booleanValue()
                                    ? SupportUi.f("support.chat.rated", "Thanks for rating us {0} of 5.",
                                            String.valueOf(picked[0]))
                                    : SupportUi.t("support.chat.ratingFailed", "We couldn't send your rating.")));
                            box.getParent().revalidateLater();
                        }
                    });
                }
            });
            box.add(new Label(SupportUi.t("support.chat.howDidWeDo", "How did we do?")));
            box.add(stars);
            box.add(note);
            box.add(send);
            return box;
        }

        private Component choices(List options) {
            Container row = new Container(new FlowLayout());
            if (options == null) {
                return row;
            }
            for (Object o : options) {
                final String text = String.valueOf(o);
                final Button b = new Button(text);
                pill(b, "SupportChoiceButton", SupportUi.surface(), SupportUi.brand());
                if (!SupportUi.themed("SupportChoiceButton")) {
                    b.getAllStyles().setBorder(com.codename1.ui.plaf.RoundRectBorder.create()
                            .cornerRadius(3).strokeColor(SupportUi.brand()).strokeOpacity(255));
                }
                b.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        chat.choose(text);
                    }
                });
                row.add(b);
            }
            return row;
        }

        private Component card(Map p) {
            Container c = new Container(BoxLayout.y());
            Label title = new Label(SupportJson.str(p, "title"));
            title.getAllStyles().setFont(com.codename1.ui.Font.createSystemFont(
                    com.codename1.ui.Font.FACE_SYSTEM, com.codename1.ui.Font.STYLE_BOLD,
                    com.codename1.ui.Font.SIZE_MEDIUM));
            c.add(title);
            String body = SupportJson.str(p, "body");
            if (body != null && body.length() > 0) {
                c.add(new SpanLabel(body));
            }
            final String url = SupportJson.str(p, "url");
            if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                Button open = new Button(SupportJson.str(p, "button") == null
                        ? SupportUi.t("support.chat.open", "Open")
                        : SupportJson.str(p, "button"));
                pill(open, "SupportPrimaryButton", SupportUi.brand(), 0xffffff);
                open.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        Display.getInstance().execute(url);
                    }
                });
                c.add(FlowLayout.encloseIn(open));
            }
            return c;
        }
    }

    /// A bubble that can carry quick replies or a card under its text.
    static final class SupportBubble extends ChatBubble {
        SupportBubble(ChatEntry entry) {
            super(entry);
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

        com.codename1.ui.TextArea body() {
            return getBody();
        }

        void hideFooter() {
            Component south = ((BorderLayout) getLayout()).getSouth();
            if (south != null) {
                south.setHidden(true);
            }
        }

        /// The meta line and the text sit on the bubble's own colour.
        void clearInnerBackgrounds() {
            clear(this);
        }

        private static void clear(Container c) {
            for (int i = 0; i < c.getComponentCount(); i++) {
                Component k = c.getComponentAt(i);
                k.getAllStyles().setBgTransparency(0);
                if (k instanceof Container) {
                    clear((Container) k);
                }
            }
        }

        void textColor(int rgb) {
            getBody().getAllStyles().setFgColor(rgb);
        }
    }

    /// The label above an agent's message: the agent and the team, once each. The greeting
    /// is sent in the team's own name, and read "Team  -  Team" when both were shown.
    static String agentLabel(String name, String team) {
        if (team == null || team.length() == 0 || team.equals(name)) {
            return name;
        }
        if (name.length() == 0) {
            return team;
        }
        return name + "  \u00b7  " + team;
    }
}
