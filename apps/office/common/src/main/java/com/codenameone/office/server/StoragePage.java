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

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.api.StorageApi;
import com.codenameone.office.api.StorageBackendDto;
import com.codenameone.office.api.StoragePlanDto;
import com.codenameone.office.ui.SignInForm;

/// The storage pages: how much of the account is used and who pays for it, how to get
/// more, and the guide shown when a write finds the account full. Each is a page of its
/// own rather than a dialog, which a phone's keyboard squashes.
public final class StoragePage {
    /// The page title of the storage page.
    public static final String TITLE = "Storage";
    /// The page title of the guide shown when the account is full.
    public static final String FULL_TITLE = "Storage full";

    private static Runnable connectFlow;
    private static Runnable files;
    private static Runnable trash;
    // the guide was shown since there last was room; autosaves then say it in the status only
    private static boolean guided;

    private StoragePage() {
    }

    /// Replaces what "Connect your own storage" opens. Until the walkthrough is set here,
    /// the row opens a page that says the step is coming and lists the providers.
    ///
    /// #### Parameters
    ///
    /// - `flow`: opens the connect walkthrough, or null for the placeholder page
    public static void setConnectFlow(Runnable flow) {
        connectFlow = flow;
    }

    /// Where "Free up space" leads.
    ///
    /// #### Parameters
    ///
    /// - `fileList`: shows the person's files
    /// - `trashView`: shows the trash, or null when there is none
    public static void setPlaces(Runnable fileList, Runnable trashView) {
        files = fileList;
        trash = trashView;
    }

    /// Loads the account's plan from the server and shows the storage page.
    public static void show() {
        StorageApi api = OfficeServer.storageApi();
        if (api == null) {
            build(null).show();
            return;
        }
        api.storage(r -> {
            int code = r == null ? 0 : r.getResponseCode();
            final StoragePlanDto p = code >= 200 && code < 300 ? r.getResponseData() : null;
            api.backend(br -> CN.callSerially(() -> {
                int bc = br == null ? 0 : br.getResponseCode();
                StorageBackendDto b = bc >= 200 && bc < 300 ? br.getResponseData() : null;
                Form f = build(p, b);
                f.show();
                if (p != null && (p.quotaBytes() < 0 || p.usedBytes() < p.quotaBytes())) {
                    // room again: whatever waited for it goes up now
                    StorageSpace.freed();
                }
            }));
        });
    }

    /// Where the files are kept, in words: the person's own bucket or Quantum Office.
    ///
    /// #### Parameters
    ///
    /// - `b`: the backend, or null when the server did not say
    ///
    /// #### Returns
    ///
    /// the sentence, or null when it is not known
    static String storedIn(StorageBackendDto b) {
        if (b == null) {
            return null;
        }
        if (!"own".equals(b.kind())) {
            return "Stored by Quantum Office";
        }
        String name = b.providerName() == null || b.providerName().length() == 0 ? "storage" : b.providerName();
        return "Stored in your " + name + " bucket" + (b.bucket() == null || b.bucket().length() == 0 ? ""
                : " " + b.bucket());
    }

    /// The storage page for `p`.
    ///
    /// #### Parameters
    ///
    /// - `p`: the plan, or null when the server could not be asked
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    public static Form build(StoragePlanDto p) {
        return build(p, null);
    }

