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

package com.codename1.designimport;

import java.util.ArrayList;
import java.util.List;

/// Writes the app class of a prototype: a `Lifecycle` that shows the first form and opens the
/// others as the links say. The forms know nothing of it, so a developer's change to one of
/// them survives the next import and works on its own.
final class PrototypeEmitter {
    /// What the class says of itself; a file without it is not this tool's to overwrite.
    static final String MARK = "made by Codename One Design Import";

    private PrototypeEmitter() {
    }

    static String app(String pkg, String className, String prototype, String source, PrototypeLinks links,
                      List<PrototypeLinks.Screen> screens) {
        StringBuilder taps = new StringBuilder();
        StringBuilder opens = new StringBuilder();
        StringBuilder create = new StringBuilder();
        for (int i = 0; i < screens.size(); i++) {
            PrototypeLinks.Screen s = screens.get(i);
            List<String> t = new ArrayList<String>();
            List<String> o = new ArrayList<String>();
            for (int j = 0; j < s.links.size(); j++) {
                PrototypeLinks.Link l = s.links.get(j);
                t.add(Text.javaString(l.tap));
                o.add(l.to == null ? "BACK" : String.valueOf(screens.indexOf(l.to)));
            }
            String comment = "        // " + i + ": " + JavaEmitter.comment(s.name).replace('@', ' ') + "\n";
            taps.append(comment).append("        {").append(join(t)).append("},\n");
            opens.append(comment).append("        {").append(join(o)).append("},\n");
            create.append(i == screens.size() - 1 ? "            default:\n" : "            case " + i + ":\n")
                    .append("                return new ").append(s.className).append("();\n");
        }
        return TEMPLATE.replace("@package@", pkg).replace("@class@", className).replace("@name@", prototype)
                .replace("@mark@", MARK).replace("@start@", String.valueOf(screens.indexOf(links.start())))
                .replace("@source@", JavaEmitter.comment(source).replace('@', ' '))
                .replace("@taps@\n", taps).replace("@opens@\n", opens).replace("@create@\n", create);
    }

    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            sb.append(i == 0 ? "" : ", ").append(parts.get(i));
        }
        return sb.toString();
    }

    private static final String TEMPLATE = "package @package@;\n"
            + "\n"
            + "import com.codename1.components.Switch;\n"
            + "import com.codename1.system.Lifecycle;\n"
            + "import com.codename1.ui.Button;\n"
            + "import com.codename1.ui.CN;\n"
            + "import com.codename1.ui.Command;\n"
            + "import com.codename1.ui.Component;\n"
            + "import com.codename1.ui.Container;\n"
            + "import com.codename1.ui.Form;\n"
            + "import com.codename1.ui.TextArea;\n"
            + "import java.util.ArrayList;\n"
            + "import java.util.List;\n"
            + "\n"
            + "/// The playable prototype \"@name@\", @mark@ from @source@.\n"
            + "///\n"
            + "/// Every run of `--prototype @name@` writes this class again, so do not edit it. Behaviour goes in\n"
            + "/// the forms of `@package@.prototype.@name@`, which are written once, and where a tap goes is\n"
            + "/// changed in the links file (`--links`).\n"
            + "public class @class@ extends Lifecycle {\n"
            + "    private static final int BACK = -1;\n"
            + "    private static final int NOWHERE = -2;\n"
            + "    /// The screen the prototype opens with.\n"
            + "    private static final int START = @start@;\n"
            + "    /// The components that open something when tapped, by their name in the form, per screen.\n"
            + "    private static final String[][] TAPS = {\n"
            + "@taps@\n"
            + "    };\n"
            + "    /// The screen each of them opens.\n"
            + "    private static final int[][] OPENS = {\n"
            + "@opens@\n"
            + "    };\n"
            + "\n"
            + "    private final Form[] forms = new Form[TAPS.length];\n"
            + "    /// The screens behind the one showing, the latest last.\n"
            + "    private final List<Integer> behind = new ArrayList<Integer>();\n"
            + "    private int showing = START;\n"
            + "    private int pressedX;\n"
            + "    private int pressedY;\n"
            + "\n"
            + "    @Override\n"
            + "    public void runApp() {\n"
            + "        behind.clear();\n"
            + "        show(START, false);\n"
            + "    }\n"
            + "\n"
            + "    private static Form create(int screen) {\n"
            + "        switch (screen) {\n"
            + "@create@\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /// Each form is made once and kept, so what was typed or chosen on it is still there.\n"
            + "    private void show(int screen, boolean back) {\n"
            + "        Form f = forms[screen];\n"
            + "        if (f == null) {\n"
            + "            f = create(screen);\n"
            + "            forms[screen] = f;\n"
            + "            wire(f, screen);\n"
            + "        }\n"
            + "        showing = screen;\n"
            + "        f.setBackCommand(behind.isEmpty() ? null : Command.create(\"Back\", null, e -> open(screen, BACK)));\n"
            + "        if (back) {\n"
            + "            f.showBack();\n"
            + "        } else {\n"
            + "            f.show();\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    private void open(int from, int to) {\n"
            + "        if (from != showing) {\n"
            + "            // A second tap while the first one's screen slides in.\n"
            + "            return;\n"
            + "        }\n"
            + "        if (to != BACK) {\n"
            + "            behind.add(from);\n"
            + "            show(to, false);\n"
            + "        } else if (!behind.isEmpty()) {\n"
            + "            show(behind.remove(behind.size() - 1).intValue(), true);\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    private static int target(int screen, String component) {\n"
            + "        for (int i = 0; i < TAPS[screen].length; i++) {\n"
            + "            if (TAPS[screen][i].equals(component)) {\n"
            + "                return OPENS[screen][i];\n"
            + "            }\n"
            + "        }\n"
            + "        return NOWHERE;\n"
            + "    }\n"
            + "\n"
            + "    private void wire(Form f, int screen) {\n"
            + "        f.addPointerPressedListener(e -> {\n"
            + "            pressedX = e.getX();\n"
            + "            pressedY = e.getY();\n"
            + "        });\n"
            + "        f.addPointerReleasedListener(e -> {\n"
            + "            int slack = CN.convertToPixels(2f);\n"
            + "            if (Math.abs(e.getX() - pressedX) <= slack && Math.abs(e.getY() - pressedY) <= slack) {\n"
            + "                tapped(f, screen, e.getX(), e.getY());\n"
            + "            }\n"
            + "        });\n"
            + "        // A rotated phone lays the form out again, maybe with buttons it did not have.\n"
            + "        f.addSizeChangedListener(e -> buttons(f.getContentPane(), screen));\n"
            + "        buttons(f.getContentPane(), screen);\n"
            + "    }\n"
            + "\n"
            + "    /// A linked button opens its screen as any button acts: when tapped, or from the keyboard.\n"
            + "    private void buttons(Container in, int screen) {\n"
            + "        for (int i = 0; i < in.getComponentCount(); i++) {\n"
            + "            Component c = in.getComponentAt(i);\n"
            + "            if (c instanceof Container) {\n"
            + "                buttons((Container) c, screen);\n"
            + "            } else if (c instanceof Button && c.getClientProperty(\"prototype\") == null) {\n"
            + "                int to = target(screen, c.getName());\n"
            + "                if (to != NOWHERE) {\n"
            + "                    c.putClientProperty(\"prototype\", Boolean.TRUE);\n"
            + "                    ((Button) c).addActionListener(e -> open(screen, to));\n"
            + "                }\n"
            + "            }\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /// Opens what the label, picture or container under the finger is linked to: the component on\n"
            + "    /// top there, or the nearest one around it that has a link.\n"
            + "    private void tapped(Form f, int screen, int x, int y) {\n"
            + "        for (Component c = at(f.getContentPane(), screen, x, y); c != null; c = c.getParent()) {\n"
            + "            if (c instanceof Button || c instanceof Switch || c instanceof TextArea && ((TextArea) c).isEditable()) {\n"
            + "                // It acts on its own taps.\n"
            + "                return;\n"
            + "            }\n"
            + "            int to = target(screen, c.getName());\n"
            + "            if (to != NOWHERE) {\n"
            + "                open(screen, to);\n"
            + "                return;\n"
            + "            }\n"
            + "        }\n"
            + "    }\n"
            + "\n"
            + "    /// The component drawn on top at a point. A container that paints nothing and\n"
            + "    /// opens nothing does not hide what is behind it.\n"
            + "    private static Component at(Container in, int screen, int x, int y) {\n"
            + "        for (int i = in.getComponentCount() - 1; i >= 0; i--) {\n"
            + "            Component c = in.getComponentAt(i);\n"
            + "            if (!c.isVisible() || !c.contains(x, y)) {\n"
            + "                continue;\n"
            + "            }\n"
            + "            Component top = c instanceof Container ? at((Container) c, screen, x, y) : c;\n"
            + "            if (top != c || !(c instanceof Container) || c.getStyle().getBgTransparency() != 0\n"
            + "                    || c.getStyle().getBgImage() != null || target(screen, c.getName()) != NOWHERE) {\n"
            + "                return top;\n"
            + "            }\n"
            + "        }\n"
            + "        return in;\n"
            + "    }\n"
            + "}\n";
}
