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
import com.codename1.io.rest.Response;
import com.codename1.ui.Button;
import com.codename1.ui.ButtonGroup;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.RadioButton;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.util.UITimer;
import com.codenameone.office.api.StorageApi;
import com.codenameone.office.api.StorageBackendDto;
import com.codenameone.office.api.StorageConnectDto;
import com.codenameone.office.api.StorageConnectResultDto;
import com.codenameone.office.api.StorageDisconnectDto;
import com.codenameone.office.api.StorageFieldDto;
import com.codenameone.office.api.StorageFieldValueDto;
import com.codenameone.office.api.StorageMigrationDto;
import com.codenameone.office.api.StoragePlanDto;
import com.codenameone.office.api.StorageProviderDto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The walkthrough that connects a storage account of the person's own: pick a provider,
/// follow its steps and paste its key, then watch the files move. Each step is a page of
/// its own, never a dialog: a phone's keyboard squashes a dialog, while a page scrolls the
/// field being typed in above it. Moving back to Quantum Office storage lives here too.
public final class StorageConnect {
    /// How often the success page asks how far the move is, in milliseconds.
    static final int POLL_MILLIS = 3000;
    static final String R2 = "r2";
    static final String CLOUDFLARE_DASHBOARD = "https://dash.cloudflare.com/";
    static final String HOSTED_NAME = "Quantum Office storage";
    static final String PROGRESS = "Checking your key... Creating your bucket... Testing it...";

    /// Runs a task later, while a page is on show.
    public interface Scheduler {
        /// Runs `task` once, `millis` from now, if `page` is still showing then.
        ///
        /// #### Parameters
        ///
        /// - `page`: the page the task belongs to
        /// - `millis`: the delay
        /// - `task`: what to run
        void schedule(Form page, int millis, Runnable task);
    }

    private static final Scheduler TIMER = (page, millis, task) -> UITimer.timer(millis, false, page, task);
    private static StorageApi override;
    private static Scheduler scheduler = TIMER;

    // who the storage is for: the person, a group they lead, or the organization
    static final class Owner {
        final String kind;
        final String id;
        final String label;

        Owner(String kind, String id, String label) {
            this.kind = kind;
            this.id = id;
            this.label = label;
        }
    }

    private final List<Owner> owners;
    private Owner owner;

    private StorageConnect(List<Owner> owners) {
        this.owners = owners;
        this.owner = owners.get(0);
    }

    /// Replaces the server's storage requests; for tests.
    ///
    /// #### Parameters
    ///
    /// - `a`: the requests, or null for the signed-in server's
    static void use(StorageApi a) {
        override = a;
    }

    /// Replaces the timer the move's progress is polled with; for tests.
    ///
    /// #### Parameters
    ///
    /// - `s`: the scheduler, or null for a UI timer
    static void useScheduler(Scheduler s) {
        scheduler = s != null ? s : TIMER;
    }

    static StorageApi api() {
        return override != null ? override : OfficeServer.storageApi();
    }

    private static <T> T body(Response<T> r) {
        int code = r == null ? 0 : r.getResponseCode();
        return code >= 200 && code < 300 ? r.getResponseData() : null;
    }

    /// Starts the walkthrough: reads who pays and the providers, then shows the picker.
    public static void start() {
        final StorageApi a = api();
        if (a == null) {
            unreachable().show();
            return;
        }
        a.storage(r -> {
            final StoragePlanDto plan = body(r);
            a.providers(pr -> {
                final List<StorageProviderDto> list = body(pr);
                CN.callSerially(() -> {
                    if (list == null) {
                        unreachable().show();
                    } else {
                        picker(list, plan, OfficeServer.isAdmin()).show();
                    }
                });
            });
        });
    }

    private static Form unreachable() {
        Container column = new Container(BoxLayout.y());
        Form f = StoragePage.page("Connect your own storage", column);
        Container card = StoragePage.card(column);
        Label head = StoragePage.title("Cannot reach the server", FontImage.MATERIAL_CLOUD_OFF, "connect.title");
        card.add(head);
        card.add(StoragePage.text("Check your connection and try again.", "connect.unreachable"));
        StoragePage.announce(head, "Cannot reach the server. Check your connection and try again.");
        return f;
    }

