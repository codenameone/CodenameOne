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

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.office.storage.CloudAccounts;
import com.codenameone.office.storage.SignInException;

import java.util.ArrayList;
import java.util.List;

/// The guided connection to Google Drive or OneDrive. Nothing here ends at an error:
///
/// - With a client id built in, it goes straight to the browser and waits there with a
///   screen that says what to do, can open the page again, start over or cancel.
/// - With none, it walks the person through registering their own client in the
///   provider's console, one step at a time with the exact values to enter, then takes
///   the pasted id (checked for its shape before anything is sent) and signs in.
/// - Every failure, including the ones a provider shows only in the browser, is mapped to
///   the step that fixes it.
///
/// A provider is a [Provider] row: its steps, its id's shape and its browser errors. A
/// future service is a new row, not new screens.
public final class ConnectDrive {
    /// One instruction of the setup guide.
    public static final class Step {
        final String title;
        final String body;
        final String url;
        final String urlLabel;
        final String[] values;

        Step(String title, String body, String urlLabel, String url, String... values) {
            this.title = title;
            this.body = body;
            this.urlLabel = urlLabel;
            this.url = url;
            this.values = values;
        }

        /// The step's heading.
        ///
        /// #### Returns
        ///
        /// the title
        public String getTitle() {
            return title;
        }

        /// The console page the step happens on.
        ///
        /// #### Returns
        ///
        /// the URL, or null
        public String getUrl() {
            return url;
        }

        /// What to enter, as name and value pairs.
        ///
        /// #### Returns
        ///
        /// the pairs, flattened
        public String[] getValues() {
            String[] out = new String[values.length];
            System.arraycopy(values, 0, out, 0, values.length);
            return out;
        }
    }

    /// What a provider's guide is made of.
    public static final class Provider {
        final String key;
        final String name;
        final String why;
        final List<Step> steps = new ArrayList<Step>();
        final boolean secret;
        // an error the provider shows in the browser, and the step that fixes it
        final List<String[]> browserErrors = new ArrayList<String[]>();

        Provider(String key, String name, boolean secret, String why) {
            this.key = key;
            this.name = name;
            this.secret = secret;
            this.why = why;
        }

        /// The setup steps, before the paste step.
        ///
        /// #### Returns
        ///
        /// the steps
        public List<Step> getSteps() {
            return new ArrayList<Step>(steps);
        }
    }

    private static final String GOOGLE_CONSOLE = "https://console.cloud.google.com/";

