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

import com.codename1.ui.Container;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.Font;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.util.Base64;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.server.OrgPolicy;

import java.util.Hashtable;

/// Applies the organization's branding from its [PolicyDto] to the running
/// theme: the primary color on the bars, the accent on raised buttons, a native
/// font family on the bars, and the logo and name in the shell header.
/// [#revert] puts back exactly what was there before, which signing out does.
public final class Branding {
    /// The styles the primary color paints.
    static final String[] PRIMARY = {"TopBar", "TopBarNarrow", "Toolbar", "TitleArea"};
    /// The styles the accent color paints.
    static final String[] ACCENT = {"RaisedButton"};

    // the theme values the branding replaced, put back on revert; null while unbranded
    private static Hashtable<String, Object> saved;

    private Branding() {
    }

    /// Brands the theme from `policy`, first undoing any earlier branding. A
    /// null policy, or one with no colors and font, leaves the theme as it was.
    public static void apply(PolicyDto policy) {
        revert();
        if (policy == null) {
            return;
        }
        Hashtable<String, Object> props = new Hashtable<String, Object>();
        Hashtable<String, Object> before = new Hashtable<String, Object>();
        brand(PRIMARY, OrgPolicy.color(policy.primaryColor()), props, before);
        brand(ACCENT, OrgPolicy.color(policy.accentColor()), props, before);
        Font font = font(policy.fontFamily());
        if (font != null) {
            for (String uiid : PRIMARY) {
                before.put(uiid + ".font", UIManager.getInstance().getComponentStyle(uiid).getFont());
                props.put(uiid + ".font", font);
            }
        }
        if (props.isEmpty()) {
            return;
        }
        saved = before;
        UIManager.getInstance().addThemeProps(props);
    }

    /// Restores the theme values [#apply] replaced.
    public static void revert() {
        if (saved != null) { // NOPMD NonThreadSafeSingleton - the theme is only touched on the EDT
            Hashtable<String, Object> back = saved;
            saved = null;
            UIManager.getInstance().addThemeProps(back);
        }
    }

    /// Whether branding is applied now.
    public static boolean isApplied() {
        return saved != null;
    }

    private static void brand(String[] uiids, int color, Hashtable<String, Object> props,
            Hashtable<String, Object> before) {
        if (color < 0) {
            return;
        }
        for (String base : uiids) {
            // the dark appearance resolves `$Dark<uiid>` first, so brand both
            for (String uiid : new String[] {base, "$Dark" + base}) {
                Style s = UIManager.getInstance().getComponentStyle(uiid);
                before.put(uiid + ".bgColor", hex(s.getBgColor()));
                before.put(uiid + ".transparency", String.valueOf(s.getBgTransparency() & 0xff));
                props.put(uiid + ".bgColor", hex(color));
                props.put(uiid + ".transparency", "255");
            }
        }
    }

    // only a native font family can be named without shipping a font file
    private static Font font(String family) {
        if (family == null || !family.startsWith("native:") || !Font.isNativeFontSchemeSupported()) {
            return null;
        }
        return Font.createTrueTypeFont(family, family).derive(Font.getDefaultFont().getHeight(),
                Font.STYLE_PLAIN);
    }

    static String hex(int color) {
        String h = Integer.toHexString(color & 0xffffff);
        StringBuilder b = new StringBuilder();
        for (int i = h.length(); i < 6; i++) {
            b.append('0');
        }
        return b.append(h).toString();
    }

    /// The organization's logo and name for the shell header, or null when the
    /// app is not managed or the policy names neither. The logo comes from
    /// `logoData`; a `logoUrl` alone shows the name only, since the header is
    /// built before a download could finish.
    public static Container header() {
        PolicyDto p = OrgPolicy.get();
        if (p == null) {
            return null;
        }
        Container c = new Container(BoxLayout.x(), "OrgBrand");
        String data = p.logoData();
        if (data != null && data.length() > 0) {
            byte[] bytes = Base64.decode(data.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            if (bytes != null && bytes.length > 0) {
                c.add(new Label(EncodedImage.create(bytes), "OrgLogo"));
            }
        }
        String name = OrgPolicy.orgName();
        if (name != null) {
            c.add(new Label(name, "OrgName"));
        }
        return c.getComponentCount() == 0 ? null : c;
    }
}
