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

package com.codenameone.playground;

import com.codename1.components.SplitPane;
import com.codename1.components.ToastBar;
import com.codename1.io.Log;
import com.codename1.io.NetworkEvent;
import com.codename1.io.Util;
import com.codename1.system.Lifecycle;
import com.codename1.system.NativeLookup;
import com.codename1.ui.BrowserComponent;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Toolbar;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;
import com.codename1.ui.util.UITimer;
import com.codename1.ui.css.CSSThemeCompiler;
import com.codename1.ui.util.MutableResource;
import com.codename1.util.Base64;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import com.codename1.annotations.buildhints.*;

@Android(themeMode = ThemeMode.MODERN)
@Build(nativeTheme = ThemeMode.MODERN)
@Ios(newStorageLocation = Toggle.ON, themeMode = ThemeMode.MODERN)
@IosPrivacy(cameraUsageDescription = "Some functionality of the application requires your camera")
public class CN1Playground extends Lifecycle {
    private static final boolean DEFAULT_DARK_MODE = true;
    private static final String THEME_ROLE = "playgroundThemeRole";
    private static final String ROLE_EMBEDDED_FORM = "embeddedForm";
    private static final String ROLE_EMBEDDED_TITLE_AREA = "embeddedTitleArea";

    private static final String PANEL_SAMPLES = "samples";
    private static final String PANEL_INSPECTOR = "inspector";
    private static final String PANEL_HISTORY = "history";

    private static final String MOBILE_TAB_CODE = "code";
    private static final String MOBILE_TAB_CSS = "css";
    private static final String MOBILE_TAB_PREVIEW = "preview";

    private final PlaygroundRunner runner = new PlaygroundRunner();
    private final PlaygroundProjectExporter projectExporter = new PlaygroundProjectExporter();

    private Form appForm;
    private PlaygroundCodeEditor editor;
    private PlaygroundCodeEditor cssEditor;
    private PlaygroundInspector inspector;
    private PlaygroundTopBar topBar;
    private PlaygroundActivityBar activityBar;
    private PlaygroundSamplesPanel samplesPanel;
    private PlaygroundHistoryPanel historyPanel;
    private Container inspectorWrapper;
    private PlaygroundPreviewColumn previewColumn;
    private PlaygroundSegmented mobileTopTabs;
    private Container bottomNav;

    private Container bodyContainer;
    private Container editorHost;
    private Container previewContainer;
    private Container leftSidePanelSlot;
    private Container rightSidePanelSlot;

    private Resources theme;
    private Resources androidTheme;
    private Resources iosTheme;
    private String activeDeviceThemeKey;
    private boolean websiteDarkMode = DEFAULT_DARK_MODE;
    private String currentScript;
    private PlaygroundLanguage language = PlaygroundLanguage.JAVA;
    private String currentCss;
    private String currentMode = PlaygroundTopBar.MODE_CODE;
    private String currentActivity = PlaygroundActivityBar.NONE;
    private String currentMobileTab = MOBILE_TAB_CODE;
    private List<PlaygroundRunner.InlineMessage> currentMessages = new ArrayList<>();
    private List<PlaygroundRunner.InlineMessage> currentCssMessages = new ArrayList<>();
    private final List<PlaygroundRunner.InlineMessage> currentRuntimeErrors = new ArrayList<>();
    private int editSequence;
    private int autoRunSequence;
    private int historySequence;
    private boolean historyPending;
    private int pythonLoadSequence;
    private static final int MAX_MESSAGES = 200;
    /// The log of the run in progress, and of the last one; see showLateMessage.
    private List<PlaygroundRunner.InlineMessage> currentRunLog;
    private List<PlaygroundRunner.InlineMessage> latestRunLog;
    private boolean lateMessagesQueued;
    private WebsiteThemeNative websiteThemeNative;
    private boolean websiteThemeInitialized;
    /// Embedded under a documentation snippet (``?mode=inline``): a compact
    /// editor and preview, no side panels, and nothing read from or written to
    /// the reader's saved Playground state -- trying a snippet must not replace
    /// the script they were working on in the full Playground.
    private boolean inlineMode;
    /// The snippet as the page shows it, for Reset.
    private String inlineOriginalScript = "";

    static final int LAYOUT_NONE = -1;
    static final int LAYOUT_MOBILE = 0;
    static final int LAYOUT_TABLET = 1;
    static final int LAYOUT_DESKTOP = 2;

    /// Test-only: when set to one of the LAYOUT_* constants, applyLayoutForCurrentSize
    /// bypasses Display.isDesktop / isTablet and uses this value. The harness can't
    /// spoof CN1's platform-capability checks from outside so this hook gives it a
    /// direct way to exercise each shell.
    static int testOnlyForceLayout = LAYOUT_NONE;

    private int lastLayout = LAYOUT_NONE;

    private static void detach(Component c) {
        if (c == null) {
            return;
        }
        Container parent = c.getParent();
        if (parent != null) {
            parent.removeComponent(c);
        }
    }

    private static void safeAddCenter(Container parent, Component child) {
        if (parent == null || child == null) {
            return;
        }
        detach(child);
        parent.add(BorderLayout.CENTER, child);
    }

