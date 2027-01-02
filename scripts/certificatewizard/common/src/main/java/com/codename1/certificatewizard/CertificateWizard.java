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
package com.codename1.certificatewizard;

import com.codename1.certificatewizard.api.CloudSigningService;
import com.codename1.certificatewizard.api.MockSigningService;
import com.codename1.certificatewizard.api.SigningError;
import com.codename1.certificatewizard.api.SigningService;
import com.codename1.certificatewizard.api.SigningState;
import com.codename1.certificatewizard.api.WizardDecisions;
import com.codename1.certificatewizard.project.ProjectBinding;
import com.codename1.certificatewizard.project.ProjectIO;
import com.codename1.certificatewizard.project.AndroidKeystoreProvider;
import com.codename1.certificatewizard.project.SigningAssetInstaller;
import com.codename1.components.InteractionDialog;
import com.codename1.components.SpanLabel;
import com.codename1.components.ToastBar;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Log;
import com.codename1.io.NetworkEvent;
import com.codename1.io.Preferences;
import com.codename1.io.Util;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.Toolbar;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.plaf.Border;
import com.codename1.ui.plaf.UIManager;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import com.codename1.annotations.buildhints.*;

@Android(themeMode = ThemeMode.MODERN)
@Build(nativeTheme = ThemeMode.MODERN)
@DesktopBuild(height = 820, interactiveScrollbars = Toggle.ON, themeMode = "native", titleBar = DesktopTitleBar.NATIVE, width = 1260)
@Ios(themeMode = ThemeMode.MODERN)
public class CertificateWizard extends Lifecycle {
    public enum Section { OVERVIEW, CREDENTIAL, CERTIFICATES, BUNDLES, DEVICES, PROFILES, APNS, MAC, ANDROID, WINDOWS, MAINTENANCE }

    private static final String ASC_API_KEYS_URL = "https://appstoreconnect.apple.com/access/integrations/api";
    private static final String PREF_DARK_MODE = "certificatewizard.darkMode";
    private static final String PREF_FONT_DELTA = "certificatewizard.fontDeltaPx";
    private static final String PREF_CREDENTIAL_CONFIGURED = "certificatewizard.credentialConfigured";
    private static final String PREF_CREDENTIAL_KEY_ID = "certificatewizard.credentialKeyId";
    private static final String PREF_CREDENTIAL_ISSUER_ID = "certificatewizard.credentialIssuerId";
    private static final String PROFILE_DEVELOPMENT = "IOS_APP_DEVELOPMENT";
    private static final String PROFILE_APP_STORE = "IOS_APP_STORE";
    private static final String PROFILE_MAC_STORE = "MAC_APP_STORE";
    private static final String PROFILE_MAC_DIRECT = "MAC_APP_DIRECT";

    private static SigningService injectedService;
    private static AndroidKeystoreProvider androidKeystoreProvider;
    private Boolean appRecordExists;
    /// A question to App Store Connect is on its way, so a re-render does not ask again.
    private boolean appRecordPending;
    /// Which saved key the answer above belongs to. An app record is a fact about one
    /// Apple account: after another key is stored, the last account's "Ready" said nothing
    /// about this one, and an answer still on its way was the old account's too.
    private int appRecordAccount;
    private boolean appRecordAnswered;
    /// The card on screen now. The answer can arrive after the page was rebuilt, and it
    /// belongs on the card that is showing, not the one that asked.
    private Label appRecordMetaLabel;
    private Button appRecordCreate;
    /// Application certificates this session already generated an installer for, so the
    /// install that follows cannot generate a second one in a loop.
    private final java.util.Set<Long> installerAttempted = new java.util.HashSet<Long>();
    private static CertificateWizard activeWizard;
    private static boolean edtErrorHandlerInstalled;
    private static boolean networkErrorHandlerInstalled;

    private SigningService service;
    private SigningState state = SigningState.empty();
    private Section section = Section.OVERVIEW;
    private Form form;
    private Container page;
    private ProjectBinding binding;
    private String userEmail = "";
    private String token = "";
    private String latestCertificatePath = "";
    private String latestCertificatePassword = "";
    private String latestProfilePath = "";
    private boolean latestAssetsDebug;
    private boolean darkMode;
    private int fontDeltaPx;
    private boolean assumedCredentialConfigured;
    private float fontPinchAccumulator = 1f;
    private final String[] tableFilters = new String[Section.values().length];
    private final int[] tableSortColumns = new int[Section.values().length];
    private final boolean[] tableSortAscending = new boolean[Section.values().length];
    private Container messageHost;
    private String pageMessage = "";
    private boolean pageMessageWarn;
    private String pageMessageActionText;
    private Runnable pageMessageAction;

    public static void setServiceForTesting(SigningService s) {
        injectedService = s;
    }

    public static void setAndroidKeystoreProvider(AndroidKeystoreProvider provider) {
        androidKeystoreProvider = provider;
    }

    public static void adjustActiveFontSizeForDesktopShortcut(int deltaPx) {
        CertificateWizard wizard = activeWizard;
        if (wizard != null) {
            CN.callSerially(() -> wizard.adjustFontSize(deltaPx));
        }
    }

    @Override
    public void runApp() {
        installEdtErrorHandler();
        initTableState();
        Toolbar.setGlobalToolbar(true);
        // On the desktop CN.isDarkMode() is the OS appearance, read once at launch, so the
        // wizard follows the platform until the user picks a side with the toggle.
        // certificatewizard.darkMode forces either one, which is how CI renders both.
        darkMode = Preferences.get(PREF_DARK_MODE, Boolean.TRUE.equals(CN.isDarkMode()));
        String forcedDark = System.getProperty("certificatewizard.darkMode");
        if ("true".equals(forcedDark) || "false".equals(forcedDark)) {
            darkMode = "true".equals(forcedDark);
        }
        String forcedSection = System.getProperty("certificatewizard.section");
        if (forcedSection != null) {
            for (Section candidate : Section.values()) {
                if (candidate.name().equalsIgnoreCase(forcedSection.replace('-', '_'))) {
                    section = candidate;
                    break;
                }
            }
        }
        fontDeltaPx = Preferences.get(PREF_FONT_DELTA, 0);
        CN.setDarkMode(Boolean.valueOf(darkMode));
        applyThemeForCurrentScheme();
        binding = ProjectIO.loadBinding();
        if (projectBundleIdentifier() == null) {
            // Everything here is an operation on ONE project's identifiers: which App IDs
            // are its own, which profile to preselect, which push hint to read, what
            // automatic setup registers. Without the project's package name none of those
            // questions has an answer, and the placeholder that used to stand in for it --
            // com.example.app -- is a real identifier somebody's account can hold. It was
            // then treated as this project's own: the account was narrowed to it, it was
            // preselected, and Create would submit a profile for an app the developer has
            // nothing to do with. There is no useful unbound mode to preserve, so the
            // wizard says so and stops.
            showLaunchFailure();
            return;
        }
        userEmail = firstNonEmpty(System.getProperty("certificatewizard.user"),
                binding == null ? null : binding.user(), "Not signed in");
        token = firstNonEmpty(System.getProperty("certificatewizard.token"), binding == null ? null : binding.token(), "");
        seedCredentialState();

        if (injectedService != null) {
            service = injectedService;
        } else if ("true".equals(firstNonEmpty(System.getProperty("certificatewizard.mock"), null, "false"))) {
            service = new MockSigningService();
        } else {
            String baseUrl = firstNonEmpty(System.getProperty("certificatewizard.baseUrl"),
                    binding == null ? null : binding.baseUrl(), CloudSigningService.DEFAULT_BASE_URL);
            String out = binding == null ? null : binding.outputDir();
            service = new CloudSigningService(baseUrl, token, out);
        }

        form = new Form("Codename One Certificate Wizard", new BorderLayout()) {
            @Override
            public void keyPressed(int keyCode) {
                if (handleFontShortcut(keyCode)) {
                    return;
                }
                super.keyPressed(keyCode);
            }

            @Override
            protected boolean pinch(float scale) {
                handleFontPinch(scale);
                return true;
            }

            @Override
            protected void pinchReleased(int x, int y) {
                fontPinchAccumulator = 1f;
                super.pinchReleased(x, y);
            }
        };
        form.setUIID("CWForm");
        form.getToolbar().setUIID("CWChrome");
        form.getTextSelection().setEnabled(true);
        installMenuCommands();
        buildShell();
        form.show();
        reload();
    }

    /// Refreshes the theme once the dark flag is known.
    ///
    /// The look and feel bakes the check box glyphs from the CheckBox style at refresh time, and
    /// which of CheckBox / $DarkCheckBox that resolves to is read from the dark flag right then.
    /// Refreshing before CN.setDarkMode coloured the boxes for the scheme the platform reported
    /// rather than the one the stored preference selects.
    ///
    /// The desktop scrollbar needs nothing here any more. This theme layers the native one
    /// (includeNativeBool), so the @interactiveScrollBool the port injects into it stays in the
    /// property table instead of being replaced along with it.
    private void applyThemeForCurrentScheme() {
        UIManager.getInstance().refreshTheme();
    }

    private void seedCredentialState() {
        boolean configured = Preferences.get(PREF_CREDENTIAL_CONFIGURED, token != null && token.length() > 0);
        if (!configured) {
            return;
        }
        assumedCredentialConfigured = true;
        String keyId = Preferences.get(PREF_CREDENTIAL_KEY_ID, "Stored");
        String issuerId = Preferences.get(PREF_CREDENTIAL_ISSUER_ID, "");
        state = new SigningState(new SigningState.Credential(true, keyId, issuerId), null, null, null, null, null, null);
    }

    private void initTableState() {
        for (int i = 0; i < tableSortAscending.length; i++) {
            tableSortAscending[i] = true;
        }
    }

    private void installEdtErrorHandler() {
        activeWizard = this;
        if (edtErrorHandlerInstalled) {
            return;
        }
        edtErrorHandlerInstalled = true;
        networkErrorHandlerInstalled = true;
        CN.addNetworkErrorListener(evt -> {
            evt.consume();
            CertificateWizard wizard = activeWizard;
            if (wizard != null) {
                if (CN.isEdt()) {
                    wizard.handleNetworkError(evt);
                } else {
                    CN.callSerially(() -> wizard.handleNetworkError(evt));
                }
            }
        });
        CN.addEdtErrorHandler(evt -> {
            evt.consume();
            Throwable err = evt.getSource() instanceof Throwable ? (Throwable)evt.getSource() : null;
            if (err != null) {
                Log.e(err);
            }
            CertificateWizard wizard = activeWizard;
            if (wizard != null) {
                wizard.showUnhandledEdtError(err);
            }
        });
    }

    void showUnhandledEdtError(Throwable err) {
        String message = "An internal application error occurred.";
        if (err != null) {
            message = friendlyMessage(err);
        }
        showPageMessage(message, true);
    }

    public Form getForm() {
        return form;
    }

    public SigningState getState() {
        return state;
    }

    public Section getSection() {
        return section;
    }

    static boolean isEdtErrorHandlerInstalledForTesting() {
        return edtErrorHandlerInstalled;
    }

    static boolean isNetworkErrorHandlerInstalledForTesting() {
        return networkErrorHandlerInstalled;
    }