    static List<Owner> owners(StoragePlanDto plan, boolean admin) {
        List<Owner> out = new ArrayList<Owner>();
        out.add(new Owner(StorageText.USER, "", "Your account"));
        if (plan != null && "group".equals(plan.accountKind()) && plan.canUpgrade()) {
            out.add(new Owner("group", plan.accountId(), "Connect storage for " + plan.accountName()));
        }
        if (admin) {
            out.add(new Owner("org", "", "The whole organization"));
        }
        return out;
    }

    // Cloudflare R2 first: 10 GB free and no download fees
    static List<StorageProviderDto> ordered(List<StorageProviderDto> list) {
        List<StorageProviderDto> out = new ArrayList<StorageProviderDto>();
        for (StorageProviderDto p : list) {
            if (R2.equals(p.id())) {
                out.add(p);
            }
        }
        for (StorageProviderDto p : list) {
            if (!R2.equals(p.id())) {
                out.add(p);
            }
        }
        return out;
    }

    /// The provider picker.
    ///
    /// #### Parameters
    ///
    /// - `list`: the providers the server offers
    /// - `plan`: who pays now, or null
    /// - `admin`: whether the person may connect storage for the organization
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    static Form picker(List<StorageProviderDto> list, StoragePlanDto plan, boolean admin) {
        return new StorageConnect(owners(plan, admin)).picker(list);
    }

    private Form picker(List<StorageProviderDto> list) {
        Container column = new Container(BoxLayout.y());
        Form f = StoragePage.page("Connect your own storage", column);
        Container intro = StoragePage.card(column);
        Label head = StoragePage.title("Choose where to keep your files", FontImage.MATERIAL_CLOUD_UPLOAD,
                "connect.title");
        intro.add(head);
        intro.add(StoragePage.text("Your documents go to a storage account you own. They stay encrypted.",
                "connect.intro"));
        if (owners.size() > 1) {
            Container who = StoragePage.card(column);
            who.add(StoragePage.title("Who is it for?", FontImage.MATERIAL_GROUP, "connect.who"));
            ButtonGroup group = new ButtonGroup();
            for (final Owner o : owners) {
                RadioButton rb = new RadioButton(o.label);
                rb.setName("connect.owner." + o.kind);
                group.add(rb);
                rb.setSelected(o == owner); //NOPMD CompareObjectsWithEquals - the chosen entry of the list
                rb.addActionListener(e -> owner = o);
                who.add(rb);
            }
        }
        Container card = StoragePage.card(column);
        for (final StorageProviderDto p : ordered(list)) {
            boolean r2 = R2.equals(p.id());
            Button pick = r2 ? StoragePage.primary(p.name(), "connect.pick." + p.id())
                    : StoragePage.secondary(p.name(), "connect.pick." + p.id());
            pick.addActionListener(e -> provider(p).show());
            card.add(pick);
            if (r2) {
                card.add(StoragePage.text("Recommended: 10 GB free", "connect.recommended"));
            }
            if (p.freeTier() != null && p.freeTier().length() > 0) {
                card.add(StoragePage.text(p.freeTier(), "connect.free." + p.id()));
            }
        }
        StoragePage.announce(head, "Connect your own storage. Choose a provider. Cloudflare R2 is recommended.");
        return f;
    }

    /// The page for one provider: its steps, its links, its fields and Connect.
    ///
    /// #### Parameters
    ///
    /// - `p`: the provider
    /// - `plan`: who pays now, or null
    /// - `admin`: whether the person may connect storage for the organization
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    static Form provider(StorageProviderDto p, StoragePlanDto plan, boolean admin) {
        return new StorageConnect(owners(plan, admin)).provider(p);
    }

    private Form provider(StorageProviderDto p) {
        return new ProviderPage(p).form;
    }

    // which field a failure points at, by its code
    static String fieldFor(String code, StorageProviderDto p, Map<String, TextArea> inputs) {
        if (code == null) {
            return null;
        }
        String[] names;
        switch (code) {
            case "bad-token":
                names = new String[]{"token", "key", "secretKey", "accessKey"};
                break;
            case "account-id-needed":
            case "wrong-account-id":
                names = new String[]{"accountId", "account"};
                break;
            case "bad-bucket-name":
            case "bucket-taken":
            case "bucket-missing":
                names = new String[]{"bucket"};
                break;
            case "region-mismatch":
                names = new String[]{"region", "bucket"};
                break;
            case "bad-credentials":
            case "missing-permission":
                return firstOfKind(p, "secret", inputs);
            case "missing-field":
                return firstEmpty(p, inputs);
            default:
                return null;
        }
        for (String n : names) {
            if (inputs.containsKey(n)) {
                return n;
            }
        }
        return null;
    }

