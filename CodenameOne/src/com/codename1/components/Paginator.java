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
package com.codename1.components;

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.EventDispatcher;

/// A row of page numbers with previous and next arrows, for moving through
/// results a page at a time.
///
/// ```java
/// Paginator pages = new Paginator(20);
/// pages.addActionListener(e -> Log.p("Page " + (pages.getPage() + 1)));
/// ```
///
/// Pages are counted from 0 in the API and shown from 1. The first and the
/// last page are always shown, with the pages next to the current one; the
/// gaps become an ellipsis. `setCompact(true)` shows "3 / 20" between the
/// arrows instead, for narrow screens. The numbers use the UIIDs
/// `PaginatorItem` and `PaginatorSelected`, the ellipsis `PaginatorEllipsis`
/// and the arrows `PaginatorArrow`.
public class Paginator extends Container {
    private int pageCount;
    private int page;
    private boolean compact;
    private int siblings = 1;
    private final EventDispatcher listeners = new EventDispatcher();

    /// A paginator of a single page.
    public Paginator() {
        this(1);
    }

    /// A paginator of the given number of pages.
    ///
    /// #### Parameters
    ///
    /// - `pageCount`: how many pages there are
    public Paginator(int pageCount) {
        // Each row centred on its own height, so the ellipsis lines up with the page pills
        // rather than riding at their top edge.
        super(new FlowLayout(CENTER, CENTER, true));
        setUIID(Palette.uiid(this, "Paginator", "Container"));
        this.pageCount = Math.max(1, pageCount);
        rebuild();
    }

    /// The number of pages.
    public int getPageCount() {
        return pageCount;
    }

    /// Sets the number of pages; the current page moves back when it is past
    /// the last one.
    ///
    /// #### Parameters
    ///
    /// - `pageCount`: how many pages there are
    public void setPageCount(int pageCount) {
        this.pageCount = Math.max(1, pageCount);
        if (page >= this.pageCount) {
            page = this.pageCount - 1;
        }
        rebuild();
    }

    /// The current page, counted from 0.
    public int getPage() {
        return page;
    }

    /// Moves to a page without firing the listeners.
    ///
    /// #### Parameters
    ///
    /// - `page`: the page, from 0
    public void setPage(int page) {
        this.page = Math.max(0, Math.min(pageCount - 1, page));
        rebuild();
    }

    /// True when the paginator shows only arrows and "page / pages".
    public boolean isCompact() {
        return compact;
    }

    /// Shows only the arrows and "page / pages" instead of page numbers.
    ///
    /// #### Parameters
    ///
    /// - `compact`: true for the short form
    public void setCompact(boolean compact) {
        this.compact = compact;
        rebuild();
    }

    /// Sets how many pages on each side of the current one are shown as
    /// numbers; 1 by default.
    ///
    /// #### Parameters
    ///
    /// - `count`: the pages on each side
    public void setSiblingCount(int count) {
        siblings = Math.max(0, count);
        rebuild();
    }

    /// Adds a listener told when the user moves to another page.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addActionListener(ActionListener l) {
        listeners.addListener(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeActionListener(ActionListener l) {
        listeners.removeListener(l);
    }

    /// Moves to a page as if the user picked it, firing the listeners when
    /// the page changes.
    ///
    /// #### Parameters
    ///
    /// - `p`: the page, from 0
    public void selectPage(int p) {
        int clamped = Math.max(0, Math.min(pageCount - 1, p));
        if (clamped == page) {
            return;
        }
        page = clamped;
        rebuild();
        revalidateLater();
        listeners.fireActionEvent(new ActionEvent(this));
    }

    /// The pages shown as numbers for a position, in order, with -1 for
    /// each ellipsis.
    ///
    /// #### Parameters
    ///
    /// - `page`: the current page, from 0
    /// - `count`: the number of pages
    /// - `siblings`: the pages shown on each side of the current one
    ///
    /// #### Returns
    ///
    /// the page indexes, -1 marking a gap
    public static int[] pageItems(int page, int count, int siblings) {
        if (count < 1) {
            return new int[0];
        }
        boolean[] show = new boolean[count];
        show[0] = true;
        show[count - 1] = true;
        for (int i = page - siblings; i <= page + siblings; i++) {
            if (i >= 0 && i < count) {
                show[i] = true;
            }
        }
        // A gap of one page shows that page: an ellipsis is no shorter.
        for (int i = 1; i < count - 1; i++) {
            if (!show[i] && show[i - 1] && show[i + 1]) {
                show[i] = true;
            }
        }
        int[] tmp = new int[count * 2];
        int n = 0;
        for (int i = 0; i < count; i++) {
            if (show[i]) {
                tmp[n++] = i;
            } else if (n == 0 || tmp[n - 1] != -1) {
                tmp[n++] = -1;
            }
        }
        int[] out = new int[n];
        System.arraycopy(tmp, 0, out, 0, n);
        return out;
    }

    private void rebuild() {
        removeAll();
        Button prev = arrow(FontImage.MATERIAL_CHEVRON_LEFT, page - 1, "Previous page");
        prev.setEnabled(page > 0);
        add(prev);
        if (compact) {
            add(new Label((page + 1) + " / " + pageCount, Palette.uiid(this, "PaginatorItem", "Label")));
        } else {
            int[] items = pageItems(page, pageCount, siblings);
            for (int p : items) {
                if (p < 0) {
                    add(new Label("...", Palette.uiid(this, "PaginatorEllipsis", "Label")));
                } else {
                    Button b = new Button(String.valueOf(p + 1), p == page ? Palette.uiid(this, "PaginatorSelected", Palette.raised(this)) : Palette.uiid(this, "PaginatorItem", "Button"));
                    b.addActionListener(new GoTo(this, p));
                    add(b);
                }
            }
        }
        Button next = arrow(FontImage.MATERIAL_CHEVRON_RIGHT, page + 1, "Next page");
        next.setEnabled(page < pageCount - 1);
        add(next);
    }

    private Button arrow(char icon, int target, String description) {
        Button b = new Button("", Palette.uiid(this, "PaginatorArrow", "Button"));
        FontImage.setMaterialIcon(b, icon);
        b.setAccessibilityText(description);
        b.addActionListener(new GoTo(this, target));
        return b;
    }

    private static final class GoTo implements ActionListener {
        private final Paginator owner;
        private final int page;

        GoTo(Paginator owner, int page) {
            this.owner = owner;
            this.page = page;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            owner.selectPage(page);
        }
    }
}
