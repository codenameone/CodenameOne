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

import com.codename1.io.filechooser.FileTypeFilter;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.spellcheck.Proofreader;
import com.codename1.spellcheck.SpellChecker;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Comment;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentCompare;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Revision;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;

/// The Review tab's thesaurus, language, comment replies, markup display, tracking options,
/// compare and combine, editing restrictions, Editor and Read Aloud commands.
final class DocReview {
    private static final String REVIEW = "Review";
    private static final String[] MARKUP_LABELS = {"All markup", "Simple markup", "No markup", "Original"};
    private static final String[] MARKUP_MODES = {DocumentView.MARKUP_ALL, DocumentView.MARKUP_SIMPLE,
        DocumentView.MARKUP_NONE, DocumentView.MARKUP_ORIGINAL};
    private static final String[] RESTRICT_LABELS = {"No restriction", "Read only", "Comments only",
        "Tracked changes only"};
    private static final String[] RESTRICT_MODES = {Document.NO_PROTECTION, Document.READ_ONLY,
        Document.COMMENTS_ONLY, Document.TRACKED_ONLY};

    /// A small built-in thesaurus: each row is a group of words that can stand for each other.
    static final String[][] SYNONYMS = {
        {"big", "large", "huge", "vast", "great"},
        {"small", "little", "tiny", "minor", "slight"},
        {"quick", "fast", "rapid", "swift", "speedy"},
        {"slow", "unhurried", "gradual", "leisurely"},
        {"good", "fine", "excellent", "sound", "decent"},
        {"bad", "poor", "awful", "inferior", "faulty"},
        {"happy", "glad", "cheerful", "pleased", "content"},
        {"sad", "unhappy", "gloomy", "downcast"},
        {"begin", "start", "commence", "launch", "open"},
        {"end", "finish", "conclude", "close", "stop"},
        {"show", "display", "reveal", "present", "demonstrate"},
        {"use", "employ", "apply", "utilize"},
        {"help", "assist", "aid", "support"},
        {"make", "create", "build", "produce", "form"},
        {"important", "significant", "key", "major", "vital"},
        {"easy", "simple", "straightforward", "effortless"},
        {"hard", "difficult", "tough", "demanding"},
        {"change", "alter", "modify", "adjust", "revise"},
        {"say", "state", "remark", "mention", "declare"},
        {"think", "believe", "consider", "suppose"},
        {"new", "fresh", "novel", "recent", "modern"},
        {"old", "aged", "ancient", "former", "dated"},
        {"jump", "leap", "spring", "bound", "hop"},
        {"brown", "tan", "umber", "chestnut"},
        {"fox", "vixen", "reynard"},
        {"line", "row", "strip", "stroke"},
        {"paragraph", "passage", "section", "segment"},
        {"check", "verify", "examine", "inspect", "review"},
        {"item", "entry", "element", "article"},
        {"report", "account", "statement", "summary"},
    };

    private final DocumentView view;

    /// Whether Read Aloud was started and not stopped; the button shows it, and pressing it again
    /// stops the speech.
    private boolean speaking;

