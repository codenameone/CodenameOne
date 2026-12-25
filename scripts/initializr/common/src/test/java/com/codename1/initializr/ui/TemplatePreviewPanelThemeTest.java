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
package com.codename1.initializr.ui;

import com.codename1.initializr.model.ProjectOptions;
import com.codename1.initializr.model.Template;
import com.codename1.testing.AbstractTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import net.sf.zipme.ZipEntry;
import net.sf.zipme.ZipInputStream;

public class TemplatePreviewPanelThemeTest extends AbstractTest {

    @Override
    public boolean shouldExecuteOnEDT() {
        return true;
    }

    @Override
    public boolean runTest() throws Exception {
        validateModeAndAccentUiidUpdates();
        validateThemeTogglesStillApplyWithCustomCss();
        validateRepeatedCustomCssEditsDoNotBreakToggles();
        validateRecoveryAfterInvalidIntermediateCss();
        validatePythonPreviewIsMainPy();
        validateRightToLeftStaysInItsPreview();
        return true;
    }

    /// A right-to-left preview language mirrors that preview and nothing else: not the
    /// English or Python preview after it, and not the page's own components.
    private void validateRightToLeftStaysInItsPreview() {
        TemplatePreviewPanel panel = new TemplatePreviewPanel(Template.BAREBONES);
        panel.setOptions(inLanguage(ProjectOptions.PreviewLanguage.HEBREW));
        assertTrue(panel.getLastLiveFormForTesting().getContentPane().isRTL(), "a Hebrew preview is right to left");
        assertFalse(new Label("page").isRTL(), "the page itself stays left to right after a Hebrew preview");
        // Its button's dialog opens later, once the direction is the page's again, and a dialog
        // shown with no transition reads the direction of everything in it afresh as it opens.
        TextArea body = panel.previewDialogBody("x");
        assertTrue(body.isRTL(), "a Hebrew preview's dialog is right to left");
        Form host = new Form("host", new BorderLayout());
        host.show();
        Dialog dialog = new Dialog("t", new BorderLayout());
        dialog.add(BorderLayout.CENTER, body);
        dialog.showModeless();
        try {
            assertTrue(body.isRTL(), "a Hebrew preview's dialog is still right to left once it is open");
        } finally {
            dialog.dispose();
        }
        assertFalse("Welcome to Codename One".equals(panel.previewDialogBody("Welcome to Codename One").getText()),
                "a Hebrew preview's dialog is in Hebrew");

        panel.setOptions(inLanguage(ProjectOptions.PreviewLanguage.ENGLISH));
        assertFalse(panel.getLastLiveFormForTesting().getContentPane().isRTL(), "English after Hebrew is left to right");
        assertFalse(panel.previewDialogBody("x").isRTL(), "English after Hebrew has a left to right dialog");
        assertEqual("Welcome to Codename One", panel.previewDialogBody("Welcome to Codename One").getText(),
                "English after Hebrew has an English dialog");

        panel.setOptions(inLanguage(ProjectOptions.PreviewLanguage.ARABIC));
        panel.setTemplate(Template.PYTHON);
        assertFalse(panel.getLastLiveFormForTesting().getContentPane().isRTL(),
                "the Python preview, which is English only, is left to right after Arabic");
    }

    private static ProjectOptions inLanguage(ProjectOptions.PreviewLanguage language) {
        return new ProjectOptions(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.DEFAULT, true, true,
                language, ProjectOptions.JavaVersion.JAVA_17);
    }