    private static String firstOfKind(StorageProviderDto p, String kind, Map<String, TextArea> inputs) {
        for (StorageFieldDto fd : p.fields()) {
            if (kind.equals(fd.kind()) && inputs.containsKey(fd.name())) {
                return fd.name();
            }
        }
        return null;
    }

    private static String firstEmpty(StorageProviderDto p, Map<String, TextArea> inputs) {
        for (StorageFieldDto fd : p.fields()) {
            TextArea t = inputs.get(fd.name());
            if (fd.required() && t != null && t.getText().trim().length() == 0) {
                return fd.name();
            }
        }
        return null;
    }

    // the failure in words for the person: the server's, except where the step needs more
    static String message(StorageConnectResultDto res) {
        if ("r2-not-enabled".equals(res.code())) {
            return "Cloudflare needs R2 turned on for your account first. Turning it on asks for a payment "
                    + "method, but R2 stays free within its free tier.";
        }
        if ("no-server-key".equals(res.code())) {
            return "The server administrator must set a storage key on the server first. Until then, own "
                    + "storage cannot be connected.";
        }
        String m = res.message();
        return m == null || m.length() == 0 ? "That did not work. Check what you entered and try again." : m;
    }

    private final class ProviderPage {
        final StorageProviderDto p;
        final Form form;
        final Map<String, TextArea> inputs = new LinkedHashMap<String, TextArea>();
        final SpanLabel problem = new SpanLabel("");
        final SpanLabel hint = new SpanLabel("");
        final SpanLabel progress = new SpanLabel(PROGRESS);
        final Button dashboard = StoragePage.secondary("Open the Cloudflare dashboard", "connect.dashboard");
        final Button submit = StoragePage.primary("Connect", "connect.submit");
        boolean busy;

        ProviderPage(StorageProviderDto provider) {
            p = provider;
            Container column = new Container(BoxLayout.y());
            form = StoragePage.page(p.name(), column);
            Container steps = StoragePage.card(column);
            Label head = StoragePage.title("Connect " + p.name(), FontImage.MATERIAL_CLOUD_UPLOAD,
                    "connect.title");
            steps.add(head);
            StringBuilder spoken = new StringBuilder("Connect ").append(p.name()).append('.');
            if (owners.size() > 1) {
                steps.add(StoragePage.text("For: " + owner.label, "connect.for"));
            }
            int n = 1;
            for (String s : p.steps()) {
                steps.add(StoragePage.text(n + ". " + s, "connect.step." + n));
                n++;
            }
            spoken.append(' ').append(p.steps().size()).append(" steps.");
            if (p.signupUrl() != null && p.signupUrl().length() > 0) {
                Button b = StoragePage.secondary("Create a " + p.name() + " account", "connect.signup");
                b.addActionListener(e -> CN.execute(p.signupUrl()));
                steps.add(b);
            }
            if (p.keysUrl() != null && p.keysUrl().length() > 0) {
                Button b = StoragePage.secondary(R2.equals(p.id()) ? "Create the API token in Cloudflare"
                        : "Open the " + p.name() + " key page", "connect.keys");
                b.addActionListener(e -> CN.execute(p.keysUrl()));
                steps.add(b);
            }
            Container fields = StoragePage.card(column);
            for (StorageFieldDto fd : p.fields()) {
                field(fields, fd);
            }
            problem.setName("connect.problem");
            problem.setTextUIID("AccountProblem");
            problem.setHidden(true);
            hint.setName("connect.hint");
            hint.setTextUIID("CardMeta");
            hint.setHidden(true);
            progress.setName("connect.progress");
            progress.setTextUIID("CardMeta");
            progress.setHidden(true);
            dashboard.setHidden(true);
            dashboard.addActionListener(e -> CN.execute(CLOUDFLARE_DASHBOARD));
            submit.addActionListener(e -> connect());
            fields.add(problem).add(hint).add(dashboard).add(progress).add(submit);
            StoragePage.announce(head, spoken.toString());
        }

