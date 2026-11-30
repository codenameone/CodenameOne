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

import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Equation;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.MathLinear;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The equation commands: insert an equation from its linear text, edit it, add structures
/// and symbols from galleries, switch it between built up and linear, inline and display, and
/// justify a display equation.
final class DocEquations {
    private static final String TAB = "Insert";
    private static final String GROUP = "Equation";
    private static final String NO_EQUATION = "Put the cursor next to an equation, or insert one";

    /// Gallery labels and the linear text each structure inserts.
    private static final String[] STRUCTURES = {
        "Fraction", "(a)/(b)",
        "Superscript", "x^2",
        "Subscript", "x_i",
        "Sub and superscript", "x_i^2",
        "Square root", "sqrt(x)",
        "Nth root", "\\sqrt[n]{x}",
        "Summation", "\\sum_(i=1)^n i",
        "Integral", "\\int_a^b f(x) dx",
        "Product", "\\prod_(k=1)^n k",
        "Brackets", "(x)",
        "Matrix", "\\matrix(a&b@c&d)",
        "Accent", "\\hat x"
    };

    private final DocumentView view;
    private boolean latex;

    DocEquations(DocumentView view) {
        this.view = view;
    }

    private DocumentModel model() {
        return view.getModel();
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("insert.equation", TAB, GROUP, "Equation", FontImage.MATERIAL_FUNCTIONS, a -> {
            String v = Ask.value("Insert equation", hint(), "");
            if (v != null) {
                report(insert(v));
            }
        }).arg("the equation in linear format, such as (a+b)/c", v -> insert(v)));
        set.add(new OfficeCommand("equation.structure", TAB, GROUP, "Edit equation", FontImage.MATERIAL_EDIT, a -> {
            Equation e = current();
            if (e == null) {
                Ask.tell("Edit equation", NO_EQUATION);
                return;
            }
            String v = Ask.value("Edit equation", hint(), e.linear);
            if (v != null) {
                report(edit(v));
            }
        }).arg("the new linear text of the equation at the cursor", v -> edit(v)));
        set.add(new OfficeCommand("equation.inputFormat", TAB, GROUP, "LaTeX input", FontImage.MATERIAL_CODE,
                a -> latex = !latex).on(() -> latex)
                .arg("unicode or latex", v -> {
                    latex = v.trim().startsWith("l") || v.trim().startsWith("L");
                    return null;
                }));
        set.add(new OfficeCommand("equation.convert", TAB, GROUP, "Professional", FontImage.MATERIAL_AUTO_FIX_HIGH,
                a -> report(convert(null))).on(() -> {
                    Equation e = current();
                    return e != null && e.professional;
                }).arg("linear or professional", v -> convert(v.trim())));
        set.add(new OfficeCommand("equation.display", TAB, GROUP, "Display", FontImage.MATERIAL_FIT_SCREEN,
                a -> report(display(null))).on(() -> {
                    Equation e = current();
                    return e != null && e.display;
                }).arg("inline or display", v -> display(v.trim())));
        set.add(new OfficeCommand("equation.justify", TAB, GROUP, "Justification",
                FontImage.MATERIAL_FORMAT_ALIGN_CENTER, a -> {
                    final String[] labels = {"Left", "Center", "Right"};
                    Runnable[] acts = new Runnable[labels.length];
                    for (int i = 0; i < labels.length; i++) {
                        final String l = labels[i];
                        acts[i] = () -> report(justify(l));
                    }
                    Ask.choose(a, "Justification", labels, -1, acts);
                }).arg("left, center or right", v -> justify(v.trim())));
        set.add(new OfficeCommand("equation.normalText", TAB, GROUP, "Normal text", FontImage.MATERIAL_TEXT_FIELDS,
                a -> {
                    String v = Ask.value("Normal text", "text shown upright inside the equation", "");
                    if (v != null) {
                        report(normalText(v));
                    }
                }).arg("text shown upright inside the equation", v -> normalText(v)));
        set.add(new OfficeCommand("equation.insertStructure", TAB, GROUP, "Structures", FontImage.MATERIAL_CALCULATE,
                a -> {
                    String[] labels = new String[STRUCTURES.length / 2];
                    Runnable[] acts = new Runnable[labels.length];
                    for (int i = 0; i < labels.length; i++) {
                        labels[i] = STRUCTURES[i * 2];
                        final String linear = STRUCTURES[i * 2 + 1];
                        acts[i] = () -> report(add(linear));
                    }
                    Ask.choose(a, "Structures", labels, -1, acts);
                }).arg("a structure: fraction, superscript, square root, summation, integral, matrix...", v -> {
                    String linear = structure(v.trim());
                    return linear == null ? "Unknown structure " + v.trim() : add(linear);
                }));
        set.add(new OfficeCommand("equation.insertSymbol", TAB, GROUP, "Symbols", FontImage.MATERIAL_EMOJI_SYMBOLS,
                a -> {
                    final String[] names = MathLinear.symbolNames();
                    String[] labels = new String[names.length];
                    Runnable[] acts = new Runnable[names.length];
                    for (int i = 0; i < names.length; i++) {
                        final String sym = MathLinear.symbol(names[i]);
                        labels[i] = sym + "  " + names[i];
                        acts[i] = () -> report(add(sym));
                    }
                    Ask.choose(a, "Symbols", labels, -1, acts);
                }).arg("a symbol name such as alpha, infty or sum", v -> {
                    String name = v.trim();
                    if (name.startsWith("\\")) {
                        name = name.substring(1);
                    }
                    String sym = MathLinear.symbol(name);
                    return sym == null ? "Unknown symbol " + v.trim() : add(sym);
                }));
    }

    private String hint() {
        return latex ? "LaTeX, such as \\frac{a}{b} or x^{2}" : "linear format, such as (a+b)/c or x^2";
    }

    private static void report(String error) {
        if (error != null) {
            Ask.tell("Equation", error);
        }
    }

    private static String structure(String name) {
        for (int i = 0; i < STRUCTURES.length; i += 2) {
            if (STRUCTURES[i].equalsIgnoreCase(name) || STRUCTURES[i].regionMatches(true, 0, name, 0, name.length())
                    && name.length() > 2) {
                return STRUCTURES[i + 1];
            }
        }
        return null;
    }

    /// The offset of the equation touching the caret, or -1.
    private int currentOffset() {
        TextPosition c = view.getCaret();
        if (c == null) {
            return -1;
        }
        Paragraph p = model().findParagraph(c.paragraphId);
        if (p == null) {
            return -1;
        }
        for (int off = c.offset - 1; off <= c.offset; off++) {
            if (off >= 0 && off < p.text.length() && p.text.objectAt(off) instanceof Equation) {
                return off;
            }
        }
        return -1;
    }

    private Equation current() {
        int off = currentOffset();
        if (off < 0) {
            return null;
        }
        Inline o = model().findParagraph(view.getCaret().paragraphId).text.objectAt(off);
        return o instanceof Equation ? (Equation) o : null;
    }

    private String replace(Equation e) {
        int off = currentOffset();
        if (off < 0) {
            return NO_EQUATION;
        }
        Paragraph p = model().findParagraph(view.getCaret().paragraphId);
        model().replaceParagraph(p.withText(p.text.withObject(off, e)));
        return null;
    }

    private String insert(String linear) {
        if (linear.trim().length() == 0) {
            return "Type the equation";
        }
        TextPosition c = view.getCaret();
        if (c == null) {
            return "Put the cursor where the equation goes";
        }
        view.setCaret(model().insertObject(c, new Equation(linear.trim(), false, true)));
        return null;
    }

    private String edit(String linear) {
        Equation e = current();
        if (e == null) {
            return NO_EQUATION;
        }
        return replace(e.withLinear(linear));
    }

    /// Appends linear text to the equation at the caret, or inserts a new equation.
    private String add(String linear) {
        Equation e = current();
        if (e == null) {
            return insert(linear);
        }
        return replace(e.withLinear(e.linear + " " + linear));
    }

    private String normalText(String text) {
        if (text.length() == 0 || text.indexOf('"') >= 0) {
            return "Give text without quotes";
        }
        return add("\"" + text + "\"");
    }

    private String convert(String mode) {
        Equation e = current();
        if (e == null) {
            return NO_EQUATION;
        }
        boolean pro = mode == null || mode.length() == 0 ? !e.professional : mode.startsWith("p") || mode.startsWith("P");
        return replace(e.withProfessional(pro));
    }

    private String display(String mode) {
        Equation e = current();
        if (e == null) {
            return NO_EQUATION;
        }
        boolean disp = mode == null || mode.length() == 0 ? !e.display : mode.startsWith("d") || mode.startsWith("D");
        String err = replace(e.withDisplay(disp));
        if (err == null && disp) {
            Paragraph p = model().findParagraph(view.getCaret().paragraphId);
            if (Paragraph.LEFT.equals(p.align)) {
                model().replaceParagraph(p.withAlign(Paragraph.CENTER));
            }
        }
        return err;
    }

    private String justify(String where) {
        if (current() == null) {
            return NO_EQUATION;
        }
        String align = "left".equalsIgnoreCase(where) ? Paragraph.LEFT : "right".equalsIgnoreCase(where)
                ? Paragraph.RIGHT : "center".equalsIgnoreCase(where) || "centre".equalsIgnoreCase(where)
                ? Paragraph.CENTER : null;
        if (align == null) {
            return "Choose left, center or right";
        }
        Paragraph p = model().findParagraph(view.getCaret().paragraphId);
        model().replaceParagraph(p.withAlign(align));
        return null;
    }
}
