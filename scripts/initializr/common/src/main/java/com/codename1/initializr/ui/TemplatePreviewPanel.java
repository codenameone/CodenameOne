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

import com.codename1.components.ImageViewer;
import com.codename1.initializr.model.ProjectOptions;
import com.codename1.initializr.model.ProjectOptions.PreviewLanguage;
import com.codename1.initializr.model.Template;
import com.codename1.initializr.css.CSSThemeCompiler;
import com.codename1.io.Log;
import com.codename1.io.Properties;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.InterFormContainer;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.LookAndFeel;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.MutableResource;
import com.codename1.ui.util.Resources;

import java.io.InputStream;
import java.util.Hashtable;

import static com.codename1.ui.CN.getResourceAsStream;

public class TemplatePreviewPanel {
    private final Container root;
    private final Container previewHolder;
    private final ImageViewer staticPreview;
    private final Hashtable loadedPreviews = new Hashtable();
    private InterFormContainer liveFormPreview;

    private Template template;
    private ProjectOptions options = ProjectOptions.defaults();
    private Form lastLiveForm;
    private Button lastLiveHelloButton;

    public TemplatePreviewPanel(Template template) {
        this.template = template;

        staticPreview = new ImageViewer();
        previewHolder = new Container(new BorderLayout());
        previewHolder.setUIID("InitializrPreviewHolder");

        root = new Container(new BorderLayout());
        root.setUIID("InitializrCard");
        root.add(BorderLayout.CENTER, previewHolder);
        updateMode();
    }

    public Component getComponent() {
        return root;
    }

    public void setTemplate(Template template) {
        if (this.template == template) {
            return;
        }
        this.template = template;
        updateMode();
    }

    public void setOptions(ProjectOptions options) {
        this.options = options == null ? ProjectOptions.defaults() : options;
        updateMode();
    }

    public void showUpdatedLivePreview() {
        if (template == Template.BAREBONES || template == Template.KOTLIN || template == Template.PYTHON) {
            Form liveForm = createBarebonesPreviewForm(options);
            InterFormContainer next = new InterFormContainer(liveForm);
            next.setUIID("InitializrLiveFrame");
            liveFormPreview = next;
            previewHolder.removeAll();
            previewHolder.add(BorderLayout.CENTER, liveFormPreview);
            previewHolder.revalidate();
        }
    }

    /// Whether the preview last built is right to left: its language's bundle says so.
    private boolean previewRtl;

    private Form createBarebonesPreviewForm(ProjectOptions options) {
        // The direction is the look and feel's, global, and a bundle sets it only when
        // it names one (@rtl): after a Hebrew preview, the English and Python previews
        // and the page's own components came out right to left. A component reads it
        // when it is made, so the preview is built under it and nothing else is.
        LookAndFeel laf = UIManager.getInstance().getLookAndFeel();
        laf.setRTL(false);
        try {
            Form form = buildPreviewForm(options);
            previewRtl = laf.isRTL();
            return form;
        } finally {
            laf.setRTL(false);
        }
    }

    /// The body of the preview's dialog, as `Dialog.show(title, text, "OK", null)` makes it --
    /// translated by the preview's bundle, which stays installed until the next preview -- but
    /// laid out in the preview's direction. The dialog opens when the preview's button is
    /// pressed, after the direction was put back; holding the global flag while a modal
    /// dialog is open would mirror whatever the page builds meanwhile. The title and the one
    /// button are centred, so the direction changes nothing about them.
    TextArea previewDialogBody(String text) {
        TextArea body = new PreviewDialogBody(UIManager.getInstance().localize(text, text), previewRtl);
        body.setUIID("DialogBody");
        body.setEditable(false);
        return body;
    }

    /// A dialog shown with no transition re-reads the direction of every component in it from
    /// the look and feel as it opens (`Component.initLaf`), and by then the look and feel is
    /// left to right again; this body keeps the direction it was made with.
    private static final class PreviewDialogBody extends TextArea {
        private final boolean previewRtl;

        PreviewDialogBody(String text, boolean previewRtl) {
            super(text, 3, 30);
            this.previewRtl = previewRtl;
            setRTL(previewRtl);
        }

        @Override
        protected void initLaf(UIManager uim) {
            super.initLaf(uim);
            setRTL(previewRtl);
        }
    }

    private void showPreviewDialog(String title, String text) {
        Command ok = new Command("OK");
        Dialog.show(title, previewDialogBody(text), ok, new Command[] {ok}, Dialog.getDefaultDialogType(),
                null, 0, null);
    }

