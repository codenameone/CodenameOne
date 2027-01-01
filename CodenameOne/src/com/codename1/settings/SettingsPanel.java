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
package com.codename1.settings;

import com.codename1.components.SpanLabel;
import com.codename1.components.Switch;
import com.codename1.ui.Button;
import com.codename1.ui.ButtonGroup;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.RadioButton;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.spinner.Picker;

import java.util.ArrayList;
import java.util.List;

/// The settings themselves, as a component: what `SettingsForm` shows, and what an
/// application embeds in a dialog, a sheet or a window of its own. A change is stored the
/// moment it is made; there is no save button.
///
/// Three presentations are offered:
///
/// - `LIST`: every section one after another in one scrolling list, the phone settings
///   screen. This is the default.
/// - `TABS`: a bar of section tabs, each an icon over its name, and below it the settings
///   of the chosen section only -- the shape of a desktop Settings window such as the
///   macOS one. Advanced settings appear in their own section without a switch.
/// - `NAVIGATION`: a list of the sections, each opening a page of its settings, the shape
///   of a tablet or phone settings app. `SettingsForm` sends its back command to the list.
///
/// Searching (`setFilter`) always shows the matches of every section in one list.
///
/// Every row has the same shape: title and description on the left, the control on the
/// right. A choice or a number shows its value with a chevron and opens a picker, or a
/// dialog for free text, when the row is tapped; an action row shows a chevron too.
///
/// The panel styles itself with the UIIDs `SettingsGroupHeader`, `SettingsTitle`,
/// `SettingsDescription`, `SettingsValue`, `SettingsAction`, `SettingsVersion`,
/// `SettingsRow`, `SettingsGroup`, `SettingsSeparator`, `SettingsTabBar`, `SettingsTab` and
/// `SettingsTabSelected` when the theme
/// defines them, and with the theme's list text and tab styles otherwise. Section icons
/// come from `Settings#setGroupIcon(String, char)`. On a desktop a choice opens a
/// popup menu of its options, the current one checked, in `SettingsChoiceItem` (the
/// theme's `MenuItem` otherwise); elsewhere it opens a picker.
///
/// In `TABS` the panel sizes itself from its content, as a desktop Settings window does:
/// as wide as its widest section, as tall as the section shown, and never larger than
/// the area set with `#setFitArea(int, int)` -- the display by default -- in which case
/// the section scrolls. A window holding it re-packs when the section changes
/// (`Dialog#growOrShrink()`), so it resizes from tab to tab.
public class SettingsPanel extends Container {
    /// Every section in one scrolling list.
    public static final int LIST = 0;
    /// A bar of section tabs over the chosen section's settings.
    public static final int TABS = 1;
    /// A list of sections, each opening a page of its settings.
    public static final int NAVIGATION = 2;

    private final Container list;
    private final Container tabBar;
    private final List<ActionListener> sectionListeners = new ArrayList<ActionListener>();
    private boolean advanced;
    private String filter = "";
    private int versionTaps;
    private int presentation;
    private String section;
    private int fitWidth;
    private int fitHeight;
    private int widest = -1;
    private boolean measuring;
    // the rows with a control, which goes beside or under the title by the width there is
    private final List<Container> controlRows = new ArrayList<Container>();
    private final List<Component> controls = new ArrayList<Component>();

    /// Creates the panel in the `LIST` presentation.
    public SettingsPanel() {
        super(new BorderLayout());
        list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        tabBar = new Container(new FlowLayout(Component.CENTER));
        tabBar.setUIID(uiid("SettingsTabBar", "Container"));
        add(BorderLayout.CENTER, list);
        rebuild();
    }

    /// Chooses how the sections are presented.
    ///
    /// #### Parameters
    ///
    /// - `p`: `LIST`, `TABS` or `NAVIGATION`
    public void setPresentation(int p) {
        int oldPresentation = presentation;
        String oldSection = section;
        presentation = p;
        if (p == TABS && section == null) {
            List<String> g = sections();
            section = g.isEmpty() ? null : g.get(0);
        } else if (p == NAVIGATION) {
            section = null;
        }
        rebuildRows();
        if (p != oldPresentation || !(section == null ? oldSection == null : section.equals(oldSection))) {
            fireSection();
        }
    }

    /// The presentation, `LIST`, `TABS` or `NAVIGATION`.
    public int getPresentation() {
        return presentation;
    }

    /// The section shown in the `TABS` and `NAVIGATION` presentations; null in `NAVIGATION`
    /// while the list of sections shows.
    public String getSection() {
        return section;
    }

    /// Shows one section: selects its tab, or opens its page.
    ///
    /// #### Parameters
    ///
    /// - `name`: the section's name, or null for the list of sections in `NAVIGATION`
    public void setSection(String name) {
        section = name;
        rebuildRows();
        fireSection();
    }

