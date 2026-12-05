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

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Field;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.MailMerge;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/// The Mailings tab -- a CSV data source, merge fields, preview and finish, envelopes and labels
/// -- and the field commands: show codes, edit, unlink, lock and move between fields. The merge
/// itself is `MailMerge` in the core.
final class DocMailings {
    private static final String TAB = "Mailings";
    private static final String FIELDS = "Insert";
    private static final int HIGHLIGHT = 0xd9d9d9;
    private static final String NO_SOURCE = "Choose recipients first";

    private final DocumentView view;
    private MailMerge source;
    private int record;
    private boolean previewing;
    private boolean highlighted;

    DocMailings(DocumentView view) {
        this.view = view;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    void register(CommandSet set) {
        mailings(set);
        merge(set);
        fields(set);
    }

    private void mailings(CommandSet set) {
        set.add(new OfficeCommand("mailings.start", TAB, "Start", "Start mail merge", FontImage.MATERIAL_MAIL,
                a -> startMenu(a))
                .arg("letters, envelopes, labels or normal; replace:envelopes or replace:labels over a "
                        + "document with content", v -> {
                            String kind = v.trim();
                            boolean replace = isReplace(kind);
                            kind = replace ? kind.substring(REPLACE.length()).trim() : kind;
                            if (("envelopes".equalsIgnoreCase(kind) || "labels".equalsIgnoreCase(kind))
                                    && !replace && !isEmpty()) {
                                return replaceRefused(kind);
                            }
                            return start(kind);
                        }));
        set.add(new OfficeCommand("mailings.recipients", TAB, "Start", "Select recipients",
                FontImage.MATERIAL_CONTACTS, a -> {
                    String v = Ask.value("Recipients", "CSV text or a .csv file, header row first", "");
                    if (v != null) {
                        report(recipients(v));
                    }
                }).arg("CSV text or a .csv file, header row first", v -> recipients(v)));
        set.add(new OfficeCommand("mailings.editRecipients", TAB, "Start", "Edit recipient list",
                FontImage.MATERIAL_EDIT_NOTE, a -> {
                    String v = Ask.value("Edit recipient", "record, column, value", "");
                    if (v != null) {
                        report(editRecipient(v));
                    }
                }).arg("record, column, value", v -> editRecipient(v)));
        set.add(new OfficeCommand("mailings.envelopes", TAB, "Create", "Envelopes", FontImage.MATERIAL_EMAIL,
                a -> {
                    if (confirmReplace("Envelope")) {
                        start("envelopes");
                    }
                }).arg("the address, lines separated by |; start with replace: over a document with content",
                        v -> {
                            boolean replace = isReplace(v);
                            if (!replace && !isEmpty()) {
                                return replaceRefused("envelopes");
                            }
                            String to = replace ? v.substring(REPLACE.length()) : v;
                            model().setDocument(MailMerge.envelope(to.replace('|', '\n'), model().getAuthor()));
                            return null;
                        }));
        set.add(new OfficeCommand("mailings.labels", TAB, "Create", "Labels", FontImage.MATERIAL_LABEL,
                a -> {
                    if (confirmReplace("Labels")) {
                        report(start("labels"));
                    }
                }).arg("labels across, 1 to 4; start with replace: over a document with content", v -> {
                    boolean replace = isReplace(v);
                    if (!replace && !isEmpty()) {
                        return replaceRefused("labels");
                    }
                    return labels((int) Ask.number(replace ? v.substring(REPLACE.length()) : v, 3));
                }));
        set.add(new OfficeCommand("mailings.highlightFields", TAB, "Write and insert fields",
                "Highlight merge fields", FontImage.MATERIAL_HIGHLIGHT, a -> highlight())
                .on(() -> highlighted));
        set.add(new OfficeCommand("mailings.addressBlock", TAB, "Write and insert fields", "Address block",
                FontImage.MATERIAL_HOME, a -> insert(MailMerge.addressBlock())));
        set.add(new OfficeCommand("mailings.greetingLine", TAB, "Write and insert fields", "Greeting line",
                FontImage.MATERIAL_WAVING_HAND, a -> insert(MailMerge.greetingLine("Dear")))
                .arg("the salutation, such as Dear", v -> {
                    insert(MailMerge.greetingLine(v.trim().length() == 0 ? "Dear" : v.trim()));
                    return null;
                }));
        set.add(new OfficeCommand("mailings.insertField", TAB, "Write and insert fields", "Insert merge field",
                FontImage.MATERIAL_DATA_OBJECT, a -> {
                    if (source == null) {
                        Ask.tell("Insert merge field", NO_SOURCE);
                        return;
                    }
                    final String[] cols = source.getHeader();
                    Runnable[] acts = new Runnable[cols.length];
                    for (int i = 0; i < cols.length; i++) {
                        final String c = cols[i];
                        acts[i] = () -> insert(MailMerge.mergeField(c));
                    }
                    Ask.choose(a, "Insert merge field", cols, -1, acts);
                }).arg("the column name", v -> {
                    if (v.trim().length() == 0) {
                        return "Give a column name";
                    }
                    insert(MailMerge.mergeField(v.trim()));
                    return null;
                }));
        set.add(new OfficeCommand("mailings.rules", TAB, "Write and insert fields", "Rules",
                FontImage.MATERIAL_RULE, a -> {
                    String v = Ask.value("Skip record if", "column = value", "");
                    if (v != null) {
                        report(rule(v));
                    }
                }).arg("skip records where column = value", v -> rule(v)));
        set.add(new OfficeCommand("mailings.matchFields", TAB, "Write and insert fields", "Match fields",
                FontImage.MATERIAL_COMPARE_ARROWS, a -> {
                    String v = Ask.value("Match fields", "column = field name", "");
                    if (v != null) {
                        report(matchFields(v));
                    }
                }).arg("column = field name", v -> matchFields(v)));
    }

    private void merge(CommandSet set) {
        set.add(new OfficeCommand("mailings.preview", TAB, "Preview results", "Preview results",
                FontImage.MATERIAL_PREVIEW, a -> report(preview(!previewing))).on(() -> previewing));
        set.add(new OfficeCommand("mailings.next", TAB, "Preview results", "Next record",
                FontImage.MATERIAL_NAVIGATE_NEXT, a -> report(go(record + 1))));
        set.add(new OfficeCommand("mailings.previous", TAB, "Preview results", "Previous record",
                FontImage.MATERIAL_NAVIGATE_BEFORE, a -> report(go(record - 1))));
        set.add(new OfficeCommand("mailings.findRecipient", TAB, "Preview results", "Find recipient",
                FontImage.MATERIAL_PERSON_SEARCH, a -> {
                    String v = Ask.value("Find recipient", "text in any column", "");
                    if (v != null) {
                        report(find(v));
                    }
                }).arg("text in any column", v -> find(v)));
        set.add(new OfficeCommand("mailings.checkErrors", TAB, "Finish", "Check for errors",
                FontImage.MATERIAL_FACT_CHECK, a -> {
                    String e = checkErrors();
                    Ask.tell("Check for errors", e == null ? "No merge errors" : e);
                }).arg("anything", v -> checkErrors()));
        set.add(new OfficeCommand("mailings.finish", TAB, "Finish", "Finish and merge",
                FontImage.MATERIAL_MERGE, a -> finishMenu(a))
                .arg("combined or each", v -> finish(v.trim())));
    }

    private void fields(CommandSet set) {
        set.add(new OfficeCommand("fields.toggleCode", FIELDS, "Fields", "Toggle field codes", (char) 0,
                a -> toggleCode()).hide().keywords("shift f9"));
        set.add(new OfficeCommand("view.fieldCodes", "View", "Show", "Field codes", (char) 0,
                a -> toggleCode()).hide().keywords("shift f9 show codes"));
        set.add(new OfficeCommand("fields.setCode", FIELDS, "Fields", "Edit field", (char) 0, a -> {
            Field f = fieldAtCaret();
            if (f == null) {
                Ask.tell("Edit field", "Put the caret on a field");
                return;
            }
            String v = Ask.value("Edit field", "the field code", f.instruction);
            if (v != null) {
                report(setCode(v));
            }
        }).hide().arg("the field code, such as DATE or PAGE", v -> setCode(v)));
        set.add(new OfficeCommand("fields.unlink", FIELDS, "Fields", "Unlink field", (char) 0,
                a -> report(rewrite(true, null))).hide().keywords("convert to text"));
        set.add(new OfficeCommand("fields.lock", FIELDS, "Fields", "Lock field", (char) 0,
                a -> report(rewrite(false, Boolean.TRUE))).hide());
        set.add(new OfficeCommand("fields.unlock", FIELDS, "Fields", "Unlock field", (char) 0,
                a -> report(rewrite(false, Boolean.FALSE))).hide());
        set.add(new OfficeCommand("fields.next", FIELDS, "Fields", "Next field", (char) 0,
                a -> moveToField(true)).hide().keywords("f11"));
        set.add(new OfficeCommand("fields.previous", FIELDS, "Fields", "Previous field", (char) 0,
                a -> moveToField(false)).hide().keywords("shift f11"));
    }

    private void startMenu(com.codename1.ui.Component a) {
        Runnable[] acts = new Runnable[4];
        acts[0] = this::startLetters;
        acts[1] = () -> {
            if (confirmReplace("Envelope")) {
                start("envelopes");
            }
        };
        acts[2] = () -> {
            if (confirmReplace("Labels")) {
                report(start("labels"));
            }
        };
        acts[3] = () -> report(start("normal"));
        Ask.choose(a, "Start mail merge", new String[] {"Letters", "Envelopes", "Labels", "Normal document"},
                -1, acts);
    }

    /// Starts a letter merge from the menu: asks for the recipients first when none are chosen.
    private void startLetters() {
        if (source == null) {
            String v = Ask.value("Select recipients", "a CSV file name, or the rows with a header", "");
            if (v == null) {
                return;
            }
            String err = recipients(v);
            if (err != null) {
                report(err);
                return;
            }
        }
        report(start("letters"));
    }

    /// Envelopes and labels replace the whole document. That is one undo step, but it is
    /// still asked first when there is anything to lose.
    private boolean confirmReplace(String what) {
        return isEmpty() || Ask.confirm(what, "This replaces the whole document. Undo brings it back.", "Replace");
    }

    // A command line cannot be asked, so over a document with content it must say so itself:
    // the argument starts with "replace:", the same consent the dialog's Replace button gives.
    private static final String REPLACE = "replace:";

    private static boolean isReplace(String v) {
        return v != null && v.regionMatches(true, 0, REPLACE, 0, REPLACE.length());
    }

    private static String replaceRefused(String kind) {
        return "This replaces the whole document; give replace: before the argument to " + kind
                + " to confirm";
    }

    private boolean isEmpty() {
        Document d = doc();
        // a lone table or picture is content: only no block, or one empty paragraph, is nothing
        return d.blocks.isEmpty() || d.blocks.size() == 1 && d.blocks.get(0) instanceof Paragraph
                && ((Paragraph) d.blocks.get(0)).text.length() == 0;
    }

    private void finishMenu(com.codename1.ui.Component a) {
        Runnable[] acts = {() -> report(finish("combined")), () -> report(finish("each"))};
        Ask.choose(a, "Finish and merge", new String[] {"One combined document", "A document per record"},
                -1, acts);
    }

    private static void report(String error) {
        if (error != null) {
            Ask.tell("Mailings", error);
        }
    }

    // ---- data source ----

    private String start(String kind) {
        if ("normal".equalsIgnoreCase(kind)) {
            if (source == null && !previewing) {
                return "Mail merge is off: this is a normal document";
            }
            preview(false);
            source = null;
            return null;
        }
        if ("letters".equalsIgnoreCase(kind)) {
            // the document itself is the letter: merge mode on, back to the first record,
            // showing the field codes until the person previews
            if (source == null) {
                return NO_SOURCE;
            }
            record = 0;
            if (previewing) {
                preview(false);
            }
            return null;
        }
        if ("envelopes".equalsIgnoreCase(kind)) {
            String to = source != null && source.size() > 0 ? source.resultFor(MailMerge.addressBlock(),
                    Math.max(0, record)).replace(", ", "\n") : Ask.value("Envelope", "the address", "");
            if (to != null) {
                model().setDocument(MailMerge.envelope(to, model().getAuthor()));
            }
            return null;
        }
        if ("labels".equalsIgnoreCase(kind)) {
            return labels(3);
        }
        return "Give letters, envelopes, labels or normal";
    }

    private String labels(int across) {
        if (source == null) {
            return NO_SOURCE;
        }
        model().setDocument(source.labels(Math.max(1, Math.min(4, across))));
        return null;
    }

    private String recipients(String v) {
        String text = v.trim();
        if (text.indexOf('\n') < 0 && text.indexOf(',') < 0 && text.length() > 0) {
            String path = text.startsWith("file:") ? text : FileSystemStorage.getInstance().getAppHomePath() + text;
            if (!FileSystemStorage.getInstance().exists(path)) {
                return "No such file: " + text;
            }
            try {
                InputStream in = FileSystemStorage.getInstance().openInputStream(path); // NOPMD CloseResource - Util.cleanup closes it
                try {
                    text = new String(Util.readInputStream(in), "UTF-8");
                } finally {
                    Util.cleanup(in);
                }
            } catch (java.io.IOException e) {
                return "Could not read " + text;
            }
        }
        MailMerge m = MailMerge.fromCsv(text);
        if (m.getHeader().length == 0 || m.size() == 0) {
            return "Give a header row and at least one record";
        }
        source = m;
        record = 0;
        if (previewing) {
            preview(true);
        }
        return null;
    }

    private String editRecipient(String v) {
        if (source == null) {
            return NO_SOURCE;
        }
        String[] parts = DocTabs.split(v, ',');
        if (parts.length < 3) {
            return "Give record, column, value";
        }
        StringBuilder value = new StringBuilder(parts[2].trim());
        for (int i = 3; i < parts.length; i++) {
            value.append(',').append(parts[i]);
        }
        if (!source.set((int) Ask.number(parts[0].trim(), 0) - 1, parts[1].trim(), value.toString())) {
            return "No such record or column";
        }
        if (previewing) {
            preview(true);
        }
        return null;
    }

    private String rule(String v) {
        int eq = v.indexOf('=');
        if (eq <= 0) {
            return "Give column = value";
        }
        insert(MailMerge.skipIf(v.substring(0, eq).trim(), v.substring(eq + 1).trim()));
        return null;
    }

    private String matchFields(String v) {
        if (source == null) {
            return NO_SOURCE;
        }
        int eq = v.indexOf('=');
        if (eq <= 0 || !source.match(v.substring(0, eq).trim(), v.substring(eq + 1).trim())) {
            return "Give an existing column = field name";
        }
        if (previewing) {
            preview(true);
        }
        return null;
    }

    private void insert(Field f) {
        TextPosition c = view.getCaret();
        if (c == null) {
            return;
        }
        view.setCaret(model().insertObject(c, f));
    }

    private void highlight() {
        final boolean on = !highlighted;
        highlighted = on;
        Document d = doc();
        List<Block> out = new ArrayList<Block>(d.blocks);
        boolean changed = false;
        for (int i = 0; i < out.size(); i++) {
            if (!(out.get(i) instanceof Paragraph)) {
                continue;
            }
            Paragraph p = (Paragraph) out.get(i);
            RichText.Builder b = new RichText.Builder();
            boolean here = false;
            for (int r = 0; r < p.text.runCount(); r++) {
                Inline o = p.text.runObject(r);
                TextStyle st = p.text.runStyle(r);
                if (o instanceof Field && MailMerge.isMergeField((Field) o)) {
                    TextStyle n = st.withBackground(on ? HIGHLIGHT : TextStyle.DEFAULT.background);
                    here = here || !n.equals(st);
                    b.append(o, n);
                } else if (o != null) {
                    b.append(o, st);
                } else {
                    b.append(p.text.runText(r), st);
                }
            }
            if (here) {
                out.set(i, p.withText(b.build()));
                changed = true;
            }
        }
        if (changed) {
            model().setDocument(d.withBlocks(out));
        }
    }

    // ---- preview and finish ----

    private String preview(boolean on) {
        if (on && source == null) {
            return NO_SOURCE;
        }
        previewing = on;
        Document d = on ? source.preview(doc(), record) : source == null ? doc() : source.preview(doc(), -1);
        if (!on && source == null) {
            d = MailMerge.mapFields(doc(), f -> MailMerge.isMergeField(f) && !"SKIPIF".equals(f.type())
                    ? f.withResult((char) 0xab + MailMerge.fieldName(f) + (char) 0xbb) : null);
        }
        if (d != doc()) { // NOPMD CompareObjectsWithEquals - same instance when unchanged
            model().setDocument(d);
        }
        return null;
    }

    private String go(int index) {
        if (source == null) {
            return NO_SOURCE;
        }
        record = Math.max(0, Math.min(source.size() - 1, index));
        return preview(true);
    }

    private String find(String text) {
        if (source == null) {
            return NO_SOURCE;
        }
        int i = source.find(text.trim(), record);
        if (i < 0) {
            return "No recipient contains " + text.trim();
        }
        return go(i);
    }

    private String checkErrors() {
        if (source == null) {
            return NO_SOURCE;
        }
        List<String> missing = source.missingFields(doc());
        if (missing.isEmpty()) {
            return null;
        }
        StringBuilder b = new StringBuilder("No column for: ");
        for (int i = 0; i < missing.size(); i++) {
            b.append(i > 0 ? ", " : "").append(missing.get(i));
        }
        return b.toString();
    }

    private String finish(String how) {
        if (source == null) {
            return NO_SOURCE;
        }
        String e = checkErrors();
        if (e != null) {
            return e;
        }
        if ("combined".equalsIgnoreCase(how)) {
            previewing = false;
            model().setDocument(source.mergeCombined(doc()));
            return null;
        }
        if (!"each".equalsIgnoreCase(how)) {
            return "Give combined or each";
        }
        List<Document> each = source.mergeEach(doc());
        FileSystemStorage fs = FileSystemStorage.getInstance();
        try {
            for (int i = 0; i < each.size(); i++) {
                OutputStream out = fs.openOutputStream(fs.getAppHomePath() + "merge-" + (i + 1) + ".docx"); // NOPMD CloseResource - Util.cleanup closes it
                try {
                    each.get(i).write(out, Document.Format.DOCX);
                } finally {
                    Util.cleanup(out);
                }
            }
        } catch (java.io.IOException ex) {
            return "Could not save the merged documents";
        }
        Ask.tell("Finish and merge", each.size() + " documents saved as merge-1.docx onwards");
        return null;
    }

    // ---- fields ----

    private int fieldOffset(Paragraph p, int offset) {
        if (offset < p.text.length() && p.text.objectAt(offset) instanceof Field) {
            return offset;
        }
        if (offset > 0 && p.text.objectAt(offset - 1) instanceof Field) {
            return offset - 1;
        }
        return -1;
    }

    private Field fieldAtCaret() {
        TextPosition c = view.getCaret();
        Paragraph p = c == null ? null : model().findParagraph(c.paragraphId);
        int at = p == null ? -1 : fieldOffset(p, c.offset);
        return at < 0 ? null : (Field) p.text.objectAt(at);
    }

    private void replaceAtCaret(Field f) {
        TextPosition c = view.getCaret();
        Paragraph p = model().findParagraph(c.paragraphId);
        model().replaceParagraph(p.withText(p.text.withObject(fieldOffset(p, c.offset), f)));
    }

    private void toggleCode() {
        Field f = fieldAtCaret();
        if (f != null) {
            replaceAtCaret(f.withShowCode(!f.showCode));
            return;
        }
        final boolean[] any = new boolean[1];
        MailMerge.mapFields(doc(), x -> {
            any[0] = any[0] || x.showCode;
            return null;
        });
        final boolean show = !any[0];
        Document d = MailMerge.mapFields(doc(), x -> x.withShowCode(show));
        if (d != doc()) { // NOPMD CompareObjectsWithEquals - same instance when unchanged
            model().setDocument(d);
        }
    }

    private String setCode(String v) {
        Field f = fieldAtCaret();
        if (f == null) {
            return "Put the caret on a field";
        }
        if (v.trim().length() == 0) {
            return "Give a field code";
        }
        replaceAtCaret(f.withInstruction(v.trim()));
        Document d = MailMerge.updateFields(doc(), model().getAuthor(), doc().title, System.currentTimeMillis());
        if (d != doc()) { // NOPMD CompareObjectsWithEquals - same instance when unchanged
            model().setDocument(d);
        }
        return null;
    }

    private String rewrite(final boolean unlink, final Boolean lock) {
        TextPosition[] sel = view.getSelection();
        if (sel == null) {
            Field f = fieldAtCaret();
            if (f == null) {
                return "Put the caret on a field";
            }
            if (unlink) {
                TextPosition c = view.getCaret();
                Paragraph p = model().findParagraph(c.paragraphId);
                int at = fieldOffset(p, c.offset);
                RichText t = p.text.delete(at, at + 1).insert(at, RichText.of(f.result, p.text.styleAt(at)));
                model().replaceParagraph(p.withText(t));
            } else {
                replaceAtCaret(f.withLocked(lock.booleanValue()));
            }
            return null;
        }
        Document d = doc();
        List<Block> out = new ArrayList<Block>(d.blocks);
        boolean inside = false;
        for (int i = 0; i < out.size(); i++) {
            Block blk = out.get(i);
            boolean first = blk.id().equals(sel[0].paragraphId);
            inside = inside || first;
            if (inside && blk instanceof Paragraph) {
                Paragraph p = (Paragraph) blk;
                out.set(i, p.withText(MailMerge.mapFields(p.text, f -> unlink ? f.result : f.withLocked(lock.booleanValue()))));
            }
            if (blk.id().equals(sel[1].paragraphId)) {
                break;
            }
        }
        model().setDocument(d.withBlocks(out));
        return null;
    }

    private void moveToField(boolean forward) {
        TextPosition c = view.getCaret();
        if (c == null) {
            return;
        }
        List<TextPosition> all = new ArrayList<TextPosition>();
        int here = -1;
        Document d = doc();
        for (int i = 0; i < d.blocks.size(); i++) {
            if (!(d.blocks.get(i) instanceof Paragraph)) {
                continue;
            }
            Paragraph p = (Paragraph) d.blocks.get(i);
            if (p.id.equals(c.paragraphId)) {
                here = all.size();
            }
            int off = 0;
            for (int r = 0; r < p.text.runCount(); r++) {
                if (p.text.runObject(r) instanceof Field) {
                    TextPosition at = new TextPosition(p.id, off);
                    if (p.id.equals(c.paragraphId) && off < c.offset) {
                        here = all.size() + 1;
                    }
                    all.add(at);
                }
                off += p.text.runText(r).length();
            }
        }
        if (all.isEmpty()) {
            return;
        }
        // here is the index of the first field at or after the caret
        int target;
        if (forward) {
            target = here;
            if (target >= 0 && target < all.size() && all.get(target).paragraphId.equals(c.paragraphId)
                    && all.get(target).offset == c.offset) {
                target++;
            }
        } else {
            target = here - 1;
        }
        if (target < 0 || target >= all.size()) {
            target = forward ? 0 : all.size() - 1;
        }
        view.setCaret(all.get(target));
    }
}