        private void field(Container card, StorageFieldDto fd) {
            String text = fd.label() + (fd.required() ? "" : " (optional)");
            Label l = new Label(text, "FieldLabel");
            String hintText = fd.placeholder() == null ? "" : fd.placeholder();
            final TextArea t;
            if ("textarea".equals(fd.kind())) {
                t = new TextArea("", 5, 30);
                t.setHint(hintText);
                t.setGrowByContent(false);
            } else {
                t = new TextField("", hintText, 30, "secret".equals(fd.kind()) ? TextArea.PASSWORD : TextArea.ANY);
            }
            t.setName("connect.field." + fd.name());
            // a screen reader names the field by its label, not by the hint inside it
            t.setLabelForComponent(l);
            inputs.put(fd.name(), t);
            card.add(l);
            boolean secret = "secret".equals(fd.kind());
            if (secret || "textarea".equals(fd.kind())) {
                Container tools = new Container(BoxLayout.x());
                if (secret) {
                    final Button show = StoragePage.secondary("Show", "connect.show." + fd.name());
                    show.addActionListener(e -> {
                        boolean masked = (t.getConstraint() & TextArea.PASSWORD) != 0;
                        t.setConstraint(masked ? TextArea.ANY : TextArea.PASSWORD);
                        show.setText(masked ? "Hide" : "Show");
                        t.repaint();
                        tools.revalidate();
                    });
                    tools.add(show);
                }
                final Button paste = StoragePage.secondary("Paste", "connect.paste." + fd.name());
                paste.addActionListener(e -> {
                    Object o = Display.getInstance().getPasteDataFromClipboard();
                    if (o instanceof String) {
                        t.setText(((String) o).trim());
                    }
                });
                tools.add(paste);
                card.add(BorderLayout.center(t).add(BorderLayout.SOUTH, tools));
            } else {
                card.add(t);
            }
            if (fd.help() != null && fd.help().length() > 0) {
                card.add(StoragePage.text(fd.help(), "connect.help." + fd.name()));
            }
        }

        private void connect() {
            if (busy) {
                return;
            }
            String empty = firstEmpty(p, inputs);
            if (empty != null) {
                failed(new StorageConnectResultDto(false, "input", "missing-field",
                        "Enter " + labelOf(empty) + ".", null, null));
                return;
            }
            final StorageApi a = api();
            if (a == null) {
                failed(new StorageConnectResultDto(false, "config", "unreachable",
                        "We could not reach the server. Check your connection and try again.", null, null));
                return;
            }
            List<StorageFieldValueDto> values = new ArrayList<StorageFieldValueDto>();
            for (Map.Entry<String, TextArea> en : inputs.entrySet()) {
                values.add(new StorageFieldValueDto(en.getKey(), en.getValue().getText().trim()));
            }
            busy = true;
            submit.setEnabled(false);
            problem.setHidden(true);
            hint.setHidden(true);
            dashboard.setHidden(true);
            progress.setText(PROGRESS);
            progress.setHidden(false);
            form.revalidate();
            CN.announceForAccessibility(progress, "Checking your key. Creating your bucket. Testing it.");
            a.connect(new StorageConnectDto(p.id(), owner.kind, owner.id, values), r -> CN.callSerially(() -> {
                busy = false;
                submit.setEnabled(true);
                progress.setHidden(true);
                int code = r == null ? 0 : r.getResponseCode();
                StorageConnectResultDto res = body(r);
                if (code == 403) {
                    failed(new StorageConnectResultDto(false, "config", "forbidden", "You can connect storage "
                            + "for your own account or a team you lead. An administrator can connect it for the "
                            + "organization.", null, null));
                } else if (res == null) {
                    failed(new StorageConnectResultDto(false, "config", "unreachable",
                            "We could not reach the server. Check your connection and try again.", null, null));
                } else if (res.ok()) {
                    showSuccess(p.name(), res.backend());
                } else {
                    failed(res);
                }
            }));
        }

        private String labelOf(String name) {
            for (StorageFieldDto fd : p.fields()) {
                if (fd.name().equals(name)) {
                    return fd.label();
                }
            }
            return name;
        }

        void failed(StorageConnectResultDto res) {
            String m = message(res);
            problem.setText(m);
            problem.setHidden(false);
            String h = "no-server-key".equals(res.code()) ? "Ask your administrator to set it, then try again."
                    : res.hint();
            hint.setText(h == null ? "" : h);
            hint.setHidden(h == null || h.length() == 0);
            dashboard.setHidden(!"r2-not-enabled".equals(res.code()));
            relayout(form);
            String target = fieldFor(res.code(), p, inputs);
            Component focus = target == null ? problem : inputs.get(target);
            if (target != null) {
                focus.requestFocus();
            }
            form.scrollComponentToVisible(focus);
            CN.announceForAccessibility(problem, h == null || h.length() == 0 ? m : m + " " + h);
        }
    }

