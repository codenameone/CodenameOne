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

import com.codename1.messaging.Direction;
import com.codename1.messaging.MessagingEvent;
import com.codename1.messaging.MessagingListener;
import com.codename1.messaging.Participant;
import com.codename1.ui.Button;
import java.util.List;
import java.util.Map;
import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Font;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.plaf.RoundBorder;
import com.codename1.ui.plaf.RoundRectBorder;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.UITimer;

/// The support chat as a floating bubble over the app's own forms, the way
/// Crisp and Intercom put it on a web page.
///
/// The bubble sits in the corner of every form the launcher is installed on.
/// Tapping it opens the chat in a panel over the form: a card above the
/// bubble on a tablet or desktop, a sheet over the whole form on a phone.
/// While the panel is closed, replies from the team show as a count on the
/// bubble and a short preview beside it.
///
/// One launcher holds one conversation. [#installGlobally()] puts the bubble
/// on every form the app shows from then on; [#install(Form)] puts it on one
/// form at a time. Moving between forms keeps the chat.
///
/// ```java
/// SupportLauncher support = SupportLauncher.create(
///         new SupportConfig("Acme Notes").server("https://api.acme.example/support"));
/// support.installGlobally();
/// new Form("Notes", BoxLayout.y()).show();
/// ```
public final class SupportLauncher {
    /// Which forms [#installGlobally(FormFilter)] puts the bubble on.
    public interface FormFilter {
        /// True to show the bubble on `f`.
        boolean accept(Form f);
    }

    private static final int FOLLOW_MILLIS = 500;

    private static final int BUBBLE_MM = 14;
    private static final int GAP_MM = 4;

    private final SupportConfig config;
    private SupportChat chat;
    private Form form;
    private Container layer;
    private final Button bubble = new Button();
    private Container panel;
    private Container preview;
    private UITimer previewTimer;
    private Command previousBack;
    private boolean open;
    private int unread;
    private int color = -1;
    private java.util.Timer follower;
    private FormFilter filter;

