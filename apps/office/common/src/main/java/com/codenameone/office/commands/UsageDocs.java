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

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The user guide's source: one entry per command, keyed by the command's id, in the
/// bundled `/usage/commands.md`. The same text is the in-app help, the generated guide
/// and what the documentation gate checks, so a command is documented in one place.
///
/// The file is a list of sections. Each starts with `## <id>`; a line
/// `screenshot: <scene>` names a declared scene (see `scenes()`) whose capture goes on the
/// page, and every other line is the entry's Markdown body.
public final class UsageDocs {
    /// The screenshot scenes the guide can name. Each is rendered in four variants, light
    /// and dark on a phone and a desktop, by the guide's screenshot step.
    private static final String[] SCENES = {
        "doc-editor", "doc-insert-menu", "sheet-editor", "deck-editor", "drawing-editor"
    };

    /// The four variants a page and a capture come in, in a fixed order.
    private static final String[] VARIANTS = {
        "light-desktop", "dark-desktop", "light-phone", "dark-phone"
    };

    /// One command's documentation.
    public static final class Entry {
        private final String id;
        private final String scene;
        private final String body;

        Entry(String id, String scene, String body) {
            this.id = id;
            this.scene = scene;
            this.body = body;
        }

        /// The command id.
        ///
        /// #### Returns
        ///
        /// the id
        public String getId() {
            return id;
        }

        /// The scene its page shows.
        ///
        /// #### Returns
        ///
        /// the scene name, or null for none
        public String getScene() {
            return scene;
        }

        /// What the page says.
        ///
        /// #### Returns
        ///
        /// the Markdown body, trimmed
        public String getBody() {
            return body;
        }
    }

    private final Map<String, Entry> entries = new HashMap<String, Entry>();

    private UsageDocs() {
    }

    /// The declared screenshot scenes.
    ///
    /// #### Returns
    ///
    /// a copy of the scene names
    public static String[] scenes() {
        String[] out = new String[SCENES.length];
        System.arraycopy(SCENES, 0, out, 0, out.length);
        return out;
    }

    /// The four variants, light and dark on a desktop and a phone.
    ///
    /// #### Returns
    ///
    /// a copy of the variant names
    public static String[] variants() {
        String[] out = new String[VARIANTS.length];
        System.arraycopy(VARIANTS, 0, out, 0, out.length);
        return out;
    }

    /// The docs bundled with the app, read when help opens (rarely, so not kept): the command
    /// entries, the settings entries and the task pages, which share one format.
    ///
    /// #### Returns
    ///
    /// the bundled docs, empty when no file is there
    public static UsageDocs bundled() {
        StringBuilder all = new StringBuilder();
        String[] files = {"/usage/commands.md", "/usage/settings.md", "/usage/tasks.md"};
        for (String name : files) {
            InputStream in = UsageDocs.class.getResourceAsStream(name); //NOPMD CloseResource - closed by Util.cleanup in the finally
            if (in == null) {
                continue;
            }
            try {
                all.append(read(in)).append('\n');
            } catch (IOException ex) {
                return new UsageDocs();
            } finally {
                com.codename1.io.Util.cleanup(in);
            }
        }
        return parse(all.toString());
    }

    /// Every settings screen and option the guide must cover, as the ids of their entries in
    /// `usage/settings.md`. `UsageGuideTest` adds one per privacy switch from the server's own
    /// list, so a new switch fails the gate until it is written up.
    ///
    /// #### Returns
    ///
    /// a fresh array of `settings.*` ids
    public static String[] settings() {
        return new String[] {"settings.window", "settings.appearance", "settings.darkPage", "settings.zoom",
            "settings.assistant", "settings.assistant.builtIn", "settings.assistant.download",
            "settings.assistant.server", "settings.server", "settings.server.name",
            "settings.server.registration", "settings.server.providers", "settings.server.storage",
            "settings.server.address", "settings.server.secrets", "settings.server.lti",
            "settings.privacy", "settings.privacy.dlp", "settings.audit", "settings.defaultApp"};
    }

    /// The task pages, as the ids of their entries in `usage/tasks.md`; the guide's index
    /// links each.
    ///
    /// #### Returns
    ///
    /// a fresh array of `task.*` ids
    public static String[] tasks() {
        return new String[] {"task.trackChanges", "task.share", "task.macro", "task.submitAssignment",
            "task.encrypt", "task.joinGroup"};
    }

    private static String read(InputStream in) throws IOException {
        return com.codename1.io.Util.readToString(in, "UTF-8");
    }

