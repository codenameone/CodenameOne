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
import com.codename1.io.Preferences;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.events.FocusListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.KeyChord;
import com.codenameone.office.commands.OfficeCommand;

import java.util.ArrayList;
import java.util.List;

/// The inspector every editor docks at the right of its document, as Keynote, Pages and
/// Numbers dock their Format and Document sidebars. It is one design language for the whole
/// suite: the tool bar's pane buttons open and close it (and the same shortcut toggles Format
/// in every editor), a segmented control at its top switches the open pane's tabs, sections
/// fold, and every row is a label in a fixed column with its control filling the rest.
///
/// A subclass says which tabs a pane offers for what is selected ([#tabsFor(String)]), what
/// identifies the controls on screen ([#contentKey()]) and builds a tab's rows
/// ([#buildTab(String)]) out of the row makers here. Every row reads the model back after any
/// change, undo included, and writes through the editor's commands or model, so each change is
/// a step of its undo.
public abstract class InspectorPane extends Container {
    /// The shortcut that toggles the Format pane in every editor: Ctrl+Alt+I, Keynote's
    /// Option-Command-I.
    public static final KeyChord TOGGLE_FORMAT = new KeyChord(KeyChord.CTRL | KeyChord.ALT, 'I');

    private final String prefix;
    private final String[] panes;
    private final char[] icons;
    private final String[] ids;
    private final String prefPane;
    private final String prefWidth;
    private final String prefSection;
    private CommandSet commands;
    private final Container slot = new Container(new BorderLayout());
    private Runnable crowding;
    private final Container tabStrip = new Container(new GridLayout(1, 1), "Segmented");
    private final Container body = new Container(BoxLayout.y());
    private Container group;
    private String pane;
    private String tab;
    private String builtTab;
    private String wantTab;
    private String shownKey;
    private final List<Runnable> syncs = new ArrayList<Runnable>();
    private boolean syncing;
    // true while a tab is being built: a listener fired by building it must not start a
    // second build into the same body, which showed every section twice
    private boolean building;
    private int width;
    private String[] colorNames = {"None"};
    private int[] colorValues = {0};

    /// Makes an inspector.
    ///
    /// #### Parameters
    ///
    /// - `prefix`: the editor's short name, as "deck": names the component and its preferences
    /// - `panes`: the panes' titles, Format first
    /// - `icons`: their tool bar icons
    /// - `ids`: their command ids, as "view.format"
    protected InspectorPane(String prefix, String[] panes, char[] icons, String[] ids) {
        super(new BorderLayout(), "SidePanel");
        this.prefix = prefix;
        this.panes = copy(panes);
        this.icons = new char[icons.length];
        System.arraycopy(icons, 0, this.icons, 0, icons.length);
        this.ids = copy(ids);
        prefPane = "office." + prefix + ".inspector";
        prefWidth = "office." + prefix + ".inspectorWidth";
        prefSection = "office." + prefix + ".inspectorSection.";
        setName(prefix + ".inspector");
        slot.setName(prefix + ".inspectorDock");
        body.setScrollableY(true);
        body.setName("inspector.body");
        tabStrip.setName("inspector.tabs");
        add(BorderLayout.NORTH, tabStrip);
        add(BorderLayout.CENTER, body);
        add(BorderLayout.WEST, grip());
        width = Preferences.get(prefWidth, Shell.mm(70));
    }

    private static String[] copy(String[] a) {
        String[] out = new String[a.length];
        System.arraycopy(a, 0, out, 0, a.length);
        return out;
    }