    /// The guide for `key`.
    ///
    /// #### Parameters
    ///
    /// - `key`: `google` or `microsoft`
    /// - `redirectUri`: the address the browser comes back to, for the person to register
    ///
    /// #### Returns
    ///
    /// the provider's guide
    public static Provider provider(String key, String redirectUri) {
        if (CloudLocations.MICROSOFT.equals(key)) {
            Provider p = new Provider(key, "OneDrive", false, "Microsoft lets an app open OneDrive only "
                    + "once it is registered with Microsoft. This copy of Quantum Office has no registration "
                    + "built in, so you register it yourself, for free, in about three minutes. The "
                    + "registration is yours, and sign-in then goes straight from this computer to Microsoft: "
                    + "no Quantum Office server sees your files or your password.");
            p.steps.add(new Step("Register the app",
                    "Sign in to the Microsoft Entra admin center with any Microsoft account and choose "
                            + "New registration. Fill in the form exactly as below, then choose Register.",
                    "Open App registrations",
                    "https://entra.microsoft.com/#view/Microsoft_AAD_RegisteredApps/CreateApplicationBlade",
                    "Name", "Quantum Office",
                    "Supported account types", "Accounts in any organizational directory and personal "
                            + "Microsoft accounts",
                    "Redirect URI platform", "Public client/native (mobile & desktop)",
                    "Redirect URI", stripPort(redirectUri)));
            p.steps.add(new Step("Copy the client ID",
                    "The registration's Overview page opens. Copy the Application (client) ID: a code of "
                            + "letters and digits in five groups, such as 1a2b3c4d-1111-2222-3333-123456789abc. "
                            + "No secret is needed.",
                    null, null));
            p.browserErrors.add(new String[] {"AADSTS50011 (redirect URI does not match)", "0"});
            p.browserErrors.add(new String[] {"AADSTS700016 (application not found)", "1"});
            p.browserErrors.add(new String[] {"\"You can't sign in here with a personal account\"", "0"});
            return p;
        }
        Provider p = new Provider(CloudLocations.GOOGLE, "Google Drive", true, "Google lets an app open "
                + "your Drive only once it is registered with Google. This copy of Quantum Office has no "
                + "registration built in, so you register it yourself, for free, in about five minutes. "
                + "The registration lives in your own Google Cloud project and is used by you alone; "
                + "sign-in goes straight from this computer to Google, and no Quantum Office server sees "
                + "your files or your password.");
        p.steps.add(new Step("Create a project",
                "Sign in to the Google Cloud console with the Google account whose Drive you want to "
                        + "open, and create a project. No billing is needed.",
                "Open the console", GOOGLE_CONSOLE + "projectcreate",
                "Project name", "Quantum Office"));
        p.steps.add(new Step("Turn on the Google Drive API",
                "With the new project selected at the top of the console, choose Enable.",
                "Open the Drive API", GOOGLE_CONSOLE + "apis/library/drive.googleapis.com"));
        p.steps.add(new Step("Describe the app to Google",
                "Choose Get started and fill in the consent screen as below. Google shows these names "
                        + "when you sign in.",
                "Open the consent screen", GOOGLE_CONSOLE + "auth/branding",
                "App name", "Quantum Office",
                "User support email", "your own address",
                "Audience", "External",
                "Contact information", "your own address"));
        p.steps.add(new Step("Add yourself as a test user",
                "Until an app is verified by Google, only its test users can sign in. Under Test users "
                        + "choose Add users and add the address of the Google account you will sign in with.",
                "Open Audience", GOOGLE_CONSOLE + "auth/audience",
                "Test user", "the Google account you sign in with"));
        p.steps.add(new Step("Create the OAuth client",
                "Create a client of type Desktop app. Google then shows its Client ID and Client secret: "
                        + "keep that window open for the next step. A desktop client needs no redirect URI.",
                "Open Clients", GOOGLE_CONSOLE + "auth/clients/create",
                "Application type", "Desktop app",
                "Name", "Quantum Office"));
        p.browserErrors.add(new String[] {"\"Access blocked: ... has not completed the Google verification "
                + "process\"", "3"});
        p.browserErrors.add(new String[] {"\"Error 400: redirect_uri_mismatch\"", "4"});
        p.browserErrors.add(new String[] {"\"Error 401: invalid_client\"", "5"});
        p.browserErrors.add(new String[] {"\"Google Drive API has not been used in project\"", "1"});
        return p;
    }

    // Entra matches a loopback redirect on its host and ignores the port
    private static String stripPort(String uri) {
        if (uri == null) {
            return "http://localhost";
        }
        int scheme = uri.indexOf("://");
        int colon = uri.indexOf(':', scheme + 3);
        return colon > 0 ? uri.substring(0, colon) : uri.endsWith("/") ? uri.substring(0, uri.length() - 1) : uri;
    }

    /// Checks a pasted client id's shape, so a typo is caught here and not as a
    /// provider error page.
    ///
    /// #### Parameters
    ///
    /// - `key`: `google` or `microsoft`
    /// - `id`: what was pasted
    ///
    /// #### Returns
    ///
    /// null when it looks right, else what is wrong
    public static String checkClientId(String key, String id) {
        String v = id == null ? "" : id.trim();
        if (v.length() == 0) {
            return "Paste the client ID.";
        }
        if (CloudLocations.MICROSOFT.equals(key)) {
            return isGuid(v) ? null : "A Microsoft client ID is five groups of letters and digits, "
                    + "8-4-4-4-12, such as 1a2b3c4d-1111-2222-3333-123456789abc. Copy the Application "
                    + "(client) ID from the Overview page.";
        }
        String suffix = ".apps.googleusercontent.com";
        int dash = v.indexOf('-');
        boolean ok = v.endsWith(suffix) && dash > 0 && v.length() > suffix.length() + dash + 1;
        for (int i = 0; ok && i < dash; i++) {
            ok = Character.isDigit(v.charAt(i));
        }
        for (int i = 0; ok && i < v.length() - suffix.length(); i++) {
            char c = v.charAt(i);
            ok = Character.isDigit(c) || c >= 'a' && c <= 'z' || c == '-';
        }
        return ok ? null : "A Google client ID ends in .apps.googleusercontent.com and starts with the "
                + "project number, such as 123456789012-abc123.apps.googleusercontent.com.";
    }

