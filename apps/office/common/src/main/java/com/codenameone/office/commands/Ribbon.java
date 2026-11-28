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
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.ui.Shell;
import java.util.ArrayList;
import java.util.List;

/// The tabs of an editor's commands over one row of grouped tools: Home, Insert, Layout and
/// so on, with contextual tabs (Table, Picture) appearing while they apply. The row scrolls
/// sideways where the window is too narrow for it, so a phone shows the same tools.
public final class Ribbon extends Container {
    private final CommandSet commands;
    private final Container tabRow = new Container(BoxLayout.xCenter());
    private final Container strip = new Container(BoxLayout.xCenter(), "ToolStrip");
    private final List<Button> tabButtons = new ArrayList<Button>();
    private final List<Button> tools = new ArrayList<Button>();
    private final List<OfficeCommand> toolCommands = new ArrayList<OfficeCommand>();
    private String selected;
    private final List<OfficeCommand> lead = new ArrayList<OfficeCommand>();

    /// A ribbon over a command set.
    ///
    /// #### Parameters
    ///
    /// - `commands`: the commands
    /// - `lead`: tools shown before every tab's own (undo and redo), or null
    public Ribbon(CommandSet commands, List<OfficeCommand> lead) {
        super(new BorderLayout(), "Ribbon");
        this.commands = commands;
        this.lead.addAll(lead == null ? new ArrayList<OfficeCommand>() : lead);
        Container tabScroller = new Container(BoxLayout.x());
        tabScroller.setScrollableX(true);
        tabScroller.add(tabRow);
        Button search = Shell.tool(FontImage.MATERIAL_SEARCH, "Tell me what you want to do", e -> TellMe.show(commands));
        Container top = new Container(new BorderLayout(), "RibbonTabs");
        top.add(BorderLayout.CENTER, tabScroller);
        top.add(BorderLayout.EAST, search);
        Container scroller = new Container(BoxLayout.x());
        scroller.setScrollableX(true);
        scroller.add(strip);
        add(BorderLayout.NORTH, top);
        add(BorderLayout.CENTER, scroller);
        List<String> tabs = commands.tabs();
        for (String t : tabs) {
            if (!commands.groups(t).isEmpty()) {
                selected = t;
                break;
            }
        }
        rebuildTabs();
        rebuildStrip();
        commands.addChangeListener(this::refresh);
    }

    /// The tab shown now.
    ///
    /// #### Returns
    ///
    /// its name
    public String getSelectedTab() {
        return selected;
    }

    /// Shows a tab's tools.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    public void selectTab(String tab) {
        if (tab.equals(selected) || !commands.isShown(tab)) {
            return;
        }
        selected = tab;
        rebuildTabs();
        rebuildStrip();
        revalidateLater();
    }

    private void rebuildTabs() {
        tabRow.removeAll();
        tabButtons.clear();
        for (final String t : commands.tabs()) {
            if (commands.groups(t).isEmpty() || !commands.isShown(t)) {
                continue;
            }
            String uiid = t.equals(selected) ? (commands.isContextual(t) ? "RibbonTabContextSelected"
                    : "RibbonTabSelected") : commands.isContextual(t) ? "RibbonTabContext" : "RibbonTab";
            Button b = new Button(t, uiid);
            b.setFocusable(false);
            b.setName("tab:" + t);
            b.addActionListener(e -> selectTab(t));
            tabRow.add(b);
            tabButtons.add(b);
        }
    }

    private void rebuildStrip() {
        strip.removeAll();
        tools.clear();
        toolCommands.clear();
        for (OfficeCommand c : lead) {
            strip.add(tool(c));
        }
        boolean first = lead.isEmpty();
        if (selected == null) {
            return;
        }
        for (List<OfficeCommand> group : commands.groups(selected)) {
            if (!first) {
                strip.add(Shell.divider());
            }
            first = false;
            for (OfficeCommand c : group) {
                strip.add(tool(c));
            }
        }
        refreshTools();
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

    /// Brings the tabs and tools up to date with the editor's state.
    public void refresh() {
        boolean tabsChanged = false;
        int shown = 0;
        for (String t : commands.tabs()) {
            if (!commands.groups(t).isEmpty() && commands.isShown(t)) {
                shown++;
            }
        }
        if (shown != tabButtons.size()) {
            tabsChanged = true;
        }
        if (selected != null && !commands.isShown(selected)) {
            selected = commands.tabs().get(0);
            tabsChanged = true;
            rebuildStrip();
        }
        if (tabsChanged) {
            rebuildTabs();
            revalidateLater();
        }
        refreshTools();
    }

    private void refreshTools() {
        for (int i = 0; i < tools.size(); i++) {
            Button b = tools.get(i);
            OfficeCommand c = toolCommands.get(i);
            boolean enabled = c.isEnabled();
            if (b.isEnabled() != enabled) {
                b.setEnabled(enabled);
                b.setTooltip(enabled ? c.getLabel() : c.getDisabledReason() == null ? c.getLabel()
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
    }

    /// The tool a command is drawn as on the current tab, for a test or an agent to find.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command
    ///
    /// #### Returns
    ///
    /// the tool, or null when it is not on the current tab
    public Component toolFor(String id) {
        for (int i = 0; i < tools.size(); i++) {
            if (toolCommands.get(i).getId().equals(id)) {
                return tools.get(i);
            }
        }
        return null;
    }
}
