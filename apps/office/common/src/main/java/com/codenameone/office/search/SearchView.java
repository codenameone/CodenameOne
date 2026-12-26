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
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;

import java.util.ArrayList;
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
        d.setName("search.results");
        Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        if (hits.isEmpty()) {
            list.add(new SpanLabel("No file on this device matches \"" + query + "\".", "SearchResultText"));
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
            list.add(snippet(h.getSnippet(), h.getHighlights()));
        }
        d.add(BorderLayout.CENTER, list);
        Button close = new Button("Close");
        close.addActionListener(e -> d.dispose());
        d.add(BorderLayout.SOUTH, close);
        d.setDisposeWhenPointerOutOfBounds(true);
        // the size of a page of results, not of the first one: packed, a dialog holding one
        // hit was a sliver in the middle of the screen
        int w = CN.getDisplayWidth();
        int h = CN.getDisplayHeight();
        int side = Math.max(w / 20, (w - CN.convertToPixels(140)) / 2);
        int top = Math.max(h / 10, (h - CN.convertToPixels(120)) / 2);
        d.show(top, top, side, side);
    }

    /// A snippet with its matches highlighted. It was the snippet with every match between
    /// asterisks, which read as markup, in a label of no style of its own.
    ///
    /// #### Parameters
    ///
    /// - `text`: the snippet
    /// - `highlights`: the matched ranges, start and end offset pairs
    ///
    /// #### Returns
    ///
    /// the words of the snippet, wrapping, the matched parts in `SearchResultMatch`
    static Container snippet(String text, int[] highlights) {
        Container c = new Container(new FlowLayout());
        c.setUIID("SearchResultSnippet");
        c.setName("search.snippet");
        for (String[] piece : pieces(text, highlights)) {
            c.add(new Label(piece[0], piece[1]));
        }
        return c;
    }

    // The snippet cut where a match starts or ends and after every space, each piece with the
    // UIID it is drawn in: a line wraps between pieces, and a match inside a word stays in it.
    static List<String[]> pieces(String text, int[] highlights) {
        List<String[]> out = new ArrayList<String[]>();
        int at = 0;
        for (int i = 0; i + 1 < highlights.length; i += 2) {
            int start = Math.max(at, Math.min(highlights[i], text.length()));
            int end = Math.max(start, Math.min(highlights[i + 1], text.length()));
            words(text.substring(at, start), "SearchResultText", out);
            words(text.substring(start, end), "SearchResultMatch", out);
            at = end;
        }
        words(text.substring(at), "SearchResultText", out);
        return out;
    }

    private static void words(String s, String uiid, List<String[]> out) {
        int from = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == ' ') {
                out.add(new String[]{s.substring(from, i + 1), uiid});
                from = i + 1;
            }
        }
        if (from < s.length()) {
            out.add(new String[]{s.substring(from), uiid});
        }
    }
}
