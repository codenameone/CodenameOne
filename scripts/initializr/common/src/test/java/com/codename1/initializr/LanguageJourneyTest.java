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
package com.codename1.initializr;

import com.codename1.components.SpanLabel;
import com.codename1.initializr.model.GeneratorModel;
import com.codename1.initializr.model.ProjectNames;
import com.codename1.initializr.model.Template;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;

/// The language and starting-point journey: switching languages keeps the chosen
/// complete app where the new language has it, and every complete app has a
/// title and a description to show on its card.
public class LanguageJourneyTest extends AbstractTest {

    @Override
    public boolean shouldExecuteOnEDT() {
        return true;
    }

    @Override
    public boolean runTest() throws Exception {
        Display.getInstance().setDarkMode(Boolean.FALSE);
        Initializr app = new Initializr();
        app.runApp();
        assertEqual(Template.BAREBONES, app.selectedTemplate(), "a new page starts from the empty Java app");

        // A resize rebuilds the cards. A keyboard user on one -- not the chosen one --
        // stays on it; the card itself holds focus, since its title is its lead.
        Form page = Initializr.lastBuiltForm;
        Container before = app.cardOf(Template.WAYLINE);
        page.setFocused(before);
        assertTrue(page.getFocused() == before, "the card itself takes focus");
        app.rebuildStartingPoints();
        Container after = app.cardOf(Template.WAYLINE);
        assertTrue(after != null && after != before, "the cards were rebuilt");
        assertTrue(page.getFocused() == after, "focus moves to the rebuilt card");

        app.chooseLanguage(Initializr.KOTLIN);
        assertEqual(Template.KOTLIN, app.selectedTemplate(), "Kotlin starts from its empty app");

        assertTrue(app.canGenerate(), "Kotlin's empty app can be generated");

        assertTrue(app.isBuildStepShown(), "Kotlin has a Build step");

        app.chooseLanguage(Initializr.PYTHON);
        assertEqual(Template.PYTHON, app.selectedTemplate(), "Python starts from its empty app");
        assertTrue(app.canGenerate(), "Python's empty app can be generated");
        assertFalse(app.isBuildStepShown(), "Python's empty app has no Build step: cn1 builds it");
        assertNotNull(findLabel(Display.getInstance().getCurrent(), "pip install codenameone"),
                "the Start step says how a Python project is run");
        // The Python editions ship with their Java templates: in Python every demo the
        // Java page lists is there, and none is greyed out.
        for (Template template : Template.values()) {
            if (template.isPythonEdition() && GeneratorModel.isTemplateOffered(template.base())) {
                assertTrue(GeneratorModel.isTemplateOffered(template), template + " is offered with " + template.base());
                Container card = app.cardOf(template);
                assertTrue(card != null && card.isEnabled(), template + " has a card that can be chosen");
            }
        }

        app.chooseLanguage(Initializr.JAVA);
        assertTrue(app.canGenerate(), "back in Java, Generate is enabled again");
        app.selectTemplate(Template.BASTION);
        app.chooseLanguage(Initializr.PYTHON);
        Template edition = Initializr.pythonEdition(Template.BASTION);
        assertEqual(edition, app.selectedTemplate(), "Python keeps the banking app, in its Python edition");
        assertTrue(app.canGenerate(), "the banking app's Python edition can be generated");
        assertFalse(app.isBuildStepShown(), "a Python edition has no Build step either");
        assertNotNull(findLabel(Display.getInstance().getCurrent(), "cn1 run in server/"),
                "the Start step says how the edition is run");
        // A colour chip shows its colour: the swatch was once painted through a second
        // Graphics and came out white, invisible on an unselected chip.
        Component teal = findLabel(Display.getInstance().getCurrent(), "Teal");
        assertTrue(teal instanceof Label && ((Label) teal).getIcon() != null, "the Teal chip has a swatch");
        Image swatch = ((Label) teal).getIcon();
        int[] pixels = swatch.getRGB();
        int middle = pixels[(swatch.getHeight() / 2) * swatch.getWidth() + swatch.getWidth() / 2];
        // Opaque, and teal: the colour bits alone, so a port's pixel format cannot fail it.
        assertTrue((middle >>> 24) > 0, "the Teal swatch is painted, not transparent");
        assertEqual(Integer.toHexString(0x0f766e), Integer.toHexString(middle & 0xffffff), "the Teal swatch is teal");
        app.chooseLanguage(Initializr.JAVA);
        assertEqual(Template.BASTION, app.selectedTemplate(), "and Java maps the edition back to the Java app");
        assertTrue(app.isBuildStepShown(), "back in Java, the Build step returns");

        // Selected directly, as its card does: the mapping back to Java runs whatever
        // release the page is pinned to.
        app.selectTemplate(Template.BASTION_PYTHON);
        app.chooseLanguage(Initializr.JAVA);
        assertEqual(Template.BASTION, app.selectedTemplate(), "Java maps a Python edition back to its Java app");

        app.chooseLanguage(Initializr.JAVA);
        app.selectTemplate(Template.WAYLINE);
        app.chooseLanguage(Initializr.PYTHON);
        assertEqual(Template.PYTHON, app.selectedTemplate(), "an app with no Python edition falls back to empty");

        for (Template t : Template.values()) {
            if (t.isFullStack()) {
                assertTrue(Initializr.templateDescription(t).length() > 0, t + " has a description");
                assertTrue(Initializr.summaryLine(t, com.codename1.initializr.model.IDE.INTELLIJ,
                        com.codename1.initializr.model.ProjectOptions.defaults().forFullStack())
                        .indexOf(Initializr.templateTitle(t)) >= 0, t + " is named in the summary");
                assertTrue(Initializr.buildNote(t, false).indexOf("run-server") >= 0, t + " says how to run it");
            }
            if (t.isPythonEdition()) {
                assertTrue(Initializr.buildNote(t, false).indexOf("python-backend") >= 0, t + " names its Python server");
                // From GeneratorModel.PIP_EDITIONS_SINCE the edition is a pip project, run with cn1.
                String pipNote = Initializr.buildNote(t, true);
                assertTrue(pipNote.indexOf(GeneratorModel.PIP_EDITION_INSTALL) >= 0
                                && pipNote.indexOf("cn1 run in server/") >= 0,
                        t + "'s pip note says how to run the app and the server: " + pipNote);
                assertTrue(pipNote.indexOf("python-backend") < 0 && pipNote.indexOf("run-server") < 0
                        && pipNote.indexOf("common/src") < 0 && pipNote.indexOf("Maven") < 0,
                        t + "'s pip note names nothing of the Maven layout: " + pipNote);
                String pipSummary = Initializr.summaryLine(t, com.codename1.initializr.model.IDE.ECLIPSE,
                        com.codename1.initializr.model.ProjectOptions.defaults().forFullStack(), true);
                assertTrue(pipSummary.indexOf("cn1") >= 0 && pipSummary.indexOf("Maven") < 0,
                        t + "'s pip summary: " + pipSummary);
                assertTrue(Initializr.summaryLine(t, com.codename1.initializr.model.IDE.ECLIPSE,
                        com.codename1.initializr.model.ProjectOptions.defaults().forFullStack(), false)
                        .indexOf("Maven") >= 0, t + "'s Maven summary names Maven");
                // No Build step to pick an IDE in, so a stale Java-mode choice must not leak in.
                assertEqual(com.codename1.initializr.model.IDE.VS_CODE,
                        Initializr.ideFor(t, com.codename1.initializr.model.IDE.ECLIPSE), t + " is set up for VS Code");
                String summary = Initializr.summaryLine(t, com.codename1.initializr.model.IDE.ECLIPSE,
                        com.codename1.initializr.model.ProjectOptions.defaults().forFullStack());
                assertTrue(summary.indexOf("Eclipse") < 0 && summary.indexOf("VS Code") < 0,
                        t + "'s summary names no IDE: " + summary);
            } else {
                assertEqual(com.codename1.initializr.model.IDE.ECLIPSE,
                        Initializr.ideFor(t, com.codename1.initializr.model.IDE.ECLIPSE), t + " keeps the chosen IDE");
            }
        }

        // The main class is a Java class in every language, a Python project's included, so
        // a reserved word is refused there and in any part of the package.
        TextField mainClass = (TextField) find(Display.getInstance().getCurrent(), "Main Class Name");
        TextField packageName = (TextField) find(Display.getInstance().getCurrent(), "Package Name");
        assertNotNull(mainClass, "the main class field");
        assertNotNull(packageName, "the package field");
        mainClass.setText("class");
        assertNotNull(findLabel(Display.getInstance().getCurrent(), "cannot be class: Java reserves"),
                "a reserved word is named as the reason");
        mainClass.setText("MyAppName");
        assertTrue(findLabel(Display.getInstance().getCurrent(), "reserves that name") == null,
                "a valid name clears the reason");
        assertTrue(ProjectNames.isJavaReservedWord("int") && !ProjectNames.isJavaReservedWord("Int"),
                "only the exact word is reserved");
        mainClass.setText("record");
        assertNotNull(findLabel(Display.getInstance().getCurrent(), "cannot be record: Java reserves"),
                "a name Java refuses for a type is refused for the main class");
        mainClass.setText("MyAppName");

        // A Kotlin project writes both names into a .kt file, so Kotlin's own keywords are
        // refused while Kotlin is chosen, and only then.
        mainClass.setText("val");
        packageName.setText("com.fun.app");
        assertTrue(findLabel(Display.getInstance().getCurrent(), "reserves that name") == null,
                "Kotlin's keywords are ordinary names in a Java project");
        app.chooseLanguage(Initializr.KOTLIN);
        assertNotNull(findLabel(Display.getInstance().getCurrent(), "cannot be val: Kotlin reserves"),
                "a Kotlin keyword is refused as a Kotlin project's main class");
        assertNotNull(findLabel(Display.getInstance().getCurrent(), "Package cannot use fun: Kotlin reserves"),
                "a Kotlin keyword is refused in a Kotlin project's package");
        app.chooseLanguage(Initializr.JAVA);
        assertTrue(findLabel(Display.getInstance().getCurrent(), "reserves that name") == null,
                "leaving Kotlin clears the reasons");
        packageName.setText("com.example.myapp");
        mainClass.setText("MyAppName");

        // An empty field says nothing while the form is filled in; Generate names it, and
        // it stays named until it is filled, whatever else is typed meanwhile.
        mainClass.setText("");
        assertTrue(findLabel(Display.getInstance().getCurrent(), "Enter a main class name") == null,
                "an empty field is not named before Generate is pressed");
        Button generate = findButton(Display.getInstance().getCurrent(), "Generate Project");
        assertNotNull(generate, "the Generate button");
        generate.pressed();
        generate.released();
        assertNotNull(findLabel(Display.getInstance().getCurrent(), "Enter a main class name"),
                "Generate names the empty field");
        packageName.setText("com.example.other");
        assertNotNull(findLabel(Display.getInstance().getCurrent(), "Enter a main class name"),
                "typing in another field keeps the empty one named");
        mainClass.setText("MyAppName");
        assertTrue(findLabel(Display.getInstance().getCurrent(), "Enter a main class name") == null,
                "filling the field clears its reason");
        packageName.setText("com.example.myapp");
        return true;
    }

    private static Button findButton(Container parent, String text) {
        for (int i = 0; i < parent.getComponentCount(); i++) {
            Component c = parent.getComponentAt(i);
            if (c instanceof Button && text.equals(((Button) c).getText())) {
                return (Button) c;
            }
            if (c instanceof Container) {
                Button inner = findButton((Container) c, text);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    private static Component find(Container parent, String hint) {
        for (int i = 0; i < parent.getComponentCount(); i++) {
            Component c = parent.getComponentAt(i);
            if (c instanceof TextField && hint.equals(((TextField) c).getHint())) {
                return c;
            }
            if (c instanceof Container) {
                Component inner = find((Container) c, hint);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    /// A visible Label or SpanLabel whose text contains `text`.
    private static Component findLabel(Container parent, String text) {
        for (int i = 0; i < parent.getComponentCount(); i++) {
            Component c = parent.getComponentAt(i);
            String t = c instanceof Label ? ((Label) c).getText() : c instanceof SpanLabel ? ((SpanLabel) c).getText() : null;
            if (t != null && t.indexOf(text) >= 0 && c.isVisible() && !c.isHidden()) {
                return c;
            }
            if (c instanceof Container) {
                Component inner = findLabel((Container) c, text);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

}
