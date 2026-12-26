/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Codename One in the LICENSE file that accompanied this code.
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
package com.codename1.tools.skindesigner;

import com.codename1.components.SpanLabel;
import com.codename1.components.Switch;
import com.codename1.components.ToastBar;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Log;
import com.codename1.io.Preferences;
import com.codename1.io.Properties;
import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.system.Lifecycle;
import com.codename1.system.NativeLookup;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.ImageIO;
import com.codename1.ui.util.UITimer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.sf.zipme.ZipEntry;
import net.sf.zipme.ZipOutputStream;

/**
 * Wizard-style skin designer.
 *
 * Step 0 — pick a device from {@link DeviceDatabase}.
 * Step 1 — pick a starting source (shape preset, uploaded image, or blank).
 * Step 2 — editor with live preview and a sidebar (Shape / Cutouts / Info).
 * Step 3 — done summary; the .skin file is written and a JS-port download
 *           dialog is triggered.
 */
public class SkinDesigner extends Lifecycle {
    private static final String PREF_STEP = "wiz.step";
    private static final String PREF_DEVICE = "wiz.deviceId";
    private static final String PREF_SOURCE = "wiz.source";
    private static final String PREF_HAS_IMAGE = "wiz.hasImage";
    private static final String IMAGE_STORAGE = "wiz.image.png";

    private static final int STEP_DEVICE = 0;
    private static final int STEP_SOURCE = 1;
    private static final int STEP_EDIT = 2;
    private static final int STEP_DONE = 3;

    private boolean websiteDarkMode;
    private TextField searchField;
    private WebsiteTheme websiteTheme;
    private boolean websiteThemeChecked;
    private Form form;
    private int step;
    private DeviceDatabase.Device device;
    private String source;
    private SkinModel skin = new SkinModel();
    private Image bodyImage;
    private Container bodyHolder;
    private Container header;
    private Label statusName;
    private Label statusSpec;
    private Container stepperRow;
    private Container wizardNav;
    private int layoutColumns;
    private boolean layoutNarrow;
    private String deviceQuery = "";
    private String deviceFilter = "all";

    /** Containers that should swap their UIID to {@code <uiid>Hover} while
     *  the cursor is over them. Empty on touch-only platforms (no hover). */
    private final List<Container> hoverCards = new ArrayList<>();
    private Container hoveredCard;

    @Override
    public void runApp() {
        CN.setProperty("platformHint.javascript.beforeUnloadMessage", null);
        websiteDarkMode = readWebsiteTheme();
        Display.getInstance().setDarkMode(websiteDarkMode);

        // Subclass so we can intercept hover events at the form level. CN1
        // doesn't have a CSS :hover state, and overriding pointerHover on a
        // child is unreliable when an overlay Button sits on top (the
        // overlay swallows the hover dispatch). Walking a registry on each
        // hover event lets us toggle the wrapper's UIID precisely once when
        // crossing card boundaries.
        form = new Form("Skin Designer", new BorderLayout()) {
            @Override
            public void pointerHover(int[] x, int[] y) {
                super.pointerHover(x, y);
                if (x != null && x.length > 0 && y != null && y.length > 0) {
                    updateHoverState(x[0], y[0]);
                }
            }
        };
        form.setUIID("SkinDesignerForm");
        form.setTitle("");
        form.getContentPane().setUIID("SkinDesignerBody");
        // The Form's default Toolbar otherwise sits above our custom topbar
        // showing an empty title strip — hide it so the topbar is the only
        // header.
        form.getToolbar().setHidden(true);

        loadState();

        header = new Container(new BorderLayout());
        header.setUIID("SkinDesignerTopbar");
        rebuildHeader();
        bodyHolder = new Container(new BorderLayout());
        bodyHolder.setUIID("SkinDesignerBody");

        form.add(BorderLayout.NORTH, header);
        form.add(BorderLayout.CENTER, bodyHolder);

        renderStep();
        // Turning a phone or dragging a window edge changes how many cards fit in a
        // row and whether there is room for two panes.
        layoutColumns = gridColumns();
        layoutNarrow = isNarrow();
        form.addSizeChangedListener(e -> {
            if (layoutColumns != gridColumns() || layoutNarrow != isNarrow()) {
                layoutColumns = gridColumns();
                layoutNarrow = isNarrow();
                rebuildHeader();
                renderStep();
            } else if (layoutNarrow && step == STEP_EDIT && editorSidebar != null) {
                editorSidebar.setPreferredH(sidebarHeight());
                form.revalidateLater();
            }
        });
        form.addShowListener(e -> notifyUiReady());
        form.show();

        // Follows the website's theme switch: the page around the app says which one is on.
        // An idle session was measured at this rate: neither side's heap grows.
        UITimer.timer(1000, true, form, () -> {
            boolean dark = readWebsiteTheme();
            if (dark != websiteDarkMode) {
                websiteDarkMode = dark;
                Display.getInstance().setDarkMode(dark);
                applyDarkRecursive(form);
                form.refreshTheme();
                applySearchIcon();
            }
        });
    }

    /** The magnifier is an image, so it is made again for each theme. */
    private void applySearchIcon() {
        if (searchField == null) {
            return;
        }
        // Transparent, or the image carries the search field's own background.
        Style iconStyle = new Style(searchField.getUnselectedStyle());
        iconStyle.setBgTransparency(0);
        searchField.setHintIcon(FontImage.createMaterial(FontImage.MATERIAL_SEARCH, iconStyle, 3.4f));
    }

    // ====================================================================
    //  State persistence
    // ====================================================================

    private void loadState() {
        step = Preferences.get(PREF_STEP, STEP_DEVICE);
        String id = Preferences.get(PREF_DEVICE, null);
        device = DeviceDatabase.findById(id);
        source = Preferences.get(PREF_SOURCE, null);
        skin.load();
        if (skin.migrateSafeAreaUnits(device)) {
            // Write the migrated state straight back, so the conversion
            // happens once rather than on every reload.
            skin.save();
        }
        if (device != null && skin.name == null) {
            skin.resetForDevice(device);
        }
        if (Preferences.get(PREF_HAS_IMAGE, false) && Storage.getInstance().exists(IMAGE_STORAGE)) {
            try (InputStream is = Storage.getInstance().createInputStream(IMAGE_STORAGE)) {
                bodyImage = Image.createImage(is);
            } catch (IOException err) {
                Log.e(err);
            }
        }
        if (step >= STEP_SOURCE && device == null) {
            step = STEP_DEVICE;
        }
        if (step >= STEP_EDIT && source == null) {
            step = STEP_SOURCE;
        }
    }

    private void saveState() {
        Preferences.set(PREF_STEP, step);
        Preferences.set(PREF_DEVICE, device == null ? null : device.id);
        Preferences.set(PREF_SOURCE, source);
        Preferences.set(PREF_HAS_IMAGE, bodyImage != null);
        skin.save();
    }

    private void restart() {
        step = STEP_DEVICE;
        deviceQuery = "";
        deviceFilter = "all";
        device = null;
        previewedDevice = null;
        source = null;
        skin = new SkinModel();
        bodyImage = null;
        lastSkinBytes = null;
        lastSkinFile = null;
        lastSkinFileName = null;
        lastSkinSaveError = null;
        Storage.getInstance().deleteStorageFile(IMAGE_STORAGE);
        Preferences.delete(PREF_STEP);
        Preferences.delete(PREF_DEVICE);
        Preferences.delete(PREF_SOURCE);
        Preferences.delete(PREF_HAS_IMAGE);
        SkinModel.clearPersisted();
        renderStep();
    }

    // ====================================================================
    //  Header / footer
    // ====================================================================

    /** Too narrow for two panes, or for the brand and the steps in one row. */
    private static boolean isNarrow() {
        return Display.getInstance().getDisplayWidth() < CN.convertToPixels(110);
    }

    private void rebuildHeader() {
        Label logo = new Label();
        logo.setUIID("SkinDesignerBrandLogo");
        applyMaterialIcon(logo, FontImage.MATERIAL_PHONE_IPHONE);
        Label title = new Label("Skin Designer");
        title.setUIID("SkinDesignerBrandTitle");
        Container brand = BoxLayout.encloseX(logo, title);
        brand.setUIID("SkinDesignerBrand");

        stepperRow = new Container(new BoxLayout(BoxLayout.X_AXIS));
        stepperRow.setUIID("SkinDesignerStepper");
        rebuildStepper();

        wizardNav = new Container(new FlowLayout(Component.RIGHT));
        wizardNav.setUIID("SkinDesignerWizardNav");

        rebuildWizardNav();

        header.removeAll();
        header.add(BorderLayout.WEST, brand);
        header.add(BorderLayout.EAST, wizardNav);
        header.add(isNarrow() ? BorderLayout.SOUTH : BorderLayout.CENTER, FlowLayout.encloseCenter(stepperRow));
    }

    private void rebuildStepper() {
        if (stepperRow == null) {
            return;
        }
        stepperRow.removeAll();
        String[] labels = { "Device", "Start from", "Editor", "Save" };
        for (int i = 0; i < labels.length; i++) {
            if (i > 0) {
                if (!isNarrow()) {
                    stepperRow.add(buildStepperSep());
                }
            }
            String suffix = (i == step) ? "Active" : (i < step ? "Done" : "Pending");
            // Force a square size so cn1-pill-border draws the badge as a true
            // circle, with the digit centered by the Label's own alignment.
            Label badge = new Label(String.valueOf(i + 1));
            badge.setUIID("SkinDesignerStepperNum" + suffix);
            int diameter = CN.convertToPixels(4.6f);
            badge.setPreferredSize(new com.codename1.ui.geom.Dimension(diameter, diameter));
            if (i < step) {
                badge.setText("");
                applyMaterialIcon(badge, FontImage.MATERIAL_CHECK,
                        2.6f);
            }
            Label text = new Label(labels[i]);
            text.setUIID("SkinDesignerStepperLabel" + suffix);
            // A phone has room for the name of the current step only.
            Container item = i == step || !isNarrow() ? BoxLayout.encloseX(badge, text) : BoxLayout.encloseX(badge);
            item.setUIID("SkinDesignerStepperItem" + suffix);
            stepperRow.add(item);
        }
        stepperRow.revalidate();
    }

    /** Em-dash between stepper items - far simpler than a colored block,
     *  and BoxLayout can't grow a single character into a thick bar.
     *  Uses a unicode escape because Java sources are ASCII-only. */
    private Component buildStepperSep() {
        Label sep = new Label("\u2014");
        sep.setUIID("SkinDesignerStepperSep");
        return sep;
    }

    private void rebuildWizardNav() {
        if (wizardNav == null) {
            return;
        }
        wizardNav.removeAll();
        if (step > STEP_DEVICE && step < STEP_DONE) {
            Button reset = new Button("Start over");
            reset.setUIID("SkinDesignerGhostButton");
            reset.addActionListener(e -> restart());
            wizardNav.add(reset);
        }
        wizardNav.revalidate();
    }

    /**
     * The bar at the bottom of a step: the way back, what is being made, and the way on.
     */
    private Container buildFooter(Button back, Button next) {
        statusName = new Label("");
        statusName.setUIID("SkinDesignerStatusName");
        statusSpec = new Label("");
        statusSpec.setUIID("SkinDesignerStatusSpec");
        Container status = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
        status.setUIID("SkinDesignerStatus");
        status.add(BoxLayout.encloseY(statusName, statusSpec));
        updateFooter();
        if (isNarrow()) {
            Container buttons = new Container(new FlowLayout(Component.LEFT));
            if (back != null) {
                buttons.add(back);
            }
            if (next != null) {
                buttons.add(next);
            }
            Container bar = BoxLayout.encloseY(status, buttons);
            bar.setUIID("SkinDesignerFooterNarrow");
            return bar;
        }
        Container bar = new Container(new BorderLayout());
        bar.setUIID("SkinDesignerFooter");
        if (back != null) {
            bar.add(BorderLayout.WEST, back);
        }
        bar.add(BorderLayout.CENTER, status);
        if (next != null) {
            bar.add(BorderLayout.EAST, next);
        }
        return bar;
    }