    private Form buildPreviewForm(ProjectOptions options) {
        restoreThemeDefaults();
        if (template == Template.PYTHON) {
            return createPythonPreviewForm(options);
        }
        installBundle(options);
        Form form = new Form("Hi World", BoxLayout.y());
        Button helloButton = new Button("Hello World");
        helloButton.setName("previewHelloButton");
        helloButton.setUIID("Button");
        helloButton.addActionListener(e -> showPreviewDialog("Hello Codename One", "Welcome to Codename One"));
        form.add(helloButton);
        // Decorative hamburger on the left of the title bar -- it mimics a side
        // menu in the preview mockup but intentionally does nothing.
        Command mockMenu = form.getToolbar().addMaterialCommandToLeftBar("", FontImage.MATERIAL_MENU, 4, evt -> { });
        Button menuButton = form.getToolbar().findCommandComponent(mockMenu);
        // The app's persistent scrollbar (fadeScrollBarBool=false) is a global
        // constant; the static phone mockup should neither scroll nor show one.
        form.getContentPane().setScrollableY(false);
        form.getContentPane().setScrollVisible(false);
        applyLivePreviewOptions(form, helloButton, menuButton, options);
        applyCustomCssToPreview(form, options.customThemeCss);
        lastLiveForm = form;
        lastLiveHelloButton = helloButton;
        return form;
    }

    /// What the empty Python app shows: the form src/main.py in
    /// python-project.zip builds, with no side menu. Keep the two in step.
    private Form createPythonPreviewForm(ProjectOptions options) {
        UIManager.getInstance().setBundle(null);
        final Form form = new Form("Hello Python", BoxLayout.y());
        final TextField name = new TextField("", "Your name");
        final Label out = new Label("Hello, world!");
        Button greet = new Button("Greet");
        greet.setName("previewHelloButton");
        greet.addActionListener(e -> {
            String typed = name.getText().trim();
            out.setText(typed.length() == 0 ? "Hello, world!" : "Hello, " + typed + "!");
            form.revalidate();
        });
        Button about = new Button("About");
        about.addActionListener(e -> Dialog.show("About", "Written in Python", "OK", null));
        form.add(name);
        form.add(greet);
        form.add(out);
        form.add(about);
        form.getContentPane().setScrollableY(false);
        form.getContentPane().setScrollVisible(false);
        applyLivePreviewOptions(form, greet, null, options);
        about.setUIID(greet.getUIID());
        if (options.themeMode == ProjectOptions.ThemeMode.DARK) {
            out.setUIID("InitializrLiveLabelDark");
            name.setUIID("InitializrLiveTextFieldDark");
        }
        applyCustomCssToPreview(form, options.customThemeCss);
        lastLiveForm = form;
        lastLiveHelloButton = greet;
        return form;
    }

    Form getLastLiveFormForTesting() {
        return lastLiveForm;
    }

    Button getLastLiveHelloButtonForTesting() {
        return lastLiveHelloButton;
    }

    private void installBundle(ProjectOptions options) {
        if (!options.includeLocalizationBundles) {
            UIManager.getInstance().setBundle(null);
            return;
        }
        Hashtable<String, String> bundle = findBundle(options.previewLanguage);
        UIManager.getInstance().setBundle(bundle);
    }

    private Hashtable<String, String> findBundle(PreviewLanguage language) {
        if (language == null) {
            return null;
        }
        Resources resources = Resources.getGlobalResources();
        if (resources != null && language != PreviewLanguage.ENGLISH) {
            try {
                Hashtable<String, String> exact = resources.getL10N("messages", language.bundleSuffix);
                if (exact != null) {
                    return exact;
                }
                int split = language.bundleSuffix.indexOf('_');
                if (split > 0) {
                    Hashtable<String, String> languageOnly = resources.getL10N("messages", language.bundleSuffix.substring(0, split));
                    if (languageOnly != null) {
                        return languageOnly;
                    }
                }
            } catch (RuntimeException err) {
                Log.e(err);
            }
        }

        String[] candidates = language.bundleSuffix.indexOf('_') > 0
                ? new String[]{"/messages_" + language.bundleSuffix + ".properties", "/messages_" + language.bundleSuffix.substring(0, language.bundleSuffix.indexOf('_')) + ".properties", "/messages.properties"}
                : new String[]{"/messages_" + language.bundleSuffix + ".properties", "/messages.properties"};

        for (String path : candidates) {
            Hashtable<String, String> loaded = loadBundleProperties(path);
            if (loaded != null) {
                return loaded;
            }
        }
        return null;
    }

    private Hashtable<String, String> loadBundleProperties(String resourcePath) {
        try (InputStream input = getResourceAsStream(resourcePath)) {
            if (input == null) {
                return null;
            }
            Properties props = new Properties();
            props.load(input);
            Hashtable<String, String> out = new Hashtable<String, String>();
            for (Object key : props.keySet()) {
                String keyString = key.toString();
                out.put(keyString, props.getProperty(keyString));
            }
            return out;
        } catch (Exception err) {
            Log.e(err);
            return null;
        }
    }

