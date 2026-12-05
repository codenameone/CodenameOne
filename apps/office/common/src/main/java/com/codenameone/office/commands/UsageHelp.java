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

import com.codename1.components.SpanLabel;
import com.codename1.ui.CN;
import com.codename1.ui.Command;
import com.codename1.ui.Dialog;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.Label;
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
        d.add(new SpanLabel(UsageDocs.bundled().sectionPage(section, groups)));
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
        boolean dark = Appearance.isDark();
        boolean phone = isPhone();
        UsageDocs docs = UsageDocs.bundled();
        Dialog d = new Dialog(c.getLabel(), BoxLayout.y());
        d.setName("help:" + c.getId());
        d.add(new SpanLabel(docs.page(c, set, dark, phone)));
        UsageDocs.Entry e = docs.get(c.getId());
        if (e != null && e.getScene() != null) {
            InputStream in = UsageHelp.class.getResourceAsStream("/usage/" //NOPMD CloseResource - closed by Util.cleanup in the finally
                    + UsageDocs.shotPath(e.getScene(), dark, phone));
            if (in != null) {
                try {
                    EncodedImage img = EncodedImage.create(in);
                    int w = CN.getDisplayWidth() * 3 / 4;
                    d.add(new Label(img.scaledWidth(Math.min(w, img.getWidth()))));
                } catch (IOException ex) {
                    // the page reads without its picture
                } finally {
                    com.codename1.io.Util.cleanup(in);
                }
            }
        }
        d.setDisposeWhenPointerOutOfBounds(true);
        d.addCommand(new Command("Close"));
        d.showPacked(BorderLayout.CENTER, false);
    }
}