    /// Checks a pasted Google client secret's shape.
    ///
    /// #### Parameters
    ///
    /// - `secret`: what was pasted
    ///
    /// #### Returns
    ///
    /// null when it looks right, else what is wrong
    public static String checkSecret(String secret) {
        String v = secret == null ? "" : secret.trim();
        if (v.length() == 0) {
            return "Paste the client secret shown next to the client ID.";
        }
        for (int i = 0; i < v.length(); i++) {
            if (v.charAt(i) <= ' ') {
                return "The client secret has no spaces; copy it again.";
            }
        }
        return v.startsWith("GOCSPX-") ? null : "A Google client secret starts with GOCSPX-. Copy it from "
                + "the client's page in the console.";
    }

    private static boolean isGuid(String v) {
        if (v.length() != 36) {
            return false;
        }
        for (int i = 0; i < 36; i++) {
            char c = v.charAt(i);
            boolean dash = i == 8 || i == 13 || i == 18 || i == 23;
            boolean hex = c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F';
            if (dash ? c != '-' : !hex) {
                return false;
            }
        }
        return true;
    }

    /// What to say and offer after a failure: never a dead end.
    ///
    /// #### Parameters
    ///
    /// - `key`: `google` or `microsoft`
    /// - `kind`: the cause
    /// - `ownClient`: whether the person's own client was used, so the setup can be at fault
    ///
    /// #### Returns
    ///
    /// the title, the explanation, the main action's label, and that action: `retry`, or
    /// `step:N` for a step of the setup guide
    public static String[] nextStep(String key, SignInException.Kind kind, boolean ownClient) {
        String name = CloudLocations.MICROSOFT.equals(key) ? "OneDrive" : "Google Drive";
        String service = CloudLocations.MICROSOFT.equals(key) ? "Microsoft" : "Google";
        boolean google = !CloudLocations.MICROSOFT.equals(key);
        switch (kind) {
            case CANCELLED:
                return new String[] {"Sign-in was not finished",
                    "The browser window was closed or the sign-in was cancelled. Nothing was changed. "
                        + "Start again when you are ready.", "Sign in again", "retry"};
            case DENIED:
                return new String[] {"Access was not allowed",
                    "Quantum Office needs to see your files to open them. Sign in again and choose Allow"
                        + (google ? ", and tick the box that lets it see your Google Drive files." : ".")
                        + (google && ownClient ? " If Google said the app is blocked, add yourself as a test "
                        + "user first." : ""),
                    "Sign in again", "retry"};
            case PORT_BUSY:
                return new String[] {"Another sign-in is still open",
                    "The browser answers on a port of this computer that another sign-in, or another "
                        + "program, is holding. Close other sign-in tabs and try again; it is freed within "
                        + "a few seconds.", "Try again", "retry"};
            case TIMEOUT:
                return new String[] {"The browser did not come back",
                    "No answer arrived from the browser. If " + service + " showed an error page there, "
                        + "the list below says which step fixes it. Otherwise sign in again.",
                    "Sign in again", "retry"};
            case API_DISABLED:
                return new String[] {"Turn on the Google Drive API",
                    "You signed in, but the Google Drive API is off in your Google Cloud project. Turn it "
                        + "on, wait a minute, and sign in again.", "Show me how", "step:1"};
            case BAD_CLIENT:
                return ownClient ? new String[] {"Check the client ID",
                    service + " does not recognize the client ID" + (google ? " and secret" : "")
                        + ". Copy " + (google ? "them" : "it") + " again from the console; "
                        + (google ? "the client must be a Desktop app." : "the platform must be mobile and desktop."),
                    "Fix the client ID", "step:" + (google ? 5 : 1)}
                    : new String[] {name + " refused this copy of the app",
                        "The registration built into this copy is not accepted by " + service
                            + ". You can register your own instead; it takes a few minutes.",
                        "Set up my own", "step:0"};
            case OFFLINE:
                return new String[] {"No connection",
                    "This computer could not reach " + service + ". Check your network or VPN, then try "
                        + "again.", "Try again", "retry"};
            default:
                return new String[] {"Sign-in did not finish",
                    "Something went wrong between the browser and " + service + ". Sign in again; if it "
                        + "happens again, check the setup.", "Sign in again", "retry"};
        }
    }

    // ---- the screens ----

