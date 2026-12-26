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
package com.codenameone.office.commands;

import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.Layout;
import com.codenameone.office.ui.Shell;
import java.util.ArrayList;
import java.util.List;

/// One quiet row of the tools a writer reaches for all day, and nothing else: the rest of an
/// editor's commands are a menu, a search and a side panel away, never a wall of tabs.
///
/// - The row holds the commands named as essential, grouped, plus a menu for each section
///   named as a menu (Insert), so inserting anything is two clicks.
/// - A section that applies only in context (Table) appears as a menu while it applies.
/// - Search finds every command by name, including the ones with no tool.
/// - The panel lists the deeper sections (layout, references, review, view) as rows with
///   their names written out, where there is room to say what each one does.
public final class CommandBar extends Container {
    /// The preference that leaves the row's tools as icons alone; unset, a desktop bar writes
    /// each tool's name under its icon, as Keynote's toolbar does by default.
    public static final String PREF_ICON_ONLY = "office.toolbar.iconOnly";
    // the name under each tool, Keynote's short ones; a command not listed uses its label
    private static final String[][] TOOL_TEXT = {
        {"edit.undo", "Undo"}, {"edit.redo", "Redo"},
        {"slide.new", "Add Slide"}, {"slide.duplicate", "Duplicate"}, {"slide.delete", "Delete"},
        {"insert.textBox", "Text"}, {"insert.rect", "Rectangle"}, {"insert.ellipse", "Ellipse"},
        {"insert.triangle", "Triangle"}, {"arrange.front", "Front"}, {"arrange.back", "Back"},
        {"slide.present", "Play"}, {"view.format", "Format"}, {"view.animate", "Animate"},
        {"view.document", "Document"},
        {"format.bold", "Bold"}, {"format.italic", "Italic"}, {"format.underline", "Underline"},
        {"format.color", "Color"}, {"format.highlight", "Highlight"}, {"para.bullets", "Bullets"},
        {"para.numbering", "Numbers"}, {"para.alignLeft", "Left"}, {"para.alignCenter", "Center"},
        {"para.alignRight", "Right"}, {"para.justify", "Justify"}, {"para.rightToLeft", "Direction"},
        {"insert.link", "Link"}, {com.codenameone.office.ui.CommentCommands.INSERT, "Comment"},
        {"cell.bold", "Bold"}, {"cell.fill", "Fill"}, {"cell.currency", "Currency"},
        {"cell.percent", "Percent"}, {"cell.number", "Number"}, {"cell.format", "Format"},
        {"cell.autoSum", "Sum"}, {"row.insertAbove", "Row"}, {"column.insertLeft", "Column"},
        {"art.select", "Select"}, {"art.rectangle", "Rectangle"}, {"art.ellipse", "Ellipse"},
        {"art.line", "Line"}, {"art.pen", "Pen"}, {"art.text", "Text"}, {"art.insertImage", "Image"},
        {"art.fillColor", "Fill"}, {"art.strokeColor", "Stroke"}, {"art.front", "Front"},
        {"art.back", "Back"}, {"art.panels", "Panels"},
    };
    private final CommandSet commands;
    // icon tools, whose names are written under them while the bar shows text
    private final List<Button> iconTools = new ArrayList<Button>();
    private final List<OfficeCommand> iconCommands = new ArrayList<OfficeCommand>();
    private final List<Button> menuButtons = new ArrayList<Button>();
    private int labelsShown = -1;
    private final Container row = new Container(new StripLayout());
    // the ">>" tool that holds whatever the row has no room for
    private final Button overflow;
    private final List<Component> collapsed = new ArrayList<Component>();
    // the entries pinned at the right (Format, Organize, Sheet) and the divider before them,
    // which go into the ">>" menu when the bar cannot hold them beside undo and redo
    private final List<Component> pinned = new ArrayList<Component>();
    private Container east;
    private int leadCount;
    private boolean pinnedCollapsed;
    private final Container contextual = new Container(BoxLayout.xCenter());
    private final List<Button> tools = new ArrayList<Button>();
    private final List<OfficeCommand> toolCommands = new ArrayList<OfficeCommand>();
    private final List<String> panelSections;
    private final Container panel = new Container(new BorderLayout(), "SidePanel");
    private final Container panelSlot = new Container(new BorderLayout());
    private final Container panelBody = new Container(BoxLayout.y());
    private final Container panelTabs = new Container(BoxLayout.xCenter(), "Segmented");
    private String panelSection;
    private final Button panelToggle;
    private int contextualShown = -1;

