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
package com.codenameone.office.server;

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.components.InfiniteProgress;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.Presence;
import com.codenameone.office.sync.CollabSession;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Editing a server document live, the way people expect from an online office:
/// everyone's edits appear as they type, who else is in the document shows at the
/// top, their carets show in the text, and a status says whether every edit is safe
/// on the server.
///
/// No edit is ever dropped. Every one is written to the device before it is sent
/// and stays there until the server confirms it stored it (the relay's `ack`).
/// The editor is blocked only while it would be unsafe to type: until the document
/// has caught up with the server on opening, while it catches up again after a
/// reconnect, while waiting for the owner to open a document nobody has opened yet,
/// and when leaving with edits the server has not confirmed. Typing offline is
/// never blocked: those edits wait in the device log.
public final class LiveEditing implements RelayTransport.Listener {
    /// What the live bar says while the person may only view the document.
    public static final String VIEW_ONLY = "View only";
    /// Why a command that would change the document does not run for them.
    public static final String VIEW_ONLY_REASON = "You can view this document. Ask its owner to let you edit it.";
    private static final int[] COLORS = {0x1a73e8, 0xd93025, 0x188038, 0xe37400, 0x9334e6, 0x007b83, 0xc5221f};

    private final Form form;
    private final PartEditor editor;
    private final Label status = new Label("Connecting...");
    // the channel is paused because the account is full
    private boolean storageFull;
    // centred in the bar, beside the status, not at its top
    private final Container people = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
    private final Map<String, Map<String, Object>> others = new LinkedHashMap<String, Map<String, Object>>();
    private final CollabSession[] session; //NOPMD UnusedPrivateField - written through the array in joined
    private RelayTransport relay;
    private Presence presence;
    private Dialog blocker;
    private Label blockerText;
    private int unsaved;
    private boolean everLive;
    private UITimer presenceTimer;
    private boolean presenceDirty;
    private Runnable onEnded;
    private com.codename1.util.SuccessCallback<String> onRetitled;
    private com.codename1.util.SuccessCallback<Boolean> onViewOnly;
    private Runnable onReopen;
    private boolean viewOnly;
    private Runnable saveCopy;
    private boolean leaveAnyway;
    private java.util.Timer leaving;
    private SnapshotWriteBack writeBack;
    private UITimer writeBackTimer;

    /// Live editing for an open editor.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `slot`: where the connection state and the people editing are shown
    /// - `editor`: the editor
    /// - `session`: where the session is put once it starts
    public LiveEditing(Form form, Container slot, PartEditor editor, CollabSession[] session) {
        this.form = form;
        this.editor = editor;
        this.session = session;
        Container bar = new Container(new BorderLayout());
        bar.setUIID("LiveBar");
        status.setUIID("LiveStatus");
        // "Not syncing: storage full" leads to the guide
        status.addPointerReleasedListener(e -> {
            if (storageFull) {
                StoragePage.showFull();
            }
        });
        // the status takes what the avatars leave and shortens with an ellipsis: at the bar's
        // two ends, given less than the width it asked for, the avatars covered it
        status.setEndsWith3Points(true);
        bar.add(BorderLayout.CENTER, status);
        bar.add(BorderLayout.EAST, people);
        slot.add(bar);
    }

    /// Starts the relay.
    ///
    /// #### Parameters
    ///
    /// - `r`: the relay, created with this object as its listener
    public void start(RelayTransport r) {
        relay = r;
        block("Opening the latest version...");
        r.start();
    }

    /// What runs after the server took this person's access away (or the document was
    /// deleted) and the copy was offered. Signing out does not run it: the edits wait on
    /// the device for the next sign-in.
    ///
    /// #### Parameters
    ///
    /// - `r`: the callback
    public void setOnEnded(Runnable r) {
        onEnded = r;
    }

    /// What "Save a copy" does when the server no longer takes this person's edits:
    /// saves the document as it is on this device somewhere else.
    ///
    /// #### Parameters
    ///
    /// - `r`: the callback
    public void setOnSaveCopy(Runnable r) {
        saveCopy = r;
    }

