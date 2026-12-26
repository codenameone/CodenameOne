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

/// One node of an equation's math tree, as `Equation` parses it from its linear text and the
/// DOCX and ODT readers build it: a row, a plain run, a fraction, a root, a script, an n-ary
/// operator with limits, a delimited group, a matrix or an accent.
///
/// The children of each kind are fixed: `FRAC` holds the numerator and the denominator,
/// `ROOT` the radicand and the degree (an empty row when there is none), `SUP` and `SUB` the
/// base and the script, `SUBSUP` the base, the subscript and the superscript, `NARY` the lower
/// limit, the upper limit and the body (its operator is `text`), `DELIM` the content (its two
/// characters are `text`), `MATRIX` the cells row by row (the column count is `text`) and
/// `ACCENT` the base (the combining accent is `text`). Nodes are immutable.
public final class MathNode {
    /// A sequence of nodes laid out side by side.
    public static final int ROW = 0;
    /// Math text: variables in italic, digits and operators upright.
    public static final int RUN = 1;
    /// A fraction.
    public static final int FRAC = 2;
    /// A square root or an n-th root.
    public static final int ROOT = 3;
    /// A superscript.
    public static final int SUP = 4;
    /// A subscript.
    public static final int SUB = 5;
    /// A subscript and a superscript together.
    public static final int SUBSUP = 6;
    /// A sum, product or integral with limits.
    public static final int NARY = 7;
    /// A group between delimiters.
    public static final int DELIM = 8;
    /// A matrix.
    public static final int MATRIX = 9;
    /// An accent over its base.
    public static final int ACCENT = 10;
    /// Normal text inside an equation, upright and not parsed.
    public static final int TEXT = 11;

    private static final MathNode[] NONE = new MathNode[0];

    /// The kind, one of the constants above.
    public final int kind;

    /// The run's text, the operator, the delimiters, the accent or the column count.
    public final String text;

    private final MathNode[] children;

    /// Creates a node.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind
    ///
    /// - `text`: the kind's text, or null
    ///
    /// - `children`: the children, copied
    public MathNode(int kind, String text, MathNode[] children) {
        this.kind = kind;
        this.text = text == null ? "" : text;
        if (children == null || children.length == 0) {
            this.children = NONE;
        } else {
            this.children = new MathNode[children.length];
            System.arraycopy(children, 0, this.children, 0, children.length);
        }
    }

    /// A run of math text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// #### Returns
    ///
    /// the node
    public static MathNode run(String text) {
        return new MathNode(RUN, text, null);
    }

    /// A row of nodes.
    ///
    /// #### Parameters
    ///
    /// - `children`: the nodes
    ///
    /// #### Returns
    ///
    /// the node
    public static MathNode row(MathNode[] children) {
        return new MathNode(ROW, null, children);
    }

    /// The number of children.
    ///
    /// #### Returns
    ///
    /// the count
    public int childCount() {
        return children.length;
    }

    /// A child.
    ///
    /// #### Parameters
    ///
    /// - `index`: its index
    ///
    /// #### Returns
    ///
    /// the child, or an empty row when there is no such child
    public MathNode child(int index) {
        if (index < 0 || index >= children.length) {
            return new MathNode(ROW, null, null);
        }
        return children[index];
    }

    /// True for an empty row or an empty run.
    ///
    /// #### Returns
    ///
    /// true when nothing is in it
    public boolean isEmpty() {
        return kind == ROW && children.length == 0 || (kind == RUN || kind == TEXT) && text.length() == 0;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof MathNode)) {
            return false;
        }
        MathNode n = (MathNode) o;
        if (n.kind != kind || !n.text.equals(text) || n.children.length != children.length) {
            return false;
        }
        for (int i = 0; i < children.length; i++) {
            if (!children[i].equals(n.children[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int h = kind * 31 + text.hashCode();
        for (MathNode c : children) {
            h = h * 31 + c.hashCode();
        }
        return h;
    }

    @Override
    public String toString() {
        return MathLinear.format(this);
    }
}