    /// A bar over a command set, its tools in one group at the start.
    ///
    /// #### Parameters
    ///
    /// - `commands`: the commands
    /// - `lead`: the commands at the start of the row, such as undo and redo
    /// - `essential`: the ids of the commands that get a tool on the row, in order; null
    ///   between two ids starts a new group
    /// - `menus`: the sections shown on the row as a menu, such as Insert
    /// - `panelSections`: the sections the side panel lists
    public CommandBar(CommandSet commands, List<OfficeCommand> lead, String[] essential, List<String> menus,
            List<String> panelSections) {
        this(commands, lead, essential, new String[0], new String[0], menus, panelSections);
    }

    /// A bar laid out as Keynote, Pages and Numbers lay theirs out: tools at the start, a
    /// centred group, and a group pinned at the end that is always shown whole. When the
    /// start and the centre do not fit they lose tools from their end into a ">>" menu, and
    /// nothing is ever cut off at the window's edge.
    ///
    /// Each entry is a command id, null to start a new group, `menu:<section>` for a menu of a
    /// section, or `pick:<name>:<id>|<id>...` for one tool that opens a menu of those commands
    /// (Keynote's Shape and Media).
    ///
    /// #### Parameters
    ///
    /// - `commands`: the commands
    /// - `lead`: the commands at the very start of the row
    /// - `leading`: the entries at the start
    /// - `centre`: the entries centred in the room left over
    /// - `trailing`: the entries pinned at the end, before search and the side panel
    /// - `menus`: the sections shown at the end of the centre group as a menu, such as Insert
    /// - `panelSections`: the sections the side panel lists
    public CommandBar(CommandSet commands, List<OfficeCommand> lead, String[] leading, String[] centre,
            String[] trailing, List<String> menus, List<String> panelSections) {
        super(new BarLayout(), "CommandBar");
        this.commands = commands;
        this.panelSections = panelSections;
        overflow = Shell.tool(FontImage.MATERIAL_KEYBOARD_DOUBLE_ARROW_RIGHT, "More tools", e -> showOverflow());
        overflow.setName("commands.overflow");
        for (OfficeCommand c : lead) {
            add(row, tool(c), 0);
        }
        leadCount = lead.size();
        addEntries(row, leading, 0);
        // with no centred group the menus and the contextual sections follow the start's tools
        int menuZone = centre.length > 0 ? 1 : 0;
        addEntries(row, centre, 1);
        for (final String m : menus) {
            add(row, Shell.divider(), menuZone);
            add(row, menuButton(m, FontImage.MATERIAL_ADD), menuZone);
        }
        add(row, contextual, menuZone);
        row.add(overflow);

        // search is an icon that opens the command search, so the row keeps its room for tools
        Button search = Shell.tool(FontImage.MATERIAL_SEARCH, "Search commands", e -> TellMe.show(commands));
        search.setTooltip("Search commands (Cmd or Ctrl + /)");
        search.setName("commands.search");
        panelToggle = Shell.tool(FontImage.MATERIAL_TUNE, "More: layout, references, review, view",
                e -> togglePanel());
        panelToggle.setName("commands.panel");
        east = new Container(BoxLayout.xCenter());
        east.add(Shell.divider());
        east.add(search);
        if (trailing.length > 0) {
            int first = east.getComponentCount();
            east.add(Shell.divider());
            addEntries(east, trailing, 2);
            for (int i = first; i < east.getComponentCount(); i++) {
                pinned.add(east.getComponentAt(i));
            }
        }
        east.add(panelToggle);
        add(BorderLayout.CENTER, row);
        add(BorderLayout.EAST, east);

        Label title = new Label("More", "PanelTitle");
        Button close = Shell.tool(FontImage.MATERIAL_CLOSE, "Close", e -> togglePanel());
        Container head = new Container(new BorderLayout());
        head.add(BorderLayout.CENTER, title);
        head.add(BorderLayout.EAST, close);
        // the sections scroll sideways when they do not fit, as on a phone
        Container tabStrip = new Container(BoxLayout.x());
        tabStrip.setScrollableX(true);
        tabStrip.setScrollVisible(false);
        tabStrip.add(panelTabs);
        Container north = BoxLayout.encloseY(head, tabStrip);
        panelBody.setScrollableY(true);
        if (com.codenameone.office.ui.HomeScreen.isNarrow()) {
            panelBody.setScrollVisible(false);
        }
        panel.add(BorderLayout.NORTH, north);
        panel.add(BorderLayout.CENTER, panelBody);
        // wide enough for a command's name written out, never more than most of a phone; set
        // before hiding, because a preferred size set later brings a hidden component back
        panel.setPreferredW(panelWidth());
        if (!panelSections.isEmpty()) {
            panelSection = panelSections.get(0);
        }
        refresh();
        commands.addChangeListener(this::refresh);
    }