    /// The empty Python app previews its own main.py, not the Java app's form. The preview is
    /// Java written to look like that file, so every text it shows is held to the main.py the
    /// download ships (python-project.zip, which sync-initializr-python.py holds to `cn1 new`).
    private void validatePythonPreviewIsMainPy() throws Exception {
        TemplatePreviewPanel panel = new TemplatePreviewPanel(Template.PYTHON);
        panel.setOptions(ProjectOptions.defaults());
        Form form = panel.getLastLiveFormForTesting();
        assertNotNull(form, "Python has a live preview");
        assertEqual("Greet", panel.getLastLiveHelloButtonForTesting().getText(), "main.py's first button");
        String mainPy = shippedMainPy();
        assertQuoted(mainPy, form.getTitle(), "the form title");
        int buttons = 0;
        Container content = form.getContentPane();
        assertEqual(4, content.getComponentCount(), "name field, Greet, greeting and About");
        for (int i = 0; i < content.getComponentCount(); i++) {
            Component c = content.getComponentAt(i);
            if (c instanceof TextField) {
                assertQuoted(mainPy, ((TextField) c).getHint(), "the name field's hint");
            } else if (c instanceof Button) {
                buttons++;
                assertQuoted(mainPy, ((Button) c).getText(), "a button");
            } else if (c instanceof Label) {
                assertQuoted(mainPy, ((Label) c).getText(), "the greeting");
            }
        }
        assertEqual(count(mainPy, "Button(\""), buttons, "as many buttons as main.py makes");
    }