    @Override
    protected void handleNetworkError(NetworkEvent err) {
        err.consume();
        if (err.getError() != null) {
            Log.e(err.getError());
        }
        String message = err.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = err.getError() == null ? null : err.getError().getMessage();
        }
        if (message == null || message.trim().isEmpty()) {
            message = "Network request failed";
        }
        if (err.getResponseCode() > 0) {
            message = "Codename One cloud request failed (HTTP " + err.getResponseCode() + "): " + message;
        }
        showPageMessage(message, true);
    }

    public void refreshUI() {
        buildShell();
    }

    private void buildShell() {
        form.removeAll();
        form.setUIID("CWForm");
        form.getToolbar().setUIID("CWChrome");
        form.add(BorderLayout.NORTH, topBar());
        form.add(BorderLayout.WEST, sidebar());
        page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setUIID("CWPage");
        form.add(BorderLayout.CENTER, page);
        renderPage();
        applyFontScale(form);
        form.revalidate();
    }

    /// The strip under the window title. The window already carries the tool's name, so this
    /// names what the tool is working on -- the project and its identifier -- and holds the
    /// account-wide actions. The appearance follows the system; View > Toggle Dark Mode
    /// overrides it, so there is no button for it here.
    private Container topBar() {
        Container bar = new Container(new BorderLayout());
        bar.setUIID("CWChrome");
        Container left = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
        ProjectDefaults defaults = projectDefaults();
        Label logo = new Label(defaults.appName);
        logo.setUIID("CWLogo");
        logo.setName("chrome.project");
        logo.setTextSelectionEnabled(true);
        Label title = new Label(firstNonEmpty(projectBundleIdentifier(), ""));
        title.setUIID("CWTitle");
        title.setName("chrome.bundleId");
        title.setTextSelectionEnabled(true);
        left.add(logo).add(title);
        Container right = new Container(new FlowLayout(Component.RIGHT, Component.CENTER));
        right.setUIID("CWToolbarActions");
        Button status = new Button(state.credential.configured() ? "API key connected" : "API key missing");
        status.setUIID(state.credential.configured() ? "CWStatus" : "CWStatusOff");
        status.setName("pill.credential");
        status.setTooltip("App Store Connect API key");
        status.addActionListener(e -> go(Section.CREDENTIAL));
        Label email = new Label(userEmail);
        email.setUIID("CWEmail");
        email.setTextSelectionEnabled(true);
        Button refresh = iconButton(FontImage.MATERIAL_REFRESH, "Refresh", "btn.refresh");
        refresh.addActionListener(e -> reload());
        right.add(email).add(status);
        if (state.credential.configured()) {
            Button auto = button("Auto Setup", "btn.autoSetup", "CWOutline");
            auto.setMaterialIcon(FontImage.MATERIAL_BOLT, 2.6f);
            auto.setTooltip("Create and install everything this project needs to be signed");
            auto.addActionListener(e -> autoSetupCurrentProject());
            right.add(auto);
        }
        right.add(refresh);
        bar.add(BorderLayout.WEST, left);
        bar.add(BorderLayout.EAST, right);
        return bar;
    }

    private Container sidebar() {
        Container side = new Container(BoxLayout.y());
        side.setUIID("CWSidebar");
        label(side, "Workspace", "CWNavLabel");
        nav(side, Section.OVERVIEW, FontImage.MATERIAL_DASHBOARD, "Overview", null);
        nav(side, Section.CREDENTIAL, FontImage.MATERIAL_VPN_KEY, "ASC API Key", null);
        label(side, "Apple signing", "CWNavLabel");
        nav(side, Section.CERTIFICATES, FontImage.MATERIAL_CARD_MEMBERSHIP, "Certificates", state.certificates.size());
        nav(side, Section.BUNDLES, FontImage.MATERIAL_APPS, "Bundle IDs", state.bundleIds.size());
        nav(side, Section.DEVICES, FontImage.MATERIAL_PHONE_IPHONE, "Devices", state.devices.size());
        nav(side, Section.PROFILES, FontImage.MATERIAL_DESCRIPTION, "Profiles", state.profiles.size());
        label(side, "Push", "CWNavLabel");
        nav(side, Section.APNS, FontImage.MATERIAL_NOTIFICATIONS, "APNs Keys", state.apnsKeys.size());
        label(side, "Other platforms", "CWNavLabel");
        nav(side, Section.MAC, FontImage.MATERIAL_LAPTOP_MAC, "Mac", null);
        nav(side, Section.ANDROID, FontImage.MATERIAL_ANDROID, "Android", null);
        nav(side, Section.WINDOWS, FontImage.MATERIAL_DESKTOP_WINDOWS, "Windows", null);
        label(side, "Maintenance", "CWNavLabel");
        nav(side, Section.MAINTENANCE, FontImage.MATERIAL_DELETE_SWEEP, "Clear Signing Data", null);
        return side;
    }

    /// A sidebar row. The count sits at the trailing edge in the secondary colour, the way a
    /// desktop source list shows one, and the whole row is the button: the count is a label
    /// inside it, led by the button, so it cannot be a second click target.
    private void nav(Container side, Section target, char icon, String text, Integer count) {
        boolean selected = section == target;
        Button b = new Button(text);
        b.setName("nav." + target.name().toLowerCase());
        b.setUIID(selected ? "CWNavSelected" : "CWNav");
        b.setMaterialIcon(icon, 3.2f);
        b.addActionListener(e -> go(target));
        if (count == null) {
            side.add(b);
            return;
        }
        Label n = new Label(String.valueOf(count));
        n.setUIID(selected ? "CWNavCountSelected" : "CWNavCount");
        n.setName("nav." + target.name().toLowerCase() + ".count");
        Container row = new Container(new BorderLayout());
        row.setUIID(selected ? "CWNavRowSelected" : "CWNavRow");
        b.setUIID(selected ? "CWNavInRowSelected" : "CWNavInRow");
        row.add(BorderLayout.CENTER, b);
        row.add(BorderLayout.EAST, n);
        row.setLeadComponent(b);
        side.add(row);
    }

    private void renderPage() {
        page.removeAll();
        switch (section) {
            case CREDENTIAL:
                credentialPage();
                break;
            case CERTIFICATES:
                certificatesPage();
                break;
            case BUNDLES:
                bundlesPage();
                break;
            case DEVICES:
                devicesPage();
                break;
            case PROFILES:
                profilesPage();
                break;
            case APNS:
                apnsPage();
                break;
            case MAC:
                macPage();
                break;
            case ANDROID:
                androidPage();
                break;
            case WINDOWS:
                windowsPage();
                break;
            case MAINTENANCE:
                maintenancePage();
                break;
            default:
                overviewPage();
                break;
        }
    }

    private void overviewPage() {
        pageHead("Overview", "Manage signing assets for Apple, Android and desktop builds from the current project.");
        if (!state.credential.configured()) {
            Container b = new Container(new BorderLayout());
            b.setUIID("CWBanner");
            Container text = new Container(BoxLayout.y());
            label(text, "Connect your App Store Connect API key to begin", "CWCardTitle");
            SpanLabel copy = new SpanLabel("Certificates, bundle IDs, devices and profiles all talk to Apple through this key.");
            copy.setUIID("CWTableCell");
            copy.setTextUIID("CWCardMeta");
            text.add(copy);
            b.add(BorderLayout.CENTER, text);
            Button connect = primary("Connect key", "btn.connectKey");
            connect.addActionListener(e -> go(Section.CREDENTIAL));
            b.add(BorderLayout.EAST, connect);
            page.add(b);
        } else if (state.expiringCount(System.currentTimeMillis()) > 0) {
            banner(state.expiringCount(System.currentTimeMillis()) + " signing asset(s) expire within 30 days.", true);
        }
        label(page, "Setup status", "CWNavLabel");
        Container setup = new Container(new GridLayout(1, 4));
        setupCard(setup, "ASC API Key", state.credential.configured() ? "Connected" : "Not configured",
                state.credential.configured() ? state.credential.keyId() : "-");
        // Each card answers for ITS OWN slot. Both used to show row zero of an unfiltered list,
        // so an account holding a Mac certificate and a development profile was told "Apple
        // distribution certificate: Ready -- <name> MAC APP DISTRIBUTION" and "App Store profile:
        // Ready -- <name> Development" (issue #5773). Neither slot was filled, and the reporter
        // reasonably concluded the wizard was signing iOS builds with Mac App Store assets. It was
        // not -- WizardDecisions.certificateTypeSatisfies has always been strict about this -- but
        // a readiness panel that reports readiness it does not have is worse than no panel.
        SigningState.Certificate distribution = WizardDecisions.distributionCertificateForOverview(state);
        setupCard(setup, "Apple distribution certificate",
                distribution == null ? "None active" : "Ready",
                distribution == null ? "-" : distribution.displayName());
        // Scoped to this project's bundle id. The certificate card is not, and that asymmetry is
        // deliberate: an Apple Distribution certificate signs anything the team ships, while a
        // provisioning profile is issued for one App ID and another app's is no use here.
        SigningState.Profile appStore = WizardDecisions.appStoreProfileForOverview(
                state, projectBundleIdentifier());
        setupCard(setup, "App Store profile",
                appStore == null ? "None yet" : "Ready",
                appStore == null ? "-" : appStore.name());
        appRecordCard(setup);
        page.add(setup);
        label(page, "Your assets", "CWNavLabel");
        Container metrics = new Container(new GridLayout(1, 4));
        metric(metrics, "" + state.certificates.size(), "Certificates", () -> go(Section.CERTIFICATES));
        metric(metrics, "" + state.bundleIds.size(), "Bundle IDs", () -> go(Section.BUNDLES));
        metric(metrics, "" + state.devices.size(), "Devices", () -> go(Section.DEVICES));
        metric(metrics, "" + state.profiles.size(), "Profiles", () -> go(Section.PROFILES));
        page.add(metrics);
        Button profile = primary("New profile", "btn.newProfile");
        profile.addActionListener(e -> newProfileDialog());
        Button cert = outline("Generate certificate", "btn.generateCert");
        cert.addActionListener(e -> certificateDialog());
        Button sync = outline("Sync with Apple", "btn.reconcile");
        sync.addActionListener(e -> syncWithApple());
        page.add(actionRow(Component.LEFT, profile, cert, sync));
    }

    /// Whether App Store Connect knows this app. Signing can be complete and the upload still
    /// have nowhere to land: Apple has no API that creates the app record, so the one thing the
    /// wizard can do is say so before a build is spent finding out, and open the page where it
    /// is created. The card is filled in when the answer arrives.
    private void appRecordCard(Container parent) {
        final String bundleId = projectBundleIdentifier();
        Container c = card();
        label(c, "App Store Connect app", "CWCardTitle");
        final Label meta = new Label(appRecordMeta());
        meta.setUIID("CWCardMeta");
        meta.setName("overview.appRecord");
        c.add(meta);
        // Short on purpose: the card is a quarter of the row, and the full sentence was cut off
        // at "Create in App Store Conne" on a real Mac. The card's title already says where.
        final Button create = outline("Create app record", "btn.createAppRecord");
        create.addActionListener(e -> CN.execute("https://appstoreconnect.apple.com/apps"));
        boolean missing = Boolean.FALSE.equals(appRecordExists);
        create.setHidden(!missing);
        create.setVisible(missing);
        c.add(create);
        parent.add(c);
        appRecordMetaLabel = meta;
        appRecordCreate = create;
        // Asked again on every visit until the record is there: the developer is sent to App
        // Store Connect to create it, and coming back has to show that it worked.
        if (appRecordPending || Boolean.TRUE.equals(appRecordExists) || bundleId == null
                || !state.credential.configured()) {
            return;
        }
        appRecordPending = true;
        final int asked = appRecordAccount;
        service.appRecord(bundleId, r -> {
            if (asked != appRecordAccount) {
                return;
            }
            appRecordPending = false;
            appRecordExists = r.ok ? r.value : null;
            appRecordAnswered = true;
            appRecordMetaLabel.setText(appRecordMeta());
            boolean none = Boolean.FALSE.equals(appRecordExists);
            appRecordCreate.setHidden(!none);
            appRecordCreate.setVisible(none);
            Form shown = appRecordMetaLabel.getComponentForm();
            if (shown != null) {
                shown.revalidate();
            }
        });
    }

    private String appRecordMeta() {
        if (!state.credential.configured()) {
            return "Needs the API key";
        }
        if (appRecordExists == null) {
            return appRecordAnswered ? "Could not be checked" : "Checking...";
        }
        return appRecordExists.booleanValue() ? "Ready" : "No app record yet";
    }

    private void setupCard(Container parent, String title, String meta, String value) {
        Container c = card();
        label(c, title, "CWCardTitle");
        label(c, meta, "CWCardMeta");
        label(c, value, "CWCellMain");
        parent.add(c);
    }

    private void credentialPage() {
        pageHead("ASC API Key", "The .p8 key is stored by the cloud service and is never returned by the API.");
        Container instructions = card();
        label(instructions, "Create an App Store Connect API key", "CWCardTitle");
        label(instructions, "1. Open Users and Access > Integrations > App Store Connect API.", "CWCardMeta");
        label(instructions, "2. If prompted, request API access and accept Apple's terms.", "CWCardMeta");
        label(instructions, "3. On Team Keys, generate a key with Admin access.", "CWCardMeta");
        label(instructions, "4. Copy the Issuer ID and Key ID, then download the .p8 file. Apple only allows one download.", "CWCardMeta");
        Button openAsc = primary("Create .p8 key in App Store Connect", "btn.openAscApiKeys");
        openAsc.addActionListener(e -> openAscApiKeys());
        instructions.add(openAsc);
        page.add(instructions);

        Container card = card();
        if (state.credential.configured()) {
            row(card, "Key ID", state.credential.keyId(), null);
            row(card, "Issuer ID", state.credential.issuerId(), null);
        } else {
            label(card, "No App Store Connect API key stored.", "CWCardMeta");
        }
        TextField key = field("Key ID", "ABCD1234EF");
        key.setName("field.ascKeyId");
        TextField issuer = field("Issuer ID", "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx");
        issuer.setName("field.ascIssuerId");
        TextArea p8 = new TextArea("");
        p8.setHint("-----BEGIN PRIVATE KEY-----");
        prepareP8TextArea(p8, 6);
        p8.setName("field.ascP8");
        label(card, "Key ID", "CWFieldLabel");
        label(card, "Shown in the generated key row in App Store Connect.", "CWCardMeta");
        card.add(key);
        label(card, "Issuer ID", "CWFieldLabel");
        label(card, "Shown above the Team Keys table on the App Store Connect API page.", "CWCardMeta");
        card.add(issuer);
        label(card, "Private key .p8", "CWFieldLabel");
        label(card, "Import the downloaded .p8 file or paste its full contents, including BEGIN and END PRIVATE KEY.", "CWCardMeta");
        Button importP8 = outline("Import .p8 file", "btn.importAscP8");
        importP8.addActionListener(e -> importP8(p8));
        card.add(importP8);
        card.add(p8);
        Button save = primary("Store key", "btn.saveCredential");
        save.addActionListener(e -> service.saveCredential(key.getText(), issuer.getText(), p8.getText(),
                r -> {
                    if (r.ok) {
                        state = new SigningState(new SigningState.Credential(true, key.getText(), issuer.getText()),
                                state.certificates, state.bundleIds, state.devices, state.profiles, state.apnsKeys,
                                state.appGroups);
                        storeCredentialState();
                    }
                    afterMutation(r, "Credential stored");
                }));
        Button del = danger("Delete key", "btn.deleteCredential");
        del.addActionListener(e -> confirm("Delete API key", "Remove the stored App Store Connect API key from the cloud service?",
                "Delete", () -> service.deleteCredential(r -> {
                    if (r.ok) {
                        state = new SigningState(new SigningState.Credential(false, null, null),
                                state.certificates, state.bundleIds, state.devices, state.profiles, state.apnsKeys,
                                state.appGroups);
                        storeCredentialState();
                    }
                    afterMutation(r, "Credential deleted");
                })));
        card.add(actionRow(Component.LEFT, save, del));
        page.add(card);
    }

    private void installMenuCommands() {
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Refresh", Command.DESKTOP_MENU_FILE, 'R', () -> reload()));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Auto Setup", Command.DESKTOP_MENU_FILE, 'A', () -> autoSetupCurrentProject()));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("ASC API Key", Command.DESKTOP_MENU_VIEW, 'K', () -> go(Section.CREDENTIAL)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Overview", Command.DESKTOP_MENU_VIEW, '1', () -> go(Section.OVERVIEW)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Certificates", Command.DESKTOP_MENU_VIEW, '2', () -> go(Section.CERTIFICATES)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Profiles", Command.DESKTOP_MENU_VIEW, '3', () -> go(Section.PROFILES)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Mac Signing", Command.DESKTOP_MENU_VIEW, '4', () -> go(Section.MAC)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Android Signing", Command.DESKTOP_MENU_VIEW, '5', () -> go(Section.ANDROID)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Windows Signing", Command.DESKTOP_MENU_VIEW, '6', () -> go(Section.WINDOWS)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Clear Signing Data", Command.DESKTOP_MENU_FILE, 'L', () -> go(Section.MAINTENANCE)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Toggle Dark Mode", Command.DESKTOP_MENU_VIEW, 'D', () -> setDarkMode(!darkMode)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Increase Font Size", Command.DESKTOP_MENU_VIEW, '+', () -> adjustFontSize(2)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Decrease Font Size", Command.DESKTOP_MENU_VIEW, '-', () -> adjustFontSize(-2)));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Reset Font Size", Command.DESKTOP_MENU_VIEW, '0', () -> resetFontSize()));
        form.getToolbar().addCommandToOverflowMenu(menuCommand("Open App Store Connect API Keys", Command.DESKTOP_MENU_HELP, 'O', () -> openAscApiKeys()));
    }

    private Command menuCommand(String name, String menu, char shortcut, Runnable action) {
        Command cmd = new Command(name) {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                action.run();
            }
        };
        cmd.setDesktopMenu(menu);
        cmd.setDesktopShortcut(shortcut);
        return cmd;
    }

    private void openAscApiKeys() {
        Display.getInstance().execute(ASC_API_KEYS_URL);
    }

    private void importP8(TextArea target) {
        CN.openFileChooser(e -> {
            if (e == null || e.getSource() == null) {
                return;
            }
            String path = (String)e.getSource();
            InputStream in = null;
            try {
                in = FileSystemStorage.getInstance().openInputStream(path);
                String contents = Util.readToString(in, "UTF-8").trim();
                if (contents.length() == 0) {
                    ToastBar.showErrorMessage("The selected .p8 file is empty");
                    return;
                }
                target.setText(contents);
                target.repaint();
                form.revalidate();
                ToastBar.showMessage("Loaded .p8 file", FontImage.MATERIAL_CHECK);
            } catch (Exception ex) {
                Log.e(ex);
                ToastBar.showErrorMessage("Failed to read .p8 file: " + ex.getMessage());
            } finally {
                Util.cleanup(in);
            }
        }, "p8");
    }

    private String friendlyMessage(Throwable ex) {
        Throwable t = ex;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getMessage() == null || t.getMessage().trim().isEmpty() ? t.getClass().getSimpleName() : t.getMessage().trim();
    }

    private void setDarkMode(boolean dark) {
        if (darkMode == dark) {
            return;
        }
        darkMode = dark;
        CN.setDarkMode(Boolean.valueOf(darkMode));
        Preferences.set(PREF_DARK_MODE, darkMode);
        UIManager.getInstance().refreshTheme();
        buildShell();
        form.refreshTheme(false);
        applyFontScale(form);
        form.revalidate();
    }

    private void adjustFontSize(int deltaPx) {
        fontDeltaPx += deltaPx;
        if (fontDeltaPx > 8) {
            fontDeltaPx = 8;
        } else if (fontDeltaPx < -4) {
            fontDeltaPx = -4;
        }
        Preferences.set(PREF_FONT_DELTA, fontDeltaPx);
        buildShell();
        form.revalidate();
    }

    private boolean handleFontShortcut(int keyCode) {
        Display display = Display.getInstance();
        if (!display.isControlKeyDown() && !display.isMetaKeyDown()) {
            return false;
        }
        if (keyCode == '+' || keyCode == '=') {
            adjustFontSize(2);
            return true;
        }
        if (keyCode == '-' || keyCode == '_') {
            adjustFontSize(-2);
            return true;
        }
        return false;
    }

    private void handleFontPinch(float scale) {
        if (scale <= 0) {
            return;
        }
        fontPinchAccumulator *= scale;
        while (fontPinchAccumulator >= 1.14f) {
            adjustFontSize(2);
            fontPinchAccumulator /= 1.14f;
        }
        while (fontPinchAccumulator <= 0.88f) {
            adjustFontSize(-2);
            fontPinchAccumulator /= 0.88f;
        }
    }

    private void resetFontSize() {
        fontDeltaPx = 0;
        Preferences.set(PREF_FONT_DELTA, fontDeltaPx);
        buildShell();
        form.revalidate();
    }

    private void applyFontScale(Component c) {
        if (fontDeltaPx == 0 || c == null) {
            return;
        }
        applyScaledFont(c);
        if (c instanceof TextArea) {
            applyScaledFont(((TextArea)c).getHintLabel());
        }
        if (c instanceof Container) {
            Container cnt = (Container)c;
            for (int iter = 0; iter < cnt.getComponentCount(); iter++) {
                applyFontScale(cnt.getComponentAt(iter));
            }
        }
    }

    private void applyScaledFont(Component c) {
        if (c == null) {
            return;
        }
        float baseMm = baseFontMm(c.getUIID());
        int size = Display.getInstance().convertToPixels(baseMm) + fontDeltaPx;
        if (size < 8) {
            size = 8;
        }
        boolean bold = isBoldUiid(c.getUIID());
        Font font = nativeFont(bold ? CN.NATIVE_MAIN_BOLD : CN.NATIVE_MAIN_REGULAR, size, bold ? Font.STYLE_BOLD : Font.STYLE_PLAIN);
        if (font != null) {
            c.getAllStyles().setFont(font);
        }
    }

    private Font nativeFont(String nativeName, int sizePx, int style) {
        try {
            Font base = Font.createTrueTypeFont(nativeName, nativeName);
            if (base != null) {
                return base.derive(sizePx, style);
            }
        } catch (Exception ex) {
            Log.e(ex);
        }
        Font fallback = Font.getDefaultFont();
        if (fallback != null && fallback.isTTFNativeFont()) {
            try {
                return fallback.derive(sizePx, style);
            } catch (Exception ex) {
                Log.e(ex);
            }
        }
        return null;
    }

    /// The sizes theme.css gives each UIID, which zoom scales. Keep the two in step: a UIID
    /// missing here zooms from the form's size and drifts from its neighbours. The button
    /// UIIDs take their size from the native theme, which this cannot read, so they zoom from
    /// the form's size.
    private float baseFontMm(String uiid) {
        String id = uiid == null ? "" : uiid;
        if ("CWMetricNumber".equals(id)) {
            return 5.2f;
        }
        if ("CWPageTitle".equals(id)) {
            return 4.5f;
        }
        if ("CWModalTitle".equals(id)) {
            return 3.4f;
        }
        if ("CWLogo".equals(id)) {
            return 3.1f;
        }
        if ("CWCardTitle".equals(id) || id.startsWith("CWNavInRow") || "CWNav".equals(id)
                || "CWNavSelected".equals(id) || "CWNavRow".equals(id) || "CWNavRowSelected".equals(id)
                || "CWCellMain".equals(id) || "CWCellText".equals(id)) {
            return 2.8f;
        }
        if ("CWTitle".equals(id) || "CWSub".equals(id) || "CWChoice".equals(id)
                || "CWChoiceSelected".equals(id)) {
            return 2.7f;
        }
        if ("CWEmail".equals(id) || id.startsWith("CWFilterField")) {
            return 2.6f;
        }
        if ("CWCardMeta".equals(id) || "CWMetricLabel".equals(id) || "CWFieldLabel".equals(id)
                || "CWSegment".equals(id) || "CWSegmentSelected".equals(id)
                || "CWBanner".equals(id) || "CWBannerWarn".equals(id)) {
            return 2.55f;
        }
        if ("CWStatus".equals(id) || "CWStatusOff".equals(id) || id.startsWith("CWNavCount")) {
            return 2.5f;
        }
        if ("CWCellSub".equals(id)) {
            return 2.45f;
        }
        if ("CWPillOk".equals(id) || "CWPillWarn".equals(id) || "CWPillBad".equals(id)
                || "CWPillMuted".equals(id)) {
            return 2.4f;
        }
        if ("CWNavLabel".equals(id) || "CWTableHeader".equals(id)) {
            return 2.3f;
        }
        return 2.9f;
    }

    /// The UIIDs theme.css sets in the bold face: headings and column headers. Controls, table
    /// values and pills are the platform's regular weight.
    private boolean isBoldUiid(String uiid) {
        String id = uiid == null ? "" : uiid;
        return "CWPageTitle".equals(id) || "CWModalTitle".equals(id) || "CWCardTitle".equals(id)
                || "CWLogo".equals(id) || "CWNavLabel".equals(id) || "CWTableHeader".equals(id)
                || "CWMetricNumber".equals(id);
    }

    private void prepareP8TextArea(TextArea p8, int rows) {
        p8.setRows(rows);
        p8.setGrowByContent(false);
        p8.setTextSelectionEnabled(true);
        p8.getHintLabel().setUIID("CWFieldHint");
        p8.setUIID("CWField");
    }

    private void certificatesPage() {
        pageHead("Certificates", "Generate, sync, install, and revoke iOS signing certificates.");
        Button add = primary("Generate", "btn.generateCert");
        add.addActionListener(e -> certificateDialog());
        Button sync = outline("Sync with Apple", "btn.reconcile");
        sync.addActionListener(e -> syncWithApple());
        page.add(actionRow(Component.LEFT, add, sync));
        Container table = card();
        Container body = tableBody(Section.CERTIFICATES);
        table.add(filterRow(Section.CERTIFICATES, body));
        populateTableBody(Section.CERTIFICATES, body);
        table.add(body);
        page.add(table);
    }

    private void bundlesPage() {
        pageHead("Bundle IDs", "Register app identifiers and enable capabilities.");
        Button add = primary("Register bundle ID", "btn.addBundle");
        add.addActionListener(e -> bundleDialog(null, null));
        page.add(actionRow(Component.LEFT, add));
        Container table = card();
        Container body = tableBody(Section.BUNDLES);
        table.add(filterRow(Section.BUNDLES, body));
        populateTableBody(Section.BUNDLES, body);
        table.add(body);
        page.add(table);
    }

    private void devicesPage() {
        pageHead("Devices", "Register devices for development and ad-hoc provisioning profiles.");
        Button add = primary("Register device", "btn.addDevice");
        add.addActionListener(e -> deviceDialog());
        page.add(actionRow(Component.LEFT, add));
        Container table = card();
        Container body = tableBody(Section.DEVICES);
        table.add(filterRow(Section.DEVICES, body));
        populateTableBody(Section.DEVICES, body);
        table.add(body);
        page.add(table);
    }

    private void profilesPage() {
        pageHead("Provisioning Profiles", "Create and install fresh .mobileprovision files.");
        Button add = primary("New profile", "btn.newProfile");
        add.addActionListener(e -> newProfileDialog());
        page.add(actionRow(Component.LEFT, add));
        Container table = card();
        Container body = tableBody(Section.PROFILES);
        table.add(filterRow(Section.PROFILES, body));
        populateTableBody(Section.PROFILES, body);
        table.add(body);
        page.add(table);
    }

    private void apnsPage() {
        pageHead("APNs Auth Keys", "Store token-based push notification keys for later use.");
        Button add = primary("Add key", "btn.addApns");
        add.addActionListener(e -> apnsDialog());
        page.add(actionRow(Component.LEFT, add));
        Container table = card();
        Container body = tableBody(Section.APNS);
        table.add(filterRow(Section.APNS, body));
        populateTableBody(Section.APNS, body);
        table.add(body);
        page.add(table);
    }

    private void macPage() {
        pageHead("Mac Signing", "Sign native Mac builds for the Mac App Store or for direct download with Developer ID.");
        macChannelCard("Mac App Store", PROFILE_MAC_STORE, "btn.macAppStore", true,
                "Signed with a Mac App Distribution certificate and packaged with a Mac Installer"
                        + " Distribution certificate. Both travel in one .p12.");
        macChannelCard("Developer ID", PROFILE_MAC_DIRECT, "btn.macDeveloperId", false,
                "For apps you distribute yourself. The Developer ID Installer certificate is needed"
                        + " only when the build produces a .pkg.");

        Button cert = outline("Generate Mac certificate...", "btn.macCert");
        cert.addActionListener(e -> certificateDialog());
        page.add(actionRow(Component.LEFT, cert));

        Container certTable = card();
        label(certTable, "Mac certificates", "CWCardTitle");
        boolean anyCert = false;
        for (SigningState.Certificate c : state.certificates) {
            if (isMacCertificate(c.certificateType())) {
                anyCert = true;
                // An installer certificate signs a package, never an app, so it is installed
                // with the application certificate it is paired with and has no button of its
                // own: on its own it would be matched against a profile it can never be in.
                boolean installerOnly = "MAC_INSTALLER_DISTRIBUTION".equals(c.certificateType())
                        || "DEVELOPER_ID_INSTALLER".equals(c.certificateType());
                macAssetRow(certTable, certificateTypeName(c.certificateType()),
                        firstNonEmpty(c.displayName(), c.appleCertId(), "-"),
                        "btn.installMacCert." + c.id(), installerOnly ? null : () -> installCertificate(c));
            }
        }
        if (!anyCert) {
            label(certTable, "No Mac certificates yet.", "CWCardMeta");
        }
        page.add(certTable);

        Container profileTable = card();
        label(profileTable, "Mac profiles", "CWCardTitle");
        boolean anyProfile = false;
        for (SigningState.Profile p : state.profiles) {
            if (isMacProfile(p.profileType())) {
                anyProfile = true;
                macAssetRow(profileTable, profileTypeName(p.profileType()),
                        firstNonEmpty(p.name(), p.appleProfileId(), "-"),
                        "btn.installMacProfile." + p.id(), () -> installProfile(p));
            }
        }
        if (!anyProfile) {
            label(profileTable, "No Mac profiles yet.", "CWCardMeta");
        }
        page.add(profileTable);

        if (binding != null && binding.settings() != null && !binding.settings().trim().isEmpty()) {
            String settings = binding.settings();
            Container current = card();
            label(current, "Installed in this project", "CWCardTitle");
            String distribution = firstNonEmpty(readSetting(settings, "codename1.arg.macos.distribution"),
                    readSetting(settings, "codename1.arg.macNative.distribution"), "");
            row(current, "Certificate", notSet(readSetting(settings, "codename1.mac.certificate")), "row.macCertificate");
            row(current, "Provisioning profile", notSet(readSetting(settings, "codename1.mac.provision")), "row.macProfile");
            row(current, "Distribution", notSet(distribution), "row.macDistribution");
            row(current, "Bundle identifier", notSet(readSetting(settings, "codename1.arg.macos.bundleId")), "row.macBundleId");
            if (distribution.length() > 0) {
                row(current, "Application identity", notSet(firstNonEmpty(readSetting(settings,
                        "codename1.arg.macos.signingIdentity." + distribution), readSetting(settings,
                        "codename1.arg.macNative.signingIdentity." + distribution), "")), "row.macIdentity");
                row(current, "Installer identity", notSet(readSetting(settings,
                        "codename1.arg.macos.signingIdentity.installer." + distribution)), "row.macInstallerIdentity");
            }
            page.add(current);
        }
    }

    private static String notSet(String value) {
        return value == null || value.trim().isEmpty() ? "Not set" : value;
    }

    /// One distribution channel: what it needs, which of those this account already has, and
    /// the one button that produces and installs the rest. The checklist reads the same state
    /// the install does ([WizardDecisions#compatibleCertificates], [WizardDecisions#installerFor]),
    /// so it cannot promise a build the install would not deliver.
    private void macChannelCard(String title, String profileType, String buttonName, boolean primaryAction,
                                String explanation) {
        Container c = card();
        label(c, title, "CWCardTitle");
        SpanLabel about = new SpanLabel(explanation);
        about.setUIID("CWTableCell");
        about.setTextUIID("CWCardMeta");
        c.add(about);
        List<SigningState.Certificate> apps = WizardDecisions.compatibleCertificates(state, profileType);
        SigningState.Certificate app = apps.isEmpty() ? null : apps.get(0);
        String appType = WizardDecisions.requiredCertificateType(profileType);
        String installerType = WizardDecisions.installerCertificateType(appType);
        SigningState.Certificate installer = app == null ? null : WizardDecisions.installerFor(state, app);
        String bundleId = macBundleIdentifier();
        SigningState.Profile profile = bundleId == null ? null : findProfile(bundleId, profileType);
        boolean required = WizardDecisions.installerRequired(profileType);
        macNeed(c, certificateTypeName(appType) + " certificate",
                app == null ? null : firstNonEmpty(app.displayName(), app.appleCertId(), "Ready"), true);
        macNeed(c, certificateTypeName(installerType) + " certificate",
                installer == null ? null : firstNonEmpty(installer.displayName(), installer.appleCertId(), "Ready"),
                required);
        macNeed(c, profileTypeName(profileType) + " profile",
                profile == null ? null : firstNonEmpty(profile.name(), profile.appleProfileId(), "Ready"), true);
        boolean complete = app != null && profile != null && (installer != null || !required);
        String text = complete ? "Install in project" : "Set up and install";
        Button action = primaryAction ? primary(text, buttonName) : outline(text, buttonName);
        action.addActionListener(e -> autoSetupMacProject(profileType));
        c.add(actionRow(Component.LEFT, action));
        page.add(c);
    }

    private void macNeed(Container c, String what, String have, boolean required) {
        Container r = new Container(new BorderLayout());
        r.setUIID("CWCardRow");
        Label l = new Label(what);
        l.setUIID("CWCardMeta");
        r.add(BorderLayout.CENTER, l);
        Label status = have != null ? pill(have, "CWPillOk")
                : pill(required ? "Will be generated" : "Optional", required ? "CWPillWarn" : "CWPillMuted");
        r.add(BorderLayout.EAST, status);
        c.add(r);
    }

    /// A certificate type the way Apple's portal names it, for anything a person reads.
    private String certificateTypeName(String type) {
        if (type == null) {
            return "";
        }
        if ("IOS_DISTRIBUTION".equals(type)) {
            return "iOS Distribution";
        }
        if ("IOS_DEVELOPMENT".equals(type)) {
            return "iOS Development";
        }
        if ("DISTRIBUTION".equals(type)) {
            return "Apple Distribution";
        }
        if ("DEVELOPMENT".equals(type)) {
            return "Apple Development";
        }
        if ("MAC_APP_DISTRIBUTION".equals(type)) {
            return "Mac App Distribution";
        }
        if ("MAC_APP_DEVELOPMENT".equals(type)) {
            return "Mac Development";
        }
        if ("MAC_INSTALLER_DISTRIBUTION".equals(type)) {
            return "Mac Installer Distribution";
        }
        if ("DEVELOPER_ID_APPLICATION".equals(type) || "DEVELOPER_ID_APPLICATION_G2".equals(type)) {
            return "Developer ID Application";
        }
        if ("DEVELOPER_ID_INSTALLER".equals(type)) {
            return "Developer ID Installer";
        }
        return titleCase(type).replace("Ios", "iOS").replace("Tvos", "tvOS");
    }

    private void androidPage() {
        pageHead("Android Signing", "Generate a local Android keystore and install it into the current project.");
        if (!canInstallIntoProject()) {
            return;
        }
        ProjectDefaults defaults = projectDefaults();
        TextField alias = field("Alias", "androidKey");
        alias.setName("field.androidAlias");
        alias.setText("androidKey");
        TextField password = field("Password", "at least 6 characters");
        password.setName("field.androidPassword");
        TextField commonName = field("Common name", androidCommonName(defaults));
        commonName.setName("field.androidCommonName");
        commonName.setText(androidCommonName(defaults));
        TextField orgUnit = field("Organizational unit", "Development");
        orgUnit.setName("field.androidOrgUnit");
        orgUnit.setText("Development");
        TextField organization = field("Organization", "MyCompany");
        organization.setName("field.androidOrganization");
        organization.setText("MyCompany");
        TextField locality = field("City/locality", "MyCity");
        locality.setName("field.androidLocality");
        locality.setText("MyCity");
        TextField stateName = field("State/province", "MyState");
        stateName.setName("field.androidState");
        stateName.setText("MyState");
        TextField country = field("Country code", "US");
        country.setName("field.androidCountry");
        country.setText("US");
        Container c = card();
        label(c, "Android uses a self-signed keystore. Back up the generated file and password.", "CWCardMeta");
        label(c, "Alias", "CWFieldLabel");
        c.add(alias);
        label(c, "Password", "CWFieldLabel");
        c.add(password);
        // Six pre-filled boxes under one "Certificate details" heading gave no way to tell the
        // organization from the organizational unit, and "MyCompany" went into keystores as it
        // stood. Each one says what it is.
        c.add(labelled("Name on the certificate", commonName));
        c.add(twoColumn(labelled("Organizational unit", orgUnit), labelled("Organization", organization)));
        c.add(twoColumn(labelled("City or locality", locality), labelled("State or province", stateName)));
        c.add(labelled("Country code (two letters)", country));
        Button generate = primary("Generate and install", "btn.androidGenerate");
        generate.addActionListener(e -> generateAndroidKeystore(alias.getText(), password.getText(),
                androidDistinguishedName(commonName.getText(), orgUnit.getText(), organization.getText(),
                        locality.getText(), stateName.getText(), country.getText())));
        c.add(actionRow(Component.LEFT, generate));
        page.add(c);
        Container current = card();
        label(current, "Current project settings", "CWCardTitle");
        row(current, "Keystore", readSetting(binding.settings(), "codename1.android.keystore"), null);
        row(current, "Alias", readSetting(binding.settings(), "codename1.android.keystoreAlias"), null);
        page.add(current);
    }

    private void windowsPage() {
        pageHead("Windows Signing", "Install a PKCS#12 Authenticode certificate for native Windows builds.");
        Container c = card();
        label(c, "Windows certificates are issued by a code-signing certificate authority.", "CWCardMeta");
        label(c, "Recommended routes include Azure Trusted Signing, DigiCert KeyLocker, GlobalSign GCC, or another OV/EV code-signing CA.", "CWCardMeta");
        label(c, "If you already have a .pfx/.p12 file, configure these project properties:", "CWCardMeta");
        row(c, "codename1.windows.signing.certificate", readSetting(binding == null ? null : binding.settings(),
                "codename1.windows.signing.certificate"), null);
        row(c, "codename1.windows.signing.password", readSetting(binding == null ? null : binding.settings(),
                "codename1.windows.signing.password"), null);
        row(c, "codename1.windows.signing.timestamp", firstNonEmpty(readSetting(binding == null ? null : binding.settings(),
                "codename1.windows.signing.timestamp"), "http://timestamp.digicert.com"), null);
        Button docs = primary("Open Windows signing docs", "btn.windowsDocs");
        docs.addActionListener(e -> Display.getInstance().execute("https://www.codenameone.com/manual/advanced-topics.html#_windows_native_port_only"));
        Button certs = outline("Open Azure Trusted Signing", "btn.windowsAzure");
        certs.addActionListener(e -> Display.getInstance().execute("https://azure.microsoft.com/products/trusted-signing"));
        c.add(actionRow(Component.LEFT, docs, certs));
        page.add(c);
    }

    private void maintenancePage() {
        pageHead("Clear Signing Data", "Privacy tool for deleting cached cloud signing data.");
        Container c = card();
        label(c, "This is not recommended for normal signing setup or troubleshooting. Use it only when you need to remove cached signing data from the Codename One cloud service for privacy reasons.", "CWCardMeta");
        label(c, "It clears cloud-side Apple signing cache for this account, including stored API keys, generated certificate private keys, profiles, APNs keys and notarization data.", "CWCardMeta");
        label(c, "It does not delete assets from Apple, but future cloud builds will need signing data to be regenerated or re-imported.", "CWCardMeta");
        Button clear = danger("Clear cloud signing data", "btn.clearSigningData");
        clear.addActionListener(e -> confirm("Permanently clear signing data",
                "This privacy tool deletes all cached cloud signing data for this Codename One account. It is not recommended for normal setup and cannot be undone. Continue?",
                "Clear signing data", () -> service.clearSigningData(r -> {
                    if (r.ok) {
                        state = SigningState.empty();
                        storeCredentialState();
                    }
                    afterMutation(r, "Signing data cleared");
                })));
        c.add(actionRow(Component.LEFT, clear));
        page.add(c);
    }

    private void certificateDialog() {
        certificateDialog("IOS_DISTRIBUTION");
    }

    /// Generates a certificate, opening on `initialType`.
    ///
    /// Every type [WizardDecisions#requiredCertificateType] can ask for has to be offered here,
    /// or a caller sent to this dialog to satisfy that requirement cannot satisfy it.
    /// MAC_APP_DEVELOPMENT was missing, which is exactly what a Mac Development profile needs.
    private void certificateDialog(String initialType) {
        InteractionDialog d = modal("Generate certificate");
        final String[] type = {initialType == null ? "IOS_DISTRIBUTION" : initialType};
        label(d, "Certificate type", "CWFieldLabel");
        String[] typeValues = WizardDecisions.GENERATABLE_CERTIFICATE_TYPES;
        Button[] typeButtons = new Button[typeValues.length];
        for (int i = 0; i < typeValues.length; i++) {
            typeButtons[i] = segment(WizardDecisions.GENERATABLE_CERTIFICATE_LABELS[i], false);
        }
        updateSegmentButtons(typeButtons, typeValues, type[0]);
        final TextField name = field("Display name", "App Store Distribution");
        name.setName("field.certName");
        // The suggested name follows the type until the user writes their own. A suggestion that
        // stays behind is worse than no suggestion: it puts a certificate labelled "DISTRIBUTION"
        // on the account that is nothing of the kind. settingName guards against
        // TextField.setText firing the listener and marking the suggestion as the user's edit.
        final boolean[] nameEdited = {false};
        final boolean[] settingName = {false};
        final Runnable suggestName = () -> {
            if (nameEdited[0]) {
                return;
            }
            settingName[0] = true;
            try {
                name.setText(typeLabel(type[0]));
            } finally {
                settingName[0] = false;
            }
        };
        suggestName.run();
        name.addDataChangedListener((changeType, index) -> {
            if (!settingName[0]) {
                nameEdited[0] = true;
            }
        });
        for (int i = 0; i < typeButtons.length; i++) {
            typeButtons[i].setName("pick.certType." + typeValues[i].toLowerCase());
            final int typeIndex = i;
            typeButtons[i].addActionListener(e -> {
                type[0] = typeValues[typeIndex];
                updateSegmentButtons(typeButtons, typeValues, type[0]);
                suggestName.run();
                d.revalidate();
            });
        }
        d.add(actionRow(Component.LEFT, typeButtons[0], typeButtons[1], typeButtons[2]));
        d.add(actionRow(Component.LEFT, typeButtons[3], typeButtons[4], typeButtons[5]));
        label(d, "Display name", "CWFieldLabel");
        d.add(name);
        Button gen = primary("Generate", "modal.generateCert.submit");
        gen.addActionListener(e -> { d.dispose(); service.createCertificate(type[0], name.getText(), r -> afterMutation(r, "Certificate generated")); });
        addDialogActions(d, gen);
        showModal(d);
    }

    private void p12Dialog(SigningState.Certificate c) {
        InteractionDialog d = modal("Download .p12");
        label(d, "Choose a new password for this downloaded .p12 file. Save it with the file.", "CWCardMeta");
        label(d, "This is not the App Store Connect Issuer ID and it does not come from Apple.", "CWCardMeta");
        label(d, "P12 password", "CWFieldLabel");
        TextField pass = field("P12 password", "New .p12 password");
        pass.setName("modal.p12.password");
        d.add(pass);
        Button dl = primary("Download .p12", "modal.p12.submit");
        dl.addActionListener(e -> {
            d.dispose();
            service.downloadP12(c.id(), pass.getText(), p12FileName(c),
                    x -> afterCertificateDownload(x, c, pass.getText()));
        });
        addDialogActions(d, dl);
        showModal(d);
    }

    private void bundleDialog(String initialIdentifier, String initialName) {
        bundleDialog(initialIdentifier, initialName, "IOS");
    }

    /// Registers an App ID for `platform`, which is not always iOS: the profiles page
    /// offers this when the account has none that the selected profile type can use, and
    /// registering an iOS identifier there leaves the user exactly where they started --
    /// the platform filter still shows nothing, and the advertised way out is a dead end.
    private void bundleDialog(String initialIdentifier, String initialName, String platform) {
        InteractionDialog d = modal("IOS".equals(platform)
                ? "Register bundle ID"
                : "Register " + bundlePlatformName(platform) + " bundle ID");
        TextField id = field("Identifier", "com.example.app");
        id.setName("modal.bundle.identifier");
        TextField name = field("Name", "My App");
        if (initialIdentifier != null) {
            id.setText(initialIdentifier);
        }
        if (initialName != null) {
            name.setText(initialName);
        }
        CheckBox push = new CheckBox("Enable Push Notifications");
        push.setUIID("CWFieldLabel");
        // Starts on what the project asks for. This dialog is the deliberate way to turn
        // the capability on, so it follows ios.includePush rather than deciding for
        // itself the way automatic setup used to.
        push.setSelected(projectWantsPush(platform));
        CheckBox appGroups = new CheckBox("Enable App Groups (widgets / live activities)");
        appGroups.setUIID("CWFieldLabel");
        appGroups.setName("modal.bundle.appGroups");
        d.add(id).add(name).add(push).add(appGroups);
        Button save = primary("Register", "modal.bundle.submit");
        save.addActionListener(e -> {
            d.dispose();
            final String bundleIdentifier = id.getText();
            final boolean withGroups = appGroups.isSelected();
            service.createBundleId(bundleIdentifier, name.getText(), platform, push.isSelected(), r -> {
                if (!r.ok) {
                    showPageMessage(r.message, true);
                    return;
                }
                if (withGroups) {
                    enableAppGroupsForBundle(bundleIdentifier, platform);
                } else {
                    afterMutation(r, "Bundle ID registered");
                }
            });
        });
        addDialogActions(d, save);
        showModal(d);
    }

    /// Registers a device, on the platform the developer picks.
    ///
    /// The platform used to be hardcoded to iOS, which made the Mac profile types this wizard
    /// offers unreachable: a Mac profile may only name MAC_OS devices ([WizardDecisions#isUsableDevice]),
    /// an iOS device is correctly hidden from its picker, and no Mac device could be registered
    /// here to put in it. The result was a profile type you could select and never create
    /// (issue #5773). The service has always accepted either platform -- only this dialog did not
    /// ask.
    ///
    /// A Mac is registered by its Provisioning UDID (the hardware UUID), not by the 25-character
    /// identifier an iPhone has, so the hint follows the selection.
    private void deviceDialog() {
        InteractionDialog d = modal("Register device");
        final String[] platform = {"IOS"};
        label(d, "Platform", "CWFieldLabel");
        final String[] platformValues = {"IOS", "MAC_OS"};
        // Spelled out rather than derived with toLowerCase(): these are component names, and
        // String.toLowerCase() is locale sensitive with no root-locale overload in this runtime,
        // so on a Turkish device the "I" of "IOS" folds to a dotless i and the name changes.
        final String[] platformNames = {"pick.devicePlatform.ios", "pick.devicePlatform.mac_os"};
        final Button[] platformButtons = {segment("iPhone or iPad", true), segment("Mac", false)};
        TextField name = field("Device name", "QA iPhone");
        TextField udid = field("UDID", "00008120-000A1C3E0C68201E");
        for (int i = 0; i < platformButtons.length; i++) {
            platformButtons[i].setName(platformNames[i]);
            final int index = i;
            platformButtons[i].addActionListener(e -> {
                platform[0] = platformValues[index];
                updateSegmentButtons(platformButtons, platformValues, platform[0]);
                boolean mac = "MAC_OS".equals(platform[0]);
                name.setHint(mac ? "Build Mac" : "QA iPhone");
                udid.setHint(mac ? "Provisioning UDID (hardware UUID)"
                        : "00008120-000A1C3E0C68201E");
                d.revalidate();
            });
        }
        d.add(actionRow(Component.LEFT, platformButtons[0], platformButtons[1]));
        d.add(name).add(udid);
        Button save = primary("Register", "modal.device.submit");
        save.addActionListener(e -> { d.dispose(); service.registerDevice(name.getText(), udid.getText(), platform[0], r -> afterMutation(r, "Device registered")); });
        addDialogActions(d, save);
        showModal(d);
    }

    private void apnsDialog() {
        InteractionDialog d = modal("Add APNs auth key");
        TextField name = field("Display name", "Production APNs");
        TextField key = field("Key ID", "A1B2C3D4E5");
        TextField team = field("Team ID", "9WQ7X2K4LM");
        TextArea p8 = new TextArea("");
        p8.setHint("-----BEGIN PRIVATE KEY-----");
        prepareP8TextArea(p8, 5);
        d.add(name).add(key).add(team);
        label(d, "Auth key .p8", "CWFieldLabel");
        Button importP8 = outline("Import .p8 file", "modal.apns.importP8");
        importP8.addActionListener(e -> importP8(p8));
        d.add(importP8);
        d.add(p8);
        Button save = primary("Store key", "modal.apns.submit");
        save.addActionListener(e -> { d.dispose(); service.saveApnsKey(key.getText(), team.getText(), p8.getText(), name.getText(), r -> afterMutation(r, "APNs key stored")); });
        addDialogActions(d, save);
        showModal(d);
    }

    private void newProfileDialog() {
        final InteractionDialog d = modalFrame("New provisioning profile");
        final Container content = new Container(BoxLayout.y());
        content.setScrollableY(true);
        content.setUIID("CWDialogContent");
        d.add(BorderLayout.CENTER, content);

        // The dialog opens with App Store selected, and now says so in the model as well as on
        // the segment. It used to paint that segment selected while profileType held null, so
        // "Create" stayed disabled until you clicked the segment that already looked chosen --
        // and clicking it a second time silently went back to null. That is the "no combination
        // of buttons enables Create" half of issue #5636.
        final String[] profileType = {PROFILE_APP_STORE};
        final String[] bundleId = {null};
        final String[] certificateId = {null};
        // The picker starts narrowed to the project's own App IDs, with the whole account
        // one click away: the assumption is a default, not a restriction. Which of them is
        // chosen depends on the profile type, so it is decided in the rebuild below.
        final boolean[] showAllBundles = {false};
        final List<String> certs = new ArrayList<String>();
        final List<String> devs = new ArrayList<String>();
        // nameEdited: the suggested name follows the profile type until the user writes their own.
        // settingName: TextField.setText fires the data changed listener, so the suggestion would
        // otherwise mark itself as the user's edit and stop following after one type change.
        final boolean[] nameEdited = {false};
        final boolean[] settingName = {false};

        final Button create = primary("Create", "modal.profile.submit");
        final TextField name = field("Profile name", "My App App Store");
        name.setName("field.profileName");
        name.setText(defaultProfileName(profileType[0]));
        final Label requirement = new Label("");
        requirement.setUIID("CWFieldLabel");
        requirement.setName("modal.profile.requirement");
        requirement.setTextSelectionEnabled(true);

        final Button[] typeButtons = {
                segment("iOS App Store", false), segment("iOS Ad Hoc", false), segment("iOS Development", false),
                segment("Mac App Store", false), segment("Mac Direct", false), segment("Mac Development", false)};
        final String[] typeValues = {PROFILE_APP_STORE, "IOS_APP_ADHOC", PROFILE_DEVELOPMENT,
                PROFILE_MAC_STORE, PROFILE_MAC_DIRECT, "MAC_APP_DEVELOPMENT"};
        for (int i = 0; i < typeButtons.length; i++) {
            typeButtons[i].setName("pick.type." + typeValues[i].toLowerCase());
        }

        final Runnable[] rebuild = new Runnable[1];
        final Runnable revalidate = () -> {
            updateCreateProfileButton(create, requirement, profileType[0], bundleId[0], certs, devs, name.getText());
        };

        rebuild[0] = () -> {
            Container c = content;
            c.removeAll();
            // removeAll detaches the rows, not what is inside them, and the segment buttons and
            // the name field outlive a rebuild so their listeners and typed text survive it.
            // Re-adding one that still names its old row as its parent is rejected outright.
            for (Button b : typeButtons) {
                b.remove();
            }
            name.remove();
            // A device selection outlives the type it was made under, and the picker no longer
            // shows the ones that stopped being valid -- so it is dropped here, at the one place
            // every type change goes through, rather than in the click handler that happens to be
            // the way the type changed today.
            List<String> stillValid = WizardDecisions.retainUsableDevices(state, profileType[0], devs);
            devs.clear();
            devs.addAll(stillValid);
            updateSegmentButtons(typeButtons, typeValues, profileType[0]);
            label(c, "Profile type", "CWFieldLabel");
            c.add(actionRow(Component.LEFT, typeButtons[0], typeButtons[1], typeButtons[2]));
            c.add(actionRow(Component.LEFT, typeButtons[3], typeButtons[4], typeButtons[5]));

            label(c, "Bundle ID", "CWFieldLabel");
            // The project's own App ID and the ones derived from it for its extensions,
            // unless the user asked for the rest. Every App ID on the account was listed
            // here with equal weight, so the one identifier that can actually sign this
            // project had to be found in a list of everything anyone on the team ever
            // registered (issue #5654).
            // Only the App IDs this profile type can be created against. An App ID
            // registered for one platform cannot carry a profile for the other, and
            // offering the row anyway let it be picked outright: nothing refused the
            // selection, so Create submitted it and Apple rejected the request long after
            // the dialog said it was fine. The certificate section below is filtered the
            // same way, for the same reason.
            final String bundlePlatform = platformForProfile(profileType[0]);
            final List<SigningState.BundleId> usableBundles =
                    WizardDecisions.usableBundleIds(state.bundleIds, bundlePlatform);
            // Always the project's real identifier: the wizard refuses to start without one
            // (see runApp), so this cannot narrow the account to a placeholder that merely
            // happens to be registered in it and then preselect somebody else's app.
            final List<SigningState.BundleId> ownBundles =
                    WizardDecisions.projectBundleIds(usableBundles, projectDefaults().bundleId);
            final boolean narrowed = !showAllBundles[0] && !ownBundles.isEmpty();
            final List<SigningState.BundleId> shownBundles = narrowed ? ownBundles : usableBundles;
            // A bundle selection outlives both the profile type it was made under and the
            // list it was made from, and neither may be left standing out of sight: a
            // selection that is not among the rows on screen is a choice nothing accounts
            // for, and Create stayed enabled and submitted it. Dropped here, which is the
            // one place every type change and every widening or narrowing of the list goes
            // through, exactly as the device selection above is. With the list filtered by
            // platform this covers the wrong-platform selection too -- such a row is no
            // longer among them.
            SigningState.BundleId selectedBundle = findBundleById(bundleId[0]);
            if (selectedBundle != null && !shownBundles.contains(selectedBundle)) {
                bundleId[0] = null;
            }
            if (bundleId[0] == null) {
                // The project's own App ID for THIS profile type's platform. Choosing it
                // platform-neutrally picked the iOS record of an identifier registered for
                // both, and that selection then survived a switch to a Mac profile type: the
                // request went to Apple naming an App ID that cannot carry it. It is always
                // one of the rows on screen -- narrowing the list is what narrows it TO.
                SigningState.BundleId projectBundle =
                        findBundleByIdentifier(projectDefaults().bundleId, bundlePlatform);
                if (projectBundle != null) {
                    bundleId[0] = projectBundle.id();
                }
            }
            final List<Button> bundleButtons = new ArrayList<Button>();
            for (SigningState.BundleId b : shownBundles) {
                Button pick = choice(b.identifier(), b.name(), b.id().equals(bundleId[0]));
                pick.setName("pick.bundle." + b.id());
                bundleButtons.add(pick);
                pick.addActionListener(e -> {
                    // Single select, and re-picking the current one is a no-op rather than a
                    // silent deselect -- a second click on a chosen row used to clear it.
                    bundleId[0] = b.id();
                    updateChoiceButtons(bundleButtons, bundleId[0]);
                    revalidate.run();
                });
                c.add(pick);
            }
            // The toggle appears only when it would change what is on screen: an account
            // holding nothing but this project's App IDs has nothing to reveal or hide.
            if (ownBundles.size() < usableBundles.size() && !ownBundles.isEmpty()) {
                Button toggle = narrowed
                        ? outline("Show all " + usableBundles.size() + " bundle IDs",
                                "btn.profileShowAllBundles")
                        : outline("Show only this project's bundle IDs",
                                "btn.profileShowProjectBundles");
                toggle.addActionListener(e -> {
                    showAllBundles[0] = !showAllBundles[0];
                    rebuild[0].run();
                });
                c.add(toggle);
            }
            // Whether THIS project has an App ID this profile type can use, not whether the
            // account holds one for anybody. An account full of other apps' Mac App IDs
            // makes the list non-empty while the project's own identifier is still missing
            // from it, and the developer is then offered other people's apps and no way to
            // register their own -- the Bundle IDs page registers iOS identifiers only.
            if (ownBundles.isEmpty()) {
                // Whether THIS identifier is already registered decides the remedy, not
                // whether the account holds any bundle IDs at all. An account full of other
                // apps' iOS App IDs says nothing about whether this one can be registered
                // for macOS, and testing the account left that case with an explanation and
                // no way to act on it -- a Mac profile could not be reached from anywhere.
                if (findBundleByIdentifier(projectDefaults().bundleId) == null) {
                    Button createBundle = outline("Register bundle ID first", "btn.profileNeedsBundle");
                    createBundle.addActionListener(e -> { d.dispose(); bundleDialog(null, null, bundlePlatform); });
                    c.add(createBundle);
                } else {
                    // Registered, but not for this platform -- and this is not the same
                    // remedy. Apple registers an identifier once for the whole account, so
                    // an App ID that exists for iOS cannot be registered again for macOS;
                    // the platform is added to the existing one in the portal. Saying so
                    // beats an empty section, which is what filtering the list would
                    // otherwise leave behind.
                    label(c, "No bundle ID is registered for "
                            + bundlePlatformName(bundlePlatform)
                            + ". Automatic setup registers one, unless the identifier is already"
                            + " registered for another platform -- Apple registers it once, and"
                            + " the platform is added to it in the Apple Developer portal.",
                            "CWCardMeta");
                }
            }

            label(c, "Certificate", "CWFieldLabel");
            // Only the certificates this profile type can actually be signed with. Offering all
            // of them let a Mac Installer certificate be picked for an iOS App Store profile,
            // which Apple rejects at creation time -- long after the wizard said it was fine.
            // Note this is NOT compatibleCertificates: that one also demands a stored private
            // key, which creating a profile does not need and which a certificate synced from
            // Apple often does not have.
            List<SigningState.Certificate> usable = WizardDecisions.profileCertificateChoices(state, profileType[0]);
            // Nothing is preselected while there is a choice to make, but when the account
            // holds one certificate this profile could be signed with, picking it is not a
            // decision -- it is the answer, and leaving it blank only disables Create until
            // the user finds the single row and clicks it (issue #5654).
            //
            // This fills an EMPTY selection and never replaces one, which is all it has to
            // do: the only thing that changes which certificates are usable is the profile
            // type, and its listener clears the selection before asking for this rebuild.
            // A stale certificate therefore cannot reach canCreateProfile -- the dead-end
            // stage of the structure harness is what keeps that true.
            if (certificateId[0] == null) {
                SigningState.Certificate only = soleCertificate(usable);
                if (only != null) {
                    certificateId[0] = String.valueOf(only.id());
                    certs.clear();
                    certs.add(only.appleCertId());
                }
            }
            final List<Button> certButtons = new ArrayList<Button>();
            for (SigningState.Certificate cert : usable) {
                String id = String.valueOf(cert.id());
                // The list is already filtered to one certificate type, so repeating that type on
                // every row says nothing. The private key is the thing that differs between them,
                // and saying so here beats discovering it at install time -- the one step that
                // actually needs it. A Button clips rather than wraps, so this stays short.
                String detail = cert.privateKeyPresent() ? null : "no stored private key";
                Button pick = choice(certificateChoiceTitle(cert), detail, id.equals(certificateId[0]));
                pick.setName("pick.cert." + cert.id());
                certButtons.add(pick);
                pick.addActionListener(e -> {
                    certs.clear();
                    certificateId[0] = id;
                    certs.add(cert.appleCertId());
                    updateChoiceButtons(certButtons, certificateId[0]);
                    revalidate.run();
                });
                c.add(pick);
            }
            if (usable.isEmpty()) {
                label(c, "No active " + typeLabel(WizardDecisions.requiredCertificateType(profileType[0]))
                        + " certificate. Generate one first.", "CWCardMeta");
                // Opens on the type this profile needs. It used to open on the dialog's own
                // default, and for Mac Development that type was not even offered there -- the
                // suggested remedy led back to the same disabled form.
                final String needed = WizardDecisions.requiredCertificateType(profileType[0]);
                Button makeCert = outline("Generate certificate", "btn.profileNeedsCert");
                makeCert.addActionListener(e -> { d.dispose(); certificateDialog(needed); });
                c.add(makeCert);
            }

            if (WizardDecisions.profileRequiresDevices(profileType[0])) {
                label(c, "Devices", "CWFieldLabel");
                // Disabled devices are still on the account and Apple rejects a request that
                // names one, so the picker offers exactly what deviceIdsFor sends. Listing them
                // and letting "select all" sweep them in made one click enough to build a
                // request that could not succeed.
                final List<SigningState.Device> devices = WizardDecisions.usableDevices(state, profileType[0]);
                final List<CheckBox> deviceBoxes = new ArrayList<CheckBox>();
                Button all = outline("Select all", "modal.profile.selectAllDevices");
                Button none = outline("Clear", "modal.profile.clearDevices");
                all.addActionListener(e -> {
                    devs.clear();
                    for (SigningState.Device dev : devices) {
                        devs.add(dev.id());
                    }
                    for (CheckBox box : deviceBoxes) {
                        box.setSelected(true);
                    }
                    revalidate.run();
                });
                none.addActionListener(e -> {
                    devs.clear();
                    for (CheckBox box : deviceBoxes) {
                        box.setSelected(false);
                    }
                    revalidate.run();
                });
                c.add(actionRow(Component.LEFT, all, none));
                for (SigningState.Device device : devices) {
                    CheckBox cb = new CheckBox(device.name() + "   " + device.udid());
                    cb.setName("pick.device." + device.id());
                    cb.setUIID("CWFieldLabel");
                    cb.setSelected(devs.contains(device.id()));
                    deviceBoxes.add(cb);
                    cb.addActionListener(e -> {
                        if (cb.isSelected()) {
                            if (!devs.contains(device.id())) {
                                devs.add(device.id());
                            }
                        } else {
                            devs.remove(device.id());
                        }
                        revalidate.run();
                    });
                    c.add(cb);
                }
                if (devices.isEmpty()) {
                    label(c, "No enabled " + ("MAC_OS".equals(WizardDecisions.devicePlatformFor(profileType[0]))
                            ? "Mac" : "iOS") + " devices. Register one before creating this profile type.",
                            "CWCardMeta");
                }
            } else {
                // An App Store or Developer ID profile is not device limited, and the device list
                // used to be rendered anyway: a screen of check boxes that changed nothing, in
                // front of the profile name field you actually had to reach.
                label(c, "Devices", "CWFieldLabel");
                label(c, profileTypeName(profileType[0])
                        + " profiles are not limited to specific devices.", "CWCardMeta");
            }

            label(c, "Profile name", "CWFieldLabel");
            c.add(name);
            revalidate.run();
            c.revalidate();
        };

        name.addDataChangedListener((type, index) -> {
            if (!settingName[0]) {
                nameEdited[0] = true;
            }
            revalidate.run();
        });
        for (int i = 0; i < typeButtons.length; i++) {
            final String value = typeValues[i];
            typeButtons[i].addActionListener(e -> {
                if (value.equals(profileType[0])) {
                    return;
                }
                profileType[0] = value;
                // The certificate list is type specific, so a selection that no longer belongs
                // has to go with it rather than quietly staying in the request.
                certificateId[0] = null;
                certs.clear();
                if (!nameEdited[0]) {
                    settingName[0] = true;
                    try {
                        name.setText(defaultProfileName(value));
                    } finally {
                        settingName[0] = false;
                    }
                }
                rebuild[0].run();
            });
        }
        create.addActionListener(e -> {
            if (!WizardDecisions.canCreateProfile(profileType[0], bundleId[0], certs, devs, name.getText())) {
                return;
            }
            d.dispose();
            service.createProfile(name.getText(), profileType[0], bundleId[0], certs, devs,
                    r -> afterMutation(r, "Profile created"));
        });
        rebuild[0].run();
        addDialogFooter(d, create, requirement);
        showLargeModal(d);
    }

    /// The name a fresh profile of this type gets, so the field is never blank on arrival and
    /// stops tracking the type the moment the user types their own.
    private String defaultProfileName(String profileType) {
        return projectDefaults().appName + " " + profileTypeName(profileType);
    }

    /// The profile type as a person writes it. [#profileTypeLabel] is the table spelling: it
    /// strips the platform prefix, so IOS_APP_STORE reduces to "STORE", which is fine in a column
    /// headed "Type" and reads as a mistake in a sentence or in a suggested profile name.
    private String profileTypeName(String profileType) {
        if (PROFILE_APP_STORE.equals(profileType)) {
            return "App Store";
        }
        if ("IOS_APP_ADHOC".equals(profileType)) {
            return "Ad Hoc";
        }
        if (PROFILE_DEVELOPMENT.equals(profileType)) {
            return "Development";
        }
        if (PROFILE_MAC_STORE.equals(profileType)) {
            return "Mac App Store";
        }
        if (PROFILE_MAC_DIRECT.equals(profileType)) {
            return "Mac Developer ID";
        }
        if ("MAC_APP_DEVELOPMENT".equals(profileType)) {
            return "Mac Development";
        }
        if ("IOS_APP_INHOUSE".equals(profileType)) {
            return "In House";
        }
        if (profileType != null && profileType.startsWith("MAC_CATALYST_APP_")) {
            return "Mac Catalyst " + titleCase(profileType.substring("MAC_CATALYST_APP_".length()));
        }
        return titleCase(profileType).replace("Ios", "iOS").replace("Tvos", "tvOS");
    }

    private void autoSetupCurrentProject() {
        ProjectDefaults defaults = projectDefaults();
        autoSetupWarnings.clear();
        // Both of the run's own records start empty. The reissue guard exists to stop one
        // run deleting profiles forever; carrying it into the NEXT run turns it into the
        // opposite -- a delete that failed leaves the id behind, and the retry then reads
        // "already handled", skips the delete and installs the invalid profile it was
        // supposed to replace, so the project ends up signed with assets that cannot sign.
        reissuedProfiles.clear();
        autoSetupProject(defaults.bundleId, defaults.appName);
    }

    private void autoSetupProject(String bundleIdentifier, String appName) {
        if (!state.credential.configured()) {
            showPageMessage("Connect an App Store Connect API key before generating signing assets.", true);
            go(Section.CREDENTIAL);
            return;
        }
        if (!canInstallIntoProject()) {
            return;
        }
        // The iOS record specifically, because everything below this uses one. A neutral
        // existence test was answered by the macOS registration of the same identifier on
        // an account that had run Mac setup first: the create was skipped, and the run then
        // stopped several steps later saying the bundle ID "could not be found after
        // refresh" -- about an App ID it had never tried to create.
        SigningState.BundleId existing = findBundleByIdentifier(bundleIdentifier, "IOS");
        if (existing == null) {
            // Registered, but not for iOS. Apple registers an identifier once for the whole
            // account, so asking again returns "not available" (the refusal issue #5652 is
            // about) and adding iOS to it is a portal action the signing API does not offer.
            // The Mac stages do not need the iOS App ID, so the run says what it skipped and
            // goes on to do them -- the same shape as the Mac half skipping when the
            // identifier is iOS-only.
            SigningState.BundleId taken = findBundleByIdentifier(bundleIdentifier);
            if (taken != null) {
                warnDuringAutoSetup("iOS signing was skipped: the App ID " + bundleIdentifier
                        + " is registered for " + bundlePlatformName(taken.platform())
                        + ", and Apple registers an identifier once. Enable iOS on it in the Apple"
                        + " Developer portal to sign iOS builds with it.");
                ensurePushCapabilities(bundleIdentifier,
                        () -> autoSetupMacStages(
                                () -> finishAutoSetup("Automatic signing setup completed.")));
                return;
            }
            showPageMessage("Creating Bundle ID " + bundleIdentifier + "...", false);
            service.createBundleId(bundleIdentifier, appName, projectWantsPush("IOS"), r -> {
                if (!r.ok) {
                    showPageMessage(r.message, true);
                    return;
                }
                refreshForAutoSetup(() -> autoSetupDefaultProfiles(bundleIdentifier, appName));
            });
        } else {
            ensurePushCapabilities(bundleIdentifier,
                    () -> autoSetupDefaultProfiles(bundleIdentifier, appName));
        }
    }

    /// Asserts every capability this project needs on the App IDs it already has, before
    /// any profile is issued from them.
    ///
    /// One at a time would be enough if the platforms were always separate records, and
    /// they are not: Apple's UNIVERSAL registration is ONE App ID serving both. Enabling
    /// the Mac half at the start of the Mac stages therefore changed the capabilities of
    /// the same App ID the iOS profiles had just been issued from, and Apple invalidates a
    /// profile issued before a capability change -- the run reissued only its Mac profiles
    /// and finished with the iOS pair installed and dead. A profile is a snapshot, so every
    /// change to what it is a snapshot OF has to happen first.
    private void ensurePushCapabilities(String bundleIdentifier, Runnable next) {
        // The Mac half on the identifier the Mac stages sign with: macos.bundleId may name
        // another App ID than the package, and its profiles are issued from that one.
        ensurePushCapability(bundleIdentifier, "IOS",
                () -> ensurePushCapability(macBundleIdentifier(), "MAC_OS", next));
    }

    /// Asserts push notifications on an App ID this run did not create.
    ///
    /// Registration is the only place the capability was ever set, which covers exactly
    /// the App IDs the wizard made itself. A project that turns `ios.includePush` on
    /// later reuses the App ID it already has, so nothing enabled the capability while
    /// the builder started stamping an aps-environment entitlement on the app -- and an
    /// entitlement the profile does not grant is a codesign failure, not a warning.
    ///
    /// Asserted rather than compared, exactly as the App Group step above does it and for
    /// the same reason: the service reports no capabilities with an App ID, so there is
    /// nothing to compare against. Enabling one that is already on is what that step has
    /// been doing on every run. It goes before the profiles, because a profile is a
    /// snapshot of the capabilities the App ID had when it was issued, and the ones a
    /// capability change leaves behind are reissued by [#autoSetupProfile].
    ///
    /// A failure is a warning rather than the end of the run: the iOS assets that follow
    /// are still worth having, and the banner names the App ID that needs the capability.
    ///
    /// Resolved here, by identifier AND platform, rather than taken from the caller: the
    /// existence test above answers with a record of any platform, and Apple returns an
    /// account's App IDs in no documented order, so on an account holding both records of
    /// one identifier the capability could land on the macOS one while every iOS profile
    /// was issued from the other.
    private void ensurePushCapability(String bundleIdentifier, String platform, Runnable next) {
        SigningState.BundleId bundle = findBundleByIdentifier(bundleIdentifier, platform);
        if (!projectWantsPush(platform) || bundle == null) {
            next.run();
            return;
        }
        showPageMessage("Enabling push notifications on " + bundle.identifier() + "...", false);
        service.enablePushCapability(bundle.id(), r -> {
            if (!r.ok) {
                // Naming the hint that actually asked for it. The two platforms declare push
                // through different settings, and a Mac-only project sent to ios.includePush
                // is being pointed at something it never set.
                warnDuringAutoSetup("Push notifications could not be enabled on " + bundle.identifier()
                        + ": " + r.message + " The " + ("MAC_OS".equals(platform) ? "Mac " : "")
                        + "build stamps a push entitlement because " + pushHintName(platform)
                        + " asks for it, and signing fails until the App ID grants it.");
                next.run();
                return;
            }
            refreshForAutoSetup(next);
        });
    }

    /// Enables every App Group an extension in this project needs on the MAIN App ID, before any
    /// of the app's own profiles are created.
    ///
    /// A provisioning profile is a snapshot of the App ID's capabilities at the moment it is
    /// issued, and nothing in this flow reissues the app's profiles afterwards. Enabling the
    /// group later -- which is where the per-extension setup does it, because that is where the
    /// group is needed for the extension -- left the app's own development and App Store profiles
    /// without com.apple.security.application-groups, while the builder puts that entitlement in
    /// the app. The device build then cannot sign, on the path the wizard recommends.
    ///
    /// Whether a profile can still sign what this build produces.
    ///
    /// Apple marks a profile INVALID when its App ID's capabilities change, which is exactly what
    /// enabling the App Group does -- so the profiles that have to be reissued say so themselves,
    /// and this reads that rather than guessing. It used to retire every matching profile
    /// whenever the groups were asserted, because the signing state carries no per-bundle group
    /// association to compare against; asserting them is not the same as changing them, so a
    /// second run of automatic setup deleted profiles that were perfectly good -- a colleague's
    /// among them, since they belong to the App ID rather than to whoever made them.
    private static boolean isUsableProfile(SigningState.Profile profile) {
        return profile.status() == null || "ACTIVE".equals(profile.status());
    }

    /// Every step of the current automatic setup run that could not be done, in the order
    /// they were found. Reported together when the run ends -- see [#finishAutoSetup].
    private final List<String> autoSetupWarnings = new ArrayList<String>();
    /// What a full run does when Apple will not issue the Developer ID certificate: the steps
    /// after it. Only the Account Holder can create that one, on Apple's website, and an app that is
    /// not distributed that way does not need it. Null while nothing may be skipped.
    private Runnable afterRefusedCertificate;

    /// Profile IDs already retired in this run, so a delete that does not take cannot loop.
    private final java.util.Set<Long> reissuedProfiles = new java.util.HashSet<Long>();

    /// True when this project will actually be given a generated document provider extension.
    ///
    /// Both hints decide it, exactly as they do in the builder
    /// (`usesDocuments && ios.documentProvider.extension != false`) and in the signing preflight.
    /// Keying on `enabled` alone would have the wizard create an App ID, an App Group and two
    /// profiles for an extension the build then skips -- and, worse, reissue the app's own
    /// profiles to carry a capability it does not need.
    private boolean documentProviderRequested() {
        return binding != null
                && "true".equals(readSetting(binding.settings(),
                        "codename1.arg.ios.documentProvider.enabled"))
                && !"false".equals(readSetting(binding.settings(),
                        "codename1.arg.ios.documentProvider.extension"));
    }

    /// Whether automatic setup should register the App ID of `platform` with push
    /// notifications.
    ///
    /// It used to turn push on for every App ID it created, so a project that had never
    /// asked for it got an App ID -- and every profile issued from it -- carrying the
    /// capability, which is visible on the Apple Developer site and puzzling to find
    /// there (issue #5657). The one thing that decides it is the hint the builder reads:
    /// `ios.includePush`, defaulting to off, compared the way IPhoneBuilder compares it.
    ///
    /// The builder also infers push for an app that uses `com.codename1.call.voip`
    /// without setting the hint, from a scan of the compiled classes the wizard does not
    /// have. A project that declares the voip background mode says the same thing in the
    /// settings file, and that much is read here -- see
    /// [WizardDecisions#pushRequested(String,String)] for what is left over.
    ///
    /// Local notifications are NOT push, and a project using them must not have this
    /// capability put on its App ID. IPhoneBuilder's `usesLocalNotifications` links
    /// UserNotifications.framework and keeps the notification handling in the app
    /// delegate; it does not emit an entitlement, and the block that runs when push was
    /// not asked for STRIPS the push code even from an app that uses them. iOS asks for
    /// nothing from an App ID to schedule a local notification -- only a remote one needs
    /// the capability, which is why `aps-environment` appears nowhere in that builder and
    /// the push entitlement reaches an iOS app through the provisioning profile. The
    /// signing guide's note that the build server enables the notification entitlement for
    /// a LocalNotification project even when `ios.includePush` is false is about not
    /// hand-stripping that entitlement to quieten App Store Connect; it is not a
    /// requirement on the App ID. Provisioning push for it would be issue #5657 again:
    /// a capability nobody asked for, on every project that schedules a reminder.
    private boolean projectWantsPush(String platform) {
        if (binding == null) {
            return false;
        }
        if ("MAC_OS".equals(platform)) {
            // The Mac build declares the APNs entitlement from its own hint, and a Mac App
            // ID has to grant what a Mac build declares. Asking the iOS question here
            // registered a Mac App ID without push for a project whose Mac build carries
            // the entitlement, and put it on one for a project whose push is iOS only.
            // MacOSBuildHints reads the older macNative spelling as a fallback, so this
            // does too.
            String aps = readSetting(binding.settings(), "codename1.arg.macos.entitlements.apsEnvironment");
            if (aps == null || aps.trim().isEmpty()) {
                aps = readSetting(binding.settings(),
                        "codename1.arg.macNative.entitlements.apsEnvironment");
            }
            return WizardDecisions.macPushRequested(aps);
        }
        return WizardDecisions.pushRequested(
                readSetting(binding.settings(), "codename1.arg.ios.includePush"),
                readSetting(binding.settings(), "codename1.arg.ios.background_modes"));
    }

    /// How an App ID's push capability reads in the tables.
    ///
    /// "Unknown" rather than "Off" when the service did not say: the listing the wizard
    /// refreshes from carries no capabilities, so an App ID with push enabled at Apple
    /// was reported here as having it off -- which is what the profile the wizard then
    /// created contradicted on the Apple Developer site (issue #5657). Saying nothing is
    /// known is worth more than a confident wrong answer; the Apple Developer portal is
    /// where the capability itself is read and changed.
    private String pushLabel(SigningState.BundleId b) {
        Boolean push = b.pushEnabled();
        if (push == null) {
            return "Unknown";
        }
        return push.booleanValue() ? "Enabled" : "Off";
    }

    /// What has to happen after the push capability is turned on by hand.
    ///
    /// A profile is a snapshot of the App ID's capabilities at the moment it was issued,
    /// and Apple invalidates the ones a capability change leaves behind -- which is what
    /// [#isUsableProfile] and the reissue in [#autoSetupProfile] exist for. Reporting
    /// success and stopping would leave the project installed against profiles that no
    /// longer sign, so the developer would have fixed the App ID and still be looking at
    /// the same codesign failure.
    ///
    /// Conditional, because the wizard cannot read a capability back: if push was already
    /// on, the call changed nothing and nothing was invalidated. The remedy is offered
    /// rather than performed for the same reason -- and it is the flow that already knows
    /// how to do it, which reissues exactly the profiles Apple marked invalid.
    private void afterPushEnabled(SigningState.BundleId bundle) {
        String message = "Push notifications are on for " + bundle.identifier()
                + ". Apple invalidates the provisioning profiles issued before a capability"
                + " change, so if this turned push on, the ones this project uses have to be"
                + " reissued before it can sign.";
        boolean projectOwnsIt = binding != null && bundle.identifier() != null
                && bundle.identifier().equals(projectDefaults().bundleId);
        if (projectOwnsIt) {
            showPageMessage(message, true, "Run automatic setup", this::autoSetupCurrentProject);
            return;
        }
        showPageMessage(message + " Recreate them from the profiles page.", true);
    }

    /// The build hint that turns push on for this platform, as a developer would search
    /// for it in their settings file.
    private String pushHintName(String platform) {
        return "MAC_OS".equals(platform) ? "macos.entitlements.apsEnvironment" : "ios.includePush";
    }

    /// Apple's BundleIdPlatform as a person reads it.
    private String bundlePlatformName(String platform) {
        if ("MAC_OS".equals(platform)) {
            return "macOS";
        }
        if ("UNIVERSAL".equals(platform)) {
            return "all platforms";
        }
        if (platform == null || platform.trim().isEmpty()) {
            return "another platform";
        }
        return "IOS".equals(platform) ? "iOS" : platform;
    }

    private void autoSetupMainAppGroups(String bundleIdentifier, String appName, Runnable next) {
        boolean widgets = binding != null
                && ProjectIO.readSurfacesManifest(binding.projectDir()) != null;
        boolean documents = documentProviderRequested();
        if (!widgets && !documents) {
            next.run();
            return;
        }
        ProjectDefaults defaults = projectDefaults();
        // One group per extension kind, de-duplicated: a project using both usually shares one.
        List<String> wanted = new ArrayList<String>();
        // Whatever the project already declares comes first. enableAppGroupCapability REPLACES the
        // App ID's group association rather than adding to it, so a group the developer configured
        // by hand -- for a share extension, say -- would be dropped here and then be missing from
        // the reissued profile, while the builder still writes it into the entitlements from
        // ios.app_groups. That combination cannot sign. The wizard has no way to read the App ID's
        // current association back from the service, so the project's own hint is the source: it
        // is also exactly the set the next build will demand.
        if (binding != null) {
            String declared = readSetting(binding.settings(), "codename1.arg.ios.app_groups");
            for (String group : WizardDecisions.declaredAppGroups(declared)) {
                addIfMissing(wanted, group);
            }
        }
        if (widgets) {
            addIfMissing(wanted, resolveAppGroupIdentifier(defaults));
        }
        if (documents) {
            addIfMissing(wanted, resolveDocumentProviderAppGroup(defaults));
        }
        if (wanted.isEmpty()) {
            next.run();
            return;
        }
        showPageMessage("Enabling App Groups on " + bundleIdentifier + "...", false);
        enableGroupsOnMainBundle(bundleIdentifier, appName, wanted, 0,
                new ArrayList<String>(), next);
    }

    /// Creates each wanted group in turn, then enables the whole set on the main App ID at once.
    /// Enabling replaces the capability's group list rather than adding to it, so they have to
    /// travel together.
    private void enableGroupsOnMainBundle(String bundleIdentifier, String appName,
            List<String> wanted, int index, List<String> appleIds, Runnable next) {
        if (index >= wanted.size()) {
            SigningState.BundleId mainBundle = findBundleByIdentifier(bundleIdentifier, "IOS");
            if (mainBundle == null) {
                showPageMessage("Main bundle ID could not be found after refresh.", true);
                return;
            }
            service.enableAppGroupCapability(mainBundle.id(), appleIds, r -> {
                if (!r.ok) {
                    showPageMessage(r.message, true);
                    return;
                }
                refreshForAutoSetup(next);
            });
            return;
        }
        findOrCreateAppGroup(wanted.get(index), appName + " Shared", group -> {
            appleIds.add(group.id());
            refreshForAutoSetup(() -> enableGroupsOnMainBundle(bundleIdentifier, appName, wanted,
                    index + 1, appleIds, next));
        });
    }

    private static void addIfMissing(List<String> list, String value) {
        if (value != null && value.length() > 0 && !list.contains(value)) {
            list.add(value);
        }
    }

    private void autoSetupDefaultProfiles(String bundleIdentifier, String appName) {
        // The group goes on the App ID first; everything after this issues profiles that have to
        // carry it.
        autoSetupMainAppGroups(bundleIdentifier, appName,
                () -> autoSetupDefaultProfilesAfterGroups(bundleIdentifier, appName));
    }

    private void autoSetupDefaultProfilesAfterGroups(String bundleIdentifier, String appName) {
        autoSetupCertificate(bundleIdentifier, appName, PROFILE_DEVELOPMENT,
                () -> autoSetupCertificate(bundleIdentifier, appName, PROFILE_APP_STORE,
                        () -> autoSetupMacStages(
                                () -> autoSetupWidgetExtension(bundleIdentifier, appName,
                                        () -> autoSetupDocumentProviderExtension(bundleIdentifier, appName,
                                                () -> autoSetupSafariExtension(bundleIdentifier, appName,
                                                        () -> finishAutoSetup("Automatic signing setup completed.")))))));
    }

    /// The Mac half of a run: the store and Developer ID profiles, in that order.
    ///
    /// Named because it is reached two ways -- after the iOS half, and instead of it when
    /// the identifier turns out not to be registered for iOS. The extensions are not part
    /// of it: they are App IDs derived from the app's own iOS one.
    private void autoSetupMacStages(Runnable next) {
        autoSetupMacProject(PROFILE_MAC_STORE, () -> {
            afterRefusedCertificate = next;
            autoSetupMacProject(PROFILE_MAC_DIRECT, () -> {
                afterRefusedCertificate = null;
                next.run();
            });
        });
    }

    private void autoSetupMacProject(String profileType) {
        afterRefusedCertificate = null;
        autoSetupWarnings.clear();
        reissuedProfiles.clear();
        final ProjectDefaults defaults = projectDefaults();
        final String macBundleId = macBundleIdentifier();
        // The Mac capability only: this button is scoped to Mac signing, and asserting the
        // iOS one here would change an App ID this run has no intention of reissuing
        // profiles from. The full run asserts both, because it reissues both.
        ensurePushCapability(macBundleId, "MAC_OS", () -> {
            // And it reissues one profile type, while a capability change invalidates every
            // profile the App ID ever issued -- both Mac types, and on a UNIVERSAL
            // registration the iOS ones too, since that is one App ID serving both. What
            // this button does not cover, it says, and points at the run that does.
            if (projectWantsPush("MAC_OS") && hasOtherProfiles(macBundleId, profileType)) {
                warnDuringAutoSetup("Only the " + profileTypeName(profileType)
                        + " profile was reissued here. If asserting the push capability changed it,"
                        + " Apple invalidated the other profiles issued from " + macBundleId
                        + " -- automatic setup reissues them.");
            }
            autoSetupMacProject(profileType, () -> finishAutoSetup("Mac signing setup completed."));
        });
    }

    /// Whether the account holds a profile for this identifier that this run is not going
    /// to reissue. Read from the profiles rather than assumed, so the caveat above appears
    /// for an account that has something to lose and stays quiet for one that does not.
    private boolean hasOtherProfiles(String bundleIdentifier, String profileType) {
        for (SigningState.Profile p : state.profiles) {
            if (bundleIdentifier != null && bundleIdentifier.equals(p.bundleId())
                    && !profileType.equals(p.profileType())) {
                return true;
            }
        }
        return false;
    }

    private void autoSetupMacProject(String profileType, Runnable next) {
        ProjectDefaults defaults = projectDefaults();
        final String macBundleId = macBundleIdentifier();
        final Runnable withExt = () -> autoSetupMacSafariExtension(profileType, macBundleId,
                defaults.appName, next);
        if (!state.credential.configured()) {
            showPageMessage("Connect an App Store Connect API key before generating Mac signing assets.", true);
            go(Section.CREDENTIAL);
            return;
        }
        if (!canInstallIntoProject()) {
            return;
        }
        SigningState.BundleId existing = findBundleByIdentifier(macBundleId, "MAC_OS");
        if (existing == null) {
            // An App ID identifier belongs to the account, not to a platform, so Apple
            // will not register this one a second time for macOS. Asking anyway is what
            // produced "An App ID with Identifier '...' is not available. Please enter a
            // different string." in the middle of a run that was otherwise going fine --
            // an alarming message about a step that could never have worked (issue
            // #5652). Adding macOS to the existing App ID is a portal action the signing
            // API does not offer, so the run says so and carries on with the iOS assets
            // it did produce.
            SigningState.BundleId taken = findBundleByIdentifier(macBundleId);
            if (taken != null) {
                warnDuringAutoSetup("Mac signing was skipped: the App ID " + macBundleId
                        + " is registered for " + bundlePlatformName(taken.platform())
                        + ", and Apple registers an identifier once. Enable macOS on it in the Apple"
                        + " Developer portal to sign Mac builds with it.");
                next.run();
                return;
            }
            showPageMessage("Creating Mac Bundle ID " + macBundleId + "...", false);
            service.createBundleId(macBundleId, defaults.appName, "MAC_OS",
                    projectWantsPush("MAC_OS"), r -> {
                if (!r.ok) {
                    showPageMessage(r.message, true);
                    return;
                }
                refreshForAutoSetup(() -> autoSetupCertificate(macBundleId, defaults.appName,
                        profileType, withExt));
            });
        } else {
            autoSetupCertificate(macBundleId, defaults.appName, profileType, withExt);
        }
    }

    /// The Safari extension's Mac App ID (the app's Mac identifier plus `.SafariExtension`,
    /// which MacOSNativeBuilder derives from `macos.bundleId`) and its profile for this channel.
    private void autoSetupMacSafariExtension(String profileType, String macBundleId, String appName,
            Runnable next) {
        if (!safariExtensionRequested() || macBundleId == null || macBundleId.trim().isEmpty()) {
            next.run();
            return;
        }
        final String distribution = PROFILE_MAC_DIRECT.equals(profileType) ? "developerID" : "appStore";
        autoSetupExtension(new ExtensionSigning(SAFARI_EXTENSION_SUFFIX, "Mac Safari extension",
                macBundleId.trim() + ".SafariExtension", null,
                (d, path, unused) -> SigningAssetInstaller.applyMacSafariExtensionSigning(
                        binding.settings(), distribution, path),
                "MAC_OS", profileType),
                macBundleId, appName, next);
    }

    /// `platform` is the one the App ID was registered for, and it has to be carried here:
    /// this looks the bundle back up after a refresh, and looking for the iOS record of an
    /// identifier registered only for macOS finds nothing -- the group would be created and
    /// then reported as a bundle that cannot be found.
    private void enableAppGroupsForBundle(String bundleIdentifier, String platform) {
        ProjectDefaults defaults = projectDefaults();
        String groupId = resolveAppGroupIdentifier(defaults);
        String groupName = defaults.appName + " Shared";
        showPageMessage("Enabling App Groups for " + bundleIdentifier + "...", false);
        findOrCreateAppGroup(groupId, groupName, group -> refreshForAutoSetup(() -> {
            SigningState.BundleId bundle = findBundleByIdentifier(bundleIdentifier, platform);
            if (bundle == null) {
                showPageMessage("Bundle ID was created but could not be found after refresh.", true);
                return;
            }
            List<String> ids = new ArrayList<String>();
            ids.add(group.id());
            service.enableAppGroupCapability(bundle.id(), ids, rr -> {
                if (!rr.ok) {
                    showPageMessage(rr.message, true);
                    return;
                }
                clearPageMessage();
                ToastBar.showMessage("App Groups enabled", FontImage.MATERIAL_CHECK);
                reload();
            });
        }));
    }

    private String resolveAppGroupIdentifier(ProjectDefaults defaults) {
        String fromManifest = binding == null ? null
                : surfacesAppGroup(ProjectIO.readSurfacesManifest(binding.projectDir()));
        return firstNonEmpty(fromManifest, WizardDecisions.defaultAppGroup(defaults.packageName));
    }

    /// The bundle id to provision for the document provider.
    ///
    /// The project can rename the generated target through the extension's build settings, and
    /// the builder applies that override to the Xcode target. Provisioning the default name
    /// instead would create an App ID and profiles for a target nobody is building: the wizard
    /// would finish reporting success, and the build would then fail in signing -- which is also
    /// what the provisioning preflight now reports, having learned to read the same override.
    private String resolveDocumentProviderBundleId(ProjectDefaults defaults) {
        return WizardDecisions.documentProviderExtensionBundleId(defaults.packageName,
                binding == null ? null : readSetting(binding.settings(),
                        "codename1.arg.ios.documentProvider.buildSettings"
                                + ".PRODUCT_BUNDLE_IDENTIFIER"));
    }

    /// The App Group to provision for the document provider.
    ///
    /// A project that already names one in ios.documentProvider.appGroup keeps it. Falling
    /// through to the shared resolver would provision a different group and then let the
    /// installer overwrite the hint with it -- silently moving the shared container out from
    /// under content the app had already published, which then disappears until the next
    /// publish.
    private String resolveDocumentProviderAppGroup(ProjectDefaults defaults) {
        String configured = binding == null ? null
                : readSetting(binding.settings(), "codename1.arg.ios.documentProvider.appGroup");
        return firstNonEmpty(configured, resolveAppGroupIdentifier(defaults));
    }

    private static String surfacesAppGroup(ProjectIO.SurfacesManifest manifest) {
        return manifest == null ? null : manifest.appGroup();
    }

    /// Reuses an App Group already known to the current state, otherwise creates it.
    private void findOrCreateAppGroup(String identifier, String name,
                                      com.codename1.util.OnComplete<SigningState.AppGroup> onGroup) {
        for (SigningState.AppGroup g : state.appGroups) {
            if (g.identifier() != null && g.identifier().equals(identifier)) {
                onGroup.completed(g);
                return;
            }
        }
        service.createAppGroup(identifier, name, r -> {
            if (!r.ok || r.value == null) {
                showPageMessage(r.ok ? "Server returned no App Group" : r.message, true);
                return;
            }
            onGroup.completed(r.value);
        });
    }

    /// What differs between the app extensions the wizard can sign for. Everything else --
    /// find-or-create the App Group, enable it on the app and on the extension, create an App
    /// Store profile and a development one, download both, write them into the project -- is the
    /// same sequence against the same API, so it is written once here rather than once per
    /// extension.
    private static final class ExtensionSigning {
        /// The target name Codename One generates, and the last component of the extension's
        /// bundle id.
        final String extensionName;
        /// Human-readable, for messages and for the generated profile names.
        final String label;
        /// The extension's own App ID.
        final String bundleIdentifier;
        /// Writes the downloaded profiles into the project settings.
        final SigningInstaller installer;
        /// Which App Group this extension shares with the app.
        final AppGroupResolver appGroup;

        /// "IOS", or "MAC_OS" for the Safari extension of a native Mac app.
        final String platform;
        /// For a Mac extension, the one profile type to issue (store or Developer ID); null on
        /// iOS, where a distribution and a development profile are issued together.
        final String macProfileType;

        ExtensionSigning(String extensionName, String label, String bundleIdentifier,
                AppGroupResolver appGroup, SigningInstaller installer) {
            this(extensionName, label, bundleIdentifier, appGroup, installer, "IOS", null);
        }

        ExtensionSigning(String extensionName, String label, String bundleIdentifier,
                AppGroupResolver appGroup, SigningInstaller installer, String platform,
                String macProfileType) {
            this.platform = platform;
            this.macProfileType = macProfileType;
            this.extensionName = extensionName;
            this.label = label;
            this.bundleIdentifier = bundleIdentifier;
            this.appGroup = appGroup;
            this.installer = installer;
        }
    }

    private interface AppGroupResolver {
        String resolve(ProjectDefaults defaults);
    }

    private interface SigningInstaller {
        void install(ProjectDefaults defaults, String releasePath, String debugPath)
                throws Exception;
    }

    private void autoSetupWidgetExtension(String bundleIdentifier, String appName, Runnable next) {
        if (binding == null || ProjectIO.readSurfacesManifest(binding.projectDir()) == null) {
            next.run();
            return;
        }
        ProjectDefaults defaults = projectDefaults();
        String extIdentifier = WizardDecisions.widgetExtensionBundleId(defaults.packageName);
        if (extIdentifier == null) {
            next.run();
            return;
        }
        autoSetupExtension(new ExtensionSigning("CN1Widgets", "widget extension", extIdentifier,
                this::resolveAppGroupIdentifier,
                (d, release, debug) -> SigningAssetInstaller.applyWidgetExtensionSigning(
                        binding.settings(), resolveAppGroupIdentifier(d), release, debug)),
                bundleIdentifier, appName, next);
    }

    private void autoSetupDocumentProviderExtension(String bundleIdentifier, String appName,
            Runnable next) {
        // Detected from the build hints rather than from a manifest: the document provider needs
        // no build-time declaration of what it will publish, so the hints are the only signal
        // that this project wants the extension at all.
        if (!documentProviderRequested()) {
            next.run();
            return;
        }
        ProjectDefaults defaults = projectDefaults();
        String extIdentifier = resolveDocumentProviderBundleId(defaults);
        if (extIdentifier == null) {
            next.run();
            return;
        }
        autoSetupExtension(new ExtensionSigning("CN1Documents", "document provider extension",
                extIdentifier,
                this::resolveDocumentProviderAppGroup,
                (d, release, debug) -> SigningAssetInstaller.applyDocumentProviderSigning(
                        binding.settings(), resolveDocumentProviderAppGroup(d), release, debug)),
                bundleIdentifier, appName, next);
    }

    /// Whether the project has a browser extension its native Apple builds embed in Safari.
    private boolean safariExtensionRequested() {
        if (binding == null) {
            return false;
        }
        String main = readSetting(binding.settings(), "codename1.mainName");
        return ProjectIO.hasSafariExtension(binding.projectDir(),
                main == null ? null : main.trim() + ".java",
                readSetting(binding.settings(), "codename1.arg.javascript.extension"));
    }

    /// The Safari web extension's iOS App ID and profiles. Its identifier and target name are
    /// the ones IPhoneBuilder generates: the package name plus `.SafariExtension`, and the
    /// main class name plus `SafariExtension`. It shares no App Group with the app.
    private void autoSetupSafariExtension(String bundleIdentifier, String appName, Runnable next) {
        if (!safariExtensionRequested()) {
            next.run();
            return;
        }
        ProjectDefaults defaults = projectDefaults();
        String main = readSetting(binding.settings(), "codename1.mainName");
        if (defaults.packageName == null || main == null || main.trim().isEmpty()) {
            next.run();
            return;
        }
        final String target = main.trim() + SAFARI_EXTENSION_SUFFIX;
        autoSetupExtension(new ExtensionSigning(target, "Safari extension",
                defaults.packageName + ".SafariExtension", null,
                (d, release, debug) -> SigningAssetInstaller.applySafariExtensionSigning(
                        binding.settings(), target, release, debug)),
                bundleIdentifier, appName, next);
    }

    private static final String SAFARI_EXTENSION_SUFFIX = "SafariExtension";

    private void autoSetupExtension(ExtensionSigning ext, String bundleIdentifier, String appName,
            Runnable next) {
        ProjectDefaults defaults = projectDefaults();
        if (ext.appGroup == null) {
            // An extension with no App Group (the Safari one): straight to its App ID and
            // profiles. Going through the group resolver would answer null and skip it silently.
            showPageMessage("Setting up " + ext.label + " signing...", false);
            ensureExtensionBundle(ext, appName, defaults, new ArrayList<String>(), next);
            return;
        }
        // The group that gets created and enabled must be the one the installer will write, or
        // the project ends up pointed at a container nothing provisioned.
        final String groupId = ext.appGroup.resolve(defaults);
        if (groupId == null) {
            next.run();
            return;
        }
        showPageMessage("Setting up " + ext.label + " signing...", false);
        findOrCreateAppGroup(groupId, appName + " Shared", group -> refreshForAutoSetup(() ->
                autoSetupExtensionAfterGroup(ext, bundleIdentifier, appName, defaults, group, next)));
    }

    private void autoSetupExtensionAfterGroup(ExtensionSigning ext, String bundleIdentifier,
            String appName, ProjectDefaults defaults, SigningState.AppGroup group, Runnable next) {
        // The main App ID is deliberately left alone here. enableAppGroupCapability REPLACES the
        // association rather than adding to it, so a per-extension call carrying only its own
        // group would wipe whatever the other extensions need: with widgets and documents on
        // different groups, widget setup would leave only the widget group and document setup
        // only the document group, and profiles issued from that App ID afterwards would be
        // missing one of them. autoSetupMainAppGroups already associated the union, once.
        List<String> groupIds = new ArrayList<String>();
        groupIds.add(group.id());
        ensureExtensionBundle(ext, appName, defaults, groupIds, next);
    }

    private void ensureExtensionBundle(ExtensionSigning ext, String appName,
            ProjectDefaults defaults, List<String> groupIds, Runnable next) {
        SigningState.BundleId existing = findBundleByIdentifier(ext.bundleIdentifier, ext.platform);
        if (existing != null) {
            enableExtensionGroupAndProfile(ext, appName, defaults, groupIds, next);
            return;
        }
        showPageMessage("Creating " + ext.label + " bundle ID " + ext.bundleIdentifier + "...", false);
        // Without push: a widget or document provider extension is not what a push
        // notification is delivered to, so the capability would be on the App ID of a
        // target that can never use it (issue #5657).
        service.createBundleId(ext.bundleIdentifier, appName + " " + ext.extensionName, ext.platform, false, r -> {
            if (!r.ok) {
                showPageMessage(r.message, true);
                return;
            }
            refreshForAutoSetup(() ->
                    enableExtensionGroupAndProfile(ext, appName, defaults, groupIds, next));
        });
    }

    private void enableExtensionGroupAndProfile(ExtensionSigning ext, String appName,
            ProjectDefaults defaults, List<String> groupIds, Runnable next) {
        SigningState.BundleId bundle = findBundleByIdentifier(ext.bundleIdentifier, ext.platform);
        if (bundle == null) {
            showPageMessage(capitalize(ext.label) + " bundle ID could not be found after refresh.",
                    true);
            return;
        }
        if (groupIds.isEmpty()) {
            createExtensionProfile(ext, appName, defaults, next);
            return;
        }
        service.enableAppGroupCapability(bundle.id(), groupIds, r -> {
            if (!r.ok) {
                showPageMessage(r.message, true);
                return;
            }
            createExtensionProfile(ext, appName, defaults, next);
        });
    }

    private void createExtensionProfile(ExtensionSigning ext, String appName,
            ProjectDefaults defaults, Runnable next) {
        // The extension needs a distribution profile for release builds and a development
        // profile for debug device builds, mirroring codename1.ios.release.provision /
        // codename1.ios.debug.provision on the app itself. The App Store profile is
        // required; the development profile is skipped gracefully when no development
        // certificate or registered device is available.
        if (ext.macProfileType != null) {
            ensureExtensionProfile(ext, appName, ext.macProfileType, path ->
                    installExtensionSigning(ext, defaults, path, null, next));
            return;
        }
        ensureExtensionProfile(ext, appName, PROFILE_APP_STORE, releasePath ->
                ensureExtensionProfile(ext, appName, PROFILE_DEVELOPMENT, debugPath ->
                        installExtensionSigning(ext, defaults, releasePath, debugPath, next)));
    }

    private void ensureExtensionProfile(ExtensionSigning ext, String appName, String profileType,
            com.codename1.util.OnComplete<String> onPath) {
        SigningState.Profile existing = findProfile(ext.bundleIdentifier, profileType);
        if (existing != null && !isUsableProfile(existing) && existing.id() != null
                && reissuedProfiles.add(existing.id())) {
            // The same snapshot problem as the app's own profiles: the extension's App ID was
            // given the App Group a moment ago in enableExtensionGroupAndProfile, and Apple marks
            // the profiles that predate a capability change INVALID. One of those cannot sign the
            // generated extension -- it carries no application-groups entitlement while the
            // extension declares one -- and the failure names the extension's bundle ID rather
            // than the cause. A profile that is still ACTIVE already covers the current
            // capabilities and is left where it is.
            showPageMessage("Reissuing the " + ext.label + " "
                    + profileTypeLabel(profileType) + " profile, which the App Group change "
                    + "invalidated...", false);
            service.deleteProfile(existing.id(), r -> {
                if (!r.ok) {
                    showPageMessage(r.message, true);
                    return;
                }
                refreshForAutoSetup(() ->
                        ensureExtensionProfile(ext, appName, profileType, onPath));
            });
            return;
        }
        if (existing != null) {
            downloadExtensionProfile(ext, existing, profileType, onPath);
            return;
        }
        SigningState.BundleId bundle = findBundleByIdentifier(ext.bundleIdentifier, ext.platform);
        List<SigningState.Certificate> compatible = WizardDecisions.compatibleCertificates(state, profileType);
        boolean development = PROFILE_DEVELOPMENT.equals(profileType);
        if (bundle == null || compatible.isEmpty()) {
            if (development) {
                onPath.completed(null);
                return;
            }
            showPageMessage("No distribution certificate was available for the " + ext.label
                    + " profile.", true);
            return;
        }
        List<String> certs = new ArrayList<String>();
        certs.add(compatible.get(0).appleCertId());
        List<String> devices = deviceIdsFor(profileType);
        if (!WizardDecisions.canCreateProfile(profileType, bundle.id(), certs, devices, appName)) {
            showPageMessage("Skipped the " + ext.label + " development profile: register a device "
                    + "to create development signing assets.", true);
            onPath.completed(null);
            return;
        }
        String profileName = appName + " " + ext.extensionName + " "
                + (development ? "Development" : ext.macProfileType != null
                        ? profileTypeLabel(profileType) : "App Store");
        showPageMessage("Creating " + ext.label + " provisioning profile " + profileName + "...", false);
        service.createProfile(profileName, profileType, bundle.id(), certs, devices, r -> {
            if (!r.ok) {
                showPageMessage(r.message, true);
                // A failed development profile shouldn't drop the App Store profile that
                // was already downloaded -- continue and install what we have.
                if (development) {
                    onPath.completed(null);
                }
                return;
            }
            refreshForAutoSetup(() -> {
                SigningState.Profile created = findProfile(ext.bundleIdentifier, profileType);
                if (created == null) {
                    showPageMessage(capitalize(ext.label) + " profile was created but could not be "
                            + "found after refresh.", true);
                    if (development) {
                        onPath.completed(null);
                    }
                    return;
                }
                downloadExtensionProfile(ext, created, profileType, onPath);
            });
        });
    }

    private void downloadExtensionProfile(ExtensionSigning ext, SigningState.Profile profile,
            String profileType, com.codename1.util.OnComplete<String> onPath) {
        String fileName = PROFILE_DEVELOPMENT.equals(profileType)
                ? ext.extensionName + "_Development.mobileprovision"
                : ext.macProfileType != null
                        // One file per Mac channel, so installing Developer ID does not
                        // overwrite the App Store profile the project also points at.
                        ? ext.extensionName + "_" + ext.macProfileType + ".provisionprofile"
                        : ext.extensionName + ".mobileprovision";
        service.downloadProfile(profile.id(), fileName, r -> {
            if (!r.ok) {
                showPageMessage(r.message, true);
                if (PROFILE_DEVELOPMENT.equals(profileType)) {
                    onPath.completed(null);
                }
                return;
            }
            onPath.completed(r.value);
        });
    }

    private void installExtensionSigning(ExtensionSigning ext, ProjectDefaults defaults,
            String releasePath, String debugPath, Runnable next) {
        try {
            ext.installer.install(defaults, releasePath, debugPath);
            clearPageMessage();
            ToastBar.showMessage(capitalize(ext.label) + " signing installed",
                    FontImage.MATERIAL_CHECK);
            if (next != null) {
                next.run();
            }
        } catch (Exception ex) {
            Log.e(ex);
            showPageMessage("Failed to update " + ext.label + " settings: " + friendlyMessage(ex),
                    true);
        }
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private void generateAndroidKeystore(String alias, String password, String dname) {
        if (!canInstallIntoProject()) {
            return;
        }
        String keystore = defaultAndroidKeystorePath();
        showPageMessage("Generating Android keystore " + keystore + "...", false);
        new Thread(() -> {
            try {
                generateAndroidKeystoreWithJavaSE(keystore, alias, password, dname);
                SigningAssetInstaller.applyAndroidKeystore(binding.settings(), keystore, alias, password);
                CN.callSerially(() -> {
                    clearPageMessage();
                    ToastBar.showMessage("Android keystore installed", FontImage.MATERIAL_CHECK);
                    buildShell();
                });
            } catch (Exception ex) {
                Log.e(ex);
                CN.callSerially(() -> showPageMessage("Failed to generate Android keystore: "
                        + friendlyMessage(ex), true));
            }
        }).start();
    }

    private String defaultAndroidKeystorePath() {
        if (androidKeystoreProvider != null) {
            return androidKeystoreProvider.defaultKeystore(binding.projectDir());
        }
        return binding.projectDir() + "/androidCerts/KeyChain.ks";
    }

    private void generateAndroidKeystoreWithJavaSE(String keystore, String alias, String password, String dname)
            throws Exception {
        if (androidKeystoreProvider == null) {
            throw new IllegalStateException("Android keystore generation is available only in the JavaSE wizard.");
        }
        androidKeystoreProvider.generate(keystore, alias, password, dname);
    }

    private void autoSetupCertificate(String bundleIdentifier, String appName, String profileType, Runnable next) {
        List<SigningState.Certificate> compatible = WizardDecisions.compatibleCertificates(state, profileType);
        if (compatible.isEmpty()) {
            String type = WizardDecisions.requiredCertificateType(profileType);
            showPageMessage("Generating " + typeLabel(type).toLowerCase() + " certificate...", false);
            service.createCertificate(type, appName + " " + typeLabel(type), r -> {
                if (!r.ok) {
                    Runnable rest = afterRefusedCertificate;
                    afterRefusedCertificate = null;
                    // Only Apple's own refusal. After an outage or a rejected key the run has to
                    // stop and say so, not end as completed.
                    if (rest != null && PROFILE_MAC_DIRECT.equals(profileType)
                            && r.errorKind() == SigningError.Kind.APPLE_REJECTED) {
                        warnDuringAutoSetup(r.message);
                        rest.run();
                        return;
                    }
                    showPageMessage(r.message, true);
                    return;
                }
                refreshForAutoSetup(() -> autoSetupProfile(bundleIdentifier, appName, profileType, next));
            });
        } else {
            autoSetupProfile(bundleIdentifier, appName, profileType, next);
        }
    }

    private void autoSetupProfile(String bundleIdentifier, String appName, String profileType, Runnable next) {
        SigningState.BundleId bundle = findBundleByIdentifier(bundleIdentifier, platformForProfile(profileType));
        if (bundle == null) {
            showPageMessage("Bundle ID was created but could not be found after refresh.", true);
            return;
        }
        List<SigningState.Certificate> compatible = WizardDecisions.compatibleCertificates(state, profileType);
        if (compatible.isEmpty()) {
            showPageMessage("No compatible certificate was available after generation.", true);
            return;
        }
        List<String> certs = new ArrayList<String>();
        certs.add(compatible.get(0).appleCertId());
        List<String> devices = deviceIdsFor(profileType);
        if (!WizardDecisions.canCreateProfile(profileType, bundle.id(), certs, devices, appName)) {
            warnDuringAutoSetup("Skipped " + profileTypeLabel(profileType)
                    + ": register a device to create development signing assets.");
            next.run();
            return;
        }
        SigningState.Profile existing = findProfile(bundleIdentifier, profileType);
        if (existing != null && !isUsableProfile(existing) && existing.id() != null
                && reissuedProfiles.add(existing.id())) {
            // A provisioning profile is a snapshot of the capabilities the App ID had when it
            // was issued, and Apple marks the ones a capability change left behind INVALID.
            // Installing such a profile gives the build no application-groups entitlement while
            // the builder puts that group in the app, and the next device build cannot sign.
            // Deleting it here is safe: the branch below recreates it from the same certificate
            // and devices. A profile that is still ACTIVE is not touched -- it covers the App
            // ID's current capabilities, and it may well be a colleague's.
            //
            // Keyed by profile ID, not by profile type. An account can hold several development
            // or App Store profiles for one bundle ID, and findProfile answers with one of them:
            // stopping after the first delete would let the next re-entry find another equally
            // stale profile and install it. Each re-entry now retires one more, and the set still
            // ends the recursion -- a delete the service reports but does not perform returns the
            // same ID, which is already in the set, so the flow falls through and installs it
            // rather than deleting forever.
            showPageMessage("Reissuing " + profileTypeLabel(profileType)
                    + ", which the App Group change invalidated...", false);
            service.deleteProfile(existing.id(), r -> {
                if (!r.ok) {
                    showPageMessage(r.message, true);
                    return;
                }
                // Re-enter: the profile is gone now, so the creation path below runs. Guarded by
                // reissuedProfiles so a delete the service reports but does not perform cannot
                // turn this into a loop.
                refreshForAutoSetup(() ->
                        autoSetupProfile(bundleIdentifier, appName, profileType, next));
            });
            return;
        }
        if (existing != null) {
            installPair(compatible.get(0), existing, profileTypeLabel(profileType) + " signing assets installed",
                    next);
            return;
        }
        String profileName = appName + " " + profileTypeLabel(profileType);
        showPageMessage("Creating provisioning profile " + profileName + "...", false);
        service.createProfile(profileName, profileType, bundle.id(), certs, devices, r -> {
            if (!r.ok) {
                showPageMessage(r.message, true);
                return;
            }
            refreshForAutoSetup(() -> {
                SigningState.Profile created = findProfile(bundleIdentifier, profileType);
                if (created == null) {
                    showPageMessage("Profile was created but could not be found after refresh.", true);
                    return;
                }
                List<SigningState.Certificate> refreshedCerts = WizardDecisions.compatibleCertificates(state, profileType);
                SigningState.Certificate cert = refreshedCerts.isEmpty() ? compatible.get(0) : refreshedCerts.get(0);
                installPair(cert, created, profileTypeLabel(profileType) + " signing assets installed", next);
            });
        });
    }

    private void refreshForAutoSetup(Runnable next) {
        service.refresh(r -> {
            if (!r.ok) {
                showPageMessage(r.message, true);
                return;
            }
            state = r.value == null ? SigningState.empty() : r.value;
            buildShell();
            next.run();
        });
    }

    /// The App ID a picker's selection refers to, by Apple's resource id.
    private SigningState.BundleId findBundleById(String appleId) {
        for (SigningState.BundleId b : state.bundleIds) {
            if (appleId != null && appleId.equals(b.id())) {
                return b;
            }
        }
        return null;
    }

    private SigningState.BundleId findBundleByIdentifier(String identifier) {
        return findBundleByIdentifier(identifier, null);
    }

    private SigningState.BundleId findBundleByIdentifier(String identifier, String platform) {
        for (SigningState.BundleId b : state.bundleIds) {
            if (identifier != null && identifier.equals(b.identifier())
                    && WizardDecisions.bundlePlatformSatisfies(platform, b.platform())) {
                return b;
            }
        }
        return null;
    }

    private String platformForProfile(String profileType) {
        return isMacProfile(profileType) ? "MAC_OS" : "IOS";
    }

    private SigningState.Profile findProfile(String bundleIdentifier, String profileType) {
        for (SigningState.Profile p : state.profiles) {
            if (profileType != null && profileType.equals(p.profileType())
                    && bundleIdentifier != null && bundleIdentifier.equals(p.bundleId())) {
                return p;
            }
        }
        return null;
    }

    private List<String> deviceIdsFor(String profileType) {
        List<String> out = new ArrayList<String>();
        if (!WizardDecisions.profileRequiresDevices(profileType)) {
            return out;
        }
        for (SigningState.Device d : WizardDecisions.usableDevices(state, profileType)) {
            out.add(d.id());
        }
        return out;
    }

    /// The project's own bundle identifier, or null when it has none. The wizard refuses
    /// to start in that state, so every later caller is reading a real identifier -- see
    /// runApp and `#showLaunchFailure()`.
    private String projectBundleIdentifier() {
        String settings = binding == null ? null : binding.settings();
        String id = firstNonEmpty(readSetting(settings, "codename1.packageName"),
                stripTeamPrefix(readSetting(settings, "codename1.ios.appid")));
        return id == null || id.trim().isEmpty() ? null : id.trim();
    }

    /// The one screen the wizard shows when it was not given a project to work on.
    private void showLaunchFailure() {
        form = new Form("Codename One Certificate Wizard", new BorderLayout());
        SpanLabel message = new SpanLabel("This tool works on one project's signing identities, "
                + "and it was not given one. Open it from the Signing page of Codename One Settings, "
                + "or run mvn cn1:certificatewizard (./gradlew certificateWizard) in the project you "
                + "want to sign, and make sure that project's codename1.packageName is set.");
        message.setName("page.launchError");
        message.getTextComponent().setTextSelectionEnabled(true);
        form.add(BorderLayout.CENTER, message);
        form.show();
    }

    private ProjectDefaults projectDefaults() {
        String settings = binding == null ? null : binding.settings();
        String packageName = readSetting(settings, "codename1.packageName");
        String appName = firstNonEmpty(readSetting(settings, "codename1.displayName"),
                readSetting(settings, "codename1.mainName"), "Codename One App");
        // No placeholder: the wizard does not start without a real identifier, so there is
        // nothing here to stand in for one.
        String bundleId = projectBundleIdentifier();
        return new ProjectDefaults(appName, bundleId, firstNonEmpty(packageName, bundleId));
    }

    private String readSetting(String settingsPath, String key) {
        if (settingsPath == null || settingsPath.length() == 0 || key == null) {
            return null;
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        InputStream in = null;
        try {
            String url = ProjectIO.fsUrl(settingsPath);
            if (!fs.exists(url)) {
                return null;
            }
            in = fs.openInputStream(url);
            String text = Util.readToString(in, "UTF-8");
            String[] lines = text.replace("\r\n", "\n").split("\n");
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.length() == 0 || trimmed.startsWith("#")) {
                    continue;
                }
                // '=' or ':', whichever comes first, as a properties file allows. Reading
                // '=' alone missed "macos.bundleId: x", and the install then wrote the
                // package name over it.
                int eq = trimmed.indexOf('=');
                int colon = trimmed.indexOf(':');
                if (colon > 0 && (eq < 0 || colon < eq)) {
                    eq = colon;
                }
                if (eq <= 0) {
                    continue;
                }
                if (key.equals(trimmed.substring(0, eq).trim())) {
                    return trimmed.substring(eq + 1).trim();
                }
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            Util.cleanup(in);
        }
        return null;
    }

    private String stripTeamPrefix(String iosAppId) {
        if (iosAppId == null || iosAppId.length() == 0) {
            return null;
        }
        int dot = iosAppId.indexOf('.');
        if (dot > 0 && iosAppId.substring(0, dot).length() <= 12) {
            return iosAppId.substring(dot + 1);
        }
        return iosAppId;
    }

    private void reload() {
        final boolean wasAssumedCredentialConfigured = assumedCredentialConfigured;
        service.refresh(r -> {
            if (r.ok) {
                SigningState refreshed = r.value == null ? SigningState.empty() : r.value;
                if (shouldPreserveCachedCredentialState(token, wasAssumedCredentialConfigured, refreshed)) {
                    clearPageMessage();
                    buildShell();
                    showPageMessage("No Codename One login token was provided, so the wizard is showing the cached App Store Connect API key status.", true);
                    return;
                }
                state = preserveCachedCredentialDetails(state, refreshed);
                assumedCredentialConfigured = false;
                storeCredentialState();
                clearPageMessage();
                buildShell();
                if (wasAssumedCredentialConfigured && !state.credential.configured()) {
                    showPageMessage("The stored App Store Connect API key is no longer configured on the server. Store a new key to continue.", true);
                }
            } else {
                showPageError(r, this::reload);
            }
        });
    }

    static boolean shouldPreserveCachedCredentialState(String token, boolean wasAssumedCredentialConfigured,
                                                       SigningState refreshed) {
        return (token == null || token.trim().isEmpty())
                && wasAssumedCredentialConfigured
                && (refreshed == null || !refreshed.credential.configured());
    }

    static SigningState preserveCachedCredentialDetails(SigningState current, SigningState refreshed) {
        if (refreshed == null || !refreshed.credential.configured() || current == null || current.credential == null) {
            return refreshed == null ? SigningState.empty() : refreshed;
        }
        String keyId = firstNonEmpty(refreshed.credential.keyId(), current.credential.keyId(), "");
        String issuerId = firstNonEmpty(refreshed.credential.issuerId(), current.credential.issuerId(), "");
        if (keyId.equals(firstNonEmpty(refreshed.credential.keyId(), "")) &&
                issuerId.equals(firstNonEmpty(refreshed.credential.issuerId(), ""))) {
            return refreshed;
        }
        SigningState.Credential credential = new SigningState.Credential(true, keyId, issuerId);
        return new SigningState(credential, refreshed.certificates, refreshed.bundleIds, refreshed.devices,
                refreshed.profiles, refreshed.apnsKeys, refreshed.appGroups);
    }

    private void storeCredentialState() {
        // Every path that stores, deletes or clears the key ends here -- and so does every
        // refresh, with the key it already had, which must not forget the answer.
        String keyId = state.credential.keyId() == null ? "" : state.credential.keyId();
        String issuerId = state.credential.issuerId() == null ? "" : state.credential.issuerId();
        if (state.credential.configured() != Preferences.get(PREF_CREDENTIAL_CONFIGURED, false)
                || !keyId.equals(Preferences.get(PREF_CREDENTIAL_KEY_ID, ""))
                || !issuerId.equals(Preferences.get(PREF_CREDENTIAL_ISSUER_ID, ""))) {
            appRecordAccount++;
            appRecordExists = null;
            appRecordPending = false;
            appRecordAnswered = false;
        }
        Preferences.set(PREF_CREDENTIAL_CONFIGURED, state.credential.configured());
        Preferences.set(PREF_CREDENTIAL_KEY_ID, state.credential.keyId() == null ? "" : state.credential.keyId());
        Preferences.set(PREF_CREDENTIAL_ISSUER_ID, state.credential.issuerId() == null ? "" : state.credential.issuerId());
    }

    /**
     * "Sync with Apple" -- the call that surfaced the old blanket 502. Retrying
     * a reconcile is always safe, so a genuinely transient failure gets a
     * button; a rejected API key gets pointed at the key page instead.
     */
    private void syncWithApple() {
        service.reconcile(r -> afterMutation(r, "Synced with Apple", this::syncWithApple));
    }

    private void afterMutation(SigningService.Result<Void> r, String okMessage) {
        afterMutation(r, okMessage, null);
    }

    private void afterMutation(SigningService.Result<Void> r, String okMessage, Runnable retry) {
        if (!r.ok) {
            showPageError(r, retry);
            return;
        }
        clearPageMessage();
        ToastBar.showMessage(okMessage, FontImage.MATERIAL_CHECK);
        reload();
    }

    private void afterDownload(SigningService.Result<String> r) {
        if (r.ok) {
            clearPageMessage();
            ToastBar.showMessage("Saved " + r.value, FontImage.MATERIAL_FILE_DOWNLOAD);
        } else {
            showPageError(r, null);
        }
    }

    private void afterCertificateDownload(SigningService.Result<String> r, SigningState.Certificate c, String password) {
        afterDownload(r);
        if (!r.ok) {
            return;
        }
        latestCertificatePath = r.value;
        latestCertificatePassword = password == null ? "" : password;
        // isDevelopmentCertificate, not an equality test against IOS_DEVELOPMENT. Apple's generic
        // "Apple Development" type (DEVELOPMENT) supersedes the platform-specific one and every
        // other decision in this class already reads it that way; only here did it fall through to
        // "release", which offered to install a development certificate into
        // codename1.ios.release.certificate and overwrite the unqualified key with it.
        latestAssetsDebug = isDevelopmentCertificate(c.certificateType());
        offerInstall();
    }

    private void afterProfileDownload(SigningService.Result<String> r, SigningState.Profile p) {
        afterDownload(r);
        if (!r.ok) {
            return;
        }
        latestProfilePath = r.value;
        latestAssetsDebug = "IOS_APP_DEVELOPMENT".equals(p.profileType());
        offerInstall();
    }

    private void installCertificate(SigningState.Certificate cert) {
        if (!canInstallIntoProject()) {
            return;
        }
        SigningState.Profile profile = profileForCertificate(cert);
        if (profile == null) {
            showPageMessage("Create a compatible provisioning profile before installing this certificate.", true);
            return;
        }
        installPair(cert, profile, "Installed " + cert.displayName());
    }

    private void installProfile(SigningState.Profile profile) {
        if (!canInstallIntoProject()) {
            return;
        }
        SigningState.Certificate cert = certificateForProfile(profile);
        if (cert == null) {
            showPageMessage("Create a compatible certificate before installing this provisioning profile.", true);
            return;
        }
        installPair(cert, profile, "Installed " + profile.name());
    }

    private boolean canInstallIntoProject() {
        if (binding == null || binding.settings() == null || binding.settings().trim().isEmpty()) {
            showPageMessage("Open the wizard from a Codename One project to install signing assets.", true);
            return false;
        }
        return true;
    }

    private void installPair(SigningState.Certificate cert, SigningState.Profile profile, String okMessage) {
        installPair(cert, profile, okMessage, null);
    }

    private void installPair(SigningState.Certificate cert, SigningState.Profile profile, String okMessage, Runnable next) {
        final boolean mac = isMacCertificate(cert.certificateType()) || isMacProfile(profile.profileType());
        final boolean debug = isDevelopmentCertificate(cert.certificateType()) || isDevelopmentProfile(profile.profileType());
        final String password = generatedP12Password(cert);
        final String p12Name = p12FileName(cert);
        final String profileName = safeFileName(profile.name()) + (mac ? ".provisionprofile" : ".mobileprovision");
        final SigningState.Certificate installer = mac ? WizardDecisions.installerFor(state, cert) : null;
        if (mac && installer == null && WizardDecisions.installerRequired(profile.profileType())
                && installerAttempted.contains(cert.id())) {
            // One was generated and still cannot be paired (Apple has not activated it, or its
            // key is not held). Installing the application identity alone is the state this
            // exists to prevent: a project that looks signed and stops at productbuild.
            showPageMessage("The certificate that signs the Mac App Store package is not ready to use yet. "
                    + "Open Certificates, check that it is active, and install again.", true);
            return;
        }
        if (mac && installer == null && WizardDecisions.installerRequired(profile.profileType())
                && WizardDecisions.installerCertificateType(cert.certificateType()) == null) {
            // The certificate found for this profile is not one a package can be signed
            // beside (an iOS certificate listed first, say). Say which one is needed rather
            // than ask Apple for an installer of no type.
            showPageMessage("A Mac App Store profile is installed with a "
                    + certificateTypeName(WizardDecisions.requiredCertificateType(profile.profileType()))
                    + " certificate. Generate one on the Mac page, then install again.", true);
            return;
        }
        if (mac && installer == null && WizardDecisions.installerRequired(profile.profileType())) {
            // The App Store takes a signed package and the package is signed by a certificate of
            // its own. Without one the assets install, the project looks configured, and the
            // build stops at productbuild -- so the missing half is generated here, once, and
            // the install starts again with it.
            installerAttempted.add(cert.id());
            final String type = WizardDecisions.installerCertificateType(cert.certificateType());
            showPageMessage("Generating the " + certificateTypeName(type)
                    + " certificate that signs the Mac App Store package...", false);
            service.createCertificate(type, projectDefaults().appName + " " + certificateTypeName(type), r -> {
                if (!r.ok) {
                    // Nothing was created, so the next install may try again.
                    installerAttempted.remove(cert.id());
                    showPageMessage("The Mac App Store package is signed by a " + certificateTypeName(type)
                            + " certificate, and it could not be generated: " + r.message, true);
                    return;
                }
                refreshForAutoSetup(() -> installPair(cert, profile, okMessage, next));
            });
            return;
        }
        service.downloadP12(cert.id(), installer == null ? null : installer.id(), password, p12Name, p12 -> {
            if (!p12.ok) {
                showPageMessage(p12.message, true);
                return;
            }
            service.downloadProfile(profile.id(), profileName, prof -> {
                if (!prof.ok) {
                    showPageMessage(prof.message, true);
                    return;
                }
                // A run that goes on after a failed write would replace the failure on screen
                // with its own "setup completed".
                boolean written = mac
                        ? installMacSigningAssets(profile, cert, installer, p12.value, password, prof.value, okMessage)
                        : installSigningAssets(debug, p12.value, password, prof.value, okMessage);
                if (written && next != null) {
                    next.run();
                }
            });
        });
    }

    private void offerInstall() {
        if (binding == null || binding.settings() == null || binding.settings().trim().isEmpty()
                || latestCertificatePath.length() == 0 || latestProfilePath.length() == 0) {
            return;
        }
        InteractionDialog d = modal("Install signing assets");
        label(d, "Apply the downloaded certificate and profile to this project.", "CWCardMeta");
        Button recommended = primary(latestAssetsDebug ? "Install debug" : "Install release", "modal.install.recommended");
        Button alternate = outline(latestAssetsDebug ? "Install release" : "Install debug", "modal.install.alternate");
        Button later = outline("Later", "modal.install.later");
        recommended.addActionListener(e -> {
            d.dispose();
            installSigningAssets(latestAssetsDebug);
        });
        alternate.addActionListener(e -> {
            d.dispose();
            installSigningAssets(!latestAssetsDebug);
        });
        later.addActionListener(e -> d.dispose());
        addDialogActions(d, later, alternate, recommended);
        showModal(d);
    }

    private void installSigningAssets(boolean debug) {
        installSigningAssets(debug, latestCertificatePath, latestCertificatePassword, latestProfilePath,
                "Project signing settings updated");
    }

    private boolean installSigningAssets(boolean debug, String certificatePath, String password,
                                         String profilePath, String okMessage) {
        try {
            if (debug) {
                SigningAssetInstaller.applyDebugCertificate(binding.settings(), certificatePath,
                        password, profilePath);
            } else {
                SigningAssetInstaller.applyReleaseCertificate(binding.settings(), certificatePath,
                        password, profilePath);
            }
            clearProgressMessage();
            ToastBar.showMessage(okMessage, FontImage.MATERIAL_CHECK);
            return true;
        } catch (Exception ex) {
            Log.e(ex);
            showPageMessage("Failed to update project settings: " + friendlyMessage(ex), true);
            return false;
        }
    }

    private boolean installMacSigningAssets(SigningState.Profile profile, SigningState.Certificate cert,
                                            SigningState.Certificate installer, String certificatePath,
                                            String password, String profilePath, String okMessage) {
        String profileType = profile.profileType();
        // A development profile signs a build for this developer's own Macs; it belongs to
        // neither distribution channel, so the channel hints are left as they are.
        String distribution = isDevelopmentProfile(profileType) ? null
                : "MAC_APP_DIRECT".equals(profileType) || "MAC_CATALYST_APP_DIRECT".equals(profileType)
                        ? "developerID" : "appStore";
        try {
            if (profileType != null && profileType.startsWith("MAC_CATALYST_APP_")) {
                // A Catalyst slice is built by the iOS build and reads the macNative.* hints
                // only; the macos.* names below belong to the native Mac target.
                SigningAssetInstaller.applyMacCatalystCertificate(binding.settings(), certificatePath, password,
                        profilePath, distribution, identityOf(cert));
            } else {
                SigningAssetInstaller.applyMacCertificate(binding.settings(), certificatePath, password, profilePath,
                        distribution, macBundleIdFor(profile),
                        identityOf(cert), installer == null ? null : identityOf(installer));
            }
            clearProgressMessage();
            if (distribution == null) {
                // Not a toast: this has to stay readable. The channel settings still describe
                // whichever distribution certificate was installed before.
                showPageMessage(okMessage + ". This is a development profile, so the project's Mac "
                        + "distribution settings were left as they are; install an App Store or "
                        + "Developer ID profile before building for either.", false);
                return true;
            }
            ToastBar.showMessage(okMessage, FontImage.MATERIAL_CHECK);
            return true;
        } catch (Exception ex) {
            Log.e(ex);
            showPageMessage("Failed to update Mac signing settings: " + friendlyMessage(ex), true);
            return false;
        }
    }

    /// The name the build asks the keychain for. The certificate's own common name when the
    /// service reports it -- it carries the team, so it cannot match another team's identity
    /// of the same kind -- and otherwise the name Apple gives every certificate of that type,
    /// which the builder matches as a substring.
    private static String identityOf(SigningState.Certificate certificate) {
        String name = certificate.commonName();
        // The settings file is read as ISO-8859-1 by the build tools, so a team name with an
        // accent in it would reach codesign garbled and match nothing. The type's own name is
        // plain ASCII and still matches.
        return name != null && name.trim().length() > 0 && isAscii(name) ? name.trim()
                : WizardDecisions.signingIdentityName(certificate.certificateType());
    }

    private static boolean isAscii(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x20 || c > 0x7e) {
                return false;
            }
        }
        return true;
    }

    /// The identifier the build must use for the profile to match it. A wildcard profile
    /// covers the project's own identifier, so that is the one written.
    private String macBundleIdFor(SigningState.Profile profile) {
        String id = profile.bundleId();
        if (id == null || id.indexOf('*') >= 0) {
            return macBundleIdentifier();
        }
        return id;
    }

    /// The identifier this project's Mac build uses: the one its settings already state, and
    /// otherwise the project's own. A project that ships its Mac app under a different
    /// identifier keeps it; looking up and generating assets for the package name instead
    /// would sign a different app and then overwrite the setting with it.
    private String macBundleIdentifier() {
        String settings = binding == null ? null : binding.settings();
        String stated = firstNonEmpty(readSetting(settings, "codename1.arg.macos.bundleId"),
                readSetting(settings, "codename1.arg.macNative.bundleId"));
        return stated == null || stated.trim().isEmpty() ? projectBundleIdentifier() : stated.trim();
    }

    private void go(Section s) {
        section = s;
        clearPageMessage();
        buildShell();
    }

    private void pageHead(String title, String sub) {
        label(page, title, "CWPageTitle");
        label(page, sub, "CWSub");
        messageHost = new Container(BoxLayout.y());
        page.add(messageHost);
        renderPageMessage();
    }

    private void showPageMessage(String message, boolean warn) {
        // Some failures are settled on a web page, such as the certificates Apple issues on its
        // website only. The service names the page in the message; this opens it.
        final String url = warn ? WizardDecisions.firstLink(message) : null;
        showPageMessage(message, warn, url == null ? null : "Open page", url == null ? null : () -> CN.execute(url));
    }

    private void showPageMessage(String message, boolean warn, String actionText, Runnable action) {
        pageMessage = message == null || message.trim().isEmpty() ? "The request failed. Try again later." : message;
        pageMessageWarn = warn;
        pageMessageActionText = actionText;
        pageMessageAction = action;
        renderPageMessage();
    }

    /**
     * Reports a failed call with the next step attached. The service now
     * distinguishes "your App Store Connect key needs fixing" from "Apple is
     * down", so the banner can send the developer somewhere useful instead of
     * telling them to try again later regardless.
     */
    private void showPageError(SigningService.Result<?> r, Runnable retry) {
        SigningError.Kind kind = r.errorKind();
        if (kind == SigningError.Kind.CREDENTIAL && section != Section.CREDENTIAL) {
            showPageMessage(r.message, true, "Open ASC API Key", () -> go(Section.CREDENTIAL));
            return;
        }
        if (retry != null && r.error != null && r.error.retryable()) {
            showPageMessage(r.message, true, "Try again", retry);
            return;
        }
        showPageMessage(r.message, true);
    }

    private void clearPageMessage() {
        pageMessage = "";
        pageMessageActionText = null;
        pageMessageAction = null;
        renderPageMessage();
    }

    /// Clears a progress message, and leaves standing a warning the running automatic
    /// setup has recorded.
    ///
    /// The banner reports both what the wizard is doing and what went wrong with it, and
    /// automatic setup runs a dozen steps in a row: a step that succeeded wiped the
    /// warning the step before it had just put up, so the only trace of a skipped step was
    /// a banner that appeared and vanished too fast to read (issue #5652). It survives
    /// until the run reports its outcome, or until the user navigates to another page.
    ///
    /// Only that warning, though, and not every warning-styled message. The install path
    /// this guards is also the Install button on the certificates and profiles pages: a
    /// failure there followed by a successful retry would otherwise leave the obsolete
    /// failure on screen beside the success toast. What the run recorded is exactly what
    /// the run will repeat in its summary; anything else is stale the moment something
    /// succeeds.
    private void clearProgressMessage() {
        if (pageMessageWarn && pageMessage != null && autoSetupWarnings.contains(pageMessage)) {
            return;
        }
        clearPageMessage();
    }

    /// Records a step of automatic setup that did not happen, and shows it.
    ///
    /// The run continues -- these are steps that cannot be done rather than failures of
    /// the whole run -- so the message is also kept, and repeated in the summary the run
    /// ends with. Otherwise the next step's success is the last thing on screen and the
    /// run looks like it did everything.
    private void warnDuringAutoSetup(String message) {
        if (message != null && message.length() > 0 && !autoSetupWarnings.contains(message)) {
            autoSetupWarnings.add(message);
        }
        showPageMessage(message, true);
    }

    /// Reports the outcome of an automatic setup run: what it did, and everything it
    /// could not do, in one banner that stays put.
    private void finishAutoSetup(String okMessage) {
        if (autoSetupWarnings.isEmpty()) {
            showPageMessage(okMessage, false);
            return;
        }
        StringBuilder b = new StringBuilder(okMessage);
        for (String warning : autoSetupWarnings) {
            b.append(' ').append(warning);
        }
        autoSetupWarnings.clear();
        showPageMessage(b.toString(), true);
    }

    private void renderPageMessage() {
        if (messageHost == null) {
            return;
        }
        messageHost.removeAll();
        if (pageMessage != null && pageMessage.length() > 0) {
            String id = pageMessageWarn ? "CWBannerWarn" : "CWBanner";
            // A SpanLabel rather than a Label: these messages are whole
            // sentences telling the developer what to go and fix, and a Label
            // would clip them to the width of the banner.
            SpanLabel l = new SpanLabel(pageMessage);
            l.setUIID(id);
            l.setTextUIID(id);
            l.setName("page.message");
            l.setTextSelectionEnabled(true);
            TextArea text = l.getTextComponent();
            text.setUIID(id);
            text.getAllStyles().setPadding(0, 0, 0, 0);
            text.getAllStyles().setMargin(0, 0, 0, 0);
            text.getAllStyles().setBgTransparency(0);
            text.getAllStyles().setBorder(Border.createEmpty());
            messageHost.add(l);
            if (pageMessageActionText != null && pageMessageAction != null) {
                Button act = outline(pageMessageActionText, "page.message.action");
                final Runnable action = pageMessageAction;
                act.addActionListener(e -> action.run());
                messageHost.add(actionRow(Component.LEFT, act));
            }
        }
        messageHost.revalidate();
    }

    private void banner(String text, boolean warn) {
        Label l = new Label(text);
        l.setUIID(warn ? "CWBannerWarn" : "CWBanner");
        l.setTextSelectionEnabled(true);
        applyScaledFont(l);
        page.add(l);
    }

    private void confirm(String title, String message, String actionText, Runnable action) {
        InteractionDialog d = modal(title);
        label(d, message, "CWCardMeta");
        Button cancel = outline("Cancel", "modal.cancel");
        cancel.addActionListener(e -> d.dispose());
        Button run = danger(actionText, "modal.confirm");
        run.addActionListener(e -> {
            d.dispose();
            action.run();
        });
        addDialogActions(d, cancel, run);
        showModal(d);
    }

    private void certificateDetails(SigningState.Certificate c) {
        InteractionDialog d = detailsDialog("Certificate details");
        detailRow(d, "Name", c.displayName());
        detailRow(d, "Type", typeLabel(c.certificateType()));
        detailRow(d, "Apple ID", c.appleCertId());
        detailRow(d, "Serial", c.serialNumber());
        detailRow(d, "Status", c.status());
        detailRow(d, "Expires", expiry(c.expiresAt()));
        detailRow(d, "Private key", c.privateKeyPresent() ? "Available" : "Missing");
        addCloseAction(d);
        showModal(d);
    }

    private void bundleDetails(SigningState.BundleId b) {
        InteractionDialog d = detailsDialog("Bundle ID details");
        detailRow(d, "Identifier", b.identifier());
        detailRow(d, "Name", b.name());
        detailRow(d, "Apple ID", b.id());
        detailRow(d, "Platform", b.platform());
        detailRow(d, "Push", pushLabel(b));
        addCloseAction(d);
        showModal(d);
    }

    private void deviceDetails(SigningState.Device device) {
        InteractionDialog d = detailsDialog("Device details");
        detailRow(d, "Name", device.name());
        detailRow(d, "UDID", device.udid());
        detailRow(d, "Apple ID", device.id());
        detailRow(d, "Platform", device.platform());
        detailRow(d, "Status", device.status());
        addCloseAction(d);
        showModal(d);
    }

    private void profileDetails(SigningState.Profile p) {
        InteractionDialog d = detailsDialog("Profile details");
        detailRow(d, "Name", p.name());
        detailRow(d, "Type", profileTypeLabel(p.profileType()));
        detailRow(d, "Bundle ID", p.bundleId());
        detailRow(d, "Apple ID", p.id() == null ? "" : String.valueOf(p.id()));
        detailRow(d, "Profile ID", p.appleProfileId());
        detailRow(d, "UUID", p.uuid());
        detailRow(d, "Status", p.status());
        detailRow(d, "Expires", expiry(p.expiresAt()));
        addCloseAction(d);
        showModal(d);
    }

    private void apnsDetails(SigningState.ApnsKey k) {
        InteractionDialog d = detailsDialog("APNs key details");
        detailRow(d, "Name", k.displayName());
        detailRow(d, "Key ID", k.keyId());
        detailRow(d, "Team ID", k.teamId());
        detailRow(d, "Added", expiry(k.createdAt()));
        addCloseAction(d);
        showModal(d);
    }

    private InteractionDialog detailsDialog(String title) {
        return modal(title);
    }

    private void detailRow(Container c, String k, String v) {
        label(c, k, "CWFieldLabel");
        label(c, v == null || v.length() == 0 ? "-" : v, "CWCellMain");
    }

    private void addCloseAction(InteractionDialog d) {
        Button close = primary("Close", "modal.close");
        close.addActionListener(e -> d.dispose());
        addDialogActions(d, close);
    }

    private Container card() {
        Container c = new Container(BoxLayout.y());
        c.setUIID("CWCard");
        return c;
    }

    private InteractionDialog modal(String title) {
        InteractionDialog d = new InteractionDialog(title);
        d.setLayout(BoxLayout.y());
        d.setUIID("CWModal");
        d.getTitleComponent().setUIID("CWModalTitle");
        d.setScrollableY(true);
        d.setDisposeWhenPointerOutOfBounds(true);
        d.setAnimateShow(true);
        d.setRepositionAnimation(false);
        return d;
    }

    private InteractionDialog modalFrame(String title) {
        InteractionDialog d = new InteractionDialog(title);
        d.setLayout(new BorderLayout());
        d.setUIID("CWModal");
        d.getTitleComponent().setUIID("CWModalTitle");
        d.setDisposeWhenPointerOutOfBounds(true);
        d.setAnimateShow(true);
        d.setRepositionAnimation(false);
        return d;
    }

    private void addDialogActions(InteractionDialog d, Button primaryAction) {
        Button cancel = outline("Cancel", "modal.cancel");
        cancel.addActionListener(e -> d.dispose());
        addDialogActions(d, cancel, primaryAction);
    }

    private void addDialogActions(InteractionDialog d, Button first, Button second) {
        Container actions = actionRow(Component.RIGHT, first, second);
        actions.setUIID("CWDialogActions");
        d.add(actions);
    }

    private void addDialogActions(InteractionDialog d, Button first, Button second, Button third) {
        Container actions = actionRow(Component.RIGHT, first, second, third);
        actions.setUIID("CWDialogActions");
        d.add(actions);
    }

    private void addDialogFooter(InteractionDialog d, Button primaryAction) {
        addDialogFooter(d, primaryAction, null);
    }

    /// The footer of a framed dialog. The note sits beside the buttons rather than at the end of
    /// the scrolling body, so an explanation of why the action is disabled cannot itself be
    /// below the fold.
    private void addDialogFooter(InteractionDialog d, Button primaryAction, Component note) {
        Button cancel = outline("Cancel", "modal.cancel");
        cancel.addActionListener(e -> d.dispose());
        Container actions = actionRow(Component.RIGHT, cancel, primaryAction);
        actions.setUIID("CWDialogActions");
        if (note == null) {
            d.add(BorderLayout.SOUTH, actions);
            return;
        }
        Container footer = new Container(new BorderLayout());
        footer.setUIID("CWDialogActions");
        footer.add(BorderLayout.CENTER, note);
        footer.add(BorderLayout.EAST, actions);
        d.add(BorderLayout.SOUTH, footer);
    }

    private void showModal(InteractionDialog d) {
        Display display = Display.getInstance();
        Form current = display.getCurrent();
        int w = current == null || current.getWidth() <= 0 ? display.getDisplayWidth() : current.getWidth();
        int h = current == null || current.getHeight() <= 0 ? display.getDisplayHeight() : current.getHeight();
        int min = display.convertToPixels(4);
        applyFontScale(d);
        // Never narrower than the widest row of buttons. A button grid gives every cell the width
        // of its widest label, and the desktop themes' buttons carry insets of their own, so at a
        // fixed width the certificate-type segments came out as "iOS Distribut". Only the button
        // rows count: a SpanLabel reports its unwrapped width, which would stretch the dialog.
        int rowsW = widestButtonRow(d) + d.getStyle().getHorizontalPadding()
                + d.getContentPane().getStyle().getHorizontalPadding() + display.convertToPixels(2);
        int preferredW = Math.min(w - min * 2, Math.max(Math.max(display.convertToPixels(68), w / 3), rowsW));
        int naturalH = d.getPreferredH();
        int preferredH = Math.min(h - min * 2, Math.max(display.convertToPixels(28),
                naturalH <= 0 ? display.convertToPixels(44) : naturalH + display.convertToPixels(3)));
        d.setPreferredW(preferredW);
        d.setPreferredH(preferredH);
        int left = Math.max(min, (w - preferredW) / 2);
        int right = Math.max(min, w - preferredW - left);
        int top = Math.max(min, (h - preferredH) / 2);
        int bottom = Math.max(min, h - preferredH - top);
        d.show(top, bottom, left, right);
    }

    private static int widestButtonRow(Container c) {
        int widest = 0;
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component child = c.getComponentAt(i);
            if ("CWActionGrid".equals(child.getUIID())) {
                widest = Math.max(widest, child.getPreferredW() + child.getStyle().getHorizontalMargins());
            } else if (child instanceof Container) {
                widest = Math.max(widest, widestButtonRow((Container) child));
            }
        }
        return widest;
    }

    private void showLargeModal(InteractionDialog d) {
        Display display = Display.getInstance();
        Form current = display.getCurrent();
        int w = current == null || current.getWidth() <= 0 ? display.getDisplayWidth() : current.getWidth();
        int h = current == null || current.getHeight() <= 0 ? display.getDisplayHeight() : current.getHeight();
        int min = display.convertToPixels(4);
        applyFontScale(d);
        // As in showModal, plus the scrollbar a large modal keeps beside its content.
        int rowsW = widestButtonRow(d) + d.getStyle().getHorizontalPadding()
                + d.getContentPane().getStyle().getHorizontalPadding() + display.convertToPixels(6);
        int preferredW = Math.min(w - min * 2, Math.max(Math.max(display.convertToPixels(86), w * 2 / 5), rowsW));
        int preferredH = Math.min(h - min * 2, Math.max(display.convertToPixels(64), h * 3 / 4));
        d.setPreferredW(preferredW);
        d.setPreferredH(preferredH);
        int left = Math.max(min, (w - preferredW) / 2);
        int right = Math.max(min, w - preferredW - left);
        int top = Math.max(min, (h - preferredH) / 2);
        int bottom = Math.max(min, h - preferredH - top);
        d.show(top, bottom, left, right);
    }

    private void metric(Container parent, String number, String label, Runnable action) {
        Container box = new Container(BoxLayout.y());
        box.setUIID("CWMetric");
        Label n = new Label(number);
        n.setUIID("CWMetricNumber");
        n.setTextSelectionEnabled(true);
        Label l = new Label(label);
        l.setUIID("CWMetricLabel");
        l.setTextSelectionEnabled(true);
        box.add(n).add(l);
        box.addPointerReleasedListener(e -> action.run());
        parent.add(box);
    }

    private Container actionRow(int align, Button... buttons) {
        Container outer = new Container(new FlowLayout(align));
        outer.setUIID("CWActionRow");
        Container grid = new Container(new GridLayout(1, buttons.length));
        grid.setUIID("CWActionGrid");
        for (Button b : buttons) {
            grid.add(b);
        }
        outer.add(grid);
        return outer;
    }

    private Container filterRow(Section tableSection, Container body) {
        Container outer = new Container(new BorderLayout());
        outer.setUIID("CWFilterRow");
        Container fieldWrap = new Container(new BorderLayout());
        fieldWrap.setUIID("CWFilterWrap");
        TextField filter = new TextField(tableFilter(tableSection));
        filter.setHint("Filter");
        filter.setName("filter." + tableSection.name().toLowerCase());
        filter.getHintLabel().setUIID("CWFieldHint");
        filter.setTextSelectionEnabled(true);
        filter.setUIID("CWFilterField");
        Button clear = new Button("");
        clear.setName("filter.clear." + tableSection.name().toLowerCase());
        clear.setUIID("CWFilterClear");
        clear.setTooltip("Clear filter");
        clear.setMaterialIcon(FontImage.MATERIAL_CLOSE, 2.4f);
        clear.setHidden(tableFilter(tableSection).length() == 0);
        clear.setVisible(tableFilter(tableSection).length() > 0);
        filter.addDataChangedListener((type, index) -> {
            tableFilters[tableSection.ordinal()] = filter.getText() == null ? "" : filter.getText().trim();
            boolean hasText = tableFilter(tableSection).length() > 0;
            clear.setHidden(!hasText);
            clear.setVisible(hasText);
            refreshTableBody(tableSection, body);
            fieldWrap.revalidate();
        });
        clear.addActionListener(e -> {
            tableFilters[tableSection.ordinal()] = "";
            filter.setText("");
            refreshTableBody(tableSection, body);
        });
        fieldWrap.add(BorderLayout.CENTER, filter);
        fieldWrap.add(BorderLayout.EAST, clear);
        outer.add(BorderLayout.CENTER, fieldWrap);
        return outer;
    }

    private Container tableBody(Section tableSection) {
        Container body = new Container(BoxLayout.y());
        body.setName("table." + tableSection.name().toLowerCase());
        body.setUIID("CWTableBody");
        return body;
    }

    private void refreshTableBody(Section tableSection, Container body) {
        populateTableBody(tableSection, body);
        applyFontScale(body);
        body.revalidate();
    }

    private void populateTableBody(Section tableSection, Container body) {
        body.removeAll();
        switch (tableSection) {
            case CERTIFICATES:
                populateCertificateTable(body);
                break;
            case BUNDLES:
                populateBundleTable(body);
                break;
            case DEVICES:
                populateDeviceTable(body);
                break;
            case PROFILES:
                populateProfileTable(body);
                break;
            case APNS:
                populateApnsTable(body);
                break;
            default:
                break;
        }
    }

    private void populateCertificateTable(Container body) {
        tableHeader(body, Section.CERTIFICATES, "Certificate", "Type", "Expires", "Status", "");
        for (SigningState.Certificate c : certificateRows()) {
            Container r = tableRow();
            r.add(detailCell(cell(c.displayName(), c.serialNumber()), () -> certificateDetails(c)));
            r.add(detailCell(plain(typeLabel(c.certificateType())), () -> certificateDetails(c)));
            r.add(detailCell(cell(expiry(c.expiresAt()), ""), () -> certificateDetails(c)));
            r.add(detailCell(pill(statusName(c.status()), statusUIID(c.status())), () -> certificateDetails(c)));
            Button dl = outline("Install", "btn.installCert." + c.id());
            dl.addActionListener(e -> installCertificate(c));
            Button revoke = danger("Revoke", "btn.revokeCert." + c.id());
            revoke.addActionListener(e -> confirm("Revoke certificate", "Revoke " + c.displayName() + "? This cannot be undone.",
                    "Revoke", () -> service.revokeCertificate(c.id(), x -> afterMutation(x, "Certificate revoked"))));
            r.add(tableCell(actionRow(Component.RIGHT, dl, revoke)));
            body.add(r);
        }
    }

    private void populateBundleTable(Container body) {
        tableHeader(body, Section.BUNDLES, "Identifier", "Name", "Platform", "Push", "");
        for (SigningState.BundleId b : bundleRows()) {
            Container r = tableRow();
            r.add(detailCell(cell(b.identifier(), b.id()), () -> bundleDetails(b)));
            r.add(detailCell(cell(b.name(), ""), () -> bundleDetails(b)));
            r.add(detailCell(plain(platformName(b.platform())), () -> bundleDetails(b)));
            r.add(detailCell(pill(pushLabel(b), Boolean.TRUE.equals(b.pushEnabled()) ? "CWPillOk" : "CWPillMuted"),
                    () -> bundleDetails(b)));
            // The one capability the wizard can set on an App ID it did not just create.
            //
            // Automatic setup provisions push from what the project DECLARES, and the
            // builders also turn it on for what they DETECT: IPhoneBuilder infers it for an
            // app referencing com.codename1.call.voip, and the macOS builder scans the
            // application's compiled classes for a push registration call. Neither
            // inference is available here -- the wizard has no bytecode reader, and it is
            // usually run before the project has ever been compiled, so a scan would answer
            // "no push" for exactly the projects it was meant to help and do it silently.
            // Guessing from what an application merely names would be worse still: the
            // macOS scanner deliberately does not count naming PushContent in a callback,
            // because receiving a push needs no entitlement, and a cruder test would put
            // the capability on App IDs nobody asked to change -- which is issue #5657
            // through a different door.
            //
            // So the answer to a build whose entitlement the App ID does not grant is this
            // button rather than a guess: one click, on the page that lists the App IDs,
            // instead of a signing failure with no remedy inside the wizard at all.
            Button enablePush = outline("Enable push", "btn.enablePush." + b.id());
            enablePush.addActionListener(e -> service.enablePushCapability(b.id(), r2 -> {
                if (!r2.ok) {
                    showPageError(r2, null);
                    return;
                }
                // No toast beside the banner: the banner below says the capability is on AND
                // what it did to the profiles, which is the part that matters, and a toast
                // animating while the refresh rebuilds the page is a race -- container
                // mutations are queued for the length of an animation, so the rebuilt page
                // can be read back as if nothing had happened.
                refreshForAutoSetup(() -> afterPushEnabled(b));
            }));
            r.add(tableCell(actionRow(Component.RIGHT, enablePush)));
            body.add(r);
        }
    }

    private void populateDeviceTable(Container body) {
        tableHeader(body, Section.DEVICES, "Device", "UDID", "Platform", "Status", "");
        for (SigningState.Device d : deviceRows()) {
            Container r = tableRow();
            r.add(detailCell(cell(d.name(), d.id()), () -> deviceDetails(d)));
            r.add(detailCell(cell(d.udid(), ""), () -> deviceDetails(d)));
            r.add(detailCell(plain(platformName(d.platform())), () -> deviceDetails(d)));
            r.add(detailCell(pill(statusName(d.status()), "CWPillOk"), () -> deviceDetails(d)));
            r.add(tableCell(blankCell()));
            body.add(r);
        }
    }

    private void populateProfileTable(Container body) {
        tableHeader(body, Section.PROFILES, "Profile", "Type", "Bundle ID", "Expires", "");
        for (SigningState.Profile p : profileRows()) {
            Container r = tableRow();
            r.add(detailCell(cell(p.name(), p.appleProfileId()), () -> profileDetails(p)));
            r.add(detailCell(plain(profileTypeLabel(p.profileType())), () -> profileDetails(p)));
            r.add(detailCell(cell(p.bundleId(), ""), () -> profileDetails(p)));
            r.add(detailCell(cell(expiry(p.expiresAt()), statusName(p.status())), () -> profileDetails(p)));
            Button dl = outline("Install", "btn.installProfile." + p.id());
            dl.addActionListener(e -> installProfile(p));
            Button del = danger("Delete", "btn.deleteProfile." + p.id());
            del.addActionListener(e -> confirm("Delete profile", "Delete " + p.name() + "? This cannot be undone.",
                    "Delete", () -> service.deleteProfile(p.id(), x -> afterMutation(x, "Profile deleted"))));
            r.add(tableCell(actionRow(Component.RIGHT, dl, del)));
            body.add(r);
        }
    }

    private void populateApnsTable(Container body) {
        tableHeader(body, Section.APNS, "Name", "Key ID", "Team ID", "Added", "");
        for (SigningState.ApnsKey k : apnsRows()) {
            Container r = tableRow();
            r.add(detailCell(cell(k.displayName(), ""), () -> apnsDetails(k)));
            r.add(detailCell(cell(k.keyId(), ""), () -> apnsDetails(k)));
            r.add(detailCell(cell(k.teamId(), ""), () -> apnsDetails(k)));
            r.add(detailCell(cell(expiry(k.createdAt()), ""), () -> apnsDetails(k)));
            Button del = danger("Delete", "btn.deleteApns." + k.keyId());
            del.addActionListener(e -> confirm("Delete APNs key", "Delete APNs key " + k.keyId() + "? This cannot be undone.",
                    "Delete", () -> service.deleteApnsKey(k.keyId(), x -> afterMutation(x, "APNs key deleted"))));
            r.add(tableCell(actionRow(Component.RIGHT, del)));
            body.add(r);
        }
    }

    private Container tableRow() {
        Container r = new Container(new GridLayout(1, 5));
        r.setUIID("CWRow");
        return r;
    }

    private Container tableCell(Component cmp) {
        Container out = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
        out.setUIID("CWTableCell");
        out.add(cmp);
        return out;
    }

    private Container detailCell(Component cmp, Runnable details) {
        Container out = tableCell(cmp);
        addDetailListener(out, details);
        return out;
    }

    private void addDetailListener(Component cmp, Runnable details) {
        cmp.addPointerReleasedListener(e -> details.run());
        if (cmp instanceof Container) {
            Container cnt = (Container)cmp;
            for (int i = 0; i < cnt.getComponentCount(); i++) {
                addDetailListener(cnt.getComponentAt(i), details);
            }
        }
    }

    private Label blankCell() {
        Label l = new Label("");
        l.setUIID("CWCellSub");
        l.setTextSelectionEnabled(true);
        return l;
    }

    private void tableHeader(Container t, Section tableSection, String a, String b, String c, String d, String e) {
        Container row = new Container(new GridLayout(1, 5));
        row.add(header(tableSection, 0, a)).add(header(tableSection, 1, b))
                .add(header(tableSection, 2, c)).add(header(tableSection, 3, d))
                .add(header(tableSection, 4, e));
        t.add(row);
    }

    private Button header(Section tableSection, int column, String text) {
        Button b = new Button(headerText(tableSection, column, text));
        b.setUIID("CWTableHeader");
        b.setName("sort." + tableSection.name().toLowerCase() + "." + column);
        b.setAlignment(Component.LEFT);
        b.getAllStyles().setAlignment(Component.LEFT);
        if (text == null || text.length() == 0) {
            b.setEnabled(false);
            return b;
        }
        b.addActionListener(e -> {
            int idx = tableSection.ordinal();
            if (tableSortColumns[idx] == column) {
                tableSortAscending[idx] = !tableSortAscending[idx];
            } else {
                tableSortColumns[idx] = column;
                tableSortAscending[idx] = true;
            }
            rerenderPage();
        });
        return b;
    }

    private String headerText(Section tableSection, int column, String text) {
        if (text == null || text.length() == 0) {
            return "";
        }
        int idx = tableSection.ordinal();
        if (tableSortColumns[idx] == column) {
            return text + (tableSortAscending[idx] ? " ^" : " v");
        }
        return text;
    }

    private void rerenderPage() {
        renderPage();
        applyFontScale(page);
        page.revalidate();
    }

    private Container cell(String main, String sub) {
        Container c = new Container(BoxLayout.y());
        Label m = new Label(main == null ? "" : main);
        m.setUIID("CWCellMain");
        m.setTextSelectionEnabled(true);
        Label s = new Label(sub == null ? "" : sub);
        s.setUIID("CWCellSub");
        s.setTextSelectionEnabled(true);
        c.add(m).add(s);
        return c;
    }

    /// A table value that is a fact about the row and not a state of it.
    private Label plain(String text) {
        Label l = new Label(text == null ? "" : text);
        l.setUIID("CWCellText");
        l.setTextSelectionEnabled(true);
        return l;
    }

    /// Apple's status and platform constants, as words.
    private String statusName(String status) {
        return titleCase(status);
    }

    private String platformName(String platform) {
        if ("IOS".equals(platform)) {
            return "iOS";
        }
        if ("MAC_OS".equals(platform)) {
            return "macOS";
        }
        return titleCase(platform);
    }

    private static String titleCase(String constant) {
        if (constant == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(constant.length());
        boolean start = true;
        for (int i = 0; i < constant.length(); i++) {
            char ch = constant.charAt(i);
            if (ch == '_' || ch == ' ') {
                out.append(' ');
                start = true;
            } else if (start) {
                out.append(ch >= 'a' && ch <= 'z' ? (char) (ch - 32) : ch);
                start = false;
            } else {
                out.append(ch >= 'A' && ch <= 'Z' ? (char) (ch + 32) : ch);
            }
        }
        return out.toString();
    }

    private Label pill(String text, String uiid) {
        Label l = new Label(text == null ? "" : text);
        l.setUIID(uiid);
        l.setAlignment(Component.CENTER);
        l.setVerticalAlignment(Component.CENTER);
        l.setTextSelectionEnabled(true);
        return l;
    }

    private TextField field(String label, String hint) {
        TextField f = new TextField();
        f.setHint(hint);
        f.getHintLabel().setUIID("CWFieldHint");
        f.setTextSelectionEnabled(true);
        f.setUIID("CWField");
        return f;
    }

    private Button primary(String text, String name) {
        return button(text, name, "CWPrimary");
    }

    private Button outline(String text, String name) {
        return button(text, name, "CWOutline");
    }

    private Button danger(String text, String name) {
        return button(text, name, "CWDanger");
    }

    /// A single select row. The two halves used to be joined with a newline, which a Button does
    /// not render -- "com.example.myapp" and "My App" came out as one run of text with no gap.
    /// The leading glyph is what makes the chosen row obvious at a glance; the tinted background
    /// alone was easy to miss on a list of rows that already have backgrounds.
    private Button choice(String title, String desc, boolean selected) {
        // A row with nothing written on it cannot be chosen on purpose. Apple returns
        // certificates whose display name is empty, and the two halves used to be
        // concatenated, so the type carried the row; on its own it rendered blank.
        String head = title == null || title.trim().isEmpty() ? "(unnamed)" : title.trim();
        String text = desc == null || desc.trim().isEmpty() ? head : head + "   " + desc.trim();
        Button b = new Button(text);
        b.setUIID(selected ? "CWChoiceSelected" : "CWChoice");
        b.setAlignment(Component.LEFT);
        b.getAllStyles().setAlignment(Component.LEFT);
        applyChoiceIcon(b, selected);
        return b;
    }

    /// What to write on a certificate's row in the profile dialog.
    ///
    /// Apple hands back certificates whose display name is empty -- older ones, and ones
    /// reconciled from a portal that never had a name for them. The row is a single
    /// select, so it needs something that tells it apart from its neighbours: the type
    /// and the serial number do, and the serial is what the Certificates page shows for
    /// the same certificate.
    private String certificateChoiceTitle(SigningState.Certificate cert) {
        String name = cert.displayName();
        if (name != null && !name.trim().isEmpty()) {
            return name.trim();
        }
        String serial = cert.serialNumber();
        String type = typeLabel(cert.certificateType());
        if (serial == null || serial.trim().isEmpty()) {
            return type.trim().isEmpty() ? "Unnamed certificate" : type;
        }
        return (type.trim().isEmpty() ? "Certificate" : type) + " " + serial.trim();
    }

    /// The one certificate a profile could be signed with, or null when the choice is
    /// real. A certificate with no stored private key is still offered -- creating the
    /// profile does not need one -- but it is not the obvious default when a usable one
    /// sits beside it, because installing the pair into the project does need the key.
    private SigningState.Certificate soleCertificate(List<SigningState.Certificate> usable) {
        if (usable == null || usable.isEmpty()) {
            return null;
        }
        if (usable.size() == 1) {
            return usable.get(0);
        }
        SigningState.Certificate withKey = null;
        for (SigningState.Certificate c : usable) {
            if (c.privateKeyPresent()) {
                if (withKey != null) {
                    return null;
                }
                withKey = c;
            }
        }
        return withKey;
    }

    private void applyChoiceIcon(Button b, boolean selected) {
        b.setMaterialIcon(selected ? FontImage.MATERIAL_RADIO_BUTTON_CHECKED
                : FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, 3.0f);
    }

    private Button segment(String text, boolean selected) {
        return button(text, null, selected ? "CWSegmentSelected" : "CWSegment");
    }

    private void updateSegmentButtons(Button[] buttons, String[] values, String selectedValue) {
        for (int i = 0; i < buttons.length; i++) {
            setScaledUIID(buttons[i], values[i].equals(selectedValue) ? "CWSegmentSelected" : "CWSegment");
        }
    }

    private void updateChoiceButtons(List<Button> buttons, String selectedId) {
        for (Button b : buttons) {
            String name = b.getName();
            boolean selected = selectedId != null && name != null && name.endsWith("." + selectedId);
            setScaledUIID(b, selected ? "CWChoiceSelected" : "CWChoice");
            applyChoiceIcon(b, selected);
        }
    }

    /// Keeps the create action and the line under it in step. A disabled button with nothing
    /// saying why is what the reporter of issue #5636 ran into: the only feedback was that
    /// clicking it did nothing, and the missing input was two sections further up the dialog.
    private void updateCreateProfileButton(Button create, Label requirement, String profileType, String bundleId,
                                           List<String> certs, List<String> devs, String name) {
        boolean enabled = WizardDecisions.canCreateProfile(profileType, bundleId, certs, devs, name);
        if (create != null) {
            create.setEnabled(enabled);
            setScaledUIID(create, enabled ? "CWPrimary" : "CWDisabled");
        }
        if (requirement != null) {
            String missing = WizardDecisions.describeMissingProfileInput(profileType, bundleId, certs, devs, name);
            requirement.setText(missing == null ? "" : missing);
        }
    }

    /// Swaps a component's UIID and repaints it.
    ///
    /// setUIID drops the cached styles without marking anything dirty, so a row that
    /// stopped being the selected one kept painting selected until something else forced
    /// a redraw: two certificates looked chosen at once, and scrolling the dialog -- any
    /// repaint at all -- corrected it (issue #5656). Every selected/unselected UIID pair
    /// here shares its padding and margin, so the new look needs a repaint rather than a
    /// relayout.
    private void setScaledUIID(Component c, String id) {
        c.setUIID(id);
        applyFontScale(c);
        c.repaint();
    }

    private Button iconButton(char icon, String tooltip, String name) {
        Button b = new Button("");
        b.setUIID("CWToolbarButton");
        b.setName(name);
        b.setTooltip(tooltip);
        b.setAlignment(Component.CENTER);
        b.getAllStyles().setAlignment(Component.CENTER);
        b.setMaterialIcon(icon, 3.2f);
        return b;
    }

    private Button button(String text, String name, String uiid) {
        Button b = new Button(text);
        b.setUIID(uiid);
        b.setName(name);
        b.setAlignment(Component.CENTER);
        b.getAllStyles().setAlignment(Component.CENTER);
        return b;
    }

    private void label(Container c, String text, String uiid) {
        Label l = new Label(text);
        l.setUIID(uiid);
        l.setTextSelectionEnabled(true);
        c.add(l);
    }

    private void row(Container c, String k, String v, String name) {
        Label l = new Label(k + ": " + (v == null ? "" : v));
        l.setUIID("CWCardMeta");
        l.setTextSelectionEnabled(true);
        l.setName(name);
        c.add(l);
    }

    /// `action` is null for an asset that is never installed by itself.
    private void macAssetRow(Container c, String title, String detail, String buttonName, Runnable action) {
        Container r = new Container(new BorderLayout());
        r.setUIID("CWCardRow");
        Container text = new Container(BoxLayout.y());
        text.setUIID("CWTableCell");
        Label name = new Label(detail == null ? "" : detail);
        name.setUIID("CWCellMain");
        name.setTextSelectionEnabled(true);
        Label kind = new Label(title);
        kind.setUIID("CWCellSub");
        text.add(name).add(kind);
        r.add(BorderLayout.CENTER, text);
        if (action != null) {
            Button install = outline("Install", buttonName);
            install.addActionListener(e -> action.run());
            r.add(BorderLayout.EAST, FlowLayout.encloseRightMiddle(install));
        }
        c.add(r);
    }

    private Container labelled(String text, Component field) {
        Container out = new Container(BoxLayout.y());
        label(out, text, "CWFieldLabel");
        out.add(field);
        return out;
    }

    private Container twoColumn(Component left, Component right) {
        Container out = new Container(new GridLayout(1, 2));
        out.add(left);
        out.add(right);
        return out;
    }

    private String androidCommonName(ProjectDefaults defaults) {
        String appName = defaults == null ? null : defaults.appName;
        if (appName == null || appName.trim().isEmpty() || appName.toLowerCase().contains("codename one")) {
            return "My App";
        }
        return appName.trim();
    }

    private String androidDistinguishedName(String commonName, String orgUnit, String organization,
                                            String locality, String stateName, String country) {
        return "CN=" + dnPart(firstNonEmpty(commonName, "My App"))
                + ", OU=" + dnPart(firstNonEmpty(orgUnit, "Development"))
                + ", O=" + dnPart(firstNonEmpty(organization, "MyCompany"))
                + ", L=" + dnPart(firstNonEmpty(locality, "MyCity"))
                + ", ST=" + dnPart(firstNonEmpty(stateName, "MyState"))
                + ", C=" + dnPart(countryCode(country));
    }

    private String countryCode(String country) {
        String clean = firstNonEmpty(country, "US").trim().toUpperCase();
        if (clean.length() != 2) {
            return "US";
        }
        return clean;
    }

    private String dnPart(String value) {
        return firstNonEmpty(value, "Unknown").replace(',', ' ').trim();
    }

    private static final class ProjectDefaults {
        final String appName;
        final String bundleId;
        final String packageName;

        ProjectDefaults(String appName, String bundleId, String packageName) {
            this.appName = appName == null || appName.trim().isEmpty() ? "Codename One App" : appName.trim();
            this.bundleId = bundleId == null ? null : bundleId.trim();
            this.packageName = packageName == null || packageName.trim().isEmpty()
                    ? this.bundleId : packageName.trim();
        }
    }

    private String expiry(Long millis) {
        if (millis == null) {
            return "Unknown";
        }
        long days = (millis.longValue() - System.currentTimeMillis()) / 86400000L;
        if (days < 0) {
            return "Expired";
        }
        if (days == 0) {
            return "Today";
        }
        return days + " days";
    }

    private String statusUIID(String status) {
        if ("ACTIVE".equals(status)) {
            return "CWPillOk";
        }
        if ("REVOKED".equals(status) || "EXPIRED".equals(status)) {
            return "CWPillBad";
        }
        return "CWPillMuted";
    }

    private String typeLabel(String raw) {
        return certificateTypeName(raw);
    }

    private String profileTypeLabel(String raw) {
        return profileTypeName(raw);
    }

    private String tableFilter(Section tableSection) {
        String v = tableFilters[tableSection.ordinal()];
        return v == null ? "" : v;
    }

    private List<SigningState.Certificate> certificateRows() {
        List<SigningState.Certificate> out = new ArrayList<SigningState.Certificate>();
        String filter = tableFilter(Section.CERTIFICATES);
        for (SigningState.Certificate c : state.certificates) {
            if (matches(filter, c.displayName(), c.serialNumber(), typeLabel(c.certificateType()),
                    expiry(c.expiresAt()), c.status())) {
                out.add(c);
            }
        }
        Collections.sort(out, new Comparator<SigningState.Certificate>() {
            public int compare(SigningState.Certificate a, SigningState.Certificate b) {
                int col = tableSortColumns[Section.CERTIFICATES.ordinal()];
                int v;
                switch (col) {
                    case 1:
                        v = cmp(typeLabel(a.certificateType()), typeLabel(b.certificateType()));
                        break;
                    case 2:
                        v = cmpLong(a.expiresAt(), b.expiresAt());
                        break;
                    case 3:
                        v = cmp(a.status(), b.status());
                        break;
                    default:
                        v = cmp(a.displayName(), b.displayName());
                        break;
                }
                return sortDir(Section.CERTIFICATES, v);
            }
        });
        return out;
    }

    private List<SigningState.BundleId> bundleRows() {
        List<SigningState.BundleId> out = new ArrayList<SigningState.BundleId>();
        String filter = tableFilter(Section.BUNDLES);
        for (SigningState.BundleId b : state.bundleIds) {
            if (matches(filter, b.identifier(), b.id(), b.name(), b.platform(), pushLabel(b))) {
                out.add(b);
            }
        }
        Collections.sort(out, new Comparator<SigningState.BundleId>() {
            public int compare(SigningState.BundleId a, SigningState.BundleId b) {
                int col = tableSortColumns[Section.BUNDLES.ordinal()];
                int v;
                switch (col) {
                    case 1:
                        v = cmp(a.name(), b.name());
                        break;
                    case 2:
                        v = cmp(a.platform(), b.platform());
                        break;
                    case 3:
                        v = cmp(pushLabel(a), pushLabel(b));
                        break;
                    default:
                        v = cmp(a.identifier(), b.identifier());
                        break;
                }
                return sortDir(Section.BUNDLES, v);
            }
        });
        return out;
    }

    private List<SigningState.Device> deviceRows() {
        List<SigningState.Device> out = new ArrayList<SigningState.Device>();
        String filter = tableFilter(Section.DEVICES);
        for (SigningState.Device d : state.devices) {
            if (matches(filter, d.name(), d.id(), d.udid(), d.platform(), d.status())) {
                out.add(d);
            }
        }
        Collections.sort(out, new Comparator<SigningState.Device>() {
            public int compare(SigningState.Device a, SigningState.Device b) {
                int col = tableSortColumns[Section.DEVICES.ordinal()];
                int v;
                switch (col) {
                    case 1:
                        v = cmp(a.udid(), b.udid());
                        break;
                    case 2:
                        v = cmp(a.platform(), b.platform());
                        break;
                    case 3:
                        v = cmp(a.status(), b.status());
                        break;
                    default:
                        v = cmp(a.name(), b.name());
                        break;
                }
                return sortDir(Section.DEVICES, v);
            }
        });
        return out;
    }

    private List<SigningState.Profile> profileRows() {
        List<SigningState.Profile> out = new ArrayList<SigningState.Profile>();
        String filter = tableFilter(Section.PROFILES);
        for (SigningState.Profile p : state.profiles) {
            if (matches(filter, p.name(), p.appleProfileId(), profileTypeLabel(p.profileType()),
                    p.bundleId(), expiry(p.expiresAt()), p.status())) {
                out.add(p);
            }
        }
        Collections.sort(out, new Comparator<SigningState.Profile>() {
            public int compare(SigningState.Profile a, SigningState.Profile b) {
                int col = tableSortColumns[Section.PROFILES.ordinal()];
                int v;
                switch (col) {
                    case 1:
                        v = cmp(profileTypeLabel(a.profileType()), profileTypeLabel(b.profileType()));
                        break;
                    case 2:
                        v = cmp(a.bundleId(), b.bundleId());
                        break;
                    case 3:
                        v = cmpLong(a.expiresAt(), b.expiresAt());
                        break;
                    default:
                        v = cmp(a.name(), b.name());
                        break;
                }
                return sortDir(Section.PROFILES, v);
            }
        });
        return out;
    }

    private List<SigningState.ApnsKey> apnsRows() {
        List<SigningState.ApnsKey> out = new ArrayList<SigningState.ApnsKey>();
        String filter = tableFilter(Section.APNS);
        for (SigningState.ApnsKey k : state.apnsKeys) {
            if (matches(filter, k.displayName(), k.keyId(), k.teamId(), expiry(k.createdAt()))) {
                out.add(k);
            }
        }
        Collections.sort(out, new Comparator<SigningState.ApnsKey>() {
            public int compare(SigningState.ApnsKey a, SigningState.ApnsKey b) {
                int col = tableSortColumns[Section.APNS.ordinal()];
                int v;
                switch (col) {
                    case 1:
                        v = cmp(a.keyId(), b.keyId());
                        break;
                    case 2:
                        v = cmp(a.teamId(), b.teamId());
                        break;
                    case 3:
                        v = cmpLong(a.createdAt(), b.createdAt());
                        break;
                    default:
                        v = cmp(a.displayName(), b.displayName());
                        break;
                }
                return sortDir(Section.APNS, v);
            }
        });
        return out;
    }

    private boolean matches(String filter, String... values) {
        if (filter == null || filter.trim().length() == 0) {
            return true;
        }
        String f = filter.trim().toLowerCase();
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null && values[i].toLowerCase().indexOf(f) >= 0) {
                return true;
            }
        }
        return false;
    }

    private int sortDir(Section s, int value) {
        return tableSortAscending[s.ordinal()] ? value : -value;
    }

    private int cmp(String a, String b) {
        String aa = a == null ? "" : a.toLowerCase();
        String bb = b == null ? "" : b.toLowerCase();
        return aa.compareTo(bb);
    }

    private int cmpLong(Long a, Long b) {
        long aa = a == null ? Long.MAX_VALUE : a.longValue();
        long bb = b == null ? Long.MAX_VALUE : b.longValue();
        if (aa == bb) {
            return 0;
        }
        return aa < bb ? -1 : 1;
    }

    private SigningState.Profile profileForCertificate(SigningState.Certificate cert) {
        SigningState.Profile fallback = null;
        boolean development = isDevelopmentCertificate(cert.certificateType());
        for (SigningState.Profile p : state.profiles) {
            if (!"ACTIVE".equals(p.status())) {
                continue;
            }
            if (cert.certificateType() != null
                    && cert.certificateType().equals(WizardDecisions.requiredCertificateType(p.profileType()))) {
                return p;
            }
            if (development && isDevelopmentProfile(p.profileType())) {
                return p;
            }
            if (!development && isDistributionProfile(p.profileType())) {
                if ("IOS_APP_STORE".equals(p.profileType())) {
                    return p;
                }
                if (fallback == null) {
                    fallback = p;
                }
            }
        }
        return fallback;
    }

    private SigningState.Certificate certificateForProfile(SigningState.Profile profile) {
        String required = WizardDecisions.requiredCertificateType(profile.profileType());
        boolean development = isDevelopmentProfile(profile.profileType());
        for (SigningState.Certificate c : state.certificates) {
            if (!"ACTIVE".equals(c.status()) || !c.privateKeyPresent()) {
                continue;
            }
            if (required.equals(c.certificateType())) {
                return c;
            }
            if (development == isDevelopmentCertificate(c.certificateType())) {
                return c;
            }
        }
        return null;
    }

    private boolean isDevelopmentCertificate(String type) {
        return "IOS_DEVELOPMENT".equals(type) || "MAC_APP_DEVELOPMENT".equals(type)
                || "DEVELOPMENT".equals(type);
    }

    private boolean isDevelopmentProfile(String type) {
        return "IOS_APP_DEVELOPMENT".equals(type) || "MAC_APP_DEVELOPMENT".equals(type)
                || "MAC_CATALYST_APP_DEVELOPMENT".equals(type);
    }

    private boolean isDistributionProfile(String type) {
        return "IOS_APP_STORE".equals(type) || "IOS_APP_ADHOC".equals(type)
                || "MAC_APP_STORE".equals(type) || "MAC_APP_DIRECT".equals(type)
                || "MAC_CATALYST_APP_STORE".equals(type) || "MAC_CATALYST_APP_DIRECT".equals(type);
    }

    private boolean isMacCertificate(String type) {
        return type != null && (type.startsWith("MAC_") || type.startsWith("DEVELOPER_ID_"));
    }

    private boolean isMacProfile(String type) {
        return type != null && (type.startsWith("MAC_APP_") || type.startsWith("MAC_CATALYST_APP_"));
    }

    private String generatedP12Password(SigningState.Certificate cert) {
        long id = cert.id() == null ? 0 : cert.id().longValue();
        return "cn1-" + System.currentTimeMillis() + "-" + id;
    }

    /// The file a certificate's .p12 is written to: its name AND its identity.
    ///
    /// Named by the display name alone, two certificates shared one file whenever their names
    /// matched -- and a blank name falls back to one fixed name, which every unnamed certificate
    /// matches. Installing a development and a distribution pair then wrote both into the same
    /// .p12, each with its own freshly generated password, so the debug and release slots named
    /// one file under two passwords and whichever was written first could no longer be opened:
    /// "Mac verify error: invalid password?" at build time (issues #5834, #5793).
    static String p12FileName(SigningState.Certificate cert) {
        String identity = cert.appleCertId() != null && !cert.appleCertId().trim().isEmpty()
                ? cert.appleCertId().trim() : String.valueOf(cert.id());
        return safeFileName(cert.displayName()) + "-" + safeFileName(identity) + ".p12";
    }

    private static String safeFileName(String s) {
        if (s == null || s.trim().isEmpty()) {
            return "ios-signing-asset";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(isSafeFileChar(c) ? c : '-');
        }
        return out.toString();
    }

    private static boolean isSafeFileChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || c == '-' || c == '_';
    }

    private static String firstNonEmpty(String a, String b, String c) {
        if (a != null && !a.trim().isEmpty()) {
            return a;
        }
        if (b != null && !b.trim().isEmpty()) {
            return b;
        }
        return c;
    }

    private static String firstNonEmpty(String a, String b) {
        return firstNonEmpty(a, b, "");
    }
}