    private final CloudAccounts account;
    private final Provider provider;
    private final Runnable connected;
    private final Form form;
    private final Container body = new Container(BoxLayout.y());
    private String pendingUrl;
    private int attempt;

    private ConnectDrive(CloudAccounts account, Runnable connected) {
        this.account = account;
        this.connected = connected;
        this.provider = provider(account.getKey(), account.redirectUri());
        form = new Form("Connect " + provider.name, new BorderLayout());
        form.setName("ConnectDrive");
        if (form.getToolbar() == null) {
            form.setToolbar(new com.codename1.ui.Toolbar());
        }
        body.setScrollableY(true);
        body.setName("ConnectBody");
        form.add(BorderLayout.CENTER, body);
    }

    /// Opens the guided connection: straight to the browser when there is a client id,
    /// the setup guide when there is none.
    ///
    /// #### Parameters
    ///
    /// - `account`: the service
    /// - `connected`: runs once signed in, when the person opens the drive
    public static void show(CloudAccounts account, Runnable connected) {
        final Form previous = CN.getCurrentForm();
        ConnectDrive c = new ConnectDrive(account, connected);
        if (previous != null) {
            c.form.getToolbar().setBackCommand("Back", e -> {
                CloudAccounts.cancelSignIn();
                previous.showBack();
            });
        }
        if (account.isConfigured()) {
            c.signIn();
        } else {
            c.intro();
        }
        c.form.show();
    }

    private void reset(String name) {
        body.removeAll();
        body.setName(name);
    }

    private Label heading(String text) {
        Label l = new Label(text);
        l.setUIID("PageHeading");
        body.add(gutter(l));
        return l;
    }

    // the cards' side margin, for what sits between them
    private static <T extends com.codename1.ui.Component> T gutter(T c) {
        com.codename1.ui.plaf.Style s = c.getAllStyles();
        s.setMarginUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        s.setMarginLeft(4);
        s.setMarginRight(4);
        return c;
    }

    // the step badge's text starts where the heading's does: the badge's own side padding,
    // for when it is a chip, would push it in past the heading under it
    private static Label eyebrow(Label badge) {
        gutter(badge);
        com.codename1.ui.plaf.Style s = badge.getAllStyles();
        s.setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        s.setPaddingLeft(0);
        s.setPaddingRight(0);
        return badge;
    }

    // a row of buttons under the cards: each button carries a half-millimetre margin, so the
    // row is pulled in by that much for the first button's edge to line up with the cards
    private static Container buttonRow(Container row) {
        gutter(row);
        row.getAllStyles().setMarginLeft(3.5f);
        return row;
    }

    private SpanLabel text(Container into, String text) {
        SpanLabel s = new SpanLabel(text);
        into.add(s);
        return s;
    }

    private Button primary(String text, String name, Runnable r) {
        Button b = new Button(text);
        b.setUIID("RaisedButton");
        b.setName(name);
        b.addActionListener(e -> r.run());
        return b;
    }

    private Button secondary(String text, String name, Runnable r) {
        Button b = new Button(text);
        b.setName(name);
        b.addActionListener(e -> r.run());
        return b;
    }

    private Container card() {
        Container c = new Container(BoxLayout.y());
        c.setUIID("PageCard");
        body.add(c);
        return c;
    }

    private void done() {
        body.revalidate();
        body.scrollRectToVisible(0, 0, 1, 1, body);
    }