    private void updateFooter() {
        if (statusName == null) {
            return;
        }
        if (device == null) {
            statusName.setText("No device picked yet");
            statusSpec.setText("");
        } else {
            statusName.setText((skin.name == null || skin.name.isEmpty() ? "skin" : skin.name) + ".skin");
            statusSpec.setText(device.resolutionW + " \u00d7 " + device.resolutionH
                    + " \u00b7 " + device.ppi + " ppi" + (isNarrow() ? "" : " \u00b7 Saved locally"));
        }
        if (statusName.getComponentForm() != null) {
            statusName.getParent().revalidate();
        }
    }

    // ====================================================================
    //  Step rendering
    // ====================================================================

    private void renderStep() {
        if (skin == null) {
            skin = new SkinModel();
        }
        // Not for a name that was cleared: this also runs when the window is resized.
        if (device != null && skin.name == null) {
            skin.resetForDevice(device);
        }
        clearHoverState();
        bodyHolder.removeAll();
        switch (step) {
            case STEP_DEVICE:
                bodyHolder.add(BorderLayout.CENTER, buildDeviceStep());
                break;
            case STEP_SOURCE:
                bodyHolder.add(BorderLayout.CENTER, buildSourceStep());
                break;
            case STEP_EDIT:
                bodyHolder.add(BorderLayout.CENTER, buildEditorStep());
                break;
            case STEP_DONE:
                bodyHolder.add(BorderLayout.CENTER, buildDoneStep());
                break;
        }
        rebuildStepper();
        rebuildWizardNav();
        applyDarkRecursive(form);
        bodyHolder.revalidate();
        saveState();
    }

    private void goToStep(int s) {
        step = Math.max(STEP_DEVICE, Math.min(STEP_DONE, s));
        renderStep();
    }

    // ====================================================================
    //  Step 0 — pick device
    // ====================================================================

    /** Cap on cards rendered at once. The full DB has 5000+ entries; rendering
     *  them all on the EDT freezes the UI for several seconds. Users narrow
     *  via search/filter to find what's missing. Kept low so even slow
     *  platforms stay responsive on a filter switch. */
    private static final int DEVICE_GRID_LIMIT = 60;

    /** A step's question. It wraps, as a phone has no room for it in one line. */
    private static SpanLabel heading(String text) {
        SpanLabel h = new SpanLabel(text);
        h.setUIID("SkinDesignerSubBlock");
        h.setTextUIID("SkinDesignerH1");
        return h;
    }

    private static SpanLabel help(String text) {
        SpanLabel h = new SpanLabel(text);
        h.setUIID("SkinDesignerHelpBlock");
        h.setTextUIID("SkinDesignerHelpText");
        return h;
    }

    private Label deviceCountLabel;
    private UITimer searchDebounce;

    private Container buildDeviceStep() {
        Container root = new Container(new BorderLayout());
        root.setUIID("SkinDesignerStepRoot");

        Container heading = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        heading.setUIID("SkinDesignerStepHead");
        SpanLabel h1 = heading("Which device is this skin for?");
        // SpanLabel wraps cleanly without inheriting TextArea's default
        // underline/border styling (which was reading as a thick divider).
        SpanLabel sub = new SpanLabel(
                "Pick your device. We'll prefill resolution, PPI, safe-area insets, "
                        + "and fonts so you can focus on the skin shape.");
        sub.setUIID("SkinDesignerSubBlock");
        sub.setTextUIID("SkinDesignerSub");
        heading.add(h1);
        heading.add(sub);

        if (searchDebounce != null) {
            // It belongs to the step this one replaces.
            searchDebounce.cancel();
            searchDebounce = null;
        }
        TextField search = new TextField(deviceQuery, "Search devices", 24, TextField.ANY);
        search.setUIID(themedUiid("SkinDesignerSearchField", websiteDarkMode));
        searchField = search;
        applySearchIcon();

        String[] filterIds = { "all", "phone", "tablet", "fold" };
        String[] filterLabels = { "All", "Phones", "Tablets", "Foldables" };
        Button[] filters = new Button[filterIds.length];
        Container filterRow = new Container(new FlowLayout(Component.CENTER));
        filterRow.setUIID("SkinDesignerFilterRow");

        Container grid = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        grid.setUIID("SkinDesignerDeviceGrid");
        grid.setScrollableY(true);

        deviceCountLabel = new Label("");
        deviceCountLabel.setUIID("SkinDesignerEmptyHint");

        Runnable refresh = () -> {
            deviceQuery = search.getText();
            rebuildDeviceGrid(grid, deviceQuery, deviceFilter);
        };

        // Debounce search keystrokes so we don't rebuild 5k cards on each char.
        Runnable debouncedRefresh = () -> {
            if (searchDebounce != null) {
                searchDebounce.cancel();
            }
            searchDebounce = UITimer.timer(180, false, form, refresh);
        };

        for (int i = 0; i < filterIds.length; i++) {
            final String id = filterIds[i];
            Button b = new Button(filterLabels[i]);
            b.setUIID(themedUiid(
                    deviceFilter.equals(id) ? "SkinDesignerFilterTagActive" : "SkinDesignerFilterTag",
                    websiteDarkMode));
            b.addActionListener(e -> {
                deviceFilter = id;
                // Compose the dark suffix when needed, otherwise the chips
                // would all flash to their light-mode UIID on every click.
                for (int j = 0; j < filters.length; j++) {
                    String base = filterIds[j].equals(id)
                            ? "SkinDesignerFilterTagActive"
                            : "SkinDesignerFilterTag";
                    filters[j].setUIID(themedUiid(base, websiteDarkMode));
                }
                // Repaint the chip change immediately, then defer the (slow)
                // grid rebuild to the next event-loop tick so the press
                // visual lands first.
                filterRow.revalidate();
                CN.callSerially(refresh);
            });
            filters[i] = b;
            filterRow.add(b);
        }

        search.addActionListener(e -> refresh.run());
        search.addDataChangedListener((type, index) -> {
            // Only the grid waits: a resize before then builds the field again from this.
            deviceQuery = search.getText();
            debouncedRefresh.run();
        });

        Container topInner = BoxLayout.encloseY(heading, FlowLayout.encloseCenter(search), filterRow,
                FlowLayout.encloseCenter(deviceCountLabel));
        topInner.setUIID("SkinDesignerStepHeadInner");

        // Footer with Continue button
        Button cont = new Button("Continue");
        cont.setUIID("SkinDesignerPrimaryButton");
        applyMaterialIcon(cont, FontImage.MATERIAL_CHEVRON_RIGHT);
        cont.setTextPosition(Component.LEFT);
        cont.setEnabled(device != null);
        cont.addActionListener(e -> {
            if (device != null) {
                goToStep(STEP_SOURCE);
            }
        });
        Container footer = buildFooter(null, cont);

        rebuildDeviceGrid(grid, deviceQuery, deviceFilter);

        Container scroll = new Container(new BorderLayout());
        scroll.setUIID("SkinDesignerStepScroll");
        if (isNarrow()) {
            // The question, the search field and the filters fill a phone by themselves, so
            // they scroll away with the devices.
            grid.setScrollableY(false);
            Container all = BoxLayout.encloseY(topInner, grid);
            all.setScrollableY(true);
            scroll.add(BorderLayout.CENTER, all);
        } else {
            scroll.add(BorderLayout.NORTH, topInner);
            scroll.add(BorderLayout.CENTER, grid);
        }

        // Handles used by selectDevice() to re-style cards in place and to
        // toggle Continue without doing a full step rebuild (which would
        // jump the scroll position).
        bodyHolder.putClientProperty("deviceContinue", cont);
        bodyHolder.putClientProperty("deviceGrid", grid);

        root.add(BorderLayout.CENTER, scroll);
        root.add(BorderLayout.SOUTH, footer);
        return root;
    }

    private void rebuildDeviceGrid(Container grid, String query, String filter) {
        grid.removeAll();

        // First pass: collect matching devices (DB is already sorted year-desc).
        List<DeviceDatabase.Device> matched = new ArrayList<>();
        int totalMatched = 0;
        for (DeviceDatabase.Device d : DeviceDatabase.all()) {
            if (!d.matchesFormFilter(filter)) continue;
            if (!d.matchesQuery(query)) continue;
            totalMatched++;
            if (matched.size() < DEVICE_GRID_LIMIT) {
                matched.add(d);
            }
        }

        if (deviceCountLabel != null) {
            if (totalMatched == 0) {
                deviceCountLabel.setText("No devices match");
            } else if (totalMatched <= matched.size()) {
                deviceCountLabel.setText(totalMatched + " device" + (totalMatched == 1 ? "" : "s"));
            } else {
                deviceCountLabel.setText("Showing " + matched.size() + " of " + totalMatched
                        + ". Type to narrow.");
            }
        }

        if (matched.isEmpty()) {
            grid.revalidate();
            return;
        }

        // Group by brand, preserving order (already year-desc within DB).
        Map<String, List<DeviceDatabase.Device>> grouped = new LinkedHashMap<>();
        for (DeviceDatabase.Device d : matched) {
            List<DeviceDatabase.Device> bucket = grouped.get(d.brand);
            if (bucket == null) {
                bucket = new ArrayList<>();
                grouped.put(d.brand, bucket);
            }
            bucket.add(d);
        }

        int columns = Math.max(1, gridColumns());
        for (Map.Entry<String, List<DeviceDatabase.Device>> entry : grouped.entrySet()) {
            Label brand = new Label(entry.getKey() + " · " + entry.getValue().size());
            brand.setUIID("SkinDesignerGroupLabel");
            grid.add(brand);
            Container row = new Container(new GridLayout(1, columns));
            row.setUIID("SkinDesignerCardRow");
            int col = 0;
            for (DeviceDatabase.Device d : entry.getValue()) {
                if (col >= columns) {
                    grid.add(row);
                    row = new Container(new GridLayout(1, columns));
                    row.setUIID("SkinDesignerCardRow");
                    col = 0;
                }
                row.add(buildDeviceCard(d));
                col++;
            }
            while (col < columns) {
                row.add(new Label(" "));
                col++;
            }
            grid.add(row);
        }
        // Filter rebuilds happen outside renderStep, so applyDarkRecursive
        // wasn't running on the freshly-built cards — leaving them in
        // light-mode UIIDs even when the rest of the form was dark.
        applyDarkRecursive(grid);
        grid.revalidate();
    }

    private int gridColumns() {
        int w = Display.getInstance().getDisplayWidth();
        int cardW = CN.convertToPixels(50);
        return Math.max(1, w / cardW);
    }

    private Container buildDeviceCard(DeviceDatabase.Device d) {
        Container card = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        boolean selected = device != null && device.id.equals(d.id);
        card.setUIID(selected ? "SkinDesignerDeviceCardSelected" : "SkinDesignerDeviceCard");

        Label osMark = new Label();
        osMark.setUIID("SkinDesignerOsMark");
        // Use the brand glyphs (apple/android) rather than the silhouette
        // phone icons, which read as identical at this size.
        applyMaterialIcon(osMark, "ios".equals(d.platformName)
                ? FontImage.MATERIAL_APPLE
                : FontImage.MATERIAL_ANDROID);
        Label name = new Label(d.name);
        name.setUIID("SkinDesignerDeviceName");
        Container top = new Container(new BorderLayout());
        top.add(BorderLayout.WEST, osMark);
        top.add(BorderLayout.CENTER, name);
        Label check = new Label();
        check.setUIID("SkinDesignerDeviceCheck");
        applyMaterialIcon(check, FontImage.MATERIAL_CHECK);
        // Always add the slot — toggle visibility on selection — so the layout
        // doesn't shift between selected/unselected states.
        check.setVisible(selected);
        top.add(BorderLayout.EAST, check);
        card.add(top);

        Label spec = new Label(d.resolutionW + "×" + d.resolutionH
                + "  ·  " + d.ppi + "ppi  ·  " + d.screenSize + "\"");
        spec.setUIID("SkinDesignerDeviceSpec");
        card.add(spec);

        Container wrapper = makeClickable(card, e -> selectDevice(d));
        // Keep a back-pointer so we can re-style without rebuilding the grid
        // (which would lose the user's scroll position).
        wrapper.putClientProperty("deviceId", d.id);
        wrapper.putClientProperty("card", card);
        wrapper.putClientProperty("check", check);
        registerHover(wrapper);
        return wrapper;
    }