    /// The side panel, which the editor's shell places beside the page. Hidden until asked for.
    ///
    /// #### Returns
    ///
    /// the panel
    public Component getPanel() {
        return panelSlot;
    }

    /// Docks an editor's own sidebar at the outer edge of the side panel's place, as Keynote
    /// docks its inspector beside the slide.
    ///
    /// #### Parameters
    ///
    /// - `c`: the sidebar
    public void dock(Component c) {
        panelSlot.add(BorderLayout.EAST, c);
    }

    /// Shows or hides the side panel.
    public void togglePanel() {
        // the panel is in the slot only while it shows: a hidden component in a border layout
        // still took its preferred width
        boolean show = panel.getParent() == null;
        if (com.codenameone.office.ui.HomeScreen.isNarrow() && getComponentForm() != null) {
            toggleSheet(show);
            return;
        }
        if (show) {
            panel.setPreferredW(panelWidth());
            panelSlot.add(BorderLayout.CENTER, panel);
        } else {
            panelSlot.removeComponent(panel);
        }
        Shell.setOn(panelToggle, show);
        if (show) {
            fillPanel();
        }
        Container p = panelSlot.getParent();
        if (p != null) {
            p.animateLayout(180);
        }
    }

    // a phone has no room beside the page, which beside the panel reflowed to a word a
    // line: the panel rises from the bottom over the page instead, and a tap above it or
    // the close button puts it away
    void toggleSheet(boolean show) {
        Form f = getComponentForm();
        Container layer = f.getLayeredPane(CommandBar.class, true);
        if (show) {
            layer.setLayout(new BorderLayout());
            Button scrim = new Button("", "SheetScrim");
            scrim.setFocusable(false);
            scrim.setAccessibilityText("Close");
            // the sheet's own close button says the same: a screen reader read "Close" twice
            scrim.getSemantics().setGrouping(com.codename1.ui.accessibility.AccessibilityGrouping.EXCLUDE_SUBTREE);
            scrim.addActionListener(e -> togglePanel());
            panel.setUIID("BottomSheet");
            panel.setPreferredH(com.codename1.ui.CN.getDisplayHeight() * 3 / 5);
            layer.add(BorderLayout.CENTER, scrim);
            layer.add(BorderLayout.SOUTH, panel);
            fillPanel();
        } else {
            layer.removeAll();
        }
        // A tap on the page above the sheet only puts it away, so nothing it covers can be
        // reached while it shows: a screen reader reads the sheet alone, as a phone's own
        // bottom sheet is read, not the page and the bars under it. Off once it is put away,
        // or the empty layer would be all there is to read.
        layer.getSemantics().setModal(show);
        Shell.setOn(panelToggle, show);
        f.revalidate();
    }

    private static int panelWidth() {
        return Math.min(Shell.mm(78), com.codename1.ui.CN.getDisplayWidth() * 9 / 10);
    }

    /// Whether the side panel is showing.
    ///
    /// #### Returns
    ///
    /// true while it shows
    public boolean isPanelShowing() {
        return panel.getParent() != null;
    }

    /// The commands this bar runs.
    ///
    /// #### Returns
    ///
    /// the command set
    public CommandSet getCommands() {
        return commands;
    }

    /// Shows a section in the side panel, opening it if needed.
    ///
    /// #### Parameters
    ///
    /// - `section`: one of the panel's sections
    public void showSection(String section) {
        panelSection = section;
        if (panel.getParent() == null) {
            togglePanel();
        } else {
            fillPanel();
        }
    }

