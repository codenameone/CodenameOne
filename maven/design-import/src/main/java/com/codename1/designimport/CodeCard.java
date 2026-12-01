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
package com.codename1.designimport;

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.editor.LanguageDef;
import com.codename1.ui.editor.SyntaxHighlightResult;
import com.codename1.ui.editor.SyntaxToken;
import com.codename1.ui.editor.Tokenizer;
import com.codename1.ui.layouts.FlowLayout;

/// What the selected element becomes in source: the Java lines that build it and the CSS
/// rule of its UIID, cut from the very files the import writes. The whole base class and
/// stylesheet are one click further, so nobody has to emit to see what a choice did.
final class CodeCard {
    private CodeCard() {
    }

    /// Fills `card` for node `n` (null for no selection) from the generated code.
    static void fill(Container card, GeneratedCode code, DNode n) {
        card.removeAll();
        card.add(new Label("Code", "WorkbenchCardTitle"));
        if (code == null || code.baseSource == null) {
            card.add(new Label("Run the import to see the code.", "WorkbenchHint"));
            return;
        }
        if (n != null) {
            String java = javaFor(code.baseSource, n);
            String css = cssFor(code.css, n.uiid);
            if (java.length() > 0) {
                card.add(new Label("Java", "WorkbenchFieldLabel"));
                card.add(block(java, "java"));
            }
            if (css.length() > 0) {
                card.add(new Label("CSS", "WorkbenchFieldLabel"));
                card.add(block(css, "css"));
            }
            if (java.length() == 0 && css.length() == 0) {
                card.add(new Label("No code of its own: it is part of its parent.", "WorkbenchHint"));
            }
        }
        Button javaAll = new Button("Form Java", "WorkbenchButton");
        FontImage.setMaterialIcon(javaAll, FontImage.MATERIAL_CODE);
        javaAll.addActionListener(e -> showWhole(code.className + "Base.java", code.baseSource));
        Button cssAll = new Button("Stylesheet", "WorkbenchButton");
        FontImage.setMaterialIcon(cssAll, FontImage.MATERIAL_PALETTE);
        cssAll.addActionListener(e -> showWhole(code.className + ".css", code.css == null ? "" : code.css));
        card.add(FlowLayout.encloseIn(javaAll, cssAll));
    }

    /// The statements of the base class that build the node: those naming its field, and those
    /// naming the local variable a container is built in (found through its `setName`). A
    /// form with several variants builds the same element more than once; each line shows once.
    static String javaFor(String source, DNode n) {
        if (n.fieldName == null || source == null) {
            return "";
        }
        String[] lines = source.split("\n");
        java.util.List<String> ids = new java.util.ArrayList<String>();
        ids.add(n.fieldName);
        String named = ".setName(\"" + n.fieldName + "\")";
        for (int i = 0; i < lines.length; i++) {
            int at = lines[i].indexOf(named);
            if (at > 0) {
                String v = lines[i].substring(0, at).trim();
                if (v.length() > 0 && !ids.contains(v)) {
                    ids.add(v);
                }
            }
        }
        java.util.Set<String> seen = new java.util.LinkedHashSet<String>();
        for (int i = 0; i < lines.length; i++) {
            for (int k = 0; k < ids.size(); k++) {
                if (hasIdentifier(lines[i], ids.get(k))) {
                    seen.add(lines[i].trim());
                    break;
                }
            }
        }
        StringBuilder out = new StringBuilder();
        for (String l : seen) {
            out.append(l).append('\n');
        }
        return out.toString().trim();
    }

    /// Every rule of the stylesheet whose selector is the UIID, with its states.
    static String cssFor(String css, String uiid) {
        if (css == null || uiid == null || uiid.length() == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < css.length()) {
            int open = css.indexOf('{', i);
            if (open < 0) {
                break;
            }
            int close = css.indexOf('}', open);
            if (close < 0) {
                break;
            }
            String selector = css.substring(i, open).trim();
            int comment = selector.lastIndexOf("*/");
            if (comment >= 0) {
                selector = selector.substring(comment + 2).trim();
            }
            if (selectorNames(selector, uiid)) {
                out.append(selector).append(" {\n");
                String[] decls = css.substring(open + 1, close).split(";");
                for (int k = 0; k < decls.length; k++) {
                    String d = decls[k].trim();
                    if (d.length() > 0) {
                        out.append("    ").append(d).append(";\n");
                    }
                }
                out.append("}\n");
            }
            i = close + 1;
        }
        return out.toString().trim();
    }