    /// Reads docs from their source text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the file's text
    ///
    /// #### Returns
    ///
    /// the docs
    public static UsageDocs parse(String text) {
        UsageDocs d = new UsageDocs();
        String id = null;
        String scene = null;
        StringBuilder body = new StringBuilder();
        int pos = 0;
        int len = text.length();
        while (pos <= len) {
            int nl = text.indexOf('\n', pos);
            if (nl < 0) {
                nl = len;
            }
            String line = text.substring(pos, nl);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            pos = nl + 1;
            if (line.startsWith("## ")) {
                d.put(id, scene, body);
                id = line.substring(3).trim();
                scene = null;
                body.setLength(0);
            } else if (id != null && line.startsWith("screenshot:")) {
                scene = line.substring(11).trim();
            } else if (id != null) {
                body.append(line).append('\n');
            }
        }
        d.put(id, scene, body);
        return d;
    }

    private void put(String id, String scene, StringBuilder body) {
        if (id != null && id.length() > 0) {
            entries.put(id, new Entry(id, scene, body.toString().trim()));
        }
    }

    /// One command's entry.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command id
    ///
    /// #### Returns
    ///
    /// the entry, or null when it is undocumented
    public Entry get(String id) {
        return entries.get(id);
    }

    /// Whether a scene is one the screenshot step renders.
    ///
    /// #### Parameters
    ///
    /// - `scene`: the name
    ///
    /// #### Returns
    ///
    /// true when it is declared
    public static boolean isScene(String scene) {
        for (String s : SCENES) {
            if (s.equals(scene)) {
                return true;
            }
        }
        return false;
    }

    /// Everything wrong with the docs for a set of commands: a command with no entry or an
    /// empty one, and an entry naming a scene nobody renders. Hidden commands are
    /// documented too, since search, scripts and agents still reach them.
    ///
    /// #### Parameters
    ///
    /// - `commands`: the registered commands
    ///
    /// #### Returns
    ///
    /// one line per finding, empty when complete
    public List<String> check(List<OfficeCommand> commands) {
        List<String> out = new ArrayList<String>();
        for (OfficeCommand c : commands) {
            Entry e = entries.get(c.getId());
            if (e == null || e.getBody().length() == 0) {
                out.add("undocumented command: " + c.getId() + " (" + c.getLabel() + ")");
            } else if (isFiller(c, e.getBody())) {
                out.add("filler documentation: " + c.getId() + " (" + c.getLabel()
                        + ") only restates its label or place; say what it does, when and how");
            } else if (e.getScene() != null && !isScene(e.getScene())) {
                out.add("unknown screenshot scene: " + e.getScene() + " in " + c.getId());
            } else if (e.getScene() != null) {
                for (String v : VARIANTS) {
                    String shot = "/usage/" + shotPath(e.getScene(), v.startsWith("dark"), v.endsWith("phone"));
                    if (!hasResource(shot)) {
                        out.add("missing bundled screenshot: " + shot + " for " + c.getId()
                                + " (regenerate with UsageScreensTest, see usage/shots/README.md)");
                    }
                }
            }
        }
        return out;
    }

    private static boolean hasResource(String path) {
        InputStream in = UsageDocs.class.getResourceAsStream(path); //NOPMD CloseResource - closed just below
        if (in == null) {
            return false;
        }
        try {
            in.close();
        } catch (IOException ex) {
            // found either way; a resource stream that fails to close changes nothing here
        }
        return true;
    }

    /// Words that carry no meaning of their own when judging whether an entry says anything.
    private static final String[] STOP = {
        "a", "an", "the", "in", "of", "on", "to", "and", "or", "for", "it", "is", "this",
        "that", "with", "group", "tab", "menu", "asks", "button", "command", "toolbar", "by"
    };

    /// The minimum count of words an entry needs beyond its label, tab, group and stop words.
    private static final int MIN_MEANINGFUL_WORDS = 5;

    /// Whether an entry only restates where a command sits: the seed's "Label, in the X
    /// group of the Y tab." shape, or too few words beyond the label and the location to
    /// say what the command does.
    ///
    /// #### Parameters
    ///
    /// - `c`: the command
    /// - `body`: the entry's body
    ///
    /// #### Returns
    ///
    /// true when the entry is filler
    public static boolean isFiller(OfficeCommand c, String body) {
        if (body.indexOf(" group of the ") >= 0) {
            return true;
        }
        List<String> known = words(c.getLabel() + " " + c.getGroup() + " " + c.getTab());
        for (String w : STOP) {
            known.add(w);
        }
        int meaningful = 0;
        for (String w : words(body)) {
            if (!known.contains(w)) {
                meaningful++;
            }
        }
        return meaningful < MIN_MEANINGFUL_WORDS;
    }