    /// Shows where the files now live and polls how far their move is while the page is
    /// on show.
    ///
    /// #### Parameters
    ///
    /// - `providerName`: the provider's name
    /// - `b`: where the files now are, or null when the server did not say
    static void showSuccess(String providerName, StorageBackendDto b) {
        Form f = success(providerName, b);
        f.show();
        // the first look runs at once: during a show transition the current form is still
        // the one before, which the check in poll would read as the person having left
        look(f, providerName);
    }

    static Form success(String providerName, StorageBackendDto b) {
        Container column = new Container(BoxLayout.y());
        boolean hosted = b != null && "hosted".equals(b.kind());
        Form f = StoragePage.page(hosted ? "Moving back" : "Connected", column);
        Container card = StoragePage.card(column);
        Label head = StoragePage.title(hosted ? "Moving back" : "Connected", FontImage.MATERIAL_CHECK_CIRCLE,
                "connect.done");
        card.add(head);
        String where = where(providerName, b);
        card.add(StoragePage.text(where, "connect.where"));
        Container move = StoragePage.card(column);
        move.add(StoragePage.title("Moving your files", FontImage.MATERIAL_SYNC, "connect.moveTitle"));
        Label state = new Label("Checking...", "CardMeta");
        state.setName("connect.migration");
        move.add(state);
        Button done = StoragePage.primary("Done", "connect.close");
        done.addActionListener(e -> StoragePage.show());
        move.add(done);
        StoragePage.announce(head, head.getText() + ". " + where);
        return f;
    }

    static String where(String providerName, StorageBackendDto b) {
        if (b == null) {
            return "Your new files now go to " + providerName + ".";
        }
        if ("hosted".equals(b.kind())) {
            return "Your files are moving back to " + HOSTED_NAME + ".";
        }
        StringBuilder s = new StringBuilder("Your files now live in ")
                .append(b.providerName() == null ? providerName : b.providerName());
        if (b.bucket() != null && b.bucket().length() > 0) {
            s.append(", bucket ").append(b.bucket());
        }
        if (b.endpointHost() != null && b.endpointHost().length() > 0) {
            s.append(", at ").append(b.endpointHost());
        }
        return s.append('.').toString();
    }

    // the move's progress in words
    static String progress(StorageMigrationDto m, String providerName) {
        if (m == null) {
            return "Could not check the move. It carries on.";
        }
        if ("done".equals(m.state()) || "none".equals(m.state())) {
            return "All your files are now in " + providerName + ".";
        }
        if ("failed".equals(m.state())) {
            return m.failed() + " files could not be moved"
                    + (m.lastError() == null || m.lastError().length() == 0 ? "." : ": " + m.lastError() + ".")
                    + " The server tries again.";
        }
        if (m.total() <= 0) {
            // the server has not counted the files yet
            return "Getting your files ready to move...";
        }
        return m.done() + " of " + m.total() + " files moved";
    }

    // one look at the move; another follows while it runs and the page is on show
    static void poll(final Form page, final String providerName) {
        if (CN.getCurrentForm() != page) { //NOPMD CompareObjectsWithEquals - the person left the page
            return;
        }
        look(page, providerName);
    }

    private static void look(final Form page, final String providerName) {
        StorageApi a = api();
        if (a == null) {
            return;
        }
        a.migration(r -> CN.callSerially(() -> {
            StorageMigrationDto m = body(r);
            Label state = (Label) find(page, "connect.migration");
            if (state != null) {
                String text = progress(m, providerName);
                boolean changed = !text.equals(state.getText());
                state.setText(text);
                page.revalidate();
                if (changed) {
                    CN.announceForAccessibility(state, text);
                }
            }
            if (m == null || "running".equals(m.state())) {
                scheduler.schedule(page, POLL_MILLIS, () -> poll(page, providerName));
            }
        }));
    }

    // wrapped text measures at its last width; the second pass measures what it wraps to
    private static void relayout(Form f) {
        f.revalidate();
        f.revalidate();
    }