    private void fillPanel() {
        panelTabs.removeAll();
        for (final String s : panelSections) {
            if (!commands.isShown(s) || commands.groups(s).isEmpty()) {
                continue;
            }
            Button b = new com.codenameone.office.ui.KeyButton(Text.section(s),
                    s.equals(panelSection) ? "SegmentSelected" : "Segment");
            b.setName("panel:" + s);
            b.addActionListener(e -> showSection(s));
            panelTabs.add(b);
        }
        panelBody.removeAll();
        if (panelSection != null) {
            for (List<OfficeCommand> group : commands.groups(panelSection)) {
                panelBody.add(new Label(group.get(0).getGroup(), "MenuHeader"));
                for (OfficeCommand c : group) {
                    panelBody.add(row(c, null));
                }
            }
        }
        panel.revalidateLater();
    }

    private Button row(final OfficeCommand c, final Popover owner) {
        String uiid = c.isToggle() && c.isOn() ? "MenuItemSelected" : "MenuItem";
        final Button b = Shell.button(c.getLabel(), c.getIcon(), uiid, null);
        b.setName(c.getId());
        b.setEnabled(c.isEnabled());
        if (!c.isEnabled() && c.getDisabledReason() != null) {
            b.setTooltip(c.getDisabledReason());
        }
        b.addActionListener(e -> {
            if (owner != null) {
                owner.close();
            }
            if (c.run(owner == null ? b : null)) {
                commands.fireChanged();
            }
        });
        // a long press (or a right click on the desktop) on any menu row is help on that command
        b.addLongPressListener(e -> {
            e.consume();
            if (owner != null) {
                owner.close();
            }
            UsageHelp.show(c, commands);
        });
        return b;
    }

    private Button helpRow(final String section, final Popover owner) {
        final Button b = Shell.button("Help on " + Text.section(section), (char) 0xe887, "MenuItem", null);
        b.setName("help:" + section);
        b.addActionListener(e -> {
            owner.close();
            UsageHelp.showSection(section, commands.groups(section));
        });
        return b;
    }

    private Button menuButton(final String section, char icon) {
        final Button[] holder = new Button[1];
        Button b = Shell.button(section, icon, "ToolLabel", e -> showMenu(holder[0], section));
        b.setName("menu:" + section);
        holder[0] = b;
        menuButtons.add(b);
        return b;
    }

    /// Opens a section's commands as a menu under a component.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: what the menu opens from
    /// - `section`: the section
    public void showMenu(Component anchor, String section) {
        menu(section).show(anchor);
    }

    /// Opens a section's commands as a menu by a rectangle of the screen, such as the caret.
    ///
    /// #### Parameters
    ///
    /// - `at`: the rectangle, in screen coordinates
    /// - `section`: the section
    public void showMenu(com.codename1.ui.geom.Rectangle at, String section) {
        menu(section).show(at);
    }

    private Popover menu(String section) {
        final Popover d = new Popover();
        boolean first = true;
        for (List<OfficeCommand> group : commands.groups(section)) {
            d.getContent().add(new Label(group.get(0).getGroup(), first ? "MenuHeaderFirst" : "MenuHeader"));
            first = false;
            for (OfficeCommand c : group) {
                d.getContent().add(row(c, d));
            }
        }
        d.getContent().add(helpRow(section, d));
        return d;
    }

    private Button tool(final OfficeCommand c) {
        final Button[] holder = new Button[1];
        Button b;
        if (c.isWide() || c.getIcon() == 0) {
            b = new com.codenameone.office.ui.KeyButton(c.getLabel(), "ToolLabel");
            if (c.getIcon() != 0) {
                b.setMaterialIcon(c.getIcon(), 3.4f);
                // its name goes where the other tools put theirs: under the icon while the row
                // shows labels. Left beside the icon, Styles was the one tool that read sideways
                menuButtons.add(b);
                labelsShown = -1;
            }
            b.setTooltip(c.getLabel());
        } else {
            b = Shell.tool(c.getIcon(), c.getLabel(), null);
            iconTools.add(b);
            iconCommands.add(c);
        }
        b.setName(c.getId());
        holder[0] = b;
        b.addActionListener(e -> {
            if (c.run(holder[0])) {
                commands.fireChanged();
            }
        });
        tools.add(b);
        toolCommands.add(c);
        return b;
    }

