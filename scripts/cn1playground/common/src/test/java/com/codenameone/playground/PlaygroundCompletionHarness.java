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
package com.codenameone.playground;

import java.util.List;

/// The editor's member completion: which type it offers members of after a dot.
/// Headless; exits non-zero on the first wrong answer.
public final class PlaygroundCompletionHarness {

    private static int failures;

    public static void main(String[] args) {
        String doc = "Form hi = new Form(\"Button\");\n"
                + "Button b = new Button(\"Link Button\");\n"
                + "b.getAllStyles().setBorder(Border.createEmpty());\n";
        // The report that started this: a chained call's return type.
        expect(doc + "b.getAllStyles().", "com.codename1.ui.plaf.Style");
        expect(doc + "b.getAllStyles().setFg", "com.codename1.ui.plaf.Style");
        expect(doc + "b.", "com.codename1.ui.Button");
        expect(doc + "hi.getContentPane().", "com.codename1.ui.Container");
        expect(doc + "new Button(\"x\").", "com.codename1.ui.Button");
        expect(doc + "\"text\".", "java.lang.String");
        expect(doc + "b.getText().", "java.lang.String");
        expect(doc + "Style.", "com.codename1.ui.plaf.Style");
        expect(doc + "b.getUnselectedStyle().getFont().", "com.codename1.ui.Font");
        // Argument lists with commas, nested calls and literals are skipped whole.
        expect(doc + "hi.getComponentAt(Math.max(1, 2)).", "com.codename1.ui.Component");
        expect(doc + "b.getText().substring(1, \"a,b)\".length()).", "java.lang.String");
        // A member position whose receiver cannot be typed offers nothing at all.
        expect(doc + "unknownThing.", "");
        expect(doc + "b.noSuchMethod().", "");
        expect(doc + "((Button) b).", "");
        expect(doc + "b.getPreferredW().", ""); // int: no members
        // Not a member position.
        expect(doc + "b", null);
        expect(doc + "double d = 1.", null);
        expect(doc + "hi.add(", null);

        // A Python name has the type it was given where it was assigned.
        String python = "from java.com.codename1.ui import Button, TextField\nbutton = Button(\"Run\")\nalias = button\n"
                + "button = TextField()\nalias.";
        String got = PlaygroundCompletionModel.get().receiverType(python, python.length(), true, 0);
        check("an alias keeps its type (got " + got + ")", "com.codename1.ui.Button".equals(got));
        String button = "from java.com.codename1.ui import Button, Form, TextField\nbutton = Button('Run')\n";
        expectPython(button + "def unused():\n    button = TextField()\nbutton.", "com.codename1.ui.Button");
        expectPython(button + "def used():\n    button = TextField()\n    button.", "com.codename1.ui.TextField");
        expectPython(button + "def used():\n    def inner():\n        button.", "com.codename1.ui.Button");
        expectPython(button + "def used(a, button=None):\n    button.", "");
        // A function that sets a global is there to be called, a listener for one: its value counts.
        expectPython(button + "def used():\n    global button\n    button = TextField()\nbutton.", "com.codename1.ui.TextField");
        expectPython(button + "class A:\n    button = TextField()\n    def go(self):\n        button.", "com.codename1.ui.Button");
        expectPython(button + "for button in range(3):\n    button.", "");
        expectPython(button + "alias = button  # note\nalias.", "com.codename1.ui.Button");
        expectPython(button + "alias = Button(\"#1\")  # note\nalias.", "com.codename1.ui.Button");
        expectPython(button + "text = \"\"\"\nbutton = TextField()\n\"\"\"\nbutton.", "com.codename1.ui.Button");
        expectPython(button + "f = Form(\n    'Two lines')\nif f:\n    f.", "com.codename1.ui.Form");
        expectPython(button + "field: TextField = TextField()\nfield.", "com.codename1.ui.TextField");
        expectPython(button + "button = button.", "com.codename1.ui.Button");
        expectPython("count = 1\ncount.", "");
        expectPython("count = 1.", null);
        expectPython("x = x\nx.", "");

        String own = "class Base {\n}\nclass Mine extends Base {\n    static final int GAP_1 = 2;\n    int gap = GAP_1;\n}\nMine m;\n";
        check("the program's own classes and constants are known", PlaygroundHeuristicLint.compute(own).isEmpty());
        check("a class in a text or a comment is not", PlaygroundHeuristicLint.compute(
                "String s = \"class Missing\"; // class Missing\nMissing m;\n").size() == 1);
        check("a class after a text that is not closed is known", PlaygroundHeuristicLint.compute(
                "String s = \"abc;\nclass Mine {\n}\nMine m;\n").isEmpty());
        check("a class nobody has is not", PlaygroundHeuristicLint.compute(own + "Nobody n;\n").size() == 1);

        List<String> members = PlaygroundCompletionModel.get().memberSignatures("com.codename1.ui.plaf.Style");
        check("Style members include setBorder", members.contains("setBorder(Border)"));
        check("Style members include TEXT_DECORATION_UNDERLINE", members.contains("TEXT_DECORATION_UNDERLINE"));

        if (failures > 0) {
            System.out.println("Playground completion: " + failures + " failure(s)");
            System.exit(1);
        }
        System.out.println("Playground completion: all checks passed");
        System.exit(0);
    }

    private static void expectPython(String code, String type) {
        String got = PlaygroundCompletionModel.get().pythonReceiverType(code, code.length());
        check("Python: " + code.replace('\n', '|') + " is " + type + " (got " + got + ")",
                type == null ? got == null : type.equals(got));
    }

    private static void expect(String code, String type) {
        String got = PlaygroundCompletionModel.get().receiverType(code, code.length());
        boolean ok = type == null ? got == null : type.equals(got);
        check("after '" + code.substring(code.lastIndexOf('\n') + 1) + "' -> " + type + " (got " + got + ")", ok);
    }

    private static void check(String what, boolean ok) {
        if (!ok) {
            failures++;
            System.out.println("FAIL " + what);
        }
    }
}