    private final MessagingListener listener = new MessagingListener() {
        @Override
        public void messagingEvent(MessagingEvent e) {
            if (e.getType() != MessagingEvent.Type.MESSAGE_RECEIVED || e.getMessage() == null
                    || e.getMessage().getDirection() != Direction.INCOMING) {
                return;
            }
            final Participant from = e.getMessage().getSender();
            final String text = e.getMessage().getText();
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    incoming(from, text);
                }
            });
        }
    };

    private SupportLauncher(SupportConfig config) {
        this.config = config;
        bubble.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (open) {
                    close();
                } else {
                    open();
                }
            }
        });
        styleBubble();
        if (SupportAccount.hasConversation(config)) {
            // a returning user: follow the conversation now, so a reply that
            // arrives before they open the chat shows on the bubble
            chat();
        }
    }

    /// A launcher for the chat that `config` describes.
    public static SupportLauncher create(SupportConfig config) {
        return new SupportLauncher(config);
    }

    /// The bubble's colour; the theme's `SupportLauncherBubble`, or blue, by
    /// default.
    public SupportLauncher setColor(int rgb) {
        color = rgb;
        styleBubble();
        return this;
    }

    /// Puts the bubble on `f`, taking it off the form it was on before. Call
    /// it from each form that should offer support, before or after showing
    /// the form.
    public SupportLauncher install(Form f) {
        if (f == form) { // NOPMD CompareObjectsWithEquals - the same form instance
            return this;
        }
        if (open) {
            close();
        }
        hidePreview();
        if (layer != null) {
            layer.removeAll();
        }
        form = f;
        // the form's own layered pane covers the title bar too, so the phone
        // sheet hides the form completely
        layer = f.getFormLayeredPane(SupportLauncher.class, true);
        layer.setLayout(new LayeredLayout());
        layer.add(bubble);
        ((LayeredLayout) layer.getLayout()).setInsets(bubble, "auto " + GAP_MM + "mm " + GAP_MM
                + "mm auto");
        layer.revalidateLater();
        offerProactive(f);
        return this;
    }

    /// Puts the bubble on every form the app shows from now on, except
    /// dialogs, and on the current form now.
    public SupportLauncher installGlobally() {
        return installGlobally(null);
    }

    /// Puts the bubble on every form the app shows from now on that `accept`
    /// accepts (all of them when null), except dialogs, and on the current
    /// form now. A form that is not accepted shows no bubble.
    ///
    /// Codename One has no event for "a form was shown", so the launcher
    /// looks at the current form twice a second; the look is a field
    /// comparison on the EDT, skipped while the app is in the background.
    /// Call [#stopInstallingGlobally()] or [#dispose()] to end it.
    public SupportLauncher installGlobally(FormFilter accept) {
        filter = accept;
        followCurrentForm();
        if (follower == null) {
            follower = new java.util.Timer();
            follower.schedule(new java.util.TimerTask() {
                @Override
                public void run() {
                    // no EDT wake-ups while the app is in the background
                    if (CN.isMinimized()) {
                        return;
                    }
                    CN.callSerially(new Runnable() {
                        @Override
                        public void run() {
                            followCurrentForm();
                        }
                    });
                }
            }, FOLLOW_MILLIS, FOLLOW_MILLIS);
        }
        return this;
    }

    /// Stops following the app's forms; the bubble stays where it is.
    public void stopInstallingGlobally() {
        if (follower != null) {
            follower.cancel();
            follower = null;
        }
        filter = null;
    }

    /// Moves the bubble to the current form if that form should have it.
    void followCurrentForm() {
        Form cur = Display.getInstance().getCurrent();
        if (cur == null || cur instanceof com.codename1.ui.Dialog || cur == form) { // NOPMD CompareObjectsWithEquals
            return;
        }
        if (filter != null && !filter.accept(cur)) {
            if (form != null && !open) {
                uninstall();
            }
            return;
        }
        install(cur);
    }

    /// Signs the chat in with the session token your server issued, after
    /// the user signed in to your app. A chat that is already open moves to
    /// their account; one opened later starts signed in.
    public SupportLauncher setAuthToken(String token) {
        config.authToken(token);
        if (chat != null && token != null) {
            chat.getAccount().signIn(token);
        }
        return this;
    }

    /// For when the user signs out of your app: ends the conversation on
    /// this device, forgets it and the token, and keeps the bubble, so the
    /// next person to use the device starts a new conversation.
    public void signOut() {
        // End the session first: a create POST still in flight must not save
        // the old conversation for the next user.
        SupportAccount.endSession();
        // Revoke the push target while the conversation id and the token are
        // still known, or this device keeps getting the previous user's
        // reply previews. Only a device that registered a key has one.
        if (config.getPushKey() != null) {
            SupportAccount.revokePush(config, chat != null ? chat.getAccount().bearer() : config.getAuthToken());
        }
        close();
        hidePreview();
        if (chat != null) {
            chat.getAccount().removeListener(listener);
            chat.dispose();
            chat = null;
        }
        config.authToken(null);
        if (config.getServer() != null) {
            SupportAccount.forgetConversation(config.getServer());
        }
        // a new device identity too, so the next person's conversations are
        // not grouped with this one's in the agents' visitor history
        SupportAccount.forgetVisitor();
        unread = 0;
        bubble.setBadgeText(null);
    }

    /// Lets the backend notify this device by push when the team replies:
    /// call it from `PushCallback.registeredForPush` with the key. It is sent
    /// once a conversation exists, so registering does not start one.
    public SupportLauncher registerPush(String deviceKey) {
        config.pushKey(deviceKey);
        if (chat != null && chat.isReady() && deviceKey != null) {
            chat.getAccount().registerPush(deviceKey);
        }
        return this;
    }

    private String proactiveId;
    private String proactiveAnswered;
    private List proactiveRules;

    /// Shows the server's proactive messages (`SupportProactive` on the
    /// backend) for this form: to a user with no conversation yet, each rule
    /// once, after its delay, in the reply preview.
    private void offerProactive(final Form f) {
        final String server = config.getServer();
        if (server == null || SupportAccount.hasConversation(server)) {
            return;
        }
        if (proactiveRules != null) {
            scheduleProactive(f);
            return;
        }
        Display.getInstance().scheduleBackgroundTask(new Runnable() {
            @Override
            public void run() {
                final List rules = SupportAccount.proactiveRules(server);
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        proactiveRules = rules; // NOPMD LateCallback - the rules of the one server there is
                        if (form == f) { // NOPMD CompareObjectsWithEquals - the same form instance
                            scheduleProactive(f);
                        }
                    }
                });
            }
        });
    }

    private void scheduleProactive(final Form f) {
        String title = f.getTitle() == null ? "" : f.getTitle();
        for (Object o : proactiveRules) {
            if (!(o instanceof Map)) {
                continue;
            }
            final Map r = (Map) o;
            final String id = SupportJson.str(r, "id");
            final String text = SupportJson.str(r, "text");
            String match = SupportJson.str(r, "form");
            final String key = "cn1support.proactive." + id;
            if (id == null || text == null || match != null && title.indexOf(match) < 0
                    || Preferences.get(key, false)) {
                continue;
            }
            long after = Math.min(3600, Math.max(0, SupportJson.num(r, "after")));
            UITimer.timer((int) (after * 1000), false, f, new Runnable() {
                @Override
                public void run() {
                    if (form != f || open || unread > 0 || preview != null // NOPMD CompareObjectsWithEquals
                            || Preferences.get(key, false)
                            || SupportAccount.hasConversation(config.getServer())) {
                        return;
                    }
                    Preferences.set(key, true);
                    proactiveId = id;
                    // the chat isn't created for it: that would start a
                    // conversation for every user the message is shown to
                    proactiveAnswered = id;
                    if (chat != null) {
                        chat.getAccount().setProactive(id);
                    }
                    SupportAnalytics.proactive(id, "shown");
                    showPreview(config.getAppName(), text);
                    layer.revalidateLater();
                }
            });
        }
    }

    /// Takes the bubble off its form.
    public void uninstall() {
        if (open) {
            close();
        }
        hidePreview();
        if (layer != null) {
            layer.removeAll();
            layer.revalidateLater();
        }
        layer = null;
        form = null;
    }

    /// The form the bubble is on, or null.
    Form installedForm() {
        return form;
    }

    /// Whether the chat panel is showing.
    public boolean isOpen() {
        return open;
    }

    /// Replies that arrived while the panel was closed.
    public int getUnreadCount() {
        return unread;
    }

    /// The chat, created on first use; null until then.
    public SupportChat getChat() {
        return chat;
    }

    /// Opens the chat panel over the form.
    public void open() {
        if (open || layer == null) {
            return;
        }
        SupportAnalytics.opened("launcher");
        if (proactiveId != null) {
            SupportAnalytics.proactive(proactiveId, "opened");
            proactiveId = null;
        }
        open = true;
        hidePreview();
        unread = 0;
        bubble.setBadgeText(null);
        SupportChat c = chat();
        panel = new Container(new BorderLayout());
        panel.add(BorderLayout.CENTER, c);
        Style ps = panel.getAllStyles();
        boolean builtIn = SupportUi.use(panel, "SupportPanel", "Container");
        if (builtIn) {
            ps.setBgColor(SupportUi.surface());
            ps.setBgTransparency(255);
        }
        LayeredLayout ll = (LayeredLayout) layer.getLayout();
        layer.add(panel);
        if (isCompact()) {
            ll.setInsets(panel, "0 0 0 0");
            bubble.setVisible(false);
        } else {
            if (builtIn) {
                ps.setBorder(RoundRectBorder.create().cornerRadius(3).shadowOpacity(90).shadowBlur(4)
                        .shadowSpread(1f));
                ps.setPaddingUnit(Style.UNIT_TYPE_DIPS);
                ps.setPadding(0, 0, 0, 0);
            }
            panel.setPreferredW(CN.convertToPixels(95));
            panel.setPreferredH(Math.min(CN.convertToPixels(150),
                    form.getHeight() - CN.convertToPixels(BUBBLE_MM + GAP_MM * 3)));
            ll.setInsets(panel, "auto " + GAP_MM + "mm " + (BUBBLE_MM + GAP_MM * 2) + "mm auto");
        }
        // the panel goes under the bubble, which turns into its close button
        layer.removeComponent(bubble);
        layer.add(bubble);
        ll.setInsets(bubble, "auto " + GAP_MM + "mm " + GAP_MM + "mm auto");
        styleBubble();
        c.getChatView().scrollToLatest();
        // the device's back key closes the panel, not the form; the title
        // bar is not touched
        previousBack = form.getBackCommand();
        Command back = new Command(SupportUi.t("support.launcher.close", "Close")) {
            @Override
            public void actionPerformed(ActionEvent evt) {
                close();
            }
        };
        // Form.setBackCommand only rebinds the back key; the title bar keeps
        // whatever button the app put there (Toolbar's NEVER policy does the
        // same), so closing can hand the key back without guessing a policy
        form.setBackCommand(back);
        layer.revalidate();
    }

    /// Folds the chat back into the bubble; the conversation stays open.
    public void close() {
        if (!open) {
            return;
        }
        open = false;
        if (panel != null && layer != null) {
            panel.removeAll();
            layer.removeComponent(panel);
        }
        panel = null;
        bubble.setVisible(true);
        styleBubble();
        if (form != null) {
            form.setBackCommand(previousBack);
            previousBack = null;
        }
        if (layer != null) {
            layer.revalidate();
        }
    }

    /// Ends the conversation's connection and takes the bubble off its form.
    public void dispose() {
        stopInstallingGlobally();
        uninstall();
        if (chat != null) {
            chat.getAccount().removeListener(listener);
            chat.dispose();
            chat = null;
        }
        unread = 0;
        bubble.setBadgeText(null);
    }

    private SupportChat chat() {
        if (chat == null) {
            chat = SupportChat.createComponent(config);
            if (proactiveAnswered != null) {
                chat.getAccount().setProactive(proactiveAnswered);
            }
            String minimize = SupportUi.t("support.launcher.minimize", "Minimize");
            chat.addHeaderAction(FontImage.MATERIAL_EXPAND_MORE, minimize, new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    close();
                }
            });
            chat.getAccount().addListener(listener);
        }
        return chat;
    }

    private boolean isCompact() {
        Display d = Display.getInstance();
        return !(d.isTablet() || d.isDesktop())
                || form.getWidth() < CN.convertToPixels(110);
    }

    void incoming(Participant from, String text) {
        // before the chat is ready the account is replaying the stored
        // history, which the user has already seen; counting it would badge
        // every old reply. A reply that lands inside that first load is shown
        // in the history when the chat opens.
        if (open || chat == null || !chat.isReady() || text == null || text.length() == 0) {
            return;
        }
        unread++;
        bubble.setBadgeText(unread > 9 ? "9+" : String.valueOf(unread));
        showPreview(from == null ? config.getAppName() : from.getDisplayName(), text);
        if (layer != null) {
            layer.revalidateLater();
        }
    }

    private void showPreview(String from, String text) {
        if (layer == null) {
            return;
        }
        hidePreview();
        preview = new Container(BoxLayout.y());
        if (SupportUi.use(preview, "SupportPreview", "Container")) {
            Style s = preview.getAllStyles();
            s.setBgColor(SupportUi.surface());
            s.setBgTransparency(255);
            s.setBorder(RoundRectBorder.create().cornerRadius(2.5f).shadowOpacity(70).shadowBlur(3)
                    .shadowSpread(1f));
            s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            s.setPadding(2, 2, 3, 3);
        }
        Label name = new Label(from);
        name.getAllStyles().setFgColor(SupportUi.muted());
        name.getAllStyles().setFont(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD,
                Font.SIZE_SMALL));
        preview.add(name);
        // the layer has no width before the form's first layout; fall back to
        // the display so a reply arriving right after install still wraps
        int avail = layer.getWidth() > 0 ? layer.getWidth() : Display.getInstance().getDisplayWidth();
        int width = Math.max(CN.convertToPixels(30), Math.min(CN.convertToPixels(70),
                avail - CN.convertToPixels(BUBBLE_MM + GAP_MM * 4)));
        Font f = Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL);
        // wrapped here rather than by a SpanLabel, whose height a layered
        // layout cannot know before it has a width
        for (String line : wrap(text, f, width - CN.convertToPixels(8), 3)) {
            Label l = new Label(line);
            l.getAllStyles().setFgColor(SupportUi.ink());
            l.getAllStyles().setFont(f);
            l.getAllStyles().setPadding(0, 0, 0, 0);
            preview.add(l);
        }
        // a lead button makes the whole card one tap target; a listener on the
        // container never fires, because the labels inside take the event
        Button tap = new Button();
        tap.setUIID("Container");
        tap.setAccessibilityText(SupportUi.t("support.launcher.openChat", "Open chat"));
        tap.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                open();
            }
        });
        tap.setHidden(true);
        preview.add(tap);
        preview.setLeadComponent(tap);
        preview.setPreferredW(width);
        layer.add(preview);
        ((LayeredLayout) layer.getLayout()).setInsets(preview, "auto " + (BUBBLE_MM + GAP_MM * 2)
                + "mm " + GAP_MM + "mm auto");
        previewTimer = UITimer.timer(8000, false, form, new Runnable() {
            @Override
            public void run() {
                hidePreview();
            }
        });
    }

    /// Up to `maxLines` lines of `text` no wider than `width`, the last one
    /// ending in an ellipsis when the text does not fit.
    static List<String> wrap(String text, Font f, int width, int maxLines) {
        List<String> out = new java.util.ArrayList<String>();
        String rest = text.replace('\n', ' ').trim();
        while (rest.length() > 0 && out.size() < maxLines) {
            int end = rest.length();
            while (end > 1 && f.stringWidth(rest.substring(0, end)) > width) {
                int space = rest.lastIndexOf(' ', end - 1);
                end = space > 0 ? space : end - 1;
            }
            String line = rest.substring(0, end).trim();
            rest = rest.substring(end).trim();
            if (out.size() == maxLines - 1 && rest.length() > 0) {
                while (line.length() > 1 && f.stringWidth(line + "...") > width) {
                    line = line.substring(0, line.length() - 1);
                }
                line = line + "...";
                rest = "";
            }
            out.add(line);
        }
        return out;
    }

    private void hidePreview() {
        if (previewTimer != null) {
            previewTimer.cancel();
            previewTimer = null; // NOPMD LateCallback - the next preview hides this one first
        }
        if (preview != null && preview.getParent() != null) {
            Container p = preview.getParent();
            p.removeComponent(preview);
            p.revalidateLater();
        }
        preview = null; // NOPMD LateCallback - the next preview hides this one first
    }

    private void styleBubble() {
        // an explicit colour wins over the theme
        if (SupportUi.use(bubble, "SupportLauncherBubble", "Button") || color != -1) {
            Style s = bubble.getAllStyles();
            s.setBorder(RoundBorder.create().color(color != -1 ? color : SupportUi.brand()).shadowOpacity(80)
                    .shadowBlur(3).shadowSpread(1, true));
            s.setBgTransparency(0);
            s.setFgColor(0xffffff);
            s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            s.setPadding(3, 3, 3, 3);
            s.setMargin(0, 0, 0, 0);
        }
        FontImage.setMaterialIcon(bubble, open ? FontImage.MATERIAL_CLOSE : FontImage.MATERIAL_CHAT, 5);
        bubble.setAccessibilityText(open ? SupportUi.t("support.launcher.closeSupport", "Close the support chat")
                : SupportUi.t("support.launcher.openSupport", "Open the support chat"));
        bubble.setPreferredW(CN.convertToPixels(BUBBLE_MM));
        bubble.setPreferredH(CN.convertToPixels(BUBBLE_MM));
    }
}
