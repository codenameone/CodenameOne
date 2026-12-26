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

import com.codename1.ui.FontImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The commands of one editor, in the order its toolbar shows them: tabs in the order they
/// were first named, groups within a tab likewise. A contextual tab (Table, Picture) is
/// shown only while its condition holds.
public final class CommandSet {
    /// The client property of an editor's form that holds its commands.
    public static final String FORM_KEY = "office.commands";
    private final List<OfficeCommand> commands = new ArrayList<OfficeCommand>();
    private final Map<String, OfficeCommand> byId = new HashMap<String, OfficeCommand>();
    private final List<String> tabs = new ArrayList<String>();
    private final Map<String, OfficeCommand.Check> contextual = new HashMap<String, OfficeCommand.Check>();
    private final List<Runnable> changed = new ArrayList<Runnable>();
    private final Map<String, String> keys = new HashMap<String, String>();
    // why nothing that changes the document runs, while the person may only view it
    private String viewOnly;

    // what someone who may only view a document can still do: look, find, copy, print, save
    // a copy elsewhere. Everything else is refused, so a command added later is refused too
    // until it is listed here.
    private static final String[] VIEWER_PREFIXES = {"select.", "menu:"};
    private static final String[] VIEWER_IDS = {
        "edit.copy", "edit.find", "edit.findNext", "edit.findPrevious", "edit.advancedFind", "edit.goTo",
        "edit.goto", "edit.selectAll",
        "file.print", "file.saveAs", "file.close", "file.stats", "file.new", "file.open", "file.newFromTemplate",
        "file.options", "file.signOut", "file.compatibility", "file.serverSettings", "file.privacyMode",
        "review.nextChange", "review.previousChange", "review.nextComment", "review.previousComment",
        "review.readAloud", "review.wordCount", "review.showMarkup", "review.markup", "review.changes",
        "review.hideInk", "tools.search", "tools.customizeKeyboard"
    };
    // view commands that change what the file stores, or open a way to change it: a frozen
    // pane, a slide layout, alt text, the sorter's drag
    private static final String[] VIEW_CHANGES = {
        "view.freezeColumns", "view.freezeRows", "view.unfreeze", "view.editLayouts", "view.altTextPane",
        "view.numeral", "view.format", "view.animate", "view.sorter"
    };

