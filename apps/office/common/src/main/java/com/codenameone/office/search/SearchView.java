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
package com.codenameone.office.search;

import com.codename1.components.SpanLabel;
import com.codename1.search.SearchHit;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

import java.util.List;

/// The results of a search over the files on this device: file, location and a snippet with
/// the matches marked; picking one opens the file.
public final class SearchView {
    /// Opens a result.
    public interface Opener {
        /// Opens the file of a hit.
        ///
        /// #### Parameters
        ///
        /// - `hit`: the hit
        void open(SearchHit hit);
    }

    private SearchView() {
    }

    /// Shows the results of a query.
    ///
    /// #### Parameters
    ///
    /// - `query`: the query
    /// - `opener`: opens a picked result
    public static void show(String query, final Opener opener) {
        List<SearchHit> hits = LocalSearch.get().search(query, 25);
        final Dialog d = new Dialog("Search your files", new BorderLayout());
        Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        if (hits.isEmpty()) {
            list.add(new SpanLabel("No file on this device matches \"" + query + "\"."));
        }
        for (final SearchHit h : hits) {
            String where = h.getLocation().length() > 0 ? h.getTitle() + " - " + h.getLocation() : h.getTitle();
            Button b = new Button(where);
            b.setUIID("SearchResultTitle");
            b.addActionListener(e -> {
                d.dispose();
                opener.open(h);
            });
            list.add(b);
            list.add(new SpanLabel(h.getMarkedSnippet("*", "*"), "SearchResultSnippet"));
        }
        d.add(BorderLayout.CENTER, list);
        Button close = new Button("Close");
        close.addActionListener(e -> d.dispose());
        d.add(BorderLayout.SOUTH, close);
        d.setDisposeWhenPointerOutOfBounds(true);
        d.show();
    }
}