    /**
     * Selecting a device used to call {@link #renderStep()}, which rebuilt the
     * entire body and lost the user's scroll position — that produced the
     * "jumping" the user reported. Now we just toggle the previously- and
     * newly-selected cards' UIIDs in place and refresh the Continue button.
     */
    private void selectDevice(DeviceDatabase.Device d) {
        device = d;
        skin.resetForDevice(d);
        Button cont = (Button) bodyHolder.getClientProperty("deviceContinue");
        if (cont != null) {
            cont.setEnabled(true);
        }
        Container grid = (Container) bodyHolder.getClientProperty("deviceGrid");
        if (grid != null) {
            applySelectionToGrid(grid, d.id);
        }
        updateFooter();
        saveState();
    }

    private void applySelectionToGrid(Container container, String selectedId) {
        for (int i = 0; i < container.getComponentCount(); i++) {
            Component c = container.getComponentAt(i);
            Object id = c.getClientProperty("deviceId");
            if (id instanceof String) {
                Component check = (Component) c.getClientProperty("check");
                boolean sel = id.equals(selectedId);
                // makeClickable moved the visible UIID to the wrapper (`c`),
                // so toggle there. Compose the dark suffix when needed and
                // update baseUIID so hover swaps onto the correct variant.
                String baseLight = sel ? "SkinDesignerDeviceCardSelected" : "SkinDesignerDeviceCard";
                String base = websiteDarkMode ? baseLight + "Dark" : baseLight;
                c.putClientProperty("baseUIID", base);
                String visible = (c == hoveredCard) ? hoverVariantOf(base) : base;
                if (!visible.equals(c.getUIID())) {
                    c.setUIID(visible);
                }
                if (check != null) {
                    check.setVisible(sel);
                }
            } else if (c instanceof Container) {
                applySelectionToGrid((Container) c, selectedId);
            }
        }
        container.repaint();
    }

    /**
     * Wraps a card's content in a {@link LayeredLayout} container with a
     * transparent {@link Button} overlay on top. The overlay is a real
     * Button so it participates in CN1's scroll-vs-tap detection inside
     * scrollable parents, where {@code addPointerReleasedListener} on a
     * plain Container was getting swallowed by the scroll layer.
     *
     * The overlay also picks up Button's standard pressed/disabled visual
     * states for free.
     */
    private static Container makeClickable(Container content, com.codename1.ui.events.ActionListener listener) {
        // Preserve the content's UIID so the wrapper looks like the card.
        String uiid = content.getUIID();
        Container layered = new Container(new LayeredLayout());
        layered.setUIID(uiid);
        // Reset content's UIID so its background/border don't double up on
        // top of the wrapper.
        content.setUIID("Container");
        layered.add(content);

        Button overlay = new Button("");
        overlay.setUIID("SkinDesignerCardOverlay");
        overlay.addActionListener(listener);
        layered.add(overlay);
        return layered;
    }

    /**
     * Registers a clickable card so the form's pointerHover override toggles
     * its UIID to its hover variant while the cursor is over it. We resolve
     * the base UIID lazily on first hover so we capture the
     * already-dark-mode-applied UIID rather than the build-time light one
     * (registerHover runs before applyDarkRecursive).
     */
    private void registerHover(Container card) {
        hoverCards.add(card);
    }

    /**
     * Called from the subclassed Form's pointerHover. Walks {@link #hoverCards}
     * once per hover event, swaps UIIDs on whichever card the cursor entered
     * or left.
     */
    private void updateHoverState(int x, int y) {
        if (hoverCards.isEmpty()) {
            return;
        }
        Container target = null;
        for (int i = 0; i < hoverCards.size(); i++) {
            Container c = hoverCards.get(i);
            if (c.getParent() != null && c.contains(x, y)) {
                target = c;
                break;
            }
        }
        if (target == hoveredCard) {
            return;
        }
        if (hoveredCard != null) {
            String base = (String) hoveredCard.getClientProperty("baseUIID");
            if (base != null) {
                hoveredCard.setUIID(base);
                hoveredCard.repaint();
            }
        }
        hoveredCard = target;
        if (hoveredCard != null) {
            // Capture base lazily — whatever UIID the card has right now is
            // already dark-mode-adjusted by applyDarkRecursive.
            String base = (String) hoveredCard.getClientProperty("baseUIID");
            if (base == null) {
                base = hoveredCard.getUIID();
                hoveredCard.putClientProperty("baseUIID", base);
            }
            hoveredCard.setUIID(hoverVariantOf(base));
            hoveredCard.repaint();
        }
    }

    /**
     * Light:  SkinDesignerSourceCard      -> SkinDesignerSourceCardHover
     * Dark:   SkinDesignerSourceCardDark  -> SkinDesignerSourceCardHoverDark
     * Selected light: ...CardSelected     -> ...CardSelectedHover
     * Selected dark:  ...CardSelectedDark -> ...CardSelectedHoverDark
     */
    private static String hoverVariantOf(String base) {
        if (base.endsWith("Dark")) {
            return base.substring(0, base.length() - 4) + "HoverDark";
        }
        return base + "Hover";
    }

    /** Drop hover registrations whenever we rebuild a step so we don't leak
     *  stale references to detached containers. */
    private void clearHoverState() {
        hoverCards.clear();
        hoveredCard = null;
    }

    // ====================================================================
    //  Step 1 — pick source
    // ====================================================================

    private Container buildSourceStep() {
        Container root = new Container(new BorderLayout());
        root.setUIID("SkinDesignerStepRoot");

        SpanLabel h1 = heading("How would you like to start?");
        // Render "Build a skin for <bold device name>." with the device name bold.
        Label subPrefix = new Label("Build a skin for ");
        subPrefix.setUIID("SkinDesignerSub");
        Label subDevice = new Label(device.name);
        subDevice.setUIID("SkinDesignerSubBold");
        Label subSuffix = new Label(".");
        subSuffix.setUIID("SkinDesignerSub");
        Container subRow = new Container(new FlowLayout(Component.CENTER));
        subRow.add(subPrefix);
        subRow.add(subDevice);
        subRow.add(subSuffix);
        Container heading = BoxLayout.encloseY(h1, subRow);
        heading.setUIID("SkinDesignerStepHead");

        Container cards = new Container(isNarrow() ? new GridLayout(3, 1) : new GridLayout(1, 3));
        cards.setUIID("SkinDesignerSourceRow");
        cards.add(buildSourceCard("Pick a shape",
                "Start from a common phone silhouette and tweak dimensions and cutouts from there.",
                FontImage.MATERIAL_PHONE_IPHONE,
                SkinModel.SOURCE_SHAPE));
        cards.add(buildSourceCard("Upload an image",
                "Use a render or photo of the device. Position the screen rectangle and mark cutouts on top.",
                FontImage.MATERIAL_IMAGE,
                SkinModel.SOURCE_IMAGE));
        cards.add(buildSourceCard("Blank rectangle",
                "Plain outline with the screen filling the whole skin. Useful when you don't need any cutouts.",
                FontImage.MATERIAL_CROP_DIN,
                SkinModel.SOURCE_BLANK));

        Container body = BoxLayout.encloseY(heading, cards);
        body.setScrollableY(true);
        body.setUIID("SkinDesignerStepBody");

        Button back = new Button("Back");
        back.setUIID("SkinDesignerSecondaryButton");
        applyMaterialIcon(back, FontImage.MATERIAL_CHEVRON_LEFT);
        back.addActionListener(e -> goToStep(STEP_DEVICE));
        Container footer = buildFooter(back, null);

        root.add(BorderLayout.CENTER, body);
        root.add(BorderLayout.SOUTH, footer);
        return root;
    }

    private Container buildSourceCard(String title, String desc, char icon, String sourceId) {
        Container card = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        card.setUIID("SkinDesignerSourceCard");

        Label illustration = new Label();
        illustration.setUIID("SkinDesignerSourceIll");
        applyMaterialIcon(illustration, icon, 8.0f);
        card.add(illustration);

        Label h3 = new Label(title);
        h3.setUIID("SkinDesignerH3");
        card.add(h3);

        SpanLabel p = new SpanLabel(desc);
        p.setUIID("SkinDesignerSourcePBlock");
        p.setTextUIID("SkinDesignerSourceP");
        card.add(p);

        Container wrapper = makeClickable(card, e -> {
            source = sourceId;
            if (SkinModel.SOURCE_BLANK.equals(sourceId)) {
                skin.cutouts.clear();
                skin.bezel = 0;
                skin.cornerR = 4;
                skin.homeIndicator = false;
            } else if (SkinModel.SOURCE_IMAGE.equals(sourceId)) {
                if (bodyImage == null) {
                    pickImage(() -> goToStep(STEP_EDIT));
                    return;
                }
            }
            goToStep(STEP_EDIT);
        });
        registerHover(wrapper);
        return wrapper;
    }

    // ====================================================================
    //  Step 2 — editor
    // ====================================================================

    private DevicePreview livePreview;
    /** What {@link #livePreview} shows, to tell a rebuilt editor from one for another device. */
    private Object previewedDevice;
    private Container cutoutListHolder;
    private int selectedCutout = -1;

    private Container editorSidebar;

    /** The height of the controls below the preview, where the window is narrow. */
    private static int sidebarHeight() {
        return Display.getInstance().getDisplayHeight() * 2 / 5;
    }

    private Container buildEditorStep() {
        Container root = new Container(new BorderLayout());
        root.setUIID("SkinDesignerStepRoot");

        String posture = livePreview != null && previewedDevice == device && skin.foldable
                ? livePreview.getPosture() : DevicePreview.POSTURE_FLAT;
        previewedDevice = device;
        livePreview = new DevicePreview(false);
        livePreview.setSkin(skin);
        livePreview.setPosture(posture);
        if (SkinModel.SOURCE_IMAGE.equals(source) && bodyImage != null) {
            livePreview.setBodyImage(bodyImage);
        }

        Container stage = new Container(new LayeredLayout());
        stage.setUIID("SkinDesignerStage");
        // The preview scales the device to whatever room it is given.
        stage.add(BorderLayout.center(livePreview));

        Container chips = new Container(new BoxLayout(BoxLayout.X_AXIS));
        chips.setUIID("SkinDesignerStageChips");
        chips.add(infoChip("Screen", device.resolutionW + "×" + device.resolutionH));
        chips.add(infoChip("Cutouts", String.valueOf(skin.cutouts.size())));
        Container chipsLayer = new Container(new FlowLayout(Component.LEFT, Component.TOP));
        chipsLayer.add(chips);
        stage.add(chipsLayer);

        Container sidebar = buildSidebar();
        editorSidebar = sidebar;

        // The controls on the left and what they make on the right, as in the other tools
        // on the site. On a phone the preview goes above them.
        Container split = new Container(new BorderLayout());
        split.add(BorderLayout.CENTER, stage);
        if (isNarrow()) {
            sidebar.setUIID("SkinDesignerSidebarBelow");
            split.add(BorderLayout.SOUTH, sidebar);
            sidebar.setPreferredH(sidebarHeight());
        } else {
            split.add(BorderLayout.WEST, sidebar);
            sidebar.setPreferredW(CN.convertToPixels(60));
        }

        root.add(BorderLayout.CENTER, split);
        root.add(BorderLayout.SOUTH, buildEditorFooter());
        return root;
    }

    private Container infoChip(String label, String value) {
        Label k = new Label(label);
        k.setUIID("SkinDesignerChipKey");
        Label v = new Label(value);
        v.setUIID("SkinDesignerChipValue");
        Container chip = BoxLayout.encloseX(k, v);
        chip.setUIID("SkinDesignerInfoChip");
        return chip;
    }

    private final String[] sidebarTabIds = { "shape", "cutouts", "fold", "info" };
    private String activeSidebarTab = "shape";
    private Container sidebarBody;