    /// Writes the document back as the server's content while the session runs and as
    /// it is left: set for the owner of an end-to-end encrypted document, which the
    /// server cannot fold itself (see [SnapshotWriteBack]).
    ///
    /// #### Parameters
    ///
    /// - `w`: the write-back, or null for none
    public void setWriteBack(SnapshotWriteBack w) {
        writeBack = w;
    }

    // writes back only what the server already holds: an edit still on its way could be
    // refused, and the sealed copy would then hold something the session does not
    private void writeBackNow() {
        CollabSession s = session[0];
        if (writeBack != null && s != null && unsaved == 0) {
            writeBack.writeIfChanged(s.getDocument());
        }
    }

    @Override
    public void joined(CollabSession s, String role) {
        session[0] = s;
        applyRole(role, true);
        if (writeBack != null && writeBackTimer == null) {
            writeBackTimer = UITimer.timer(SnapshotWriteBack.INTERVAL, true, form, this::writeBackNow);
        }
        presence = editor.presence(s.getDocument(), "root/");
        if (presence != null) {
            presence.setOnLocalChange(() -> presenceDirty = true);
            // at most a few frames a second, whatever the caret does
            final Presence mine = presence;
            presenceTimer = UITimer.timer(250, true, form, () -> {
                RelayTransport r = relay;
                if (presenceDirty && r != null) {
                    presenceDirty = false;
                    r.sendPresence(mine.local());
                }
            });
            presenceDirty = true;
        }
    }

    /// What runs when somebody renames the document while it is open here: the server
    /// sends the title it now stores, sealed for an end-to-end document.
    ///
    /// #### Parameters
    ///
    /// - `r`: given the stored title
    public void setOnRetitled(com.codename1.util.SuccessCallback<String> r) {
        onRetitled = r;
    }

    @Override
    public void presence(Map<String, Object> frame) {
        Object type = frame.get("type");
        if ("title".equals(type)) {
            // the document's, not a person's: no avatar
            Object t = frame.get("title");
            if (t instanceof String && onRetitled != null) {
                onRetitled.onSucess((String) t);
            }
            return;
        }
        if ("peers".equals(type)) {
            others.clear();
            Object users = frame.get("users");
            if (users instanceof List) {
                for (Object u : (List<?>) users) {
                    if (u instanceof String) {
                        others.put((String) u, new LinkedHashMap<String, Object>());
                    }
                }
            }
            // a newcomer, or everyone after a reconnect, needs to know where this person is
            presenceDirty = true;
        } else {
            Object u = frame.get("user");
            if (!(u instanceof String)) {
                return;
            }
            if ("leave".equals(type)) {
                others.remove(u);
            } else if ("join".equals(type)) {
                others.put((String) u, new LinkedHashMap<String, Object>());
                presenceDirty = true;
            } else {
                others.put((String) u, frame);
            }
        }
        refreshPeople();
    }

    private void refreshPeople() {
        people.removeAll();
        List<Presence.Remote> remotes = new ArrayList<Presence.Remote>();
        for (Map.Entry<String, Map<String, Object>> e : others.entrySet()) {
            int color = colorOf(e.getKey());
            Label avatar = new Label(initial(e.getKey()));
            avatar.setUIID("LiveAvatar");
            avatar.getAllStyles().setBgColor(color);
            avatar.getAllStyles().setBgTransparency(255);
            avatar.getAllStyles().setFgColor(0xffffff);
            // an initial on a colour says nothing to a screen reader, and a person cannot tell
            // their own other device from someone else with the same initial
            String who = describe(e.getKey(), OfficeServer.user(), OfficeServer.accountName());
            avatar.setAccessibilityText(who);
            avatar.setTooltip(who);
            people.add(avatar);
            remotes.add(new Presence.Remote(e.getKey(), color, e.getValue()));
        }
        if (presence != null) {
            presence.show(remotes);
        }
        form.revalidateLater();
    }

    /// A color per person that is the same on every device.
    static int colorOf(String user) {
        int h = 0;
        for (int i = 0; i < user.length(); i++) {
            h = h * 31 + user.charAt(i);
        }
        return COLORS[(h & 0x7fffffff) % COLORS.length];
    }

