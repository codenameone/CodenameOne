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

import com.codenameone.office.commands.Trouble;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Preferences;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentCompare;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.VersionHistory;
import com.codenameone.office.model.VersionStore;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/// The rest of the File tab -- versions, recovery, autosave, templates, options -- and the
/// dialogs that gather several existing commands in one place: paste special, the clipboard,
/// advanced find, the font dialog, text effects and defining a list.
final class DocFileExtras {
    /// The preference the app reads before it schedules a save after an edit.
    public static final String AUTOSAVE = "office.autosave";
    private static final String FILE = "File";
    private static final String HOME = "Home";
    private static final String TEMPLATES = "templates";
    private static final String EXT = ".cn1doc";
    private static final int CLIPS = 24;
    private static final String[] PASTES = {"edit.paste", "edit.pasteText", "edit.pasteMerge", "edit.pasteFormat"};
    private static final String[] PASTE_NAMES = {"source", "text", "merge", "formatting"};
    private static final String[] EFFECTS = {"format.outline", "format.shadow", "format.emboss",
        "format.engrave", "format.smallCaps", "format.allCaps", "format.hidden"};
    private static final String[] EFFECT_NAMES = {"outline", "shadow", "emboss", "engrave",
        "smallcaps", "allcaps", "hidden"};

    /// What was copied or cut in this session, newest first.
    private static final List<String> CLIPBOARD = new ArrayList<String>();

    private final DocumentView view;
    // versions when the host gave the view no store of its own (a document opened by itself)
    private final MemoryVersions memory = new MemoryVersions();
    private Document opened;

    DocFileExtras(DocumentView view) {
        this.view = view;
    }

    /// Whether the app saves by itself a moment after each edit.
    ///
    /// #### Returns
    ///
    /// true unless the person turned AutoSave off
    public static boolean autosave() {
        return Preferences.get(AUTOSAVE, true);
    }

    /// Records what the clipboard holds after a copy or a cut, for the clipboard pane.
    static void remember() {
        Object o = Display.getInstance().getPasteDataFromClipboard();
        if (o instanceof String && ((String) o).length() > 0) {
            String s = (String) o;
            CLIPBOARD.remove(s);
            CLIPBOARD.add(0, s);
            while (CLIPBOARD.size() > CLIPS) {
                CLIPBOARD.remove(CLIPBOARD.size() - 1);
            }
        }
    }

    void register(final CommandSet set) {
        opened = doc();
        fileTab(set);
        set.add(new OfficeCommand("edit.pasteSpecial", HOME, "Clipboard", "Paste special", (char) 0, a -> {
            String[] labels = {"Keep source formatting", "Keep text only", "Merge formatting", "Formatting only"};
            Runnable[] acts = new Runnable[PASTES.length];
            for (int i = 0; i < PASTES.length; i++) {
                final String id = PASTES[i];
                acts[i] = () -> set.get(id).run(a);
            }
            Ask.choose(a, "Paste special", labels, -1, acts);
        }).arg("source, text, merge or formatting", v -> {
            for (int i = 0; i < PASTE_NAMES.length; i++) {
                if (PASTE_NAMES[i].equalsIgnoreCase(v.trim())) {
                    set.get(PASTES[i]).run((Component) null);
                    return null;
                }
            }
            return "Give source, text, merge or formatting";
        }).hide().keywords("paste as"));
        set.add(new OfficeCommand("edit.clipboardPane", HOME, "Clipboard", "Clipboard",
                FontImage.MATERIAL_CONTENT_PASTE, a -> clipboardPane(a))
                .arg("the number of a copied item, 1 being the newest", v -> {
                    int n = (int) Ask.number(v.trim(), -1);
                    if (n < 1 || n > CLIPBOARD.size()) {
                        return "No item " + v;
                    }
                    pasteClip(CLIPBOARD.get(n - 1));
                    return null;
                }).hide().keywords("history office clipboard"));
        set.add(new OfficeCommand("edit.advancedFind", HOME, "Editing", "Advanced find", (char) 0, a -> {
            String v = Ask.value("Advanced find", "Start with case: and/or word: to narrow the match", "");
            if (v != null) {
                tellError("Advanced find", advancedFind(v));
            }
        }).arg("text, optionally after case: and word:", this::advancedFind).hide()
                .keywords("match case whole word"));
        set.add(new OfficeCommand("format.fontDialog", HOME, "Font", "Font settings",
                FontImage.MATERIAL_TEXT_FORMAT, a -> {
                    String v = Ask.value("Font", "Family, size and bold, italic or underline", "");
                    if (v != null) {
                        tellError("Font", fontDialog(set, v));
                    }
                }).arg("family, size, then bold, italic or underline, such as Serif 14 bold",
                        v -> fontDialog(set, v)).hide());
        set.add(new OfficeCommand("format.textEffects", HOME, "Font", "Text effects",
                FontImage.MATERIAL_AUTO_AWESOME, a -> {
                    String[] labels = new String[EFFECTS.length];
                    Runnable[] acts = new Runnable[EFFECTS.length];
                    for (int i = 0; i < EFFECTS.length; i++) {
                        final OfficeCommand c = set.get(EFFECTS[i]);
                        labels[i] = c.getLabel() + (c.isOn() ? " (on)" : "");
                        acts[i] = () -> c.run(a);
                    }
                    Ask.choose(a, "Text effects", labels, -1, acts);
                }).arg("outline, shadow, emboss, engrave, smallcaps, allcaps or hidden", v -> {
                    for (int i = 0; i < EFFECT_NAMES.length; i++) {
                        if (EFFECT_NAMES[i].equalsIgnoreCase(v.trim())) {
                            set.get(EFFECTS[i]).run((Component) null);
                            return null;
                        }
                    }
                    return "Not an effect: " + v;
                }).hide());
        set.add(new OfficeCommand("list.define", HOME, "Paragraph", "Define new list", (char) 0, a -> {
            String v = Ask.value("Define list", "bullet CHAR, or number 1|a|A|i|I and a start value", "number 1 1");
            if (v != null) {
                tellError("Define list", defineList(set, v));
            }
        }).arg("bullet CHAR, or number FORMAT START, such as number a 3", v -> defineList(set, v)).hide());
    }