    /// The storage page for `p`, saying where the files are kept.
    ///
    /// #### Parameters
    ///
    /// - `p`: the plan, or null when the server could not be asked
    /// - `b`: where the files are kept, or null when not known
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    public static Form build(final StoragePlanDto p, final StorageBackendDto b) {
        Container column = new Container(BoxLayout.y());
        Form f = page(TITLE, column);
        Container card = card(column);
        Label title = title(TITLE, FontImage.MATERIAL_CLOUD, "storage.title");
        card.add(title);
        if (p == null) {
            card.add(text("We could not reach the server to read your storage. Check your connection and "
                    + "open this page again.", "storage.unreachable"));
            announce(title, TITLE);
            return f;
        }
        SpanLabel used = figure(StorageText.usage(p.usedBytes(), p.quotaBytes()), "storage.used");
        card.add(used);
        if (p.quotaBytes() >= 0) {
            card.add(new AdminDashboard.Bar(p.quotaBytes() == 0 ? 1 : (float) p.usedBytes() / p.quotaBytes()));
        }
        Label payer = new Label(StorageText.payer(p.accountKind(), p.accountName(), p.plan()), "FieldLabel");
        payer.setName("storage.payer");
        card.add(payer);
        String plan = StorageText.plan(p.plan(), p.paidUntil());
        if (plan != null) {
            card.add(text(plan, "storage.plan"));
        }

        String stored = storedIn(b);
        if (stored != null) {
            Container where = card(column);
            where.add(title("Where your files are", FontImage.MATERIAL_STORAGE, "storage.where"));
            where.add(text(stored, "storage.backend"));
            if (p.canUpgrade() && "own".equals(b.kind())) {
                Button sw = secondary("Switch to another provider", "storage.switch");
                sw.addActionListener(e -> connect());
                where.add(sw);
                Button back = secondary("Move back to Quantum Office storage", "storage.disconnect");
                back.addActionListener(e -> StorageConnect.disconnect(p, b).show());
                where.add(back);
            } else if (p.canUpgrade()) {
                Button own = secondary("Connect your own storage", "storage.connect");
                own.addActionListener(e -> connect());
                where.add(own);
            }
        }

        Container uses = card(column);
        uses.add(title("What uses space", FontImage.MATERIAL_PIE_CHART, "storage.uses"));
        uses.add(text("Your documents, their history, and clips you share in live documents. Moving a "
                + "document to the trash frees its space.", "storage.usesText"));

        Container more = card(column);
        // unlimited (a bucket of the account's own): there is no more to get or ask for
        boolean limited = p.quotaBytes() >= 0;
        if (limited && p.canUpgrade()) {
            Button get = primary("Get more storage", "storage.getMore");
            get.addActionListener(e -> upgrade(p.accountKind()).show());
            more.add(get);
        } else if (limited) {
            more.add(text(StorageText.askWho(p.accountKind()), "storage.ask"));
        }
        Button free = secondary("Free up space", "storage.freeUp");
        free.addActionListener(e -> freeUp().show());
        more.add(free);
        announce(title, TITLE + ". " + used.getText() + ". " + payer.getText());
        return f;
    }

    /// The ways to get more storage.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the paying account's kind
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    static Form upgrade(String kind) {
        Container column = new Container(BoxLayout.y());
        Form f = page("Get more storage", column);
        Container own = card(column);
        Label head = title("Connect your own storage", FontImage.MATERIAL_CLOUD_UPLOAD, "upgrade.title");
        own.add(head);
        own.add(text("Cloudflare R2: 10 GB free. Your documents stay in a storage account you own.",
                "upgrade.ownText"));
        Button connect = primary("Connect your own storage", "upgrade.connect");
        connect.addActionListener(e -> connect());
        own.add(connect);

        Container paid = card(column);
        paid.add(title("Paid plans", FontImage.MATERIAL_STARS, "upgrade.paid"));
        paid.add(text("Need more space for you or your team? Contact us and we will help you pick a plan.",
                "upgrade.paidText"));
        Button contact = secondary("Contact us", "upgrade.contact");
        contact.addActionListener(e -> SupportChat.show());
        paid.add(contact);

        Container free = card(column);
        free.add(title("Free up space", FontImage.MATERIAL_DELETE_SWEEP, "upgrade.free"));
        free.add(text("Move documents you no longer need to the trash.", "upgrade.freeText"));
        Button go = secondary("Free up space", "upgrade.freeUp");
        go.addActionListener(e -> freeUp().show());
        free.add(go);
        announce(head, "Get more storage");
        return f;
    }

    static void connect() {
        if (connectFlow != null) {
            connectFlow.run();
        } else {
            connectPlaceholder().show();
        }
    }

    /// The page "Connect your own storage" opens until the walkthrough replaces it
    /// through [#setConnectFlow].
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    static Form connectPlaceholder() {
        Container column = new Container(BoxLayout.y());
        Form f = page("Connect your own storage", column);
        Container card = card(column);
        Label head = title("Coming soon", FontImage.MATERIAL_SCHEDULE, "connect.title");
        card.add(head);
        card.add(text("Connecting your own storage is the next step we are building. It will work with:",
                "connect.text"));
        card.add(text("Cloudflare R2, Backblaze B2, Wasabi, Linode/Akamai, AWS S3, MinIO, Azure and "
                + "Google Cloud.", "connect.providers"));
        card.add(text("Until then, you can free up space or ask about a paid plan.", "connect.until"));
        announce(head, "Connecting your own storage is coming soon");
        return f;
    }

