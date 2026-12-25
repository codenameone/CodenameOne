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

/// Receives the form a [FormWalker] describes. One implementation builds live components for
/// the preview, the other writes the Java that builds the same components; both are fed by
/// the same walk, so the preview and the generated source cannot drift apart.
interface Sink {
    /// Creates a component with no children: a label, button, field, image, divider...
    Object leaf(DNode n, DNode parent);

    /// Creates a container with the node's layout.
    Object container(DNode n, int columns);

    /// Adds `child` to `parent` with its constraint and spacing.
    ///
    /// - `constraint`: a BorderLayout constraint, null otherwise
    /// - `margins`: top, right, bottom, left in design pixels
    /// - `wrap`: 0 none, 1 left, 2 centre, 3 right (a narrow child of a vertical box sits in
    ///   a FlowLayout so it keeps its own width), 4 middle, 5 top (a low child of a row keeps
    ///   its own height)
    void add(Object parent, DNode parentNode, Object child, DNode childNode, String constraint, double[] margins,
             int wrap);

    /// Positions a child of a LayeredLayout: insets in design pixels; negative means auto.
    void layered(Object parent, Object child, double[] insets);

    /// Makes a dimming layer dismiss its popup: a tap on the layer, outside the popup, hides it.
    void overlay(Object scrim, DNode n);
}