    private static void tellError(String title, String err) {
        if (err != null) {
            Ask.tell(title, err);
        }
    }

    private void fileTab(final CommandSet set) {
        set.add(new OfficeCommand("file.autosave", FILE, "Save", "AutoSave", FontImage.MATERIAL_SAVE,
                a -> Preferences.set(AUTOSAVE, !autosave())).on(DocFileExtras::autosave)
                .arg("on or off", v -> {
                    String s = v.trim();
                    if ("on".equalsIgnoreCase(s) || "off".equalsIgnoreCase(s)) {
                        Preferences.set(AUTOSAVE, "on".equalsIgnoreCase(s));
                        return null;
                    }
                    return "Give on or off";
                }));
        set.add(new OfficeCommand("file.versions", FILE, "Info", "Version history", FontImage.MATERIAL_HISTORY,
                a -> versionPane(a)).arg("save NAME, or restore N", this::versionArg)
                .keywords("history snapshot restore"));
        set.add(new OfficeCommand("file.printMarkup", FILE, "Print", "Print with markup", FontImage.MATERIAL_PRINT,
                a -> printMarkup()).arg("the PDF file to write", this::writeMarkup)
                .keywords("print comments revisions tracked changes balloons pdf"));
        set.add(new OfficeCommand("file.recover", FILE, "Info", "Recover opened version", FontImage.MATERIAL_RESTORE,
                a -> recover()).arg("yes", v -> {
                    recover();
                    return null;
                }).keywords("revert recover unsaved"));
        set.add(new OfficeCommand("file.saveTemplate", FILE, "Save", "Save as template", (char) 0, a -> {
            String v = Ask.value("Save as template", "Template name", doc().title);
            if (v != null) {
                String err = saveTemplate(v);
                Ask.tell("Save as template", err != null ? err : "Saved the template " + v.trim() + ".");
            }
        }).arg("the template's name", this::saveTemplate));
        set.add(new OfficeCommand("file.newFromTemplate", FILE, "New", "New from template", (char) 0,
                a -> pickTemplate(a)).arg("the template's name", this::useTemplate));
        set.add(new OfficeCommand("tools.templates", FILE, "Save", "Manage templates", (char) 0,
                a -> pickTemplate(a)).arg("delete NAME", this::deleteTemplate).hide());
        set.add(new OfficeCommand("file.options", FILE, "Options", "Options", FontImage.MATERIAL_SETTINGS, a -> {
            final String[] ids = {"file.autosave", "review.trackChanges", "view.navigationPane"};
            String[] labels = new String[ids.length];
            Runnable[] acts = new Runnable[ids.length];
            for (int i = 0; i < ids.length; i++) {
                final OfficeCommand c = set.get(ids[i]);
                labels[i] = c.getLabel() + (c.isOn() ? ": on" : ": off");
                acts[i] = () -> c.run(a);
            }
            Ask.choose(a, "Options", labels, -1, acts);
        }).arg("autosave on or autosave off", v -> {
            String s = v.trim();
            if (s.regionMatches(true, 0, "autosave ", 0, 9)) {
                return set.get("file.autosave").run(s.substring(9));
            }
            return "Give autosave on or autosave off";
        }).keywords("settings preferences"));
    }