    private static Component find(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    /// The page that confirms moving back to Quantum Office storage.
    ///
    /// #### Parameters
    ///
    /// - `plan`: who pays
    /// - `b`: where the files are now
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    static Form disconnect(final StoragePlanDto plan, final StorageBackendDto b) {
        Container column = new Container(BoxLayout.y());
        final Form f = StoragePage.page("Move back", column);
        Container card = StoragePage.card(column);
        String name = b == null || b.providerName() == null ? "your storage" : b.providerName();
        Label head = StoragePage.title("Move back to " + HOSTED_NAME, FontImage.MATERIAL_CLOUD_DOWNLOAD,
                "disconnect.title");
        card.add(head);
        String explain = "Your files are copied from " + name + " back to " + HOSTED_NAME + ". They need to fit "
                + "in your plan there. Your bucket and the files in it stay; delete them in " + name
                + " once the move is done if you want to.";
        card.add(StoragePage.text(explain, "disconnect.text"));
        final SpanLabel problem = new SpanLabel("");
        problem.setName("disconnect.problem");
        problem.setTextUIID("AccountProblem");
        problem.setHidden(true);
        card.add(problem);
        final Button go = StoragePage.primary("Move back", "disconnect.confirm");
        card.add(go);
        Button cancel = StoragePage.secondary("Cancel", "disconnect.cancel");
        final Form back = CN.getCurrentForm();
        cancel.addActionListener(e -> {
            if (back != null) {
                back.showBack();
            }
        });
        card.add(cancel);
        go.addActionListener(e -> {
            StorageApi a = api();
            if (a == null) {
                return;
            }
            go.setEnabled(false);
            String kind = plan == null ? StorageText.USER : plan.accountKind();
            String id = plan == null || StorageText.USER.equals(kind) ? "" : plan.accountId();
            a.disconnect(new StorageDisconnectDto(kind, id), r -> CN.callSerially(() -> {
                go.setEnabled(true);
                int code = r == null ? 0 : r.getResponseCode();
                StorageConnectResultDto res = body(r);
                if (code == 413) {
                    // on an error the generated client hands the body over as the response
                    // data: the refusal says what the documents hold and what the plan allows
                    Object raw = r.getResponseData();
                    tooBig(kind, StorageFull.parse(raw instanceof String ? (String) raw : null)).show();
                } else if (res != null && res.ok()) {
                    showSuccess(HOSTED_NAME, res.backend());
                } else {
                    String m = res == null ? "We could not reach the server. Nothing was moved; try again."
                            : message(res) + (res.hint() == null ? "" : " " + res.hint());
                    problem.setText(m);
                    problem.setHidden(false);
                    relayout(f);
                    CN.announceForAccessibility(problem, m);
                }
            }));
        });
        StoragePage.announce(head, head.getText() + ". " + explain);
        return f;
    }

    /// The guidance when the files do not fit back into Quantum Office storage.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the paying account's kind
    /// - `full`: the server's refusal, null when its body could not be read
    ///
    /// #### Returns
    ///
    /// the page, not yet shown
    static Form tooBig(final String kind, StorageFull full) {
        Container column = new Container(BoxLayout.y());
        Form f = StoragePage.page("Not enough space", column);
        Container card = StoragePage.card(column);
        Label head = StoragePage.title("Your files do not fit", FontImage.MATERIAL_CLOUD_OFF, "disconnect.tooBig");
        card.add(head);
        String text = "Your files take more space than your " + HOSTED_NAME + " plan has. They stay where they "
                + "are. Free up space or get a bigger plan, then try again.";
        card.add(StoragePage.text(text, "disconnect.tooBigText"));
        if (full != null && full.getQuotaBytes() >= 0) {
            String numbers = "They hold " + AdminDashboard.bytes(full.getUsedBytes()) + "; the plan they go back to holds "
                    + AdminDashboard.bytes(full.getQuotaBytes()) + ".";
            card.add(StoragePage.text(numbers, "disconnect.tooBigNumbers"));
            text = text + " " + numbers;
        }
        Button free = StoragePage.primary("Free up space", "disconnect.freeUp");
        free.addActionListener(e -> StoragePage.freeUp().show());
        card.add(free);
        Button more = StoragePage.secondary("Get more storage", "disconnect.getMore");
        more.addActionListener(e -> StoragePage.upgrade(kind).show());
        card.add(more);
        StoragePage.announce(head, head.getText() + ". " + text);
        return f;
    }
}
