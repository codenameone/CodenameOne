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
import com.codename1.ui.*;
import com.codename1.ui.plaf.DefaultLookAndFeel;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import java.util.HashMap;
import java.util.Hashtable;

/**
 * A pushed theme that collides with Codename One Instant's own.
 *
 * theme.res redefines the UIIDs Instant's screens use and a theme constant
 * only Instant's theme has. The checks here prove the program sees its own
 * values, not Instant's; then it changes everything else a program can leave
 * behind -- extra theme properties, a right-to-left bundle, a new look and
 * feel, the default font. After it is stopped, Instant prints
 * "CN1SS:DEVRUNTIME host look restored ok" if every one of those is back;
 * the program is gone by then, so it cannot check that itself.
 */
public class ThemeCollisionProbe {
    public static void main(String[] a) {
        UIManager m = UIManager.getInstance();
        Style title = m.getComponentStyle("Title");
        check("ownTitleColor", title.getBgColor() == 0xff00ff, Integer.toHexString(title.getBgColor()));
        String accent = m.getThemeConstant("accent-container-color", null);
        check("ownConstant", "probe".equals(accent), accent);

        Hashtable extra = new Hashtable();
        extra.put("Title.bgColor", "123456");
        extra.put("@probeOnlyConstant", "leaked");
        m.addThemeProps(extra);
        HashMap<String, String> bundle = new HashMap<String, String>();
        bundle.put("@rtl", "true");
        bundle.put("Instant", "leaked");
        m.setBundle(bundle);
        m.setLookAndFeel(new DefaultLookAndFeel(m));
        m.getLookAndFeel().setRTL(true);
        Font.setDefaultFont(Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE));
        System.out.println("CN1SS:PROBE ThemeCollision mutated laf, bundle, rtl, font, theme");

        Form f = new Form("Collision");
        f.add(new Label("pushed theme"));
        f.show();
    }

    private static void check(String name, boolean ok, String detail) {
        System.out.println("CN1SS:PROBE ThemeCollision " + name + "=" + (ok ? "PASS" : "FAIL") + " (" + detail + ")");
    }
}