    private void fireSection() {
        ActionEvent e = new ActionEvent(this);
        for (ActionListener l : new ArrayList<ActionListener>(sectionListeners)) {
            l.actionPerformed(e);
        }
    }

    /// Listens for the section shown changing, to retitle a window for example.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener; the event's source is this panel
    public void addSectionListener(ActionListener l) {
        sectionListeners.add(l);
    }

    /// Removes a listener `addSectionListener` added.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeSectionListener(ActionListener l) {
        sectionListeners.remove(l);
    }

    // The section of the settings that name no group, where the settings are shown by section
    private static final String UNGROUPED = "General";

    /// The sections that have a setting to show, in registration order.
    ///
    /// #### Returns
    ///
    /// the section names; the settings with no group are in one named General
    public List<String> sections() {
        List<String> out = new ArrayList<String>();
        List<Setting> all = Settings.getAll();
        for (Setting s : all) {
            String g = s.getGroup() == null ? UNGROUPED : s.getGroup();
            if (!out.contains(g) && Settings.isVisible(s, true)) {
                out.add(g);
            }
        }
        return out;
    }

    /// Shows only the settings whose title, description or group contains `text`,
    /// ignoring case. Empty shows all of them.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text to look for
    public void setFilter(String text) {
        filter = text == null ? "" : text;
        rebuild();
    }

    /// Whether advanced settings are shown in the `LIST` presentation.
    ///
    /// #### Returns
    ///
    /// true when they are
    public boolean isShowAdvanced() {
        return advanced;
    }

    /// Shows or hides the advanced settings in the `LIST` presentation.
    ///
    /// #### Parameters
    ///
    /// - `show`: true to show them
    public void setShowAdvanced(boolean show) {
        advanced = show;
        rebuild();
    }

    /// Rebuilds the panel from the registry, for after settings were added or the unlock
    /// state changed.
    public final void rebuild() {
        String before = section;
        if (presentation == NAVIGATION && section != null && !sections().contains(section)) {
            section = null; // nothing is left in it: back to the list
        }
        rebuildRows();
        // the section shown may be gone, or the first one have arrived
        if (!(before == null ? section == null : before.equals(section))) {
            fireSection();
        }
    }

    private void rebuildRows() {
        widest = -1;
        controlRows.clear();
        controls.clear();
        list.removeAll();
        boolean searching = filter.length() > 0;
        boolean sectioned = presentation != LIST && !searching;
        if (presentation == TABS && !searching) {
            if (tabBar.getParent() == null) {
                add(BorderLayout.NORTH, tabBar);
            }
            buildTabs();
        } else if (tabBar.getParent() != null) {
            removeComponent(tabBar);
        }
        if (sectioned && section == null && presentation == NAVIGATION) {
            for (String g : sections()) {
                list.add(sectionRow(g));
            }
            addHideDebug();
            list.add(versionRow());
            refreshLayout();
            return;
        }
        List<Setting> all = Settings.getAll();
        if (sectioned) {
            Container box = groupBox();
            for (Setting s : rowsOf(all, section, true)) {
                addRow(box, row(s));
            }
            closeGroup(box);
            if (presentation == NAVIGATION) {
                // the section's own page; the version stays with the list of sections
                refreshLayout();
                return;
            }
        } else {
            List<String> groups = new ArrayList<String>();
            boolean anyAdvanced = false;
            for (Setting s : all) {
                if (s.getVisibility() == Setting.VISIBILITY_ADVANCED) {
                    anyAdvanced = true;
                }
                String g = s.getGroup();
                if (!groups.contains(g)) {
                    groups.add(g);
                }
            }
            for (String g : groups) {
                List<Setting> rows = rowsOf(all, g, advanced || searching);
                if (rows.isEmpty()) {
                    continue;
                }
                if (g != null) {
                    list.add(groupHeader(g));
                }
                Container box = groupBox();
                for (Setting s : rows) {
                    addRow(box, row(s));
                }
                closeGroup(box);
            }
            if (anyAdvanced && !searching) {
                final Switch sw = new Switch();
                sw.setValue(advanced);
                sw.addChangeListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        setShowAdvanced(sw.isValue());
                    }
                });
                list.add(rowOf("Show advanced settings", null, sw));
            }
        }
        if (!searching) {
            addHideDebug();
        }
        list.add(versionRow());
        refreshLayout();
    }

    // The row that locks the debug settings again, when taps unlocked them.
    private void addHideDebug() {
        if (Settings.isDebugUnlocked()
                && Settings.getDebugUnlock().getMode() == DebugUnlock.TAPS) {
            Button hide = actionButton("Hide debug settings");
            hide.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    Settings.setDebugUnlocked(false);
                    rebuild();
                }
            });
            list.add(rowOf(hide, null, null));
        }
    }

    private void refreshLayout() {
        setShouldCalcPreferredSize(true);
        if (isInitialized()) {
            revalidate();
        }
    }

    /// Sets the area the `TABS` presentation sizes itself to fit, for a panel in a window
    /// smaller than the display. It takes at most nine tenths of the width, and the height
    /// less a fifth of it or 30mm, whichever is more, leaving room for the window's own
    /// title bar, footer and edges.
    ///
    /// #### Parameters
    ///
    /// - `width`: the width in pixels, or 0 for the display's
    /// - `height`: the height in pixels, or 0 for the display's
    public void setFitArea(int width, int height) {
        fitWidth = width;
        fitHeight = height;
        widest = -1;
        placeControls();
        setShouldCalcPreferredSize(true);
    }

    /// The `TABS` presentation is as wide as its widest section and as tall as the one shown,
    /// within the fit area; the other presentations fill what they are given.
    @Override
    protected Dimension calcPreferredSize() {
        if (presentation != TABS || filter.length() > 0) {
            return super.calcPreferredSize();
        }
        Display d = Display.getInstance();
        int maxW = (fitWidth > 0 ? fitWidth : d.getDisplayWidth()) * 9 / 10;
        int areaH = fitHeight > 0 ? fitHeight : d.getDisplayHeight();
        // a fifth of the height, and never less than 30mm, stays for the window's title
        // bar, footer and edges: on a short screen a fraction alone leaves too little
        int maxH = Math.max(0, areaH - Math.max(areaH / 5, d.convertToPixels(30)));
        Style ls = list.getStyle();
        int w = Math.max(tabBar.getOuterPreferredW(),
                widestSection() + ls.getHorizontalPadding() + ls.getHorizontalMargins());
        w = Math.min(w, maxW);
        // lay the section out at that width first: a wrapped description's height depends on it
        list.setWidth(w - ls.getHorizontalMargins());
        list.setHeight(maxH);
        list.layoutContainer();
        list.setShouldCalcPreferredSize(true);
        int h = tabBar.getOuterPreferredH() + list.getOuterPreferredH();
        Style st = getStyle();
        return new Dimension(w + st.getHorizontalPadding(), Math.min(h, maxH) + st.getVerticalPadding());
    }

    // the width of the widest section's rows, descriptions left out since they wrap
    private int widestSection() {
        if (widest >= 0) {
            return widest;
        }
        int w = 0;
        List<Setting> all = Settings.getAll();
        measuring = true;
        try {
            for (String g : sections()) {
                Container probe = new Container(BoxLayout.y());
                if (themed("SettingsGroup")) {
                    probe.setUIID("SettingsGroup");
                }
                for (Setting s : rowsOf(all, g, true)) {
                    probe.add(row(s));
                }
                w = Math.max(w, probe.getOuterPreferredW());
            }
        } finally {
            measuring = false;
        }
        widest = w;
        return w;
    }

    // one tab per section: the icon over the name, the chosen one in the selected style
    private void buildTabs() {
        tabBar.removeAll();
        List<String> groups = sections();
        if (!groups.contains(section)) {
            section = groups.isEmpty() ? null : groups.get(0);
        }
        for (final String g : groups) {
            boolean on = g.equals(section);
            Button tab = new Button(g);
            tab.setUIID(on ? uiid("SettingsTabSelected", "SelectedTab") : uiid("SettingsTab", "Tab"));
            tab.setName("settingsTab." + g);
            tab.setTextPosition(Component.BOTTOM);
            if (!themed("SettingsTab")) {
                // a toolbar tab, not a tab strip: no filled box behind the bar, the chosen
                // one marked by the selected tab's colour alone, as a desktop Settings window
                tab.getAllStyles().setBgTransparency(0);
            }
            char icon = Settings.getGroupIcon(g);
            if (icon != 0) {
                tab.setMaterialIcon(icon, 4);
            }
            tab.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    setSection(g);
                }
            });
            tabBar.add(tab);
        }
    }

    // a row of the list of sections: icon, name and a chevron, tapped as a whole
    private Component sectionRow(final String g) {
        Button b = actionButton(g);
        b.setName("settingsSection." + g);
        char icon = Settings.getGroupIcon(g);
        if (icon != 0) {
            b.setMaterialIcon(icon);
            b.setGap(Display.getInstance().convertToPixels(2));
        }
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                setSection(g);
            }
        });
        return rowOf(b, null, chevron());
    }

    // the chevron that marks a row opening something, in the value style
    private static Label chevron() {
        Label c = new Label();
        c.setUIID(uiid("SettingsValue", "MultiLine2"));
        if (!themed("SettingsValue")) {
            space(c, 0, 0, 0, 0);
        }
        FontImage.setMaterialIcon(c, FontImage.MATERIAL_CHEVRON_RIGHT);
        return c;
    }

    private List<Setting> rowsOf(List<Setting> all, String group, boolean withAdvanced) {
        List<Setting> out = new ArrayList<Setting>();
        for (Setting s : all) {
            boolean sameGroup = group == null ? s.getGroup() == null : group.equals(s.getGroup())
                    || s.getGroup() == null && UNGROUPED.equals(group) && presentation != LIST && filter.length() == 0;
            if (sameGroup && Settings.isVisible(s, withAdvanced) && matches(s)) {
                // Insertion keeps the registration order between equal orders.
                int at = out.size();
                while (at > 0 && out.get(at - 1).getOrder() > s.getOrder()) {
                    at--;
                }
                out.add(at, s);
            }
        }
        return out;
    }

    private boolean matches(Setting s) {
        if (filter.length() == 0) {
            return true;
        }
        return contains(s.getTitle()) || contains(s.getDescription()) || contains(s.getGroup());
    }

    private boolean contains(String text) {
        if (text == null) {
            return false;
        }
        int n = filter.length();
        for (int i = 0; i + n <= text.length(); i++) {
            if (text.regionMatches(true, i, filter, 0, n)) {
                return true;
            }
        }
        return false;
    }

    private static Label label(String text, String uiid, String fallback) {
        Label l = new Label(text);
        l.setUIID(uiid(uiid, fallback));
        return l;
    }

    private static String uiid(String preferred, String fallback) {
        return UIManager.getInstance().isThemeStyleDefined(preferred) ? preferred : fallback;
    }

    /// True when the theme styles `uiid` itself, so the screen must not
    /// override its spacing.
    private static boolean themed(String uiid) {
        return UIManager.getInstance().isThemeStyleDefined(uiid);
    }

    /// Sets padding in millimeters (`UNIT_TYPE_DIPS` is millimeters) and
    /// clears the margin, on every state.
    private static void space(Component c, float top, float bottom, float left, float right) {
        Style s = c.getAllStyles();
        s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        s.setPadding(top, bottom, left, right);
        s.setMargin(0, 0, 0, 0);
    }

    /// The box a group's rows sit in when the theme defines `SettingsGroup`, the inset
    /// rounded panel of a desktop settings window, or the list itself otherwise.
    private Container groupBox() {
        if (!themed("SettingsGroup")) {
            return list;
        }
        Container box = new Container(BoxLayout.y());
        box.setUIID("SettingsGroup");
        return box;
    }

    /// Adds a row to a group, with a `SettingsSeparator` line above every row but the
    /// first when the theme defines one.
    private void addRow(Container box, Component row) {
        if (box != list && box.getComponentCount() > 0 && themed("SettingsSeparator")) { //NOPMD CompareObjectsWithEquals - is it the list itself
            // an empty container: its height is the theme's padding, a hairline
            Container line = new Container();
            line.setUIID("SettingsSeparator");
            box.add(line);
        }
        box.add(row);
    }

    private void closeGroup(Container box) {
        if (box != list && box.getComponentCount() > 0) { //NOPMD CompareObjectsWithEquals - is it the list itself
            list.add(box);
        }
    }

    private static Label groupHeader(String text) {
        Label l = label(text, "SettingsGroupHeader", "MultiLine2");
        if (!themed("SettingsGroupHeader")) {
            // Aligned with the row text, with air above to separate groups.
            space(l, 3.5f, 1, ROW_SIDE, ROW_SIDE);
            l.getAllStyles().setFont(Font.createSystemFont(Font.FACE_SYSTEM,
                    Font.STYLE_BOLD, Font.SIZE_SMALL));
        }
        return l;
    }

    private static final float ROW_SIDE = 3;

    private Container rowOf(String title, String description, Component control) {
        return rowOf(title == null ? null : label(title, "SettingsTitle", "MultiLine1"),
                description, control);
    }

    /// One row: the title and description on the left, the control on the
    /// right and centered vertically. A row whose control is null and whose
    /// title is a button is tapped as a whole.
    private Container rowOf(Component title, String description, Component control) {
        Container text = new Container(BoxLayout.yCenter());
        if (title != null) {
            if (!themed("SettingsTitle")) {
                space(title, 0, 0, 0, 0);
            }
            text.add(title);
        }
        if (description != null && description.length() > 0 && !measuring) {
            SpanLabel d = new SpanLabel(description);
            d.setTextUIID(uiid("SettingsDescription", "MultiLine2"));
            if (!themed("SettingsDescription")) {
                space(d, title == null ? 0 : 0.5f, 0, 0, 0);
                space(d.getTextComponent(), 0, 0, 0, 0);
            }
            text.add(d);
        }
        Container row = new Container(new BorderLayout());
        row.setUIID(uiid("SettingsRow", "Container"));
        if (!themed("SettingsRow")) {
            space(row, 2, 2, ROW_SIDE, ROW_SIDE);
        }
        row.add(BorderLayout.CENTER, text);
        if (control != null) {
            Container east = FlowLayout.encloseRightMiddle(control);
            space(east, 0, 0, 2, 0);
            row.add(BorderLayout.EAST, east);
            if (wide(control)) {
                place(row, east, true);
            }
            if (!measuring) {
                controlRows.add(row);
                controls.add(control);
            }
            if (control instanceof Button) {
                // The value buttons answer a tap anywhere on the row.
                row.setLeadComponent(control);
            }
        }
        if (!(control instanceof Button) && title instanceof Button) {
            // an action or a section: the title is the tap target, the chevron only marks it
            row.setLeadComponent(title);
        }
        return row;
    }

    // A control too wide to sit beside the title (a segmented control on a phone, or in a narrow
    // pane) goes under it: beside it, the title and description were left a few characters wide
    // and wrapped one letter to a line. Only its box's place in the row's layout changes, so an
    // edit in the control goes on.
    private static void place(Container row, Container box, boolean under) {
        BorderLayout l = (BorderLayout) row.getLayout();
        l.removeLayoutComponent(box);
        l.addLayoutComponent(under ? BorderLayout.SOUTH : BorderLayout.EAST, box, row);
        box.setLayout(under ? new FlowLayout() : new FlowLayout(RIGHT, CENTER));
        space(box, under ? 1 : 0, 0, under ? 0 : 2, 0);
        box.setShouldCalcPreferredSize(true);
        row.setShouldCalcPreferredSize(true);
    }

    // Places the controls again for the width there is now.
    private void placeControls() {
        for (int i = 0; i < controls.size(); i++) {
            Component control = controls.get(i);
            Container row = controlRows.get(i);
            boolean under = wide(control);
            if (under != (((BorderLayout) row.getLayout()).getSouth() != null)) {
                place(row, control.getParent(), under);
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public void layoutContainer() {
        placeControls();
        super.layoutContainer();
    }

    // Wider than two fifths of the rows. Tabs size themselves to their rows, so theirs is the
    // width they may take; the other presentations fill what they are given.
    private boolean wide(Component control) {
        int w = getWidth();
        if (w <= 0 || presentation == TABS && filter.length() == 0) {
            w = fitWidth > 0 ? fitWidth * 9 / 10 : Display.getInstance().getDisplayWidth();
        }
        return control.getPreferredW() * 5 > w * 2;
    }

    /// The row for one setting. Private because the constructor builds the
    /// rows: an override would run before the subclass is constructed.
    private Component row(Setting s) {
        String description = s.getDescription();
        if (s.isRequiresRestart()) {
            description = description == null || description.length() == 0
                    ? "Takes effect after a restart"
                    : description + " (takes effect after a restart)";
        }
        if (s instanceof BooleanSetting) {
            return rowOf(s.getTitle(), description, booleanControl((BooleanSetting) s));
        }
        if (s instanceof ChoiceSetting) {
            return rowOf(s.getTitle(), description, choiceControl((ChoiceSetting) s));
        }
        if (s instanceof IntSetting) {
            return rowOf(s.getTitle(), description, intControl((IntSetting) s));
        }
        if (s instanceof DoubleSetting) {
            return rowOf(s.getTitle(), description, doubleControl((DoubleSetting) s));
        }
        if (s instanceof TextSetting) {
            return rowOf(s.getTitle(), description, textControl((TextSetting) s));
        }
        if (s instanceof ActionSetting) {
            Button b = actionButton(s.getTitle());
            b.addActionListener(new RunAction((ActionSetting) s));
            return rowOf(b, description, chevron());
        }
        return rowOf(s.getTitle(), description, new Label(s.getValueAsString()));
    }

    /// A row title that is itself the tap target, for actions.
    private static Button actionButton(String title) {
        Button b = new Button(title);
        b.setUIID(uiid("SettingsAction", "MultiLine1"));
        if (!themed("SettingsAction")) {
            space(b, 0, 0, 0, 0);
            b.getAllStyles().setAlignment(Component.LEFT);
        }
        return b;
    }

    /// Styles a value button: the current value in the secondary text style
    /// with a chevron after it, the way platform settings screens show a value
    /// that opens a chooser.
    private static void styleValue(Button b) {
        b.setUIID(uiid("SettingsValue", "MultiLine2"));
        if (!themed("SettingsValue")) {
            space(b, 0, 0, 0, 0);
        }
        b.setTextPosition(Component.LEFT);
        b.setGap(Display.getInstance().convertToPixels(1));
        b.setMaterialIcon(FontImage.MATERIAL_CHEVRON_RIGHT);
    }

    private static Component booleanControl(final BooleanSetting s) {
        final Switch sw = new Switch();
        sw.setValue(s.get());
        sw.addChangeListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                s.set(sw.isValue());
            }
        });
        return sw;
    }

    private static Component choiceControl(final ChoiceSetting s) {
        if (s.getPresentation() == ChoiceSetting.SEGMENTED) {
            return segmentedControl(s);
        }
        if (Display.getInstance().isDesktop()) {
            return choiceMenu(s);
        }
        final Picker p = new Picker();
        p.setType(Display.PICKER_TYPE_STRINGS);
        String[] labels = new String[s.getChoiceCount()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = s.getChoiceLabel(i);
        }
        p.setStrings(labels);
        p.setSelectedStringIndex(s.getSelectedIndex());
        styleValue(p);
        p.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                int i = p.getSelectedStringIndex();
                if (i >= 0) {
                    s.set(s.getChoiceValue(i));
                }
            }
        });
        return p;
    }

    // a desktop popup button: the value with up and down chevrons, opening a menu of the
    // choices with a check on the current one, as a macOS or Windows popup button does
    private static Component choiceMenu(final ChoiceSetting s) {
        final Button b = new Button(s.getChoiceLabel(Math.max(0, s.getSelectedIndex())));
        b.setName("settingsChoice." + s.getKey());
        styleValue(b);
        b.setMaterialIcon(FontImage.MATERIAL_UNFOLD_MORE);
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                showChoiceMenu(s, b);
            }
        });
        return b;
    }

    private static void showChoiceMenu(final ChoiceSetting s, final Button value) {
        final Dialog menu = new Dialog(BoxLayout.y());
        menu.setNativeWindowMode(false);
        menu.setName("settingsChoiceMenu." + s.getKey());
        menu.setDisposeWhenPointerOutOfBounds(true);
        String item = uiid("SettingsChoiceItem", "MenuItem");
        int selected = s.getSelectedIndex();
        Button current = null;
        for (int i = 0; i < s.getChoiceCount(); i++) {
            final int index = i;
            Button b = new Button(s.getChoiceLabel(i), item);
            b.setName("settingsChoiceItem." + s.getKey() + "." + s.getChoiceValue(i));
            // every row keeps the check's room so the labels line up; only the current one shows it
            FontImage check = FontImage.createMaterial(FontImage.MATERIAL_CHECK, b.getUnselectedStyle());
            b.setIcon(i == selected ? check : Image.createImage(check.getWidth(), check.getHeight(), 0));
            b.setGap(Display.getInstance().convertToPixels(1));
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    menu.dispose();
                    s.set(s.getChoiceValue(index));
                    value.setText(s.getChoiceLabel(index));
                    Container p = value.getParent();
                    if (p != null) {
                        p.revalidate();
                    }
                }
            });
            menu.add(b);
            if (i == selected) {
                current = b;
            }
        }
        // over the button, the current choice on its value, as a desktop popup button opens
        menu.showPopupMenu(value, current);
    }

    // every choice a segment of one row, the chosen one in the selected style: a desktop
    // segmented control, picked with one click rather than through a list
    private static Component segmentedControl(final ChoiceSetting s) {
        final int n = s.getChoiceCount();
        final Container track = new Container(new GridLayout(1, n));
        track.setUIID(uiid("SettingsSegmented", "Container"));
        track.setName("settingsSegmented." + s.getKey());
        final RadioButton[] segments = new RadioButton[n];
        ButtonGroup group = new ButtonGroup();
        for (int i = 0; i < n; i++) {
            final int index = i;
            // a toggle, so the theme's own selected look marks the chosen one
            RadioButton b = new RadioButton(s.getChoiceLabel(i));
            b.setToggle(true);
            group.add(b);
            b.setName("settingsSegment." + s.getKey() + "." + s.getChoiceValue(i));
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    s.set(s.getChoiceValue(index));
                    markSegments(segments, s.getSelectedIndex());
                    track.repaint();
                }
            });
            segments[i] = b;
            track.add(b);
        }
        markSegments(segments, s.getSelectedIndex());
        return track;
    }

    private static void markSegments(RadioButton[] segments, int selected) {
        for (int i = 0; i < segments.length; i++) {
            boolean on = i == selected;
            segments[i].setSelected(on);
            segments[i].setUIID(on ? uiid("SettingsSegmentSelected", "ToggleButton")
                    : uiid("SettingsSegment", "ToggleButton"));
        }
    }

    private static Component intControl(final IntSetting s) {
        // In long: an unbounded int setting spans the whole int range.
        long span = ((long) s.getMax() - (long) s.getMin()) / s.getStep() + 1;
        if (Display.getInstance().isDesktop()) {
            return new Stepper(s);
        }
        if (span <= 1000) {
            int count = (int) span;
            final Picker p = new Picker();
            p.setType(Display.PICKER_TYPE_STRINGS);
            String[] values = new String[count];
            for (int i = 0; i < count; i++) {
                values[i] = String.valueOf(s.getMin() + i * s.getStep());
            }
            p.setStrings(values);
            p.setSelectedString(String.valueOf(s.get()));
            styleValue(p);
            p.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    int i = p.getSelectedStringIndex();
                    if (i >= 0) {
                        s.set(s.getMin() + i * s.getStep());
                    }
                }
            });
            return p;
        }
        // a number pad has no minus sign, and a numeric field refuses one typed
        return new EditValue(s, s.getMin() < 0 ? TextArea.ANY : TextArea.NUMERIC);
    }

    /// A desktop number: a field to type it in and arrows beside it that step it by the
    /// setting's step, as a macOS `NSStepper` beside its field. The field takes the
    /// typed value on Enter or when it loses focus, clamped to the range and snapped to the
    /// step; anything that is not a number puts the stored value back. The parts are named
    /// `settingsStepper.<key>`, with `.field`, `.up` and `.down` after it, and styled
    /// `SettingsStepperField` and `SettingsStepperButton` when the theme has them.
    static final class Stepper extends Container {
        private final IntSetting setting;
        private final TextField field;
        // the text the setting was last shown as, which an untouched field still holds
        private String shown;
        private final Button up;
        private final Button down;

        Stepper(IntSetting s) {
            super(new BorderLayout());
            setting = s;
            setName("settingsStepper." + s.getKey());
            field = new TextField(String.valueOf(s.get()), "", 4, TextArea.NUMERIC) {
                @Override
                public boolean validChar(String c) {
                    return c.charAt(0) == '-' && setting.getMin() < 0 || super.validChar(c);
                }
            };
            field.setName("settingsStepper." + s.getKey() + ".field");
            field.setUIID(uiid("SettingsStepperField", "TextField"));
            field.setAlignment(Component.RIGHT);
            field.setDoneListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    commit();
                }
            });
            field.addFocusListener(new com.codename1.ui.events.FocusListener() {
                @Override
                public void focusGained(Component cmp) {
                }

                @Override
                public void focusLost(Component cmp) {
                    commit();
                }
            });
            String b = uiid("SettingsStepperButton", "Button");
            up = arrow(FontImage.MATERIAL_KEYBOARD_ARROW_UP, b, ".up", 1);
            down = arrow(FontImage.MATERIAL_KEYBOARD_ARROW_DOWN, b, ".down", -1);
            // one capsule holding both halves, as NSStepper draws it, rather than two
            // separate buttons stacked: the capsule carries the frame and the halves are flat
            Container arrows = new Container(new GridLayout(2, 1));
            String capsule = uiid("SettingsStepperCapsule", "Container");
            arrows.setUIID(capsule);
            arrows.setName("settingsStepper." + s.getKey() + ".capsule");
            if (!themed("SettingsStepperCapsule")) {
                Style cs = arrows.getAllStyles();
                cs.setBorder(com.codename1.ui.plaf.RoundRectBorder.create()
                        .cornerRadius(1.2f).strokeColor(0x8a8f99).strokeOpacity(160).stroke(1, false));
                cs.setBgTransparency(0);
                cs.setMarginUnit(Style.UNIT_TYPE_DIPS);
                cs.setMargin(1, 1, 2, 0);
                cs.setPaddingUnit(Style.UNIT_TYPE_DIPS);
                cs.setPadding(1, 1, 0, 0);
            }
            if (!themed("SettingsStepperButton")) {
                flat(up, FontImage.MATERIAL_KEYBOARD_ARROW_UP);
                flat(down, FontImage.MATERIAL_KEYBOARD_ARROW_DOWN);
            }
            arrows.add(up).add(down);
            add(BorderLayout.CENTER, field);
            add(BorderLayout.EAST, arrows);
            refresh();
        }

        private Button arrow(char icon, String uiid, String suffix, final int dir) {
            Button b = new Button("", uiid);
            b.setName("settingsStepper." + setting.getKey() + suffix);
            FontImage.setMaterialIcon(b, icon, 2.2f);
            Style st = b.getAllStyles();
            st.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            st.setPadding(0, 0, 1, 1);
            st.setMargin(0, 0, 0, 0);
            b.setAccessibilityText(dir > 0 ? "Increase" : "Decrease");
            b.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    step(dir);
                }
            });
            return b;
        }

        // a half of the capsule: no frame or fill of its own, so the two halves read as one
        // control
        private static void flat(Button b, char icon) {
            Style st = b.getAllStyles();
            // a filled button's text colour is for its fill; without it the arrow is drawn in
            // the colour of the text beside it
            st.setFgColor(UIManager.getInstance().getComponentStyle("Label").getFgColor());
            st.setBorder(com.codename1.ui.plaf.Border.createEmpty());
            st.setBgTransparency(0);
            FontImage.setMaterialIcon(b, icon, 2.2f);
        }

        /// Steps the value by `dir` steps, within the range.
        void step(int dir) {
            long v = (long) setting.get() + (long) dir * setting.getStep();
            setting.set((int) Math.max(setting.getMin(), Math.min(setting.getMax(), v)));
            refresh();
        }

        // A window or a form that closes takes the field with it, with no Done and no loss of
        // focus. The value is taken once the port has handed over what was typed, which it may do
        // in a call it queues while the field goes, and not while the tree is taken down: a
        // listener of the setting may rebuild it.
        @Override
        protected void deinitialize() {
            super.deinitialize();
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            // a value the application set meanwhile is the later one
                            if (String.valueOf(setting.get()).equals(shown)) {
                                commit();
                            }
                        }
                    });
                }
            });
        }

        /// Takes the value typed into the field.
        void commit() {
            String t = field.getText().trim();
            if (t.equals(shown)) {
                // nothing was typed: a value off the steps is a valid one, an untouched
                // default stays the default, and a value set elsewhere since is not undone
                refresh();
                return;
            }
            long v;
            try {
                v = Long.parseLong(t);
            } catch (NumberFormatException e) {
                refresh();
                return;
            }
            if (v == setting.get()) {
                // the value it has, typed another way
                refresh();
                return;
            }
            v = Math.max(setting.getMin(), Math.min(setting.getMax(), v));
            long off = (v - setting.getMin()) % setting.getStep();
            setting.set((int) (v - off));
            refresh();
        }

        private void refresh() {
            int v = setting.get();
            String t = String.valueOf(v);
            shown = t;
            if (!t.equals(field.getText())) {
                field.setText(t);
            }
            up.setEnabled(v < setting.getMax());
            down.setEnabled(v > setting.getMin());
        }
    }

    private static Component doubleControl(final DoubleSetting s) {
        return new EditValue(s, TextArea.DECIMAL);
    }

    private static Component textControl(final TextSetting s) {
        return new EditValue(s, s.getConstraint());
    }

    /// A value that is edited in a dialog: numbers too wide for a picker,
    /// decimals and text. Showing the value in the row and editing it on tap
    /// keeps every row the same shape, as Android's and iOS's settings screens
    /// do, instead of a text field box in the middle of the list.
    private static final class EditValue extends Button {
        private final Setting setting;
        private final int constraint;

        EditValue(Setting setting, int constraint) {
            this.setting = setting;
            this.constraint = constraint;
            styleValue(this);
            refresh();
            addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    edit();
                }
            });
        }

        private void refresh() {
            String v = setting.getValueAsString();
            if (v == null || v.length() == 0) {
                setText("Not set");
            } else if ((constraint & TextArea.PASSWORD) != 0) {
                setText("********");
            } else {
                setText(v);
            }
        }

        private void edit() {
            String v = setting.getValueAsString();
            boolean secret = (constraint & TextArea.PASSWORD) != 0;
            TextField entry = new TextField(v == null || secret ? "" : v, setting.getTitle(), 20, constraint);
            Command ok = new Command("OK");
            Command clear = new Command("Clear");
            Command picked = secret
                    ? Dialog.show(setting.getTitle(), entry, ok, clear, new Command("Cancel"))
                    : Dialog.show(setting.getTitle(), entry, ok, new Command("Cancel"));
            if (secret && clear.equals(picked)) {
                ((TextSetting) setting).set("");
                refresh();
                return;
            }
            if (!ok.equals(picked)) {
                return;
            }
            String text = entry.getText().trim();
            if (secret && entry.getText().length() == 0) {
                // The field opens empty so the secret is never shown; OK on an
                // untouched field keeps it rather than erasing it. Clear erases.
                return;
            }
            try {
                if (setting instanceof IntSetting) {
                    ((IntSetting) setting).set(Integer.parseInt(text));
                } else if (setting instanceof DoubleSetting) {
                    ((DoubleSetting) setting).set(Double.parseDouble(text));
                } else if (setting instanceof TextSetting) {
                    ((TextSetting) setting).set(entry.getText());
                }
            } catch (NumberFormatException e) {
                // Not a number: the stored value stays.
            }
            refresh();
            Container parent = getParent();
            if (parent != null) {
                parent.revalidate();
            }
        }
    }

    private Component versionRow() {
        Button version = new Button(Settings.getVersionText());
        version.setUIID(uiid("SettingsVersion", "MultiLine2"));
        if (!themed("SettingsVersion")) {
            space(version, 4, 4, ROW_SIDE, ROW_SIDE);
            version.getAllStyles().setAlignment(Component.CENTER);
        }
        version.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                versionTapped();
            }
        });
        return version;
    }

    private void versionTapped() {
        DebugUnlock policy = Settings.getDebugUnlock();
        if (policy.getMode() != DebugUnlock.TAPS || Settings.isDebugUnlocked()) {
            return;
        }
        versionTaps++;
        if (versionTaps < policy.getTaps()) {
            return;
        }
        versionTaps = 0;
        String code = policy.getPasscode();
        if (code != null) {
            TextField entry = new TextField("", "Passcode", 12, TextArea.PASSWORD);
            Command ok = new Command("OK");
            Command picked = Dialog.show("Debug settings", entry, ok, new Command("Cancel"));
            if (!ok.equals(picked) || !code.equals(entry.getText())) {
                return;
            }
        }
        Settings.setDebugUnlocked(true);
        rebuild();
    }

    /// Runs an action setting; static so the button does not hold the form.
    private static final class RunAction implements ActionListener {
        private final ActionSetting action;

        RunAction(ActionSetting action) {
            this.action = action;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            action.run();
        }
    }
}