    /// Whether someone who may only view a document can run a command.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command
    ///
    /// #### Returns
    ///
    /// true when it leaves the document as it is
    public static boolean viewerMay(String id) {
        if (id == null) {
            return false;
        }
        if (id.startsWith("view.")) {
            for (String v : VIEW_CHANGES) {
                if (v.equals(id)) {
                    return false;
                }
            }
            return true;
        }
        for (String p : VIEWER_PREFIXES) {
            if (id.startsWith(p)) {
                return true;
            }
        }
        for (String v : VIEWER_IDS) {
            if (v.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /// Refuses every command that would change the document, saying why, or lets them run
    /// again.
    ///
    /// #### Parameters
    ///
    /// - `reason`: what a refused command says, or null to let them run
    public void setViewOnly(String reason) {
        boolean was = viewOnly != null;
        viewOnly = reason;
        if (was != (reason != null)) {
            fireChanged();
        }
    }

    /// Why commands that change the document are refused.
    ///
    /// #### Returns
    ///
    /// the reason, or null when they run
    public String getViewOnly() {
        return viewOnly;
    }

    /// Adds a command; a second command with an id already used replaces nothing and fails.
    ///
    /// #### Parameters
    ///
    /// - `c`: the command
    ///
    /// #### Returns
    ///
    /// the command, to configure further
    public OfficeCommand add(OfficeCommand c) {
        if (byId.containsKey(c.getId())) {
            throw new IllegalArgumentException("Two commands with the id " + c.getId());
        }
        commands.add(c);
        byId.put(c.getId(), c);
        c.owner = this;
        if (!tabs.contains(c.getTab())) {
            tabs.add(c.getTab());
        }
        return c;
    }

    /// Shows a tab only while a condition holds.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    /// - `when`: when it is shown
    public void contextual(String tab, OfficeCommand.Check when) {
        contextual.put(tab, when);
    }

    /// Whether a tab is shown now.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    ///
    /// #### Returns
    ///
    /// true when it is
    public boolean isShown(String tab) {
        OfficeCommand.Check c = contextual.get(tab);
        return c == null || c.test();
    }

    /// Whether a tab only shows in a context.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    ///
    /// #### Returns
    ///
    /// true for a contextual tab
    public boolean isContextual(String tab) {
        return contextual.containsKey(tab);
    }

    /// A command by id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// #### Returns
    ///
    /// the command, or null
    public OfficeCommand get(String id) {
        return byId.get(id);
    }

    /// Every command, in toolbar order.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<OfficeCommand> all() {
        return new ArrayList<OfficeCommand>(commands);
    }

    /// The tabs, in order.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<String> tabs() {
        return new ArrayList<String>(tabs);
    }

    /// The commands of a tab shown on the toolbar, grouped, groups in order.
    ///
    /// #### Parameters
    ///
    /// - `tab`: the tab
    ///
    /// #### Returns
    ///
    /// the groups, each a list of commands
    public List<List<OfficeCommand>> groups(String tab) {
        List<String> names = new ArrayList<String>();
        List<List<OfficeCommand>> out = new ArrayList<List<OfficeCommand>>();
        for (OfficeCommand c : ordered(tab)) {
            if (c.isHidden()) {
                continue;
            }
            int at = names.indexOf(c.getGroup());
            if (at < 0) {
                names.add(c.getGroup());
                out.add(new ArrayList<OfficeCommand>());
                at = names.size() - 1;
            }
            out.get(at).add(c);
        }
        return out;
    }

    // a tab's commands, as registered
    private List<OfficeCommand> ordered(String tab) {
        List<OfficeCommand> out = new ArrayList<OfficeCommand>();
        for (OfficeCommand c : commands) {
            if (c.getTab().equals(tab)) {
                out.add(c);
            }
        }
        return out;
    }

    /// Binds a key to a command, or unbinds it.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key code, as `Form.addKeyListener` reports it
    ///
    /// - `id`: the command, or null to unbind the key
    public void bindKey(int key, String id) {
        bindChord(new KeyChord(0, key), id);
    }

    /// Binds a shortcut, modifiers included, to a command, or unbinds it.
    ///
    /// #### Parameters
    ///
    /// - `chord`: the shortcut
    /// - `id`: the command id, or null to unbind
    public void bindChord(KeyChord chord, String id) {
        String k = chord.storageKey();
        if (id == null) {
            keys.remove(k);
        } else {
            keys.put(k, id);
        }
        if (keysChanged != null) {
            keysChanged.run();
        }
    }

    private Runnable keysChanged;

    /// Runs whenever a key binding changes, so a form can listen for the new keys.
    ///
    /// #### Parameters
    ///
    /// - `r`: what to run, or null
    public void setKeysChanged(Runnable r) {
        keysChanged = r;
    }

    /// The command a key is bound to.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key code
    ///
    /// #### Returns
    ///
    /// the command id, or null
    public String boundTo(int key) {
        return boundTo(new KeyChord(0, key));
    }

    /// The command a shortcut runs.
    ///
    /// #### Parameters
    ///
    /// - `chord`: the shortcut
    ///
    /// #### Returns
    ///
    /// the command id, or null
    public String boundTo(KeyChord chord) {
        return keys.get(chord.storageKey());
    }

    /// The shortcut bound to a command.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command id
    ///
    /// #### Returns
    ///
    /// its shortcut, or null when it has none
    public KeyChord chordFor(String id) {
        for (Map.Entry<String, String> e : keys.entrySet()) {
            if (e.getValue().equals(id)) {
                return KeyChord.fromStorage(e.getKey());
            }
        }
        return null;
    }

    /// Removes every custom shortcut.
    public void resetKeys() {
        keys.clear();
        if (keysChanged != null) {
            keysChanged.run();
        }
    }

    /// Every bound key, as key code to command id.
    ///
    /// #### Returns
    ///
    /// a copy of the bindings
    public Map<String, String> getKeyBindings() {
        return new HashMap<String, String>(keys);
    }

    /// Runs the command bound to a key: the key dispatcher's one entry point.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key code
    ///
    /// #### Returns
    ///
    /// true when a command was bound and ran
    public boolean dispatchKey(int key) {
        return dispatchKey(0, key);
    }

    /// Runs the command bound to a key pressed with modifiers held.
    ///
    /// #### Parameters
    ///
    /// - `modifiers`: a mask of the `KeyChord` modifiers
    /// - `key`: the key code
    ///
    /// #### Returns
    ///
    /// true when a bound command ran
    public boolean dispatchKey(int modifiers, int key) {
        String id = boundTo(new KeyChord(modifiers, key));
        if (id == null || byId.get(id) == null) {
            return false;
        }
        return run(id, null) == null;
    }

    /// Commands whose label, group, tab or keywords contain every word of a query, best
    /// first: a label that starts with the query before one that only contains it.
    ///
    /// #### Parameters
    ///
    /// - `query`: what was typed
    ///
    /// #### Returns
    ///
    /// the matches
    public List<OfficeCommand> search(String query) {
        String[] words = Text.words(query);
        String phrase = query.trim();
        List<List<OfficeCommand>> ranks = new ArrayList<List<OfficeCommand>>();
        for (int i = 0; i < 5; i++) {
            ranks.add(new ArrayList<OfficeCommand>());
        }
        for (OfficeCommand c : commands) {
            if (c.getTab().length() == 0) {
                continue;
            }
            String hay = c.getLabel() + " " + c.getGroup() + " " + c.getTab() + " " + c.getKeywords();
            boolean all = words.length > 0;
            for (String w : words) {
                if (!Text.containsIgnoreCase(hay, w)) {
                    all = false;
                    break;
                }
            }
            if (!all) {
                continue;
            }
            String label = c.getLabel();
            int rank;
            if (label.equalsIgnoreCase(phrase)) {
                rank = 0;
            } else if (label.regionMatches(true, 0, phrase, 0, phrase.length())) {
                rank = 1;
            } else if (Text.containsIgnoreCase(label, phrase)) {
                rank = 2;
            } else if (label.regionMatches(true, 0, words[0], 0, words[0].length())) {
                rank = 3;
            } else {
                rank = 4;
            }
            ranks.get(rank).add(c);
        }
        List<OfficeCommand> out = new ArrayList<OfficeCommand>();
        for (List<OfficeCommand> r : ranks) {
            out.addAll(r);
        }
        return out;
    }

    /// Told of each command that runs, to record a macro.
    public interface Recorder {
        /// A command ran.
        ///
        /// #### Parameters
        ///
        /// - `id`: the command
        /// - `arg`: the value it ran with, or null when it ran as from a menu
        void record(String id, String arg);
    }

    private Recorder recorder;

    /// Sets what is told of every command that runs, other than the file and tools commands.
    ///
    /// #### Parameters
    ///
    /// - `r`: the recorder, or null to stop
    public void setRecorder(Recorder r) {
        recorder = r;
    }

    /// The last command that changed the file, and the value it ran with, for Repeat.
    private OfficeCommand last;
    private String lastArg;

    // what a command did is worth repeating unless it only moved around, looked, or saved
    void ran(OfficeCommand c, String arg) {
        String id = c.getId();
        if (recorder != null && !id.startsWith("tools.") && !id.startsWith("file.")) {
            recorder.record(id, arg);
        }
        if ("File".equals(c.getTab()) || "View".equals(c.getTab()) || "Tools".equals(c.getTab())
                || id.startsWith("edit.undo") || id.startsWith("edit.redo") || "edit.repeat".equals(id)
                || id.startsWith("edit.find") || id.startsWith("edit.copy") || id.startsWith("edit.select")
                || id.startsWith("caret.") || id.startsWith("select.")) {
            return;
        }
        last = c;
        lastArg = arg;
    }

    /// Adds Repeat, which runs the last command that changed the file again, with the same
    /// value when it was given one.
    public void addRepeat() {
        add(new OfficeCommand("edit.repeat", "Home", "Undo", "Repeat", FontImage.MATERIAL_REPEAT,
                a -> repeat()).hide().enabledWhen(() -> last != null && last.isEnabled(), "There is nothing to repeat")
                .keywords("again redo last"));
    }

    private void repeat() {
        OfficeCommand c = last;
        if (c != null) {
            c.run(lastArg);
            fireChanged();
        }
    }

    /// Runs a command by id with an optional value.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command
    /// - `arg`: its value, or null
    ///
    /// #### Returns
    ///
    /// null when it ran, otherwise why it did not
    public String run(String id, String arg) {
        OfficeCommand c = byId.get(id);
        if (c == null) {
            return "No command " + id;
        }
        String out = c.run(arg);
        fireChanged();
        return out;
    }

    /// Runs whenever a command ran, so the toolbar can show the new state.
    ///
    /// #### Parameters
    ///
    /// - `r`: what to run
    public void addChangeListener(Runnable r) {
        changed.add(r);
    }

    /// Tells the listeners the state may have changed.
    public void fireChanged() {
        // a copy: a listener can build a new bar or inspector, which registers a listener of
        // its own, and adding to the list being walked threw ConcurrentModificationException
        // out of whatever command had just run (Opacity, from the inspector)
        Runnable[] now = changed.toArray(new Runnable[changed.size()]);
        for (Runnable r : now) {
            r.run();
        }
    }
}
