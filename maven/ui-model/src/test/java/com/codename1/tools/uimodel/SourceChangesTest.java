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
package com.codename1.tools.uimodel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SourceChangesTest {
    private static final String DIFF = "diff --git a/common/src/main/java/com/example/CartForm.java "
            + "b/common/src/main/java/com/example/CartForm.java\n"
            + "--- a/common/src/main/java/com/example/CartForm.java\n"
            + "+++ b/common/src/main/java/com/example/CartForm.java\n"
            + "@@ -10 +10,2 @@\n"
            + "-        add(new Label(\"Total\"));\n"
            + "+        // the \"Sum\" of it all\n"
            + "+        add(new Label(\"Sum\"));\n"
            + "diff --git a/notes.json b/notes.json\n--- a/notes.json\n+++ b/notes.json\n@@ -1 +1 @@\n-\"x\"\n+\"Sum\"\n";

    private static final String CSS = ":root { --accent: #0a5fd6; }\nPayButton { color: var(--accent); }\n"
            + "Buy { cn1-derive: PayButton; }\nLabel { color: black; }\n"
            + "@media (prefers-color-scheme: dark) {\n  Label { color: white; }\n}\n";

    private static Change change(String variant, Screens.C before, Screens.C after) throws IOException {
        List<Change> found = FormDiff.compare(Screens.model(Screens.form(), before),
                Screens.model(Screens.form(), after), variant);
        assertEquals(1, found.size());
        return found.get(0);
    }

    private static List<String> causes(SourceChanges s, Change c) {
        List<String> out = new ArrayList<String>();
        for (Cause cause : s.explain(c, "com.example.CartForm")) {
            out.add(cause.file + ":" + cause.line + (cause.removed ? " removed" : ""));
        }
        return out;
    }

    @Test
    void wordsLeadToTheirLineAndNotToACommentOrANote() throws IOException {
        SourceChanges s = new SourceChanges(null);
        s.parse(DIFF);
        String file = "common/src/main/java/com/example/CartForm.java";
        assertEquals(java.util.Arrays.asList(file + ":11", file + ":10 removed"),
                causes(s, change("phone-light", Screens.label(1, 0, "Total"), Screens.label(1, 0, "Sum"))));
    }

    @Test
    void aVariableLeadsToEveryStyleThatUsesIt() throws IOException {
        SourceChanges s = new SourceChanges(null);
        s.addSheet("theme.css", CSS, CSS.replace("#0a5fd6", "#18794e"));
        for (String uiid : new String[]{"PayButton", "Buy"}) {
            Change c = change("phone-light", Screens.button(0, 40, "Pay", uiid, "0a5fd6", "2,2,2,2"),
                    Screens.button(0, 40, "Pay", uiid, "18794e", "2,2,2,2"));
            List<String> found = causes(s, c);
            assertTrue(!found.isEmpty() && found.get(0).startsWith("theme.css:"), uiid + " " + found);
        }
    }

    @Test
    void aDarkRuleDoesNotExplainALightScreen() throws IOException {
        SourceChanges s = new SourceChanges(null);
        s.addSheet("theme.css", CSS, CSS.replace("color: white", "background-color: gray"));
        Screens.C before = Screens.button(0, 40, "x", "Label", "ffffff", "2,2,2,2");
        Screens.C after = Screens.button(0, 40, "x", "Label", "eeeeee", "2,2,2,2");
        assertEquals(new ArrayList<String>(), causes(s, change("phone-light", before, after)));
        assertEquals(1, causes(s, change("phone-dark", before, after)).size());
    }

    /// What a rule said is gone with it, and where it was is why.
    @Test
    void aRuleThatWasTakenOutIsWhy() throws IOException {
        SourceChanges s = new SourceChanges(null);
        s.addSheet("theme.css", "Label {\n  margin: 0;\n}\nPayButton {\n  padding: 1mm;\n  color: red;\n}\n",
                "Label {\n  margin: 0;\n}\n");
        Change c = change("phone-light", Screens.button(0, 40, "Pay", "PayButton", "ffffff", "2,2,2,2"),
                Screens.button(0, 40, "Pay", "PayButton", "ffffff", "0,0,0,0"));
        assertEquals(java.util.Collections.singletonList("theme.css:4 removed"), causes(s, c));
    }

    /// `*` is every style there is.
    @Test
    void aRuleForEverythingIsWhyForEach() throws IOException {
        SourceChanges s = new SourceChanges(null);
        s.addSheet("theme.css", "* {\n  padding: 1mm;\n}\n", "* {\n  padding: 4mm;\n}\n");
        for (String uiid : new String[]{"PayButton", "Buy"}) {
            Change c = change("phone-light", Screens.button(0, 40, "Pay", uiid, "ffffff", "2,2,2,2"),
                    Screens.button(0, 40, "Pay", uiid, "ffffff", "9,9,9,9"));
            assertEquals(java.util.Collections.singletonList("theme.css:1"), causes(s, c), uiid);
        }
    }

    /// How a button looks while it is pressed is not why one that is not looks another way.
    @Test
    void aRuleForAStateExplainsThatStateOnly() throws IOException {
        Screens.C before = Screens.button(0, 40, "Pay", "PayButton", "ffffff", "2,2,2,2");
        Screens.C after = Screens.button(0, 40, "Pay", "PayButton", "ffffff", "9,9,9,9");
        for (String state : new String[]{"", ".pressed", ".disabled", ".unselected"}) {
            SourceChanges s = new SourceChanges(null);
            String css = "PayButton" + state + " {\n  padding: 1mm;\n}\n";
            s.addSheet("theme.css", css, css.replace("1mm", "4mm"));
            boolean why = state.length() == 0 || ".unselected".equals(state);
            assertEquals(why ? java.util.Collections.singletonList("theme.css:1") : new ArrayList<String>(),
                    causes(s, change("phone-light", before, after)), state);
        }
    }

    /// Nothing in the source says which line a swapped picture is, or which line it is not.
    @Test
    void aLineThatOnlyHappensToBeFirstIsNotQuoted() throws IOException {
        String head = "diff --git a/src/main/java/com/example/CartForm.java b/src/main/java/com/example/CartForm.java\n"
                + "--- a/src/main/java/com/example/CartForm.java\n+++ b/src/main/java/com/example/CartForm.java\n"
                + "@@ -20,0 +21 @@\n+        add(new Label(\"New row\"));\n";
        Change swapped = change("phone-light", Screens.at(1, "com.codename1.components.ImageViewer", 0, 0, 50, 50, "",
                null), Screens.at(1, "com.codename1.components.ImageViewer", 0, 0, 50, 60, "", null));
        SourceChanges s = new SourceChanges(null);
        s.parse(head);
        Cause unknown = s.explain(swapped, "com.example.CartForm").get(0);
        assertTrue(unknown.what.startsWith("somewhere in the edits to CartForm"), unknown.what);
        SourceChanges made = new SourceChanges(null);
        made.parse(head + "@@ -30,1 +31 @@\n+        photo = new ImageViewer(other);\n");
        assertEquals(31, made.explain(swapped, "com.example.CartForm").get(0).line);
    }

    /// A colour does not make anything taller: the line that does is named instead.
    @Test
    void aRuleExplainsOnlyWhatItCanDo() throws IOException {
        SourceChanges s = new SourceChanges(null);
        String css = "PayButton {\n    color: white;\n    padding: 1mm;\n}\n";
        s.addSheet("theme.css", css, css.replace("white", "gray"));
        s.parse("diff --git a/src/main/java/com/example/CartForm.java b/src/main/java/com/example/CartForm.java\n"
                + "--- a/src/main/java/com/example/CartForm.java\n+++ b/src/main/java/com/example/CartForm.java\n"
                + "@@ -20,0 +21 @@\n+        pay.setPreferredH(90);\n");
        Change taller = change("phone-light", Screens.button(0, 30, "Pay", "PayButton", "ffffff", "2,2,2,2"),
                Screens.button(0, 90, "Pay", "PayButton", "ffffff", "2,2,2,2"));
        assertEquals(1, causes(s, taller).size());
        assertTrue(causes(s, taller).get(0).endsWith("CartForm.java:21"), causes(s, taller).toString());
        SourceChanges padded = new SourceChanges(null);
        padded.addSheet("theme.css", css, css.replace("1mm", "4mm"));
        assertTrue(causes(padded, taller).get(0).startsWith("theme.css:"), causes(padded, taller).toString());
    }

    @Test
    void aBaseAndItsChangesAreReadFromGit(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        File src = new File(root, "common/src/main/java/com/example");
        assertTrue(src.mkdirs());
        File form = new File(src, "A.java");
        write(form, "class A {\n    String s = \"Old words\";\n}\n");
        Proc.git(root, "init", "-q", "-b", "main");
        commit(root, "one");
        String base = Proc.git(root, "rev-parse", "HEAD").trim();
        assertEquals(base, BaseTree.resolve(root, null), "on the main branch the base is its last commit");
        Proc.git(root, "checkout", "-q", "-b", "work");
        write(form, "class A {\n    String s = \"New words\";\n}\n");
        commit(root, "two");
        assertEquals(base, BaseTree.resolve(root, null), "on a branch it is where the branch began");
        File out = new File(root, "target/base");
        File tree = BaseTree.export(root, base, out);
        assertTrue(new String(java.nio.file.Files.readAllBytes(new File(tree,
                "common/src/main/java/com/example/A.java").toPath()), "UTF-8").contains("Old words"));
        assertEquals("", Proc.git(root, "status", "--porcelain", "--", "common"), "the work tree is not touched");
        assertEquals("", Proc.git(root, "diff", "--cached", "--name-only"), "nor is the index");
        // An editor's lock on an unsaved file is a link to nowhere.
        java.nio.file.Files.createSymbolicLink(new File(src, ".#A.java").toPath(), new File("someone@host.1").toPath());
        for (String config : new String[]{"diff.renames", "diff.mnemonicPrefix", "diff.noprefix"}) {
            Proc.git(root, "config", config, "true");
            assertEquals(2, causes(SourceChanges.read(root, base), change("phone-light", Screens.label(1, 0, "Old words"),
                    Screens.label(1, 0, "New words"))).size(), "with " + config);
        }
    }

    /// The backend's pages are in the project as well, with a rule for everything on them.
    @Test
    void theStylesheetOfAWebPageIsNotWhy(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        String[] sheets = {"backend/src/main/resources/static/css/site.css", "backend/web-src/theme.css",
            "common/src/main/css/theme.css", "css/theme.css"};
        for (String sheet : sheets) {
            assertTrue(new File(root, sheet).getParentFile().mkdirs());
            write(new File(root, sheet), "* {\n  padding: 1mm;\n}\n");
        }
        Proc.git(root, "init", "-q", "-b", "main");
        commit(root, "one");
        for (String sheet : sheets) {
            write(new File(root, sheet), "* {\n  padding: 4mm;\n}\n");
        }
        Change c = change("phone-light", Screens.button(0, 40, "Pay", "PayButton", "ffffff", "2,2,2,2"),
                Screens.button(0, 40, "Pay", "PayButton", "ffffff", "8,8,8,8"));
        assertEquals(java.util.Arrays.asList("common/src/main/css/theme.css:1", "css/theme.css:1"),
                causes(SourceChanges.read(root, "HEAD"), c));
    }

    /// A new class is why a screen says something new before anybody has added it to git.
    @Test
    void aFileThatGitDoesNotHaveYetIsWhy(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        write(new File(root, "src/main/java/com/example/A.java"), "class A {\n}\n");
        write(new File(root, ".gitignore"), "target/\n");
        Proc.git(root, "init", "-q", "-b", "main");
        commit(root, "one");
        String words = "class Row {\n    String s = \"New words\";\n}\n";
        write(new File(root, "src/main/java/com/example/Row.java"), words);
        write(new File(root, "target/src/main/java/com/example/Row.java"), words);
        write(new File(root, "notes.txt"), words);
        assertEquals(java.util.Collections.singletonList("src/main/java/com/example/Row.java:2"),
                causes(SourceChanges.read(root, "HEAD"), change("phone-light", Screens.label(1, 0, "Old words"),
                        Screens.label(1, 0, "New words"))));
    }

    /// Neither does it have a theme that was made for this change, whose rules are why a style looks new.
    @Test
    void aThemeThatGitDoesNotHaveYetIsWhy(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        write(new File(root, "pom.xml"), "<project/>\n");
        Proc.git(root, "init", "-q", "-b", "main");
        commit(root, "one");
        write(new File(root, "common/src/main/css/theme.css"),
                "Label { color: black; }\nPayButton {\n  padding: 4mm;\n}\n");
        List<String> found = causes(SourceChanges.read(root, "HEAD"), change("phone-light",
                Screens.button(0, 40, "Pay", "PayButton", "ffffff", "2,2,2,2"),
                Screens.button(0, 40, "Pay", "PayButton", "ffffff", "8,8,8,8")));
        assertTrue(!found.isEmpty() && found.get(0).startsWith("common/src/main/css/theme.css:"), found.toString());
    }

    /// A brace in quotes ends no rule, and one that is escaped ends no quote.
    @Test
    void whatIsInQuotesIsNotTheEndOfARule() throws IOException {
        for (String text : new String[]{"\"}\"", "'}'", "\"a\\\"}\"", "\"a;b}\""}) {
            String css = "PayButton {\n  cn1-text: " + text + ";\n  padding: 1mm;\n}\nLabel { color: black; }\n";
            SourceChanges s = new SourceChanges(null);
            s.addSheet("theme.css", css, css.replace("1mm", "4mm"));
            assertTrue(causes(s, change("phone-light", Screens.button(0, 40, "Pay", "PayButton", "ffffff", "2,2,2,2"),
                    Screens.button(0, 40, "Pay", "PayButton", "ffffff", "8,8,8,8"))).size() > 0, text);
            assertEquals(java.util.Collections.emptyList(), causes(s, change("phone-light", Screens.button(0, 40, "Pay",
                    "Label", "ffffff", "2,2,2,2"), Screens.button(0, 40, "Pay", "Label", "ffffff", "8,8,8,8"))), text);
        }
        // A quote nobody closed is a mistake in that rule, and not the end of the theme.
        String open = "Title { font-family: 'Main; }\nPayButton { padding: 1mm; }\n";
        SourceChanges s = new SourceChanges(null);
        s.addSheet("theme.css", open, open.replace("1mm", "4mm"));
        assertTrue(causes(s, change("phone-light", Screens.button(0, 40, "Pay", "PayButton", "ffffff", "2,2,2,2"),
                Screens.button(0, 40, "Pay", "PayButton", "ffffff", "8,8,8,8"))).size() > 0);
    }

    /// "Order" is a word in many names, and only one line gives it to a button.
    @Test
    void wordsAreLookedForWhereAComponentGetsThem() throws IOException {
        Change c = change("phone-light", Screens.button(40, 40, "Order", "Button", "111111", "2,2,2,2"),
                Screens.button(40, 40, "Order", "Button", "222222", "2,2,2,2"));
        String api = "common/src/main/java/com/example/Api.java";
        String form = "common/src/main/java/com/example/CartForm.java";
        SourceChanges s = new SourceChanges(null);
        s.parse(added(api, "int timeout = config.getOrderTimeout();") + added(form, "order.setUIID(\"Buy\");"));
        assertEquals(java.util.Collections.singletonList(form + ":10"), causes(s, c));
        s.parse(added(api, "log(\"Order is late\");") + added(form, "Button order = new Button(\"Order\");"));
        assertEquals(java.util.Collections.singletonList(form + ":10"), causes(s, c));
        SourceChanges words = new SourceChanges(null);
        words.parse(added(api, "log(\"Order\");") + added(form, "add(new Button('Order'));"));
        assertEquals(java.util.Collections.singletonList(form + ":10"), causes(words, c), "the screen's own class");
        c = change("phone-light", Screens.label(1, 0, "Pay now"), Screens.label(1, 0, "Order"));
        String xml = "<string name=\"buy\">Order</string>";
        for (String[] file : new String[][]{{"l10n/messages.properties", "buy=Order", "buy = Pay now"},
            {"resources/strings.xml", xml, xml.replace("Order", "Pay now")}}) {
            SourceChanges bundle = new SourceChanges(null);
            String path = "common/src/main/" + file[0];
            bundle.parse(added(api, "log(\"Order \" + id);") + edited(path, file[2], file[1]));
            assertEquals(java.util.Arrays.asList(path + ":10", path + ":10 removed"), causes(bundle, c));
        }
    }

    /// A branch that also has a new form, with a "Total" and containers of its own.
    @Test
    void anotherFormIsNotWhy() throws IOException {
        String other = "common/src/main/java/com/example/InvoiceForm.java";
        String form = "common/src/main/java/com/example/CartForm.java";
        String invoice = added(other, "add(new Label(\"Total\")); add(new Container(\"Buy\")); // Total");
        Change restyled = change("phone-light", Screens.button(0, 40, "Total", "Buy", "111111", "2,2,2,2"),
                Screens.button(0, 40, "Total", "Buy", "222222", "2,2,2,2"));
        Change resized = change("phone-light", Screens.box(1, "", 0, 40), Screens.box(1, "", 0, 80));
        for (Change c : new Change[]{restyled, resized}) {
            SourceChanges s = new SourceChanges(null);
            s.source(form);
            s.parse(invoice);
            assertEquals(new ArrayList<String>(), causes(s, c), "nothing says why");
            s.parse(added(form, "sum.setPreferredH(80);"));
            assertEquals(java.util.Collections.singletonList(form + ":10"), causes(s, c));
        }
        List<Change> gone = FormDiff.compare(Screens.model(Screens.form(), Screens.label(1, 0, "Total")),
                Screens.model(Screens.form()), "phone-light");
        SourceChanges s = new SourceChanges(null);
        s.parse(invoice + removed(form, "add(new Label(\"Total\"));"));
        assertEquals(java.util.Collections.singletonList(form + ":10 removed"), causes(s, gone.get(0)));
        for (Screens.C c : new Screens.C[]{Screens.box(1, "", 0, 40),
            Screens.button(0, 40, "3 rows", "Buy", "111111", "2,2,2,2")}) {
            Change made = FormDiff.compare(Screens.model(Screens.form()), Screens.model(Screens.form(), c),
                    "phone-light").get(0);
            s = new SourceChanges(null);
            s.source(form);
            s.parse(invoice);
            assertEquals(new ArrayList<String>(), causes(s, made), "nothing says why");
            s.parse(added(form, "add(row());"));
            assertEquals(java.util.Collections.singletonList(form + ":10"), causes(s, made));
        }
    }

    /// What was there comes before what is, and a class before the line that opens it.
    @Test
    void whatIsGoneAndWhatIsNewLeadToWhereTheyAre() throws IOException {
        String form = "common/src/main/java/com/example/CartForm.java";
        SourceChanges s = new SourceChanges(null);
        s.parse(edited(form, "add(new Label(\"Total\"));", "if (old) add(new Label(\"Total\"));"));
        Change gone = FormDiff.compare(Screens.model(Screens.form(), Screens.label(1, 0, "Total")),
                Screens.model(Screens.form()), "phone-light").get(0);
        assertEquals(java.util.Arrays.asList(form + ":10 removed", form + ":10"), causes(s, gone));
        String made = "common/src/main/java/com/example/AddressForm.java";
        s = new SourceChanges(null);
        s.parse(added(form, "new AddressForm().show();") + added(made, "class AddressForm extends Form {"));
        assertEquals(java.util.Collections.singletonList(made + ":10"), causes(s, Change.ofScreen(Change.ADDED,
                Screens.model(Screens.form("com.example.AddressForm")).root)));
    }

    /// What makes the buttons of many forms is not the class of any of them.
    @Test
    void aHelperIsWhyWhenItsLineForTheComponentWasEdited() throws IOException {
        String helper = "common/src/main/java/com/example/Widgets.java";
        Change c = change("phone-light", Screens.button(0, 40, "Total", "Button", "111111", "2,2,2,2"),
                Screens.button(0, 40, "Total", "Button", "222222", "2,2,2,2"));
        SourceChanges s = new SourceChanges(null);
        s.parse(edited(helper, "red(new Button(\"Total\"));", "blue(new Button(\"Total\"));"));
        assertEquals(java.util.Collections.singletonList(helper + ":10"), causes(s, c));
        s = new SourceChanges(null);
        s.parse(added(helper, "b.setUIID(\"PayButton\");"));
        assertEquals(new ArrayList<String>(), causes(s, c));
        c = change("phone-light", Screens.button(0, 40, "Total", "Button", "111111", "2,2,2,2"),
                Screens.button(0, 40, "Total", "PayButton", "222222", "2,2,2,2"));
        assertEquals(java.util.Collections.singletonList(helper + ":10"), causes(s, c));
    }

    /// The screen is made by more than its class: by what that extends, what it is put together from and
    /// what it calls. Each has the edit once, and the class of the screen has another one as well.
    @Test
    void whatAScreenIsMadeByIsWhy(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        String src = "common/src/main/java/com/example/";
        String kotlin = "common/src/main/kotlin/com/example/PriceTag.kt";
        String[][] files = {
            {src + "CartForm.java", "class CartForm extends BaseForm {\n    void a() {\n        add(Widgets.pay());\n"},
            {src + "BaseForm.java", "class BaseForm extends Form {\n    void b() {\n        add(help(\"Help\", 1));\n"},
            {src + "Widgets.java", "class Widgets {\n    Button pay() {\n        b.setUIID(\"Buy\");\n"},
            {kotlin, "class PriceTag(val sum: Int) : Tag(sum) {\n    fun c() {\n        price.width = 1\n"},
            {src + "Tag.java", "class Tag extends Container {\n    void d() {\n        add(new Slider());\n"}};
        for (String[] file : files) {
            new File(root, file[0]).getParentFile().mkdirs();
            write(new File(root, file[0]), file[1] + "    }\n}\n");
        }
        Proc.git(root, "init", "-q", "-b", "main");
        commit(root, "one");
        write(new File(root, src + "InvoiceForm.java"), "class InvoiceForm extends Form {\n"
                + "    Label l = new Label(\"Help\");\n"
                + "    Button b = new Button(\"12\", \"Red\");\n    TextField t = new TextField();\n}\n");
        Change help = change("phone-light", Screens.button(0, 40, "Help", "Button", "111111", "2,2,2,2"),
                Screens.button(0, 40, "Help", "Button", "222222", "2,2,2,2"));
        Change pay = change("phone-light", Screens.button(0, 40, "Pay", "Buy", "111111", "2,2,2,2"),
                Screens.button(0, 40, "Pay", "Red", "222222", "2,2,2,2"));
        Screens.C tag = Screens.at(1, "com.example.PriceTag", 0, 0, 100, 40, "", null);
        Screens.C[] sum = new Screens.C[2];
        for (int i = 0; i < 2; i++) {
            sum[i] = new Screens.C(2, "com.codename1.ui.Label", "Label", 0, 0, 50, 20, "", "12", "ffffff",
                    i + "," + i + "," + i + "," + i, null);
        }
        Change price = FormDiff.compare(Screens.model(Screens.form(), tag, sum[0]),
                Screens.model(Screens.form(), tag, sum[1]), "phone-light").get(0);
        Change field = FormDiff.compare(Screens.model(Screens.form()), Screens.model(Screens.form(),
                Screens.at(1, "com.codename1.ui.TextField", 0, 0, 100, 40, "", null)), "phone-light").get(0);
        Object[][] cases = {{help, src + "BaseForm.java", "1)", "2)"}, {pay, src + "Widgets.java", "Buy", "Red"},
            {price, kotlin, "= 1", "= 2"}, {price, src + "Tag.java", "new Slider()", "slider"},
            {field, src + "BaseForm.java", "add(", "add(new TextField()); add("},
            {field, src + "Widgets.java", "b.set", "b.add(new TextField()); b.set"}};
        for (boolean both : new boolean[]{false, true}) {
            write(new File(root, files[0][0]), files[0][1].replace("add(", both ? "add(gift()); add(" : "add(")
                    + "    }\n}\n");
            for (Object[] c : cases) {
                File made = new File(root, (String) c[1]);
                String was = new String(java.nio.file.Files.readAllBytes(made.toPath()), "UTF-8");
                write(made, was.replace((String) c[2], (String) c[3]));
                List<String> found = causes(SourceChanges.read(root, "HEAD"), (Change) c[0]);
                // Any helper can have a text field: with an edit to the screen's own class that goes first.
                String why = both && c[0] == field && c[1].toString().contains("Widgets") ? files[0][0] : c[1] + "";
                assertEquals(why + ":3", found.isEmpty() ? "none" : found.get(0), c[2] + " " + both);
                write(made, was);
            }
        }
    }

    /// The screen speaks of the form it opens, and that one says "Total" and has containers too.
    @Test
    void aFormThatTheScreenOpensIsNotWhy(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        String src = "common/src/main/java/com/example/";
        assertTrue(new File(root, src).mkdirs());
        String cart = "class CartForm extends Form {\n    void a() {\n        all.addActionListener(e -> new "
                + "InvoiceForm().show());\n        add(n + \" items\");\n    }\n}\n";
        write(new File(root, src + "CartForm.java"), cart);
        write(new File(root, src + "BaseForm.java"), "class BaseForm extends Form {\n}\n");
        String invoice = "class InvoiceForm extends BaseForm {\n    Container c = new Container();\n"
                + "    Label due = new Label(\"Due\", \"Subtitle\");\n    Label l = bold(new Label(\"Total\"));\n}\n";
        write(new File(root, src + "InvoiceForm.java"), invoice.replace("bold(", "plain("));
        Proc.git(root, "init", "-q", "-b", "main");
        commit(root, "one");
        write(new File(root, src + "InvoiceForm.java"), invoice.replace("Container()", "Container(flow)")
                .replace("\"Due\"", "\"Late\""));
        write(new File(root, src + "CartForm.java"), cart.replace("items\");", "things\");"));
        Screens.C items = new Screens.C(1, "com.codename1.ui.Label", "Subtitle", 0, 0, 90, 20, "", "3 items", "ffffff",
                "0,0,0,0", null);
        Screens.C things = new Screens.C(1, "com.codename1.ui.Label", "Subtitle", 0, 0, 90, 20, "", "3 things",
                "ffffff", "0,0,0,0", null);
        Change box = FormDiff.compare(Screens.model(Screens.form()), Screens.model(Screens.form(),
                Screens.box(1, "", 0, 40)), "phone-light").get(0);
        Change total = change("phone-light", Screens.button(0, 40, "Total", "Button", "111111", "2,2,2,2"),
                Screens.button(0, 40, "Total", "Button", "222222", "2,2,2,2"));
        for (Change c : new Change[]{box, change("phone-light", items, things), total}) {
            List<String> found = causes(SourceChanges.read(root, "HEAD"), c);
            assertEquals(src + "CartForm.java:4", found.isEmpty() ? "none" : found.get(0), c.kind);
        }
    }

    /// One project and one edit at a time, with each `also` as it is and with an edit that is not why. What
    /// is right for one of these is easily wrong for another, so a new case goes in here with the others.
    @Test
    void eachEditLeadsToItsLine(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        String src = "common/src/main/java/com/example/";
        String gui = "common/src/main/guibuilder/com/example/CartForm.gui";
        Map<String, String> files = new java.util.LinkedHashMap<String, String>();
        files.put(src + "MyApp.java", "class MyApp extends Lifecycle {\n    Form hi = new Form(\"Hi\");\n"
                + "    Card card = new Card();\n    // app\n}\n");
        files.put(src + "Card.java", "class Card extends Container {\n    // card\n}\n");
        files.put(src + "CartForm.java", "class CartForm extends BaseForm {\n    Object o = Widgets.row(n());\n"
                + "    // cart\n    void pay() { new InvoiceForm().show(); }\n}\n");
        files.put(src + "BaseForm.java", "class BaseForm extends Form {\n    // base\n}\n");
        files.put(src + "InvoiceForm.java", "class InvoiceForm extends BaseForm {\n    // invoice\n}\n");
        files.put(src + "Widgets.java", "class Widgets {\n    // widgets\n}\n");
        files.put(gui, "<component type=\"Form\">\n<!-- gui -->\n</component>\n");
        Proc.git(root, "init", "-q", "-b", "main");
        for (Map.Entry<String, String> f : files.entrySet()) {
            new File(root, f.getKey()).getParentFile().mkdirs();
            write(new File(root, f.getKey()), f.getValue());
        }
        commit(root, "one");
        String field = "com.codename1.ui.TextField TextField ";
        String badge = "com.codename1.ui.Label Badge 3 left";
        String count = "add(new Label(n + \" left\", \"Badge\"));";
        String box = "com.codename1.ui.Container Container ";
        // What is new and on which screen, whether it is in a Card, the file and the edit, and what else.
        String[][] cases = {
            {field, "ui.Form", "Card", "MyApp.java", "card.add(new TextField());", ""},
            {badge, "ui.Form", "Card", "MyApp.java", count, ""},
            {badge, "ui.Form", "", "MyApp.java", count, ""},
            {badge, "CartForm", "", "Widgets.java", count, "CartForm.java"},
            {badge, "CartForm", "", "BaseForm.java", count, "CartForm.java"},
            {field, "CartForm", "", "BaseForm.java", "add(new TextField());", "CartForm.gui"},
            {badge, "CartForm", "Card", "Card.java", count, "CartForm.java"},
            {box, "CartForm", "", "CartForm.java", "add(BoxLayout.encloseX(a));", "InvoiceForm.java"},
            {badge, "CartForm", "", "CartForm.java", count, "InvoiceForm.java"}};
        for (String[] c : cases) {
            String[] what = c[0].split(" ", 3);
            Screens.C form = Screens.form(c[1].startsWith("ui") ? "com.codename1.ui.Form" : "com.example.CartForm");
            Screens.C card = Screens.at(1, "com.example.Card", 0, 0, 200, 200, "", null);
            int depth = c[2].length() == 0 ? 1 : 2;
            Screens.C made = new Screens.C(depth, what[0], what[1], 0, 0, 90, 20, "", what[2], "ffffff", "0,0,0,0",
                    null);
            Change added = FormDiff.compare(Screens.model(form, card), Screens.model(form, card, made), "phone-light")
                    .get(0);
            for (String also : new String[]{"", c[5]}) {
                for (Map.Entry<String, String> f : files.entrySet()) {
                    String edit = f.getKey().endsWith("/" + c[3]) ? c[4] : also.length() == 0
                            || !f.getKey().endsWith("/" + also) ? null : also.endsWith("gui") ? "<component/>"
                            : also.startsWith("Invoice") ? "add(new Container()); " + count : "other();";
                    String mark = f.getValue().replaceAll("(?s).*(// \\w+|<!-- gui -->).*", "$1");
                    write(new File(root, f.getKey()), f.getValue().replace(mark, edit == null ? mark : edit));
                }
                List<Cause> found = SourceChanges.read(root, "HEAD").explain(added,
                        c[1].startsWith("ui") ? "com.codename1.ui.Form" : "com.example.CartForm");
                assertEquals(c[3], found.isEmpty() ? "none" : found.get(0).file.replaceAll(".*/", ""),
                        java.util.Arrays.toString(c) + " with " + also);
            }
        }
    }

    /// `Card` has other padding, and the main class shows a second plain form with a card on it.
    @Test
    void aSecondPlainFormIsWhyForItselfOnly() throws IOException {
        String app = "common/src/main/java/com/example/MyApp.java";
        String card = "common/src/main/java/com/example/Card.java";
        SourceChanges s = new SourceChanges(null);
        s.parse(added(app, "Form o = new Form(\"Orders\"); o.add(new Card());")
                + edited(card, "setPadding(0, 0, 0, 0);", "setPadding(4, 4, 4, 4);"));
        Screens.C form = Screens.form("com.codename1.ui.Form");
        Screens.C[] cards = new Screens.C[2];
        for (int i = 0; i < 2; i++) {
            cards[i] = new Screens.C(1, "com.example.Card", "Card", 0, 0, 90, 40, "", "", "ffffff",
                    i == 0 ? "0,0,0,0" : "4,4,4,4", null);
        }
        Change padded = FormDiff.compare(Screens.model(form, cards[0]), Screens.model(form, cards[1]), "phone-light")
                .get(0);
        assertEquals(card, s.explain(padded, "com.codename1.ui.Form").get(0).file);
        Change made = Change.ofScreen(Change.ADDED, Screens.model(form).root);
        List<Cause> found = s.explain(made, "com.codename1.ui.Form");
        assertEquals(1, found.size());
        assertEquals(app, found.get(0).file);
    }

    /// Kotlin has many a form in one `Forms.kt`, where none can be told by its name.
    @Test
    void aClassWithoutAFileOfItsNameIsLookedForEverywhere() throws IOException {
        SourceChanges s = new SourceChanges(null);
        s.parse(added("common/src/main/kotlin/Forms.kt", "add(Label(\"${count()} items\", \"Subtitle\"))"));
        Change c = FormDiff.compare(Screens.model(Screens.form()), Screens.model(Screens.form(), new Screens.C(1,
                "com.codename1.ui.Label", "Subtitle", 0, 0, 90, 20, "", "3 items", "ffffff", "0,0,0,0", null)),
                "phone-light").get(0);
        assertEquals(java.util.Collections.singletonList("common/src/main/kotlin/Forms.kt:10"), causes(s, c));
    }

    /// `new Form("Hi World")` in the main class, as the archetype has it: no class says which file it is.
    @Test
    void aScreenWithoutAClassOfItsOwnIsLookedForEverywhere() throws IOException {
        String app = "common/src/main/java/com/example/MyApp.java";
        Screens.C form = Screens.form("com.codename1.ui.Form");
        for (String[] c : new String[][]{{"com.codename1.ui.TextField", "TextField", "", "hi.add(new TextField(20));"},
            {"com.codename1.ui.Label", "Subtitle", "3 items", "hi.add(new Label(n + \" items\", \"Subtitle\"));"}}) {
            Screens.C made = new Screens.C(1, c[0], c[1], 0, 40, 200, 20, "", c[2], "ffffff", "0,0,0,0", null);
            Change added = FormDiff.compare(Screens.model(form), Screens.model(form, made), "phone-light").get(0);
            SourceChanges s = new SourceChanges(null);
            s.parse(added(app, c[3]));
            List<Cause> found = s.explain(added, "com.codename1.ui.Form");
            assertEquals(1, found.size(), c[3]);
            assertEquals(app, found.get(0).file);
        }
    }

    private static List<Cause> plain(SourceChanges s, Screens.C before, Screens.C after) throws IOException {
        Screens.C form = Screens.form("com.codename1.ui.Form");
        List<Change> found = FormDiff.compare(before == null ? Screens.model(form) : Screens.model(form, before),
                after == null ? Screens.model(form) : Screens.model(form, after), "phone-light");
        assertEquals(1, found.size());
        return s.explain(found.get(0), "com.codename1.ui.Form");
    }

    private static Screens.C small(String text) {
        return new Screens.C(1, "com.codename1.ui.Label", "Small", 0, 0, 90, 20, "", text, "ffffff", "0,0,0,0", null);
    }

    private static List<String> places(List<Cause> causes) {
        List<String> out = new ArrayList<String>();
        for (Cause c : causes) {
            out.add(c.file.substring(c.file.lastIndexOf('/') + 1) + ":" + c.line + (c.removed ? " removed" : ""));
        }
        return out;
    }

    /// Two plain forms whose labels have one style. A line of the first was only put further down.
    @Test
    void aLineThatWasPutElsewhereIsNotWhyAnotherLabelReadsDifferently() throws IOException {
        String tip = "page.add(plain(\"All of the tip goes to the courier.\", \"Small\"));";
        String checkout = head("common/src/main/java/com/example/Checkout.java") + "@@ -9,0 +10 @@\n+" + tip
                + "\n@@ -30 +31,0 @@\n-" + tip + "\n";
        SourceChanges s = new SourceChanges(null);
        s.parse(checkout);
        assertEquals(new ArrayList<Cause>(), plain(s, small("Pizza, 250 m"), small("Pizza, $$, 250 m")));
        assertEquals(new ArrayList<Cause>(), plain(s, small("$$"), null));
        // What it says itself did go from one place to the other.
        assertEquals("[Checkout.java:30 removed, Checkout.java:10]", places(plain(s,
                small("All of the tip goes to the courier."), null)).toString());
        s = new SourceChanges(null);
        s.parse(checkout + removed("common/src/main/java/com/example/Food.java",
                "title.add(plain(level(r.price()), \"Small\"));"));
        assertEquals("[Food.java:10 removed]", places(plain(s, small("$$"), null)).toString());
    }

    /// `"Add" + dot + price`: no string in the source is all the button says.
    @Test
    void anEditToAPartOfATextIsWhy() throws IOException {
        String dish = "common/src/main/java/com/example/Dish.java";
        String other = added("common/src/main/java/com/example/Other.java", "log(\"$16.00 to order\");");
        SourceChanges s = new SourceChanges(null);
        s.parse(other + edited(dish, "add.setText(tr(\"Add to order\") + DOT + money(unit));",
                "add.setText(tr(\"Add\") + DOT + money(unit));"));
        assertEquals("[Dish.java:10, Dish.java:10 removed]", places(plain(s, small("Add to order - $16.00"),
                small("Add - $16.00"))).toString());
        s.parse(edited(dish, "add(tr(\"Open {0} to {1}\", a, b));", "add(tr(\"Opens at {0}\", a));"));
        assertEquals("[Dish.java:10, Dish.java:10 removed]", places(plain(s, small("Open 9:00 to 21:00"),
                small("Opens at 9:00"))).toString());
        // It says "Pizza" on both sides, so that is not what was edited.
        s = new SourceChanges(null);
        s.parse(edited(dish, "log(\"Pizza\");", "warn(\"Pizza\");"));
        assertEquals(new ArrayList<Cause>(), plain(s, small("Pizza, late"), small("Pizza, on time")));
    }

    /// The style is on a line of its own, and nobody edited that one.
    @Test
    void anEditWithinACallOfSeveralLinesIsWhy(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        String food = "src/main/java/com/example/Food.java";
        String was = "class Food {\n    void row() {\n        add(plain(kind() + DOT + far(\n            r.meters()),\n"
                + "                \"Small\"));\n        list(x -> {\n            log(x);\n            go();\n"
                + "        });\n    }\n}\n";
        write(new File(root, food), was);
        write(new File(root, "src/main/java/com/example/Tip.java"), "class Tip {\n    int a = 1;\n}\n");
        Proc.git(root, "init", "-q");
        Proc.git(root, "add", ".");
        Proc.git(root, "-c", "user.email=t@t", "-c", "user.name=t", "commit", "-q", "-m", "one");
        write(new File(root, food), was.replace("kind() + DOT", "kind() + DOT + level() + DOT").replace("log(x)", "log(x + 1)"));
        write(new File(root, "src/main/java/com/example/Tip.java"), "class Tip {\n    int a = 2;\n}\n");
        SourceChanges s = SourceChanges.read(root, "HEAD");
        assertEquals("[Food.java:3, Food.java:3 removed]", places(plain(s, small("Pizza, 250 m"),
                small("Pizza, $$, 250 m"))).toString());
        String[] whole = SourceChanges.statements(was);
        assertEquals("add(plain(kind() + DOT + far( r.meters()), \"Small\")); ", whole[3]);
        assertEquals(whole[2], whole[4]);
        assertEquals("            log(x);", whole[6], "a statement of its own");
    }

    /// The size is given where the picture is made, and not in the class of the picture.
    @Test
    void theEditedLineWithTheStyleGoesBeforeTheClassOfTheComponent() throws IOException {
        String food = "common/src/main/java/com/example/Food.java";
        String menu = "common/src/main/java/com/example/Menu.java";
        SourceChanges s = new SourceChanges(null);
        s.source(food);
        s.parse(added(food, "badge();") + edited(menu, "row.add(photo(id, \"DishPhoto\", 20f, 20f));",
                "row.add(photo(id, \"DishPhoto\", 24f, 24f));"));
        Screens.C[] photo = new Screens.C[2];
        for (int i = 0; i < 2; i++) {
            photo[i] = new Screens.C(1, "com.example.Food$Cover", "DishPhoto", 0, 0, 90, 120 + 24 * i, "", "",
                    "ffffff", "0,0,0,0", null);
        }
        assertEquals("[Menu.java:10]", places(plain(s, photo[0], photo[1])).toString());
    }

    /// Two sections of a page traded places, and the difference shows one of them as the one put elsewhere.
    @Test
    void sectionsThatTradedPlacesLeadToTheLineThatWasMoved() throws IOException {
        String line = "section(page, tr(\"Tip your courier\"));";
        SourceChanges s = new SourceChanges(null);
        s.parse(head("common/src/main/java/com/example/Checkout.java") + "@@ -9,0 +10 @@\n+" + line
                + "\n@@ -30 +31,0 @@\n-" + line + "\n");
        Screens.C form = Screens.form("com.codename1.ui.Form");
        List<Change> found = FormDiff.compare(
                Screens.model(form, Screens.label(1, 0, "Promo"), Screens.label(1, 40, "Tip your courier")),
                Screens.model(form, Screens.label(1, 0, "Tip your courier"), Screens.label(1, 40, "Promo")),
                "phone-light");
        assertTrue(!found.isEmpty());
        for (Change c : found) {
            assertEquals("[Checkout.java:10]", places(s.explain(c, "com.codename1.ui.Form")).toString(), c.kind);
        }
    }

    private static String added(String file, String line) {
        return head(file) + "@@ -9,0 +10 @@\n+" + line + "\n";
    }

    private static String removed(String file, String line) {
        return head(file) + "@@ -10 +9,0 @@\n-" + line + "\n";
    }

    private static String edited(String file, String was, String now) {
        return head(file) + "@@ -10 +10 @@\n-" + was + "\n+" + now + "\n";
    }

    private static String head(String file) {
        return "diff --git a/" + file + " b/" + file + "\n--- a/" + file + "\n+++ b/" + file + "\n";
    }

    /// A selector can come up twice, and mean one platform only.
    @Test
    void aRuleIsFoundInTheBlockThatWasEdited() {
        String was = "Button, Label {\n  color: red;\n}\n\n@media platform-and {\n  Title { padding: 1mm; }\n}\n"
                + "Title {\n color: blue;\n}\nButton {\n  padding: 1mm;\n}\n";
        List<Css.RuleChange> second = Css.parse(was.replace("  padding: 1mm", "  padding: 5mm"))
                .changesSince(Css.parse(was));
        assertEquals(1, second.size());
        assertEquals(11, second.get(0).rule.line("padding"));
        List<Css.RuleChange> android = Css.parse(was.replace("Title { padding: 1mm", "Title { padding: 7mm"))
                .changesSince(Css.parse(was));
        assertEquals(1, android.size());
        assertEquals("platform-and Title", android.get(0).rule.key());
        assertEquals(6, android.get(0).rule.line("padding"));
    }

    static void commit(File root, String message) throws IOException {
        Proc.git(root, "add", "-A");
        Proc.git(root, "-c", "user.name=test", "-c", "user.email=test@example.com", "commit", "-q", "-m", message);
    }

    static void write(File f, String text) throws IOException {
        Proc.mkdirs(f.getParentFile());
        java.nio.file.Files.write(f.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /// A picture or a font somebody put into the code.
    @Test
    void aStringOfAHundredThousandLettersIsRead(@org.junit.jupiter.api.io.TempDir File root) throws IOException {
        char[] data = new char[200_000];
        java.util.Arrays.fill(data, 'A');
        String code = "class Row {\n    String p = \"" + new String(data) + "\";\n    String s = \"Old \\\"words\";\n}\n";
        // A package can have the name of a directory a build writes to.
        File file = new File(root, "src/main/java/com/example/build/Row.java");
        write(file, code);
        write(new File(root, "build/src/main/java/com/example/Row.java"), code);
        Proc.git(root, "init", "-q", "-b", "main");
        commit(root, "one");
        write(file, code.replace("Old", "New"));
        write(new File(root, "build/src/main/java/com/example/Row.java"), code.replace("Old", "New"));
        assertEquals(java.util.Arrays.asList("src/main/java/com/example/build/Row.java:3",
                "src/main/java/com/example/build/Row.java:3 removed"), causes(SourceChanges.read(root, "HEAD"), change("phone-light", Screens.label(1, 0, "Old \"words"),
                        Screens.label(1, 0, "New \"words"))));
    }

    /// `data:image/png;base64,` has a semicolon in it.
    @Test
    void anEmbeddedPictureIsOneDeclaration() {
        String was = "Logo {\n  background-image: url(data:image/png;base64,AAAA);\n  color: red;\n}\n";
        List<Css.RuleChange> found = Css.parse(was.replace("AAAA", "BBBB")).changesSince(Css.parse(was));
        assertEquals(1, found.size());
        assertEquals("[background-image]", found.get(0).properties.toString());
        assertEquals(1, Css.parse(was.replace("red", "blue")).changesSince(Css.parse(was)).size());
    }
}
