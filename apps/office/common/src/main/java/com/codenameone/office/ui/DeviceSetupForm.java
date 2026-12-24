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
package com.codenameone.office.ui;


import com.codename1.components.InfiniteProgress;
import com.codename1.components.SpanLabel;
import com.codename1.io.Log;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.UITimer;
import com.codenameone.office.server.ServerStorageProvider;

import java.io.IOException;

/// The account-device steps after a sign-in, as a page: the account's first device shows its
/// recovery key once, a device the account does not vouch for yet shows its code and waits for
/// another to approve it (or takes the recovery key), and a trusted device is asked to approve
/// one that waits, or to turn it down.
///
/// They were dialogs. The recovery key was typed into one, under the keyboard on a phone; the
/// confirming button stood on the left on iOS; the key, shown once, could not be copied and
/// wrapped in the middle of a group; and "Done" left a waiting device unapproved without
/// saying so. Shown after the sign-in page and when a signed-in app starts, whichever finds a
/// step to take; with none, it carries straight on.
public final class DeviceSetupForm {
    // how often a waiting device asks whether another one approved it
    static final int POLL_MILLIS = 3000;

    private final ServerStorageProvider provider;
    private final Runnable then;
    private final Container column = new Container(BoxLayout.y());
    private final SpanLabel problem = new SpanLabel("");
    private Form form;
    private Label heading;
    // a request the person made is out: an accessibility or agent "activate" reaches a button
    // while one is, so the page refuses a second itself
    private boolean busy;
    // the waiting page's own look at the account is out
    private boolean checking;
    // a recovery key typed while that look was out, used once it is back: the two must not
    // interleave, since both change the account's chain this device holds
    private String queued;
    private boolean done;
    // the waiting page's spinner row, and what replaces it once the request is gone
    private Container waits;
    private Container turnedDown;
    private SpanLabel turnedDownText;
    // this device's request is no longer the account's: nothing approves it until it asks again
    private boolean declined;

    // the waiting device's code this run last asked about, on either way to the page: the
    // app's own look for waiting devices does not ask about it again ([#wasAsked(String)])
    private static String lastAsked;
    // what the last page announced as it opened; EDT only, like the rest of the page
    private static String lastArrival;

    private DeviceSetupForm(ServerStorageProvider provider, Runnable then) {
        this.provider = provider;
        this.then = then;
        problem.setName("device.problem");
        problem.setTextUIID("AccountProblem");
        problem.setHidden(true);
    }

    /// Takes the step this device has after a sign-in, if it has one, and then runs `then`,
    /// once. With no step to take -- a trusted device nobody waits on, or no end-to-end keys
    /// at all -- `then` runs before this returns.
    public static void show(ServerStorageProvider provider, Runnable then) {
        new DeviceSetupForm(provider, then).start();
    }

    /// Asks this trusted device to approve the device of its account that waits under
    /// `code` ([ServerStorageProvider#pendingDeviceCode()]), on the page a start shows, and
    /// runs `then` once the person approved it, turned it down or left it undecided. For a
    /// device that signs in while this one is already open: on a desktop, or a phone that
    /// kept the app, nothing else would ask before the next start.
    public static void askToApprove(ServerStorageProvider provider, String code, Runnable then) {
        new DeviceSetupForm(provider, then).approve(code);
    }

    /// Whether this run already asked about the device waiting under `code`: the person
    /// approved it, turned it down or left it undecided, and a request left undecided is
    /// asked about again at the next start, not every few seconds.
    public static boolean wasAsked(String code) {
        return code != null && code.equals(lastAsked);
    }

    /// What the last page said to a screen reader as it opened.
    ///
    /// #### Returns
    ///
    /// the announcement, or null before any page opened in this run
    public static String arrival() {
        return lastArrival;
    }

    private static void arrived(String spoken) {
        lastArrival = spoken;
    }

    private static void asked(String code) {
        lastAsked = code;
    }