    @Override
    public void runApp() {
        CN.setProperty("platformHint.javascript.beforeUnloadMessage", null);
        // Force every Dialog into InteractionDialog mode. A regular modal Dialog
        // replaces the current Form, which in the playground means the editor
        // chrome itself gets swapped out when user code calls Dialog.show(...).
        // InteractionDialog renders into the layered pane so the editor stays
        // intact. Pinning the static flag here also locks out the
        // `defaultInteractionDialogModeBool` theme constant from later flipping
        // the default back when the iOS / Android native theme overlays load.
        Dialog.setDefaultInteractionDialogMode(true);
        theme = Resources.getGlobalResources();
        inlineMode = isInlineRequested();
        language = resolveInitialLanguage();
        currentScript = resolveInitialScript();
        currentCss = resolveInitialCss();
        currentMode = inlineMode ? PlaygroundTopBar.MODE_CODE : PlaygroundStateStore.loadMode(PlaygroundTopBar.MODE_CODE);
        if (inlineMode) {
            inlineOriginalScript = currentScript;
        }

        appForm = new Form("Playground", new BorderLayout());
        appForm.setUIID("PlaygroundForm");

        // getToolbar can return null in a headless Display.init(null) context
        // (e.g. the layout harness) - guard so we don't NPE before the new
        // chrome is constructed.
        Toolbar toolbar = appForm.getToolbar();
        if (toolbar != null) {
            toolbar.setUIID("PlaygroundToolbar");
            toolbar.setTitleCentered(false);
            toolbar.hideToolbar();
        }

        editor = new PlaygroundCodeEditor(PlaygroundCodeEditor.Mode.of(language), currentScript, websiteDarkMode, this::handleSourceChanged);
        cssEditor = new PlaygroundCodeEditor(PlaygroundCodeEditor.Mode.CSS, currentCss, websiteDarkMode, this::handleCssChanged);
        inspector = new PlaygroundInspector(websiteDarkMode, (component, property, value) -> handlePropertyChanged(component));

        topBar = new PlaygroundTopBar(language, currentMode, websiteDarkMode, new PlaygroundTopBar.Actions() {
            @Override
            public void onLanguageChanged(PlaygroundLanguage selected) {
                switchLanguage(selected);
            }

            @Override
            public void onModeChanged(String key) {
                switchMode(key);
            }

            @Override
            public void onShare() {
                copyCurrentSourceUrl();
            }

            @Override
            public void onDownload() {
                projectExporter.export(currentScript, language, currentCss);
            }
        });
        if (inlineMode) {
            topBar.setInline(() -> setScript(inlineOriginalScript, true));
        }

        PlaygroundActivityBar.Item[] activityItems = new PlaygroundActivityBar.Item[]{
                new PlaygroundActivityBar.Item(PANEL_SAMPLES, "Samples", FontImage.MATERIAL_DASHBOARD),
                new PlaygroundActivityBar.Item(PANEL_INSPECTOR, "Inspector", FontImage.MATERIAL_ACCOUNT_TREE),
                new PlaygroundActivityBar.Item(PANEL_HISTORY, "History", FontImage.MATERIAL_HISTORY)
        };
        currentActivity = inlineMode ? PlaygroundActivityBar.NONE : PlaygroundStateStore.loadPanel(PlaygroundActivityBar.NONE);
        activityBar = new PlaygroundActivityBar(activityItems, currentActivity, websiteDarkMode, this::handleActivitySelected);

        samplesPanel = new PlaygroundSamplesPanel(language, websiteDarkMode, () -> handleActivitySelected(PlaygroundActivityBar.NONE), this::handleSampleSelected);
        historyPanel = new PlaygroundHistoryPanel(websiteDarkMode, () -> handleActivitySelected(PlaygroundActivityBar.NONE), this::handleHistorySelected);
        historyPanel.setEntries(PlaygroundStateStore.loadHistory());

        inspectorWrapper = buildInspectorWrapper();

        String device = PlaygroundStateStore.loadDevice(PlaygroundPreviewColumn.DEVICE_IPHONE);
        String orientation = PlaygroundStateStore.loadOrientation(PlaygroundPreviewColumn.ORIENTATION_PORTRAIT);
        previewColumn = new PlaygroundPreviewColumn(device, orientation, websiteDarkMode, () -> {
            if (!inlineMode) {
                PlaygroundStateStore.saveDevice(previewColumn.getDevice());
                PlaygroundStateStore.saveOrientation(previewColumn.getOrientation());
            }
            // Re-run the script when the native theme flips (iOS <-> Material):
            // switching themes resets the theme CONSTANTS, but layout-shaping
            // components like Tabs read constants (tabPlacementInt, glass /
            // selection-capsule bools, equal-width) at CONSTRUCTION and won't
            // re-read them on a plain restyle - so a Tabs built under iOS keeps
            // its bottom glass-pill layout in Material mode. Rebuilding the
            // preview tree makes it pick up the new theme cleanly. Orientation-
            // only toggles don't change the theme (applyDeviceTheme returns
            // false) and are handled by the size listeners, so skip the rebuild.
            if (applyDeviceTheme(previewColumn.getDevice())) {
                runScript(appForm);
            }
        });

        mobileTopTabs = buildMobileTopTabs();
        bottomNav = buildBottomNav();

        editorHost = new Container(new BorderLayout());
        editorHost.setUIID(websiteDarkMode ? "PlaygroundPanelDark" : "PlaygroundPanel");

        previewContainer = new Container(new BorderLayout());
        previewContainer.setUIID(websiteDarkMode ? "PlaygroundPanelDark" : "PlaygroundPanel");
        previewContainer.add(BorderLayout.CENTER, previewColumn);

        leftSidePanelSlot = new Container(new BorderLayout());
        leftSidePanelSlot.getAllStyles().setBgTransparency(0);

        rightSidePanelSlot = new Container(new BorderLayout());
        rightSidePanelSlot.getAllStyles().setBgTransparency(0);

        bodyContainer = new Container(new BorderLayout());
        bodyContainer.setUIID(websiteDarkMode ? "PlaygroundBodyDark" : "PlaygroundBody");

        Container topBarStack = new Container(BoxLayout.y());
        topBarStack.getAllStyles().setBgTransparency(0);
        topBarStack.add(topBar);

        appForm.add(BorderLayout.NORTH, topBarStack);
        appForm.add(BorderLayout.CENTER, bodyContainer);

        applyLayoutForCurrentSize();
        applyMode(currentMode, false);
        if (!inlineMode) {
            applyActivity(currentActivity);
        }

        applyWebsiteTheme(appForm, websiteDarkMode);
        applyDeviceTheme(previewColumn.getDevice());
        runScript(appForm);
        initWebsiteThemeSync(appForm);

        appForm.addOrientationListener(e -> applyLayoutForCurrentSize());
        appForm.addSizeChangedListener(e -> applyLayoutForCurrentSize());

        appForm.show();
        notifyWebsiteUiReady();

        // The browser can report its final CSS size shortly after show(). Recheck
        // the breakpoint without invalidating lastLayout: rebuilding an unchanged
        // shell detaches the live editors and can make an active input session vanish.
        UITimer.timer(150, false, appForm, () -> {
            applyLayoutForCurrentSize();
            appForm.revalidate();
        });
    }

    @Override
    protected void handleNetworkError(NetworkEvent err) {
        Log.p("Networking error: " + err);
    }

    private Container buildInspectorWrapper() {
        Container wrapper = new Container(new BorderLayout());
        wrapper.setUIID(websiteDarkMode ? "PlaygroundSidePanelDark" : "PlaygroundSidePanel");

        Label headerLabel = new Label("Inspector");
        headerLabel.setUIID(websiteDarkMode ? "PlaygroundSidePanelHeaderDark" : "PlaygroundSidePanelHeader");

        Button closeButton = new Button();
        closeButton.setUIID(websiteDarkMode ? "PlaygroundSidePanelCloseDark" : "PlaygroundSidePanelClose");
        FontImage.setMaterialIcon(closeButton, FontImage.MATERIAL_CLOSE, 3f);
        closeButton.addActionListener(e -> handleActivitySelected(PlaygroundActivityBar.NONE));

        Container header = new Container(new BorderLayout());
        header.getAllStyles().setBgTransparency(0);
        header.add(BorderLayout.CENTER, headerLabel);
        header.add(BorderLayout.EAST, closeButton);

        wrapper.add(BorderLayout.NORTH, header);
        wrapper.add(BorderLayout.CENTER, inspector.getComponent());
        wrapper.setPreferredW(Display.getInstance().convertToPixels(60f));
        return wrapper;
    }

    private PlaygroundSegmented buildMobileTopTabs() {
        PlaygroundSegmented.Option[] opts = new PlaygroundSegmented.Option[]{
                new PlaygroundSegmented.Option(MOBILE_TAB_CODE, "Code", FontImage.MATERIAL_CODE),
                new PlaygroundSegmented.Option(MOBILE_TAB_CSS, "CSS", FontImage.MATERIAL_BRUSH),
                new PlaygroundSegmented.Option(MOBILE_TAB_PREVIEW, "Preview", FontImage.MATERIAL_VISIBILITY)
        };
        return new PlaygroundSegmented(opts, MOBILE_TAB_CODE, websiteDarkMode, key -> {
            currentMobileTab = key;
            refreshMobileTabContent();
        });
    }

    private Container buildBottomNav() {
        Container nav = new Container(new GridLayout(1, 3));
        nav.setUIID(websiteDarkMode ? "PlaygroundBottomNavDark" : "PlaygroundBottomNav");
        nav.add(createBottomNavButton(PANEL_SAMPLES, "Samples", FontImage.MATERIAL_DASHBOARD));
        nav.add(createBottomNavButton(PANEL_INSPECTOR, "Inspector", FontImage.MATERIAL_ACCOUNT_TREE));
        nav.add(createBottomNavButton(PANEL_HISTORY, "History", FontImage.MATERIAL_HISTORY));
        return nav;
    }

    private Button createBottomNavButton(String key, String label, char icon) {
        Button btn = new Button(label);
        boolean active = key.equals(currentActivity);
        btn.setUIID(uiidForBottomNavItem(active));
        btn.setTextPosition(Component.BOTTOM);
        // Centre the icon+label stack inside the button cell. Button alignment
        // defaults to LEFT, which leaves the glyph hugging the left padding on
        // the HTML5 port instead of sitting above the label.
        btn.setAlignment(Component.CENTER);
        // FontImage.setMaterialIcon bakes the glyph using whatever foreground
        // colour the style has at the moment of the call. UIID application is
        // sometimes deferred (seen on the HTML5 port), leaving the FG at its
        // default for long enough that the baked glyph ends up invisible on
        // top of the nav's navy background. Force the UIID's foreground inline
        // so the bake always uses the intended colour. Same pattern as the
        // top bar app icon in PlaygroundTopBar.applyAppIconStyle.
        btn.getAllStyles().setFgColor(bottomNavItemFgColor(active, websiteDarkMode));
        FontImage.setMaterialIcon(btn, icon, 4f);
        btn.putClientProperty("navIcon", Character.valueOf(icon));
        btn.putClientProperty("navKey", key);
        btn.addActionListener(e -> handleActivitySelected(key));
        return btn;
    }

    private String uiidForBottomNavItem(boolean active) {
        if (active) {
            return websiteDarkMode ? "PlaygroundBottomNavItemActiveDark" : "PlaygroundBottomNavItemActive";
        }
        return websiteDarkMode ? "PlaygroundBottomNavItemDark" : "PlaygroundBottomNavItem";
    }

    /// Mirrors the `color:` values on the bottom-nav item UIIDs in theme.css.
    /// Kept in sync by hand so `FontImage.setMaterialIcon` bakes the glyph
    /// against the exact colour the stylesheet claims, regardless of when the
    /// UIID is actually applied to the component.
    private static int bottomNavItemFgColor(boolean active, boolean dark) {
        if (active) {
            return dark ? 0x4D86FF : 0x2F6BFF;
        }
        return dark ? 0xA8B8DA : 0x7F8AA3;
    }