    private static boolean selectorNames(String selector, String uiid) {
        String[] parts = selector.split(",");
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim();
            int dot = p.indexOf('.');
            String base = dot < 0 ? p : p.substring(0, dot);
            if (base.equals(uiid)) {
                return true;
            }
        }
        return false;
    }

    static boolean hasIdentifier(String line, String id) {
        int at = line.indexOf(id);
        while (at >= 0) {
            boolean before = at == 0 || !Character.isJavaIdentifierPart(line.charAt(at - 1));
            int end = at + id.length();
            boolean after = end >= line.length() || !Character.isJavaIdentifierPart(line.charAt(end));
            if (before && after) {
                return true;
            }
            at = line.indexOf(id, at + 1);
        }
        return false;
    }

    /// Source as a block of lines, coloured by the code editor's own highlighter: one row of
    /// labels per line, a label per token, monospaced, scrolling sideways for a long line.
    /// Labels measure themselves exactly, which a read-only text area did not.
    static Container block(String text, String language) {
        Container lines = new Container(BoxLayout.y());
        lines.setUIID("Container");
        Tokenizer tokens = new Tokenizer(LanguageDef.forName(language));
        int state = Tokenizer.STATE_NORMAL;
        String[] l = text.split("\n", -1);
        for (int i = 0; i < l.length; i++) {
            String line = l[i].replace("\t", "    ");
            Container row = new Container(BoxLayout.x());
            row.setUIID("Container");
            if (line.length() == 0) {
                row.add(piece(" ", "WorkbenchCodeLine"));
            } else {
                SyntaxHighlightResult r = tokens.tokenize(line, state);
                state = r.endState;
                int at = 0;
                for (int k = 0; k < r.tokens.size(); k++) {
                    SyntaxToken t = r.tokens.get(k);
                    int start = Math.max(at, Math.min(t.start, line.length()));
                    int end = Math.min(line.length(), t.start + t.length);
                    if (start > at) {
                        row.add(piece(line.substring(at, start), "WorkbenchCodeLine"));
                    }
                    if (end > start) {
                        row.add(piece(line.substring(start, end), kindUiid(t.kind)));
                        at = end;
                    }
                }
                if (at < line.length()) {
                    row.add(piece(line.substring(at), "WorkbenchCodeLine"));
                }
            }
            lines.add(row);
        }
        Container box = new Container(new BorderLayout(), "WorkbenchCode");
        box.setScrollableX(true);
        box.add(BorderLayout.CENTER, lines);
        return box;
    }

    private static Label piece(String text, String uiid) {
        Label lb = new Label(text, uiid);
        lb.setEndsWith3Points(false);
        return lb;
    }

    private static String kindUiid(int kind) {
        switch (kind) {
            case SyntaxToken.KEYWORD:
                return "WorkbenchCodeKeyword";
            case SyntaxToken.STRING:
                return "WorkbenchCodeString";
            case SyntaxToken.COMMENT:
                return "WorkbenchCodeComment";
            case SyntaxToken.NUMBER:
                return "WorkbenchCodeNumber";
            case SyntaxToken.TYPE:
                return "WorkbenchCodeType";
            case SyntaxToken.PROPERTY:
                return "WorkbenchCodeProperty";
            default:
                return "WorkbenchCodeLine";
        }
    }

    /// The whole file in a dialog, scrolling, selectable.
    static void showWhole(String title, String text) {
        Dialog d = new Dialog(title, new BorderLayout());
        d.setDialogUIID("WorkbenchDialog");
        d.getTitleComponent().setUIID("WorkbenchCardTitle");
        Container scroll = new Container(BoxLayout.y());
        scroll.setScrollableY(true);
        scroll.add(block(text, title.endsWith(".css") ? "css" : "java"));
        Button close = new Button("Close", "WorkbenchPrimary");
        close.addActionListener(e -> d.dispose());
        d.add(BorderLayout.CENTER, scroll);
        d.add(BorderLayout.SOUTH, FlowLayout.encloseRight(close));
        d.setDisposeWhenPointerOutOfBounds(true);
        d.show(dialogMargin(), dialogMargin(), dialogMargin(), dialogMargin());
    }

    private static int dialogMargin() {
        return com.codename1.ui.CN.convertToPixels(12f);
    }
}