    private void assertQuoted(String mainPy, String text, String what) {
        assertTrue(mainPy.indexOf("\"" + text + "\"") >= 0, what + " \"" + text + "\" is not in the shipped main.py");
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            n++;
        }
        return n;
    }

    private String shippedMainPy() throws Exception {
        InputStream in = CN.getResourceAsStream("/python-project.zip");
        assertNotNull(in, "python-project.zip is a resource of the app");
        try (ZipInputStream zip = new ZipInputStream(in)) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if ("src/main.py.txt".equals(e.getName())) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    for (int n = zip.read(buffer); n > 0; n = zip.read(buffer)) {
                        out.write(buffer, 0, n);
                    }
                    return new String(out.toByteArray(), "UTF-8");
                }
            }
        }
        fail("python-project.zip has no src/main.py.txt");
        return null;
    }

    private void validateModeAndAccentUiidUpdates() {
        TemplatePreviewPanel panel = new TemplatePreviewPanel(Template.BAREBONES);

        panel.setOptions(options(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.TEAL, true, null));
        Button firstButton = panel.getLastLiveHelloButtonForTesting();
        Form firstForm = panel.getLastLiveFormForTesting();
        assertNotNull(firstButton, "Preview should include a hello button");
        assertNotNull(firstForm, "Preview should include a form");
        assertEqual("InitializrLiveButtonLightTealRound", firstButton.getUIID(), "Light/Teal/Rounded should map to expected UIID");
        assertEqual("Container", firstForm.getContentPane().getUIID(), "Light mode should use container content UIID");

        panel.setOptions(options(ProjectOptions.ThemeMode.DARK, ProjectOptions.Accent.ORANGE, false, null));
        Button secondButton = panel.getLastLiveHelloButtonForTesting();
        Form secondForm = panel.getLastLiveFormForTesting();
        assertEqual("InitializrLiveButtonDarkOrangeSquare", secondButton.getUIID(), "Dark/Orange/Square should map to expected UIID");
        assertEqual("InitializrLiveContentDark", secondForm.getContentPane().getUIID(), "Dark mode should use dark content UIID");
        assertNotEqual(firstButton.getUIID(), secondButton.getUIID(), "Toggling options should change button UIID");
    }

    private void validateThemeTogglesStillApplyWithCustomCss() {
        TemplatePreviewPanel panel = new TemplatePreviewPanel(Template.BAREBONES);
        String customCss = "Button { border-radius: 0; }";

        panel.setOptions(options(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.BLUE, false, customCss));
        Button blueButton = panel.getLastLiveHelloButtonForTesting();
        int blueBg = blueButton.getUnselectedStyle().getBgColor();
        assertEqual("InitializrLiveButtonLightBlueSquare", blueButton.getUIID(), "Custom CSS should not replace computed UIID");

        panel.setOptions(options(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.ORANGE, false, customCss));
        Button orangeButton = panel.getLastLiveHelloButtonForTesting();
        int orangeBg = orangeButton.getUnselectedStyle().getBgColor();
        assertEqual("InitializrLiveButtonLightOrangeSquare", orangeButton.getUIID(), "Accent toggle should continue to update UIID with custom CSS");
        assertNotEqual(blueBg, orangeBg, "Accent toggles should still change applied button colors with custom CSS");
    }

    private ProjectOptions options(ProjectOptions.ThemeMode mode, ProjectOptions.Accent accent, boolean rounded, String customCss) {
        return new ProjectOptions(
                mode,
                accent,
                rounded,
                true,
                ProjectOptions.PreviewLanguage.ENGLISH,
                ProjectOptions.JavaVersion.JAVA_8,
                customCss
        );
    }

    private void validateRepeatedCustomCssEditsDoNotBreakToggles() {
        TemplatePreviewPanel panel = new TemplatePreviewPanel(Template.BAREBONES);

        panel.setOptions(options(ProjectOptions.ThemeMode.DARK, ProjectOptions.Accent.DEFAULT, true,
                "Button { color: pink; }"));
        Button pinkButton = panel.getLastLiveHelloButtonForTesting();
        assertEqual(0xffc0cb, pinkButton.getUnselectedStyle().getFgColor(),
                "First custom CSS edit should apply pink color");

        panel.setOptions(options(ProjectOptions.ThemeMode.DARK, ProjectOptions.Accent.DEFAULT, true,
                "Button { color: orange; }"));
        Button orangeButton = panel.getLastLiveHelloButtonForTesting();
        assertEqual(0xffa500, orangeButton.getUnselectedStyle().getFgColor(),
                "Second custom CSS edit should replace previous color");
        assertEqual("InitializrLiveButtonDarkClean", orangeButton.getUIID(),
                "Dark clean UIID should remain stable after repeated custom CSS edits");

        panel.setOptions(options(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.TEAL, true,
                "Button { color: orange; }"));
        Button lightTealButton = panel.getLastLiveHelloButtonForTesting();
        assertEqual("InitializrLiveButtonLightTealRound", lightTealButton.getUIID(),
                "Theme toggles should keep updating UIID after repeated CSS edits");
        assertEqual(0xffa500, lightTealButton.getUnselectedStyle().getFgColor(),
                "Updated custom CSS should persist across theme toggles");

        panel.setOptions(options(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.TEAL, true, ""));
        Button clearedCssButton = panel.getLastLiveHelloButtonForTesting();
        assertNotEqual(0xffa500, clearedCssButton.getUnselectedStyle().getFgColor(),
                "Clearing custom CSS should remove previous custom fgColor");
    }

    private void validateRecoveryAfterInvalidIntermediateCss() {
        TemplatePreviewPanel panel = new TemplatePreviewPanel(Template.BAREBONES);

        panel.setOptions(options(ProjectOptions.ThemeMode.DARK, ProjectOptions.Accent.DEFAULT, true,
                "Button { color: pink; }"));
        Button pinkButton = panel.getLastLiveHelloButtonForTesting();
        assertEqual(0xffc0cb, pinkButton.getUnselectedStyle().getFgColor(),
                "Known-good CSS should apply before invalid intermediate edit");

        try {
            panel.setOptions(options(ProjectOptions.ThemeMode.DARK, ProjectOptions.Accent.DEFAULT, true,
                    "Button { color: pink;"));
            fail("Invalid custom CSS should fail fast");
        } catch (IllegalArgumentException expected) {
            // expected
        }

        panel.setOptions(options(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.ORANGE, true,
                "Button { color: orange; }"));
        Button recoveredButton = panel.getLastLiveHelloButtonForTesting();
        assertEqual("InitializrLiveButtonLightOrangeRound", recoveredButton.getUIID(),
                "Preview should recover after invalid intermediate CSS edit");
        assertEqual(0xffa500, recoveredButton.getUnselectedStyle().getFgColor(),
                "Recovered valid CSS should apply after invalid edit");
    }
}
