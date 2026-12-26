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
package com.codename1.wordprocessing;

/// An equation inside a paragraph's text: a math tree kept as its canonical linear text
/// (`MathLinear`), drawn either built up ("professional") or as that linear text, and either
/// inline with the text or as a display equation with full size limits.
///
/// DOCX stores it as OMML (`m:oMath`, inside `m:oMathPara` when it is a display equation),
/// OpenDocument as MathML in a `draw:object` carrying the linear text as an annotation.
public final class Equation implements Inline {
    /// The canonical linear text.
    public final String linear;

    /// True for a display equation, false for one inline with the text.
    public final boolean display;

    /// True when it is drawn built up, false when its linear text is shown.
    public final boolean professional;

    private final MathNode tree;

    /// The `m:oMath` or `m:oMathPara` markup this equation was read from, written back as it was
    /// (run fonts and all) while the equation stays unedited; an edit makes a new equation,
    /// which has none. Null when it was not read from a Word document.
    String ommlXml;

    /// The LaTeX this equation was read from, delimiters included, written back as it was while
    /// the equation stays unedited. Null when it was not read from LaTeX.
    String texSource;

    /// Creates an equation from linear text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the linear text, UnicodeMath or the common LaTeX spellings
    ///
    /// - `display`: true for a display equation
    ///
    /// - `professional`: true to draw it built up
    public Equation(String text, boolean display, boolean professional) {
        this(MathLinear.parse(text), display, professional);
    }

    /// Creates an equation from a math tree.
    ///
    /// #### Parameters
    ///
    /// - `tree`: the tree
    ///
    /// - `display`: true for a display equation
    ///
    /// - `professional`: true to draw it built up
    public Equation(MathNode tree, boolean display, boolean professional) {
        this.linear = MathLinear.format(tree);
        this.tree = MathLinear.parse(linear);
        this.display = display;
        this.professional = professional;
    }

    /// The math tree.
    ///
    /// #### Returns
    ///
    /// the tree
    public MathNode tree() {
        return tree;
    }

    /// A copy with other linear text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the linear text
    ///
    /// #### Returns
    ///
    /// the copy
    public Equation withLinear(String text) {
        return new Equation(text, display, professional);
    }

    /// A copy that is a display or an inline equation.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for a display equation
    ///
    /// #### Returns
    ///
    /// the copy
    public Equation withDisplay(boolean value) {
        return new Equation(tree, value, professional);
    }

    /// A copy drawn built up or as linear text.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to draw it built up
    ///
    /// #### Returns
    ///
    /// the copy
    public Equation withProfessional(boolean value) {
        return new Equation(tree, display, value);
    }

    @Override
    public String displayText() {
        return linear;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Equation)) {
            return false;
        }
        Equation e = (Equation) o;
        return linear.equals(e.linear) && display == e.display && professional == e.professional;
    }

    @Override
    public int hashCode() {
        return linear.hashCode() * 31 + (display ? 1 : 0) + (professional ? 2 : 0);
    }

    @Override
    public String toString() {
        return "Equation[" + linear + "]";
    }
}