    /// What an avatar says: who is editing, or that it is the person themselves on another
    /// device (the relay names every connection by its account).
    ///
    /// #### Parameters
    ///
    /// - `peer`: the account the relay named
    /// - `user`: this device's account as it signed in, or null
    /// - `account`: this device's account as the server names it, or null
    ///
    /// #### Returns
    ///
    /// the words for the avatar
    static String describe(String peer, String user, String account) {
        if (peer.equalsIgnoreCase(user) || peer.equalsIgnoreCase(account)) {
            return "You, on another device";
        }
        return peer + " is editing";
    }

    private static String initial(String user) {
        char c = user.length() == 0 ? '?' : user.charAt(0);
        if (c >= 'a' && c <= 'z') {
            c = (char) (c - 'a' + 'A');
        }
        return String.valueOf(c);
    }

    @Override
    public void ended(int code) {
        unblock();
        if (code == 4403) {
            status.setText("No longer shared with you");
            // the page would stay editable, and whatever was typed into it reached nobody:
            // say so plainly, offer the copy, and close it
            String lost = unsaved > 0 ? " " + unsaved + " edit(s) did not reach the server." : "";
            boolean copy = Dialog.show("No longer shared", "You can no longer open this document: it was "
                    + "deleted, or it is no longer shared with you." + lost + " Save a copy on this device to "
                    + "keep it as it is here.", saveCopy == null ? "Close" : "Save a copy",
                    saveCopy == null ? null : "Close");
            if (copy && saveCopy != null) {
                saveCopy.run();
            }
            if (onEnded != null) {
                onEnded.run();
            }
            return;
        }
        status.setText("Signed out");
        if (unsaved > 0) {
            boolean copy = Dialog.show("Edits kept on this device", unsaved + " edit(s) could not reach the "
                    + "server. They are kept on this device and sent when you open this document with access "
                    + "again. You can also save a copy on this device now.", saveCopy == null ? "OK" : "Save a copy",
                    saveCopy == null ? null : "Not now");
            if (copy && saveCopy != null) {
                saveCopy.run();
            }
        }
    }

    @Override
    public void state(String state) {
        storageFull = false;
        if ("live".equals(state)) {
            everLive = true;
            unblock();
            showSaved();
        } else if (RelayTransport.REOPEN.equals(state)) {
            unblock();
            Dialog.show("You can edit this document now", "Its owner let you edit it. It opens again with the "
                    + "latest version; what was typed while you could only view was not kept.", "OK", null);
            Runnable again = onReopen == null ? onEnded : onReopen;
            if (again != null) {
                again.run();
            }
        } else if ("waiting".equals(state)) {
            block("Waiting for the owner to open this document...");
        } else if ("syncing".equals(state) && everLive) {
            block("Reconnecting...");
        } else if (RelayTransport.STORAGE_FULL_STATE.equals(state)) {
            // editing goes on: the edits wait on the device until there is room
            unblock();
            storageFull = true;
            status.setText(StorageText.NOT_SYNCING);
            status.getParent().revalidateLater();
            CN.announceForAccessibility(status, StorageText.NOT_SYNCING + ". " + StorageText.KEPT
                    + " Tap for help.");
            return;
        } else if ("offline".equals(state)) {
            // offline editing goes on: the edits wait on the device
            if (everLive) {
                unblock();
            }
            status.setText(unsaved > 0 ? "Offline - " + unsaved + " edit(s) on this device" : "Offline");
            status.getParent().revalidateLater();
        }
    }

    @Override
    public void unsaved(int count) {
        unsaved = count;
        showSaved();
        // leaving finishes on its own timer once this reaches zero
    }

    @Override
    public void roleChanged(String role) {
        applyRole(role, false);
    }

    private void applyRole(String role, boolean first) {
        boolean v = "reader".equals(role);
        if (v == viewOnly && !first) {
            return;
        }
        viewOnly = v;
        if (onViewOnly != null) {
            onViewOnly.onSucess(Boolean.valueOf(v));
        }
        showSaved();
    }

    /// What runs when this person's access is known, and again whenever the owner changes it
    /// while the document is open: true while they may only view.
    ///
    /// #### Parameters
    ///
    /// - `r`: the callback
    public void setOnViewOnly(com.codename1.util.SuccessCallback<Boolean> r) {
        onViewOnly = r;
    }