    /// Brings the tools, the contextual menus and the panel up to date with the editor.
    public void refresh() {
        applyLabels();
        int shown = 0;
        int bit = 1;
        for (String t : commands.tabs()) {
            if (commands.isContextual(t) && commands.isShown(t)) {
                shown |= bit;
            }
            bit <<= 1;
        }
        if (shown != contextualShown) {
            contextualShown = shown;
            contextual.removeAll();
            for (String t : commands.tabs()) {
                if (commands.isContextual(t) && commands.isShown(t) && !commands.groups(t).isEmpty()) {
                    contextual.add(Shell.divider());
                    Button m = menuButton(t, FontImage.MATERIAL_TABLE_CHART);
                    m.setUIID("ToolLabelContext");
                    contextual.add(m);
                }
            }
            revalidateLater();
        }
        for (int i = 0; i < tools.size(); i++) {
            Button b = tools.get(i);
            OfficeCommand c = toolCommands.get(i);
            boolean enabled = c.isEnabled();
            if (b.isEnabled() != enabled) {
                b.setEnabled(enabled);
                b.setTooltip(enabled || c.getDisabledReason() == null ? c.getLabel()
                        : c.getLabel() + ": " + c.getDisabledReason());
            }
            if (c.isToggle()) {
                boolean on = c.isOn();
                if (c.isWide() || c.getIcon() == 0) {
                    String want = on ? "ToolLabelOn" : "ToolLabel";
                    if (!want.equals(b.getUIID())) {
                        b.setUIID(want);
                        b.repaint();
                    }
                } else {
                    Shell.setOn(b, on);
                }
            }
        }
        if (panel.getParent() != null) {
            fillPanel();
        }
    }

    /// Whether the bars write each tool's name under its icon: on a desktop, unless the
    /// person chose Icon Only in Customize Toolbar. A phone's row has no room for them.
    ///
    /// #### Returns
    ///
    /// true for icon and text
    public static boolean showsLabels() {
        return !com.codenameone.office.ui.HomeScreen.isNarrow()
                && !com.codename1.io.Preferences.get(PREF_ICON_ONLY, false);
    }

    /// The name a tool shows under its icon.
    ///
    /// #### Parameters
    ///
    /// - `c`: the command
    ///
    /// #### Returns
    ///
    /// a word or two
    public static String toolText(OfficeCommand c) {
        for (String[] t : TOOL_TEXT) {
            if (t[0].equals(c.getId())) {
                return t[1];
            }
        }
        return c.getLabel();
    }

    // icon and text, or icon only, as the preference says; done again only when it changed
    private void applyLabels() {
        int want = showsLabels() ? 1 : 0;
        if (want == labelsShown) {
            return;
        }
        labelsShown = want;
        for (int i = 0; i < iconTools.size(); i++) {
            Button b = iconTools.get(i);
            b.setText(want == 1 ? toolText(iconCommands.get(i)) : "");
            b.setTextPosition(Component.BOTTOM);
            b.setGap(want == 1 ? com.codename1.ui.CN.convertToPixels(0.6f) : 0);
        }
        for (Button m : menuButtons) {
            // a menu reads like the tools beside it: its name under its icon
            m.setTextPosition(want == 1 ? Component.BOTTOM : Component.RIGHT);
        }
        revalidateLater();
    }

    /// The tool a command is drawn as on the row, for a test or an agent to find.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command
    ///
    /// #### Returns
    ///
    /// the tool, or null when it has no tool on the row
    public Component toolFor(String id) {
        for (int i = 0; i < tools.size(); i++) {
            if (toolCommands.get(i).getId().equals(id)) {
                return tools.get(i);
            }
        }
        return null;
    }
    // the icons of the menus and pickers a bar names in its entries
    private static final String[] ENTRY_NAMES = {"View", "Zoom", "Shape", "Media", "Insert", "Arrange"};
    private static final char[] ENTRY_ICONS = {FontImage.MATERIAL_VIEW_SIDEBAR, FontImage.MATERIAL_ZOOM_IN,
        FontImage.MATERIAL_CATEGORY, FontImage.MATERIAL_PERM_MEDIA, FontImage.MATERIAL_ADD,
        FontImage.MATERIAL_FLIP_TO_FRONT};
    /// The client property a tool the row had no room for carries: the ">>" tool that now
    /// holds it, for a tour to point at instead.
    public static final String COLLAPSED_INTO = "office.collapsedInto";
    private static final String ZONE = "office.zone";
    private static final String PICK = "office.pick";
    private static final String SECTION = "office.section";