    private Container buildSidebar() {
        Container sidebar = new Container(new BorderLayout());
        sidebar.setUIID("SkinDesignerSidebar");

        Container tabs = new Container(new GridLayout(1, sidebarTabIds.length));
        tabs.setUIID("SkinDesignerSidebarTabs");
        Button[] tabBtns = new Button[sidebarTabIds.length];
        String[] tabLabels = { "Shape", "Cutouts", "Fold", "Info" };
        for (int i = 0; i < sidebarTabIds.length; i++) {
            final String id = sidebarTabIds[i];
            Button t = new Button(tabLabels[i]);
            t.setUIID(id.equals(activeSidebarTab) ? "SkinDesignerSidebarTabActive" : "SkinDesignerSidebarTab");
            t.addActionListener(e -> {
                activeSidebarTab = id;
                for (int j = 0; j < tabBtns.length; j++) {
                    tabBtns[j].setUIID(sidebarTabIds[j].equals(id)
                            ? "SkinDesignerSidebarTabActive"
                            : "SkinDesignerSidebarTab");
                }
                rebuildSidebarBody();
            });
            tabBtns[i] = t;
            tabs.add(t);
        }

        sidebarBody = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        sidebarBody.setUIID("SkinDesignerSidebarBody");
        sidebarBody.setScrollableY(true);
        rebuildSidebarBody();

        sidebar.add(BorderLayout.NORTH, tabs);
        sidebar.add(BorderLayout.CENTER, sidebarBody);
        return sidebar;
    }

    private Container buildEditorFooter() {
        Button back = new Button("Back");
        back.setUIID("SkinDesignerSecondaryButton");
        applyMaterialIcon(back, FontImage.MATERIAL_CHEVRON_LEFT);
        back.addActionListener(e -> goToStep(STEP_SOURCE));

        Button finish = new Button("Finish");
        finish.setUIID("SkinDesignerPrimaryButton");
        applyMaterialIcon(finish, FontImage.MATERIAL_CHEVRON_RIGHT);
        finish.setTextPosition(Component.LEFT);
        finish.addActionListener(e -> {
            // Build and cache the skin before showing the done step. The
            // done step's Download button performs the browser download from
            // a direct user gesture.
            saveSkinFromUserGesture();
            goToStep(STEP_DONE);
        });

        return buildFooter(back, finish);
    }

    private void rebuildSidebarBody() {
        sidebarBody.removeAll();
        if ("shape".equals(activeSidebarTab)) {
            buildShapeTab(sidebarBody);
        } else if ("cutouts".equals(activeSidebarTab)) {
            buildCutoutsTab(sidebarBody);
        } else if ("fold".equals(activeSidebarTab)) {
            buildFoldTab(sidebarBody);
        } else {
            buildInfoTab(sidebarBody);
        }
        sidebarBody.revalidate();
        applyDarkRecursive(sidebarBody);
    }

    private void buildShapeTab(Container parent) {
        if (SkinModel.SOURCE_SHAPE.equals(source)) {
            parent.add(sectionLabel("Preset"));
            parent.add(buildPresetGrid());
        } else if (SkinModel.SOURCE_IMAGE.equals(source)) {
            parent.add(help("Upload a device image. The screen rectangle and cutouts will be positioned on top."));
            Button upload = new Button(bodyImage != null ? "Replace image" : "Upload image");
            upload.setUIID("SkinDesignerSecondaryButton");
            applyMaterialIcon(upload, FontImage.MATERIAL_FILE_UPLOAD);
            upload.addActionListener(e -> pickImage(() -> {
                livePreview.setBodyImage(bodyImage);
                rebuildSidebarBody();
            }));
            parent.add(upload);
        }

        parent.add(sectionLabel("Dimensions"));
        parent.add(numericPair("Corner radius", "px", skin.cornerR, v -> {
            skin.cornerR = Math.max(0, v);
            livePreview.repaint();
            saveState();
        }, "Bezel", "px", skin.bezel, v -> {
            skin.bezel = Math.max(0, v);
            livePreview.repaint();
            saveState();
        }));

        parent.add(boolPair("Home indicator", skin.homeIndicator, v -> {
            skin.homeIndicator = v;
            livePreview.repaint();
            saveState();
        }));
    }

    private Container buildPresetGrid() {
        // Mirrors SHAPE_PRESETS in Editor.jsx
        String[][] presets = {
                { "rr", "Rounded" },
                { "notch", "Notch" },
                { "island", "Island" },
                { "hole", "Punch-hole" },
                { "holeCorner", "Corner hole" },
                { "classic", "Classic" },
        };
        Container row = new Container(new GridLayout(2, 3));
        row.setUIID("SkinDesignerPresetGrid");
        for (String[] preset : presets) {
            row.add(buildPresetTile(preset[0], preset[1]));
        }
        return row;
    }

    private Container buildPresetTile(String id, String label) {
        Container tile = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        tile.setUIID(id.equals(skin.presetId) ? "SkinDesignerPresetSelected" : "SkinDesignerPreset");
        PresetIcon icon = new PresetIcon(id);
        icon.setUIID("SkinDesignerPresetIcon");
        tile.add(icon);
        Label lbl = new Label(label);
        lbl.setUIID("SkinDesignerPresetLabel");
        tile.add(lbl);
        return makeClickable(tile, e -> {
            applyPreset(id);
            rebuildSidebarBody();
            livePreview.setSkin(skin);
            livePreview.repaint();
            saveState();
        });
    }

    private void applyPreset(String id) {
        skin.presetId = id;
        skin.cutouts = new ArrayList<>();
        switch (id) {
            case "rr":
                skin.cornerR = 40; skin.bezel = 40; skin.homeIndicator = true;
                break;
            case "notch":
                skin.cornerR = 44; skin.bezel = 28; skin.homeIndicator = true;
                skin.cutouts.add(new SkinModel.Cutout(SkinModel.CUTOUT_NOTCH, 180, 30, 0, 0, "Notch"));
                break;
            case "island":
                skin.cornerR = 48; skin.bezel = 22; skin.homeIndicator = true;
                skin.cutouts.add(new SkinModel.Cutout(SkinModel.CUTOUT_ISLAND, 120, 35, 0, 14, "Dynamic Island"));
                break;
            case "hole":
                skin.cornerR = 36; skin.bezel = 14; skin.homeIndicator = true;
                // About 3.4 mm across, 3 mm down: a current punch-hole camera.
                skin.cutouts.add(new SkinModel.Cutout(SkinModel.CUTOUT_HOLE, 17, 17, 0, 15, "Camera"));
                break;
            case "holeCorner":
                skin.cornerR = 32; skin.bezel = 14; skin.homeIndicator = true;
                skin.cutouts.add(new SkinModel.Cutout(SkinModel.CUTOUT_HOLE, 16, 16, -100, 15, "Camera"));
                break;
            case "classic":
                skin.cornerR = 20; skin.bezel = 64; skin.homeIndicator = false;
                break;
        }
    }

    private void buildCutoutsTab(Container parent) {
        parent.add(help("Cutouts (notch, island, camera hole) hide rendering and ignore touch input. "
                + "Positions are relative to the top-center of the screen."));

        parent.add(sectionLabel("Cutouts (" + skin.cutouts.size() + ")"));
        cutoutListHolder = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        rebuildCutoutList();
        parent.add(cutoutListHolder);

        Container addRow = new Container(new GridLayout(1, 3));
        addRow.add(addCutoutBtn("Notch", SkinModel.CUTOUT_NOTCH));
        addRow.add(addCutoutBtn("Island", SkinModel.CUTOUT_ISLAND));
        addRow.add(addCutoutBtn("Hole", SkinModel.CUTOUT_HOLE));
        parent.add(addRow);
    }

    private void rebuildCutoutList() {
        cutoutListHolder.removeAll();
        if (skin.cutouts.isEmpty()) {
            Label none = new Label("None. Add one below.");
            none.setUIID("SkinDesignerEmptyHint");
            cutoutListHolder.add(none);
        }
        for (int i = 0; i < skin.cutouts.size(); i++) {
            cutoutListHolder.add(buildCutoutRow(i));
        }
        if (selectedCutout >= 0 && selectedCutout < skin.cutouts.size()) {
            cutoutListHolder.add(buildCutoutEditor(selectedCutout));
        }
        cutoutListHolder.revalidate();
        applyDarkRecursive(cutoutListHolder);
    }

    private Container buildCutoutRow(int idx) {
        SkinModel.Cutout c = skin.cutouts.get(idx);
        boolean sel = idx == selectedCutout;
        Container row = new Container(new BorderLayout());
        row.setUIID(sel ? "SkinDesignerCutoutRowSelected" : "SkinDesignerCutoutRow");

        Label sw = new Label(" ");
        sw.setUIID("SkinDesignerCutoutSwatch");
        Label name = new Label(c.name);
        name.setUIID("SkinDesignerCutoutName");
        Label type = new Label(c.type);
        type.setUIID("SkinDesignerCutoutType");

        // Selectable left half (swatch + name + type chip) — clickable as one unit
        Container selectArea = new Container(new BorderLayout());
        selectArea.setUIID("Container");
        selectArea.add(BorderLayout.WEST, BoxLayout.encloseX(sw, name));
        selectArea.add(BorderLayout.EAST, type);
        // makeClickable returns a LayeredLayout WRAPPER that contains
        // selectArea + an overlay Button. We must add THAT wrapper to the
        // row, not selectArea itself — re-parenting selectArea would orphan
        // the overlay and the row would no longer respond to taps. (This
        // was the source of the exception the user saw on the Cutouts tab.)
        Container clickable = makeClickable(selectArea, e -> {
            selectedCutout = (selectedCutout == idx) ? -1 : idx;
            rebuildCutoutList();
        });

        // The X button stays an independent Button so it can fire on its own
        Button rm = new Button();
        rm.setUIID("SkinDesignerIconButton");
        applyMaterialIcon(rm, FontImage.MATERIAL_CLOSE);
        rm.addActionListener(e -> {
            skin.cutouts.remove(idx);
            if (selectedCutout == idx) selectedCutout = -1;
            else if (selectedCutout > idx) selectedCutout--;
            saveState();
            rebuildSidebarBody();
            livePreview.repaint();
        });

        row.add(BorderLayout.CENTER, clickable);
        row.add(BorderLayout.EAST, rm);
        return row;
    }

    private Container buildCutoutEditor(int idx) {
        SkinModel.Cutout c = skin.cutouts.get(idx);
        Container editor = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        editor.setUIID("SkinDesignerCutoutEditor");
        editor.add(numericPair("Width", "px", c.w, v -> { c.w = Math.max(1, v); livePreview.repaint(); saveState(); },
                                "Height", "px", c.h, v -> { c.h = Math.max(1, v); livePreview.repaint(); saveState(); }));
        editor.add(numericPair("Offset X", "px", c.x, v -> { c.x = v; livePreview.repaint(); saveState(); },
                                "Offset Y", "px", c.y, v -> { c.y = v; livePreview.repaint(); saveState(); }));
        return editor;
    }

    private Button addCutoutBtn(String label, String type) {
        Button b = new Button(label);
        b.setUIID("SkinDesignerSecondaryButton");
        applyMaterialIcon(b, FontImage.MATERIAL_ADD);
        b.addActionListener(e -> {
            SkinModel.Cutout nc;
            switch (type) {
                case SkinModel.CUTOUT_NOTCH:
                    nc = new SkinModel.Cutout(type, 180, 30, 0, 0, "Notch"); break;
                case SkinModel.CUTOUT_ISLAND:
                    nc = new SkinModel.Cutout(type, 120, 35, 0, 14, "Dynamic Island"); break;
                default:
                    nc = new SkinModel.Cutout(SkinModel.CUTOUT_HOLE, 28, 28, 0, 20, "Camera"); break;
            }
            skin.cutouts.add(nc);
            selectedCutout = skin.cutouts.size() - 1;
            saveState();
            rebuildSidebarBody();
            livePreview.repaint();
        });
        return b;
    }