    void intro() {
        reset("Connect-intro");
        heading("Connect " + provider.name);
        Container c = card();
        Label t = new Label("Why a setup step?");
        t.setUIID("CardTitle");
        FontImage.setMaterialIcon(t, FontImage.MATERIAL_INFO_OUTLINE);
        c.add(t);
        text(c, provider.why);
        Container s = card();
        Label t2 = new Label(provider.steps.size() + 1 + " short steps");
        t2.setUIID("CardTitle");
        s.add(t2);
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < provider.steps.size(); i++) {
            list.append(i + 1).append(". ").append(provider.steps.get(i).title).append('\n');
        }
        list.append(provider.steps.size() + 1).append(". Paste the client ID here and sign in");
        text(s, list.toString());
        Container row = new Container(new FlowLayout());
        row.add(primary("Start setup", "Connect-start", () -> step(0)));
        row.add(secondary("I already have a client ID", "Connect-have-id", () -> step(provider.steps.size())));
        s.add(row);
        done();
    }

    void step(final int index) {
        if (index >= provider.steps.size()) {
            paste();
            return;
        }
        Step st = provider.steps.get(index);
        reset("Connect-step-" + index);
        Label badge = new Label("STEP " + (index + 1) + " OF " + (provider.steps.size() + 1));
        badge.setUIID("ChoiceBadge");
        body.add(eyebrow(badge));
        heading(st.title);
        Container c = card();
        text(c, st.body);
        if (st.url != null) {
            final String url = st.url;
            Button open = primary(st.urlLabel, "Connect-open-console", () -> CN.execute(url));
            c.add(FlowLayout.encloseIn(open));
        }
        if (st.values.length > 0) {
            Container v = card();
            Label vt = new Label("Enter these values");
            vt.setUIID("CardTitle");
            v.add(vt);
            for (int i = 0; i + 1 < st.values.length; i += 2) {
                Label name = new Label(st.values[i]);
                name.setUIID("FieldLabel");
                final String value = st.values[i + 1];
                SpanLabel val = new SpanLabel(value);
                Button copy = new Button("Copy");
                copy.setName("Connect-copy-" + i / 2);
                copy.addActionListener(e -> {
                    Display.getInstance().copyToClipboard(value);
                    copy.setText("Copied");
                    copy.repaint();
                });
                v.add(name).add(BorderLayout.centerEastWest(val, copy, null));
            }
        }
        Container nav = new Container(new FlowLayout());
        nav.add(secondary("Back", "Connect-back", () -> {
            if (index == 0) {
                intro();
            } else {
                step(index - 1);
            }
        }));
        nav.add(primary("Done, next step", "Connect-next", () -> step(index + 1)));
        body.add(buttonRow(nav));
        done();
    }

    void paste() {
        int index = provider.steps.size();
        reset("Connect-step-" + index);
        Label badge = new Label("STEP " + (index + 1) + " OF " + (index + 1));
        badge.setUIID("ChoiceBadge");
        body.add(eyebrow(badge));
        heading("Paste the client ID");
        Container c = card();
        text(c, provider.secret
                ? "Copy the Client ID and Client secret from the console and paste them here. They are "
                    + "kept on this computer only, the secret in its secure storage."
                : "Paste the Application (client) ID from the registration's Overview page. It is kept on "
                    + "this computer only.");
        Label il = new Label("Client ID");
        il.setUIID("FieldLabel");
        final TextField id = new TextField(account.usesUserClient() ? account.clientId() : "",
                CloudLocations.MICROSOFT.equals(provider.key) ? "1a2b3c4d-1111-2222-3333-123456789abc"
                        : "123456789012-abc123.apps.googleusercontent.com", 40, TextField.ANY);
        id.setName("Connect-clientId");
        c.add(il).add(id);
        final TextField secret = new TextField("", "GOCSPX-...", 40, TextField.ANY);
        secret.setName("Connect-secret");
        if (provider.secret) {
            Label sl = new Label("Client secret");
            sl.setUIID("FieldLabel");
            c.add(sl).add(secret);
        }
        final SpanLabel problem = new SpanLabel("");
        problem.setName("Connect-validation");
        c.add(problem);
        final Button go = primary("Connect " + provider.name, "Connect-go", () -> {
            account.setUserClient(id.getText(), provider.secret ? secret.getText() : null);
            signIn();
        });
        Runnable check = () -> {
            String why = checkClientId(provider.key, id.getText());
            if (why == null && provider.secret) {
                why = checkSecret(secret.getText());
            }
            boolean typed = id.getText().trim().length() > 0;
            problem.setText(why == null || !typed ? "" : why);
            go.setEnabled(why == null);
            c.revalidate();
        };
        id.addDataChangedListener((type, i) -> check.run());
        secret.addDataChangedListener((type, i) -> check.run());
        check.run();
        Container nav = new Container(new FlowLayout());
        nav.add(secondary("Back", "Connect-back", () -> step(index - 1)));
        nav.add(go);
        body.add(buttonRow(nav));
        done();
    }

    void signIn() {
        final int mine = ++attempt;
        waiting();
        account.signIn(new CloudAccounts.SignInListener() {
            @Override
            public void browserOpened(String url) {
                if (mine == attempt) {
                    pendingUrl = url;
                }
            }

            @Override
            public void signedIn(String who) {
                if (mine == attempt) {
                    success(who);
                }
            }

            @Override
            public void failed(SignInException.Kind kind, String detail) {
                // a cancelled or restarted attempt has moved on; only the current one speaks
                if (mine == attempt) {
                    failure(kind, detail);
                }
            }
        });
    }

    void waiting() {
        reset("Connect-waiting");
        heading("Finish signing in in your browser");
        Container c = card();
        Label t = new Label("Waiting for " + (CloudLocations.MICROSOFT.equals(provider.key) ? "Microsoft"
                : "Google") + "...");
        t.setUIID("CardTitle");
        FontImage.setMaterialIcon(t, FontImage.MATERIAL_OPEN_IN_BROWSER);
        c.add(t);
        text(c, "Your browser opened the " + provider.name + " sign-in page. Choose your account and "
                + "allow access to your files; the browser then says you can close it, and this window "
                + "continues by itself.");
        Container row = new Container(new FlowLayout());
        row.add(primary("Open the browser again", "Connect-reopen", () -> {
            if (pendingUrl != null) {
                CN.execute(pendingUrl);
            }
        }));
        row.add(secondary("Start over", "Connect-restart", () -> {
            CloudAccounts.cancelSignIn();
            signIn();
        }));
        row.add(secondary("Cancel", "Connect-cancel", () -> {
            attempt++;
            CloudAccounts.cancelSignIn();
            failure(SignInException.Kind.CANCELLED, null);
        }));
        c.add(row);
        browserErrors();
        done();
    }

    // the errors a provider shows only in the browser, each with the step that fixes it
    private void browserErrors() {
        if (!account.usesUserClient() || provider.browserErrors.isEmpty()) {
            return;
        }
        Container c = card();
        Label t = new Label("Seeing an error in the browser?");
        t.setUIID("CardTitle");
        c.add(t);
        for (String[] e : provider.browserErrors) {
            final int target = Integer.parseInt(e[1]);
            String label = target >= provider.steps.size() ? "Check the client ID"
                    : "Step " + (target + 1) + ": " + provider.steps.get(target).title;
            Label err = new Label(e[0]);
            err.setUIID("CardMeta");
            Button fix = secondary(label, "Connect-fix-" + target, () -> {
                attempt++;
                CloudAccounts.cancelSignIn();
                step(target);
            });
            c.add(err).add(FlowLayout.encloseIn(fix));
        }
    }

    void success(String who) {
        reset("Connect-success");
        heading("Connected to " + provider.name);
        Container c = card();
        Label t = new Label(who != null ? who : "Signed in");
        t.setName("Connect-account");
        t.setUIID("CardTitle");
        FontImage.setMaterialIcon(t, FontImage.MATERIAL_CHECK_CIRCLE);
        c.add(t);
        text(c, provider.name + " is now in the sidebar under Locations. Open a file there to edit it; "
                + "saving writes it back to " + provider.name + ".");
        c.add(FlowLayout.encloseIn(primary("Open " + provider.name, "Connect-open", () -> {
            if (connected != null) {
                connected.run();
            }
        })));
        done();
    }

    void failure(SignInException.Kind kind, String detail) {
        boolean own = account.usesUserClient();
        final String[] next = nextStep(provider.key, kind, own);
        reset("Connect-failure");
        heading(next[0]);
        Container c = card();
        text(c, next[1]);
        Container row = new Container(new FlowLayout());
        row.add(primary(next[2], "Connect-next-step", () -> {
            if ("retry".equals(next[3])) {
                signIn();
            } else {
                step(Integer.parseInt(next[3].substring(5)));
            }
        }));
        if (kind == SignInException.Kind.API_DISABLED && provider.steps.size() > 1
                && provider.steps.get(1).url != null) {
            final String url = provider.steps.get(1).url;
            row.add(secondary(provider.steps.get(1).urlLabel, "Connect-open-console", () -> CN.execute(url)));
            row.add(secondary("Sign in again", "Connect-retry", this::signIn));
        }
        if (own && !next[3].startsWith("step:")) {
            row.add(secondary("Check the setup", "Connect-setup", () -> step(0)));
        }
        c.add(row);
        if (detail != null && detail.length() > 0) {
            SpanLabel d = new SpanLabel("Details: " + detail);
            d.setTextUIID("CardMeta");
            c.add(d);
        }
        if (kind == SignInException.Kind.TIMEOUT) {
            browserErrors();
        }
        done();
    }
}