    private static char entryIcon(String name) {
        for (int i = 0; i < ENTRY_NAMES.length; i++) {
            if (ENTRY_NAMES[i].equals(name)) {
                return ENTRY_ICONS[i];
            }
        }
        return FontImage.MATERIAL_MORE_HORIZ;
    }

    private static void add(Container to, Component c, int zone) {
        c.putClientProperty(ZONE, Integer.valueOf(zone));
        to.add(c);
    }

    private void addEntries(Container to, String[] entries, int zone) {
        boolean groupStart = false;
        boolean any = false;
        for (String e : entries) {
            if (e == null) {
                groupStart = true;
                continue;
            }
            Component c = entry(e);
            if (c == null) {
                continue;
            }
            if (groupStart && any) {
                add(to, Shell.divider(), zone);
            }
            groupStart = false;
            any = true;
            add(to, c, zone);
        }
    }

    // a tool, a menu or a picker for one entry; null for a command the editor does not have
    private Component entry(String e) {
        if (e.startsWith("menu:")) {
            final String section = e.substring(5);
            if (commands.groups(section).isEmpty()) {
                return null;
            }
            // drawn as a tool, its name under its icon like the tools beside it
            OfficeCommand open = new OfficeCommand("menu:" + section, section, section, section,
                    entryIcon(section), a -> {
                        if (a != null) {
                            showMenu(a, section);
                        }
                    });
            Button b = tool(open);
            b.putClientProperty(SECTION, section);
            return b;
        }
        if (e.startsWith("pick:")) {
            int colon = e.indexOf(':', 5);
            final String name = e.substring(5, colon);
            final List<OfficeCommand> picks = new ArrayList<OfficeCommand>();
            int at = colon + 1;
            while (at <= e.length()) {
                int bar = e.indexOf('|', at);
                int end = bar < 0 ? e.length() : bar;
                OfficeCommand c = commands.get(e.substring(at, end));
                if (c != null) {
                    picks.add(c);
                }
                at = end + 1;
            }
            if (picks.isEmpty()) {
                return null;
            }
            final OfficeCommand pick = new OfficeCommand(pickId(name), picks.get(0).getTab(), name, name,
                    entryIcon(name), a -> showPick(a, name, picks));
            Button b = tool(pick);
            b.putClientProperty(PICK, picks);
            return b;
        }
        OfficeCommand c = commands.get(e);
        if (c == null) {
            return null;
        }
        return tool(c);
    }

    // the name a picker's tool goes by, for tours and tests: insert.shapes, insert.media
    private static String pickId(String name) {
        if ("Shape".equals(name)) {
            return "insert.shapes";
        }
        if ("Media".equals(name)) {
            return "insert.media";
        }
        if ("Zoom".equals(name)) {
            return "view.zoomMenu";
        }
        return "pick." + name;
    }

    private void showPick(Component anchor, String name, List<OfficeCommand> picks) {
        Popover d = new Popover();
        d.getContent().add(new Label(name, "MenuHeaderFirst"));
        for (OfficeCommand c : picks) {
            d.getContent().add(row(c, d));
        }
        if (anchor != null) {
            d.show(anchor);
        }
    }

    // the ">>" menu: everything the row had no room for, in the row's order
    /// Undo and redo are a pair, and on a phone the entries pinned at the right left room for
    /// undo and the ">>" menu alone. When the bar cannot hold the lead tools and ">>" beside
    /// them, the pinned entries leave the bar for the ">>" menu. Decided from the bar's width
    /// alone, so laying out again never flips it back.
    void fitPinned() {
        if (pinned.isEmpty() || leadCount == 0) {
            return;
        }
        int pinnedW = 0;
        for (Component c : pinned) {
            pinnedW += outerW(c);
        }
        int eastW = outerW(east) + (pinnedCollapsed ? pinnedW : 0);
        int need = row.getStyle().getHorizontalPadding() + row.getStyle().getHorizontalMargins() + outerW(overflow);
        for (int i = 0; i < leadCount && i < row.getComponentCount(); i++) {
            need += outerW(row.getComponentAt(i));
        }
        boolean collapse = getWidth() - getStyle().getHorizontalPadding() < eastW + need;
        if (collapse == pinnedCollapsed) {
            return;
        }
        pinnedCollapsed = collapse;
        if (collapse) {
            for (Component c : pinned) {
                east.removeComponent(c);
            }
        } else {
            int at = east.getComponentIndex(panelToggle);
            for (Component c : pinned) {
                east.addComponent(at++, c);
            }
        }
        east.setShouldCalcPreferredSize(true);
        row.setShouldCalcPreferredSize(true);
    }

