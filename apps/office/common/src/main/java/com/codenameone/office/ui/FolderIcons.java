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

import com.codename1.ui.Display;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import java.util.HashMap;
import java.util.Map;

/// The icons a Mac menu shows for files and folders: Finder's own on a Mac, where the port
/// fetches them from NSWorkspace, and elsewhere a drawing of the macOS blue folder and a
/// plain document, at the 16 point size of a menu item's icon.
public final class FolderIcons {
    private static final Map<String, Image> CACHE = new HashMap<String, Image>();
    private static final int BACK = 0x5aa7ea;
    private static final int FRONT = 0x7cc0f6;
    private static final int EDGE = 0x3f8fd6;

    private FolderIcons() {
    }

    /// The size of a menu item's icon in pixels: 16 points.
    ///
    /// #### Returns
    ///
    /// the width and height
    public static int menuIconSize() {
        return Math.max(12, Display.getInstance().convertToPixels(16 * 25.4f / 72f));
    }

    /// The icon for a file or folder at a menu item's size.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file or folder, or null for the drawn icon
    /// - `folder`: true for a folder, which is what the drawn icon shows when the platform
    ///   has none
    ///
    /// #### Returns
    ///
    /// the icon
    public static Image icon(String path, boolean folder) {
        int size = menuIconSize();
        String key = (folder ? "d:" : "f:") + size + ":" + (path == null ? "" : path);
        Image cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Image img = path == null ? null : Display.getInstance().getFileIcon(path, size);
        if (img == null) {
            img = folder ? drawnFolder(size) : drawnDocument(size);
        }
        CACHE.put(key, img);
        return img;
    }

    /// The macOS folder, drawn: a darker back with its tab at the left, a lighter front
    /// panel over it, as Finder's blue folder looks at menu size.
    ///
    /// #### Parameters
    ///
    /// - `size`: the width and height
    ///
    /// #### Returns
    ///
    /// the icon
    public static Image drawnFolder(int size) {
        Image img = Image.createImage(size, size, 0);
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        int top = Math.round(size * 0.16f);
        int bottom = Math.round(size * 0.86f);
        int r = Math.max(2, size / 7);
        // the back, and its tab
        g.setColor(BACK);
        g.fillRoundRect(0, top, Math.round(size * 0.46f), Math.round(size * 0.2f), r, r);
        g.fillRoundRect(0, top + Math.round(size * 0.1f), size, bottom - top - Math.round(size * 0.1f), r, r);
        // the front panel, lighter, with a thin darker top edge
        int front = top + Math.round(size * 0.24f);
        g.setColor(EDGE);
        g.fillRoundRect(0, front - 1, size, bottom - front + 1, r, r);
        g.setColor(FRONT);
        g.fillRoundRect(0, front, size, bottom - front, r, r);
        return img;
    }

    /// A plain document, drawn: a white page with its corner folded down.
    ///
    /// #### Parameters
    ///
    /// - `size`: the width and height
    ///
    /// #### Returns
    ///
    /// the icon
    public static Image drawnDocument(int size) {
        Image img = Image.createImage(size, size, 0);
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        int left = Math.round(size * 0.18f);
        int right = Math.round(size * 0.82f);
        int fold = Math.round(size * 0.24f);
        int[] xs = {left, right - fold, right, right, left};
        int[] ys = {0, 0, fold, size - 1, size - 1};
        g.setColor(0xb9bec6);
        g.fillPolygon(xs, ys, 5);
        int[] xi = {left + 1, right - fold, right - 1, right - 1, left + 1};
        int[] yi = {1, 1, fold, size - 2, size - 2};
        g.setColor(0xffffff);
        g.fillPolygon(xi, yi, 5);
        int[] fx = {right - fold, right - fold, right};
        int[] fy = {0, fold, fold};
        g.setColor(0xdfe3e8);
        g.fillPolygon(fx, fy, 3);
        return img;
    }
}