    /// Where to free space: the trash and the file list.
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    static Form freeUp() {
        Container column = new Container(BoxLayout.y());
        Form f = page("Free up space", column);
        Container card = card(column);
        Label head = title("Free up space", FontImage.MATERIAL_DELETE_SWEEP, "free.title");
        card.add(head);
        card.add(text("Move documents you no longer need to the trash. Their space is freed as soon as they "
                + "are in the trash.", "free.text"));
        if (files != null) {
            Button b = primary("Open your files", "free.files");
            b.addActionListener(e -> files.run());
            card.add(b);
        }
        if (trash != null) {
            Button b = secondary("Open the trash", "free.trash");
            b.addActionListener(e -> trash.run());
            card.add(b);
        }
        Button again = secondary("I freed some space - try again", "free.retry");
        again.addActionListener(e -> StorageSpace.freed());
        card.add(again);
        announce(head, "Free up space");
        return f;
    }

    static void resetGuide() {
        guided = false;
    }

    /// Shows the guide for a write the server refused, once until there is room again;
    /// later refusals meanwhile are said in the save status only.
    ///
    /// #### Parameters
    ///
    /// - `ex`: the refusal
    ///
    /// #### Returns
    ///
    /// true when the guide was shown
    public static boolean guide(StorageFullException ex) {
        if (guided) {
            return false;
        }
        guided = true;
        full(ex.getFull(), ex.getKeptAs() != null).show();
        return true;
    }

    /// Asks the server for the plan and shows the guide; a live document's
    /// "Not syncing" status leads here.
    public static void showFull() {
        StorageApi api = OfficeServer.storageApi();
        if (api == null) {
            full(null, true).show();
            return;
        }
        api.storage(r -> CN.callSerially(() -> {
            int code = r == null ? 0 : r.getResponseCode();
            StoragePlanDto p = code >= 200 && code < 300 ? r.getResponseData() : null;
            StorageFull info = p == null ? null : new StorageFull(p.accountKind(), p.accountName(), p.plan(),
                    p.usedBytes(), p.quotaBytes(), 0, p.canUpgrade());
            full(info, true).show();
        }));
    }

    /// The guide for a full account.
    ///
    /// #### Parameters
    ///
    /// - `info`: the refusal, or null when its figures are not known
    /// - `kept`: whether an edit is kept on this device until there is space
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    public static Form full(StorageFull info, boolean kept) {
        Container column = new Container(BoxLayout.y());
        Form f = page(FULL_TITLE, column);
        Container card = card(column);
        // a file larger than the whole plan does not fit an empty account either: "full" would
        // send the person to delete files that are not the problem
        boolean tooLarge = info != null
                && StorageText.largerThanPlan(info.getQuotaBytes(), info.getRequestedBytes());
        String headline = tooLarge ? "This file is too large for your storage" : "Your storage is full";
        Label head = title(headline, FontImage.MATERIAL_CLOUD_OFF, "full.title");
        card.add(head);
        StringBuilder spoken = new StringBuilder(headline).append('.');
        if (info != null) {
            SpanLabel used = figure(StorageText.usage(info.getUsedBytes(), info.getQuotaBytes()), "full.used");
            card.add(used);
            if (info.getQuotaBytes() > 0) {
                card.add(new AdminDashboard.Bar((float) info.getUsedBytes() / info.getQuotaBytes()));
            }
            String need = StorageText.need(info.getUsedBytes(), info.getQuotaBytes(), info.getRequestedBytes());
            if (need != null) {
                card.add(text(need, "full.need"));
            }
            String payer = StorageText.payer(info.getAccountKind(), info.getAccountName(), info.getPlan());
            card.add(text(payer, "full.payer"));
            spoken.append(' ').append(used.getText()).append(". ");
            if (need != null) {
                spoken.append(need).append(' ');
            }
            spoken.append(payer).append('.');
        }
        if (kept) {
            card.add(text(StorageText.KEPT, "full.kept"));
            spoken.append(' ').append(StorageText.KEPT);
        }
        Container next = card(column);
        next.add(title("What you can do", FontImage.MATERIAL_LIGHTBULB, "full.next"));
        String kind = info == null ? StorageText.USER : info.getAccountKind();
        if (info == null || info.canUpgrade()) {
            Button get = primary("Get more storage", "full.getMore");
            get.addActionListener(e -> upgrade(kind).show());
            next.add(get);
        }
        if (!tooLarge) {
            Button free = secondary("Free up space", "full.freeUp");
            free.addActionListener(e -> freeUp().show());
            next.add(free);
        }
        if (info != null && !info.canUpgrade()) {
            next.add(text(StorageText.askWho(kind), "full.ask"));
        }
        Button again = secondary("Try again", "full.retry");
        // built with the page and revealed: added after the page was shown, it took its room on
        // the phone and painted no text
        final SpanLabel still = text("There is still not enough room. Free up space or get more storage, then "
                + "try again.", "full.still");
        still.setHidden(true);
        still.setVisible(false);
        again.addActionListener(e -> {
            StorageSpace.freed();
            if (StorageSpace.stillWaiting()) {
                // the guide stays: it said nothing before, and kept showing "full" either way
                if (still.isHidden()) {
                    still.setHidden(false);
                    still.setVisible(true);
                    f.revalidate();
                }
                return;
            }
            // everything kept went up: the guide's "full" is no longer true
            if (f.getBackCommand() != null) {
                f.getBackCommand().actionPerformed(null);
            }
            com.codename1.components.ToastBar.showInfoMessage("There is room again. Your changes are saved.");
        });
        next.add(again);
        next.add(still);
        announce(head, spoken.toString());
        return f;
    }