    // CommandBar's own layout: a border layout that first settles whether the pinned entries fit
    private static final class BarLayout extends BorderLayout {
        @Override
        public void layoutContainer(Container parent) {
            if (parent instanceof CommandBar) {
                ((CommandBar) parent).fitPinned();
            }
            super.layoutContainer(parent);
        }
    }

    private void showOverflow() {
        Popover d = new Popover();
        boolean first = true;
        for (Component k : collapsed) {
            Object pick = k.getClientProperty(PICK);
            Object section = k.getClientProperty(SECTION);
            if (k == contextual) { //NOPMD CompareObjectsWithEquals - the same component
                for (String t : commands.tabs()) {
                    if (commands.isContextual(t) && commands.isShown(t)) {
                        first = overflowSection(d, t, first);
                    }
                }
            } else if (pick instanceof List) {
                String name = k instanceof Button ? ((Button) k).getTooltip() : "";
                d.getContent().add(new Label(name, first ? "MenuHeaderFirst" : "MenuHeader"));
                first = false;
                for (Object o : (List<?>) pick) {
                    if (o instanceof OfficeCommand) {
                        d.getContent().add(row((OfficeCommand) o, d));
                    }
                }
            } else if (section instanceof String) {
                first = overflowSection(d, (String) section, first);
            } else {
                int i = tools.indexOf(k);
                if (i >= 0) {
                    d.getContent().add(row(toolCommands.get(i), d));
                }
            }
        }
        d.show(overflow);
    }

    private boolean overflowSection(Popover d, String section, boolean first) {
        d.getContent().add(new Label(Text.section(section), first ? "MenuHeaderFirst" : "MenuHeader"));
        for (List<OfficeCommand> group : commands.groups(section)) {
            for (OfficeCommand c : group) {
                d.getContent().add(row(c, d));
            }
        }
        return false;
    }

    /// The tools the row has no room for at its present width, which the ">>" menu holds.
    ///
    /// #### Returns
    ///
    /// the collapsed components, in the row's order
    public List<Component> getCollapsed() {
        return new ArrayList<Component>(collapsed);
    }

    /// Lays the row out: the start's tools from the left, the centre's centred in the room
    /// left, and when they do not fit, tools leave from the end into the ">>" menu, whose
    /// tool then sits at the end. A divider shows only between two tools that show.
    private final class StripLayout extends Layout {
        @Override
        public void layoutContainer(Container parent) {
            int left = parent.getStyle().getPaddingLeftNoRTL();
            int avail = parent.getLayoutWidth() - left - parent.getStyle().getPaddingRightNoRTL();
            int top = parent.getStyle().getPaddingTop();
            int height = parent.getLayoutHeight() - top - parent.getStyle().getPaddingBottom();
            int n = parent.getComponentCount();
            boolean[] keep = new boolean[n];
            boolean[] shown = new boolean[n];
            for (int i = 0; i < n; i++) {
                keep[i] = parent.getComponentAt(i) != overflow; //NOPMD CompareObjectsWithEquals - the same component
            }
            int ow = outerW(overflow);
            boolean any = pinnedCollapsed;
            while (true) {
                int total = shown(parent, keep, shown);
                if (total + (any ? ow : 0) <= avail) {
                    break;
                }
                int drop = -1;
                for (int i = n - 1; i >= 0; i--) {
                    Component c = parent.getComponentAt(i);
                    if (keep[i] && !isDivider(c)) {
                        drop = i;
                        break;
                    }
                }
                if (drop < 0) {
                    break;
                }
                keep[drop] = false;
                any = true;
            }
            int startW = 0;
            int centreW = 0;
            for (int i = 0; i < n; i++) {
                if (shown[i]) {
                    if (zone(parent.getComponentAt(i)) == 1) {
                        centreW += outerW(parent.getComponentAt(i));
                    } else {
                        startW += outerW(parent.getComponentAt(i));
                    }
                }
            }
            int room = avail - (any ? ow : 0);
            // centred in the whole bar, as Keynote centres its middle group in the window
            int centreX = Math.max(startW, (CommandBar.this.getWidth() - centreW) / 2 - parent.getX() - left);
            if (centreX + centreW > room) {
                centreX = Math.max(startW, room - centreW);
            }
            int x = left;
            int cx = left + centreX;
            collapsed.clear();
            for (int i = 0; i < n; i++) {
                Component c = parent.getComponentAt(i);
                if (c == overflow) { //NOPMD CompareObjectsWithEquals - the same component
                    continue;
                }
                if (!shown[i]) {
                    if (!isDivider(c) && c.getPreferredW() > 0) {
                        collapsed.add(c);
                        c.putClientProperty(COLLAPSED_INTO, overflow);
                    }
                    hide(c);
                    continue;
                }
                c.putClientProperty(COLLAPSED_INTO, null);
                c.setVisible(true);
                if (zone(c) == 1) {
                    cx = place(c, cx, top, height);
                } else {
                    x = place(c, x, top, height);
                }
            }
            for (Component c : pinned) {
                if (pinnedCollapsed && !isDivider(c)) {
                    collapsed.add(c);
                    c.putClientProperty(COLLAPSED_INTO, overflow);
                } else {
                    c.putClientProperty(COLLAPSED_INTO, null);
                }
            }
            if (any) {
                overflow.setVisible(true);
                place(overflow, left + avail - ow, top, height);
            } else {
                hide(overflow);
            }
        }

