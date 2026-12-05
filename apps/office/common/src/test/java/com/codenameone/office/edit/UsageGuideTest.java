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
package com.codenameone.office.edit;

import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.HostCommands;
import com.codenameone.office.commands.KeyChord;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.commands.UsageDocs;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.script.OfficeScripting;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// The user guide's generator and its gate. Every command the editors register must have an
/// entry in `/usage/commands.md`, and every scene an entry names must be one the screenshot
/// step renders; the guide is then written to `target/usage-guide`, one page per command in
/// each of the four variants, with an index, the `office.*` reference and search data.
@CodenameOneTest
public class UsageGuideTest {
    private static final File OUT = new File("target/usage-guide");
    /// The index's names for `UsageDocs.tasks()`, in the same order.
    private static final String[] TASK_TITLES = {"Track changes", "Share a document", "Write a macro",
        "Submit an assignment", "Encrypt a document", "Join a class or group"};

    /// A command and the set it came from.
    static final class Registered {
        final OfficeCommand command;
        final CommandSet set;

        Registered(OfficeCommand command, CommandSet set) {
            this.command = command;
            this.set = set;
        }
    }

    /// Every command of every editor, the first registration of an id winning.
    static Map<String, Registered> registered() throws Exception {
        Map<String, Registered> out = new LinkedHashMap<String, Registered>();
        PartKind[] kinds = {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK, PartKind.DRAWING};
        for (PartKind k : kinds) {
            PartEditor ed = PartEditors.open(k, k.empty());
            ToolStrips s = new ToolStrips(ed);
            List<String> log = new ArrayList<String>();
            s.build(ed::undo, ed::redo, i -> log.add(i.name()));
            CommandSet set = s.getCommands();
            HostCommands.register(set, k, new RecordingHost(log));
            for (OfficeCommand c : set.all()) {
                if (!out.containsKey(c.getId())) {
                    out.put(c.getId(), new Registered(c, set));
                }
            }
        }
        return out;
    }

    private static OfficeCommand command(String id) {
        return new OfficeCommand(id, "Home", "Font", "Bold", (char) 0, a -> { });
    }

    @Test
    void aCommandWithNoDocFailsTheGate() {
        List<OfficeCommand> cmds = new ArrayList<OfficeCommand>();
        cmds.add(command("format.bold"));
        List<String> found = UsageDocs.parse("## other\nSomething else.\n").check(cmds);
        assertEquals(1, found.size(), found.toString());
        assertTrue(found.get(0).startsWith("undocumented command: format.bold"), found.get(0));
        // a heading with no words under it is not documentation
        assertEquals(1, UsageDocs.parse("## format.bold\n\n").check(cmds).size());
        assertTrue(UsageDocs.parse("## format.bold\nMakes the selected text heavier so it stands out; run again to remove it.\n").check(cmds).isEmpty());
    }

    @Test
    void aMissingSceneFailsTheGate() {
        List<OfficeCommand> cmds = new ArrayList<OfficeCommand>();
        cmds.add(command("format.bold"));
        List<String> found = UsageDocs.parse("## format.bold\nscreenshot: no-such-scene\nMakes the selected text heavier so it stands out; run again to remove it.\n").check(cmds);
        assertEquals(1, found.size(), found.toString());
        assertTrue(found.get(0).startsWith("unknown screenshot scene: no-such-scene"), found.get(0));
        assertTrue(UsageDocs.parse("## format.bold\nscreenshot: doc-editor\nMakes the selected text heavier so it stands out; run again to remove it.\n").check(cmds).isEmpty());
    }

    @Test
    void fillerFailsTheGate() {
        List<OfficeCommand> cmds = new ArrayList<OfficeCommand>();
        cmds.add(command("format.bold"));
        List<String> found = UsageDocs.parse("## format.bold\nBold, in the Font group of the Home tab.\n").check(cmds);
        assertEquals(1, found.size(), found.toString());
        assertTrue(found.get(0).startsWith("filler documentation: format.bold"), found.get(0));
        // restating the label and place in other words is still filler
        assertEquals(1, UsageDocs.parse("## format.bold\nBold. Home tab, Font group.\n").check(cmds).size());
    }

    @Test
    void helpOnASectionListsItsGroups() {
        List<OfficeCommand> group = new ArrayList<OfficeCommand>();
        group.add(command("format.bold"));
        List<List<OfficeCommand>> groups = new ArrayList<List<OfficeCommand>>();
        groups.add(group);
        String page = UsageDocs.parse("## format.bold\nMakes text heavier. More here.\n").sectionPage("Home", groups);
        assertTrue(page.startsWith("# Home\n"), page);
        assertTrue(page.contains("## Font"), page);
        assertTrue(page.contains("- **Bold**: Makes text heavier."), page);
    }