    /// What opens the document again from the server: the person was made an editor after
    /// edits were made here while they could only view, and those must never be sent.
    ///
    /// #### Parameters
    ///
    /// - `r`: the callback
    public void setOnReopen(Runnable r) {
        onReopen = r;
    }

    /// Whether the person may only view the document.
    ///
    /// #### Returns
    ///
    /// true while they may only view
    public boolean isViewOnly() {
        return viewOnly;
    }

    private void showSaved() {
        if (viewOnly && relay != null && "live".equals(relay.getState())) {
            // nothing of theirs is sent, so nothing is ever saving
            status.setText(VIEW_ONLY);
            status.getParent().revalidateLater();
            return;
        }
        if (relay != null && "live".equals(relay.getState())) {
            status.setText(unsaved == 0 ? "All changes saved" : "Saving...");
            status.getParent().revalidateLater();
        }
    }

    /// Called as the editor is left: waits, blocked, until the server has every edit,
    /// then runs `done`. The person may choose to leave anyway; the edits are then kept
    /// on the device and sent the next time the document is opened.
    ///
    /// #### Parameters
    ///
    /// - `done`: what leaving does
    public void leave(final Runnable done) {
        // a viewer's edits are never sent, so leaving never waits on them
        if (viewOnly || unsaved == 0 || relay == null || !"live".equals(relay.getState())) {
            // what a viewer's copy holds unsent is what opening it created, not their edits
            if (unsaved > 0 && !viewOnly) {
                Dialog.show("Edits kept on this device", unsaved + " edit(s) have not reached the server yet. "
                        + "They are kept on this device and sent the next time you open this document.",
                        "OK", null);
            }
            finish(done);
            return;
        }
        block("Saving your changes...");
        leaveAnyway = false;
        // not a UITimer: those tick only while their form is current, and the blocking
        // dialog is current now
        leaving = CN.setInterval(200, () -> CN.callSerially(() -> {
            if (leaving == null) {
                return;
            }
            RelayTransport r = relay;
            if (unsaved == 0 || leaveAnyway || r == null || !"live".equals(r.getState())) {
                leaving.cancel();
                leaving = null;
                unblock();
                if (unsaved > 0) {
                    Dialog.show("Edits kept on this device", unsaved + " edit(s) have not reached the server "
                            + "yet. They are kept on this device and sent the next time you open this document.",
                            "OK", null);
                }
                finish(done);
            }
        }));
    }

    private boolean finished;

    private void finish(Runnable done) {
        if (finished) {
            return;
        }
        finished = true;
        if (presenceTimer != null) {
            presenceTimer.cancel();
        }
        if (writeBackTimer != null) {
            writeBackTimer.cancel();
        }
        writeBackNow();
        if (relay != null) {
            relay.stop();
        }
        done.run();
    }

    private void block(String why) {
        if (blocker != null) {
            blockerText.setText(why);
            return;
        }
        // the editor underneath takes no input while this is up
        blocker = new Dialog("");
        blocker.setLayout(BoxLayout.y());
        blocker.add(new InfiniteProgress());
        blockerText = new Label(why);
        blocker.add(blockerText);
        if ("Saving your changes...".equals(why)) {
            Button anyway = new Button("Leave and keep them on this device");
            // the edits stay in the device log either way; this only stops waiting
            anyway.addActionListener(e -> leaveAnyway = true);
            blocker.add(anyway);
        }
        blocker.setDisposeWhenPointerOutOfBounds(false);
        final Dialog d = blocker;
        CN.callSerially(() -> {
            if (blocker == d) { //NOPMD CompareObjectsWithEquals - the same dialog, not an equal one
                d.showModeless();
            }
        });
    }

    private void unblock() {
        if (blocker != null) {
            Dialog d = blocker;
            blocker = null;
            d.dispose();
        }
    }

    /// The status line, for tests.
    Component getStatus() {
        return status;
    }

    /// Everyone else in the document and their latest presence frame, for tests.
    Map<String, Map<String, Object>> getOthers() {
        return new LinkedHashMap<String, Map<String, Object>>(others);
    }
}