    // the PDF with the tracked changes and the comments in a panel beside each page
    String writeMarkup(String path) {
        try {
            PdfFonts.install();
            OutputStream out = FileSystemStorage.getInstance().openOutputStream(path.trim());
            try {
                com.codename1.wordprocessing.PdfExport.writeWithMarkup(doc(), out);
            } finally {
                out.close();
            }
            return null;
        } catch (IOException ex) {
            return "Cannot write the PDF. " + Trouble.explain(ex);
        }
    }

    private void printMarkup() {
        final String path = FileSystemStorage.getInstance().getAppHomePath() + "markup-" + System.currentTimeMillis() + ".pdf";
        String err = writeMarkup(path);
        if (err != null) {
            Ask.tell("Print with markup", err);
        } else if (com.codename1.printing.Printer.isPrintingSupported()) {
            com.codename1.printing.Printer.printPDF(path, r -> FileSystemStorage.getInstance().delete(path));
            Ask.tell("Print with markup", "Sent the document with its tracked changes and comments to the printer.");
        } else {
            Ask.tell("Print with markup", "Saved the PDF with markup to " + path);
        }
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    private void clipboardPane(Component a) {
        if (CLIPBOARD.isEmpty()) {
            Ask.tell("Clipboard", "Nothing has been copied yet.");
            return;
        }
        String[] labels = new String[CLIPBOARD.size()];
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final String s = CLIPBOARD.get(i);
            labels[i] = s.length() > 40 ? s.substring(0, 40) + "..." : s;
            acts[i] = () -> pasteClip(s);
        }
        Ask.choose(a, "Clipboard", labels, -1, acts);
    }

    private void pasteClip(String s) {
        Display.getInstance().copyToClipboard(s);
        view.pasteClipboard();
    }

    // ---- versions ----

    private VersionStore store() {
        Object o = view.getClientProperty(VersionStore.KEY);
        return o instanceof VersionStore ? (VersionStore) o : memory;
    }

    private void versionPane(Component a) {
        List<VersionStore.Version> versions = store().getVersions();
        String[] labels = new String[versions.size() * 2 + 1];
        Runnable[] acts = new Runnable[labels.length];
        labels[0] = "Save this version";
        acts[0] = () -> {
            String err = saveVersion(null);
            Ask.tell("Version history", err != null ? err : "Saved the version.");
        };
        for (int i = 0; i < versions.size(); i++) {
            final int n = i;
            VersionStore.Version v = versions.get(i);
            String name = VersionHistory.authorName(v.author, store().getReplicaNames(), store().getLocalReplica());
            String by = name == null ? "" : ", " + name;
            labels[i + 1] = "Restore " + v.name + " (" + new java.util.Date(v.time) + by + ")";
            acts[i + 1] = () -> tellError("Version history", restoreVersion(n));
            labels[versions.size() + i + 1] = "Compare " + v.name + " with now";
            acts[versions.size() + i + 1] = () -> comparePane(a, n);
        }
        Ask.choose(a, "Version history", labels, -1, acts);
    }

