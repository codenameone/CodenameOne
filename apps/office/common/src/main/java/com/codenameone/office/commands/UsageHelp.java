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
package com.codenameone.office.commands;

import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Dialog;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.Image;
import com.codename1.ui.RichTextComponent;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.ui.Appearance;

import java.io.IOException;
import java.io.InputStream;

/// "Help" on a command: opens its page from the guide bundled with the app, offline, in the
/// variant that matches the theme and the form factor the person is using now.
public final class UsageHelp {
    private UsageHelp() {
    }

    /// Whether this device is laid out as a phone.
    ///
    /// #### Returns
    ///
    /// true on a phone, false on a tablet or desktop
    public static boolean isPhone() {
        return !CN.isTablet() && !CN.isDesktop();
    }

    /// The page help opens for a command now.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command id
    ///
    /// #### Returns
    ///
    /// the page's path in the guide
    public static String currentPage(String id) {
        return UsageDocs.pagePath(id, Appearance.isDark(), isPhone());
    }

    /// Shows a section's help page: every group of the section and what each command in it
    /// does, rather than the page of whichever command happens to come first.
    ///
    /// #### Parameters
    ///
    /// - `section`: the section's title
    /// - `groups`: its commands, group by group
    public static void showSection(String section, java.util.List<java.util.List<OfficeCommand>> groups) {
        Dialog d = new Dialog(section, BoxLayout.y());
        d.setName("help-section:" + section);
        d.setScrollableY(true);
        d.add(body(UsageDocs.bundled().sectionPage(section, groups)));
        d.setDisposeWhenPointerOutOfBounds(true);
        d.addCommand(new Command("Close"));
        d.showPacked(BorderLayout.CENTER, false);
    }

    /// Shows a command's help.
    ///
    /// #### Parameters
    ///
    /// - `c`: the command
    /// - `set`: its set, for the shortcut it has now
    public static void show(OfficeCommand c, CommandSet set) {
        Dialog d = new Dialog(c.getLabel(), BoxLayout.y());
        d.setName("help:" + c.getId());
        d.setScrollableY(true);
        d.add(body(UsageDocs.bundled().page(c, set, Appearance.isDark(), isPhone())));
        d.setDisposeWhenPointerOutOfBounds(true);
        d.addCommand(new Command("Close"));
        d.showPacked(BorderLayout.CENTER, false);
    }

    /// The page rendered: headings, lists, emphasis and the scene's capture, which the page
    /// names relative to the guide (`shots/...`) and the app carries under `/usage/`.
    /// The page's own top heading repeats the dialog's title, so it is left out.
    ///
    /// #### Parameters
    ///
    /// - `markdown`: the page
    ///
    /// #### Returns
    ///
    /// the component that shows it
    public static RichTextComponent body(String markdown) {
        String md = markdown;
        if (md.startsWith("# ")) {
            int nl = md.indexOf('\n');
            md = nl < 0 ? "" : md.substring(nl + 1);
        }
        // the widest the page wraps at; unconstrained it measures every paragraph on one line
        final int cap = Math.min(CN.getDisplayWidth() * 3 / 4, CN.convertToPixels(150));
        RichTextComponent rt = new RichTextComponent() {
            @Override
            protected Dimension calcPreferredSize() {
                return getWidth() > 0 ? super.calcPreferredSize() : preferredSizeForWidth(cap);
            }
        };
        rt.setUIID("UsageHelpBody");
        rt.setName("help-body");
        rt.setLinkColor(Appearance.isDark() ? 0xb4b9ff : 0x3a46d8);
        rt.setImageResolver(src -> loadShot(src, cap - rt.getStyle().getHorizontalPadding()));
        rt.setMarkdown(md);
        return rt;
    }

    /// A capture bundled with the app, scaled down to fit the page.
    ///
    /// #### Parameters
    ///
    /// - `src`: the image's path in the page, relative to the guide's root
    /// - `maxWidth`: the widest it may be, in pixels
    ///
    /// #### Returns
    ///
    /// the image, or null when the app does not carry it
    public static Image loadShot(String src, int maxWidth) {
        if (src == null || src.indexOf("..") >= 0) {
            return null;
        }
        InputStream in = UsageHelp.class.getResourceAsStream("/usage/" + src); //NOPMD CloseResource - closed by Util.cleanup in the finally
        if (in == null) {
            return null;
        }
        try {
            EncodedImage img = EncodedImage.create(in);
            // a third of the screen at most, so the text above it is never pushed out of view
            int maxHeight = CN.getDisplayHeight() / 3;
            int w = img.getWidth();
            int h = img.getHeight();
            if (maxWidth > 0 && w > maxWidth) {
                h = h * maxWidth / w;
                w = maxWidth;
            }
            if (maxHeight > 0 && h > maxHeight) {
                w = w * maxHeight / h;
                h = maxHeight;
            }
            return w == img.getWidth() ? img : img.scaled(Math.max(1, w), Math.max(1, h));
        } catch (IOException ex) {
            return null;
        } finally {
            com.codename1.io.Util.cleanup(in);
        }
    }
}