    private void start() {
        try {
            int state = provider.deviceSetup();
            if (state == ServerStorageProvider.DEVICE_FIRST) {
                String key = provider.createRecoveryKey();
                if (key != null) {
                    recoveryKey(key);
                    return;
                }
            } else if (state == ServerStorageProvider.DEVICE_WAITING) {
                waiting();
                return;
            } else if (state == ServerStorageProvider.DEVICE_TRUSTED) {
                String code = provider.pendingDeviceCode();
                if (code != null) {
                    approve(code);
                    return;
                }
            }
        } catch (IOException e) {
            // the server could not be asked: nothing to show now, and the next start asks again
            Log.e(e);
        }
        finish();
    }

    // The account's first device: the key that approves a new device once every other is
    // lost. Shown in groups split by spaces, so a narrow screen wraps it between groups and
    // never inside one, and copied whole, as the key is written.
    private void recoveryKey(final String key) {
        Container card = open("Recovery key", this::finish);
        Label title = title("Save your recovery key", FontImage.MATERIAL_VPN_KEY);
        SpanLabel why = new SpanLabel("If you lose every device you use Quantum Office on, this key "
                + "approves a new one so it can open your encrypted documents. It is shown only now and kept "
                + "nowhere, so write it down or put it in your password manager.");
        SpanLabel shown = new SpanLabel(key.replace('-', ' '));
        shown.setName("device.recoveryKey");
        shown.setTextUIID("RecoveryKey");
        final Button copy = new Button("Copy key");
        copy.setMaterialIcon(FontImage.MATERIAL_CONTENT_COPY);
        copy.setName("device.copy");
        copy.addActionListener(e -> {
            Display.getInstance().copyToClipboard(key);
            copy.setText("Copied");
            SignInForm.relayout(form);
            CN.announceForAccessibility(copy, "Recovery key copied");
        });
        Button saved = primary("I saved it", "device.continue");
        saved.addActionListener(e -> finish());
        card.add(title).add(why).add(shown).add(copy).add(saved);
        reveal(title);
    }

    // A device the account does not vouch for yet. It carries on by itself once another
    // device approves it, or at once with the recovery key typed on this page. "Not now"
    // looks once more before it leaves, and the page has already said what leaving means.
    private void waiting() {
        Container card = open("Approve this device", this::notNow);
        // not the page's title again: this card is one of two ways in, beside "Lost your other devices?"
        Label title = title("On another device", FontImage.MATERIAL_PHONELINK_LOCK);
        SpanLabel how = new SpanLabel("Open Quantum Office on a device already signed in to your account. "
                + "It asks you to approve a new device: approve it there if it shows this code.");
        Label code = new Label(grouped(provider.ownApprovalCode()), "ApprovalCode");
        code.setName("device.code");
        waits = new Container(new BorderLayout());
        waits.setName("device.waiting");
        waits.add(BorderLayout.WEST, new InfiniteProgress());
        waits.add(BorderLayout.CENTER, new SpanLabel("Waiting for approval. Until then this device cannot "
                + "open your encrypted documents."));
        turnedDown = new Container(BoxLayout.y());
        turnedDown.setName("device.turnedDown");
        turnedDownText = new SpanLabel(TURNED_DOWN);
        Button again = primary("Ask again", "device.askAgain");
        again.addActionListener(e -> askAgain());
        turnedDown.add(turnedDownText).add(again);
        turnedDown.setHidden(true);
        Button later = new Button("Not now");
        later.setName("device.later");
        later.addActionListener(e -> notNow());
        card.add(title).add(how).add(code).add(waits).add(turnedDown).add(later);

        Container lost = card();
        Label lostTitle = new Label("Lost your other devices?", "CardTitle");
        SpanLabel what = new SpanLabel("Type the recovery key you saved when you created your account.");
        Label label = new Label("Recovery key", "FieldLabel");
        final TextField typed = new TextField("", "64 letters and digits", 40,
                TextArea.ANY | TextArea.NON_PREDICTIVE);
        typed.setName("device.recoveryField");
        typed.setLabelForComponent(label);
        final Button use = primary("Approve with recovery key", "device.useRecovery");
        use.addActionListener(e -> useRecoveryKey(typed.getText()));
        typed.setDoneListener(e -> useRecoveryKey(typed.getText()));
        lost.add(lostTitle).add(what).add(label).add(typed).add(problem).add(use);
        // the look waits for a request, so it runs after the animation pass, not inside it
        UITimer.timer(POLL_MILLIS, true, form, () -> CN.callSerially(this::check));
        // the card's title alone ("On another device") says where, not what: say the page's task, and
        // the code, which someone who cannot see the screen needs to compare with the other device
        reveal(title, "Approve this device on another device signed in to your account, if it shows the code "
                + grouped(provider.ownApprovalCode()));
    }

