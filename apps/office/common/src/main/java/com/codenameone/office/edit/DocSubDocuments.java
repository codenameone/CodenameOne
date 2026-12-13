/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.io.filechooser.FileTypeFilter;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.SubDocuments;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// Master documents: inserting a linked sub-document, and updating, opening and unlinking the
/// one the caret is in. The content of a sub-document is shown in place and kept read-only;
/// the chapters command lists the headings of every sub-document, grouped by file.
final class DocSubDocuments {
    /// The client property of the view holding the path of the open document, against which a
    /// relative link is resolved.
    static final String PATH = "office.documentPath";
    /// The client property of the view holding a `java.util.function.Function<String, String>`
    /// that opens a file in the app as File > Open does, answering null or why it could not.
    static final String OPENER = "office.openDocument";
    private static final String GROUP = "Master document";
    private static final String NOT_IN = "The caret is not in a sub-document";
    private static final String HINT = "the path of the file to link";
    private final DocumentView view;

    DocSubDocuments(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("insert.subDocument", "Insert", GROUP, "Sub-document",
                FontImage.MATERIAL_LIBRARY_BOOKS, a -> pick()).arg(HINT, this::insert)
                .keywords("master document chapter include"));
        set.add(new OfficeCommand("subDocument.update", "Insert", GROUP, "Update sub-documents",
                FontImage.MATERIAL_UPDATE, a -> report(update())).hide()
                .enabledWhen(this::hasLinks, "The document has no sub-documents"));
        set.add(new OfficeCommand("subDocument.open", "Insert", GROUP, "Open sub-document",
                FontImage.MATERIAL_OPEN_IN_NEW, a -> report(open())).hide()
                .enabledWhen(() -> current() != null, NOT_IN));
        set.add(new OfficeCommand("subDocument.unlink", "Insert", GROUP, "Unlink sub-document",
                FontImage.MATERIAL_LINK_OFF, a -> report(unlink())).hide()
                .enabledWhen(() -> current() != null, NOT_IN));
        set.add(new OfficeCommand("subDocument.chapters", "Insert", GROUP, "Chapters",
                FontImage.MATERIAL_TOC, a -> chapters(a)).hide()
                .enabledWhen(this::hasLinks, "The document has no sub-documents"));
    }

    private Document doc() {
        return view.getModel().getDocument();
    }

    private boolean hasLinks() {
        return !SubDocuments.list(doc()).isEmpty();
    }

    static void report(String error) {
        if (error != null) {
            Ask.tell("Sub-document", error);
        }
    }

    private int caretBlock() {
        TextPosition c = view.getCaret();
        List<Block> blocks = doc().blocks;
        for (int i = 0; c != null && i < blocks.size(); i++) {
            if (blocks.get(i).id().equals(c.paragraphId)) {
                return i;
            }
        }
        return -1;
    }

    /// The sub-document the caret is in, or null.
    SubDocuments.Link current() {
        int at = caretBlock();
        return at < 0 ? null : SubDocuments.at(doc(), at);
    }

    private void pick() {
        OpenFileRequest req = new OpenFileRequest().title("Insert sub-document");
        req.addFilter(new FileTypeFilter("Documents").extensions("odt", "docx", "odm", "rtf", "md", "txt"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r != null && !r.isCancelled() && r.getPath() != null) {
                report(insert(r.getPath()));
            }
        });
    }

    /// Links the file at `path` after the caret's paragraph, showing its content.
    String insert(String path) {
        if (path == null || path.trim().length() == 0) {
            return "Name the file to link";
        }
        String source = path.trim();
        Document content;
        try {
            content = load(source);
        } catch (IOException e) {
            return "The file " + source + " could not be read";
        }
        int at = caretBlock();
        Document d = doc();
        int index = at < 0 ? d.blocks.size() : at + 1;
        Document out = SubDocuments.insert(d, index, source, content);
        view.getModel().setDocument(out);
        return null;
    }

    /// Updates the caret's sub-document, or every one and every INCLUDETEXT field when the
    /// caret is in none. A file that cannot be read keeps its link and the content last shown.
    String update() {
        return update(current());
    }

    /// Updates one sub-document, or all of them and the INCLUDETEXT fields for null.
    String update(SubDocuments.Link l) {
        Document d = doc();
        final List<String> missing = new ArrayList<String>();
        SubDocuments.Loader loader = source -> {
            try {
                return load(source);
            } catch (IOException e) {
                missing.add(source);
                throw e;
            }
        };
        Document out;
        if (l != null) {
            out = SubDocuments.update(d, l, loader);
        } else {
            out = SubDocuments.updateAll(d, loader);
            // each field is found again in the document the one before it produced
            int count = SubDocuments.includes(out).size();
            for (int i = 0; i < count; i++) {
                List<SubDocuments.Include> in = SubDocuments.includes(out);
                if (i >= in.size()) {
                    break;
                }
                try {
                    out = SubDocuments.update(out, in.get(i), loader);
                } catch (IOException e) {
                    // the loader noted it; the cached result stays
                }
            }
        }
        if (out != d) { // NOPMD CompareObjectsWithEquals - the same instance means nothing changed
            view.getModel().setDocument(out);
        }
        return missing.isEmpty() ? null : "Not found, the last content is kept: " + missing;
    }

    /// Opens the caret's sub-document's file in a tab of its own, as File > Open does.
    String open() {
        return open(current());
    }

    /// Opens a sub-document's file in a tab of its own, as File > Open does.
    String open(SubDocuments.Link l) {
        if (l == null) {
            return NOT_IN;
        }
        String path = resolve(l.source);
        if (!FileSystemStorage.getInstance().exists(path)) {
            return "The file " + l.source + " was not found";
        }
        Object opener = view.getClientProperty(OPENER);
        if (!(opener instanceof java.util.function.Function)) {
            return "Files cannot be opened here";
        }
        @SuppressWarnings("unchecked")
        java.util.function.Function<String, String> f = (java.util.function.Function<String, String>) opener;
        return f.apply(path);
    }

    /// Makes the caret's sub-document the master's own, editable content.
    String unlink() {
        return unlink(current());
    }

    /// Makes a sub-document the master's own, editable content.
    String unlink(SubDocuments.Link l) {
        if (l == null) {
            return NOT_IN;
        }
        view.getModel().setDocument(SubDocuments.unlink(doc(), l));
        return null;
    }

    /// The chapters, as `file: heading` labels, in order: the navigator's list.
    List<String> chapterLabels(List<TextPosition> targets) {
        List<String> out = new ArrayList<String>();
        Document d = doc();
        for (SubDocuments.Link l : SubDocuments.list(d)) {
            List<Paragraph> heads = SubDocuments.chapters(d, l);
            if (heads.isEmpty() && l.start + 1 < l.end) {
                out.add(l.fileName());
                targets.add(new TextPosition(d.blocks.get(l.start + 1).id(), 0));
            }
            for (Paragraph p : heads) {
                out.add(l.fileName() + ": " + p.text.plainText());
                targets.add(new TextPosition(p.id, 0));
            }
        }
        return out;
    }

    private void chapters(com.codename1.ui.Component anchor) {
        final List<TextPosition> targets = new ArrayList<TextPosition>();
        List<String> labels = chapterLabels(targets);
        Runnable[] acts = new Runnable[labels.size()];
        for (int i = 0; i < acts.length; i++) {
            final TextPosition t = targets.get(i);
            acts[i] = () -> view.setCaret(t);
        }
        Ask.choose(anchor, "Chapters", labels.toArray(new String[0]), -1, acts);
    }

    /// A link resolved against the open document; absolute paths and URLs as they are.
    /// OpenDocument resolves a link against the package, which counts as a folder of its own,
    /// so "../ch1.odt" in book.odm is the file beside it and "../../ch1.odt" the one a folder
    /// up; any other format resolves against the folder the document is in.
    String resolve(String source) {
        String s = source;
        if (s.indexOf(':') > 0 || s.startsWith("/") || s.startsWith("\\")) {
            return s;
        }
        s = s.replace('\\', '/');
        Object base = view.getClientProperty(PATH);
        String dir;
        if (base instanceof String && ((String) base).lastIndexOf('/') >= 0) {
            String b = (String) base;
            Document.Format f = Document.Format.forFileName(b);
            dir = f == Document.Format.ODT ? b + "/" : b.substring(0, b.lastIndexOf('/') + 1);
        } else {
            dir = FileSystemStorage.getInstance().getAppHomePath();
            if (!dir.endsWith("/")) {
                dir += "/";
            }
        }
        return normalize(dir + s);
    }

    /// `path` with its "." and ".." segments folded: "a/b/../c" is "a/c". A ".." past the
    /// root is dropped, and the scheme ("file://") and leading separators are kept.
    static String normalize(String path) {
        int scheme = path.indexOf("://");
        int start = scheme >= 0 ? scheme + 3 : 0;
        while (start < path.length() && path.charAt(start) == '/') {
            start++;
        }
        List<String> segs = new ArrayList<String>();
        int i = start;
        while (i <= path.length()) {
            int slash = path.indexOf('/', i);
            int end = slash < 0 ? path.length() : slash;
            String seg = path.substring(i, end);
            if ("..".equals(seg)) {
                if (!segs.isEmpty()) {
                    segs.remove(segs.size() - 1);
                }
            } else if (seg.length() > 0 && !".".equals(seg)) {
                segs.add(seg);
            }
            if (slash < 0) {
                break;
            }
            i = slash + 1;
        }
        StringBuilder out = new StringBuilder(path.substring(0, start));
        for (int k = 0; k < segs.size(); k++) {
            if (k > 0) {
                out.append('/');
            }
            out.append(segs.get(k));
        }
        return out.toString();
    }

    private Document load(String source) throws IOException {
        String path = resolve(source);
        Document.Format f = Document.Format.forFileName(path);
        if (f == null) {
            throw new IOException("Unknown format: " + source);
        }
        if (!FileSystemStorage.getInstance().exists(path)) {
            throw new IOException("Missing: " + source);
        }
        InputStream in = FileSystemStorage.getInstance().openInputStream(path);
        try {
            return Document.read(in, f);
        } finally {
            in.close();
        }
    }
}