    /// The ASCII-folded words of a text, letters and digits only.
    private static List<String> words(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder w = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            char ch = i < text.length() ? text.charAt(i) : ' ';
            if (ch >= 'A' && ch <= 'Z') {
                w.append((char) (ch + ('a' - 'A')));
            } else if (ch >= 'a' && ch <= 'z' || ch >= '0' && ch <= '9') {
                w.append(ch);
            } else if (w.length() > 0) {
                out.add(w.toString());
                w.setLength(0);
            }
        }
        return out;
    }

    /// A section's page: its commands group by group, each with the first sentence of its
    /// entry, so "Help on" a menu explains the whole menu rather than its first command.
    ///
    /// #### Parameters
    ///
    /// - `section`: the section's title as the menu shows it
    /// - `groups`: the section's commands, group by group
    ///
    /// #### Returns
    ///
    /// the page, as Markdown
    public String sectionPage(String section, List<List<OfficeCommand>> groups) {
        StringBuilder b = new StringBuilder();
        b.append("# ").append(section).append("\n\n");
        for (List<OfficeCommand> group : groups) {
            if (group.isEmpty()) {
                continue;
            }
            b.append("## ").append(group.get(0).getGroup()).append("\n\n");
            for (OfficeCommand c : group) {
                b.append("- **").append(c.getLabel()).append("**: ");
                Entry e = entries.get(c.getId());
                b.append(e == null ? "No documentation yet." : firstSentence(e.getBody())).append('\n');
            }
            b.append('\n');
        }
        return b.toString();
    }

    /// The text up to and including the first full stop that ends a sentence.
    static String firstSentence(String body) {
        int nl = body.indexOf('\n');
        String para = nl < 0 ? body : body.substring(0, nl);
        int dot = para.indexOf(". ");
        return dot < 0 ? para : para.substring(0, dot + 1);
    }

    /// The variant for a theme and a form factor.
    ///
    /// #### Parameters
    ///
    /// - `dark`: whether the dark theme is on
    /// - `phone`: whether it is a phone rather than a tablet or desktop
    ///
    /// #### Returns
    ///
    /// one of `variants()`
    public static String variant(boolean dark, boolean phone) {
        return (dark ? "dark-" : "light-") + (phone ? "phone" : "desktop");
    }

    /// Where a command's page is in the generated guide.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command id
    /// - `dark`: whether the dark theme is on
    /// - `phone`: whether it is a phone
    ///
    /// #### Returns
    ///
    /// the page's path, relative to the guide's root
    public static String pagePath(String id, boolean dark, boolean phone) {
        return variant(dark, phone) + "/commands/" + id + ".html";
    }

    /// Where a scene's capture is, in the guide and bundled with the app.
    ///
    /// #### Parameters
    ///
    /// - `scene`: the scene
    /// - `dark`: whether the dark theme is on
    /// - `phone`: whether it is a phone
    ///
    /// #### Returns
    ///
    /// the image's path, relative to the guide's root
    public static String shotPath(String scene, boolean dark, boolean phone) {
        return "shots/" + scene + "-" + variant(dark, phone) + ".png";
    }

    /// Where a command lives, in words: its toolbar tab and group, and the menu that
    /// offers it as a context menu.
    ///
    /// #### Parameters
    ///
    /// - `c`: the command
    ///
    /// #### Returns
    ///
    /// the location
    public static String location(OfficeCommand c) {
        return Text.section(c.getTab()) + " > " + c.getGroup();
    }

    /// A command's page, as Markdown: what the help shows and what the guide renders.
    ///
    /// #### Parameters
    ///
    /// - `c`: the command
    /// - `set`: the set it is in, for its shortcut
    /// - `dark`: whether the dark theme is on
    /// - `phone`: whether it is a phone
    ///
    /// #### Returns
    ///
    /// the page
    public String page(OfficeCommand c, CommandSet set, boolean dark, boolean phone) {
        StringBuilder b = new StringBuilder();
        b.append("# ").append(c.getLabel()).append("\n\n");
        b.append("- Toolbar: ").append(location(c)).append('\n');
        b.append("- Context menu: ").append(Text.section(c.getTab())).append(" menu, ")
                .append(c.getGroup()).append(" group\n");
        KeyChord k = set == null ? null : set.chordFor(c.getId());
        if (k != null) {
            b.append("- Shortcut: ").append(k.toString()).append('\n');
        } else {
            b.append("- Shortcut: none; assign one under Keyboard shortcuts\n");
        }
        if (c.getArgHint() != null) {
            b.append("- Value: ").append(c.getArgHint()).append('\n');
        }
        b.append("- Command id: `").append(c.getId()).append("`\n\n");
        Entry e = entries.get(c.getId());
        if (e == null) {
            b.append("No documentation yet.\n");
            return b.toString();
        }
        b.append(e.getBody()).append("\n");
        if (e.getScene() != null) {
            b.append("\n![").append(c.getLabel()).append("](")
                    .append(shotPath(e.getScene(), dark, phone)).append(")\n");
        }
        return b.toString();
    }
}