    // A trusted device, and another of the account waits for it. Approving compares the code
    // the server holds now, so a device that signed in again meanwhile is not approved on
    // the old one. "Not mine" turns it down; Back leaves it to be decided at the next start.
    private void approve(String first) {
        Container card = open("New device", this::finish);
        Label title = title("Approve a new device", FontImage.MATERIAL_DEVICES);
        SpanLabel who = new SpanLabel("A new device signed in to your account. Approve it only if it is "
                + "yours and shows this code:");
        final Label code = new Label(grouped(first), "ApprovalCode");
        code.setName("device.code");
        SpanLabel means = new SpanLabel("An approved device can open your encrypted documents. One you do "
                + "not approve cannot.");
        asked(first);
        final String[] shown = {first};
        final Button yes = primary("Approve", "device.approve");
        yes.addActionListener(e -> {
            if (busy || done) {
                return;
            }
            busy = true;
            try {
                if (provider.approvePendingDevice(shown[0])) {
                    handOver();
                    return;
                }
                String now = provider.pendingDeviceCode();
                if (now == null) {
                    yes.setEnabled(false);
                    fail("That device is no longer waiting to be approved.");
                } else {
                    shown[0] = now;
                    asked(now);
                    code.setText(grouped(now));
                    fail("The waiting device shows a new code now. Compare it again before you approve it.");
                }
            } catch (IOException ex) {
                fail(UNREACHABLE);
            } finally {
                busy = false;
            }
        });
        Button no = new Button("Not mine");
        no.setName("device.decline");
        no.addActionListener(e -> decline(shown[0]));
        card.add(title).add(who).add(code).add(means).add(problem).add(yes).add(no);
        reveal(title);
    }

    private static final String UNREACHABLE = "The server could not be reached. Check the connection "
            + "and try again.";

    private static final String TURNED_DOWN = "This device is not waiting for approval any more: a device "
            + "already signed in to your account turned it down.";

    // A document key is wrapped for each device apart, so the device just approved opens
    // nothing written before it until a device that can gives it the keys. That happens
    // here, and says so when some could not be handed over.
    private void handOver() {
        int failed;
        try {
            failed = provider.handOverDocuments();
        } catch (IOException ex) {
            failed = -1;
        }
        if (failed == 0) {
            approved("The new device is approved");
            return;
        }
        column.removeAll();
        Container card = card();
        SignInForm.spaceAbove(card, 4);
        Label title = title("The new device is approved", FontImage.MATERIAL_DEVICES);
        SpanLabel what = new SpanLabel(failed < 0
                ? "Your encrypted documents could not be handed to it yet: the server could not be reached."
                : (failed == 1 ? "One of your encrypted documents" : failed + " of your encrypted documents")
                + " could not be handed to it yet. Each is handed over the next time a device that can "
                + "open it opens it.");
        what.setName("device.handOver");
        Button again = primary("Try again", "device.handOverAgain");
        again.addActionListener(e -> {
            if (busy || done) {
                return;
            }
            busy = true;
            try {
                handOver();
            } finally {
                busy = false;
            }
        });
        Button fine = new Button("Done");
        fine.setName("device.handOverDone");
        fine.addActionListener(e -> finish());
        card.add(title).add(what).add(again).add(fine);
        reveal(title);
    }

    private void decline(String code) {
        if (busy || done) {
            return;
        }
        busy = true;
        try {
            provider.declinePendingDevice(code);
            CN.announceForAccessibility(heading, "The new device was not approved");
            finish();
        } catch (IOException e) {
            fail(UNREACHABLE);
        } finally {
            busy = false;
        }
    }

