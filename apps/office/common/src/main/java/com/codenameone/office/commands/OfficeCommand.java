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

import com.codename1.ui.Component;

/// One thing the person can do in an editor, defined once and offered everywhere: as a
/// tool on the toolbar, as an entry in "Tell me", and as an MCP tool call. The id is
/// stable (the ones the word processing catalog uses where there is one), so a test, a
/// script and an agent name the same command a click runs.
public final class OfficeCommand {
    /// What a command does when it runs from a control.
    public interface Action {
        /// Runs the command.
        ///
        /// #### Parameters
        ///
        /// - `anchor`: the control it ran from, for a menu to open under; null when it ran
        ///   from a menu, a search or an agent
        void run(Component anchor);
    }

    /// What a command does with a value given in words: a font size, a colour, a name.
    public interface ArgAction {
        /// Runs the command with a value.
        ///
        /// #### Parameters
        ///
        /// - `arg`: the value
        ///
        /// #### Returns
        ///
        /// null when it ran, otherwise why it did not
        String run(String arg);
    }

    /// A yes or no question about the editor's state now.
    public interface Check {
        /// Answers it.
        ///
        /// #### Returns
        ///
        /// the answer
        boolean test();
    }

    private final String id;
    // the set it was added to, told when it runs so the last action can be repeated
    CommandSet owner;
    private final String tab;
    private final String group;
    private final String label;
    private final char icon;
    private Action action;
    private ArgAction argAction;
    private String argHint;
    private Check on;
    private Check enabled;
    private String disabledReason;
    private boolean wide;
    private boolean hidden;
    private String keywords = "";

    /// A command.
    ///
    /// #### Parameters
    ///
    /// - `id`: its stable id
    /// - `tab`: the toolbar section it lives in
    /// - `group`: the group of tools on that tab
    /// - `label`: what it is called
    /// - `icon`: its material icon, 0 for a text tool
    /// - `action`: what it does
    public OfficeCommand(String id, String tab, String group, String label, char icon, Action action) {
        this.id = id;
        this.tab = tab;
        this.group = group;
        this.label = label;
        this.icon = icon;
        this.action = action;
    }

    /// The id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// The tab.
    ///
    /// #### Returns
    ///
    /// the tab's name
    public String getTab() {
        return tab;
    }

    /// The group on the tab.
    ///
    /// #### Returns
    ///
    /// the group's name
    public String getGroup() {
        return group;
    }

    /// The name.
    ///
    /// #### Returns
    ///
    /// the label
    public String getLabel() {
        return label;
    }

    /// The icon.
    ///
    /// #### Returns
    ///
    /// the material icon, 0 for none
    public char getIcon() {
        return icon;
    }

    /// Marks the command as on or off by a state, drawn as a pressed tool.
    ///
    /// #### Parameters
    ///
    /// - `state`: whether it is on now
    ///
    /// #### Returns
    ///
    /// this
    public OfficeCommand on(Check state) {
        this.on = state;
        return this;
    }

    /// Makes the command available only while a condition holds.
    ///
    /// #### Parameters
    ///
    /// - `when`: when it can run
    /// - `reason`: why it cannot otherwise, shown as the tool's tip
    ///
    /// #### Returns
    ///
    /// this
    public OfficeCommand enabledWhen(Check when, String reason) {
        this.enabled = when;
        this.disabledReason = reason;
        return this;
    }

    /// Turns the command off for good, with the reason; a markup document's tools for what
    /// its format cannot hold are this.
    ///
    /// #### Parameters
    ///
    /// - `reason`: why
    ///
    /// #### Returns
    ///
    /// this
    public OfficeCommand disable(String reason) {
        return enabledWhen(() -> false, reason);
    }

    /// Lets the command take a value in words, from an agent, a script or "Tell me".
    ///
    /// #### Parameters
    ///
    /// - `hint`: what the value is, for example "a size in points"
    /// - `a`: what to do with it
    ///
    /// #### Returns
    ///
    /// this
    public OfficeCommand arg(String hint, ArgAction a) {
        this.argHint = hint;
        this.argAction = a;
        return this;
    }

    /// Draws the tool with its label next to its icon.
    ///
    /// #### Returns
    ///
    /// this
    public OfficeCommand wide() {
        this.wide = true;
        return this;
    }

    /// Keeps the command off the toolbar; it is still in "Tell me", the menus and MCP. Keyboard
    /// and caret commands are this.
    ///
    /// #### Returns
    ///
    /// this
    public OfficeCommand hide() {
        this.hidden = true;
        return this;
    }

    /// Other words "Tell me" finds the command by.
    ///
    /// #### Parameters
    ///
    /// - `words`: the words, space separated
    ///
    /// #### Returns
    ///
    /// this
    public OfficeCommand keywords(String words) {
        this.keywords = words;
        return this;
    }

    /// The other words it is found by.
    ///
    /// #### Returns
    ///
    /// the words
    public String getKeywords() {
        return keywords;
    }

    /// Whether the tool shows its label.
    ///
    /// #### Returns
    ///
    /// true for a labelled tool
    public boolean isWide() {
        return wide;
    }

    /// Whether the command stays off the toolbar.
    ///
    /// #### Returns
    ///
    /// true when it does
    public boolean isHidden() {
        return hidden;
    }

    /// Whether it is on now.
    ///
    /// #### Returns
    ///
    /// true when on; false for a command with no state
    public boolean isOn() {
        return on != null && on.test();
    }

    /// Whether it has an on or off state.
    ///
    /// #### Returns
    ///
    /// true for a toggle
    public boolean isToggle() {
        return on != null;
    }

    /// Whether it can run now.
    ///
    /// #### Returns
    ///
    /// true when it can
    public boolean isEnabled() {
        if (refusedToViewer()) {
            return false;
        }
        return enabled == null || enabled.test();
    }

    private boolean refusedToViewer() {
        return owner != null && owner.getViewOnly() != null && !CommandSet.viewerMay(id);
    }

    /// Why it cannot run, when it cannot.
    ///
    /// #### Returns
    ///
    /// the reason, or null
    public String getDisabledReason() {
        CommandSet set = owner;
        if (set != null && set.getViewOnly() != null && !CommandSet.viewerMay(id)) {
            return set.getViewOnly();
        }
        return isEnabled() ? null : disabledReason;
    }

    /// What value it takes, if any.
    ///
    /// #### Returns
    ///
    /// the hint, or null for a command that takes none
    public String getArgHint() {
        return argHint;
    }

    /// Runs it from a control.
    ///
    /// #### Parameters
    ///
    /// - `anchor`: the control, or null
    ///
    /// #### Returns
    ///
    /// true when it ran
    public boolean run(Component anchor) {
        if (!isEnabled() || action == null) {
            return false;
        }
        action.run(anchor);
        ran(null);
        return true;
    }

    private void ran(String arg) {
        if (owner != null) {
            owner.ran(this, arg);
        }
    }

    /// Runs it with a value; a command that takes none runs as if from a menu.
    ///
    /// #### Parameters
    ///
    /// - `arg`: the value, may be null
    ///
    /// #### Returns
    ///
    /// null when it ran, otherwise why it did not
    public String run(String arg) {
        if (!isEnabled()) {
            return disabledReason == null ? label + " is not available now" : disabledReason;
        }
        if (argAction != null && arg != null && arg.length() > 0) {
            String out = argAction.run(arg);
            if (out == null) {
                ran(arg);
            }
            return out;
        }
        if (action == null) {
            return label + " needs " + argHint;
        }
        action.run(null);
        ran(null);
        return null;
    }

    @Override
    public String toString() {
        return id;
    }
}