    DocReview(DocumentView view) {
        this.view = view;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("review.thesaurus", REVIEW, "Proofing", "Thesaurus",
                FontImage.MATERIAL_MENU_BOOK, a -> thesaurus(a)).arg("a replacement for the word at the caret", v -> {
                    if (!replaceWord(v.trim())) {
                        return "Put the caret in a word";
                    }
                    return null;
                }));
        set.add(new OfficeCommand("review.editor", REVIEW, "Proofing", "Editor",
                FontImage.MATERIAL_RATE_REVIEW, a -> Ask.tell("Editor", editorReport())));
        set.add(new OfficeCommand("review.readAloud", REVIEW, "Speech", "Read aloud",
                FontImage.MATERIAL_RECORD_VOICE_OVER, a -> readAloud()).on(() -> speaking));
        set.add(new OfficeCommand("review.language", REVIEW, "Language", "Proofing language",
                FontImage.MATERIAL_LANGUAGE, a -> {
                    final List<String> langs = SpellChecker.getBundledLanguages();
                    if (langs.isEmpty()) {
                        Ask.tell("Language", "No proofing languages are installed.");
                        return;
                    }
                    String[] labels = langs.toArray(new String[langs.size()]);
                    Runnable[] acts = new Runnable[labels.length];
                    for (int i = 0; i < labels.length; i++) {
                        final String l = labels[i];
                        acts[i] = () -> language(l);
                    }
                    Ask.choose(a, "Proofing language", labels, -1, acts);
                }).arg("a language code, such as en", v -> {
                    language(v.trim());
                    return null;
                }));
        set.add(new OfficeCommand("review.reply", REVIEW, "Comments", "Reply",
                FontImage.MATERIAL_REPLY, a -> {
                    String text = Ask.value("Reply", "Your reply", "");
                    if (text != null && text.length() > 0) {
                        reply(text);
                    }
                }).arg("the reply", v -> reply(v) ? null : "Put the caret in a comment")
                .enabledWhen(() -> !view.getCommentsAtCaret().isEmpty(), "Put the caret in a comment"));
        set.add(new OfficeCommand("review.markup", REVIEW, "Tracking", "Display for review",
                FontImage.MATERIAL_PREVIEW, a -> {
                    int checked = 0;
                    Runnable[] acts = new Runnable[MARKUP_MODES.length];
                    for (int i = 0; i < acts.length; i++) {
                        final String mode = MARKUP_MODES[i];
                        if (mode.equals(view.getMarkup())) {
                            checked = i;
                        }
                        acts[i] = () -> view.setMarkup(mode);
                    }
                    Ask.choose(a, "Display for review", MARKUP_LABELS, checked, acts);
                }).arg("all, simple, none or original", v -> {
                    for (String mode : MARKUP_MODES) {
                        if (mode.equalsIgnoreCase(v.trim())) {
                            view.setMarkup(mode);
                            return null;
                        }
                    }
                    return "Give all, simple, none or original";
                }));
        set.add(new OfficeCommand("review.showMarkup", REVIEW, "Tracking", "Show comments",
                FontImage.MATERIAL_COMMENT, a -> view.setShowComments(!view.isShowComments()))
                .on(view::isShowComments));
        set.add(new OfficeCommand("review.changes", REVIEW, "Tracking", "Reviewing pane",
                FontImage.MATERIAL_LIST_ALT, a -> listChanges()));
        set.add(new OfficeCommand("review.trackingOptions", REVIEW, "Tracking", "Tracking options",
                FontImage.MATERIAL_TUNE, a -> {
                    boolean locked = Document.TRACKED_ONLY.equals(doc().protection);
                    String[] labels = {"Change author name...", locked ? "Unlock tracking" : "Lock tracking"};
                    Runnable[] acts = {() -> {
                        String name = Ask.value("Author name", "Changes and comments are signed with", model().getAuthor());
                        if (name != null && name.trim().length() > 0) {
                            author(name.trim());
                        }
                    }, () -> restrict(locked ? Document.NO_PROTECTION : Document.TRACKED_ONLY)};
                    Ask.choose(a, "Tracking options", labels, -1, acts);
                }).arg("the author name", v -> {
                    author(v.trim());
                    return null;
                }));
        set.add(new OfficeCommand("review.compare", REVIEW, "Compare", "Compare",
                FontImage.MATERIAL_COMPARE, a -> pick("Compare with", false))
                .arg("the path of the other version", v -> fromFile(v, false)));
        set.add(new OfficeCommand("review.combine", REVIEW, "Compare", "Combine",
                FontImage.MATERIAL_CALL_MERGE, a -> pick("Combine with", true))
                .arg("the path of the other copy", v -> fromFile(v, true)));
        set.add(new OfficeCommand("review.restrict", REVIEW, "Protect", "Restrict editing",
                FontImage.MATERIAL_LOCK, a -> {
                    int checked = 0;
                    Runnable[] acts = new Runnable[RESTRICT_MODES.length];
                    for (int i = 0; i < acts.length; i++) {
                        final String mode = RESTRICT_MODES[i];
                        if (mode.equals(doc().protection)) {
                            checked = i;
                        }
                        acts[i] = () -> restrict(mode);
                    }
                    Ask.choose(a, "Restrict editing", RESTRICT_LABELS, checked, acts);
                }).arg("none, readOnly, comments or trackedChanges", v -> {
                    for (String mode : RESTRICT_MODES) {
                        if (mode.equals(v.trim())) {
                            restrict(mode);
                            return null;
                        }
                    }
                    return "Give none, readOnly, comments or trackedChanges";
                }));
    }

    // ---- proofing ----

    /// The start and end of the word around an offset.
    static int[] wordAt(String t, int offset) {
        int a = Math.max(0, Math.min(offset, t.length()));
        int b = a;
        while (a > 0 && letter(t.charAt(a - 1))) {
            a--;
        }
        while (b < t.length() && letter(t.charAt(b))) {
            b++;
        }
        return new int[] {a, b};
    }

    private static boolean letter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '\'' || c > 127 && c != '\u00a0';
    }

    /// The synonyms of a word, without the word itself; empty when the thesaurus has none.
    static String[] synonyms(String word) {
        for (String[] group : SYNONYMS) {
            for (String w : group) {
                if (w.equalsIgnoreCase(word)) {
                    String[] out = new String[group.length - 1];
                    int k = 0;
                    for (String x : group) {
                        if (!x.equalsIgnoreCase(word)) {
                            out[k++] = matchCase(x, word);
                        }
                    }
                    return out;
                }
            }
        }
        return new String[0];
    }

    private static String matchCase(String w, String like) {
        if (like.length() > 0 && like.charAt(0) >= 'A' && like.charAt(0) <= 'Z' && w.length() > 0
                && w.charAt(0) >= 'a' && w.charAt(0) <= 'z') {
            return (char) (w.charAt(0) - ('a' - 'A')) + w.substring(1);
        }
        return w;
    }

    private int[] caretWord() {
        Paragraph p = view.getParagraphAtCaret();
        TextPosition c = view.getCaret();
        if (p == null || c == null) {
            return new int[0];
        }
        int[] w = wordAt(p.text.plainText(), c.offset);
        return w[0] == w[1] ? new int[0] : w;
    }

    private void thesaurus(com.codename1.ui.Component anchor) {
        int[] w = caretWord();
        if (w.length == 0) {
            Ask.tell("Thesaurus", "Put the caret in a word.");
            return;
        }
        String word = view.getParagraphAtCaret().text.plainText().substring(w[0], w[1]);
        String[] syn = synonyms(word);
        if (syn.length == 0) {
            Ask.tell("Thesaurus", "No synonyms for \"" + word + "\".");
            return;
        }
        Runnable[] acts = new Runnable[syn.length];
        for (int i = 0; i < syn.length; i++) {
            final String s = syn[i];
            acts[i] = () -> replaceWord(s);
        }
        Ask.choose(anchor, "Synonyms for " + word, syn, -1, acts);
    }

    boolean replaceWord(String replacement) {
        int[] w = caretWord();
        if (w.length == 0 || replacement.length() == 0) {
            return false;
        }
        Paragraph p = view.getParagraphAtCaret();
        DocumentModel m = model();
        m.beginGroup();
        try {
            TextPosition at = m.delete(new TextPosition(p.id, w[0]), new TextPosition(p.id, w[1]));
            view.setCaret(m.insertText(at, replacement, DocumentModel.typingStyle(p, w[0])));
        } finally {
            m.endGroup();
        }
        return true;
    }

    /// Readability figures: counts, average sentence length and a Flesch reading ease score.
    String editorReport() {
        int words = 0;
        int sentences = 0;
        int syllables = 0;
        for (Paragraph p : DocWalk.paragraphs(doc())) {
            String t = p.text.plainText();
            int i = 0;
            while (i < t.length()) {
                while (i < t.length() && !letter(t.charAt(i))) {
                    char c = t.charAt(i);
                    if (c == '.' || c == '!' || c == '?') {
                        sentences++;
                    }
                    i++;
                }
                int start = i;
                while (i < t.length() && letter(t.charAt(i))) {
                    i++;
                }
                if (i > start) {
                    words++;
                    syllables += syllables(t.substring(start, i));
                }
            }
        }
        sentences = Math.max(1, sentences);
        if (words == 0) {
            return "The document has no text to review.";
        }
        double perSentence = (double) words / sentences;
        int ease = (int) Math.round(206.835 - 1.015 * perSentence - 84.6 * syllables / (double) words);
        String spelling = view.getProofreader() == null ? "Spelling is not checked on this device."
                : "Use Spelling to step through suggestions.";
        return "Words: " + words + "\nSentences: " + sentences + "\nWords per sentence: "
                + Math.round(perSentence * 10) / 10.0 + "\nReading ease: " + ease + "\n" + spelling;
    }

    private static int syllables(String w) {
        int n = 0;
        boolean vowel = false;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            boolean v = "aeiouyAEIOUY".indexOf(c) >= 0;
            if (v && !vowel) {
                n++;
            }
            vowel = v;
        }
        return Math.max(1, n);
    }

    private void readAloud() {
        if (speaking) {
            speaking = false;
            Display.getInstance().textToSpeechStop();
            return;
        }
        Paragraph p = view.getParagraphAtCaret();
        String text = p == null ? doc().plainText() : p.text.displayText();
        if (!Display.getInstance().isTextToSpeechSupported()) {
            Ask.tell("Read aloud", "Speech is not available on this device.");
            return;
        }
        if (text.trim().length() == 0) {
            Ask.tell("Read aloud", "There is nothing to read here.");
            return;
        }
        speaking = true;
        Display.getInstance().textToSpeechSpeak(text, null);
    }

    void language(String lang) {
        SpellChecker spelling = SpellChecker.forLanguage(lang);
        if (spelling == null) {
            Ask.tell("Language", "There is no dictionary for " + lang + ".");
            return;
        }
        view.setProofreader(new Proofreader(spelling, null));
        Ask.tell("Language", "Proofing in " + lang + ".");
    }

    // ---- comments and changes ----

    boolean reply(String text) {
        List<Comment> here = view.getCommentsAtCaret();
        if (here.isEmpty()) {
            return false;
        }
        // reply to the thread, not to a reply in it
        Comment c = here.get(here.size() - 1);
        while (c.parentId != null && doc().comment(c.parentId) != null) {
            c = doc().comment(c.parentId);
        }
        return model().replyToComment(c.id, text) != null;
    }

    private void listChanges() {
        final List<Revision> all = model().getRevisions();
        if (all.isEmpty()) {
            Ask.tell("Reviewing pane", "There are no tracked changes.");
            return;
        }
        String[] labels = new String[all.size()];
        Runnable[] acts = new Runnable[all.size()];
        for (int i = 0; i < all.size(); i++) {
            final Revision r = all.get(i);
            String what = changedText(r);
            labels[i] = changeKind(r) + (r.author.length() > 0 ? " by " + r.author : "")
                    + (what.length() > 0 ? ": " + what : "");
            acts[i] = () -> select(r);
        }
        Ask.choose(null, "Reviewing pane", labels, -1, acts);
    }

    /// What a tracked change did, in the words of the reviewing pane: a property change (a table,
    /// row or cell whose formatting changed) and a move are neither an insertion nor a deletion.
    static String changeKind(Revision r) {
        if (Revision.PROPERTY_CHANGE.equals(r.kind)) {
            return "Formatted";
        }
        if (r.isMove()) {
            return r.isDeletion() ? "Moved from" : "Moved to";
        }
        return r.isDeletion() ? "Deleted" : "Inserted";
    }

    private String changedText(Revision r) {
        StringBuilder b = new StringBuilder();
        for (Paragraph p : DocWalk.paragraphs(doc())) {
            for (int i = 0; i < p.text.length() && b.length() < 40; i++) {
                if (r.equals(p.text.styleAt(i).revision)) {
                    b.append(p.text.plainText().charAt(i));
                }
            }
        }
        return b.toString();
    }

    private void select(Revision r) {
        for (Paragraph p : DocWalk.paragraphs(doc())) {
            for (int i = 0; i < p.text.length(); i++) {
                if (r.equals(p.text.styleAt(i).revision)) {
                    int end = i;
                    while (end < p.text.length() && r.equals(p.text.styleAt(end).revision)) {
                        end++;
                    }
                    view.setSelection(new TextPosition(p.id, i), new TextPosition(p.id, end));
                    view.revealCaret();
                    return;
                }
            }
        }
    }

    private void author(String name) {
        model().setAuthor(name);
        Ask.tell("Tracking options", "Changes and comments are now signed " + name + ".");
    }

    /// Sets the editing restriction and applies it to this editor: read only stops editing,
    /// tracked changes only turns tracking on.
    void restrict(String mode) {
        DocumentModel m = model();
        m.beginGroup();
        try {
            m.setDocument(doc().withProtection(mode));
            if (Document.TRACKED_ONLY.equals(mode) && !doc().trackChanges) {
                m.setTrackChanges(true);
            }
        } finally {
            m.endGroup();
        }
        view.setEditable(!Document.READ_ONLY.equals(mode));
    }

    // ---- compare and combine ----

    private void pick(String title, final boolean combine) {
        OpenFileRequest req = new OpenFileRequest().title(title);
        req.addFilter(new FileTypeFilter("Documents").extensions("docx", "odt", "rtf", "cn1doc", "md", "txt", "html"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r == null || r.isCancelled() || r.getPath() == null) {
                return;
            }
            String err = fromFile(r.getPath(), combine);
            if (err != null) {
                Ask.tell(title, err);
            }
        });
    }

    /// Compares or combines this document with another version read from a file.
    String fromFile(String path, boolean combine) {
        Document.Format f = Document.Format.forFileName(path);
        if (f == null) {
            return "Not a document this editor can read: " + path;
        }
        Document other;
        try {
            other = Document.read(new ByteArrayInputStream(DocInserts.read(path)), f);
        } catch (IOException e) {
            return "Cannot read " + path + ": " + e.getMessage();
        }
        apply(other, combine);
        return null;
    }

    /// Shows the other version's differences from this document as tracked changes, one undoable
    /// step.
    void apply(Document other, boolean combine) {
        String who = combine ? "Combined" : "Compare";
        Document d = combine ? DocumentCompare.combine(doc(), other, who)
                : DocumentCompare.compare(doc(), other, who, null);
        model().setDocument(d);
        if (model().getRevisions().isEmpty()) {
            Ask.tell(combine ? "Combine" : "Compare", "The documents are the same.");
        }
    }
}