    private void refreshBottomNav() {
        if (bottomNav == null) {
            return;
        }
        for (int i = 0; i < bottomNav.getComponentCount(); i++) {
            Component c = bottomNav.getComponentAt(i);
            if (!(c instanceof Button)) {
                continue;
            }
            Button btn = (Button) c;
            Object keyObj = btn.getClientProperty("navKey");
            if (!(keyObj instanceof String)) {
                continue;
            }
            boolean active = keyObj.equals(currentActivity);
            btn.setUIID(uiidForBottomNavItem(active));
            // Re-force the FG and re-bake the Material icon so the glyph
            // colour follows the new active/inactive state. Same rationale as
            // in createBottomNavButton - the UIID alone is unreliable because
            // setMaterialIcon captures the FG at call time, and the icon
            // image baked during construction would otherwise keep its old
            // (inactive) colour forever.
            btn.getAllStyles().setFgColor(bottomNavItemFgColor(active, websiteDarkMode));
            Object iconKey = btn.getClientProperty("navIcon");
            if (iconKey instanceof Character) {
                FontImage.setMaterialIcon(btn, ((Character) iconKey).charValue(), 4f);
            }
        }
        bottomNav.setUIID(websiteDarkMode ? "PlaygroundBottomNavDark" : "PlaygroundBottomNav");
        if (bottomNav.getComponentForm() != null) {
            bottomNav.revalidate();
        }
    }

    private void applyLayoutForCurrentSize() {
        int layout;
        if (testOnlyForceLayout != LAYOUT_NONE) {
            layout = testOnlyForceLayout;
        } else {
            Display d = Display.getInstance();
            float pxPerMm = d.convertToPixels(1f);
            if (pxPerMm < 0.1f) {
                pxPerMm = 4f;
            }
            int displayW = d.getDisplayWidth();
            float widthMm = displayW / pxPerMm;
            if (widthMm < 190f) {
                layout = LAYOUT_MOBILE;
            } else if (widthMm < 291f || d.isTablet()) {
                layout = LAYOUT_TABLET;
            } else {
                layout = LAYOUT_DESKTOP;
            }
        }
        if (layout == lastLayout) {
            return;
        }
        lastLayout = layout;

        bodyContainer.removeAll();
        if (inlineMode) {
            assembleInlineLayout(layout != LAYOUT_MOBILE);
        } else if (layout == LAYOUT_MOBILE) {
            assembleMobileLayout();
        } else {
            assembleDesktopLayout(layout == LAYOUT_TABLET);
        }

        if (bodyContainer.getComponentForm() != null) {
            bodyContainer.revalidate();
        }
    }

    private void assembleDesktopLayout(boolean compact) {
        // Even the narrowest of these layouts has room for the names in the top bar.
        topBar.setCompact(false);
        topBar.setMobile(false);
        previewColumn.setCompact(compact);
        previewColumn.setMobile(false);

        detach(bottomNav);

        detach(activityBar);
        detach(leftSidePanelSlot);
        detach(rightSidePanelSlot);
        detach(editorHost);
        detach(previewContainer);
        detach(previewColumn);

        if (previewColumn.getParent() == null) {
            previewContainer.removeAll();
            previewContainer.add(BorderLayout.CENTER, previewColumn);
        }

        // Hint the preview with a minimum width equal to the iPhone skin in portrait
        // (72 mm body + ~20 mm breathing room so the bezel + corner mask don't get
        // squeezed flush against the surrounding chrome).
        previewContainer.setPreferredW(Display.getInstance().convertToPixels(92f));

        // SplitPane only between editor and preview. Samples/History and Inspector
        // are siblings OUTSIDE the split so opening them doesn't squash the skin.
        SplitPane.Settings splitSettings = new SplitPane.Settings(
                SplitPane.HORIZONTAL_SPLIT, "25%", "50%", "75%")
                .showExpandCollapseButtons(false)
                .showDragHandle(false)
                .dividerThicknessMM(0.8f)
                .dividerUIID("PlaygroundSplitDivider");
        SplitPane split = new SplitPane(splitSettings, editorHost, previewContainer);

        Container center = new Container(new BorderLayout());
        center.getAllStyles().setBgTransparency(0);
        center.add(BorderLayout.WEST, leftSidePanelSlot);
        center.add(BorderLayout.CENTER, split);
        center.add(BorderLayout.EAST, rightSidePanelSlot);

        Container bodyInner = new Container(new BorderLayout());
        bodyInner.getAllStyles().setBgTransparency(0);
        bodyInner.add(BorderLayout.WEST, activityBar);
        bodyInner.add(BorderLayout.CENTER, center);

        bodyContainer.add(BorderLayout.CENTER, bodyInner);

        attachEditorsToHost();
    }

    /// The editor and the preview side by side when the frame is wide enough for
    /// both, stacked otherwise. The frame sits inside a documentation page, so
    /// there are no side panels, no bottom navigation and no tab strip: the
    /// reader edits the snippet and watches it run.
    private void assembleInlineLayout(boolean wide) {
        topBar.setCompact(!wide);
        topBar.setMobile(false);
        previewColumn.setCompact(true);
        // A narrow frame drops the device skin, as the mobile shell does: a
        // phone bezel shrunk into half of a short frame leaves no room for the UI.
        previewColumn.setMobile(!wide);

        detach(editorHost);
        detach(previewContainer);
        detach(previewColumn);
        if (previewColumn.getParent() == null) {
            previewContainer.removeAll();
            previewContainer.add(BorderLayout.CENTER, previewColumn);
        }

        SplitPane.Settings splitSettings = new SplitPane.Settings(
                wide ? SplitPane.HORIZONTAL_SPLIT : SplitPane.VERTICAL_SPLIT, "25%", "55%", "75%")
                .showExpandCollapseButtons(false)
                .showDragHandle(false)
                .dividerThicknessMM(0.8f)
                .dividerUIID("PlaygroundSplitDivider");
        bodyContainer.add(BorderLayout.CENTER, new SplitPane(splitSettings, editorHost, previewContainer));
        attachEditorsToHost();
    }

    private void assembleMobileLayout() {
        topBar.setCompact(true);
        topBar.setMobile(true);
        previewColumn.setCompact(true);
        previewColumn.setMobile(true);

        detach(mobileTopTabs);
        detach(bottomNav);
        detach(editorHost);
        detach(previewContainer);
        detach(previewColumn);

        bottomNav.setPreferredH(Display.getInstance().convertToPixels(12f));

        if (previewColumn.getParent() == null) {
            previewContainer.removeAll();
            previewContainer.add(BorderLayout.CENTER, previewColumn);
        }

        Container stack = new Container(BoxLayout.y());
        stack.getAllStyles().setBgTransparency(0);
        stack.add(mobileTopTabs);

        Container tabContent = new Container(new BorderLayout());
        tabContent.getAllStyles().setBgTransparency(0);
        tabContent.putClientProperty("mobileTabContent", Boolean.TRUE);

        Container mobileLayout = new Container(new BorderLayout());
        mobileLayout.getAllStyles().setBgTransparency(0);
        mobileLayout.add(BorderLayout.NORTH, stack);
        mobileLayout.add(BorderLayout.CENTER, tabContent);
        mobileLayout.add(BorderLayout.SOUTH, bottomNav);

        bodyContainer.add(BorderLayout.CENTER, mobileLayout);

        refreshMobileTabContent();
    }

    private void refreshMobileTabContent() {
        Container tabContent = findMobileTabContent(bodyContainer);
        if (tabContent == null) {
            return;
        }
        tabContent.removeAll();

        // If a bottom-nav panel is active, it replaces the tab content while
        // the top bar + bottom nav stay in place. Tapping the panel's close
        // button (or tapping the same nav item again) clears the activity and
        // restores the tab content. Samples / Inspector / History all behave
        // the same way - the richer "bottom sheet" variant is reserved for
        // later, but this keeps the mobile flow functional.
        Component mobilePanel = mobilePanelFor(currentActivity);
        if (mobilePanel != null) {
            safeAddCenter(tabContent, mobilePanel);
            if (tabContent.getComponentForm() != null) {
                tabContent.revalidate();
            }
            return;
        }

        switch (currentMobileTab) {
            case MOBILE_TAB_CSS:
                currentMode = PlaygroundTopBar.MODE_CSS;
                attachEditorsToHost();
                safeAddCenter(tabContent, editorHost);
                break;
            case MOBILE_TAB_PREVIEW:
                if (previewColumn.getParent() != previewContainer) {
                    detach(previewColumn);
                    previewContainer.removeAll();
                    previewContainer.add(BorderLayout.CENTER, previewColumn);
                }
                safeAddCenter(tabContent, previewContainer);
                break;
            default:
                currentMode = PlaygroundTopBar.MODE_CODE;
                attachEditorsToHost();
                safeAddCenter(tabContent, editorHost);
                break;
        }
        if (tabContent.getComponentForm() != null) {
            tabContent.revalidate();
        }
    }

