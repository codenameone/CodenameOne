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
package com.codename1.messaging.support;

import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.plaf.UIManager;
import com.codename1.util.StringUtil;

/// The words and the look of the support screens, in one place.
///
/// Every user-visible string goes through the theme's localization bundle
/// under a `support.` key, with the English text as its default, so an app
/// translates the chat and the inbox the way it translates its own forms.
/// Every surface has a UIID of its own (`SupportHeader`, `SupportInboxRow` and
/// so on). When the installed theme defines that UIID the component takes it
/// and nothing in code overrides it; otherwise the component keeps a generic
/// UIID and gets the built-in look, with darker colours while the device is
/// in dark mode.
final class SupportUi {
    private SupportUi() {
    }

    /// The bundle's text for `key`, or `def`.
    static String t(String key, String def) {
        return UIManager.getInstance().localize(key, def);
    }

    /// The bundle's template for `key` (or `def`) with `{0}`, `{1}`... filled in.
    static String f(String key, String def, Object... args) {
        return fill(t(key, def), args);
    }

    /// Replaces `{0}`, `{1}`... in `template`.
    static String fill(String template, Object... args) {
        String out = template == null ? "" : template;
        for (int i = 0; i < args.length; i++) {
            out = StringUtil.replaceAll(out, "{" + i + "}", String.valueOf(args[i]));
        }
        return out;
    }

    /// Whether the device is in dark mode; unknown counts as light.
    static boolean dark() {
        return Boolean.TRUE.equals(Display.getInstance().isDarkMode());
    }

    /// `light`, or `dark` while the device is in dark mode.
    static int c(int light, int dark) {
        return dark() ? dark : light;
    }

    /// Whether the installed theme styles `uiid`.
    static boolean themed(String uiid) {
        return UIManager.getInstance().isThemeStyleDefined(uiid);
    }

    /// Gives `c` the dedicated `uiid` when the theme defines it, and answers
    /// false: the theme owns the look. Otherwise gives it `base` and answers
    /// true, so the caller applies the built-in look.
    static boolean use(Component c, String uiid, String base) {
        if (themed(uiid)) {
            c.setUIID(uiid);
            return false;
        }
        c.setUIID(base);
        return true;
    }

    // the built-in palette, light and dark

    static int surface() {
        return c(0xffffff, 0x111827);
    }

    static int ink() {
        return c(0x111827, 0xf3f4f6);
    }

    static int muted() {
        return c(0x6b7280, 0x9ca3af);
    }

    static int line() {
        return c(0xe5e7eb, 0x374151);
    }

    static int soft() {
        return c(0xf3f4f6, 0x1f2937);
    }

    static int brand() {
        return c(0x2563eb, 0x3b82f6);
    }

    static int ai() {
        return c(0x7c3aed, 0xa78bfa);
    }

    static int aiBg() {
        return c(0xf1ecfe, 0x2e1065);
    }

    static int aiLine() {
        return c(0xc4b5fd, 0x5b21b6);
    }

    static int noteBg() {
        return c(0xfef9c3, 0x422006);
    }

    static int noteLine() {
        return c(0xfacc15, 0xca8a04);
    }

    static int noteInk() {
        return c(0x713f12, 0xfef08a);
    }

    static int indigoBg() {
        return c(0xeef2ff, 0x312e81);
    }

    static int indigoInk() {
        return c(0x3730a3, 0xe0e7ff);
    }

    static int warnBg() {
        return c(0xfffbeb, 0x451a03);
    }

    static int warnInk() {
        return c(0x92400e, 0xfcd34d);
    }

    static int okBg() {
        return c(0xf0fdf4, 0x052e16);
    }

    static int okInk() {
        return c(0x166534, 0x86efac);
    }

    static int selectedBg() {
        return c(0xeff6ff, 0x1e3a8a);
    }

    static int paneBg() {
        return c(0xf9fafb, 0x0b1220);
    }

    static int body() {
        return c(0x374151, 0xd1d5db);
    }
}