    private void applyCustomCssToPreview(Form form, String rawCustomCss) {
        String customCss = normalizeCustomCss(rawCustomCss);
        if (customCss.length() == 0) {
            form.refreshTheme();
            return;
        }
        String wrappedCustomCss = "\n/* Initializr Appended Custom CSS */\n" + customCss + "\n";
        try {
            CSSThemeCompiler compiler = new CSSThemeCompiler();
            MutableResource resource = new MutableResource();
            compiler.compile(wrappedCustomCss, resource, "InitializrLiveThemeCustom");
            Hashtable customTheme = resource.getTheme("InitializrLiveThemeCustom");
            if (customTheme != null && !customTheme.isEmpty()) {
                UIManager.getInstance().addThemeProps(customTheme);
            }
            form.refreshTheme();
        } catch (RuntimeException err) {
            throw new IllegalArgumentException(err.getMessage(), err);
        }
    }

    private String normalizeCustomCss(String css) {
        if (css == null) {
            return "";
        }
        String trimmed = css.trim();
        if (trimmed.length() == 0) {
            return "";
        }
        return com.codename1.initializr.model.GeneratorModel.normalizeCustomCssForCompiler(trimmed);
    }

    private void restoreThemeDefaults() {
        Resources resources = Resources.getGlobalResources();
        if (resources == null) {
            return;
        }
        String[] names = resources.getThemeResourceNames();
        if (names == null || names.length == 0) {
            return;
        }
        UIManager.getInstance().setThemeProps(resources.getTheme(names[0]));
    }

    /// The picture shown for a template that has no live preview: a resource of
    /// its own, read here, when the template is first shown.
    private Image previewImage(Template shown) {
        String name = shown.IMAGE_NAME;
        if (name == null) {
            return null;
        }
        Image loaded = (Image) loadedPreviews.get(name);
        if (loaded == null) {
            InputStream in = getResourceAsStream(name);
            if (in == null) {
                return null;
            }
            try {
                loaded = Image.createImage(in);
                loadedPreviews.put(name, loaded);
            } catch (java.io.IOException unreadable) {
                Log.e(unreadable);
            } finally {
                try {
                    in.close();
                } catch (java.io.IOException ignored) {
                    // Nothing to do about a stream that will not close.
                }
            }
        }
        return loaded;
    }

    private void updateMode() {
        if (template == Template.BAREBONES || template == Template.KOTLIN || template == Template.PYTHON) {
            Form liveForm = createBarebonesPreviewForm(options);
            InterFormContainer next = new InterFormContainer(liveForm);
            next.setUIID("InitializrLiveFrame");
            liveFormPreview = next;
            previewHolder.removeAll();
            previewHolder.add(BorderLayout.CENTER, liveFormPreview);
        } else {
            staticPreview.setImage(previewImage(template));
            previewHolder.removeAll();
            previewHolder.add(BorderLayout.CENTER, staticPreview);
        }
        previewHolder.revalidate();
    }

    private void applyLivePreviewOptions(Form form, Button button, Button menuButton, ProjectOptions options) {
        String mode = options.themeMode == ProjectOptions.ThemeMode.DARK ? "Dark" : "Light";
        String accent = accentName(options.accent);
        boolean clean = options.accent == ProjectOptions.Accent.DEFAULT;

        if ("Light".equals(mode) && clean) {
            form.getContentPane().setUIID("Container");
            form.getToolbar().setUIID("Toolbar");
            form.getToolbar().getTitleComponent().setUIID("Title");
            if (menuButton != null) {
                menuButton.setUIID("Command");
            }
            button.setUIID("Button");
            return;
        }

        if ("Dark".equals(mode)) {
            form.getContentPane().setUIID("InitializrLiveContentDark");
            form.getToolbar().setUIID("InitializrLiveToolbarDark");
            form.getToolbar().getTitleComponent().setUIID("InitializrLiveTitleDark");
            if (menuButton != null) {
                menuButton.setUIID("InitializrLiveMenuDark");
            }
            if (clean) {
                button.setUIID("InitializrLiveButtonDarkClean");
                return;
            }
        } else {
            form.getContentPane().setUIID("Container");
            form.getToolbar().setUIID("Toolbar");
            form.getToolbar().getTitleComponent().setUIID("Title");
            if (menuButton != null) {
                menuButton.setUIID("Command");
            }
        }

        String shape = options.roundedButtons ? "Round" : "Square";
        button.setUIID("InitializrLiveButton" + mode + accent + shape);
    }

    private static String accentName(ProjectOptions.Accent accent) {
        if (accent == ProjectOptions.Accent.DEFAULT) {
            return "Clean";
        }
        if (accent == ProjectOptions.Accent.BLUE) {
            return "Blue";
        }
        if (accent == ProjectOptions.Accent.ORANGE) {
            return "Orange";
        }
        return "Teal";
    }
}
