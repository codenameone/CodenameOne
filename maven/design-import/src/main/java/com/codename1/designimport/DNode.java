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

import com.codename1.art.ArtNode;
import com.codename1.art.Matrix;
import java.util.ArrayList;
import java.util.List;

/// One element of the design as the importer understands it: what it is (its role), where it
/// is in the scope's space, how its children are laid out and how it is styled.
///
/// The tree starts as a mirror of the design's layers and is reshaped by the stages: the
/// structure stage nests siblings inside the shape that contains them and splits rows, the
/// classify stage gives every node a role, the layout stage picks a Codename One layout and
/// the style stage assigns UIIDs. Coordinates are design pixels relative to the scope root.
public final class DNode {
    /// What a node becomes in the generated form.
    public enum Role {
        SCREEN, CONTAINER, CARD, TOOLBAR, TABS, LIST, LIST_ITEM, BUTTON, TEXT_FIELD, LABEL,
        IMAGE, ICON, DIVIDER, SWITCH, CHECKBOX, SPACER
    }

    /// The Codename One layout a container is given.
    public enum Layout {
        NONE, BOX_Y, BOX_X, BORDER, GRID, LAYERED, FLOW
    }

    /// Horizontal placement of a child inside a vertical box.
    public enum Align {
        FILL, LEFT, CENTER, RIGHT
    }

    public String id;
    public String name;
    /// The design layer this node came from; null for a node the structure stage made.
    public ArtNode source;
    /// The layer whose own layout this one has been given; null when none has been asked yet.
    ArtNode flow;
    /// The transform from the source layer's parent to document space.
    public Matrix parentToDoc;
    public double x;
    public double y;
    public double w;
    public double h;
    public final List<DNode> children = new ArrayList<DNode>();

    public Role role = Role.CONTAINER;
    public double confidence;
    /// Why the classifier picked the role, in words the checklist shows.
    public String reason;
    /// True once a person or an LLM fixed the role, so a rerun keeps it.
    public boolean roleLocked;

    public Layout layout = Layout.NONE;
    public boolean layoutLocked;
    public double gap;
    /// True once the user set the distance between the children: nothing measures it again.
    boolean gapLocked;
    /// top, right, bottom, left.
    public double[] padding = new double[4];
    /// Where the frame whose layout this has taken over begins, from the left, and ends, from the
    /// right: the frame's own padding comes after that.
    double insetLeft;
    double insetRight;
    public int columns;
    public Align align = Align.LEFT;
    /// True once the user set the side this is at.
    boolean alignLocked;
    /// Left offset inside the parent's padding, for a LEFT aligned child.
    public double indent;
    /// For a child of a horizontal box: true when it takes the remaining width.
    public boolean grow;
    /// The space before this child along its parent's axis, in design pixels.
    public double before;
    /// For a child of a BorderLayout parent: NORTH, SOUTH, EAST, WEST or CENTER.
    public String slot;
    /// For a horizontal box: children centred vertically.
    public boolean centerCross;
    /// For a BorderLayout: the CENTER child is centred on the whole container, as a title bar
    /// centres its title whatever sits beside it.
    public boolean centerAbsolute;
    /// For a box: the children together sit in the middle of it, along its axis.
    public boolean centerMain;
    /// Whether this scrolls when the window is lower than it: a screen's content, or one of
    /// the panes that share its width.
    public boolean scrolls;
    /// For a grid: the design keeps these columns at any width, a row of equal parts.
    public boolean fixedColumns;
    /// The free height of the parent column is above this child, or below the last child of
    /// this one: what the design pins to the bottom or centres stays there at any height.
    public boolean freeBefore;
    public boolean freeAfter;
    /// The padding above and below its children that a column of a design tool has there. What was
    /// measured may have free height in it.
    double[] ownPadding;

    public String text;
    public Integer background;
    public double backgroundAlpha = 1;
    public Integer gradientTo;
    public Integer foreground;
    public double radius;
    public Integer borderColor;
    public double borderWidth;
    public String fontFamily;
    public double fontSize;
    public boolean bold;
    public boolean italic;
    public boolean underline;
    /// -1 left, 0 center, 1 right.
    public int textAlign = -1;
    public boolean multiline;
    public boolean shadow;
    /// The width of the words themselves, for a text whose box is wider than they are; else 0.
    public double ink;
    /// How many lines the design breaks the text into.
    public int lines = 1;

    /// Rendered as an image rather than built from components.
    public boolean rasterize;
    /// The image asset name when the node is, or contains, an image.
    public String imageName;
    /// A picture that other layers sit on: the container's background image.
    public boolean imageBackground;

    public String uiid;
    /// The Java field the generated form holds this node in, or null for an unnamed node.
    public String fieldName;
    /// The order the design paints it in, across the whole tree: a later node is drawn over an
    /// earlier one. Reading order rearranges children; overlapping ones go back to this.
    public int z;
    /// True for a row that runs past the screen's edge: the design shows its start and the
    /// form scrolls it sideways, as a strip of chips or photos does on a device.
    public boolean scrollX;
    /// True for a dimming layer drawn over the whole screen with a popup on it: the screen
    /// shows a sheet or dialog over another form.
    public boolean overlay;
    /// True for a check box the design names a radio button: one of a set, only one chosen.
    public boolean radio;
    /// True when the node is design chrome (status bar, bezel) left out of the form.
    public boolean excluded;

    DNode() {
    }

    DNode(String id, String name, double x, double y, double w, double h) {
        this.id = id;
        this.name = name;
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    /// True for a node that has children in the generated form.
    public boolean isContainer() {
        return !children.isEmpty() && !rasterize;
    }

    public double right() {
        return x + w;
    }

    public double bottom() {
        return y + h;
    }

    /// True when `o` lies inside this node, allowing `slack` pixels.
    public boolean contains(DNode o, double slack) {
        return o.x >= x - slack && o.y >= y - slack && o.right() <= right() + slack
                && o.bottom() <= bottom() + slack;
    }

    /// Finds a node by id below and including this one.
    public DNode find(String nodeId) {
        if (nodeId == null) {
            return null;
        }
        if (nodeId.equals(id)) {
            return this;
        }
        for (int i = 0; i < children.size(); i++) {
            DNode f = children.get(i).find(nodeId);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    /// Every text below this node, joined with spaces.
    public String allText() {
        StringBuilder sb = new StringBuilder();
        collectText(this, sb);
        return sb.toString().trim();
    }

    private static void collectText(DNode n, StringBuilder sb) {
        if (n.text != null) {
            sb.append(n.text).append(' ');
        }
        for (int i = 0; i < n.children.size(); i++) {
            collectText(n.children.get(i), sb);
        }
    }

    /// The number of nodes below and including this one.
    public int count() {
        int c = 1;
        for (int i = 0; i < children.size(); i++) {
            c += children.get(i).count();
        }
        return c;
    }

    @Override
    public String toString() {
        return role + "(" + name + ")";
    }
}