    private void buildInfoTab(Container parent) {
        parent.add(sectionLabel("Skin"));
        TextField nameField = new TextField(skin.name, "Name", 32, TextField.ANY);
        nameField.setUIID("SkinDesignerField");
        nameField.addDataChangedListener((type, idx) -> {
            skin.name = nameField.getText();
            updateFooter();
            saveState();
        });
        parent.add(fieldRow("Name", nameField));

        parent.add(sectionLabel("Device (from the library)"));
        parent.add(numericPair("Width", "px", device.resolutionW, null,
                "Height", "px", device.resolutionH, null));
        // CN1 wants pixel ratio as pixels per millimeter — derive from PPI.
        int ppmm100 = (int) Math.round((device.ppi / 25.4) * 100);
        parent.add(numericPair("PPI", "", device.ppi, null,
                "Px/mm × 100", "", ppmm100, null));

        parent.add(sectionLabel("Safe area"));
        // The units Apple and Google publish their insets in, and the units
        // the device catalog stores: points on iOS, dp on Android. The
        // generated skin multiplies them by the device's density scale, so
        // typing 47 here for a notched iPhone gets you the 47pt Apple
        // documents, not 47 physical pixels. The label follows the selected
        // device, because telling someone editing an Android skin that a dp
        // value is "pt" invites them to convert it as though it were one.
        String safeUnit = "ios".equals(device.platformName) ? "pt" : "dp";
        parent.add(numericPair("Top", safeUnit, skin.safeTop, v -> { skin.safeTop = Math.max(0, v); saveState(); },
                "Bottom", safeUnit, skin.safeBottom, v -> { skin.safeBottom = Math.max(0, v); saveState(); }));
    }

    /**
     * The foldable tab: whether the device folds, how, which postures it
     * supports and its cover display. The preview posture buttons only
     * change what the preview shows; the simulator animates the real fold.
     */
    private void buildFoldTab(Container parent) {
        parent.add(sectionLabel("Fold"));
        parent.add(boolPair("Foldable device", skin.foldable, v -> {
            skin.foldable = v;
            if (!v) {
                livePreview.setPosture(DevicePreview.POSTURE_FLAT);
            }
            saveState();
            rebuildSidebarBody();
            livePreview.repaint();
        }));
        if (!skin.foldable) {
            parent.add(help("Turn this on for a book or flip foldable. The simulator then shows the hinge, "
                    + "animates between postures and switches to the cover display when closed."));
            return;
        }
        parent.add(boolPair("Book fold (hinge top to bottom)", skin.foldVertical, v -> {
            skin.foldVertical = v;
            livePreview.repaint();
            saveState();
        }));
        parent.add(boolPair("Two screens with a gap", skin.foldDualScreen, v -> {
            skin.foldDualScreen = v;
            livePreview.repaint();
            saveState();
        }));
        parent.add(boolPair("Crease on the flat screen", skin.foldCrease, v -> {
            skin.foldCrease = v;
            livePreview.repaint();
            saveState();
        }));

        parent.add(sectionLabel("Postures"));
        parent.add(boolPair("Half opened", skin.foldHalf, v -> { skin.foldHalf = v; saveState(); }));
        parent.add(boolPair("Closed", skin.foldClosed, v -> { skin.foldClosed = v; saveState(); }));

        parent.add(sectionLabel("Cover display (0 = none)"));
        parent.add(numericPair("Width", "px", skin.coverW, v -> { skin.coverW = Math.max(0, v); livePreview.repaint(); saveState(); },
                "Height", "px", skin.coverH, v -> { skin.coverH = Math.max(0, v); livePreview.repaint(); saveState(); }));
        parent.add(numericField("PPI", "", skin.coverPpi, v -> { skin.coverPpi = Math.max(0, v); saveState(); }));
        if (device.fold != null && device.fold.estimated) {
            parent.add(help("The manufacturer has not published every resolution for this device; "
                    + "the catalog values are estimates."));
        }

        parent.add(sectionLabel("Preview"));
        Container postures = new Container(new GridLayout(1, 3));
        String[][] options = {
                { DevicePreview.POSTURE_FLAT, "Flat" },
                { DevicePreview.POSTURE_HALF, "Half" },
                { DevicePreview.POSTURE_CLOSED, "Closed" } };
        for (String[] o : options) {
            Button b = new Button(o[1]);
            b.setUIID(o[0].equals(livePreview.getPosture()) ? "SkinDesignerSidebarTabActive" : "SkinDesignerSidebarTab");
            b.addActionListener(e -> {
                livePreview.setPosture(o[0]);
                rebuildSidebarBody();
            });
            postures.add(b);
        }
        parent.add(postures);
    }

    private Label sectionLabel(String text) {
        Label lbl = new Label(text);
        lbl.setUIID("SkinDesignerSectionLabel");
        return lbl;
    }

    private Container fieldRow(String labelText, Component field) {
        Label l = new Label(labelText);
        l.setUIID("SkinDesignerFieldLabel");
        Container c = BoxLayout.encloseY(l, field);
        c.setUIID("SkinDesignerFieldRow");
        return c;
    }

    private Container boolPair(String label, boolean value, BooleanSetter setter) {
        Label l = new Label(label);
        l.setUIID("SkinDesignerFieldLabel");
        Switch sw = new Switch();
        sw.setValue(value);
        if (setter != null) {
            sw.addActionListener(e -> setter.set(sw.isValue()));
        }
        Container c = new Container(new BorderLayout());
        c.setUIID("SkinDesignerFieldRow");
        c.add(BorderLayout.CENTER, l);
        c.add(BorderLayout.EAST, sw);
        return c;
    }

    private Container numericPair(String label1, String unit1, int value1, IntSetter setter1,
                                  String label2, String unit2, int value2, IntSetter setter2) {
        Container row = new Container(new GridLayout(1, 2));
        row.setUIID("SkinDesignerFieldGrid");
        row.add(numericField(label1, unit1, value1, setter1));
        row.add(numericField(label2, unit2, value2, setter2));
        return row;
    }

    private Container numericField(String label, String unit, int value, IntSetter setter) {
        Label l = new Label(unit == null || unit.isEmpty() ? label : label + " (" + unit + ")");
        l.setUIID("SkinDesignerFieldLabel");
        TextField tf = new TextField(String.valueOf(value), label, 6, TextField.NUMERIC);
        tf.setUIID(setter == null ? "SkinDesignerFieldReadonly" : "SkinDesignerField");
        tf.setEditable(setter != null);
        if (setter != null) {
            tf.addDataChangedListener((type, idx) -> {
                String t = tf.getText();
                int v;
                try {
                    v = Integer.parseInt(t.length() == 0 ? "0" : t);
                } catch (NumberFormatException nfe) {
                    return;
                }
                setter.set(v);
            });
        }
        Container c = BoxLayout.encloseY(l, tf);
        c.setUIID("SkinDesignerFieldRow");
        return c;
    }

    interface IntSetter { void set(int v); }
    interface BooleanSetter { void set(boolean v); }

    // ====================================================================
    //  Step 3 — done summary + save
    // ====================================================================

    /** Holds the most-recently-generated .skin bytes + filename so the
     *  Save button on the done step can re-trigger the download. */
    private byte[] lastSkinBytes;
    private String lastSkinFile;
    private String lastSkinFileName;
    private IOException lastSkinSaveError;

    /**
     * Generates the .skin bytes and persists them to FileSystemStorage so
     * platforms without in-memory downloads can still fall back to
     * {@link Display#execute(String)} on the cached file. JS uses
     * {@link Display#downloadBytesAsFile(String, byte[])} instead because the
     * new port cannot reliably download from its storage-backed file path.
     */
    private void saveSkinFromUserGesture() {
        byte[] data = createSkinBytes();
        if (data == null) {
            // ToastBar already shown by createSkinBytes() on failure.
            return;
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String fileName = sanitize(skin.name) + ".skin";
        String outPath = fs.getAppHomePath() + fileName;
        lastSkinBytes = data;
        lastSkinFile = null;
        lastSkinFileName = fileName;
        lastSkinSaveError = null;
        try (OutputStream os = fs.openOutputStream(outPath)) {
            os.write(data);
            lastSkinFile = outPath;
        } catch (IOException err) {
            lastSkinSaveError = err;
            Log.e(err);
        }
    }

    private boolean downloadLastSkin() {
        if (lastSkinBytes != null && lastSkinFileName != null) {
            if (Display.getInstance().downloadBytesAsFile(lastSkinFileName, lastSkinBytes)) {
                return true;
            }
        }
        if (lastSkinFile != null) {
            Display.getInstance().execute(lastSkinFile);
            return true;
        }
        if (lastSkinSaveError != null) {
            ToastBar.showErrorMessage("Error saving skin: " + lastSkinSaveError);
        }
        return false;
    }

    private Container buildDoneStep() {
        boolean savedOk = lastSkinBytes != null && lastSkinFileName != null;

        Container root = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        root.setUIID("SkinDesignerDoneRoot");

        // A subtler check: smaller, finer-stroked icon. The lime ring around
        // it lives on the SkinDesignerDoneCheck UIID's background.
        Label check = new Label();
        check.setUIID("SkinDesignerDoneCheck");
        applyMaterialIcon(check, FontImage.MATERIAL_CHECK, 5.0f);
        Container checkWrap = FlowLayout.encloseCenter(check);
        root.add(checkWrap);

        root.add(heading(savedOk ? "Skin saved" : "Skin ready"));

        SpanLabel msg = new SpanLabel(savedOk
                ? "Your skin file has been generated. Click \"Download skin\" "
                        + "below to save it (your browser may have blocked the "
                        + "auto-download)."
                : "Click \"Download skin\" to generate and save your .skin file.");
        msg.setUIID("SkinDesignerSubBlock");
        msg.setTextUIID("SkinDesignerSub");
        root.add(msg);

        Container summary = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        summary.setUIID("SkinDesignerSummary");
        summary.add(summaryRow("Name", skin.name));
        summary.add(summaryRow("Device", device.name));
        summary.add(summaryRow("Resolution", device.resolutionW + " × " + device.resolutionH));
        summary.add(summaryRow("Cutouts", String.valueOf(skin.cutouts.size())));
        summary.add(summaryRow("Source", source));
        root.add(FlowLayout.encloseCenter(summary));

        // Big primary "Download skin" button — the only reliably user-gesture
        // path on browsers that blocked the auto-trigger from Finish.
        Button download = new Button("Download skin");
        download.setUIID("SkinDesignerPrimaryButton");
        applyMaterialIcon(download, FontImage.MATERIAL_FILE_DOWNLOAD);
        download.addActionListener(e -> {
            // If we already have generated bytes, re-fire the download from
            // this direct gesture. Otherwise generate and cache first.
            if (!downloadLastSkin()) {
                saveSkinFromUserGesture();
                downloadLastSkin();
            }
        });

        Button back = new Button("Back to editor");
        back.setUIID("SkinDesignerSecondaryButton");
        applyMaterialIcon(back, FontImage.MATERIAL_CHEVRON_LEFT);
        back.addActionListener(e -> goToStep(STEP_EDIT));

        Button restartBtn = new Button("Make another skin");
        restartBtn.setUIID("SkinDesignerSecondaryButton");
        applyMaterialIcon(restartBtn, FontImage.MATERIAL_REFRESH);
        restartBtn.addActionListener(e -> restart());

        Container actions = new Container(new FlowLayout(Component.CENTER));
        actions.add(download);
        actions.add(back);
        actions.add(restartBtn);
        root.add(actions);

        root.setScrollableY(true);
        return root;
    }

    private Container summaryRow(String k, String v) {
        Label kl = new Label(k);
        kl.setUIID("SkinDesignerSummaryKey");
        Label vl = new Label(v);
        vl.setUIID("SkinDesignerSummaryValue");
        Container row = new Container(new BorderLayout());
        row.setUIID("SkinDesignerSummaryRow");
        row.add(BorderLayout.WEST, kl);
        row.add(BorderLayout.EAST, vl);
        return row;
    }

    // ====================================================================
    //  Image upload
    // ====================================================================

    private void pickImage(Runnable onDone) {
        Display.getInstance().openGallery((ee) -> {
            if (ee != null && ee.getSource() != null) {
                try {
                    String fileName = (String) ee.getSource();
                    bodyImage = Image.createImage(fileName);
                    Util.copy(FileSystemStorage.getInstance().openInputStream(fileName),
                            Storage.getInstance().createOutputStream(IMAGE_STORAGE));
                    saveState();
                } catch (IOException err) {
                    Log.e(err);
                    ToastBar.showErrorMessage("Error loading image: " + err);
                }
            }
            if (onDone != null) onDone.run();
        }, Display.GALLERY_IMAGE);
    }

    // ====================================================================
    //  Skin file generation
    // ====================================================================

    private byte[] createSkinBytes() {
        try {
            Image portrait = generatePortraitImage();
            Image landscape = rotate90(portrait);
            Image overlayPortrait = generateOverlay(portrait.getWidth(), portrait.getHeight(),
                    skinBezelInPx(portrait.getWidth(), portrait.getHeight()));
            Image overlayLandscape = rotate90(overlayPortrait);

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(bos)) {
                writeEntry(zos, "skin.png", imageBytes(portrait));
                writeEntry(zos, "skin_l.png", imageBytes(landscape));
                writeEntry(zos, "skin_map.png", imageBytes(overlayPortrait));
                writeEntry(zos, "skin_map_l.png", imageBytes(overlayLandscape));
                if (hasFoldCover()) {
                    Image cover = generateCoverImage();
                    writeEntry(zos, "cover.png", imageBytes(cover));
                    writeEntry(zos, "cover_l.png", imageBytes(rotate90(cover)));
                }

                String themeFile = pickNativeThemeFile(device);
                InputStream is = Display.getInstance().getResourceAsStream(getClass(), "/" + themeFile);
                if (is != null) {
                    zos.putNextEntry(new ZipEntry(themeFile));
                    Util.copyNoClose(is, zos, 8192);
                }

                Properties props = buildProperties(portrait.getWidth(), portrait.getHeight());
                zos.putNextEntry(new ZipEntry("skin.properties"));
                props.store(zos, "Created by the Codename One skin designer");
            }
            return bos.toByteArray();
        } catch (IOException err) {
            Log.e(err);
            ToastBar.showErrorMessage("Error generating skin: " + err);
            return null;
        }
    }

