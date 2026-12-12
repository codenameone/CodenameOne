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
import com.codename1.ui.layouts.BoxLayout;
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
        {"insert.link", "Link"}, {"review.newComment", "Comment"},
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
    private final Container row = new Container(BoxLayout.xCenter());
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

    /// A bar over a command set.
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
        super(new BorderLayout(), "CommandBar");
        this.commands = commands;
        this.panelSections = panelSections;
        for (OfficeCommand c : lead) {
            row.add(tool(c));
        }
        boolean groupStart = !lead.isEmpty();
        for (String id : essential) {
            if (id == null) {
                groupStart = true;
                continue;
            }
            OfficeCommand c = commands.get(id);
            if (c == null) {
                continue;
            }
            if (groupStart && row.getComponentCount() > 0) {
                row.add(Shell.divider());
            }
            groupStart = false;
            row.add(tool(c));
        }
        for (final String m : menus) {
            row.add(Shell.divider());
            row.add(menuButton(m, FontImage.MATERIAL_ADD));
        }
        row.add(contextual);
        Container scroller = new Container(BoxLayout.x());
        scroller.setScrollableX(true);
        // a swipe or a trackpad scrolls it; a visible bar only reserved height under the tools
        scroller.setScrollVisible(false);
        scroller.add(row);

        // a phone keeps the row for tools: search is an icon there
        Button search = com.codenameone.office.ui.HomeScreen.isNarrow()
                ? Shell.tool(FontImage.MATERIAL_SEARCH, "Search commands", e -> TellMe.show(commands))
                : Shell.button("Search commands", FontImage.MATERIAL_SEARCH, "CommandSearch",
                        e -> TellMe.show(commands));
        search.setFocusable(false);
        search.setTooltip("Search commands (Cmd or Ctrl + /)");
        search.setName("commands.search");
        panelToggle = Shell.tool(FontImage.MATERIAL_TUNE, "More: layout, references, review, view",
                e -> togglePanel());
        panelToggle.setName("commands.panel");
        // a divider, as between the row's groups: the row scrolls under this edge on a phone,
        // and without one its last tool read as crowded against search rather than cut off
        Container east = BoxLayout.encloseXCenter(Shell.divider(), search, panelToggle);
        add(BorderLayout.CENTER, scroller);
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
    private void toggleSheet(boolean show) {
        Form f = getComponentForm();
        Container layer = f.getLayeredPane(CommandBar.class, true);
        if (show) {
            layer.setLayout(new BorderLayout());
            Button scrim = new Button("", "SheetScrim");
            scrim.setFocusable(false);
            scrim.setAccessibilityText("Close");
            scrim.addActionListener(e -> togglePanel());
            panel.setUIID("BottomSheet");
            panel.setPreferredH(com.codename1.ui.CN.getDisplayHeight() * 3 / 5);
            layer.add(BorderLayout.CENTER, scrim);
            layer.add(BorderLayout.SOUTH, panel);
            fillPanel();
        } else {
            layer.removeAll();
        }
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
            Button b = new Button(Text.section(s), s.equals(panelSection) ? "SegmentSelected" : "Segment");
            b.setFocusable(false);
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
        b.setFocusable(false);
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
        b.setFocusable(false);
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
        b.setFocusable(false);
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
            b = new Button(c.getLabel(), "ToolLabel");
            if (c.getIcon() != 0) {
                b.setMaterialIcon(c.getIcon(), 3.4f);
            }
            b.setFocusable(false);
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
}