    /// What changed since a version, a paragraph per entry with who changed it last and in
    /// which version that change was first saved; choosing one puts that paragraph back as it
    /// was in the version, as one undoable edit, and leaves the rest of the document alone.
    private void comparePane(Component a, int n) {
        final Document older;
        try {
            older = Document.read(new ByteArrayInputStream(store().getVersions().get(n).data), Document.Format.NATIVE);
        } catch (IOException ex) {
            Trouble.show("Cannot read the version", ex);
            return;
        }
        List<VersionHistory.Change> changes = VersionHistory.compare(older, doc(), store().getHistory(),
                store().getVersions());
        if (changes.isEmpty()) {
            Ask.tell("Compare", "No paragraph changed since this version.");
            return;
        }
        String[] labels = new String[changes.size()];
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final VersionHistory.Change c = changes.get(i);
            String name = VersionHistory.authorName(c.author, store().getReplicaNames(), store().getLocalReplica());
            String who = name == null ? "unknown" : name;
            String when = c.when < 0 ? "not in a version yet" : String.valueOf(new java.util.Date(c.when));
            labels[i] = (c.before == null ? "Added: " : "Changed: ") + clip(c.after) + " - " + who + ", " + when;
            acts[i] = () -> {
                if (c.before == null) {
                    Ask.tell("Compare", "This paragraph is new since the version.");
                } else {
                    DocumentCompare.restoreBlock(view.getModel(), older, c.blockId);
                }
            };
        }
        Ask.choose(a, "Restore a paragraph", labels, -1, acts);
    }

    private static String clip(String s) {
        return s.length() > 40 ? s.substring(0, 40) + "..." : s;
    }

    String versionArg(String v) {
        String s = v.trim();
        if (s.regionMatches(true, 0, "restore ", 0, 8)) {
            int n = (int) Ask.number(s.substring(8).trim(), -1);
            if (n < 1 || n > store().getVersions().size()) {
                return "No version " + s.substring(8).trim();
            }
            return restoreVersion(n - 1);
        }
        if (s.regionMatches(true, 0, "save", 0, 4)) {
            return saveVersion(s.substring(4).trim());
        }
        return "Give save NAME, or restore N";
    }

    private String saveVersion(String name) {
        VersionStore st = store();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try {
            doc().write(bo, Document.Format.NATIVE);
        } catch (IOException ex) {
            return "Cannot save the version. " + Trouble.explain(ex);
        }
        String n = name == null || name.length() == 0 ? "Version " + (st.getVersions().size() + 1) : name;
        st.addVersion(new VersionStore.Version(n, System.currentTimeMillis(), bo.toByteArray()));
        return null;
    }

    private String restoreVersion(int n) {
        try {
            view.getModel().setDocument(Document.read(new ByteArrayInputStream(store().getVersions().get(n).data),
                    Document.Format.NATIVE));
            return null;
        } catch (IOException ex) {
            return "Cannot restore the version. " + Trouble.explain(ex);
        }
    }

    private static final class MemoryVersions implements VersionStore {
        private final List<Version> list = new ArrayList<Version>();

        @Override
        public List<Version> getVersions() {
            return new ArrayList<Version>(list);
        }

        @Override
        public void addVersion(Version v) {
            list.add(v);
        }

        @Override
        public List<com.codename1.collab.Op> getHistory() {
            return new ArrayList<com.codename1.collab.Op>();
        }

        @Override
        public java.util.Map<String, String> getReplicaNames() {
            return new java.util.HashMap<String, String>();
        }

        @Override
        public String getLocalReplica() {
            return null;
        }
    }

    private void recover() {
        view.getModel().setDocument(opened);
    }

    // ---- templates ----

    private static String dir() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String d = fs.getAppHomePath() + TEMPLATES;
        if (!fs.exists(d)) {
            fs.mkdir(d);
        }
        return d + "/";
    }

    // a template's file, or null for a name that cannot be a file name
    private static String templatePath(String name) {
        if (name.length() == 0 || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.startsWith(".")) {
            return null;
        }
        return dir() + name + EXT;
    }

    static List<String> templates() {
        List<String> out = new ArrayList<String>();
        try {
            for (String f : FileSystemStorage.getInstance().listFiles(dir())) {
                if (f.endsWith(EXT)) {
                    out.add(f.substring(0, f.length() - EXT.length()));
                }
            }
        } catch (IOException ex) {
            return out;
        }
        return out;
    }

    String saveTemplate(String name) {
        String path = templatePath(name.trim());
        if (path == null) {
            return "Not a template name: " + name;
        }
        try {
            OutputStream out = FileSystemStorage.getInstance().openOutputStream(path);
            try {
                doc().write(out, Document.Format.NATIVE);
            } finally {
                out.close();
            }
            return null;
        } catch (IOException ex) {
            return "Cannot save the template. " + Trouble.explain(ex);
        }
    }

    String useTemplate(String name) {
        String path = templatePath(name.trim());
        if (path == null || !FileSystemStorage.getInstance().exists(path)) {
            return "No template " + name;
        }
        try {
            InputStream in = FileSystemStorage.getInstance().openInputStream(path);
            try {
                view.getModel().setDocument(Document.read(in, Document.Format.NATIVE));
            } finally {
                in.close();
            }
            return null;
        } catch (IOException ex) {
            return "Cannot read the template. " + Trouble.explain(ex);
        }
    }

    String deleteTemplate(String v) {
        String s = v.trim();
        if (!s.regionMatches(true, 0, "delete ", 0, 7)) {
            return "Give delete NAME";
        }
        String path = templatePath(s.substring(7).trim());
        if (path == null || !FileSystemStorage.getInstance().exists(path)) {
            return "No template " + s.substring(7).trim();
        }
        FileSystemStorage.getInstance().delete(path);
        return null;
    }

    private void pickTemplate(Component a) {
        List<String> all = templates();
        if (all.isEmpty()) {
            Ask.tell("Templates", "Save a document as a template first.");
            return;
        }
        String[] labels = all.toArray(new String[all.size()]);
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final String n = labels[i];
            acts[i] = () -> {
                String err = useTemplate(n);
                Ask.tell("Templates", err != null ? err : "Started from the template " + n + ".");
            };
        }
        Ask.choose(a, "Templates", labels, -1, acts);
    }

    // ---- dialogs over existing commands ----

    /// Finds the next match after the selection, honouring `case:` (match case) and `word:`
    /// (whole words only) prefixes, wrapping around the document.
    String advancedFind(String v) {
        String s = v;
        boolean matchCase = false;
        boolean word = false;
        boolean more = true;
        while (more) {
            if (s.startsWith("case:")) {
                matchCase = true;
                s = s.substring(5);
            } else if (s.startsWith("word:")) {
                word = true;
                s = s.substring(5);
            } else {
                more = false;
            }
        }
        if (s.length() == 0) {
            return "Give the text to find";
        }
        List<Paragraph> all = DocWalk.paragraphs(doc());
        TextPosition[] sel = view.getSelection();
        TextPosition from = sel != null ? sel[1] : view.getCaret();
        int start = 0;
        int offset = 0;
        for (int i = 0; from != null && i < all.size(); i++) {
            if (all.get(i).id.equals(from.paragraphId)) {
                start = i;
                offset = from.offset;
                break;
            }
        }
        int n = all.size();
        for (int k = 0; k <= n && n > 0; k++) {
            Paragraph p = all.get((start + k) % n);
            String t = p.text.plainText();
            int at = DocWalk.indexOf(t, s, k == 0 ? offset : 0, matchCase);
            while (at >= 0 && word && !wholeWord(t, at, s.length())) {
                at = DocWalk.indexOf(t, s, at + 1, matchCase);
            }
            if (at >= 0) {
                view.setSelection(new TextPosition(p.id, at), new TextPosition(p.id, at + s.length()));
                view.revealCaret();
                return null;
            }
        }
        return "Not found: " + s;
    }

    static boolean wholeWord(String t, int at, int len) {
        return (at == 0 || !Character.isLetterOrDigit(t.charAt(at - 1)))
                && (at + len >= t.length() || !Character.isLetterOrDigit(t.charAt(at + len)));
    }

    String fontDialog(CommandSet set, String v) {
        StringBuilder family = new StringBuilder();
        for (String s : Words.of(v.trim())) {
            String toggle = "bold".equalsIgnoreCase(s) ? "format.bold" : "italic".equalsIgnoreCase(s)
                    ? "format.italic" : "underline".equalsIgnoreCase(s) ? "format.underline" : null;
            if (Ask.number(s, -1) > 0) {
                String err = set.get("format.size").run(s);
                if (err != null) {
                    return err;
                }
            } else if (toggle != null) {
                OfficeCommand c = set.get(toggle);
                if (!c.isOn()) {
                    c.run((Component) null);
                }
            } else {
                if (family.length() > 0) {
                    family.append(' ');
                }
                family.append(s);
            }
        }
        return family.length() > 0 ? set.get("format.font").run(family.toString()) : null;
    }

    String defineList(CommandSet set, String v) {
        String[] w = Words.of(v.trim());
        if (w.length == 2 && "bullet".equalsIgnoreCase(w[0])) {
            return set.get("para.defineBullet").run(w[1]);
        }
        if (w.length >= 2 && "number".equalsIgnoreCase(w[0])) {
            String err = set.get("para.defineNumber").run(w[1]);
            if (err != null || w.length < 3) {
                return err;
            }
            final int start = (int) Ask.number(w[2], -1);
            if (start < 0) {
                return "Not a start value: " + w[2];
            }
            view.formatParagraphs(p -> p.withListStart(start));
            return null;
        }
        return "Give bullet CHAR, or number FORMAT START";
    }
}