        // a tool that does not fit is hidden AND sized 0x0, so its stale bounds can never take
        // a click; the overflow button lists it
        private void hide(Component c) {
            c.setVisible(false);
            c.setX(0);
            c.setY(0);
            c.setWidth(0);
            c.setHeight(0);
        }

        private int place(Component c, int x, int top, int height) {
            int w = c.getPreferredW();
            int h = Math.min(height, c.getPreferredH());
            int ml = c.getStyle().getMarginLeftNoRTL();
            c.setX(x + ml);
            c.setWidth(w);
            c.setHeight(h);
            c.setY(top + (height - h) / 2);
            return x + outerW(c);
        }

        // which components show when `keep` are kept, and their width
        private int shown(Container parent, boolean[] keep, boolean[] shown) {
            int n = parent.getComponentCount();
            int total = 0;
            boolean afterTool = false;
            for (int i = 0; i < n; i++) {
                Component c = parent.getComponentAt(i);
                shown[i] = false;
                if (!keep[i]) {
                    continue;
                }
                if (isDivider(c)) {
                    boolean next = false;
                    for (int j = i + 1; j < n; j++) {
                        Component d = parent.getComponentAt(j);
                        if (!isDivider(d) && d != overflow && d.getPreferredW() > 0) { //NOPMD CompareObjectsWithEquals - the same component
                            next = keep[j];
                            break;
                        }
                    }
                    shown[i] = afterTool && next && zone(c) == zoneBefore(parent, i);
                    if (shown[i]) {
                        afterTool = false;
                    }
                } else {
                    shown[i] = true;
                    if (c.getPreferredW() > 0) {
                        afterTool = true;
                    }
                }
                if (shown[i]) {
                    total += outerW(c);
                }
            }
            return total;
        }

        // the zone of the nearest tool before a divider, so a divider never opens a group
        private int zoneBefore(Container parent, int i) {
            for (int j = i - 1; j >= 0; j--) {
                Component c = parent.getComponentAt(j);
                if (!isDivider(c)) {
                    return zone(c);
                }
            }
            return -1;
        }

        @Override
        public Dimension getPreferredSize(Container parent) {
            int w = 0;
            int h = 0;
            for (int i = 0; i < parent.getComponentCount(); i++) {
                Component c = parent.getComponentAt(i);
                if (c != overflow) { //NOPMD CompareObjectsWithEquals - the same component
                    w += outerW(c);
                }
                h = Math.max(h, c.getPreferredH() + c.getStyle().getVerticalMargins());
            }
            return new Dimension(w + parent.getStyle().getHorizontalPadding(),
                    h + parent.getStyle().getVerticalPadding());
        }
    }

    private static int outerW(Component c) {
        return c.getPreferredW() + c.getStyle().getHorizontalMargins();
    }

    private static int zone(Component c) {
        Object z = c.getClientProperty(ZONE);
        return z instanceof Integer ? ((Integer) z).intValue() : 0;
    }

    private static boolean isDivider(Component c) {
        return "ToolDivider".equals(c.getUIID());
    }
}