    // the request is gone, so the spinner would wait for good: say so, and offer to ask again
    private void turnedDown() {
        declined = true;
        turnedDownText.setText(TURNED_DOWN);
        waits.setHidden(true);
        turnedDown.setHidden(false);
        SignInForm.relayout(form);
        CN.announceForAccessibility(turnedDownText, TURNED_DOWN);
    }

    private void askAgain() {
        if (busy || done) {
            return;
        }
        busy = true;
        try {
            provider.askAgain();
            declined = false;
            turnedDown.setHidden(true);
            waits.setHidden(false);
            SignInForm.relayout(form);
            CN.announceForAccessibility(heading, "Asked again. Approve it on the other device if it shows "
                    + "the same code");
        } catch (IOException e) {
            turnedDownText.setText(UNREACHABLE);
            SignInForm.relayout(form);
            CN.announceForAccessibility(turnedDownText, UNREACHABLE);
        } finally {
            busy = false;
        }
    }

    private void useRecoveryKey(String typed) {
        if (busy || done) {
            return;
        }
        if (checking) {
            queued = typed;
            return;
        }
        busy = true;
        try {
            if (provider.useRecoveryKey(typed)) {
                approved("This device is approved");
                return;
            }
            fail("That is not this account's recovery key. Check it and type it again.");
        } catch (IOException e) {
            fail(UNREACHABLE);
        } finally {
            busy = false;
        }
    }

    // asked again while waiting: deviceSetup re-reads the account's chain
    private void check() {
        if (checking || busy || done || declined) {
            return;
        }
        checking = true;
        try {
            if (provider.deviceSetup() != ServerStorageProvider.DEVICE_WAITING) {
                approved("This device is approved");
            } else if (!provider.ownRequestStands()) {
                turnedDown();
            }
        } catch (IOException e) {
            // offline for now; the next check asks again
            Log.p("device approval check: " + e.getMessage(), Log.DEBUG);
        } finally {
            checking = false;
        }
        if (queued != null) {
            String typed = queued;
            queued = null;
            useRecoveryKey(typed);
        }
    }

    private void notNow() {
        check();
        finish();
    }

    private void approved(String message) {
        CN.announceForAccessibility(heading, message);
        finish();
    }

    private void fail(String message) {
        problem.setText(message);
        problem.setHidden(false);
        SignInForm.relayout(form);
        CN.announceForAccessibility(problem, message);
    }

    private void finish() {
        if (done) {
            return;
        }
        done = true;
        then.run();
    }

    // the page, its first card, and Back as the page's way onward: every step here can be
    // left, and none leads back to a sign-in whose work is done
    private Container open(String title, final Runnable back) {
        form = SignInForm.page(title, column);
        form.getToolbar().setBackCommand("Back", e -> back.run());
        Container first = card();
        // the theme spaces a card from an intro over it, and these have none
        SignInForm.spaceAbove(first, 4);
        return first;
    }

    private Container card() {
        Container c = new Container(BoxLayout.y());
        c.setUIID("PageCard");
        column.add(c);
        return c;
    }

    private static Label title(String text, char icon) {
        Label t = new Label(text, "CardTitle");
        t.setMaterialIcon(icon);
        // a Label's default gap is two pixels, which on a phone puts the icon against the text
        t.setGap(Shell.mm(1.5f));
        t.setName("device.title");
        return t;
    }

    private static Button primary(String text, String name) {
        Button b = new Button(text, "RaisedButton");
        b.setName(name);
        SignInForm.spaceAbove(b, 2.5f);
        return b;
    }

    private void reveal(Label title) {
        reveal(title, title.getText());
    }

    private void reveal(Label title, String spoken) {
        heading = title;
        form.show();
        SignInForm.relayout(form);
        arrived(spoken);
        CN.announceForAccessibility(title, spoken);
    }

    // "123456" as "123 456", the way the other device shows it too
    static String grouped(String code) {
        if (code == null || code.length() != 6) {
            return code == null ? "" : code;
        }
        return code.substring(0, 3) + " " + code.substring(3);
    }
}
