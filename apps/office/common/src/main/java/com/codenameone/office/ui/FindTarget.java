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
package com.codenameone.office.ui;

import java.util.List;

/// An editor's side of the shared [FindBar]: where its text is, how a match is shown, and
/// how it is replaced. A match is whatever the editor needs to find it again (a paragraph
/// and offsets, a cell, an element on a slide); the bar only counts and steps through them.
public interface FindTarget {
    /// The label of the editor's own option, as "Formulas" or "Notes", or null for none.
    ///
    /// #### Returns
    ///
    /// the label
    String optionLabel();

    /// Every match in reading order.
    ///
    /// #### Parameters
    ///
    /// - `q`: the query
    /// - `option`: whether the editor's own option is on
    ///
    /// #### Returns
    ///
    /// the matches
    List<Object> matches(FindQuery q, boolean option);

    /// Marks every match, or none for an empty list, as the editor highlights them.
    ///
    /// #### Parameters
    ///
    /// - `all`: the matches
    void highlight(List<Object> all);

    /// Which match the selection is at or before, so a search starts where the user is.
    ///
    /// #### Parameters
    ///
    /// - `all`: the matches
    ///
    /// #### Returns
    ///
    /// the index of the first match at or after the selection, or 0
    int start(List<Object> all);

    /// Selects one match and scrolls it into view.
    ///
    /// #### Parameters
    ///
    /// - `m`: the match
    void select(Object m);

    /// Replaces one match, as one step of undo.
    ///
    /// #### Parameters
    ///
    /// - `m`: the match
    /// - `q`: the query it came from
    /// - `with`: the replacement
    /// - `option`: whether the editor's own option is on
    void replace(Object m, FindQuery q, String with, boolean option);

    /// Replaces every match, as one step of undo.
    ///
    /// #### Parameters
    ///
    /// - `q`: the query
    /// - `with`: the replacement
    /// - `option`: whether the editor's own option is on
    ///
    /// #### Returns
    ///
    /// how many were replaced
    int replaceAll(FindQuery q, String with, boolean option);
}