    /// Every member a macro can reach on `office` (each name `getMember` answers) has a
    /// reference line of its own that says what it does.
    @Test
    void everyMacroApiMemberIsDocumented() throws Exception {
        String src = new String(java.nio.file.Files.readAllBytes(new File(
                "src/main/java/com/codenameone/office/script/OfficeScripting.java").toPath()), "UTF-8");
        String[][] api = OfficeScripting.apiReference();
        String marker = "if (\"";
        int at = src.indexOf("public Object getMember(");
        int end = src.indexOf("public boolean setMember(", at);
        assertTrue(at > 0 && end > at, "getMember not found");
        int members = 0;
        for (int i = src.indexOf(marker, at); i > 0 && i < end; i = src.indexOf(marker, i + 1)) {
            String name = src.substring(i + marker.length(), src.indexOf('"', i + marker.length()));
            members++;
            String doc = null;
            for (String[] call : api) {
                if (call[0].startsWith(name + "(")) {
                    doc = call[1];
                }
            }
            assertNotNull(doc, "office." + name + " has no line in OfficeScripting.API");
            assertTrue(doc.length() >= 20 && doc.indexOf(' ') > 0, "office." + name + " is not explained: " + doc);
        }
        assertTrue(members >= 5, "found only " + members + " office members");
    }

    @Test
    void helpPicksThePageForTheThemeAndFormFactor() {
        assertEquals("light-desktop/commands/file.save.html", UsageDocs.pagePath("file.save", false, false));
        assertEquals("dark-desktop/commands/file.save.html", UsageDocs.pagePath("file.save", true, false));
        assertEquals("light-phone/commands/file.save.html", UsageDocs.pagePath("file.save", false, true));
        assertEquals("dark-phone/commands/file.save.html", UsageDocs.pagePath("file.save", true, true));
        assertEquals("shots/doc-editor-dark-phone.png", UsageDocs.shotPath("doc-editor", true, true));
        String page = UsageDocs.parse("## format.bold\nscreenshot: doc-editor\nBold.\n")
                .page(command("format.bold"), null, true, true);
        assertTrue(page.contains("(shots/doc-editor-dark-phone.png)"), page);
    }

    @Test
    void aPageShowsTheShortcutAndTheContextMenu() throws Exception {
        Registered bold = registered().get("format.bold");
        assertNotNull(bold, "format.bold is registered");
        KeyChord chord = new KeyChord(KeyChord.CTRL, 'B');
        bold.set.bindChord(chord, bold.command.getId());
        try {
            String page = UsageDocs.bundled().page(bold.command, bold.set, false, false);
            assertTrue(page.contains("- Shortcut: " + chord.toString()), page);
            assertTrue(page.contains("- Context menu: "), page);
            assertTrue(page.contains(bold.command.getGroup() + " group"), page);
            assertTrue(page.contains(UsageDocs.location(bold.command)), page);
        } finally {
            bold.set.bindChord(chord, null);
        }
    }

    /// The gate, then the guide.
    @Test
    void everyCommandIsDocumentedAndTheGuideIsWritten() throws Exception {
        Map<String, Registered> all = registered();
        List<OfficeCommand> cmds = new ArrayList<OfficeCommand>();
        for (Registered r : all.values()) {
            cmds.add(r.command);
        }
        UsageDocs docs = UsageDocs.bundled();
        List<String> found = docs.check(cmds);
        assertTrue(OUT.isDirectory() || OUT.mkdirs(), "cannot write " + OUT);
        if (!found.isEmpty()) {
            // a starting point for the missing entries, to edit and paste into commands.md
            StringBuilder seed = new StringBuilder();
            for (OfficeCommand c : cmds) {
                if (docs.get(c.getId()) == null) {
                    seed.append("## ").append(c.getId()).append('\n').append(c.getLabel())
                            .append(", in the ").append(c.getGroup()).append(" group of the ")
                            .append(c.getTab()).append(" tab.");
                    if (c.getArgHint() != null) {
                        seed.append(" Asks for ").append(c.getArgHint()).append('.');
                    }
                    seed.append("\n\n");
                }
            }
            write(new File(OUT, "missing.md"), seed.toString());
            fail(found.size() + " documentation findings (seed in " + OUT + "/missing.md):\n" + join(found));
        }
        StringBuilder search = new StringBuilder("[");
        for (String variant : UsageDocs.variants()) {
            boolean dark = variant.startsWith("dark");
            boolean phone = variant.endsWith("phone");
            StringBuilder index = new StringBuilder("# Codename One Office user guide\n");
            String lastTab = null;
            for (Registered r : all.values()) {
                OfficeCommand c = r.command;
                String md = docs.page(c, r.set, dark, phone);
                String path = UsageDocs.pagePath(c.getId(), dark, phone);
                write(new File(OUT, path.substring(0, path.length() - 5) + ".md"), md);
                write(new File(OUT, path), html(c.getLabel(), md, dark, "../../"));
                if (!c.getTab().equals(lastTab)) {
                    index.append("\n## ").append(c.getTab()).append("\n\n");
                    lastTab = c.getTab();
                }
                index.append("- [").append(c.getLabel()).append("](commands/").append(c.getId())
                        .append(".html)\n");
                if (variant.equals(UsageDocs.variants()[0])) {
                    if (search.length() > 1) {
                        search.append(",\n");
                    }
                    search.append("{\"id\":\"").append(json(c.getId())).append("\",\"title\":\"")
                            .append(json(c.getLabel())).append("\",\"where\":\"")
                            .append(json(UsageDocs.location(c))).append("\",\"text\":\"")
                            .append(json(docs.get(c.getId()).getBody())).append("\"}");
                }
            }
            index.append("\n## Tasks\n\n");
            for (String id : UsageDocs.tasks()) {
                String body = docs.get(id).getBody();
                String title = TASK_TITLES[java.util.Arrays.asList(UsageDocs.tasks()).indexOf(id)];
                index.append("- [").append(title).append("](tasks/").append(id).append(".html)\n");
                write(new File(OUT, variant + "/tasks/" + id + ".html"),
                        html(title, "# " + title + "\n\n" + body + "\n", dark, "../../"));
            }
            index.append("\n## Macros\n\n- [The office object](macros.html)\n");
            write(new File(OUT, variant + "/index.html"), html("User guide", index.toString(), dark, "../"));
            StringBuilder api = new StringBuilder("# The office object\n\nA macro reaches the open file through `office`.\n\n");
            for (String[] call : OfficeScripting.apiReference()) {
                api.append("- `office.").append(call[0]).append("`: ").append(call[1]).append('\n');
            }
            write(new File(OUT, variant + "/macros.html"), html("Macros", api.toString(), dark, "../"));
        }
        write(new File(OUT, "search.json"), search.append("]\n").toString());
        assertTrue(new File(OUT, UsageDocs.pagePath("format.bold", true, true)).isFile());
    }