    private void writeEntry(ZipOutputStream zos, String name, byte[] data) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
    }

    private byte[] imageBytes(Image img) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ImageIO.getImageIO().save(img, bo, ImageIO.FORMAT_PNG, 1);
        return bo.toByteArray();
    }

    private int skinBezelInPx(int totalW, int totalH) {
        // Use the SAME formula as generatePortraitImage so safe-area
        // coordinates align with where the screen actually starts in the
        // generated skin image. Previously we mixed two different scaling
        // strategies — buildProperties wrote safePortraitY against
        // bezelPx_a but the image was generated with bezelPx_b — leaving
        // the safe area off by ~10px on high-res devices.
        return Math.round(skin.bezel * pxPerUnit());
    }

    private int skinCornerInPx(int totalW) {
        return Math.round(skin.cornerR * pxPerUnit());
    }

    /// Skin pixels per frame unit. Bezel, corner and cutout sizes are in
    /// units of MM_PER_UNIT millimetres, converted with the device's real
    /// density, so a camera hole or a bezel is the same physical size on
    /// every device. They used to be a 320th of the screen width, which
    /// made a phone's punch hole half again too large and gave a wide
    /// foldable a bezel twice as thick as its body. Without a density, the
    /// old width-based scale is the fallback.
    private float pxPerUnit() {
        if (device.ppi > 0) {
            return (float) (device.ppi * MM_PER_UNIT / 25.4);
        }
        return ((float) device.resolutionW) / DevicePreview.VB_W;
    }

    /// One frame unit, in millimetres: 320 units are a typical phone
    /// screen's width, so presets drawn in the 320-wide preview keep the
    /// proportions they were designed with.
    static final double MM_PER_UNIT = 0.2;

    /**
     * Produces a portrait skin image whose dimensions are
     * {@code device.resolution + 2 * bezelPx}. The screen rectangle (an area
     * with alpha=0) starts at (bezelPx, bezelPx) and spans the full device
     * resolution.
     */
    private Image generatePortraitImage() {
        if (SkinModel.SOURCE_IMAGE.equals(source) && bodyImage != null) {
            return generateImageBased();
        }
        float framePxScale = pxPerUnit();
        int bezelPx = Math.round(skin.bezel * framePxScale);
        int cornerPx = Math.round(skin.cornerR * framePxScale);
        int screenCornerPx = Math.max(0, cornerPx - Math.round(8 * framePxScale));
        int totalW = device.resolutionW + bezelPx * 2;
        int totalH = device.resolutionH + bezelPx * 2;
        int screenY = bezelPx;

        Image base = Image.createImage(totalW, totalH, 0xff121822);
        Graphics g = base.getGraphics();
        g.setAntiAliased(true);
        g.setColor(0x2a2f3a);
        int inset = Math.max(1, totalW / 200);
        g.fillRoundRect(inset, inset, totalW - inset * 2, totalH - inset * 2,
                Math.max(0, (cornerPx - inset) * 2), Math.max(0, (cornerPx - inset) * 2));

        int[] data = base.getRGB();
        applyRoundRectAlphaMask(data, totalW, totalH, 0, 0, totalW, totalH, cornerPx);

        // Carve the screen with rounded corners — the frame material left at
        // the corners gives the visible rounded screen edge.
        carveRoundedScreenRect(data, totalW, totalH, bezelPx, screenY,
                device.resolutionW, device.resolutionH, screenCornerPx);

        applyCutouts(data, totalW, totalH, bezelPx, screenY,
                device.resolutionW, framePxScale);

        return Image.createImage(data, totalW, totalH);
    }

    private Image generateImageBased() {
        float framePxScale = pxPerUnit();
        int bezelPx = Math.round(skin.bezel * framePxScale);
        int cornerPx = Math.round(skin.cornerR * framePxScale);
        int screenCornerPx = Math.max(0, cornerPx - Math.round(8 * framePxScale));
        int totalW = device.resolutionW + bezelPx * 2;
        int totalH = device.resolutionH + bezelPx * 2;
        int screenY = bezelPx;

        Image canvas = Image.createImage(totalW, totalH, 0);
        Graphics g = canvas.getGraphics();
        g.setAntiAliased(true);
        Image scaled = bodyImage.scaledLargerRatio(totalW, totalH);
        int dx = (totalW - scaled.getWidth()) / 2;
        int dy = (totalH - scaled.getHeight()) / 2;
        g.drawImage(scaled, dx, dy);

        int[] data = canvas.getRGB();
        applyRoundRectAlphaMask(data, totalW, totalH, 0, 0, totalW, totalH, cornerPx);
        carveRoundedScreenRect(data, totalW, totalH, bezelPx, screenY,
                device.resolutionW, device.resolutionH, screenCornerPx);
        applyCutouts(data, totalW, totalH, bezelPx, screenY,
                device.resolutionW, framePxScale);
        return Image.createImage(data, totalW, totalH);
    }

    private Image generateOverlay(int totalW, int totalH, int bezelPx) {
        // The screen rect in skin_map.png matches where it lives in
        // skin.png: inset from every edge by the bezel, cutouts included.
        // A cutout is painted ON the screen, so it does not move the
        // screen's origin.
        int screenY = bezelPx;
        Image overlay = Image.createImage(totalW, totalH, 0);
        Graphics g = overlay.getGraphics();
        g.setColor(0x000000);
        g.fillRect(bezelPx, screenY, device.resolutionW, device.resolutionH);
        return overlay;
    }

    /** Carves a rectangular block transparent (alpha=0). Used by the
     *  rounded-corner variant after it decides which pixels lie inside
     *  the rounded shape. */
    @SuppressWarnings("unused")
    private void carveScreenRect(int[] data, int w, int h, int x, int y, int rw, int rh) {
        int x2 = Math.min(w, x + rw);
        int y2 = Math.min(h, y + rh);
        for (int yy = Math.max(0, y); yy < y2; yy++) {
            int row = yy * w;
            for (int xx = Math.max(0, x); xx < x2; xx++) {
                data[row + xx] = 0;
            }
        }
    }

    /** Like {@link #carveScreenRect} but only carves the inside of a
     *  rounded rect — the four corner pixels remain frame material so the
     *  rendered screen looks rounded inside the bezel. */
    private void carveRoundedScreenRect(int[] data, int w, int h,
                                        int x, int y, int rw, int rh, int radius) {
        int r = Math.max(0, Math.min(radius, Math.min(rw, rh) / 2));
        int r2 = r * r;
        int rightInner = x + rw - r - 1;
        int bottomInner = y + rh - r - 1;
        int x2 = Math.min(w, x + rw);
        int y2 = Math.min(h, y + rh);
        for (int yy = Math.max(0, y); yy < y2; yy++) {
            int row = yy * w;
            for (int xx = Math.max(0, x); xx < x2; xx++) {
                if (r == 0) {
                    data[row + xx] = 0;
                    continue;
                }
                int relX = xx - x;
                int relY = yy - y;
                int dx, dy;
                if (relX < r && relY < r) {
                    dx = r - relX; dy = r - relY;
                } else if (xx > rightInner && relY < r) {
                    dx = xx - rightInner; dy = r - relY;
                } else if (relX < r && yy > bottomInner) {
                    dx = r - relX; dy = yy - bottomInner;
                } else if (xx > rightInner && yy > bottomInner) {
                    dx = xx - rightInner; dy = yy - bottomInner;
                } else {
                    data[row + xx] = 0;
                    continue;
                }
                if (dx * dx + dy * dy <= r2) {
                    data[row + xx] = 0;
                }
            }
        }
    }

    /**
     * Paints the cutouts as opaque shapes ON the screen rect -- a notch
     * hanging from the screen's top edge, a Dynamic Island floating below
     * it, a punch-hole camera anywhere inside.
     *
     * <p>Every one of them, notches included, lives inside the display on
     * real hardware: an iPhone 13 Pro Max reports 1284x2778 pixels and the
     * notch eats into the top of that rectangle. Notches used to be drawn
     * into a frame extension ABOVE the screen instead, which made the skin
     * taller than the device, left the status-bar band conspicuously empty,
     * and pushed displayY down by the notch height. That is also why they
     * were excluded from the safe-area top: nothing was covering the screen,
     * so nothing had to be reserved. Now the shape overlaps app content, so
     * buildProperties counts it like any other cutout.</p>
     */
    private void applyCutouts(int[] data, int w, int h,
                              int bezelPx, int screenY, int sw, float scale) {
        for (SkinModel.Cutout c : skin.cutouts) {
            int[] r = cutoutRectPx(c, scale);
            int x0 = bezelPx + r[0];
            int oy = screenY + r[1];
            int cw = r[2];
            int ch = r[3];
            if (SkinModel.CUTOUT_NOTCH.equals(c.type)) {
                // Square top corners flush with the bezel, rounded bottom
                // ones. fillRoundedRect rounds all four, so the top pair is
                // filled back in as a plain rect.
                int rad = Math.max(2, Math.round(8 * scale));
                fillRoundedRect(data, w, h, x0, oy, cw, ch, rad);
                fillRect(data, w, h, x0, oy, cw, Math.min(ch, rad));
            } else if (SkinModel.CUTOUT_ISLAND.equals(c.type)) {
                fillRoundedRect(data, w, h, x0, oy, cw, ch, ch / 2);
            } else if (SkinModel.CUTOUT_HOLE.equals(c.type)) {
                // An ellipse filling the box, which is what DevicePreview
                // draws (g.fillArc with the cutout's w and h). A circle of
                // diameter cw ignored c.h, so a hole taller or wider than it
                // is square painted opaque pixels outside its own rectangle
                // -- and that rectangle is what the simulator hit-tests.
                fillEllipse(data, w, h, x0, oy, cw, ch);
            }
        }
    }

    /**
     * A cutout's bounding box in DISPLAY-relative pixels: {x, y, w, h}, with
     * (0, 0) at the screen's top-left rather than the skin image's.
     *
     * <p>Shared by {@link #applyCutouts} and {@link #buildProperties} so the
     * shape that gets painted and the rectangle written into the
     * {@code cutouts} property are the same rectangle by construction. A
     * notch is anchored to the screen's top edge, so its own offset does not
     * apply.</p>
     */
    private int[] cutoutRectPx(SkinModel.Cutout c, float scale) {
        int cw = Math.round(c.w * scale);
        int ch = Math.round(c.h * scale);
        int ox = device.resolutionW / 2 + Math.round(c.x * scale);
        int y = SkinModel.CUTOUT_NOTCH.equals(c.type) ? 0 : Math.round(c.y * scale);
        return new int[] { ox - cw / 2, y, cw, ch };
    }

    private void applyRoundRectAlphaMask(int[] data, int w, int h,
                                         int x, int y, int rw, int rh, int radius) {
        if (radius <= 0) return;
        int r = Math.min(radius, Math.min(rw, rh) / 2);
        // Every pixel of each r x r corner box, the outermost row and column
        // included, against the arc of a circle centred r in from both
        // edges; coverage is measured at the pixel's centre and edge pixels
        // are faded for a smooth curve. The box used to stop one pixel short
        // of the image edge, which left a square of opaque edge pixels
        // around every rounded corner: a faint rectangle around the device.
        for (int corner = 0; corner < 4; corner++) {
            boolean right = corner == 1 || corner == 3;
            boolean bottom = corner >= 2;
            float cx = right ? x + rw - r : x + r;
            float cy = bottom ? y + rh - r : y + r;
            int bx = right ? x + rw - r : x;
            int by = bottom ? y + rh - r : y;
            for (int py = by; py < by + r; py++) {
                if (py < 0 || py >= h) continue;
                for (int px = bx; px < bx + r; px++) {
                    if (px < 0 || px >= w) continue;
                    float dx = px + 0.5f - cx;
                    float dy = py + 0.5f - cy;
                    float d = (float) Math.sqrt(dx * dx + dy * dy) - r;
                    int i = py * w + px;
                    if (d >= 0.5f) {
                        data[i] = 0;
                    } else if (d > -0.5f) {
                        int a = (data[i] >>> 24) & 0xff;
                        a = Math.round(a * (0.5f - d));
                        data[i] = (a << 24) | (data[i] & 0xffffff);
                    }
                }
            }
        }
    }

    private void fillRect(int[] data, int w, int h, int x, int y, int rw, int rh) {
        int x2 = Math.min(w, x + rw);
        int y2 = Math.min(h, y + rh);
        for (int yy = Math.max(0, y); yy < y2; yy++) {
            for (int xx = Math.max(0, x); xx < x2; xx++) {
                data[yy * w + xx] = 0xff000000;
            }
        }
    }

    private void fillEllipse(int[] data, int w, int h, int x, int y, int rw, int rh) {
        if (rw <= 0 || rh <= 0) return;
        float ax = rw / 2f;
        float by = rh / 2f;
        float cx = x + ax - 0.5f;
        float cy = y + by - 0.5f;
        int x2 = Math.min(w, x + rw);
        int y2 = Math.min(h, y + rh);
        for (int yy = Math.max(0, y); yy < y2; yy++) {
            for (int xx = Math.max(0, x); xx < x2; xx++) {
                float dx = (xx - cx) / ax;
                float dy = (yy - cy) / by;
                if (dx * dx + dy * dy <= 1f) {
                    data[yy * w + xx] = 0xff000000;
                }
            }
        }
    }

    @SuppressWarnings("unused")
    private void fillCircle(int[] data, int w, int h, int cx, int cy, int r) {
        int r2 = r * r;
        for (int yy = Math.max(0, cy - r); yy < Math.min(h, cy + r + 1); yy++) {
            int dy = yy - cy;
            for (int xx = Math.max(0, cx - r); xx < Math.min(w, cx + r + 1); xx++) {
                int dx = xx - cx;
                if (dx * dx + dy * dy <= r2) {
                    data[yy * w + xx] = 0xff000000;
                }
            }
        }
    }

    private void fillRoundedRect(int[] data, int w, int h, int x, int y, int rw, int rh, int r) {
        int x2 = Math.min(w, x + rw);
        int y2 = Math.min(h, y + rh);
        for (int yy = Math.max(0, y); yy < y2; yy++) {
            for (int xx = Math.max(0, x); xx < x2; xx++) {
                int dx = xx - x;
                int dy = yy - y;
                int rrw = rw - 1;
                int rrh = rh - 1;
                int cdx, cdy;
                if (dx < r && dy < r) { cdx = r - dx; cdy = r - dy; }
                else if (dx > rrw - r && dy < r) { cdx = dx - (rrw - r); cdy = r - dy; }
                else if (dx < r && dy > rrh - r) { cdx = r - dx; cdy = dy - (rrh - r); }
                else if (dx > rrw - r && dy > rrh - r) { cdx = dx - (rrw - r); cdy = dy - (rrh - r); }
                else { data[yy * w + xx] = 0xff000000; continue; }
                if (cdx * cdx + cdy * cdy <= r * r) {
                    data[yy * w + xx] = 0xff000000;
                }
            }
        }
    }

    private boolean hasFoldCover() {
        return skin.foldable && skin.coverW > 0 && skin.coverH > 0 && skin.coverPpi > 0;
    }

    /**
     * The cover (outer) display of a foldable, drawn like the shape-based
     * portrait skin at the cover resolution. The simulator reads it as
     * {@code cover.png}, the screen at (bezelPx, bezelPx).
     */
    private Image generateCoverImage() {
        float framePxScale = pxPerUnit();
        int bezelPx = Math.round(skin.bezel * framePxScale);
        int cornerPx = Math.round(skin.cornerR * framePxScale);
        int screenCornerPx = Math.max(0, cornerPx - Math.round(8 * framePxScale));
        int[] body = coverBodySize(bezelPx);
        int totalW = body[0];
        int totalH = body[1];
        int[] cs = coverScreenRect(bezelPx);
        Image base = Image.createImage(totalW, totalH, 0xff121822);
        Graphics g = base.getGraphics();
        g.setAntiAliased(true);
        g.setColor(0x2a2f3a);
        int inset = Math.max(1, totalW / 200);
        g.fillRoundRect(inset, inset, totalW - inset * 2, totalH - inset * 2,
                Math.max(0, (cornerPx - inset) * 2), Math.max(0, (cornerPx - inset) * 2));
        int[] data = base.getRGB();
        applyRoundRectAlphaMask(data, totalW, totalH, 0, 0, totalW, totalH, cornerPx);
        carveRoundedScreenRect(data, totalW, totalH, cs[0], cs[1], cs[2], cs[3],
                Math.min(screenCornerPx, Math.min(cs[2], cs[3]) / 4));
        return Image.createImage(data, totalW, totalH);
    }

    /// The closed device is the folded half of the open one, so its image
    /// is exactly half the inner skin: the 3D fold paints it on the back of
    /// that half, and closing never changes the device's size.
    private int[] coverBodySize(int bezelPx) {
        int totalW = device.resolutionW + bezelPx * 2;
        int totalH = device.resolutionH + bezelPx * 2;
        return skin.foldVertical ? new int[]{totalW / 2, totalH} : new int[]{totalW, totalH / 2};
    }

    /// The cover display inside that half, in skin pixels: its real size
    /// (cover pixels at the cover density) drawn at the inner display's
    /// density, shrunk only if it would not fit inside the bezel. Centred
    /// on a book fold; at the top of a flip, where the small outer screen
    /// of a clamshell sits.
    private int[] coverScreenRect(int bezelPx) {
        int[] body = coverBodySize(bezelPx);
        double k = device.ppi > 0 && skin.coverPpi > 0 ? device.ppi / (double) skin.coverPpi : 1;
        double cw = skin.coverW * k;
        double ch = skin.coverH * k;
        double fit = Math.min(1, Math.min((body[0] - bezelPx * 2) / cw, (body[1] - bezelPx * 2) / ch));
        int w = Math.max(1, (int) Math.round(cw * fit));
        int h = Math.max(1, (int) Math.round(ch * fit));
        int x = (body[0] - w) / 2;
        int y = skin.foldVertical ? (body[1] - h) / 2 : bezelPx;
        return new int[]{x, y, w, h};
    }

    /**
     * Writes the keys the simulator's FoldableSkin reads. Landscape
     * rectangles follow the simulator's clockwise rotation of the portrait
     * image: (x, y, w, h) becomes (H - y - h, x, h, w).
     */
    private void putFoldProperties(Properties p, int totalW, int totalH, int bezelPx) {
        if (!skin.foldable) {
            return;
        }
        p.put("foldable", "true");
        p.put("foldOrientation", skin.foldVertical ? "vertical" : "horizontal");
        p.put("foldType", skin.foldDualScreen ? "dualScreen" : "continuous");
        StringBuilder postures = new StringBuilder("flat");
        if (skin.foldHalf) {
            postures.append(",half");
        }
        if (skin.foldClosed) {
            postures.append(",closed");
        }
        p.put("foldPostures", postures.toString());
        p.put("crease", String.valueOf(skin.foldCrease && !skin.foldDualScreen));
        float framePxScale = pxPerUnit();
        int gap = skin.foldDualScreen ? Math.max(2, Math.round(6 * framePxScale)) : 0;
        int hx;
        int hy;
        int hw;
        int hh;
        if (skin.foldVertical) {
            hx = bezelPx + device.resolutionW / 2 - gap / 2;
            hy = bezelPx;
            hw = gap;
            hh = device.resolutionH;
        } else {
            hx = bezelPx;
            hy = bezelPx + device.resolutionH / 2 - gap / 2;
            hw = device.resolutionW;
            hh = gap;
        }
        p.put("hingePortrait", hx + "," + hy + "," + hw + "," + hh);
        p.put("hingeLandscape", (totalH - hy - hh) + "," + hx + "," + hh + "," + hw);
        if (hasFoldCover()) {
            int[] cs = coverScreenRect(bezelPx);
            int coverH = coverBodySize(bezelPx)[1];
            p.put("coverPortraitScreenX", String.valueOf(cs[0]));
            p.put("coverPortraitScreenY", String.valueOf(cs[1]));
            p.put("coverPortraitScreenWidth", String.valueOf(cs[2]));
            p.put("coverPortraitScreenHeight", String.valueOf(cs[3]));
            // The simulator turns the cover image clockwise for landscape:
            // (x, y, w, h) becomes (H - y - h, x, h, w).
            p.put("coverLandscapeScreenX", String.valueOf(coverH - cs[1] - cs[3]));
            p.put("coverLandscapeScreenY", String.valueOf(cs[0]));
            p.put("coverLandscapeScreenWidth", String.valueOf(cs[3]));
            p.put("coverLandscapeScreenHeight", String.valueOf(cs[2]));
            // The cover is drawn at the inner display's density (see
            // coverScreenRect), so that is the density it reports.
            // Drawn at the inner density, then shrunk to fit if needed: the
            // ppi that keeps the cover's real physical size is the cover's
            // own scaled by how many skin pixels each cover pixel became.
            p.put("coverPpi", String.valueOf(Math.max(1, Math.round(skin.coverPpi * (double) cs[2] / skin.coverW))));
        }
    }

    private Image rotate90(Image src) {
        return src.rotate90Degrees(true);
    }

    private Properties buildProperties(int totalW, int totalH) {
        Properties p = new Properties();
        p.put("touch", "true");
        p.put("platformName", device.platformName);
        p.put("tablet", String.valueOf(device.tablet));
        p.put("systemFontFamily", device.systemFont);
        p.put("proportionalFontFamily", device.proportionalFont);
        p.put("monospaceFontFamily", device.monoFont);
        // Don't write smallFontSize/mediumFontSize/largeFontSize. The
        // simulator (JavaSEPort line ~2870) auto-derives correct sizes
        // from pixelMilliRatio when those are absent:
        //     med = round(2.6 * ppmm), sm = 2 * ppmm, la = 3.3 * ppmm
        // Our DeviceDatabase entries store iOS-style point values
        // (12/15/22), and writing those overrides the simulator's
        // physical-pixel computation — on a 460 ppi device that's a
        // sub-millimeter font and the UI text is unreadable.
        // Also write `ppi` so the simulator computes pixelMilliRatio = ppi/25.4
        // (it prefers `ppi` over `pixelRatio`).
        p.put("ppi", String.valueOf(device.ppi));
        // Keep pixelRatio (= pixels per millimeter) as a fallback for older
        // skin loaders that didn't read `ppi`.
        p.put("pixelRatio", String.valueOf(device.ppi / 25.4));
        p.put("overrideNames", overrideNames(device));

        int bezelPx = skinBezelInPx(totalW, totalH);
        // roundScreen=true switches the simulator from the skin_map-driven
        // path (which clips UI to non-skin pixels) to the display-rect path
        // where the skin is painted *over* the rendered UI (JavaSEPort
        // line ~1622). That overlay rendering is what makes Dynamic Island
        // and other in-screen cutouts appear "floating" on top of the
        // status bar / app content rather than carved out of it.
        p.put("roundScreen", "true");
        p.put("displayX", String.valueOf(bezelPx));
        p.put("displayY", String.valueOf(bezelPx));
        p.put("displayWidth", String.valueOf(device.resolutionW));
        p.put("displayHeight", String.valueOf(device.resolutionH));
        // Every cutout is painted on the screen, so every cutout has to be
        // covered by the safe area or app content renders underneath it --
        // notches included, which is what the OS does on the hardware.
        // Extend safeTop to the lowest cutout edge when that sits below the
        // platform's own status-bar inset.
        //
        // The two quantities being maxed live in DIFFERENT units, so both
        // are converted to pixels first. Cutout geometry is drawn by hand
        // in the 320-wide preview viewbox and scales by vbToPx. The safe
        // insets came from the device catalog in density-independent units
        // (iOS points, Android dp) and scale by the device's density --
        // multiplying those by vbToPx too is what made an iPhone 13 Pro Max
        // reserve 189px where the hardware reserves 141px, and an iPad Pro
        // 12.9 reserve 154px where the hardware reserves 48px.
        float vbToPx = pxPerUnit();
        int cutoutBottomPx = 0;
        for (SkinModel.Cutout c : skin.cutouts) {
            // Measured off the rectangle that actually gets painted and
            // declared, not recomputed from viewbox units: round(y) +
            // round(h) and round(y + h) differ by a pixel often enough, and
            // the difference would leave a cutout edge one pixel below the
            // reserved band.
            int[] r = cutoutRectPx(c, vbToPx);
            int extentPx = r[1] + r[3];
            if (extentPx > cutoutBottomPx) {
                cutoutBottomPx = extentPx;
            }
        }
        double densityScale = device.densityScale;
        int safeTopPx = Math.max(
                (int) Math.round(skin.safeTop * densityScale), cutoutBottomPx);
        int safeBottomPx = (int) Math.round(skin.safeBottom * densityScale);

        // Painting the notch on the screen also puts it on the simulator's
        // input surface: JavaSEPort's round-screen path accepts every
        // coordinate inside the display rect, so without this a click on the
        // opaque notch reaches whatever app content is hidden under it. The
        // skin file had no way to say "these pixels are not display", and
        // skin_map.png cannot stand in for one -- the shipped round skins all
        // carry a map that marks only the screen, so hit-testing against it
        // would also reject the screen's rounded CORNERS, which are real
        // touch surface on the hardware. So declare the cutouts explicitly.
        // A skin without this property behaves exactly as before.
        // Rectangles, not shapes. The simulator rejects the whole box, so a
        // visible corner of the box outside a pill or ellipse is rejected
        // with it. That costs nothing: safeTopPx above is floored at the
        // lowest cutout edge, so every rectangle here lies inside the
        // reserved band, where app content does not render. Carrying the
        // shape instead would mean a second copy of the rasteriser's
        // geometry inside JavaSEPort, free to drift from the one that paints
        // the pixels -- which is what cutoutRectPx exists to prevent. What
        // does matter is that the painted shape never escapes its rectangle,
        // and each branch above stays inside the box it is given.
        StringBuilder cutoutRects = new StringBuilder();
        for (SkinModel.Cutout c : skin.cutouts) {
            int[] r = cutoutRectPx(c, vbToPx);
            if (cutoutRects.length() > 0) {
                cutoutRects.append(';');
            }
            cutoutRects.append(r[0]).append(',').append(r[1]).append(',')
                    .append(r[2]).append(',').append(r[3]);
        }
        if (cutoutRects.length() > 0) {
            p.put("cutouts", cutoutRects.toString());
        }

        // Safe area is consumed by Container.snapToSafeAreaInternal, which
        // treats the rect's X/Y as inset margins from the *display* origin
        // (not the skin image). So write 0,Y,W,H in display-relative coords:
        // origin (0,0) is the screen top-left, Y is the top inset, etc.
        int safeW = device.resolutionW;
        int safeH = Math.max(1, device.resolutionH - safeTopPx - safeBottomPx);
        p.put("safePortraitX", "0");
        p.put("safePortraitY", String.valueOf(safeTopPx));
        p.put("safePortraitWidth", String.valueOf(safeW));
        p.put("safePortraitHeight", String.valueOf(safeH));

        // skin_l.png is skin.png through Image.rotate90Degrees, which maps
        // source (x, y) to (height - 1 - y, x): the portrait TOP row becomes
        // the landscape RIGHT column. So the notch is drawn on the right in
        // landscape, and the top inset has to be the landscape RIGHT inset.
        // Writing it as safeLandscapeX instead reserved the left edge while
        // the notch sat on the right, and app content rendered underneath the
        // opaque shape. snapToSafeAreaInternal derives the right margin as
        // surfaceWidth - width - x, so putting the BOTTOM inset in X leaves
        // exactly safeTopPx on the right.
        int landSafeW = Math.max(1, device.resolutionH - safeTopPx - safeBottomPx);
        int landSafeH = device.resolutionW;
        p.put("safeLandscapeX", String.valueOf(safeBottomPx));
        p.put("safeLandscapeY", "0");
        p.put("safeLandscapeWidth", String.valueOf(landSafeW));
        p.put("safeLandscapeHeight", String.valueOf(landSafeH));

        // bezelPx is unused now that the safe-area coords are display-relative,
        // but skin generation still needs it elsewhere.
        if (bezelPx < 0) { /* keep var alive */ }
        putFoldProperties(p, totalW, totalH, bezelPx);
        return p;
    }

    private String overrideNames(DeviceDatabase.Device d) {
        String form = d.tablet ? "tablet" : "phone";
        String os;
        String last;
        if ("ios".equals(d.platformName)) {
            os = "ios";
            last = d.tablet ? "ipad" : "iphone";
        } else if ("and".equals(d.platformName)) {
            os = "android";
            last = d.tablet ? "android-tablet" : "android-phone";
        } else {
            os = "windows";
            last = "desktop";
        }
        return form + "," + os + "," + last;
    }

    private String pickNativeThemeFile(DeviceDatabase.Device d) {
        if ("ios".equals(d.platformName)) return "iOS7Theme.res";
        if ("and".equals(d.platformName)) return "android_holo_light.res";
        return "winTheme.res";
    }

    private static String sanitize(String name) {
        if (name == null || name.isEmpty()) return "skin";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (isAsciiAlphanumeric(c) || c == '-' || c == '_') {
                sb.append(c);
            } else if (c == ' ') {
                sb.append('-');
            }
        }
        if (sb.length() == 0) sb.append("skin");
        return sb.toString();
    }

    private static boolean isAsciiAlphanumeric(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    // ====================================================================
    //  Theming helpers (light/dark, as the website around the app)
    // ====================================================================

    /** The page keeps its loading screen up until the app says it has painted. */
    private void notifyUiReady() {
        if (websiteTheme != null && websiteTheme.isSupported()) {
            websiteTheme.notifyUiReady();
        }
    }

    private boolean readWebsiteTheme() {
        // The translated app runs in a Web Worker (no window or
        // matchMedia), so the theme of the page around it is
        // read through the WebsiteTheme native interface, whose JavaScript
        // implementation runs on the main-thread front end. On every other
        // platform isSupported() is false and we fall back to Display.isDarkMode().
        if (!websiteThemeChecked) {
            websiteThemeChecked = true;
            websiteTheme = NativeLookup.create(WebsiteTheme.class);
        }
        if (websiteTheme != null && websiteTheme.isSupported()) {
            String theme = websiteTheme.currentTheme();
            if ("dark".equalsIgnoreCase(theme)) return true;
            if ("light".equalsIgnoreCase(theme)) return false;
        }
        Boolean platformDark = Display.getInstance().isDarkMode();
        return platformDark != null && platformDark.booleanValue();
    }

    private void applyDarkRecursive(Component c) {
        String uiid = c.getUIID();
        if (uiid != null) {
            String themed = themedUiid(uiid, websiteDarkMode);
            if (!uiid.equals(themed)) {
                c.setUIID(themed);
            }
        }
        // Hover-card baseUIID may have been captured under the previous
        // theme; recompute against the now-current theme so the hover
        // swap restores to the right variant.
        Object base = c.getClientProperty("baseUIID");
        if (base instanceof String) {
            String rebased = themedUiid((String) base, websiteDarkMode);
            if (!rebased.equals(base)) {
                c.putClientProperty("baseUIID", rebased);
            }
        }
        // Material icons bake the host's bg color into the image. After we
        // swap UIID light->dark, the icon's background is still the old
        // theme's. Re-bake against the now-current style so the icon's
        // transparent area matches the surrounding button.
        Object iconChar = c.getClientProperty("materialIcon");
        if (iconChar instanceof Character && c instanceof Label) {
            Object size = c.getClientProperty("materialIconSize");
            applyMaterialIcon((Label) c, (Character) iconChar, size instanceof Float ? (Float) size : 4f);
        }
        if (c instanceof Container) {
            Container container = (Container) c;
            for (int i = 0; i < container.getComponentCount(); i++) {
                applyDarkRecursive(container.getComponentAt(i));
            }
        }
    }

    /**
     * Sets a material icon on the label and remembers the char so
     * {@link #applyDarkRecursive(Component)} can draw it again in the colors of the
     * other theme. A button gets one for each of its states.
     */
    private static void applyMaterialIcon(Label l, char icon) {
        applyMaterialIcon(l, icon, 4f);
    }

    /** Variant with explicit size in mm. */
    private static void applyMaterialIcon(Label l, char icon, float sizeMM) {
        l.putClientProperty("materialIcon", icon);
        l.putClientProperty("materialIconSize", sizeMM);
        FontImage.setMaterialIcon(l, icon, sizeMM);
    }

    private String themedUiid(String uiid, boolean dark) {
        if (uiid == null || uiid.isEmpty()) return uiid;
        if (!uiid.startsWith("SkinDesigner")) return uiid;
        if (dark) {
            return uiid.endsWith("Dark") ? uiid : uiid + "Dark";
        }
        return uiid.endsWith("Dark") ? uiid.substring(0, uiid.length() - 4) : uiid;
    }

    // ====================================================================
    //  Preset icons
    // ====================================================================

    /** Tiny inline icon for the shape-preset tiles. */
    static final class PresetIcon extends Component {
        private final String id;
        PresetIcon(String id) { this.id = id; }
        @Override
        protected com.codename1.ui.geom.Dimension calcPreferredSize() {
            int s = CN.convertToPixels(8);
            return new com.codename1.ui.geom.Dimension(s, (int) (s * 1.5f));
        }
        @Override
        public void paint(Graphics g) {
            // A phone's proportions, however wide the tile is.
            int rh = getHeight() - 2, rw = rh * 10 / 19;
            g.setColor(0x7F8AA3);
            int rx = getX() + (getWidth() - rw) / 2, ry = getY() + 1;
            int corner = "classic".equals(id) ? rw / 8 : rw / 4;
            g.drawRoundRect(rx, ry, rw, rh, corner * 2, corner * 2);
            g.setColor(getUnselectedStyle().getFgColor());
            switch (id) {
                case "notch": {
                    int nw = rw / 2, nh = Math.max(3, rh / 14);
                    g.fillRoundRect(rx + (rw - nw) / 2, ry + 2, nw, nh, nh, nh);
                    break;
                }
                case "island": {
                    int iw = rw / 3, ih = Math.max(3, rh / 18);
                    g.fillRoundRect(rx + (rw - iw) / 2, ry + ih, iw, ih, ih, ih);
                    break;
                }
                case "hole": {
                    int r = rw / 12;
                    g.fillArc(rx + rw / 2 - r, ry + r * 2, r * 2, r * 2, 0, 360);
                    break;
                }
                case "holeCorner": {
                    int r = rw / 14;
                    g.fillArc(rx + r * 2, ry + r * 2, r * 2, r * 2, 0, 360);
                    break;
                }
                case "classic": {
                    int r = rw / 18;
                    g.drawArc(rx + rw / 2 - r, ry + rh - r * 3, r * 2, r * 2, 0, 360);
                    break;
                }
                default:
                    break;
            }
        }
    }

}