    // a page of the storage flow whose Back returns to wherever it was opened from
    static Form page(String title, Container column) {
        return page(title, column, true);
    }

    // a page whose Back returns to wherever it was opened from. One that is not part of a storage
    // flow (the account page, where Storage is opened) names no flow home, or Storage opened from
    // it would go back past it to whatever the account page was opened from
    static Form page(String title, Container column, boolean inFlow) {
        final Form previous = CN.getCurrentForm();
        Form f = SignInForm.page(title, column);
        if (!inFlow) {
            backTo(f, previous);
            return f;
        }
        // every page of the storage flow knows the page the flow was opened from; the storage
        // page itself goes back there, so the one a finished connect or move shows does not
        // lead back through the steps it just finished (a form holding a secret key among them)
        // to the storage page as it was before
        Object inherited = previous == null ? null : previous.getClientProperty(HOME);
        final Form home = inherited instanceof Form ? (Form) inherited : previous;
        f.putClientProperty(HOME, home);
        backTo(f, TITLE.equals(title) ? home : previous);
        return f;
    }

    private static void backTo(Form f, final Form back) {
        if (back == null) {
            return;
        }
        if (f.getToolbar() != null) {
            f.getToolbar().setBackCommand("Back", e -> back.showBack());
        } else {
            f.setBackCommand(com.codename1.ui.Command.create("Back", null, e -> back.showBack()));
        }
    }

    // the client property naming the page a storage flow was opened from
    private static final String HOME = "office.storage.home";

    static Container card(Container column) {
        Container c = new Container(BoxLayout.y());
        c.setUIID("PageCard");
        column.add(c);
        return c;
    }

    static Label title(String text, char icon, String name) {
        Label t = new Label(text, "CardTitle");
        t.setMaterialIcon(icon);
        t.setName(name);
        return t;
    }

    // the usage in large type: a sentence ("0 bytes of 1000 bytes used"), not a dashboard
    // number, so it wraps -- as a Label it ran off a phone's screen mid-word
    static SpanLabel figure(String text, String name) {
        SpanLabel s = new SpanLabel(text);
        s.setTextUIID("TileFigure");
        s.setName(name);
        return s;
    }

    static SpanLabel text(String text, String name) {
        SpanLabel s = new SpanLabel(text);
        s.setTextUIID("CardMeta");
        s.setName(name);
        return s;
    }

    static Button primary(String text, String name) {
        Button b = new Button(text, "RaisedButton");
        b.setName(name);
        return b;
    }

    static Button secondary(String text, String name) {
        Button b = new Button(text, "DialogButton");
        b.setName(name);
        return b;
    }

    // said by a screen reader as the page opens
    static void announce(Label title, String spoken) {
        CN.callSerially(() -> CN.announceForAccessibility(title, spoken));
    }
}