    private static String join(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String s : lines) {
            b.append(s).append('\n');
        }
        return b.toString();
    }

    private static String json(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\\') {
                b.append('\\').append(ch);
            } else if (ch == '\n') {
                b.append("\\n");
            } else if (ch >= ' ') {
                b.append(ch);
            }
        }
        return b.toString();
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '<') {
                b.append("&lt;");
            } else if (ch == '>') {
                b.append("&gt;");
            } else if (ch == '&') {
                b.append("&amp;");
            } else if (ch == '"') {
                b.append("&quot;");
            } else {
                b.append(ch);
            }
        }
        return b.toString();
    }

    /// A small Markdown to HTML pass over the subset the pages use: headings, list items,
    /// images, paragraphs, code spans and links.
    static String html(String title, String md, boolean dark, String root) {
        StringBuilder b = new StringBuilder("<!doctype html>\n<html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width\"><title>")
                .append(esc(title)).append("</title><style>body{font-family:sans-serif;max-width:46em;"
                + "margin:auto;padding:16px;")
                .append(dark ? "background:#121212;color:#e8e8e8}a{color:#8ab4f8}" : "background:#fff;color:#202020}")
                .append("img{max-width:100%}</style></head><body>\n");
        boolean inList = false;
        int pos = 0;
        while (pos < md.length()) {
            int nl = md.indexOf('\n', pos);
            if (nl < 0) {
                nl = md.length();
            }
            String line = md.substring(pos, nl);
            pos = nl + 1;
            if (inList && !line.startsWith("- ")) {
                b.append("</ul>\n");
                inList = false;
            }
            if (line.startsWith("# ")) {
                b.append("<h1>").append(esc(line.substring(2))).append("</h1>\n");
            } else if (line.startsWith("## ")) {
                b.append("<h2>").append(esc(line.substring(3))).append("</h2>\n");
            } else if (line.startsWith("- ")) {
                if (!inList) {
                    b.append("<ul>\n");
                    inList = true;
                }
                b.append("<li>").append(inline(line.substring(2))).append("</li>\n");
            } else if (line.startsWith("![") && line.indexOf("](") > 0) {
                int close = line.indexOf("](");
                String src = line.substring(close + 2, line.length() - 1);
                b.append("<p><img alt=\"").append(esc(line.substring(2, close))).append("\" src=\"")
                        .append(root).append(esc(src)).append("\"></p>\n");
            } else if (line.trim().length() > 0) {
                b.append("<p>").append(inline(line)).append("</p>\n");
            }
        }
        if (inList) {
            b.append("</ul>\n");
        }
        return b.append("</body></html>\n").toString();
    }

    private static String inline(String s) {
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char ch = s.charAt(i);
            int end = ch == '`' ? s.indexOf('`', i + 1) : -1;
            int link = ch == '[' ? s.indexOf("](", i) : -1;
            int close = link > 0 ? s.indexOf(')', link) : -1;
            if (end > 0) {
                b.append("<code>").append(esc(s.substring(i + 1, end))).append("</code>");
                i = end + 1;
            } else if (close > 0) {
                b.append("<a href=\"").append(esc(s.substring(link + 2, close))).append("\">")
                        .append(esc(s.substring(i + 1, link))).append("</a>");
                i = close + 1;
            } else {
                b.append(esc(String.valueOf(ch)));
                i++;
            }
        }
        return b.toString();
    }

    static void write(File f, String text) throws IOException {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
        try {
            w.write(text);
        } finally {
            w.close();
        }
    }
}