    private Container findMobileTabContent(Container root) {
        if (root == null) {
            return null;
        }
        Object flag = root.getClientProperty("mobileTabContent");
        if (Boolean.TRUE.equals(flag)) {
            return root;
        }
        for (int i = 0; i < root.getComponentCount(); i++) {
            Component c = root.getComponentAt(i);
            if (c instanceof Container) {
                Container found = findMobileTabContent((Container) c);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void attachEditorsToHost() {
        Component active = PlaygroundTopBar.MODE_CSS.equals(currentMode) ? cssEditor.getComponent() : editor.getComponent();
        Component other = PlaygroundTopBar.MODE_CSS.equals(currentMode) ? editor.getComponent() : cssEditor.getComponent();
        editorHost.removeAll();
        detach(active);
        detach(other);
        editorHost.add(BorderLayout.CENTER, active);
        if (editorHost.getComponentForm() != null) {
            editorHost.revalidate();
        }
    }

    private void handlePropertyChanged(Component component) {
        if (component == null) {
            return;
        }
        Container parent = component.getParent();
        if (parent != null) {
            parent.revalidate();
        } else {
            component.repaint();
        }
        persistCurrentState();
    }

    private void handleSourceChanged(String source, int version) {
        currentScript = source == null ? "" : source;
        persistCurrentState();
        scheduleHistorySnapshot();
        scheduleAutoRun();
    }

    private void handleCssChanged(String source, int version) {
        currentCss = source == null ? "" : source;
        persistCurrentState();
        applyCurrentCss();
    }

    private void handleActivitySelected(String key) {
        if (inlineMode) {
            return;
        }
        currentActivity = key == null ? PlaygroundActivityBar.NONE : key;
        if (activityBar != null) {
            activityBar.setActive(currentActivity);
        }
        PlaygroundStateStore.savePanel(currentActivity);
        applyActivity(currentActivity);
        refreshBottomNav();
    }

    private Component mobilePanelFor(String key) {
        if (PANEL_SAMPLES.equals(key)) {
            return samplesPanel.getComponent();
        }
        if (PANEL_HISTORY.equals(key)) {
            historyPanel.setEntries(PlaygroundStateStore.loadHistory());
            return historyPanel.getComponent();
        }
        if (PANEL_INSPECTOR.equals(key)) {
            return inspectorWrapper;
        }
        return null;
    }

    private boolean isMobileLayout() {
        return lastLayout == LAYOUT_MOBILE;
    }

    private void applyActivity(String key) {
        if (isMobileLayout()) {
            // Mobile: bottom nav swaps the tab content with the selected
            // panel. No left/right slot involvement.
            detach(samplesPanel.getComponent());
            detach(historyPanel.getComponent());
            detach(inspectorWrapper);
            refreshMobileTabContent();
            return;
        }
        if (leftSidePanelSlot == null || rightSidePanelSlot == null) {
            return;
        }
        leftSidePanelSlot.removeAll();
        rightSidePanelSlot.removeAll();

        if (PANEL_SAMPLES.equals(key)) {
            safeAddCenter(leftSidePanelSlot, samplesPanel.getComponent());
        } else if (PANEL_HISTORY.equals(key)) {
            historyPanel.setEntries(PlaygroundStateStore.loadHistory());
            safeAddCenter(leftSidePanelSlot, historyPanel.getComponent());
        } else if (PANEL_INSPECTOR.equals(key)) {
            safeAddCenter(rightSidePanelSlot, inspectorWrapper);
        }

        // Empty Containers naturally collapse to ~0 preferred size so adjacent
        // slots (editorHost, previewContainer) fill the remaining space on their own.
        // Animate the shared ancestor (center) when the form is displayed -- this
        // is the BorderLayout that hosts both slots plus the SplitPane, so the
        // animation captures the layout transition as a single coordinated pass.
        // Do NOT call revalidate() here: animateLayout captures current positions,
        // applies the new layout, and interpolates between them, and a preceding
        // revalidate would skip the animation by snapping to the final layout.
        Form current = Display.getInstance().getCurrent();
        boolean formShowing = appForm != null && current == appForm;
        Container animationRoot = leftSidePanelSlot.getParent();
        if (formShowing && animationRoot != null) {
            animationRoot.animateLayout(220);
        }
    }

    private void handleSampleSelected(PlaygroundExamples.Sample sample) {
        openScript(sample.in(language), language);
    }

    private void handleHistorySelected(PlaygroundStateStore.HistoryEntry entry) {
        openScript(entry.script, entry.language);
    }

    /// Opens a script the reader picked. On a phone the panel it was picked from covers
    /// the editor, so it closes.
    private void openScript(String script, PlaygroundLanguage scriptLanguage) {
        recordHistory();
        applyLanguage(scriptLanguage);
        if (isMobileLayout()) {
            handleActivitySelected(PlaygroundActivityBar.NONE);
        }
        setScript(script, true);
    }

    /// The other language, with the same sample when the source is one unedited, else
    /// with what was last written in it.
    private void switchLanguage(PlaygroundLanguage selected) {
        if (selected == language) {
            return;
        }
        recordHistory();
        persistCurrentState();
        String script = PlaygroundStateStore.scriptAfterSwitch(currentScript, language, selected);
        applyLanguage(selected);
        setScript(script, true);
    }

    private void applyLanguage(PlaygroundLanguage selected) {
        if (selected == language) {
            return;
        }
        language = selected;
        if (!inlineMode) {
            PlaygroundStateStore.saveLanguage(selected);
        }
        topBar.setLanguage(selected);
        samplesPanel.setLanguage(selected);
        editor.setLanguage(selected);
    }

    private void switchMode(String mode) {
        applyMode(mode, true);
    }

    private void applyMode(String mode, boolean userInitiated) {
        if (mode == null) {
            mode = PlaygroundTopBar.MODE_CODE;
        }
        currentMode = mode;
        if (topBar != null) {
            topBar.setMode(mode);
        }
        if (!inlineMode) {
            PlaygroundStateStore.saveMode(mode);
        }
        attachEditorsToHost();
        if (userInitiated) {
            refreshMobileTabContent();
        }
    }

    private void runScript(Form form) {
        UITimer.timer(1, false, form, () -> executeRunScript(form));
    }

    private void executeRunScript(Form form) {
        if (language == PlaygroundLanguage.PYTHON && !PlaygroundPython.isLoaded()) {
            topBar.showBusy("Loading Python");
            final int ticket = ++pythonLoadSequence;
            PlaygroundPython.load(appForm, error -> {
                // Edits and samples picked while it loads each ask for a run; the last one gets
                // it. A program in Java, picked meanwhile, has run already.
                if (ticket != pythonLoadSequence || language != PlaygroundLanguage.PYTHON) {
                    return;
                }
                if (error == null) {
                    executeRunScript(form);
                } else {
                    showRunResult(new PlaygroundRunner.RunResult(null,
                            errorAtStart(error), new ArrayList<PlaygroundRunner.InlineMessage>()),
                            errorMessage(error));
                }
            });
            return;
        }
        CN.callSerially(() -> {
            List<PlaygroundRunner.InlineMessage> loggedMessages = new ArrayList<>();
            // Lambdas wired up by the previous run may still be holding
            // references to widgets we just replaced; clear their stale
            // error trail before this run so the panel doesn't show
            // failures from a script that is no longer on screen.
            currentRuntimeErrors.clear();
            PlaygroundContext context = new PlaygroundContext(
                    form,
                    // The program's own: it may answer it, and the stage cannot go inside itself.
                    new Container(new BorderLayout()),
                    theme,
                    message -> {
                        PlaygroundRunner.InlineMessage m = new PlaygroundRunner.InlineMessage(0, message, "info");
                        if (currentRunLog == loggedMessages) {
                            loggedMessages.add(m);
                        } else {
                            showLateMessage(m, loggedMessages);
                        }
                    },
                    this::reportLambdaRuntimeError
            );
            // A form the code shows later (a button that opens a second screen) becomes the preview.
            context.setFormShownListener(shown -> CN.callSerially(() -> {
                replacePreview(shown);
                topBar.showLive();
                previewColumn.setStale(false);
            }));
            installListenerErrorReporting();

            currentRunLog = loggedMessages;
            latestRunLog = loggedMessages;
            PlaygroundRunner.RunResult result;
            try {
                result = runner.run(currentScript, language, context);
            } finally {
                currentRunLog = null;
            }
            showRunResult(result, loggedMessages);
        });
    }

    private static List<PlaygroundRunner.Diagnostic> errorAtStart(String message) {
        List<PlaygroundRunner.Diagnostic> out = new ArrayList<>();
        out.add(new PlaygroundRunner.Diagnostic(1, 1, 1, 2, message, "error"));
        return out;
    }

    private static List<PlaygroundRunner.InlineMessage> errorMessage(String message) {
        List<PlaygroundRunner.InlineMessage> out = new ArrayList<>();
        out.add(new PlaygroundRunner.InlineMessage(0, message, "error"));
        return out;
    }

    /// Something the program logged after its run: a listener or a timer. A program that
    /// is no longer on screen says nothing.
    private void showLateMessage(PlaygroundRunner.InlineMessage message, List<PlaygroundRunner.InlineMessage> run) {
        if (run != latestRunLog) {
            return;
        }
        currentMessages.add(message);
        if (currentMessages.size() > MAX_MESSAGES) {
            currentMessages.remove(0);
        }
        if (lateMessagesQueued) {
            return;
        }
        // One refresh for everything an event printed.
        lateMessagesQueued = true;
        UITimer.timer(80, false, appForm, () -> {
            lateMessagesQueued = false;
            editor.setInlineMessages(currentMessages);
        });
    }

    private void showRunResult(PlaygroundRunner.RunResult result, List<PlaygroundRunner.InlineMessage> logged) {
        currentMessages = new ArrayList<>(logged);
        currentMessages.addAll(result.getMessages());

        boolean hasErrors = false;
        List<PlaygroundRunner.Diagnostic> diagnostics = result.getDiagnostics();
        for (int i = 0; i < diagnostics.size(); i++) {
            if ("error".equalsIgnoreCase(diagnostics.get(i).severity)) {
                hasErrors = true;
                break;
            }
        }

        if (hasErrors) {
            topBar.showFailed();
            previewColumn.setStale(true);
        } else {
            topBar.showLive();
            previewColumn.setStale(false);
            replacePreview(result.getComponent());
        }

        editor.setMarkers(diagnostics);
        editor.setInlineMessages(currentMessages);
        List<String> visibleUiids = PlaygroundCssSupport.collectVisibleUiids(previewColumn.getContentHost());
        editor.setUiidCompletions(visibleUiids);
        cssEditor.setUiidCompletions(visibleUiids);
        applyCurrentCss();
        persistCurrentState();
        if (inlineMode) {
            notifyInlineResult(hasErrors, diagnostics);
        }
    }

    private void notifyInlineResult(boolean hasErrors, List<PlaygroundRunner.Diagnostic> diagnostics) {
        if (websiteThemeNative == null || !websiteThemeNative.isSupported()) {
            return;
        }
        String summary = "";
        if (hasErrors) {
            for (int i = 0; i < diagnostics.size(); i++) {
                PlaygroundRunner.Diagnostic d = diagnostics.get(i);
                if ("error".equalsIgnoreCase(d.severity)) {
                    summary = d.line + ": " + d.message;
                    break;
                }
            }
        }
        String url = currentSourceUrl();
        websiteThemeNative.notifyInlineResult(!hasErrors, summary, url == null ? "" : url);
    }

    /// Polled with the website theme: a snippet the host page asked this frame to
    /// show instead of the current one.
    private void pollInlineCode() {
        if (!inlineMode || websiteThemeNative == null || !websiteThemeNative.isSupported()) {
            return;
        }
        String code = websiteThemeNative.takeInlineCode();
        if (code != null) {
            inlineOriginalScript = code;
            // A different snippet: the last one's UI must not linger under a
            // "Preview paused" chip if this one does not compile.
            replacePreview(null);
            setScript(code, true);
        }
    }

    private boolean listenerErrorReportingInstalled;

    /**
     * Exceptions thrown by user code after the run -- a listener firing on a tap,
     * a timer -- reach the EDT's error handler. Report them like a failed run
     * (once each) instead of letting the default handler pop a dialog over the
     * Playground.
     */
    private void installListenerErrorReporting() {
        if (listenerErrorReportingInstalled) {
            return;
        }
        listenerErrorReportingInstalled = true;
        Display.getInstance().addEdtErrorHandler(evt -> {
            Object source = evt.getSource();
            if (source instanceof Throwable && PlaygroundContext.getActive() != null) {
                Throwable t = (Throwable) source;
                reportLambdaRuntimeError(PlaygroundRunner.describe(t), t);
                evt.consume();
            }
        });
    }

    /** Receives runtime errors raised by user code after a script's initial
     * run -- typically a listener that throws when the event fires. The
     * EDT would otherwise swallow these silently, leaving the user with
     * a UI that no longer reacts. We surface each unique error as an
     * inline editor message and flip the top bar to its failed state. */
    private void reportLambdaRuntimeError(String message, Throwable cause) {
        if (message == null || message.isEmpty()) {
            return;
        }
        // Read now: the next event may raise another.
        final int line = PlaygroundPythonLine.of(cause);
        CN.callSerially(() -> {
            // Dedup so a listener that keeps firing (e.g. text-field
            // keystrokes) doesn't append the same message dozens of times.
            for (int i = 0; i < currentRuntimeErrors.size(); i++) {
                if (message.equals(currentRuntimeErrors.get(i).text)) {
                    return;
                }
            }
            PlaygroundRunner.InlineMessage entry =
                    new PlaygroundRunner.InlineMessage(line, "Runtime error: " + message, "error");
            currentRuntimeErrors.add(entry);
            currentMessages.add(entry);
            if (editor != null) {
                editor.setInlineMessages(currentMessages);
            }
            if (topBar != null) {
                topBar.showFailed();
            }
            if (previewColumn != null) {
                previewColumn.setStale(true);
            }
        });
    }

    private void replacePreview(Component component) {
        if (component == null) {
            previewColumn.setPreview(null);
            inspector.setPreviewRoot(null);
            return;
        }

        detachForPreview(component);
        markEmbeddedPreviewRoles(component);
        applyWebsiteTheme(component, websiteDarkMode);

        // The 3D/WebGL surface (RenderView/GameView) renders as an ordinary
        // in-order component: it keeps an offscreen GL canvas and blits it into
        // the display during paint(), so it stays nested in the preview form --
        // inside the device bezel and correctly layered with the rest of the UI.
        // (It used to be re-hosted into a stage overlay so its DOM-overlay peer
        // would initialise; that's no longer needed and pulled it out of the bezel.)
        previewColumn.setPreview(component);
        // Feed the Inspector the user's script result directly rather than the
        // preview wrapper chain (stage / bezel / screen / mask) - otherwise the
        // tree's root shows inspector-internal skin chrome rather than the
        // user's actual root Component.
        inspector.setPreviewRoot(component);
    }

    private void detachForPreview(Component component) {
        Container parent = component.getParent();
        if (parent != null) {
            parent.removeComponent(component);
        }
    }

    private void markEmbeddedPreviewRoles(Component component) {
        if (component instanceof Form) {
            component.putClientProperty(THEME_ROLE, ROLE_EMBEDDED_FORM);
            Form f = (Form) component;
            if (f.getTitleArea() != null) {
                f.getTitleArea().putClientProperty(THEME_ROLE, ROLE_EMBEDDED_TITLE_AREA);
            }
        }
        if (component instanceof Container) {
            Container cnt = (Container) component;
            for (int i = 0; i < cnt.getComponentCount(); i++) {
                markEmbeddedPreviewRoles(cnt.getComponentAt(i));
            }
        }
    }

    private boolean isInlineRequested() {
        String href = browserHref();
        return href != null && "inline".equals(queryParam(href, "mode"));
    }

    private String resolveInitialScript() {
        String sharedScript = scriptFromUrl();
        if (inlineMode) {
            return sharedScript == null ? "" : sharedScript;
        }
        if (sharedScript != null) {
            String draft = PlaygroundStateStore.loadCurrentScript(language);
            if (!draft.equals(sharedScript) && PlaygroundExamples.findByScript(draft, language) == null) {
                PlaygroundStateStore.pushHistory(draft, language);
            }
            PlaygroundStateStore.saveCurrentState(language, sharedScript, resolveInitialCss(), PlaygroundStateStore.loadCurrentOutput());
            return sharedScript;
        }
        return PlaygroundStateStore.loadCurrentScript(language);
    }

    /// A link names its language; one that carries code without naming any is Java, as
    /// every link was before there was a choice.
    private PlaygroundLanguage resolveInitialLanguage() {
        String href = browserHref();
        String lang = href == null ? null : queryParam(href, "lang");
        PlaygroundExamples.Sample sample = href == null || queryParam(href, "code") != null ? null
                : PlaygroundExamples.findBySlug(queryParam(href, "sample"));
        if (lang != null) {
            PlaygroundLanguage asked = PlaygroundLanguage.of(lang);
            if (sample != null && sample.in(asked) == null) {
                // It exists in the other language alone.
                return asked == PlaygroundLanguage.PYTHON ? PlaygroundLanguage.JAVA : PlaygroundLanguage.PYTHON;
            }
            // The site's own language links; one that opens somebody's code decides for that code alone.
            if (!inlineMode && queryParam(href, "code") == null && queryParam(href, "sample") == null) {
                PlaygroundStateStore.saveLanguage(asked);
            }
            return asked;
        }
        if (inlineMode || href != null && (queryParam(href, "code") != null || queryParam(href, "sample") != null)) {
            return sample != null && sample.script == null ? PlaygroundLanguage.PYTHON : PlaygroundLanguage.JAVA;
        }
        // The website's language setting is where a visitor starts; a choice made here stays.
        return PlaygroundStateStore.loadLanguage(href == null ? null : queryParam(href, "track"));
    }

    /// Resolves the host-page URL. ``CN.getProperty("browser.window.location.href")``
    /// is unreliable on the JavaScript port (the call devirtualises past
    /// ``HTML5Implementation.getProperty`` so deep-link params are never seen), so
    /// we go through the ``WebsiteThemeNative`` bridge when it's available and only
    /// fall back to the portable property when it isn't (other ports / off-browser).
    private String browserHref() {
        try {
            WebsiteThemeNative nt = websiteThemeNative;
            if (nt == null) {
                nt = NativeLookup.create(WebsiteThemeNative.class);
            }
            if (nt != null && nt.isSupported()) {
                String h = nt.locationHref();
                if (h != null && !h.isEmpty()) {
                    return h;
                }
            }
        } catch (Throwable ignored) {
            // Native bridge unavailable -- fall back to the portable property.
        }
        return CN.getProperty("browser.window.location.href", null);
    }

    private String resolveInitialCss() {
        String sharedCss = cssFromUrl();
        if (inlineMode) {
            return sharedCss == null ? "" : sharedCss;
        }
        return sharedCss == null ? PlaygroundStateStore.loadCurrentCss() : sharedCss;
    }

    private String scriptFromUrl() {
        String href = browserHref();
        if (href == null || href.isEmpty()) {
            return null;
        }

        String code = queryParam(href, "code");
        if (code != null && !code.isEmpty()) {
            String decoded = decodeSharedScript(code);
            if (decoded != null && !decoded.trim().isEmpty()) {
                return decoded;
            }
        }

        String sample = queryParam(href, "sample");
        PlaygroundExamples.Sample found = PlaygroundExamples.findBySlug(sample);
        return found == null ? null : found.in(language);
    }

    private String cssFromUrl() {
        String href = browserHref();
        if (href == null || href.isEmpty()) {
            return null;
        }

        String css = queryParam(href, "css");
        if (css != null && !css.isEmpty()) {
            String decoded = decodeSharedScript(css);
            if (decoded != null && !decoded.trim().isEmpty()) {
                return decoded;
            }
        }
        return null;
    }

    private String queryParam(String href, String name) {
        int queryStart = href.indexOf('?');
        if (queryStart < 0 || queryStart == href.length() - 1) {
            return null;
        }

        String query = href.substring(queryStart + 1);
        int hash = query.indexOf('#');
        if (hash >= 0) {
            query = query.substring(0, hash);
        }

        String prefix = name + "=";
        String[] pairs = Util.split(query, "&");
        for (String pair : pairs) {
            if (pair.startsWith(prefix)) {
                return pair.substring(prefix.length());
            }
        }
        return null;
    }

    private String decodeSharedScript(String encoded) {
        try {
            String normalized = encoded.replace('-', '+').replace('_', '/');
            int pad = normalized.length() % 4;
            if (pad > 0) {
                normalized = normalized + "====".substring(pad);
            }
            byte[] data = Base64.decode(normalized.getBytes("UTF-8"));
            return new String(data, "UTF-8");
        } catch (Exception ex) {
            return null;
        }
    }

    private void copyCurrentSourceUrl() {
        String url = currentSourceUrl();
        if (url != null) {
            Display.getInstance().copyToClipboard(url);
            ToastBar.showInfoMessage("Link copied. It carries your code, so anyone can open it.");
        }
    }

    /// This Playground's URL carrying the current script and CSS, without the
    /// query (``mode=inline`` among it) the frame was opened with.
    private String currentSourceUrl() {
        String base = browserHref();
        if (base == null || base.isEmpty()) {
            return null;
        }

        int query = base.indexOf('?');
        if (query >= 0) {
            base = base.substring(0, query);
        }
        int hash = base.indexOf('#');
        if (hash >= 0) {
            base = base.substring(0, hash);
        }

        // The page around the app, with the site's header and loading screen, not the bare app.
        int app = base.indexOf("/playground-app/");
        if (app >= 0) {
            base = base.substring(0, app) + "/playground/";
        }

        String encoded = encodeSharedScript(currentScript);
        if (encoded.isEmpty()) {
            return null;
        }

        StringBuilder shareUrl = new StringBuilder(base).append('?');
        if (language != PlaygroundLanguage.JAVA) {
            shareUrl.append("lang=").append(language.id).append('&');
        }
        shareUrl.append("code=").append(encoded);
        if (currentCss != null && !currentCss.isEmpty()) {
            String encodedCss = encodeSharedScript(currentCss);
            shareUrl.append("&css=").append(encodedCss);
        }
        return shareUrl.toString();
    }

    private String encodeSharedScript(String script) {
        if (script == null || script.isEmpty()) {
            return "";
        }
        try {
            String encoded = Base64.encodeNoNewline(script.getBytes("UTF-8"))
                    .replace('+', '-')
                    .replace('/', '_');
            while (encoded.endsWith("=")) {
                encoded = encoded.substring(0, encoded.length() - 1);
            }
            return encoded;
        } catch (UnsupportedEncodingException ex) {
            return "";
        }
    }

    private void setScript(String script, boolean runNow) {
        currentScript = script == null ? "" : script;
        if (editor != null) {
            editor.setSource(currentScript);
        }
        applyMode(PlaygroundTopBar.MODE_CODE, true);
        persistCurrentState();
        if (runNow && appForm != null) {
            runScript(appForm);
        }
    }

    private void applyCurrentCss() {
        if (appForm == null) {
            return;
        }
        restoreThemeDefaults();
        List<PlaygroundRunner.Diagnostic> diagnostics = new ArrayList<PlaygroundRunner.Diagnostic>();
        List<PlaygroundRunner.InlineMessage> messages = new ArrayList<PlaygroundRunner.InlineMessage>();
        try {
            applyCssToPreview(appForm, currentCss);
            if (currentCss != null && currentCss.trim().length() > 0) {
                messages.add(new PlaygroundRunner.InlineMessage(0, "Custom CSS applied.", "success"));
            }
        } catch (RuntimeException ex) {
            String error = ex.getMessage() == null ? "Invalid CSS" : ex.getMessage();
            diagnostics.add(new PlaygroundRunner.Diagnostic(1, 1, 1, 2, error, "error"));
            messages.add(new PlaygroundRunner.InlineMessage(1, error, "error"));
        }
        currentCssMessages = messages;
        cssEditor.setMarkers(diagnostics);
        cssEditor.setInlineMessages(messages);
        // Refresh only the user's preview content. Walking the bezel/screen/mask would
        // wipe programmatic borders that have no theme.css counterpart.
        if (previewColumn != null) {
            previewColumn.refreshPreviewTheme();
        }
    }

    private void restoreThemeDefaults() {
        if (theme == null) {
            return;
        }
        String[] names = theme.getThemeResourceNames();
        if (names == null || names.length == 0) {
            return;
        }
        Hashtable baseTheme = theme.getTheme(names[0]);
        if (baseTheme != null) {
            UIManager.getInstance().setThemeProps(baseTheme);
        }
        if (PlaygroundPreviewColumn.DEVICE_PIXEL.equals(activeDeviceThemeKey)) {
            layerAndroidTheme();
        } else {
            // iPhone AND no-skin both default to iOS base theme - no-skin just
            // means "don't render a bezel", not "don't theme the content".
            layerIosTheme();
        }
        // Re-pin InteractionDialog mode after every theme reload. The static
        // flag is sticky once `setDefaultInteractionDialogMode` has been
        // called, but the native iOS / Android overlays we just layered carry
        // their own `defaultInteractionDialogModeBool` theme constants and a
        // future CN1 framework revision could legitimately re-read them on
        // theme reload. A modal Dialog in the preview would replace the
        // editor chrome itself, so we keep the default explicitly true.
        Dialog.setDefaultInteractionDialogMode(true);
    }

    /// Switches the preview's native theme (iOS Modern vs Android Material).
    /// Returns true when the device actually changed so the caller can rebuild
    /// the preview tree - see the device-toggle listener. A no-op returns false.
    private boolean applyDeviceTheme(String device) {
        if (device == null) {
            device = PlaygroundPreviewColumn.DEVICE_IPHONE;
        }
        if (device.equals(activeDeviceThemeKey)) {
            return false;
        }
        activeDeviceThemeKey = device;
        restoreThemeDefaults();
        applyCurrentCss();
        // Only refresh the user's preview content subtree. refreshTheme() walks by UIID
        // and would overwrite the bezel's programmatic RoundRectBorder and the
        // corner-mask overlay's transparent background since those UIIDs have no
        // matching declarations in theme.css.
        if (previewColumn != null) {
            previewColumn.refreshPreviewTheme();
        }
        return true;
    }

    private void layerAndroidTheme() {
        if (androidTheme == null) {
            try {
                androidTheme = Resources.openLayered("/AndroidMaterialTheme");
            } catch (java.io.IOException ex) {
                Log.p("Android Material theme unavailable: " + ex);
                return;
            }
        }
        applyThemeOverlay(androidTheme);
    }

    /// Layers the iOS Modern (liquid-glass) native theme on top of the
    /// playground base so the iPhone preview matches what a generated
    /// project will render at runtime.
    private void layerIosTheme() {
        if (iosTheme == null) {
            try {
                iosTheme = Resources.openLayered("/iOSModern27Theme");
            } catch (java.io.IOException ex) {
                Log.p("iOS Modern theme unavailable: " + ex);
                return;
            }
        }
        applyThemeOverlay(iosTheme);
    }

    private void applyThemeOverlay(Resources res) {
        if (res == null) {
            return;
        }
        String[] names = res.getThemeResourceNames();
        if (names == null || names.length == 0) {
            return;
        }
        Hashtable props = res.getTheme(names[0]);
        if (props != null && !props.isEmpty()) {
            UIManager.getInstance().addThemeProps(forwardCompatTitleAreaDerive(props));
        }
    }

    /// Forward-compatible patch for the `TitleArea` <-> `Toolbar` derive
    /// cycle that the modern themes hit on older CN1 frameworks.
    ///
    /// `UIManager.resetThemeProps` in CN1 builds shipped before the
    /// rebuild-themes work unconditionally installs `Toolbar.derive=TitleArea`
    /// as a legacy default. The modern iOS / Material themes flip the
    /// relationship the other way (`TitleArea.derive=Toolbar`) and the
    /// pairing makes `createStyle` recurse - the playground freezes at boot
    /// with `Error creating style TitleArea` in the console.
    ///
    /// We can't change UIManager itself in the deployed playground (it's
    /// pinned to the published `cn1.version`), so we patch the theme props
    /// before they reach `addThemeProps`: when the modern overlay declares
    /// `TitleArea.derive=Toolbar`, we explicitly point `Toolbar.derive` at
    /// `Component`. That overrides the legacy default with a target that
    /// can't ever cycle back to TitleArea, and Toolbar's own explicit
    /// properties (bgColor, padding, ...) still win during style resolution
    /// so the visual outcome is unchanged.
    ///
    /// Forward-compat: when the framework's own `breakTitleAreaToolbarDeriveCycle`
    /// post-build cleanup ships in a future CN1 release, this preview-side
    /// patch keeps applying without conflict - the framework only removes
    /// `Toolbar.derive` when its value is exactly `TitleArea`, while we set
    /// it to `Component`. The patch becomes harmless duplication.
    private static Hashtable forwardCompatTitleAreaDerive(Hashtable props) {
        if (!"Toolbar".equals(props.get("TitleArea.derive"))) {
            return props;
        }
        // Defensive copy so we don't mutate the cached Resources theme map.
        Hashtable patched = new Hashtable();
        java.util.Enumeration e = props.keys();
        while (e.hasMoreElements()) {
            Object k = e.nextElement();
            patched.put(k, props.get(k));
        }
        patched.put("Toolbar.derive", "Component");
        patched.put("Toolbar.sel#derive", "Component.sel");
        patched.put("Toolbar.press#derive", "Component.press");
        patched.put("Toolbar.dis#derive", "Component.dis");
        return patched;
    }

    private void applyCssToPreview(Form form, String css) {
        String normalized = PlaygroundCssSupport.normalizeCustomCss(css);
        if (normalized.length() == 0) {
            return;
        }
        String wrappedCss = "\n/* Playground custom CSS */\n" + normalized + "\n";
        CSSThemeCompiler compiler = new CSSThemeCompiler();
        MutableResource resource = new MutableResource();
        compiler.compile(wrappedCss, resource, "PlaygroundCustomTheme");
        Hashtable customTheme = resource.getTheme("PlaygroundCustomTheme");
        if (customTheme != null && !customTheme.isEmpty()) {
            UIManager.getInstance().addThemeProps(customTheme);
            if (previewColumn != null) {
                previewColumn.refreshPreviewTheme();
            }
        }
    }

    private void persistCurrentState() {
        if (inlineMode) {
            return;
        }
        PlaygroundStateStore.saveCurrentState(language, currentScript, currentCss, joinMessages(currentMessages, currentCssMessages));
    }

    private String joinMessages(List<PlaygroundRunner.InlineMessage> scriptMessages, List<PlaygroundRunner.InlineMessage> cssMessages) {
        List<PlaygroundRunner.InlineMessage> messages = new ArrayList<PlaygroundRunner.InlineMessage>();
        if (scriptMessages != null) {
            messages.addAll(scriptMessages);
        }
        if (cssMessages != null) {
            messages.addAll(cssMessages);
        }
        if (messages.isEmpty()) {
            return "";
        }

        StringBuilder out = new StringBuilder();
        for (int i = 0; i < messages.size(); i++) {
            if (i > 0) {
                out.append('\n');
            }
            out.append(messages.get(i).text);
        }
        return out.toString();
    }

    private void scheduleHistorySnapshot() {
        if (appForm == null || inlineMode) {
            return;
        }
        final int snapshot = ++historySequence;
        historyPending = true;
        UITimer.timer(2000, false, appForm, () -> {
            if (snapshot == historySequence) {
                recordHistory();
            }
        });
    }

    /// Records the edit still waiting for its pause in typing. Called before another
    /// program takes its place, too.
    private void recordHistory() {
        // A draft from an earlier visit may have been left before its pause.
        if (inlineMode || !historyPending && (currentScript.trim().length() == 0
                || PlaygroundExamples.findByScript(currentScript, language) != null)) {
            return;
        }
        historyPending = false;
        List<PlaygroundStateStore.HistoryEntry> updated = PlaygroundStateStore.pushHistory(currentScript, language);
        if (historyPanel != null) {
            historyPanel.setEntries(updated);
        }
    }

    private void scheduleAutoRun() {
        if (appForm == null) {
            return;
        }
        final int runTicket = ++autoRunSequence;
        UITimer.timer(300, false, appForm, () -> {
            if (runTicket == autoRunSequence) {
                runScript(appForm);
            }
        });
    }

    private void initWebsiteThemeSync(Form form) {
        websiteThemeNative = NativeLookup.create(WebsiteThemeNative.class);
        refreshWebsiteTheme(form);
        UITimer.timer(900, true, form, () -> refreshWebsiteTheme(form));
        if (inlineMode) {
            UITimer.timer(250, true, form, this::pollInlineCode);
        }
    }

    private void notifyWebsiteUiReady() {
        if (websiteThemeNative != null && websiteThemeNative.isSupported()) {
            websiteThemeNative.notifyUiReady();
            return;
        }

        BrowserComponent js = CN.getSharedJavascriptContext();
        if (js == null) {
            return;
        }

        js.execute(
                "callback.onSuccess((function(){"
                        + "try {"
                        + "if (window.parent && window.parent !== window && window.parent.postMessage) {"
                        + "window.parent.postMessage({ type: 'cn1-playground-ui-ready' }, '*');"
                        + "}"
                        + "} catch (e) {}"
                        + "return true;"
                        + "})())",
                res -> {}
        );
    }

    private void refreshWebsiteTheme(Form form) {
        if (Display.getInstance().isSimulator()) {
            applyDarkMode(form, DEFAULT_DARK_MODE);
            return;
        }

        if (websiteThemeNative != null && websiteThemeNative.isSupported()) {
            applyDarkMode(form, websiteThemeNative.isDarkMode());
            return;
        }

        BrowserComponent js = CN.getSharedJavascriptContext();
        if (js == null) {
            applyDarkMode(form, websiteDarkMode);
            return;
        }

        js.execute(
                "callback.onSuccess((function(){"
                        + "var dark = false;"
                        + "try {"
                        + "var parentWindow = (window.parent && window.parent !== window) ? window.parent : null;"
                        + "var parentDoc = parentWindow && parentWindow.document ? parentWindow.document : null;"
                        + "var parentBody = parentDoc && parentDoc.body ? parentDoc.body : null;"
                        + "var classes = parentBody && parentBody.classList ? parentBody.classList : null;"
                        + "if (classes) {"
                        + "if (classes.contains('dark') || classes.contains('cn1-playground-dark')) { return 'true'; }"
                        + "if (classes.contains('light') || classes.contains('cn1-playground-light')) { return 'false'; }"
                        + "}"
                        + "if (parentWindow && parentWindow.localStorage) {"
                        + "var pref = parentWindow.localStorage.getItem('pref-theme');"
                        + "if (pref === 'dark') { return 'true'; }"
                        + "if (pref === 'light') { return 'false'; }"
                        + "}"
                        + "var mediaWindow = parentWindow || window;"
                        + "if (mediaWindow.matchMedia) { dark = mediaWindow.matchMedia('(prefers-color-scheme: dark)').matches; }"
                        + "} catch (e) {}"
                        + "if (!dark && window.matchMedia) { dark = window.matchMedia('(prefers-color-scheme: dark)').matches; }"
                        + "return dark ? 'true' : 'false';"
                        + "})())",
                res -> applyDarkMode(form, "true".equals(String.valueOf(res)))
        );
    }

    private void applyDarkMode(Form form, boolean dark) {
        Display.getInstance().setDarkMode(dark);
        if (!websiteThemeInitialized || dark != websiteDarkMode) {
            // The previewed components took their colours when they were created.
            boolean rerun = websiteThemeInitialized;
            websiteDarkMode = dark;
            websiteThemeInitialized = true;

            applyWebsiteTheme(form, dark);

            if (editor != null) {
                editor.applyTheme(dark);
            }
            if (cssEditor != null) {
                cssEditor.applyTheme(dark);
            }
            if (inspector != null) {
                inspector.applyTheme(dark);
            }
            if (topBar != null) {
                topBar.applyTheme(dark);
            }
            if (activityBar != null) {
                activityBar.applyTheme(dark);
            }
            if (samplesPanel != null) {
                samplesPanel.applyTheme(dark);
            }
            if (historyPanel != null) {
                historyPanel.applyTheme(dark);
            }
            if (previewColumn != null) {
                previewColumn.applyTheme(dark);
            }
            if (mobileTopTabs != null) {
                mobileTopTabs.applyTheme(dark);
            }

            if (inspectorWrapper != null) {
                inspectorWrapper.setUIID(dark ? "PlaygroundSidePanelDark" : "PlaygroundSidePanel");
            }
            if (editorHost != null) {
                editorHost.setUIID(dark ? "PlaygroundPanelDark" : "PlaygroundPanel");
            }
            if (previewContainer != null) {
                previewContainer.setUIID(dark ? "PlaygroundPanelDark" : "PlaygroundPanel");
            }
            if (bodyContainer != null) {
                bodyContainer.setUIID(dark ? "PlaygroundBodyDark" : "PlaygroundBody");
            }
            refreshBottomNav();
            form.refreshTheme();
            if (rerun) {
                runScript(form);
            }
        }
    }

    private void applyWebsiteTheme(Component component, boolean dark) {
        if (component == null) {
            return;
        }

        String role = getThemeRole(component);
        String newUiid = themedUiid(resolveBaseUiid(component, role), dark);
        if (newUiid != null && !newUiid.equals(component.getUIID())) {
            component.setUIID(newUiid);
        }

        if (component instanceof Container) {
            Container cnt = (Container) component;
            for (int i = 0; i < cnt.getComponentCount(); i++) {
                applyWebsiteTheme(cnt.getComponentAt(i), dark);
            }
        }
    }

    private String resolveBaseUiid(Component component, String role) {
        if (ROLE_EMBEDDED_FORM.equals(role)) {
            return "PlaygroundEmbeddedForm";
        }
        if (ROLE_EMBEDDED_TITLE_AREA.equals(role)) {
            return "PlaygroundEmbeddedTitleArea";
        }

        String uiid = component.getUIID();
        if (uiid != null && uiid.endsWith("Dark")) {
            return uiid.substring(0, uiid.length() - 4);
        }
        return uiid;
    }

    private String themedUiid(String uiid, boolean dark) {
        if (uiid == null || uiid.isEmpty()) {
            return uiid;
        }

        if (!supportsDarkVariant(uiid)) {
            return uiid;
        }

        if (dark) {
            return uiid.endsWith("Dark") ? uiid : uiid + "Dark";
        }

        return uiid.endsWith("Dark") ? uiid.substring(0, uiid.length() - 4) : uiid;
    }

    private boolean supportsDarkVariant(String uiid) {
        switch (uiid) {
            case "PlaygroundForm":
            case "PlaygroundContent":
            case "PlaygroundBody":
            case "PlaygroundToolbar":
            case "PlaygroundTitle":
            case "PlaygroundTopBar":
            case "PlaygroundAppIcon":
            case "PlaygroundWordmark":
            case "PlaygroundSegment":
            case "PlaygroundSegmentOption":
            case "PlaygroundSegmentOptionSelected":
            case "PlaygroundStatusPill":
            case "PlaygroundStatusPillError":
            case "PlaygroundStatusLabel":
            case "PlaygroundStatusLabelError":
            case "PlaygroundShareButton":
            case "PlaygroundDownloadButton":
            case "PlaygroundActivityBar":
            case "PlaygroundActivityButton":
            case "PlaygroundActivityButtonActive":
            case "PlaygroundSidePanel":
            case "PlaygroundSidePanelHeader":
            case "PlaygroundSidePanelClose":
            case "PlaygroundSearchField":
            case "PlaygroundSampleItem":
            case "PlaygroundSampleItemSelected":
            case "PlaygroundHistoryItem":
            case "PlaygroundHistoryLine1":
            case "PlaygroundHistoryLine2":
            case "PlaygroundPreviewToolbar":
            case "PlaygroundDimensions":
            case "PlaygroundDeviceStage":
            case "PlaygroundNoSkinStage":
            case "PlaygroundDeviceBezel":
            case "PlaygroundDeviceScreen":
            case "PlaygroundStaleChip":
            case "PlaygroundTopTabs":
            case "PlaygroundTopTab":
            case "PlaygroundTopTabSelected":
            case "PlaygroundBottomNav":
            case "PlaygroundConsole":
            case "PlaygroundConsoleIcon":
            case "PlaygroundConsoleIconError":
            case "PlaygroundConsoleText":
            case "PlaygroundConsoleTextError":
            case "PlaygroundBottomNavItem":
            case "PlaygroundBottomNavItemActive":
            case "PlaygroundPanel":
            case "PlaygroundSplitDivider":
            case "PlaygroundPreview":
            case "SideNavigationPanel":
            case "RightSideNavigationPanel":
            case "StatusBarSideMenu":
            case "PlaygroundSideCommand":
            case "PlaygroundSideCommandLine1":
            case "PlaygroundSideCommandLine2":
            case "PlaygroundMenuSection":
            case "PlaygroundMenuSectionTitle":
            case "PlaygroundMenuEmpty":
            case "PlaygroundMenuContainer":
            case "PlaygroundEmbeddedForm":
            case "PlaygroundEmbeddedTitleArea":
            case "PlaygroundInspectorRoot":
            case "PlaygroundInspectorTree":
            case "PlaygroundInspectorProps":
            case "PlaygroundPropName":
            case "PlaygroundPropValue":
            case "PlaygroundPropSmall":
            case "PlaygroundPropUnit":
            case "PlaygroundPropEmpty":
            case "PlaygroundTreeRow":
            case "PlaygroundTreeRowActive":
            case "PlaygroundTreeChevron":
            case "PlaygroundTreeTypeIcon":
            case "PlaygroundTreeType":
            case "PlaygroundTreeTypeActive":
            case "PlaygroundTreeBracket":
            case "PlaygroundTreeBracketActive":
            case "PlaygroundInspectorSection":
            case "PlaygroundInspectorDivider":
            case "PlaygroundInspectorTreeDivider":
            case "PlaygroundFieldRow":
            case "PlaygroundFieldLabel":
            case "PlaygroundFieldInput":
            case "PlaygroundFieldReadOnly":
            case "PlaygroundFieldMicro":
            case "PlaygroundInspectorSwatch":
            case "PlaygroundInspectorSegment":
            case "PlaygroundInspectorSegmentActive":
            case "PlaygroundInspectorSegmentInactive":
            case "PlaygroundInspectorCheckbox":
            case "PlaygroundColorPreview":
            case "PlaygroundInspectorTreeNode":
                return true;
            default:
                return false;
        }
    }

    private String getThemeRole(Component component) {
        Object val = component.getClientProperty(THEME_ROLE);
        return val instanceof String ? (String) val : null;
    }
}
