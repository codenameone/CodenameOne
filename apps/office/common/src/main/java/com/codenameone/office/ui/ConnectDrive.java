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
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.Stroke;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.RoundBorder;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.UITimer;
import com.codenameone.office.storage.CloudAccounts;
import com.codenameone.office.storage.SignInException;
import com.codenameone.office.storage.SyncedFolders;

import java.util.ArrayList;
import java.util.List;

/// The guided connection to Google Drive or OneDrive, as a centred step sheet on a desktop
/// and the whole screen on a phone. Nothing here ends at an error:
///
/// - Google Drive starts with installing Google Drive for desktop, whose synced folder
///   needs no setup at all (see [SyncedFolders]); the sheet notices the folder appear by
///   itself. There is no Google client, sign-in or server call.
/// - OneDrive with a client id built in, it goes straight to the browser and waits there with a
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
        // an error the provider shows in the browser, and the step that fixes it
        final List<String[]> browserErrors = new ArrayList<String[]>();

        Provider(String key, String name, String why) {
            this.key = key;
            this.name = name;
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
            Provider p = new Provider(key, "OneDrive", "Microsoft lets an app open OneDrive only "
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
        // Google Drive is reached only through Drive for desktop's synced folder: no client,
        // no sign-in and no Google server call from this app, so its guide has no setup steps
        return new Provider(CloudLocations.GOOGLE, "Google Drive", "Google Drive opens here through "
                + "the folder Google Drive for desktop keeps on this computer.");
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
        // a Microsoft client id: OneDrive is the one service registered here
        return isGuid(v) ? null : "A Microsoft client ID is five groups of letters and digits, "
                + "8-4-4-4-12, such as 1a2b3c4d-1111-2222-3333-123456789abc. Copy the Application "
                + "(client) ID from the Overview page.";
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
        // OneDrive is the one service signed in to here; Google Drive is Drive for desktop's
        String name = "OneDrive";
        String service = "Microsoft";
        switch (kind) {
            case CANCELLED:
                return new String[] {"Sign-in was not finished",
                    "The browser window was closed or the sign-in was cancelled. Nothing was changed. "
                        + "Start again when you are ready.", "Sign in again", "retry"};
            case DENIED:
                return new String[] {"Access was not allowed",
                    "Quantum Office needs to see your files to open them. Sign in again and choose Allow.",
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
                return new String[] {"Access to files is off",
                    "You signed in, but " + service + " does not let this registration read files yet. Check "
                        + "the registration, wait a minute, and sign in again.", "Show me how", "step:0"};
            case BAD_CLIENT:
                return ownClient ? new String[] {"Check the client ID",
                    service + " does not recognize the client ID. Copy it again from the console; "
                        + "the platform must be mobile and desktop.",
                    "Fix the client ID", "step:1"}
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

    /// Where Drive for desktop is downloaded.
    public static final String DRIVE_DOWNLOAD = "https://www.google.com/drive/download/";

    private final CloudAccounts account;
    private final Provider provider;
    private final Runnable connected;
    private final Form form;
    // a centred sheet on a desktop or tablet, the whole screen on a phone
    private final boolean sheet;
    private Form previous;
    private int previousTint;
    private final Container stepper = new Container(new FlowLayout(Component.CENTER));
    private final Container body = new Container(BoxLayout.y());
    private String[] lastSteps;
    private int lastCurrent;
    private final Container footer = new Container(new FlowLayout(Component.RIGHT));
    private String pendingUrl;
    private int attempt;
    // the stepper, the screen and the button bar; sized by what it holds (see fit)
    private final Container root = new Container(new BorderLayout()) {
        @Override
        protected Dimension calcPreferredSize() {
            return sheet ? fit(this, super.calcPreferredSize()) : super.calcPreferredSize();
        }

        @Override
        public void refreshTheme(boolean merge) {
            super.refreshTheme(merge);
            // the accent is written into the dots and the picture when they are made: an
            // appearance switch while the sheet is open draws them again in the new colour
            recolor();
        }
    };

    // account is null for Google Drive, which has no account here, only Drive for desktop
    private ConnectDrive(CloudAccounts account, Runnable connected) {
        this.account = account;
        this.connected = connected;
        this.provider = account == null ? provider(CloudLocations.GOOGLE, null)
                : provider(account.getKey(), account.redirectUri());
        sheet = areaW() >= Display.getInstance().convertToPixels(110);
        body.setScrollableY(true);
        body.setScrollVisible(true);
        body.setName("ConnectBody");
        stepper.setName("Connect-stepper");
        footer.setName("Connect-footer");
        pad(stepper, 2.5f, 1);
        pad(body, 0.5f, 4);
        pad(footer, 1.5f, 3);
        root.add(BorderLayout.NORTH, stepper).add(BorderLayout.CENTER, body).add(BorderLayout.SOUTH, footer);
        if (sheet) {
            Dialog d = new Dialog(new BorderLayout());
            d.setDisposeWhenPointerOutOfBounds(false);
            d.getTitleArea().setVisible(false);
            d.getTitleArea().setPreferredH(0);
            d.add(BorderLayout.CENTER, root);
            form = d;
        } else {
            form = new Form("Connect " + provider.name, new BorderLayout());
            form.add(BorderLayout.CENTER, root);
        }
        form.setName("ConnectDrive");
    }

    // padding in millimetres (the DIPS unit is millimetres)
    private static void pad(Container c, float top, float side) {
        com.codename1.ui.plaf.Style st = c.getAllStyles();
        st.setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        st.setPadding(top, top, side, side);
    }

    // the window the sheet is fitted into; a test sets it to emulate other screens
    private static int testW;
    private static int testH;

    // a test emulates a window of this size; 0 measures the real display again
    static void setTestArea(int w, int h) {
        testW = w;
        testH = h;
    }

    private static int areaW() {
        return testW > 0 ? testW : Display.getInstance().getDisplayWidth();
    }

    private static int areaH() {
        return testH > 0 ? testH : Display.getInstance().getDisplayHeight();
    }

    private static int sheetWidth() {
        return Math.min(areaW() * 9 / 10, Display.getInstance().convertToPixels(150));
    }

    // what the dialog adds around the root: its own margin and padding and its content
    // pane's, as the theme sets them. Measured once, before the sheet is first shown: a
    // packed dialog then centres itself by writing the free space into those margins, and
    // counting that shrank every later screen by what the one before left free -- the
    // browser steps opened at the size of the browser choice, the picture cut and the
    // steps scrolled out of sight.
    private int[] chromeSize;
    private boolean shownOnce;

    private int chrome(boolean vertical) {
        if (!(form instanceof Dialog)) {
            return 0;
        }
        if (chromeSize == null || !form.isVisible() && !shownOnce) {
            com.codename1.ui.plaf.Style ds = ((Dialog) form).getDialogStyle();
            com.codename1.ui.plaf.Style cs = form.getContentPane().getStyle();
            chromeSize = new int[] {
                ds.getHorizontalPadding() + ds.getHorizontalMargins() + cs.getHorizontalPadding()
                        + cs.getHorizontalMargins(),
                ds.getVerticalPadding() + ds.getVerticalMargins() + cs.getVerticalPadding() + cs.getVerticalMargins()
            };
        }
        return chromeSize[vertical ? 1 : 0];
    }

    // The sheet's size: as wide as its content up to the sheet width, and as tall as the
    // content really is at that width -- wrapped text is measured after a layout at the
    // width it will have, not at its one-line width, which came out rows short and left
    // the last card under the buttons. Taller than the window allows, the screen scrolls
    // between the stepper and the button bar, which keep their own room. The sheet stays
    // clear of the window's edges and of the title bar behind it.
    private Dimension fit(Container r, Dimension natural) {
        int w = Math.max(Math.min(natural.getWidth(), sheetWidth()),
                Math.min(footer.getPreferredW() + r.getStyle().getHorizontalPadding(), areaW() - chrome(false)));
        w = Math.min(w, areaW() - chrome(false));
        int ow = r.getWidth();
        int oh = r.getHeight();
        r.setWidth(w);
        r.setHeight(Math.max(oh, 1));
        r.layoutContainer();
        invalidate(r);
        int fixed = r.getStyle().getVerticalPadding() + stepper.getPreferredH() + footer.getPreferredH();
        int content = fixed + body.getPreferredH();
        int gap = Math.max(areaH() / 40, Display.getInstance().convertToPixels(4));
        int max = areaH() - 2 * gap - chrome(true);
        r.setWidth(ow);
        r.setHeight(oh);
        return new Dimension(w, Math.min(content, max));
    }

    private static void invalidate(Component c) {
        c.setShouldCalcPreferredSize(true);
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                invalidate(k.getComponentAt(i));
            }
        }
    }

    /// A guide that is built but not shown, for a test to lay out at a given window size.
    ///
    /// #### Parameters
    ///
    /// - `account`: the service
    ///
    /// #### Returns
    ///
    /// the guide
    static ConnectDrive create(CloudAccounts account) {
        return new ConnectDrive(account, null);
    }

    Container root() {
        return root;
    }

    Form window() {
        return form;
    }

    /// Opens the guided connection: the browser when this copy has a client id, else the
    /// guide that registers one of the person's own.
    ///
    /// #### Parameters
    ///
    /// - `account`: the service
    /// - `connected`: runs once connected, when the person opens the drive
    public static void show(CloudAccounts account, Runnable connected) {
        ConnectDrive c = new ConnectDrive(account, connected);
        c.previous = CN.getCurrentForm();
        if (account.isConfigured()) {
            c.signIn();
        } else {
            c.intro();
        }
        c.present();
    }

    private void present() {
        if (form instanceof Dialog) {
            if (previous != null) {
                // a firm dim: the window's own title must not read through behind the sheet
                previousTint = previous.getTintColor();
                previous.setTintColor(Appearance.isDark() ? 0xd8000000 : 0x8c000000);
            }
            chrome(true);
            shownOnce = true;
            ((Dialog) form).showPacked(BorderLayout.CENTER, false);
        } else {
            form.show();
        }
    }

    private void restoreTint() {
        if (previous != null && previousTint != 0) {
            previous.setTintColor(previousTint);
            previousTint = 0;
        }
    }

    private void close() {
        restoreTint();
        attempt++;
        CloudAccounts.cancelSignIn();
        if (form instanceof Dialog) {
            ((Dialog) form).dispose();
        } else if (previous != null) {
            previous.showBack();
        }
    }

    private void finish() {
        restoreTint();
        if (form instanceof Dialog) {
            ((Dialog) form).dispose();
        }
        if (connected != null) {
            connected.run();
        } else if (!(form instanceof Dialog) && previous != null) {
            previous.showBack();
        }
    }

    // ---- the pieces every screen is made of ----

    private static int accent() {
        return UIManager.getInstance().getComponentStyle("RaisedButton").getBgColor();
    }

    private static Font font(boolean bold, float mm) {
        if (!Font.isTrueTypeFileSupported()) {
            return Font.getDefaultFont();
        }
        return Font.createTrueTypeFont(bold ? Font.NATIVE_MAIN_BOLD : Font.NATIVE_MAIN_REGULAR, mm);
    }

    // a new screen: the step it is in the stepper, a picture, a title and what it is for
    private void reset(String name, String[] steps, int current, char icon, String title, String lead) {
        body.removeAll();
        body.setName(name);
        footer.removeAll();
        stepper(steps, current);
        Container hero = new Container(BoxLayout.y());
        if (icon != 0) {
            hero.add(FlowLayout.encloseCenter(badge(icon)));
        }
        Label t = new Label(title);
        t.setName("Connect-title");
        t.getAllStyles().setFont(font(true, 4.6f));
        t.getAllStyles().setAlignment(Component.CENTER);
        hero.add(t);
        if (lead != null) {
            SpanLabel l = new SpanLabel(lead);
            l.setName("Connect-lead");
            // the theme's muted text, so it follows light and dark; only the size is set here
            l.setTextUIID("CardMeta");
            l.getTextAllStyles().setFont(font(false, 3.1f));
            l.getTextAllStyles().setAlignment(Component.CENTER);
            hero.add(l);
        }
        body.add(hero);
    }

    private static Label badge(char icon) {
        Label b = new Label();
        b.setName("Connect-illustration");
        b.putClientProperty("connect.icon", Character.valueOf(icon));
        styleBadge(b);
        return b;
    }

    private static void styleBadge(Label b) {
        char icon = ((Character) b.getClientProperty("connect.icon")).charValue();
        com.codename1.ui.plaf.Style st = b.getAllStyles();
        st.setFgColor(accent());
        st.setBorder(RoundBorder.create().color(accent()).opacity(36));
        st.setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        st.setBgTransparency(0);
        st.setPadding(2.5f, 2.5f, 2.5f, 2.5f);
        st.setMarginUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        st.setMargin(1, 2, 0, 0);
        b.setMaterialIcon(icon, 8);
    }

    // the stepper and the picture again, in the accent of the current appearance
    private void recolor() {
        if (lastSteps != null) {
            stepper(lastSteps, lastCurrent);
            // the dots are new components: laid out now, so the switch repaints them at
            // once rather than leaving the row empty until the next layout
            root.layoutContainer();
        }
        recolor(body);
    }

    private static void recolor(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Label && k.getClientProperty("connect.icon") != null) {
                styleBadge((Label) k);
            } else if (k instanceof Container) {
                recolor((Container) k);
            }
        }
    }

    // numbered dots joined by lines: done steps are ticked, the current one filled
    private void stepper(String[] steps, int current) {
        lastSteps = steps;
        lastCurrent = current;
        stepper.removeAll();
        if (steps == null) {
            stepper.setHidden(true);
            return;
        }
        stepper.setHidden(false);
        boolean titles = sheet || steps.length <= 3;
        for (int i = 0; i < steps.length; i++) {
            if (i > 0) {
                Label line = new Label();
                com.codename1.ui.plaf.Style ls = line.getAllStyles();
                ls.setBgColor(i <= current ? accent() : UIManager.getInstance().getComponentStyle("CardMeta").getFgColor());
                ls.setBgTransparency(i <= current ? 255 : 90);
                line.setPreferredW(Display.getInstance().convertToPixels(titles ? 8 : 3));
                line.setPreferredH(Math.max(2, Display.getInstance().convertToPixels(0.4f)));
                ls.setMarginUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
                ls.setMargin(2.6f, 0, 1, 1);
                stepper.add(line);
            }
            Label dot = new Label(i < current ? "" : String.valueOf(i + 1));
            dot.setName("Connect-dot-" + i);
            com.codename1.ui.plaf.Style ds = dot.getAllStyles();
            ds.setFont(font(true, 2.6f));
            ds.setAlignment(Component.CENTER);
            ds.setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
            ds.setBgTransparency(0);
            ds.setPadding(1.2f, 1.2f, 1.8f, 1.8f);
            int muted = UIManager.getInstance().getComponentStyle("CardMeta").getFgColor();
            if (i <= current) {
                ds.setBorder(RoundBorder.create().color(accent()));
                ds.setFgColor(0xffffff);
                if (i < current) {
                    dot.setMaterialIcon(FontImage.MATERIAL_CHECK, 2.6f);
                }
            } else {
                ds.setBorder(RoundBorder.create().color(muted).opacity(0).strokeColor(muted).stroke(1, false));
                ds.setFgColor(muted);
            }
            Container cell = new Container(BoxLayout.y());
            cell.add(FlowLayout.encloseCenter(dot));
            if (titles) {
                Label name = new Label(steps[i], i == current ? "Label" : "CardMeta");
                com.codename1.ui.plaf.Style ns = name.getAllStyles();
                ns.setFont(font(i == current, 2.5f));
                ns.setAlignment(Component.CENTER);
                cell.add(name);
            }
            stepper.add(cell);
        }
    }

    private SpanLabel text(Container into, String text) {
        SpanLabel s = new SpanLabel(text);
        s.getTextAllStyles().setFont(font(false, 3f));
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

    private Label cardTitle(Container c, String text, char icon) {
        Label t = new Label(text);
        t.setUIID("CardTitle");
        if (icon != 0) {
            t.setMaterialIcon(icon);
        }
        c.add(t);
        return t;
    }

    // the footer, right-aligned: Cancel first, then the way back, then the way on
    private void buttons(Button... bs) {
        footer.removeAll();
        footer.add(secondary("Cancel", "Connect-close", this::close));
        for (Button b : bs) {
            if (b != null) {
                footer.add(b);
            }
        }
    }

    private static Component find(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            if (name.equals(c.getComponentAt(i).getName())) {
                return c.getComponentAt(i);
            }
        }
        return null;
    }

    private void done() {
        body.scrollRectToVisible(0, 0, 1, 1, body);
        if (form instanceof Dialog && form.isVisible()) {
            ((Dialog) form).growOrShrink();
        }
        form.revalidate();
    }

    // ---- Google Drive for desktop: the only way Google Drive is reached ----

    /// Opens the guide that installs Google Drive for desktop and notices its folder by
    /// itself. Google Drive is reached only through that folder: the app signs in to no
    /// Google account and calls no Google server.
    ///
    /// #### Parameters
    ///
    /// - `connected`: runs once the folder is found, when the person opens the drive
    public static void showGoogleDesktop(Runnable connected) {
        ConnectDrive c = new ConnectDrive(null, connected);
        c.previous = CN.getCurrentForm();
        if (driveFound()) {
            c.found();
        } else {
            c.install();
        }
        c.present();
    }

    /// A Google Drive guide that is built but not shown, for a test.
    ///
    /// #### Returns
    ///
    /// the guide
    static ConnectDrive createGoogleDesktop() {
        return new ConnectDrive(null, null);
    }

    private static final String[] INSTALL_STEPS = {"Install Drive", "Sign in to Drive", "Open your files"};

    private static boolean driveFound() {
        return !SyncedFolders.of(SyncedFolders.detect(), SyncedFolders.GOOGLE).isEmpty();
    }

    void install() {
        // Google makes Drive for desktop for macOS and Windows only; office.os stands in for
        // the platform where a test fakes another one
        String os = CN.getProperty("office.os", null);
        boolean linux = "linux".equals(os == null || os.length() == 0 ? CN.getPlatformName() : os);
        boolean phone = !CN.isDesktop() && (os == null || os.length() == 0);
        if (phone) {
            reset("Connect-install", null, 0, FontImage.MATERIAL_INSTALL_DESKTOP, "Google Drive",
                    "Drive for desktop is Google's app for computers. On this device, open a file from the Google "
                            + "Drive app with Open..., or save it as a Word, Excel or PowerPoint file on a computer "
                            + "with Drive for desktop.");
            buttons();
            done();
            return;
        }
        reset("Connect-install", INSTALL_STEPS, 0, FontImage.MATERIAL_INSTALL_DESKTOP, "Connect Google Drive",
                linux ? "Google makes Drive for desktop for macOS and Windows only, so Google Drive is not "
                        + "available on Linux. Files on this computer and in OneDrive open as usual."
                        : "Install Google Drive for desktop and your Drive appears in the sidebar. Quantum Office "
                        + "opens and saves those files directly, with no accounts or keys to set up here.");
        if (!linux) {
            Container c = card();
            cardTitle(c, "How it works", FontImage.MATERIAL_SYNC);
            text(c, "Drive for desktop is Google's own app. It keeps your Drive in a folder on this computer"
                    + " and uploads every change. Your Google Docs, Sheets and Slides show up too, and open in"
                    + " the browser.");
        }
        buttons(linux ? null : primary("Download Drive for desktop", "Connect-download", () -> {
            CN.execute(DRIVE_DOWNLOAD);
            looking(false);
        }), linux ? null : secondary("I've installed it", "Connect-recheck", () -> looking(true)));
        done();
    }

    // waiting for Drive's folder to appear; found at once when the person says it is installed
    void looking(boolean checkNow) {
        if (SyncedFolders.needsGrant()) {
            // a sandboxed Mac cannot see Drive's folder appear; the person points at it once
            choose(SyncedFolders.GOOGLE);
            return;
        }
        if (checkNow && driveFound()) {
            found();
            return;
        }
        reset("Connect-looking", INSTALL_STEPS, 1, FontImage.MATERIAL_ACCOUNT_CIRCLE, "Sign in to Drive for desktop",
                "Open Drive for desktop once it is installed and sign in with your Google account. This window "
                        + "notices your Drive folder by itself.");
        Container c = card();
        Container spin = new Container(new FlowLayout(Component.CENTER, Component.CENTER));
        InfiniteProgress progress = new InfiniteProgress();
        // the spinner over the sheet's own colour, not a white square in dark mode
        progress.getAllStyles().setBgTransparency(0);
        spin.add(progress);
        Label w = new Label("Looking for your Drive folder...");
        w.setUIID("CardMeta");
        spin.add(w);
        c.add(spin);
        if (checkNow) {
            SpanLabel note = text(c, "Not found yet. Drive for desktop creates the folder after you sign in to it;"
                    + " it can take a minute.");
            note.setName("Connect-not-found");
        }
        final String mine = body.getName();
        UITimer.timer(1500, true, form, () -> {
            if (mine.equals(body.getName()) && driveFound()) {
                found();
            }
        });
        buttons(secondary("Back", "Connect-back", this::install),
                secondary("Download again", "Connect-download", () -> CN.execute(DRIVE_DOWNLOAD)),
                primary("I've installed it", "Connect-recheck", () -> looking(true)));
        done();
    }

    void found() {
        List<SyncedFolders.Folder> g = SyncedFolders.of(SyncedFolders.detect(), SyncedFolders.GOOGLE);
        String who = g.isEmpty() ? null : g.get(0).getAccount();
        reset("Connect-success", INSTALL_STEPS, 3, (char) 0, "Google Drive is ready",
                (who != null ? who + "'s Drive" : "Your Drive") + " is in the sidebar under Locations. Files "
                        + "you save there sync through Drive for desktop.");
        body.addComponent(0, FlowLayout.encloseCenter(new CheckMark()));
        Label acct = new Label(who != null ? who : "Google Drive");
        acct.setName("Connect-account");
        acct.setUIID("CardMeta");
        acct.getAllStyles().setAlignment(Component.CENTER);
        body.add(acct);
        buttons(primary("Open Google Drive", "Connect-open", this::finish));
        // nothing left to cancel
        footer.removeComponent(find(footer, "Connect-close"));
        done();
    }

    // ---- connecting a synced folder on a sandboxed build ----

    // the place key of the folder connected last, for showSyncedFolders' callback
    private String connectedKey;

    private static final String[] CHOOSE_STEPS = {"Choose a service", "Pick its folder", "Open your files"};

    /// The guided, one-time connection of a synced folder -- Google Drive, OneDrive, Dropbox,
    /// iCloud Drive, Box or any folder -- for a sandboxed build, where the app may not look
    /// for them itself. Each one is a single pick in the folder panel, which opens where the
    /// service keeps its folder; the app keeps access from then on, across restarts.
    ///
    /// #### Parameters
    ///
    /// - `connected`: receives the new folder's place key once the person opens it
    public static void showSyncedFolders(final com.codename1.util.SuccessCallback<String> connected) {
        final ConnectDrive[] self = new ConnectDrive[1];
        ConnectDrive c = new ConnectDrive(null, () -> {
            if (self[0].connectedKey != null) {
                connected.onSucess(self[0].connectedKey);
            }
        });
        self[0] = c;
        c.previous = CN.getCurrentForm();
        c.services();
        c.present();
    }

    /// Asks again for a folder the person used before and the app can no longer open: on a
    /// sandboxed Mac a folder is reachable only once picked in the folder panel, so the first
    /// sandboxed build found Dropbox gone where every earlier build had found it by itself.
    /// The guide opens straight at that service's step, saying why, instead of the file list
    /// silently falling back to this Mac's files.
    ///
    /// #### Parameters
    ///
    /// - `service`: the service of the folder, such as Dropbox
    /// - `connected`: receives the folder's place key once the person opens it
    public static void showReconnect(String service, final com.codename1.util.SuccessCallback<String> connected) {
        final ConnectDrive[] self = new ConnectDrive[1];
        ConnectDrive c = new ConnectDrive(null, () -> {
            if (self[0].connectedKey != null) {
                connected.onSucess(self[0].connectedKey);
            }
        });
        self[0] = c;
        c.previous = CN.getCurrentForm();
        c.reconnecting = true;
        c.choose(service);
        c.present();
    }

    private boolean reconnecting;

    void services() {
        reset("Connect-services", CHOOSE_STEPS, 0, FontImage.MATERIAL_CREATE_NEW_FOLDER, "Connect a folder",
                "Your cloud service's app keeps your files in a folder on this Mac. Choose the service and "
                        + "point Quantum Office at its folder once; it opens and saves there from then on.");
        Container c = card();
        String[] keys = {SyncedFolders.GOOGLE, SyncedFolders.MICROSOFT, SyncedFolders.DROPBOX,
            SyncedFolders.ICLOUD, SyncedFolders.BOX, SyncedFolders.FOLDER};
        for (final String k : keys) {
            String label = SyncedFolders.FOLDER.equals(k) ? "Another folder" : SyncedFolders.serviceName(k);
            Button b = secondary(label, "Connect-service-" + k, () -> choose(k));
            c.add(b);
        }
        buttons();
        done();
    }

    // the one instruction before the folder panel: where to look, and that it is asked once
    void choose(final String service) {
        String name = SyncedFolders.serviceName(service);
        boolean any = SyncedFolders.FOLDER.equals(service);
        String where;
        if (SyncedFolders.ICLOUD.equals(service)) {
            where = "The panel opens in iCloud Drive. Choose it, or the folder in it you keep documents in, "
                    + "and click Open.";
        } else if (any) {
            where = "Choose any folder and click Open. It appears in the sidebar under Locations.";
        } else {
            where = "The panel opens in the folder macOS keeps cloud services in. Select the " + name
                    + " folder" + (SyncedFolders.GOOGLE.equals(service) ? " (or My Drive inside it)" : "")
                    + " and click Open. If it is not there, open " + name + "'s app and sign in first.";
        }
        reset("Connect-choose", CHOOSE_STEPS, 1, FontImage.MATERIAL_FOLDER_OPEN,
                any ? "Choose a folder" : "Choose your " + name + " folder",
                (reconnecting ? "Quantum Office needs your permission to open your " + name
                        + " folder again. " : "")
                        + "macOS asks you once which folder Quantum Office may use. " + where);
        buttons(secondary("Back", "Connect-back", this::services),
                primary(any ? "Choose folder..." : "Choose " + name + " folder...", "Connect-choose-open",
                        () -> SyncedFolders.connect(service, f -> {
                            if (f != null) {
                                chosen(f);
                            }
                            // cancelled: the same screen stays, with nothing to apologise for
                        })));
        done();
    }

    void chosen(SyncedFolders.Folder f) {
        connectedKey = f.getKey();
        reset("Connect-success", CHOOSE_STEPS, 3, (char) 0, f.getLabel() + " is ready",
                f.getLabel() + " is in the sidebar under Locations, and stays there when you restart "
                        + "Quantum Office.");
        body.addComponent(0, FlowLayout.encloseCenter(new CheckMark()));
        buttons(secondary("Connect another", "Connect-another", this::services),
                primary("Open " + f.getLabel(), "Connect-open", this::finish));
        footer.removeComponent(find(footer, "Connect-close"));
        done();
    }

    // ---- registering a client of one's own ----

    private String[] setupSteps() {
        String[] out = new String[provider.steps.size() + 2];
        for (int i = 0; i < provider.steps.size(); i++) {
            out[i] = "Step " + (i + 1);
        }
        out[provider.steps.size()] = "Client ID";
        out[provider.steps.size() + 1] = "Sign in";
        return out;
    }

    void intro() {
        reset("Connect-intro", null, 0, FontImage.MATERIAL_CLOUD_QUEUE, "Connect " + provider.name,
                "Have the " + provider.name + " app? Its folder shows in the sidebar by itself, with no setup.");
        Container c = card();
        cardTitle(c, "Why a setup step?", FontImage.MATERIAL_INFO_OUTLINE);
        text(c, provider.why);
        Container s = card();
        cardTitle(s, provider.steps.size() + 1 + " short steps", FontImage.MATERIAL_CHECKLIST);
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < provider.steps.size(); i++) {
            list.append(i + 1).append(". ").append(provider.steps.get(i).title).append('\n');
        }
        list.append(provider.steps.size() + 1).append(". Paste the client ID here and sign in");
        text(s, list.toString());
        buttons(secondary("I already have a client ID", "Connect-have-id", () -> step(provider.steps.size())),
                primary("Start setup", "Connect-start", () -> step(0)));
        done();
    }

    // the screen before the first setup step
    private void beforeSetup() {
        intro();
    }

    void step(final int index) {
        if (index >= provider.steps.size()) {
            paste();
            return;
        }
        Step st = provider.steps.get(index);
        reset("Connect-step-" + index, setupSteps(), index, FontImage.MATERIAL_SETTINGS, st.title, null);
        Container c = card();
        text(c, st.body);
        if (st.url != null) {
            final String url = st.url;
            Button open = primary(st.urlLabel, "Connect-open-console", () -> CN.execute(url));
            open.setMaterialIcon(FontImage.MATERIAL_OPEN_IN_NEW);
            c.add(FlowLayout.encloseIn(open));
        }
        if (st.values.length > 0) {
            Container v = card();
            cardTitle(v, "Enter these values", FontImage.MATERIAL_EDIT_NOTE);
            for (int i = 0; i + 1 < st.values.length; i += 2) {
                Label name = new Label(st.values[i]);
                name.setUIID("FieldLabel");
                final String value = st.values[i + 1];
                SpanLabel val = new SpanLabel(value);
                Button copy = new Button("Copy");
                copy.setName("Connect-copy-" + i / 2);
                copy.setMaterialIcon(FontImage.MATERIAL_CONTENT_COPY);
                copy.addActionListener(e -> {
                    Display.getInstance().copyToClipboard(value);
                    copy.setText("Copied");
                    copy.repaint();
                });
                v.add(name).add(BorderLayout.centerEastWest(val, copy, null));
            }
        }
        buttons(secondary("Back", "Connect-back", () -> {
            if (index == 0) {
                beforeSetup();
            } else {
                step(index - 1);
            }
        }), primary("Continue", "Connect-next", () -> step(index + 1)));
        done();
    }

    void paste() {
        final int index = provider.steps.size();
        reset("Connect-step-" + index, setupSteps(), index, FontImage.MATERIAL_VPN_KEY, "Paste the client ID",
                "Paste the Application (client) ID from the registration's Overview page. It is kept on "
                    + "this computer only.");
        final Container c = card();
        Label il = new Label("Client ID");
        il.setUIID("FieldLabel");
        final TextField id = new TextField(account.usesUserClient() ? account.clientId() : "",
                "1a2b3c4d-1111-2222-3333-123456789abc", 40, TextField.ANY);
        id.setName("Connect-clientId");
        c.add(il).add(id);
        final SpanLabel problem = new SpanLabel("");
        problem.setName("Connect-validation");
        c.add(problem);
        final Button go = primary("Connect " + provider.name, "Connect-go", () -> {
            account.setUserClient(id.getText(), null);
            signIn();
        });
        Runnable check = () -> {
            String why = checkClientId(provider.key, id.getText());
            boolean typed = id.getText().trim().length() > 0;
            problem.setText(why == null || !typed ? "" : why);
            go.setEnabled(why == null);
            c.revalidate();
        };
        id.addDataChangedListener((type, i) -> check.run());
        check.run();
        buttons(secondary("Back", "Connect-back", () -> {
            if (index == 0) {
                beforeSetup();
            } else {
                step(index - 1);
            }
        }), go);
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

    private String[] signInSteps() {
        return account.usesUserClient() ? setupSteps() : new String[] {"Sign in", "Allow access", "Done"};
    }

    private int signInIndex() {
        return account.usesUserClient() ? provider.steps.size() + 1 : 0;
    }

    void waiting() {
        String service = CloudLocations.MICROSOFT.equals(provider.key) ? "Microsoft" : "Google";
        reset("Connect-waiting", signInSteps(), signInIndex(), FontImage.MATERIAL_OPEN_IN_BROWSER,
                "Finish signing in in your browser",
                "Your browser opened the " + provider.name + " sign-in page. Choose your account and allow access "
                        + "to your files; this window continues by itself.");
        Container c = card();
        Container spin = new Container(new FlowLayout(Component.CENTER, Component.CENTER));
        InfiniteProgress progress = new InfiniteProgress();
        // the spinner over the sheet's own colour, not a white square in dark mode
        progress.getAllStyles().setBgTransparency(0);
        spin.add(progress);
        Label t = new Label("Waiting for " + service + "...");
        t.setUIID("CardMeta");
        spin.add(t);
        c.add(spin);
        Container row = new Container(new FlowLayout(Component.CENTER));
        row.add(secondary("Open the browser again", "Connect-reopen", () -> {
            if (pendingUrl != null) {
                CN.execute(pendingUrl);
            }
        }));
        row.add(secondary("Start over", "Connect-restart", () -> {
            CloudAccounts.cancelSignIn();
            signIn();
        }));
        c.add(row);
        browserErrors();
        buttons();
        // Cancel here stops the sign-in and says what happened, rather than closing
        footer.removeAll();
        footer.add(secondary("Cancel", "Connect-cancel", () -> {
            attempt++;
            CloudAccounts.cancelSignIn();
            failure(SignInException.Kind.CANCELLED, null);
        }));
        done();
    }

    // the errors a provider shows only in the browser, each with the step that fixes it
    private void browserErrors() {
        if (!account.usesUserClient() || provider.browserErrors.isEmpty()) {
            return;
        }
        Container c = card();
        cardTitle(c, "Seeing an error in the browser?", FontImage.MATERIAL_HELP_OUTLINE);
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
        String[] steps = signInSteps();
        reset("Connect-success", steps, steps.length, (char) 0, "Connected to " + provider.name,
                provider.name + " is now in the sidebar under Locations. Open a file there to edit it; saving "
                        + "writes it back to " + provider.name + ".");
        body.addComponent(0, FlowLayout.encloseCenter(new CheckMark()));
        Label t = new Label(who != null ? who : "Signed in");
        t.setName("Connect-account");
        t.setUIID("CardMeta");
        t.getAllStyles().setAlignment(Component.CENTER);
        body.add(t);
        buttons(primary("Open " + provider.name, "Connect-open", this::finish));
        // nothing left to cancel
        footer.removeComponent(find(footer, "Connect-close"));
        done();
    }

    void failure(SignInException.Kind kind, String detail) {
        boolean own = account.usesUserClient();
        final String[] next = nextStep(provider.key, kind, own);
        reset("Connect-failure", signInSteps(), signInIndex(), FontImage.MATERIAL_ERROR_OUTLINE, next[0], next[1]);
        Container c = card();
        Container row = new Container(new FlowLayout(Component.CENTER));
        if (kind == SignInException.Kind.API_DISABLED && provider.steps.size() > 1
                && provider.steps.get(1).url != null) {
            final String url = provider.steps.get(1).url;
            row.add(secondary(provider.steps.get(1).urlLabel, "Connect-open-console", () -> CN.execute(url)));
            row.add(secondary("Sign in again", "Connect-retry", this::signIn));
        }
        if (own && !next[3].startsWith("step:")) {
            row.add(secondary("Check the setup", "Connect-setup", () -> step(0)));
        }
        if (row.getComponentCount() > 0) {
            c.add(row);
        }
        if (detail != null && detail.length() > 0) {
            SpanLabel d = new SpanLabel("Details: " + detail);
            d.setTextUIID("CardMeta");
            c.add(d);
        }
        if (c.getComponentCount() == 0) {
            body.removeComponent(c);
        }
        if (kind == SignInException.Kind.TIMEOUT) {
            browserErrors();
        }
        buttons(primary(next[2], "Connect-next-step", () -> {
            if ("retry".equals(next[3])) {
                signIn();
            } else {
                step(Integer.parseInt(next[3].substring(5)));
            }
        }));
        done();
    }

    /// The success mark: a filled circle whose tick draws itself in.
    static final class CheckMark extends Component {
        private final long start = System.currentTimeMillis();
        private static final int DURATION = 600;

        CheckMark() {
            setName("Connect-check");
            getAllStyles().setMarginUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
            getAllStyles().setMargin(1, 2, 0, 0);
            getAllStyles().setBgTransparency(0);
        }

        @Override
        protected void initComponent() {
            super.initComponent();
            Form f = getComponentForm();
            if (f != null) {
                f.registerAnimated(this);
            }
        }

        @Override
        protected void deinitialize() {
            Form f = getComponentForm();
            if (f != null) {
                f.deregisterAnimated(this);
            }
            super.deinitialize();
        }

        private float progress() {
            return Math.min(1f, (System.currentTimeMillis() - start) / (float) DURATION);
        }

        @Override
        public boolean animate() {
            return progress() < 1f || super.animate();
        }

        @Override
        protected Dimension calcPreferredSize() {
            int s = Display.getInstance().convertToPixels(13);
            return new Dimension(s, s);
        }

        @Override
        public void paint(Graphics g) {
            float p = progress();
            // the circle pops in over the first half, the tick draws over the whole
            float grow = Math.min(1f, p * 2f);
            int full = Math.min(getWidth(), getHeight());
            int d = Math.max(1, (int) (full * (0.7f + 0.3f * grow)));
            int x = getX() + (getWidth() - d) / 2;
            int y = getY() + (getHeight() - d) / 2;
            g.setAntiAliased(true);
            g.setColor(accent());
            g.fillArc(x, y, d, d, 0, 360);
            g.setColor(0xffffff);
            float tick = Math.max(0f, (p - 0.3f) / 0.7f);
            int cx = getX() + getWidth() / 2;
            int cy = getY() + getHeight() / 2;
            float u = full / 100f;
            float[][] pts = {{-22 * u, 0}, {-6 * u, 16 * u}, {24 * u, -16 * u}};
            float total = 2f;
            float drawn = tick * total;
            int w = Math.max(2, (int) (7 * u));
            for (int i = 0; i < 2 && drawn > 0; i++) {
                float f = Math.min(1f, drawn);
                float ex = pts[i][0] + (pts[i + 1][0] - pts[i][0]) * f;
                float ey = pts[i][1] + (pts[i + 1][1] - pts[i][1]) * f;
                GeneralPath path = new GeneralPath();
                path.moveTo(cx + pts[i][0], cy + pts[i][1]);
                path.lineTo(cx + ex, cy + ey);
                g.drawShape(path, new Stroke(w, Stroke.CAP_ROUND, Stroke.JOIN_ROUND, 1f));
                drawn -= 1f;
            }
        }
    }
}