    /// Adds the panes' commands to the editor's set, which the tool bar, the View menu and the
    /// command search run, and binds [#TOGGLE_FORMAT] to the first.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    public void register(CommandSet set) {
        commands = set;
        for (int i = 0; i < panes.length; i++) {
            final String p = panes[i];
            set.add(new OfficeCommand(ids[i], "View", "Inspector", p, icons[i], a -> toggle(p))
                    .on(() -> p.equals(pane)).keywords("inspector sidebar properties"));
        }
        set.bindChord(TOGGLE_FORMAT, ids[0]);
    }

    /// The command that opens or closes a pane.
    ///
    /// #### Parameters
    ///
    /// - `p`: the pane's title
    ///
    /// #### Returns
    ///
    /// its command id, or null for none
    public String commandFor(String p) {
        for (int i = 0; i < panes.length; i++) {
            if (panes[i].equals(p)) {
                return ids[i];
            }
        }
        return null;
    }

    /// The panes' command ids, Format first, for the tool bar's trailing end.
    ///
    /// #### Returns
    ///
    /// the ids
    public String[] getCommandIds() {
        return copy(ids);
    }

    /// The editor's commands, once registered.
    ///
    /// #### Returns
    ///
    /// the set, or null
    protected CommandSet getCommands() {
        return commands;
    }

    /// Sets the colours a colour well offers; the first is "None" and writes -1.
    ///
    /// #### Parameters
    ///
    /// - `names`: the names, as menus and screen readers say them
    /// - `values`: the RGB values, by the same index
    protected void setPalette(String[] names, int[] values) {
        colorNames = copy(names);
        colorValues = new int[values.length];
        System.arraycopy(values, 0, colorValues, 0, values.length);
    }

    /// Below this window width an open inspector is narrowed and the editor's own side panels
    /// fold, the rule every editor shares.
    ///
    /// #### Parameters
    ///
    /// - `windowWidth`: the window's width in pixels
    ///
    /// #### Returns
    ///
    /// true when the window is too narrow for a document, a side panel and the inspector
    public static boolean isNarrow(int windowWidth) {
        return windowWidth < Shell.mm(220);
    }

    /// What folds the editor's own side panels when the inspector opens in a narrow window, as
    /// the drawing editor's Layers.
    ///
    /// #### Parameters
    ///
    /// - `r`: run when the inspector opens narrow, or null
    public void setCrowding(Runnable r) {
        crowding = r;
    }

    /// The dock to place beside the document; it holds the inspector while a pane is open.
    ///
    /// #### Returns
    ///
    /// the dock
    public Component getDock() {
        return slot;
    }

    /// Opens the pane that was open last time, if any.
    public void restore() {
        // on a phone an open inspector covers the document, so a file never opens behind one
        if (HomeScreen.isNarrow()) {
            return;
        }
        String p = Preferences.get(prefPane, "");
        for (String k : panes) {
            if (k.equals(p)) {
                show(k, null);
            }
        }
    }

    /// The pane showing, or null when closed.
    ///
    /// #### Returns
    ///
    /// the pane
    public String getPane() {
        return pane;
    }

    /// The tab showing in the pane, or null when closed.
    ///
    /// #### Returns
    ///
    /// the tab
    public String getTab() {
        return pane == null ? null : tab;
    }

    /// Opens a pane, or closes it when it is the one showing.
    ///
    /// #### Parameters
    ///
    /// - `p`: the pane
    public void toggle(String p) {
        if (p.equals(pane)) {
            close();
        } else {
            show(p, null);
        }
    }

    /// Opens a pane on a tab.
    ///
    /// #### Parameters
    ///
    /// - `p`: the pane
    /// - `t`: the tab, or null for the one the selection opens on
    public void show(String p, String t) {
        pane = p;
        wantTab = t;
        Preferences.set(prefPane, p);
        if (getParent() == null) {
            slot.add(BorderLayout.CENTER, this);
        }
        // in a narrow window the inspector takes at most two fifths of it and the editor's own
        // side panels fold away, so the document keeps the middle (every editor)
        int window = Display.getInstance().getDisplayWidth();
        boolean narrow = isNarrow(window);
        if (HomeScreen.isNarrow()) {
            // a phone: two fifths of it clipped every field to a few letters and left the
            // document a sliver, so the inspector takes the width, over the document, until
            // its toolbar button closes it again
            setPreferredW(window);
        } else {
            setPreferredW(narrow ? Math.min(width, window * 2 / 5) : width);
        }
        if (narrow && crowding != null) {
            crowding.run();
        }
        shownKey = null;
        refresh();
        revalidateAround();
    }

    /// Closes the inspector.
    public void close() {
        pane = null;
        Preferences.set(prefPane, "");
        if (getParent() != null) {
            slot.removeComponent(this);
        }
        revalidateAround();
        if (commands != null) {
            commands.fireChanged();
        }
    }

    private void revalidateAround() {
        Container p = slot.getParent();
        if (p != null) {
            p.revalidate();
        }
    }

    // the left edge drags the width, as Keynote's sidebar does
    private Component grip() {
        final Label g = new Label(" ", "ToolDivider");
        g.setPreferredW(Math.max(2, CN.convertToPixels(0.8f)));
        g.setDraggable(false);
        g.setFocusable(false);
        g.addPointerDraggedListener(e -> {
            // the pane is the grip's parent; read it through the grip so the listener built in
            // the constructor calls nothing overridable on this
            Container pane = g.getParent();
            if (pane == null) {
                return;
            }
            int right = pane.getAbsoluteX() + pane.getWidth();
            int w = Math.max(Shell.mm(50), Math.min(Shell.mm(140), right - e.getX()));
            if (w != width) {
                width = w;
                setPreferredW(w);
                revalidateAround();
            }
        });
        g.addPointerReleasedListener(e -> Preferences.set(prefWidth, width));
        return g;
    }

    // ---------------------------------------------------------------- what the subclass says

    /// The tabs a pane offers for what is selected now, never empty.
    ///
    /// #### Parameters
    ///
    /// - `p`: the pane
    ///
    /// #### Returns
    ///
    /// the tabs, in the order the segmented control shows them
    protected abstract List<String> tabsFor(String p);

    /// What identifies the controls a tab needs: when it changes, the tab is built again;
    /// otherwise the controls on screen only read their values again.
    ///
    /// #### Returns
    ///
    /// the key of the selection
    protected abstract String contentKey();

    /// Builds a tab's rows with [#section(String)] and the row makers.
    ///
    /// #### Parameters
    ///
    /// - `t`: the tab
    protected abstract void buildTab(String t);

    /// Builds the tab again on the next refresh, as after a change that adds or removes rows.
    protected void invalidateControls() {
        shownKey = null;
    }

    /// Whether the controls are being filled from the model, when a write must not happen.
    ///
    /// #### Returns
    ///
    /// true while syncing
    protected boolean isSyncing() {
        return syncing;
    }

    /// Shows what the selection and the model hold now: a new set of controls when the
    /// selection is another one, otherwise the same controls with their values read again.
    public void refresh() {
        if (pane == null || syncing || building) {
            return;
        }
        List<String> tabs = tabsFor(pane);
        if (wantTab != null && tabs.contains(wantTab)) {
            tab = wantTab;
            wantTab = null;
        } else if (tab == null || !tabs.contains(tab)) {
            tab = tabs.get(0);
        }
        String key = pane + '|' + tab + '|' + contentKey();
        if (!key.equals(shownKey)) {
            shownKey = key;
            rebuild(tabs);
        }
        sync();
    }

    /// Reads every control's value from the model again.
    protected void sync() {
        syncing = true;
        try {
            for (Runnable r : syncs) {
                r.run();
            }
        } finally {
            syncing = false;
        }
        if (commands != null) {
            commands.fireChanged();
        }
    }

    /// Adds what puts the model's value into a control the subclass made itself.
    ///
    /// #### Parameters
    ///
    /// - `r`: run on every sync
    protected void addSync(Runnable r) {
        syncs.add(r);
    }

    private void rebuild(List<String> tabs) {
        syncs.clear();
        tabStrip.removeAll();
        tabStrip.setLayout(new GridLayout(1, Math.max(1, tabs.size())));
        // one tab is a title, not a choice: a lone segment reads as a broken control, so the
        // strip shows only when there is something to switch between (every editor)
        tabStrip.setHidden(tabs.size() < 2);
        tabStrip.setVisible(tabs.size() > 1);
        for (final String t : tabs) {
            Button b = new Button(t, t.equals(tab) ? "SegmentSelected" : "Segment");
            b.setName("inspector.tab:" + t);
            b.setFocusable(false);
            b.addActionListener(e -> {
                tab = t;
                shownKey = null;
                refresh();
            });
            tabStrip.add(b);
        }
        // a rebuild of the tab being read keeps the place in it; another tab starts at its top
        final int keepScroll = tab != null && tab.equals(builtTab) ? body.getScrollY() : 0;
        builtTab = tab;
        body.removeAll();
        group = null;
        building = true;
        try {
            buildTab(tab);
        } finally {
            building = false;
        }
        revalidateAround();
        revalidate();
        if (keepScroll > 0) {
            // removeAll shrank the pane and laid the scroll back to the top: once the new
            // controls are laid out (not now, which may be inside a drag's drop), put the
            // user back where they were
            Display.getInstance().callSerially(() -> {
                body.layoutContainer();
                boolean smooth = body.isSmoothScrolling();
                body.setSmoothScrolling(false);
                body.scrollRectToVisible(0, keepScroll, Math.max(1, body.getWidth()),
                        Math.max(1, body.getHeight()), body);
                body.setSmoothScrolling(smooth);
            });
        }
    }

    // ---------------------------------------------------------------- rows

    /// A number the selection may disagree on.
    public interface Num {
        /// The value, or null when the selection disagrees.
        ///
        /// #### Returns
        ///
        /// the value
        Float get();
    }

    /// Writes a number.
    public interface NumSet {
        /// Writes the value.
        ///
        /// #### Parameters
        ///
        /// - `v`: the value
        void set(float v);
    }

    /// A choice the selection may disagree on.
    public interface Pick {
        /// The chosen index, or -1 when the selection disagrees.
        ///
        /// #### Returns
        ///
        /// the index
        int get();
    }

    /// Writes a choice.
    public interface PickSet {
        /// Writes the choice.
        ///
        /// #### Parameters
        ///
        /// - `index`: the chosen index
        void set(int index);
    }

    /// Whether something is on.
    public interface Flag {
        /// The state.
        ///
        /// #### Returns
        ///
        /// true when on
        boolean get();
    }

    /// An action of a row.
    public interface Act {
        /// Runs it.
        void run();
    }

    /// Starts a disclosure group; the rows after it are its own.
    ///
    /// #### Parameters
    ///
    /// - `title`: the section's title
    ///
    /// #### Returns
    ///
    /// the section
    protected InspectorSection section(String title) {
        if (body.getComponentCount() > 0) {
            body.add(InspectorSection.rule());
        }
        InspectorSection s = new InspectorSection(title, prefSection + tab + "." + title);
        body.add(s.getHead());
        body.add(s.getContent());
        group = s.getContent();
        return s;
    }

    /// Where a row goes: the open section's group, or the pane itself before the first section.
    ///
    /// #### Returns
    ///
    /// the container
    protected Container rows() {
        return group != null ? group : body;
    }

    /// Whether a section of the showing tab is open.
    ///
    /// #### Parameters
    ///
    /// - `title`: the section's title
    ///
    /// #### Returns
    ///
    /// true when its rows show
    public boolean isSectionOpen(String title) {
        for (int i = 0; i < body.getComponentCount(); i++) {
            Component c = body.getComponentAt(i);
            if (("inspector.group:" + title).equals(c.getName())) {
                return !c.isHidden();
            }
        }
        return false;
    }

    /// The width of the label column: every control starts at the same x, whatever its label.
    ///
    /// #### Returns
    ///
    /// pixels
    public static int labelWidth() {
        return Shell.mm(21);
    }

    /// A labelled row: the label right-aligned in its fixed column, the control filling the rest.
    ///
    /// #### Parameters
    ///
    /// - `label`: the label
    /// - `c`: the control
    protected void row(String label, Component c) {
        Label l = new Label(label, "InspectorLabel");
        l.setPreferredW(labelWidth());
        Container r = new Container(new BorderLayout(), "InspectorRow");
        r.add(BorderLayout.WEST, l);
        r.add(BorderLayout.CENTER, c);
        rows().add(r);
    }

    /// The unit a number field's label names, as "Size (pt)" or "Opacity %"; null for none.
    ///
    /// #### Parameters
    ///
    /// - `name`: the field's name
    /// - `label`: its label
    ///
    /// #### Returns
    ///
    /// the unit
    protected String unitOf(String name, String label) {
        int open = label.lastIndexOf(" (");
        if (open > 0 && label.endsWith(")")) {
            return label.substring(open + 2, label.length() - 1);
        }
        if (label.endsWith(" %")) {
            return "%";
        }
        return null;
    }

    private static String bareLabel(String label) {
        int open = label.lastIndexOf(" (");
        if (open > 0 && label.endsWith(")")) {
            return label.substring(0, open);
        }
        if (label.endsWith(" %")) {
            return label.substring(0, label.length() - 2);
        }
        return label;
    }

    /// How far one click of a stepper moves a value.
    ///
    /// #### Parameters
    ///
    /// - `unit`: the field's unit, or null
    /// - `name`: the field's name
    ///
    /// #### Returns
    ///
    /// the step
    protected float stepOf(String unit, String name) {
        return "s".equals(unit) ? 0.1f : 1;
    }

    private Button stepper(char icon, final String label, final float by, final TextField f, final Num get,
            final NumSet put) {
        Button b = new Button("", "InspectorStepper");
        b.setMaterialIcon(icon, 2.2f);
        b.setFocusable(false);
        b.setAccessibilityText(label);
        b.addActionListener(e -> {
            Float v = get.get();
            float base = v != null ? v.floatValue() : Ask.number(f.getText(), 0);
            if (Float.isNaN(base)) {
                base = 0;
            }
            put.set(Math.round((base + by) * 100) / 100f);
        });
        return b;
    }

    /// A control drawn as a macOS pop-up button: rounded, its value at the left and the up-down
    /// chevrons at the right; the whole button opens the menu.
    ///
    /// #### Parameters
    ///
    /// - `b`: the button
    /// - `uiid`: the frame's style, as "PopUpButton" or "ColorWell"
    ///
    /// #### Returns
    ///
    /// the framed button
    public static Container popUp(Button b, String uiid) {
        b.setUIID(uiid + "Text");
        Label chevrons = new Label("", "PopUpChevron");
        chevrons.setMaterialIcon(FontImage.MATERIAL_UNFOLD_MORE, 2.6f);
        Container c = new Container(new BorderLayout(), uiid);
        c.add(BorderLayout.CENTER, b);
        c.add(BorderLayout.EAST, chevrons);
        c.setLeadComponent(b);
        return c;
    }

    /// A colour well's swatch: the colour, or white with a red stroke for none, framed.
    ///
    /// #### Parameters
    ///
    /// - `argb`: the colour
    /// - `none`: true for no colour
    ///
    /// #### Returns
    ///
    /// the image
    public static Image swatch(int argb, boolean none) {
        int w = Shell.mm(9);
        int h = Shell.mm(3.2f);
        Image img = Image.createImage(w, h, 0);
        com.codename1.ui.Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        g.setColor(none ? 0xffffff : argb & 0xffffff);
        g.fillRoundRect(0, 0, w - 1, h - 1, h / 2, h / 2);
        if (none) {
            g.setColor(0xd93025);
            g.drawLine(1, h - 2, w - 2, 1);
        }
        g.setColor(0x9aa1ad);
        g.drawRoundRect(0, 0, w - 1, h - 1, h / 2, h / 2);
        return img;
    }

    /// A number as a field shows it: whole numbers without a fraction.
    ///
    /// #### Parameters
    ///
    /// - `s`: the number
    ///
    /// #### Returns
    ///
    /// the text
    public static String numberLabel(float s) {
        return Math.abs(s - Math.round(s)) < 0.001f ? Integer.toString(Math.round(s)) : Float.toString(s);
    }

    /// A label and stepper row: a number field with its unit and up and down arrows.
    ///
    /// #### Parameters
    ///
    /// - `name`: the field's name
    /// - `label`: the label, its unit in brackets or after a space as "Opacity %"
    /// - `get`: reads the value
    /// - `put`: writes one
    ///
    /// #### Returns
    ///
    /// the field
    protected TextField number(String name, String label, final Num get, final NumSet put) {
        final TextField f = new TextField("", "", 6, TextArea.DECIMAL);
        f.setName(name);
        f.setUIID("InspectorField");
        f.setAccessibilityText(label);
        final Runnable commit = () -> {
            if (syncing) {
                return;
            }
            float n = Ask.number(f.getText(), Float.NaN);
            Float was = get.get();
            if (Float.isNaN(n) || was != null && Math.abs(was - n) < 0.0005f) {
                return;
            }
            put.set(n);
        };
        f.setDoneListener(e -> commit.run());
        f.addActionListener(e -> commit.run());
        f.addFocusListener(new CommitOnLeave(commit));
        syncs.add(() -> {
            if (!f.isEditing()) {
                Float v = get.get();
                f.setText(v == null ? "" : numberLabel(Math.round(v * 100) / 100f));
            }
        });
        String unit = unitOf(name, label);
        float step = stepOf(unit, name);
        Container steps = new Container(BoxLayout.y());
        steps.add(stepper(FontImage.MATERIAL_EXPAND_LESS, "Increase " + bareLabel(label), step, f, get, put));
        steps.add(stepper(FontImage.MATERIAL_EXPAND_MORE, "Decrease " + bareLabel(label), -step, f, get, put));
        Container east = new Container(BoxLayout.xCenter());
        if (unit != null) {
            east.add(new Label(unit, "InspectorUnit"));
        }
        east.add(steps);
        Container cell = new Container(new BorderLayout(), "InspectorNumber");
        cell.add(BorderLayout.CENTER, f);
        cell.add(BorderLayout.EAST, east);
        row(bareLabel(label), cell);
        return f;
    }

    /// Writes a field's value when the field is left, as well as on Return.
    public static final class CommitOnLeave implements FocusListener {
        private final Runnable commit;

        /// Makes the listener.
        ///
        /// #### Parameters
        ///
        /// - `commit`: writes the value
        public CommitOnLeave(Runnable commit) {
            this.commit = commit;
        }

        @Override
        public void focusGained(Component cmp) {
            // nothing until the value is left
        }

        @Override
        public void focusLost(Component cmp) {
            commit.run();
        }
    }

    /// A label and pop-up row that picks one of a few named choices.
    ///
    /// #### Parameters
    ///
    /// - `name`: the button's name
    /// - `label`: the label
    /// - `labels`: the choices
    /// - `get`: reads the choice
    /// - `put`: writes one
    ///
    /// #### Returns
    ///
    /// the button
    protected Button choice(String name, final String label, final String[] labels, final Pick get,
            final PickSet put) {
        final Button b = new Button("", "RaisedButton");
        b.setName(name);
        b.setAccessibilityText(label);
        b.setFocusable(false);
        b.addActionListener(e -> {
            Runnable[] acts = new Runnable[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int at = i;
                acts[i] = () -> put.set(at);
            }
            Ask.choose(b, label, labels, get.get(), acts);
        });
        syncs.add(() -> {
            int i = get.get();
            b.setText(i < 0 || i >= labels.length ? "Mixed" : labels[i]);
        });
        row(label, popUp(b, "PopUpButton"));
        return b;
    }

    /// A font row: the families a pop-up offers, each named in its own words.
    ///
    /// #### Parameters
    ///
    /// - `name`: the button's name
    /// - `fonts`: the families
    /// - `get`: the family in use, or null when the selection disagrees
    /// - `put`: writes a family
    ///
    /// #### Returns
    ///
    /// the button
    protected Button font(String name, final String[] fonts, final Text get, final TextSet put) {
        return choice(name, "Font", fonts, () -> {
            String f = get.get();
            for (int i = 0; f != null && i < fonts.length; i++) {
                if (fonts[i].equalsIgnoreCase(f)) {
                    return i;
                }
            }
            return -1;
        }, i -> put.set(fonts[i]));
    }

    /// A text value the selection may disagree on.
    public interface Text {
        /// The value, or null when the selection disagrees.
        ///
        /// #### Returns
        ///
        /// the text
        String get();
    }

    /// Writes a text value.
    public interface TextSet {
        /// Writes it.
        ///
        /// #### Parameters
        ///
        /// - `v`: the text
        void set(String v);
    }

    /// An alignment row: one toggle per choice, the chosen one on.
    ///
    /// #### Parameters
    ///
    /// - `name`: the row's name; each toggle is named `name + ":" + index`
    /// - `label`: the label
    /// - `icons`: the toggles' icons
    /// - `labels`: what each toggle says to a screen reader
    /// - `get`: the chosen index, or -1
    /// - `put`: writes one
    protected void alignment(String name, String label, char[] icons, String[] labels, final Pick get,
            final PickSet put) {
        Component[] items = new Component[icons.length];
        for (int i = 0; i < icons.length; i++) {
            final int at = i;
            items[i] = toggle(name + ":" + i, labels[i], icons[i], () -> get.get() == at, () -> put.set(at));
        }
        tools(label, items);
    }

    /// A label and colour well row; the well's menu offers the palette and None.
    ///
    /// #### Parameters
    ///
    /// - `name`: the button's name
    /// - `label`: the label
    /// - `get`: the RGB colour, -1 for none, or null when the selection disagrees
    /// - `put`: writes a colour, -1 for none
    ///
    /// #### Returns
    ///
    /// the button
    protected Button color(String name, final String label, final Num get, final NumSet put) {
        final String[] names = colorNames;
        final int[] values = colorValues;
        final Button b = new Button("", "RaisedButton");
        b.setName(name);
        b.setAccessibilityText(label);
        b.setFocusable(false);
        b.addActionListener(e -> {
            Runnable[] acts = new Runnable[names.length];
            for (int i = 0; i < names.length; i++) {
                final int c = i == 0 || i >= values.length ? -1 : values[i];
                acts[i] = () -> put.set(c);
            }
            Ask.choose(b, label, names, -1, acts);
        });
        syncs.add(() -> {
            Float v = get.get();
            // the well shows the colour itself; its name is what a screen reader and a tip say
            if (v == null) {
                b.setText("Mixed");
                b.setIcon(null);
                b.setTooltip(label + ": mixed");
            } else if (v < 0) {
                b.setText("");
                b.setIcon(swatch(0, true));
                b.setTooltip(label + ": none");
            } else {
                int c = (int) v.floatValue();
                b.setText("");
                b.setIcon(swatch(c, false));
                b.setTooltip(label + ": " + colorName(c));
            }
        });
        row(label, popUp(b, "ColorWell"));
        return b;
    }

    private String colorName(int c) {
        for (int i = 1; i < colorNames.length && i < colorValues.length; i++) {
            if (colorValues[i] == c) {
                return colorNames[i];
            }
        }
        StringBuilder b = new StringBuilder("#");
        String h = Integer.toHexString(c & 0xffffff);
        for (int i = h.length(); i < 6; i++) {
            b.append('0');
        }
        return b.append(h).toString();
    }

    /// A tool bar toggle whose state follows the model.
    ///
    /// #### Parameters
    ///
    /// - `name`: the button's name
    /// - `label`: its tip
    /// - `icon`: its icon
    /// - `get`: whether it is on
    /// - `act`: what a click does
    ///
    /// #### Returns
    ///
    /// the toggle, not yet in a row
    protected Button toggle(String name, String label, char icon, final Flag get, final Act act) {
        final Button b = Shell.tool(icon, label, e -> act.run());
        b.setName(name);
        syncs.add(() -> Shell.setOn(b, get.get()));
        return b;
    }

    /// A label and toggle row: a check that follows the model.
    ///
    /// #### Parameters
    ///
    /// - `name`: the toggle's name
    /// - `label`: what it turns on
    /// - `get`: whether it is on
    /// - `act`: flips it
    ///
    /// #### Returns
    ///
    /// the toggle
    protected Button check(String name, String label, final Flag get, final Act act) {
        final Button b = new Button("", "InspectorCheck");
        b.setName(name);
        b.setAccessibilityText(label);
        b.setFocusable(false);
        b.addActionListener(e -> act.run());
        syncs.add(() -> {
            boolean on = get.get();
            // the box alone says it is on, in the accent, as a Numbers check box does; a
            // tinted pill behind the checked one only read as a pressed tool
            String want = on ? "InspectorCheckOn" : "InspectorCheck";
            if (!want.equals(b.getUIID())) {
                b.setUIID(want);
            }
            b.setMaterialIcon(on ? FontImage.MATERIAL_CHECK_BOX : FontImage.MATERIAL_CHECK_BOX_OUTLINE_BLANK, 3f);
        });
        Container c = new Container(new BorderLayout());
        c.add(BorderLayout.WEST, b);
        // the row labels' face, on the box's centre line rather than a field caption's; it
        // wraps, as "Different odd and even pages" was cut off at the inspector's width
        SpanLabel caption = new SpanLabel(label);
        caption.setUIID("Container");
        caption.setTextUIID("InspectorCheckLabel");
        c.add(BorderLayout.CENTER, caption);
        c.setLeadComponent(b);
        row("", c);
        return b;
    }

    /// A tool bar button.
    ///
    /// #### Parameters
    ///
    /// - `name`: the button's name
    /// - `label`: its tip
    /// - `icon`: its icon
    /// - `act`: what a click does
    ///
    /// #### Returns
    ///
    /// the button, not yet in a row
    protected Button action(String name, String label, char icon, final Act act) {
        Button b = Shell.tool(icon, label, e -> act.run());
        b.setName(name);
        return b;
    }

    /// A raised button with a label.
    ///
    /// #### Parameters
    ///
    /// - `name`: the button's name
    /// - `label`: what it says
    /// - `act`: what a click does
    ///
    /// #### Returns
    ///
    /// the button, not yet in a row
    protected Button wide(String name, String label, final Act act) {
        // a bordered, neutral button as the Numbers inspector's: the accent fill outweighed
        // every control above it, and the dark theme's raised button lost its text
        Button b = new Button(label, "InspectorButton");
        b.setName(name);
        b.setFocusable(false);
        b.addActionListener(e -> act.run());
        return b;
    }

    /// A row of buttons under a label.
    ///
    /// #### Parameters
    ///
    /// - `label`: the label, or null for none
    /// - `items`: the buttons
    protected void tools(String label, Component... items) {
        Container c = new Container(new FlowLayout());
        for (Component i : items) {
            c.add(i);
        }
        row(label == null ? "" : label, c);
    }

    /// A read-only value shown between a pair of step buttons, as the decimals a cell shows
    /// between Fewer and More: every stepper shows what it steps.
    ///
    /// #### Parameters
    ///
    /// - `name`: the label's name
    /// - `get`: reads the value; null shows a dash
    ///
    /// #### Returns
    ///
    /// the label, kept current by every sync
    protected Label stepValue(String name, final Num get) {
        final Label l = new Label("", "InspectorUnit");
        l.setName(name);
        syncs.add(() -> {
            Float v = get.get();
            l.setText(v == null ? "-" : numberLabel(v));
        });
        return l;
    }

    /// Runs a command of the editor with a value, as the menus, voice and MCP run it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command
    /// - `arg`: its value, or null
    protected void run(String id, String arg) {
        if (commands != null) {
            commands.run(id, arg);
        }
    }

    /// The editor's short name the inspector was made with.
    ///
    /// #### Returns
    ///
    /// the prefix
    public String getPrefix() {
        return prefix;
    }

    /// The chart an inspector's chart section shows, as the options every editor shares.
    public interface ChartState {
        /// The selected chart.
        ///
        /// #### Returns
        ///
        /// its options, or null when no chart is selected
        com.codename1.presentation.ChartSpec get();
    }

    private static final String[] CHART_GROUPINGS = {"Side by side", "Stacked", "Stacked to 100%"};
    private static final String[] CHART_TRENDS = {"None", "Linear", "Exponential", "Moving average"};

    /// The groupings the chart section and every editor's `chart.grouping` name.
    ///
    /// #### Returns
    ///
    /// a fresh copy
    public static String[] chartGroupings() {
        String[] c = new String[CHART_GROUPINGS.length];
        System.arraycopy(CHART_GROUPINGS, 0, c, 0, c.length);
        return c;
    }

    /// The trendlines the chart section and every editor's `chart.trendline` name.
    ///
    /// #### Returns
    ///
    /// a fresh copy
    public static String[] chartTrends() {
        String[] c = new String[CHART_TRENDS.length];
        System.arraycopy(CHART_TRENDS, 0, c, 0, c.length);
        return c;
    }

    /// The chart section Sheets, Slides and Docs share: type, grouping, trendline, data
    /// labels, legend, the secondary axis of a combo chart and the title. Each row runs the
    /// editor's own `chart.*` command, so a change made here is one an undo, a macro or
    /// voice makes alike.
    ///
    /// #### Parameters
    ///
    /// - `types`: the chart types the editor's `chart.type` takes, by label
    ///
    /// - `state`: the selected chart
    protected void chartSection(final String[] types, final ChartState state) {
        section("Chart");
        choice("chart.type", "Type", types, () -> {
            com.codename1.presentation.ChartSpec c = state.get();
            if (c == null) {
                return -1;
            }
            for (int i = 0; i < types.length; i++) {
                if (types[i].equalsIgnoreCase(c.getKind())) {
                    return i;
                }
            }
            return -1;
        }, i -> run("chart.type", types[i]));
        choice("chart.grouping", "Grouping", CHART_GROUPINGS, () -> {
            com.codename1.presentation.ChartSpec c = state.get();
            return c == null ? -1 : c.getGrouping();
        }, i -> run("chart.grouping", CHART_GROUPINGS[i]));
        choice("chart.trendline", "Trendline", CHART_TRENDS, () -> {
            com.codename1.presentation.ChartSpec c = state.get();
            return c == null ? -1 : c.getTrendline();
        }, i -> run("chart.trendline", CHART_TRENDS[i]));
        check("chart.dataLabels", "Data labels", () -> {
            com.codename1.presentation.ChartSpec c = state.get();
            return c != null && c.isDataLabels();
        }, () -> flip("chart.dataLabels", state.get() != null && state.get().isDataLabels()));
        check("chart.legend", "Legend", () -> {
            com.codename1.presentation.ChartSpec c = state.get();
            return c != null && c.isLegend();
        }, () -> flip("chart.legend", state.get() != null && state.get().isLegend()));
        check("chart.secondaryAxis", "Secondary axis", () -> {
            com.codename1.presentation.ChartSpec c = state.get();
            return c != null && c.isSecondaryAxis();
        }, () -> flip("chart.secondaryAxis", state.get() != null && state.get().isSecondaryAxis()));
        rows().add(wide("chart.title", "Title...", () -> run("chart.title", null)));
    }

    private void flip(String id, boolean on) {
        run(id, on ? "off" : "on");
    }
}
