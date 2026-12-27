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

import static com.codename1.ui.CN.*;

import com.codename1.components.InteractionDialog;
import com.codename1.components.SpanLabel;
import com.codename1.components.ToastBar;
import com.codename1.initializr.model.GeneratorModel;
import com.codename1.initializr.model.IDE;
import com.codename1.initializr.model.ProjectNames;
import com.codename1.initializr.model.ProjectOptions;
import com.codename1.initializr.model.Template;
import com.codename1.initializr.ui.AppIcon;
import com.codename1.initializr.ui.TemplatePreviewPanel;
import com.codename1.system.Lifecycle;
import com.codename1.system.NativeLookup;
import com.codename1.ui.Button;
import com.codename1.ui.ButtonGroup;
import com.codename1.ui.CheckBox;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.RadioButton;
import com.codename1.ui.TextField;
import com.codename1.ui.Toolbar;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.UITimer;

public class Initializr extends Lifecycle {
    private boolean darkMode;

    /** Rebuilds the live preview (and summary) for the current options. Held so a
     *  later light/dark toggle can re-theme the preview, not just the chrome. */
    private Runnable uiRefresh;

    /** Most recently built form. Exposed only so render/mockup tests can capture
     *  the exact form they triggered (the simulator's app-under-test lifecycle
     *  keeps an earlier form "current", so getCurrent() is not reliable in-test). */
    static Form lastBuiltForm;

    /** The primary "Generate Project" button, enabled only for a template the
     *  pinned release can build. */
    private Button generateButton;
    /// The Build step, which a Python project does without.
    private Container buildStep;

    // UIIDs that have a "...Dark" variant in theme.css. Used to re-skin the whole
    // tree when the host website / system switches between light and dark.
    private static final String[] THEMEABLE = {
            "InitializrForm", "InitializrRoot", "InitializrColumn", "InitializrTopbar", "InitializrSecondaryButton",
            "InitializrWordmark", "InitializrHero", "InitializrHeroTitle", "InitializrHeroSubtitle",
            "InitializrPanel", "InitializrPanelHeader", "InitializrPanelTitle",
            "InitializrPanelChevron", "InitializrPanelBody", "InitializrStepNumber",
            "InitializrFieldLabel", "InitializrField", "InitializrFieldHint",
            "InitializrChoicesGrid", "InitializrChoice", "InitializrSummary", "InitializrTip",
            "InitializrValidationError", "InitializrHelpButton", "InitializrGenerateBar",
            "InitializrGenerateInfo", "InitializrPrimaryButton", "InitializrPreviewWrap",
            "InitializrPreviewTitle", "InitializrLiveDot", "InitializrCard", "InitializrPreviewHolder",
            "InitializrSummaryText", "InitializrPhoneStage", "InitializrLiveFrame", "InitializrStep",
            "InitializrAside", "InitializrTemplateCard", "InitializrTemplateCardSelected",
            "InitializrTemplateCardDisabled", "InitializrCardIcon", "InitializrCardTitle", "InitializrCardText",
            "InitializrCardTitleMuted", "InitializrCardTextMuted"
    };

    /** The post-download "next steps" panel at the top of the column, or null
     *  when it is not showing. Held so a second download replaces it. */
    private Container nextStepsPanel;

    /// The languages a project can be written in. Each offers its own starting
    /// points: Java every complete app, Python the ones with a Python edition, and
    /// Kotlin the empty app only.
    static final int JAVA = 0;
    static final int KOTLIN = 1;
    static final int PYTHON = 2;
    private static final String[] LANGUAGES = {"Java", "Kotlin", "Python"};

    private int language = JAVA;
    private Template selected = Template.BAREBONES;

    /// The starting points of the current language, rebuilt when it changes.
    private Container startingPoints;

    /// One card per starting point on show; the template is its client property.
    private final java.util.List<Container> cards = new java.util.ArrayList<Container>();

    /// Whether the page has room for the preview beside the form.
    private boolean wide;
    /// Set by the first press of Generate or Open in browser: an empty field is named from then on.
    private boolean submitAttempted;

    /// The columns the card grids were last built with, so a resize that changes
    /// them rebuilds the cards even when the page stays wide or narrow.
    private int cardColumns;

    /// The Java version toggle, laid out again with the cards.
    private Container javaSelector;

    /// The Java, Kotlin and Python toggles, kept in step with [#chooseLanguage(int)].
    private final RadioButton[] languageButtons = new RadioButton[LANGUAGES.length];

    private static final String CARD_TEMPLATE = "initializr.template";
    private static final String CARD_ENABLED = "initializr.enabled";

    @Override
    public void runApp() {
        setProperty("platformHint.javascript.beforeUnloadMessage", null);
        Boolean systemDarkMode = Display.getInstance().isDarkMode();
        darkMode = systemDarkMode != null && systemDarkMode.booleanValue();
        language = JAVA;
        selected = Template.BAREBONES;
        cards.clear();

        final Form form = new Form("", new BorderLayout());
        form.setUIID("InitializrForm");
        Toolbar topbar = form.getToolbar();
        topbar.setUIID("InitializrTopbar");
        topbar.setTitleCentered(false);
        Label wordmark = new Label("Initializr");
        wordmark.setUIID("InitializrWordmark");
        topbar.setTitleComponent(wordmark);

        final TextField appNameField = new TextField("MyAppName", "Main Class Name");
        final TextField packageField = new TextField("com.example.myapp", "Package Name");
        // Wrapping, not truncated: on a phone the end of a reason, which names the
        // language that refuses the word, was cut off.
        final SpanLabel appNameError = new SpanLabel("");
        final SpanLabel packageError = new SpanLabel("");
        final IDE[] selectedIde = new IDE[]{IDE.INTELLIJ};
        final boolean[] includeLocalizationBundles = new boolean[]{false};
        final ProjectOptions.PreviewLanguage[] previewLanguage = new ProjectOptions.PreviewLanguage[]{ProjectOptions.PreviewLanguage.ENGLISH};
        final ProjectOptions.JavaVersion[] javaVersion = new ProjectOptions.JavaVersion[]{ProjectOptions.JavaVersion.JAVA_17};
        final ProjectOptions.BuildTool[] buildTool = new ProjectOptions.BuildTool[]{ProjectOptions.BuildTool.MAVEN};
        final ProjectOptions.ProjectType[] projectType = new ProjectOptions.ProjectType[]{ProjectOptions.ProjectType.APP};
        final boolean[] allPlatformModules = new boolean[]{false};
        // The colour scheme of a full-stack template: {0xRRGGBB, or -1 for its own}.
        final int[] brandColor = new int[]{-1};
        final boolean[] roundedCorners = new boolean[]{true};
        final Label lookIcon = new Label();
        // {Java 17, Java 8}: the build panel disables Java 8 while Gradle is selected.
        final RadioButton[] javaButtons = new RadioButton[2];
        final TemplatePreviewPanel previewPanel = new TemplatePreviewPanel(selected);
        final Label previewTitle = new Label("Live preview");
        final SpanLabel languageNote = tip("");
        final SpanLabel buildNote = tip("");
        // How a Python project is run, under its cards: it has no Build step to say it in.
        final SpanLabel startNote = tip("");

        appNameField.setUIID("InitializrField");
        packageField.setUIID("InitializrField");
        appNameError.setTextUIID("InitializrValidationError");
        packageError.setTextUIID("InitializrValidationError");
        show(appNameError, false);
        show(packageError, false);

        // What Generate produces, on a wide page; a phone shows the steps' own
        // choices and keeps the bar to its buttons (see arrange below).
        final SpanLabel bundleInfo = new SpanLabel("MyAppName.zip");
        bundleInfo.setUIID("InitializrGenerateInfo");
        bundleInfo.setTextUIID("InitializrGenerateInfo");

        // Built below, shown or hidden by refresh as the starting point allows.
        final Container[] blocks = new Container[6];
        final int bIde = 0;
        final int bBuild = 1;
        final int bJava = 2;
        final int bLocale = 3;
        final int bLook = 4;
        final int bBuildStep = 5;

        // Zero install: open the same app in the browser IDE, where it runs at once
        // and can be sent to the cloud. The IDE creates it from its own template
        // with this name, package, kind and build tool (or reopens the project it
        // already has with this package). It creates Java and Kotlin projects only.
        final Button browserButton = new Button("Open in browser");
        browserButton.setUIID("InitializrSecondaryButton");
        FontImage.setMaterialIcon(browserButton, FontImage.MATERIAL_OPEN_IN_BROWSER);
        browserButton.putClientProperty(MATERIAL_ICON, Character.valueOf(FontImage.MATERIAL_OPEN_IN_BROWSER));

        final Runnable refresh = new Runnable() {
            public void run() {
                Template template = selected;
                ProjectOptions options = currentOptions(includeLocalizationBundles, previewLanguage, javaVersion)
                        .withBuild(buildTool[0], projectType[0])
                        .withPlatformModules(allPlatformModules[0]);
                boolean fullStack = template.isFullStack();
                // A Python project has no Build step. The empty app is cn1 new's, with no
                // build tool, Java level, IDE import or bundles to choose; a Python edition
                // is a full-stack template, which settles all of those itself, and its IDE
                // is the one ideFor picks rather than a choice the step would have to show.
                boolean emptyPython = template.isPython();
                boolean python = emptyPython || template.isPythonEdition();
                if (fullStack) {
                    options = options.forFullStack().withScheme(brandColor[0], roundedCorners[0]);
                }
                // A full-stack template is one build, one project type and one Java
                // level, so those blocks have nothing to ask; it has a look instead.
                boolean buildChoices = GeneratorModel.isGradleOffered() || GeneratorModel.isMavenLayoutChoiceOffered();
                show(blocks[bBuildStep], !python);
                show(blocks[bIde], !python);
                show(blocks[bBuild], !fullStack && !python && buildChoices);
                show(blocks[bJava], !fullStack && !python);
                show(blocks[bLocale], !fullStack && !python);
                show(blocks[bLook], fullStack && template.hasColorScheme());
                // The browser IDE would open a Java project for either kind of Python.
                show(browserButton, !python);
                String note = buildNote(template);
                buildNote.setText(python ? "" : note);
                show(buildNote, !python && note.length() > 0);
                startNote.setText(python ? note : "");
                show(startNote, python && note.length() > 0);
                languageNote.setText(languageNote(language));

                if (ownScheme[0] != null) {
                    ownScheme[0].setIcon(swatch(GeneratorModel.brandOf(template)));
                }
                lookIcon.setIcon(AppIcon.create(appNameField.getText(),
                        schemeColor(brandColor[0], template), convertToPixels(12)));
                previewPanel.setTemplate(template);
                previewPanel.setOptions(options);
                previewTitle.setText(fullStack ? "Preview: " + templateTitle(template) : "Live preview");

                String appName = appNameField.getText() == null ? "" : appNameField.getText().trim();
                // The name the download is saved under (GeneratorModel lower-cases it).
                bundleInfo.setText(toLowerCaseAscii(appName.length() == 0 ? "App" : appName) + ".zip: "
                        + summaryLine(template, ideFor(template, selectedIde[0]), options));
                show(bundleInfo, wide);
                updateValidationErrorLabels(appNameField, packageField, appNameError, packageError);
                form.revalidate();
            }
        };
        uiRefresh = refresh;

        // ----- the form, one numbered step per card -----
        Container languageGrid = new Container(new GridLayout(1, LANGUAGES.length));
        languageGrid.setUIID("InitializrChoicesGrid");
        ButtonGroup languageGroup = new ButtonGroup();
        for (int i = 0; i < LANGUAGES.length; i++) {
            final int lang = i;
            final RadioButton button = choice(LANGUAGES[i]);
            languageButtons[i] = button;
            languageGroup.add(button);
            languageGrid.add(button);
            button.setSelected(i == language);
            button.addActionListener(evt -> {
                if (button.isSelected() && lang != language) {
                    chooseLanguage(lang);
                }
            });
        }
        Container languageStep = step(1, "Language", BoxLayout.encloseY(languageGrid, languageNote));

        startingPoints = new Container(BoxLayout.y());
        Container startStep = step(2, "Start from", BoxLayout.encloseY(startingPoints, startNote));

        Container fields = new Container(BoxLayout.y());
        fields.add(labeledFieldWithHelp("Main class", appNameField, "Main Class", HELP_MAIN_CLASS));
        fields.add(appNameError);
        fields.add(labeledFieldWithHelp("Package", packageField, "Package Name", HELP_PACKAGE));
        fields.add(packageError);
        blocks[bLook] = createLookPanel(brandColor, roundedCorners, lookIcon, refresh);
        fields.add(blocks[bLook]);
        Container projectStep = step(3, "Project", fields);

        blocks[bIde] = labeledField("IDE", createIdeSelectorPanel(selectedIde, refresh));
        blocks[bBuild] = labeledField("Build tool",
                createBuildToolPanel(buildTool, projectType, allPlatformModules, javaVersion, javaButtons, refresh));
        blocks[bJava] = labeledField("Java version", createJavaOptionsPanel(javaVersion, javaButtons, refresh));
        blocks[bLocale] = labeledField("Localization",
                createLocalizationPanel(includeLocalizationBundles, previewLanguage, refresh));
        Container buildStep = step(4, "Build",
                BoxLayout.encloseY(buildNote, blocks[bIde], blocks[bBuild], blocks[bJava], blocks[bLocale]));
        blocks[bBuildStep] = buildStep;
        this.buildStep = buildStep;

        final Container column = BoxLayout.encloseY(createIntro(), languageStep, startStep, projectStep, buildStep);
        column.setUIID("InitializrColumn");
        column.setScrollableY(true);
        column.setScrollVisible(true);

        final Container preview = createPreviewWrap(previewPanel, previewTitle);

        // ----- generate bar -----
        final Button generateButton = new Button("Generate Project");
        generateButton.setUIID("InitializrPrimaryButton");
        // Derive the icon AFTER the UIID is applied. setMaterialIcon bakes the
        // component's current background into the FontImage; doing it while the
        // button still carried the default Button style is what painted a white
        // box behind the download glyph.
        FontImage.setMaterialIcon(generateButton, FontImage.MATERIAL_DOWNLOAD);
        generateButton.putClientProperty(MATERIAL_ICON, Character.valueOf(FontImage.MATERIAL_DOWNLOAD));
        this.generateButton = generateButton;
        generateButton.addActionListener(e -> {
            if (!validateInputs(appNameField, packageField)) {
                submitAttempted = true;
                updateValidationErrorLabels(appNameField, packageField, appNameError, packageError);
                form.revalidate();
                revealInvalidField(column, appNameField, appNameError, packageField, packageError);
                ToastBar.showErrorMessage("Please fix validation errors before generating.");
                return;
            }
            String appName = appNameField.getText() == null ? "" : appNameField.getText().trim();
            String packageName = packageField.getText() == null ? "" : packageField.getText().trim();
            ProjectOptions options = downloadOptions(includeLocalizationBundles, previewLanguage, javaVersion)
                    .withBuild(buildTool[0], projectType[0])
                    .withPlatformModules(allPlatformModules[0]);
            if (selected.isFullStack()) {
                options = options.forFullStack().withScheme(brandColor[0], roundedCorners[0])
                        .withIcon(AppIcon.png(appName, schemeColor(brandColor[0], selected)));
            }
            GeneratorModel model = GeneratorModel.create(ideFor(selected, selectedIde[0]), selected, appName,
                    packageName, options);
            if (model.generate()) {
                showNextSteps(form, column, model);
            }
        });
        browserButton.addActionListener(e -> {
            if (!validateInputs(appNameField, packageField)) {
                submitAttempted = true;
                updateValidationErrorLabels(appNameField, packageField, appNameError, packageError);
                form.revalidate();
                revealInvalidField(column, appNameField, appNameError, packageField, packageError);
                ToastBar.showErrorMessage("Please fix validation errors before opening the project.");
                return;
            }
            String appName = appNameField.getText() == null ? "" : appNameField.getText().trim();
            String packageName = packageField.getText() == null ? "" : packageField.getText().trim();
            Display.getInstance().execute(browserIdeUrl(appName, packageName, selected, projectType[0], buildTool[0]));
        });

        final Container generateBar = new Container(new BorderLayout());
        generateBar.setUIID("InitializrGenerateBar");
        final Container actions = FlowLayout.encloseRight(browserButton, generateButton);

        final Container body = new Container(new BorderLayout());
        body.add(BorderLayout.CENTER, column);
        body.setUIID("InitializrRoot");
        body.setScrollableY(false);
        form.getContentPane().setScrollableY(false);
        form.add(BorderLayout.CENTER, body);
        // At the top, not the bottom: the website's chat launcher floats over the
        // bottom-right of the page, which is where a bottom bar's button sat. The
        // bar does not scroll, so Generate is in reach from every step.
        form.add(BorderLayout.NORTH, generateBar);

        final Container aside = new Container(BoxLayout.y());
        aside.setUIID("InitializrAside");
        aside.setScrollableY(true);

        // Wide: the preview stays beside the form while it scrolls, and the bar
        // says what the download holds. Narrow: the preview closes the column, and
        // the bar is the buttons alone (they wrap onto a second row on most phones)
        // unless it has to say why Generate is off: a summary above them made the
        // fixed bar a quarter of a phone's height.
        final Runnable arrange = () -> {
            wide = isWideLayout();
            preview.remove();
            aside.remove();
            generateBar.removeAll();
            actions.remove();
            if (wide) {
                aside.add(preview);
                body.add(BorderLayout.EAST, aside);
                generateBar.add(BorderLayout.CENTER, bundleInfo);
                generateBar.add(BorderLayout.EAST, actions);
            } else {
                column.add(preview);
                generateBar.add(BorderLayout.NORTH, bundleInfo);
                generateBar.add(BorderLayout.CENTER, actions);
            }
            show(bundleInfo, wide);
            rebuildStartingPoints();
        };
        arrange.run();
        form.addSizeChangedListener(e -> {
            if (isWideLayout() != wide) {
                arrange.run();
                form.revalidate();
            } else if (cardColumns() != cardColumns) {
                rebuildStartingPoints();
                form.revalidate();
            }
        });

        appNameField.addDataChangedListener((type, index) -> refresh.run());
        packageField.addDataChangedListener((type, index) -> refresh.run());
        refresh.run();
        if (darkMode) {
            applyTheme(form, true);
        }
        lastBuiltForm = form;
        initWebsiteThemeSync(form);
        form.show();
        notifyWebsiteUiReady();
        Display.getInstance().startThread(new Runnable() {
            public void run() {
                GeneratorModel.cleanupGeneratedZips();
            }
        }, "initializr-storage-cleanup").start();
    }

    private static GridLayout javaSelectorLayout() {
        return cardColumns() == 2 ? new GridLayout(1, 2) : new GridLayout(2, 1);
    }

    /// Two columns of cards once there is room for them.
    private static int cardColumns() {
        return Display.getInstance().getDisplayWidth() >= convertToPixels(120) ? 2 : 1;
    }

    /// Whether the page is wide enough to put the preview beside the form.
    private static boolean isWideLayout() {
        return Display.getInstance().getDisplayWidth() >= convertToPixels(200);
    }

    private static void show(Component c, boolean shown) {
        if (c != null) {
            c.setHidden(!shown);
            c.setVisible(shown);
        }
    }

    private SpanLabel tip(String text) {
        SpanLabel tip = new SpanLabel(text);
        tip.setUIID("InitializrTip");
        tip.setTextUIID("InitializrTip");
        return tip;
    }

    /// What choosing a language means, said under the three buttons.
    static String languageNote(int language) {
        if (language == KOTLIN) {
            return "Kotlin and Java compile side by side in one project. The complete apps are written "
                    + "in Java or Python, so Kotlin starts from the empty app.";
        }
        if (language == PYTHON) {
            return "Python is translated to Java when you build, so it runs on iOS, Android, desktop and "
                    + "the web. The complete apps also come with their server written in Python.";
        }
        return "One Java codebase for iOS, Android, desktop and the web.";
    }

    /// What the build step says instead of the choices a starting point settles itself.
    static String buildNote(Template template) {
        return buildNote(template, GeneratorModel.isPipEditionOffered());
    }

    /// [#buildNote(Template)] for a page whose Python editions are pip projects, or not
    /// (GeneratorModel.usesPipLayout()).
    static String buildNote(Template template, boolean pipEditions) {
        if (template.isPython()) {
            return "A Python project, built and run with the cn1 command: pip install codenameone, then "
                    + "cn1 run in its folder.";
        }
        if (template.isPythonEdition() && pipEditions) {
            return "A Python project, the app and its server, built and run with the cn1 command: "
                    + GeneratorModel.PIP_EDITION_INSTALL + ", then cn1 run in server/ for the server and cn1 run in the "
                    + "folder for the app. shared/ holds the Java REST contract both of them build.";
        }
        if (template.isPythonEdition()) {
            return "A Maven project on Java 17, set up for VS Code. The app is Python, in "
                    + "common/src/main/python. Start the server with run-server, then the app with run; "
                    + "run-server starts the Java server in backend/, and python-backend/ is the same server "
                    + "in Python, to run instead.";
        }
        if (template.isFullStack()) {
            return "A Maven project on Java 17: the app, its server and the module they share, with demo "
                    + "accounts. Start the server with run-server, then the app with run.";
        }
        return "";
    }

    /// The download in one line, for the generate bar.
    static String summaryLine(Template template, IDE ide, ProjectOptions options) {
        return summaryLine(template, ide, options, GeneratorModel.isPipEditionOffered());
    }

    /// [#summaryLine(Template, IDE, ProjectOptions)] for a page whose Python editions are
    /// pip projects, or not.
    static String summaryLine(Template template, IDE ide, ProjectOptions options, boolean pipEditions) {
        if (template.isPython()) {
            return "empty Python app, built with cn1";
        }
        if (template.isPythonEdition() && pipEditions) {
            return templateTitle(template) + " app and server, Python, built with cn1";
        }
        if (template.isPythonEdition()) {
            // No IDE: a Python edition has no Build step to choose one in (ideFor).
            return templateTitle(template) + " app and server, Python, " + options.buildTool.label;
        }
        String start = template.isFullStack()
                ? templateTitle(template) + " app and server, Java"
                : "empty " + (template.IS_KOTLIN ? "Kotlin" : "Java") + " app";
        String build = options.buildTool.label;
        // The project type is named only when it is not the plain app.
        if (!template.isFullStack() && options.projectType != ProjectOptions.ProjectType.APP) {
            build += " (" + toLowerCaseAscii(options.projectType.label) + ")";
        } else if (!template.isFullStack() && !options.isGradle() && options.allPlatformModules) {
            build += " (all platform modules)";
        }
        return start + ", " + build + ", " + ideLabel(ide)
                + (template.isFullStack() ? "" : ", " + options.javaVersion.label)
                + (options.includeLocalizationBundles && !template.isFullStack() ? ", resource bundles" : "");
    }

    /// Lower-cases ASCII letters only; String.toLowerCase is locale sensitive.
    private static String toLowerCaseAscii(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    /// Switches the language, keeping the chosen complete app where the new
    /// language has it: Java and Python editions of one app map onto each other.
    void chooseLanguage(int lang) {
        language = lang;
        if (languageButtons[lang] != null && !languageButtons[lang].isSelected()) {
            languageButtons[lang].setSelected(true);
        }
        if (lang == KOTLIN) {
            selected = Template.KOTLIN;
        } else if (lang == PYTHON) {
            Template edition = selected.isFullStack() ? pythonEdition(selected.base()) : null;
            selected = edition != null && GeneratorModel.isTemplateOffered(edition) ? edition : Template.PYTHON;
        } else {
            selected = selected.isFullStack() ? selected.base() : Template.BAREBONES;
        }
        rebuildStartingPoints();
        if (uiRefresh != null) {
            uiRefresh.run();
        }
    }

    /// The Python edition of a complete app, or null when it has none.
    static Template pythonEdition(Template base) {
        for (Template t : Template.values()) {
            if (t.isPythonEdition() && t.base() == base) {
                return t;
            }
        }
        return null;
    }

    /// The complete apps, in the order they are listed. Games are listed apart.
    private static final Template[] APPS = {Template.WAYLINE, Template.SAVOR, Template.BAZAAR, Template.PARLEY,
        Template.BASTION, Template.REEL, Template.PULSE, Template.SLATE, Template.FIELDLINE, Template.LINGO,
        Template.PLAZA};
    private static final Template[] GAMES = {Template.SKIRMISH, Template.DASH, Template.SPLAT, Template.PAPERCUT,
        Template.LEDGE, Template.TELLS};

    /// Rebuilds the starting points the current language offers: the empty app,
    /// then the complete apps and the games.
    void rebuildStartingPoints() {
        if (startingPoints == null) {
            return;
        }
        Form form = startingPoints.getComponentForm();
        // The card holds focus, not its title: the title is the card's lead component,
        // which makes the card focusable and everything inside it not.
        Component focused = form == null ? null : form.getFocused();
        Object focusedCard = focused != null && cards.contains(focused) ? focused.getClientProperty(CARD_TEMPLATE) : null;
        startingPoints.removeAll();
        cards.clear();
        cardColumns = cardColumns();
        if (javaSelector != null) {
            // Side by side only where the cards are; "Java 17 (Recommended)" is
            // cut short beside "Java 8" on a phone.
            javaSelector.setLayout(javaSelectorLayout());
        }
        Template empty = language == KOTLIN ? Template.KOTLIN : language == PYTHON ? Template.PYTHON
                : Template.BAREBONES;
        startingPoints.add(templateCard(empty, "Empty app", emptyDescription(language),
                GeneratorModel.isTemplateOffered(empty)));
        if (language != KOTLIN) {
            addCardGrid("Complete apps, each with its server", APPS);
            addCardGrid("Games, each with its server", GAMES);
        }
        restyleCards();
        if (darkMode) {
            applyTheme(startingPoints, true);
        }
        Container again = focusedCard == null ? null : cardOf(focusedCard);
        if (again != null && again.isFocusable()) {
            // A resize or a change of language rebuilds the cards; a keyboard user stays
            // on the same one. setFocused, not requestFocus: the new card has no place
            // until the form lays out again, and requestFocus would scroll to the top.
            form.setFocused(again);
        }
    }

    /// The card shown for `template`, or null when the current language lists none.
    Container cardOf(Object template) {
        for (Container card : cards) {
            if (card.getClientProperty(CARD_TEMPLATE) == template) {
                return card;
            }
        }
        return null;
    }

    private void addCardGrid(String label, Template[] bases) {
        int columns = cardColumns();
        java.util.List<Container> shown = new java.util.ArrayList<Container>();
        for (Template base : bases) {
            if (language == PYTHON) {
                Template edition = pythonEdition(base);
                if (edition != null && GeneratorModel.isTemplateOffered(edition)) {
                    shown.add(templateCard(edition, templateTitle(edition), templateDescription(edition), true));
                }
            } else if (GeneratorModel.isTemplateOffered(base)) {
                shown.add(templateCard(base, templateTitle(base), templateDescription(base), true));
            }
        }
        if (shown.isEmpty()) {
            return;
        }
        Container grid = new Container(new GridLayout((shown.size() + columns - 1) / columns, columns));
        grid.setUIID("InitializrChoicesGrid");
        for (Container card : shown) {
            grid.add(card);
        }
        startingPoints.add(labeledField(label, grid));
    }

    private static String emptyDescription(int language) {
        return language == PYTHON ? "A main.py and a pyproject.toml, run with the cn1 command."
                : language == KOTLIN ? "A Kotlin app with a form, a theme and a test, ready to build."
                : "A Java app with a form, a theme and a test, ready to build.";
    }

    /// What a complete app holds, in a line under its name.
    static String templateDescription(Template edition) {
        Template t = edition.base();
        return t == Template.WAYLINE ? "Rider, driver and admin modes, with dispatch and live maps."
                : t == Template.SAVOR ? "Customer, courier, restaurant and admin modes."
                : t == Template.BAZAAR ? "A storefront, a merchant back office with a point of sale, and admin."
                : t == Template.PARLEY ? "End-to-end encrypted chats, groups, media and calls."
                : t == Template.BASTION ? "A ledger, transfers, cards and an exchange, with an admin mode."
                : t == Template.REEL ? "A catalog, a player, a creator studio and moderation."
                : t == Template.PULSE ? "Members, trainers, the front desk and the owner."
                : t == Template.SLATE ? "Clients, providers, the front desk and the owner."
                : t == Template.FIELDLINE ? "Technicians and dispatch, with a scheduling engine."
                : t == Template.LINGO ? "Courses for learners, and creators who run live classes."
                : t == Template.PLAZA ? "A microblog, a feed, a pin board or a forum, as the admin sets it up."
                : t == Template.SKIRMISH ? "Real-time card battles whose rules the server also runs."
                : t == Template.DASH ? "A track editor, leaderboards and live races."
                : t == Template.SPLAT ? "First-person team paintball, with parties, crews and replays."
                : t == Template.PAPERCUT ? "A twin-stick arena shooter with daily seeds and a shop."
                : t == Template.LEDGE ? "A level editor, solver-proven levels, ghosts and leaderboards."
                : t == Template.TELLS ? "Texas Hold'em with friends at a 3D table, and a poker face trainer."
                : "";
    }

    /// A starting point: its icon, name and what it holds. The whole card is the
    /// button. A disabled one says why it cannot be chosen yet.
    private Container templateCard(final Template template, String title, String description, boolean enabled) {
        Label icon = new Label();
        icon.setUIID("InitializrCardIcon");
        int color = !enabled ? 0xB8C0D0 : template.isFullStack() ? GeneratorModel.brandOf(template) : 0x2F6BFF;
        String letter = template.isFullStack() ? title : LANGUAGES[language];
        icon.setIcon(AppIcon.create(letter, color, convertToPixels(7)));
        Button name = new Button(title);
        name.setUIID("InitializrCardTitle");
        SpanLabel text = new SpanLabel(description);
        // An app that cannot be chosen yet is drawn muted, title and all.
        String muted = enabled ? "" : "Muted";
        name.setUIID("InitializrCardTitle" + muted);
        text.setUIID("InitializrCardText" + muted);
        text.setTextUIID("InitializrCardText" + muted);
        Container card = new Container(new BorderLayout());
        card.add(BorderLayout.WEST, icon);
        card.add(BorderLayout.CENTER, BoxLayout.encloseY(name, text));
        card.putClientProperty(CARD_TEMPLATE, template);
        card.putClientProperty(CARD_ENABLED, Boolean.valueOf(enabled));
        if (enabled) {
            card.setLeadComponent(name);
            name.addActionListener(e -> selectTemplate(template));
        } else {
            name.setEnabled(false);
        }
        cards.add(card);
        return card;
    }

    void selectTemplate(Template template) {
        int lang = template.isPython() || template.isPythonEdition() ? PYTHON : template.IS_KOTLIN ? KOTLIN : JAVA;
        if (lang != language) {
            language = lang;
            if (languageButtons[lang] != null) {
                languageButtons[lang].setSelected(true);
            }
            selected = template;
            rebuildStartingPoints();
        }
        selected = template;
        restyleCards();
        if (uiRefresh != null) {
            uiRefresh.run();
        }
    }

    /// The template the page would generate now.
    Template selectedTemplate() {
        return selected;
    }

    /// Whether Generate is enabled for the chosen template.
    boolean canGenerate() {
        return generateButton != null && generateButton.isEnabled();
    }

    /// Whether the Build step is on the page.
    boolean isBuildStepShown() {
        return buildStep != null && buildStep.isVisible() && !buildStep.isHidden();
    }

    /// The IDE a project is generated for. A Python edition has no Build step to choose
    /// one in, so it gets VS Code, the editor most Python developers already have,
    /// rather than whatever was last picked for a Java project. Its run scripts come
    /// from the common files, not the IDE's.
    static IDE ideFor(Template template, IDE chosen) {
        return template.isPythonEdition() ? IDE.VS_CODE : chosen;
    }

    /// Paints the chosen card as chosen. The cards are not toggle buttons, so the
    /// page says which one is chosen itself, in the current light or dark style.
    private void restyleCards() {
        for (Container card : cards) {
            Object t = card.getClientProperty(CARD_TEMPLATE);
            boolean enabled = Boolean.TRUE.equals(card.getClientProperty(CARD_ENABLED));
            // A card that cannot be chosen never reads as chosen, even when its
            // language falls back to it (the empty Python app before the runtime).
            String uiid = !enabled ? "InitializrTemplateCardDisabled"
                    : t == selected ? "InitializrTemplateCardSelected" : "InitializrTemplateCard";
            card.setUIID(darkMode ? uiid + "Dark" : uiid);
        }
    }

    private Container step(int number, String title, Component body) {
        Label num = new Label(String.valueOf(number));
        num.setUIID("InitializrStepNumber");
        Label titleLabel = new Label(title);
        titleLabel.setUIID("InitializrPanelTitle");
        Container header = new Container(new BorderLayout());
        header.setUIID("InitializrPanelHeader");
        header.add(BorderLayout.CENTER, BoxLayout.encloseX(num, titleLabel));
        Container bodyWrap = new Container(new BorderLayout());
        bodyWrap.setUIID("InitializrPanelBody");
        bodyWrap.add(BorderLayout.CENTER, body);
        Container panel = BoxLayout.encloseY(header, bodyWrap);
        panel.setUIID("InitializrPanel");
        return panel;
    }

    // Options that drive the LIVE PREVIEW only. The preview mock-up reflects the
    // website's current light/dark chrome (via darkMode) so a dark-host visitor
    // still sees a dark, natively-styled preview. This is purely cosmetic: the
    // preview is styled with the initializr's own UIIDs and never compiles the
    // generated theme.css. Downloads use downloadOptions() instead.
    private ProjectOptions currentOptions(boolean[] includeLocalizationBundles,
                                          ProjectOptions.PreviewLanguage[] previewLanguage,
                                          ProjectOptions.JavaVersion[] javaVersion) {
        ProjectOptions.ThemeMode mode = darkMode ? ProjectOptions.ThemeMode.DARK : ProjectOptions.ThemeMode.LIGHT;
        return new ProjectOptions(mode, ProjectOptions.Accent.DEFAULT, true,
                includeLocalizationBundles[0], previewLanguage[0], javaVersion[0], "");
    }

    // Options for the generated DOWNLOAD. The UI no longer exposes a theme
    // picker, so every project ships the barebones default theme regardless of
    // the website's current dark/light chrome. Baking the host state in here is
    // what used to emit top-level "Initializr Theme Overrides" that broke light
    // mode; the default theme.css adapts to the device at runtime on its own.
    private ProjectOptions downloadOptions(boolean[] includeLocalizationBundles,
                                           ProjectOptions.PreviewLanguage[] previewLanguage,
                                           ProjectOptions.JavaVersion[] javaVersion) {
        return new ProjectOptions(ProjectOptions.ThemeMode.LIGHT, ProjectOptions.Accent.DEFAULT, true,
                includeLocalizationBundles[0], previewLanguage[0], javaVersion[0], "");
    }

    private void notifyWebsiteUiReady() {
        WebsiteThemeNative nativeBridge = NativeLookup.create(WebsiteThemeNative.class);
        if (nativeBridge != null && nativeBridge.isSupported()) {
            nativeBridge.notifyUiReady();
        }
    }

    // ---------- builders ----------

    private Container createIntro() {
        SpanLabel title = new SpanLabel("Start a new Codename One project");
        title.setUIID("InitializrHeroTitle");
        title.setTextUIID("InitializrHeroTitle");
        SpanLabel subtitle = new SpanLabel("Pick a language and a starting point. The download is a complete "
                + "project that builds for iOS, Android, desktop and the web.");
        subtitle.setUIID("InitializrHeroSubtitle");
        subtitle.setTextUIID("InitializrHeroSubtitle");
        Container card = BoxLayout.encloseY(title, subtitle);
        card.setUIID("InitializrHero");
        return card;
    }

    /// One of the page's toggle choices, which paints as chosen while it has focus.
    ///
    /// A toggle button that has focus paints its focus (`.selected`) style when the
    /// display renders selection, and a desktop browser always does: it is not a
    /// pure-touch display. A click gives the button focus, so the option just chosen
    /// was painted as if it were not chosen until something else took focus. The
    /// simulator is pure touch and never showed it. ChoiceSelectionTest clicks every
    /// choice that way.
    static RadioButton choice(String label) {
        RadioButton button = new RadioButton(label) {
            @Override
            public Style getStyle() {
                Style style = super.getStyle();
                return isSelected() && hasFocus() ? getPressedStyle() : style;
            }
        };
        button.setToggle(true);
        button.setUIID("InitializrChoice");
        return button;
    }

    /// What a full-stack template is, in a few words.
    static String templateTitle(Template edition) {
        Template template = edition.base();
        return template == Template.SAVOR ? "Food delivery" : template == Template.SKIRMISH ? "Card battle game"
                : template == Template.DASH ? "Endless runner"
                : template == Template.SPLAT ? "Paintball shooter"
                : template == Template.PAPERCUT ? "Arena shooter"
                : template == Template.LEDGE ? "Platformer"
                : template == Template.TELLS ? "Card game"
                : template == Template.PARLEY ? "Messaging" : template == Template.WAYLINE ? "Ride hailing"
                : template == Template.BASTION ? "Banking"
                : template == Template.REEL ? "Video streaming"
                : template == Template.PULSE ? "Fitness studio"
                : template == Template.SLATE ? "Appointment booking"
                : template == Template.FIELDLINE ? "Field service"
                : template == Template.LINGO ? "Language learning"
                : template == Template.PLAZA ? "Social network"
                : template == Template.BAZAAR ? "Commerce platform"
                : template.isPython() ? "Empty app, Python"
                : template.IS_KOTLIN ? "Empty app, Kotlin" : "Empty app, Java";
    }

    /// The colour schemes a full-stack template is offered in. The first is the
    /// template's own, which leaves its stylesheet as it is.
    private static final String[] SCHEME_LABELS = {"As designed", "Teal", "Violet", "Orange", "Rose", "Graphite"};
    private static final int[] SCHEME_COLORS = {-1, 0x0f766e, 0x6d3fd1, 0xd9540b, 0xc8235d, 0x2f3a4a};

    /// The choice of the template's own scheme, whose swatch follows the template.
    private final RadioButton[] ownScheme = new RadioButton[1];

    private static String schemeLabel(int brandColor) {
        for (int i = 0; i < SCHEME_COLORS.length; i++) {
            if (SCHEME_COLORS[i] == brandColor) {
                return SCHEME_LABELS[i];
            }
        }
        return SCHEME_LABELS[0];
    }

    /// The colour a scheme paints with, which for the template's own is not -1.
    private static int schemeColor(int brandColor, Template template) {
        return brandColor < 0 || !template.hasColorScheme() ? GeneratorModel.brandOf(template) : brandColor;
    }

    /// A round swatch of `color`, the icon of a scheme's choice.
    private static Image swatch(int color) {
        int dot = convertToPixels(3);
        Image swatch = Image.createImage(dot, dot, 0);
        // One Graphics: getGraphics() makes a new one each call, so a colour set on one
        // was never used by the fill on the next, and every swatch came out white.
        Graphics g = swatch.getGraphics();
        g.setAntiAliased(true);
        g.setColor(color);
        g.fillArc(0, 0, dot, dot, 0, 360);
        return swatch;
    }

    /// The look of a full-stack template: its brand colour, the corners, and the
    /// icon that follows from the colour and the name. The stylesheet takes every
    /// colour from a block of variables, so this is all it takes to re-skin it.
    private Container createLookPanel(int[] brandColor, boolean[] roundedCorners, Label icon,
                                      Runnable onSelectionChanged) {
        // Two columns, as the IDE grid: on a phone a third clipped a swatch and its label
        // ("As designed" read "design", "Graphite" lost its last letter).
        Container colors = new Container(new GridLayout(3, 2));
        colors.setUIID("InitializrChoicesGrid");
        ButtonGroup group = new ButtonGroup();
        for (int i = 0; i < SCHEME_COLORS.length; i++) {
            final int color = SCHEME_COLORS[i];
            RadioButton button = choice(SCHEME_LABELS[i]);
            // The template's own colour is painted when the template is known.
            button.setIcon(swatch(color < 0 ? 0 : color));
            button.setGap(convertToPixels(1));
            if (color < 0) {
                ownScheme[0] = button;
            }
            group.add(button);
            colors.add(button);
            if (color == brandColor[0]) {
                button.setSelected(true);
            }
            button.addActionListener(evt -> {
                if (button.isSelected()) {
                    brandColor[0] = color;
                    onSelectionChanged.run();
                }
            });
        }
        final CheckBox rounded = new CheckBox("Rounded corners");
        rounded.setUIID("InitializrChoice");
        rounded.setSelected(roundedCorners[0]);
        rounded.addActionListener(evt -> {
            roundedCorners[0] = rounded.isSelected();
            onSelectionChanged.run();
        });
        SpanLabel hint = new SpanLabel("The icon is the first letter of the main class on the color you choose. "
                + "Replace common/icon.png with your own artwork whenever you have it; the colors are the "
                + "variables theme.css opens with.");
        hint.setUIID("InitializrTip");
        hint.setTextUIID("InitializrTip");
        return BoxLayout.encloseY(labeledField("Color", colors), rounded, labeledField("Icon", icon), hint);
    }

    private Container createIdeSelectorPanel(IDE[] selectedIde, Runnable onSelectionChanged) {
        Container selector = new Container(new GridLayout(2, 2));
        selector.setUIID("InitializrChoicesGrid");
        ButtonGroup group = new ButtonGroup();
        for (IDE ide : IDE.values()) {
            RadioButton button = choice(ideLabel(ide));
            group.add(button);
            selector.add(button);
            if (ide == selectedIde[0]) {
                button.setSelected(true);
            }
            button.addActionListener(evt -> {
                if (button.isSelected()) {
                    selectedIde[0] = ide;
                    onSelectionChanged.run();
                }
            });
        }
        return selector;
    }

    private Container createLocalizationPanel(boolean[] includeLocalizationBundles,
                                              ProjectOptions.PreviewLanguage[] previewLanguage,
                                              Runnable onSelectionChanged) {
        CheckBox includeBundles = new CheckBox("Include resource bundles");
        includeBundles.setUIID("InitializrChoice");
        includeBundles.setSelected(includeLocalizationBundles[0]);

        Picker languagePicker = new Picker();
        languagePicker.setUIID("InitializrField");
        String[] labels = new String[ProjectOptions.PreviewLanguage.values().length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = ProjectOptions.PreviewLanguage.values()[i].label;
        }
        languagePicker.setStrings(labels);
        languagePicker.setSelectedString(previewLanguage[0].label);
        languagePicker.setEnabled(includeBundles.isSelected());

        includeBundles.addActionListener(e -> {
            includeLocalizationBundles[0] = includeBundles.isSelected();
            languagePicker.setEnabled(includeBundles.isSelected());
            onSelectionChanged.run();
        });
        languagePicker.addActionListener(e -> {
            previewLanguage[0] = findLanguageByLabel(languagePicker.getSelectedString());
            onSelectionChanged.run();
        });

        return BoxLayout.encloseY(includeBundles, labeledField("Preview Language", languagePicker));
    }

    private Container createJavaOptionsPanel(ProjectOptions.JavaVersion[] javaVersion, RadioButton[] buttons,
                                             Runnable onSelectionChanged) {
        Container selector = new Container(javaSelectorLayout());
        javaSelector = selector;
        selector.setUIID("InitializrChoicesGrid");
        ButtonGroup group = new ButtonGroup();
        String[] labels = {"Java 17 (Recommended)", "Java 8"};
        ProjectOptions.JavaVersion[] versions = {ProjectOptions.JavaVersion.JAVA_17, ProjectOptions.JavaVersion.JAVA_8};
        for (int i = 0; i < versions.length; i++) {
            final ProjectOptions.JavaVersion version = versions[i];
            RadioButton button = choice(labels[i]);
            buttons[i] = button;
            group.add(button);
            selector.add(button);
            if (version == javaVersion[0]) {
                button.setSelected(true);
            }
            button.addActionListener(evt -> {
                if (button.isSelected()) {
                    javaVersion[0] = version;
                    onSelectionChanged.run();
                }
            });
        }
        return selector;
    }

    /// Maven or Gradle, and what the project holds. Gradle projects are Java 17
    /// only, so choosing Gradle selects Java 17 and disables Java 8. A Maven project
    /// gets the project type, and the choice of every platform module over the
    /// minimal layout, once the plugin it is generated against can build them
    /// ([GeneratorModel#isMavenLayoutChoiceOffered()]); before that it always
    /// carries the backend module behind a profile and the type is Gradle's alone.
    private Container createBuildToolPanel(ProjectOptions.BuildTool[] buildTool,
                                           ProjectOptions.ProjectType[] projectType,
                                           boolean[] allPlatformModules,
                                           ProjectOptions.JavaVersion[] javaVersion,
                                           RadioButton[] javaButtons, Runnable onSelectionChanged) {
        final boolean mavenLayouts = GeneratorModel.isMavenLayoutChoiceOffered();
        Container tools = new Container(new GridLayout(1, GeneratorModel.isGradleOffered() ? 2 : 1));
        tools.setUIID("InitializrChoicesGrid");
        ButtonGroup toolGroup = new ButtonGroup();

        final CheckBox allModules = new CheckBox("Include all platform modules");
        allModules.setUIID("InitializrChoice");
        allModules.setSelected(allPlatformModules[0]);
        allModules.addActionListener(evt -> {
            allPlatformModules[0] = allModules.isSelected();
            onSelectionChanged.run();
        });
        final Container modulesSection = BoxLayout.encloseY(allModules);
        final Runnable updateModules = () -> {
            boolean show = mavenLayouts && buildTool[0] == ProjectOptions.BuildTool.MAVEN
                    && !projectType[0].hasNoClient();
            modulesSection.setHidden(!show);
            modulesSection.setVisible(show);
            if (!show && allPlatformModules[0] && projectType[0].hasNoClient()) {
                // A backend-only project has no platform modules to include.
                allPlatformModules[0] = false;
                allModules.setSelected(false);
            }
        };

        Container types = new Container(new GridLayout(3, 1));
        types.setUIID("InitializrChoicesGrid");
        ButtonGroup typeGroup = new ButtonGroup();
        final RadioButton[] typeButtons = new RadioButton[ProjectOptions.ProjectType.values().length];
        for (ProjectOptions.ProjectType type : ProjectOptions.ProjectType.values()) {
            RadioButton button = choice(type.label);
            typeButtons[type.ordinal()] = button;
            typeGroup.add(button);
            types.add(button);
            if (type == projectType[0]) {
                button.setSelected(true);
            }
            button.addActionListener(evt -> {
                if (button.isSelected()) {
                    projectType[0] = type;
                    updateModules.run();
                    onSelectionChanged.run();
                }
            });
        }
        SpanLabel hint = new SpanLabel(mavenLayouts
                ? "Gradle projects target Java 17. A Maven app builds every platform from common/ "
                        + "unless you include all platform modules (javase/, android/, ios/ and the rest)."
                : "Gradle projects target Java 17. Every Maven project already "
                        + "includes an optional backend module.");
        hint.setUIID("InitializrTip");
        hint.setTextUIID("InitializrTip");
        final Container typeSection = BoxLayout.encloseY(labeledField("Project Type", types));
        boolean typeShown = buildTool[0] == ProjectOptions.BuildTool.GRADLE || mavenLayouts;
        typeSection.setHidden(!typeShown);
        typeSection.setVisible(typeShown);
        updateModules.run();

        for (ProjectOptions.BuildTool tool : ProjectOptions.BuildTool.values()) {
            if (tool == ProjectOptions.BuildTool.GRADLE && !GeneratorModel.isGradleOffered()) {
                continue;
            }
            RadioButton button = choice(tool.label);
            toolGroup.add(button);
            tools.add(button);
            if (tool == buildTool[0]) {
                button.setSelected(true);
            }
            button.addActionListener(evt -> {
                if (!button.isSelected()) {
                    return;
                }
                buildTool[0] = tool;
                boolean gradle = tool == ProjectOptions.BuildTool.GRADLE;
                typeSection.setHidden(!gradle && !mavenLayouts);
                typeSection.setVisible(gradle || mavenLayouts);
                if (gradle) {
                    javaVersion[0] = ProjectOptions.JavaVersion.JAVA_17;
                    if (javaButtons[0] != null) {
                        javaButtons[0].setSelected(true);
                    }
                }
                if (javaButtons[1] != null) {
                    javaButtons[1].setEnabled(!gradle);
                }
                if (!gradle && !mavenLayouts && projectType[0].hasNoClient()) {
                    // Maven has no backend-only project, and the type is hidden
                    // now, so a stale choice would fail generation with no way to
                    // correct it. Every Maven project carries the backend anyway.
                    projectType[0] = ProjectOptions.ProjectType.APP;
                    typeGroup.setSelected(typeButtons[ProjectOptions.ProjectType.APP.ordinal()]);
                }
                updateModules.run();
                onSelectionChanged.run();
            });
        }
        return BoxLayout.encloseY(tools, typeSection, modulesSection, hint);
    }

    private Container createPreviewWrap(TemplatePreviewPanel previewPanel, Label title) {
        Label dot = new Label("");
        dot.setUIID("InitializrLiveDot");
        FontImage.setMaterialIcon(dot, FontImage.MATERIAL_FIBER_MANUAL_RECORD, 2f);
        title.setUIID("InitializrPreviewTitle");
        Container head = BoxLayout.encloseX(dot, title);

        // Size the live preview like a phone (portrait ~1:2) and centre it, so it
        // reads as a device mockup instead of a shrunken strip.
        Component preview = previewPanel.getComponent();
        preview.setPreferredW(convertToPixels(60f));
        preview.setPreferredH(convertToPixels(120f));
        Container phoneStage = new Container(new FlowLayout(Component.CENTER));
        phoneStage.setUIID("InitializrPhoneStage");
        phoneStage.add(preview);

        Container wrap = new Container(new BorderLayout());
        wrap.setUIID("InitializrPreviewWrap");
        wrap.add(BorderLayout.NORTH, head);
        wrap.add(BorderLayout.CENTER, phoneStage);
        return wrap;
    }

    // ---------- next steps after a download ----------

    // A visitor who downloads a project used to see nothing happen at all: no
    // hint of what to open, which command starts the first build, or that the
    // first cloud build asks for an account -- and most never built. This panel
    // says it at the moment they are looking. It sits at the TOP of the column,
    // not in a dialog: it never blocks the form, scrolls with it on a small
    // screen, and stays clear of the host page's Crisp widget, which floats
    // over the bottom-right.
    void showNextSteps(Form form, Container column, GeneratorModel model) {
        if (nextStepsPanel != null && nextStepsPanel.getParent() != null) {
            nextStepsPanel.remove();
        }
        GeneratorModel.NextSteps next = model.nextSteps();

        Label title = new Label("Your project is downloading");
        title.setUIID("InitializrPanelTitle");
        final Button close = new Button();
        close.setUIID("InitializrPanelChevron");
        FontImage.setMaterialIcon(close, FontImage.MATERIAL_CLOSE, 3.4f);
        Container header = new Container(new BorderLayout());
        header.setUIID("InitializrPanelHeader");
        header.add(BorderLayout.CENTER, title);
        header.add(BorderLayout.EAST, close);

        Container body = new Container(BoxLayout.y());
        for (int i = 0; i < next.steps.length; i++) {
            body.add(stepText((i + 1) + ". " + next.steps[i], "InitializrStep"));
        }
        // Both command lines: guessing the visitor's OS from a browser is
        // fragile, and the wrong one is worse than two short blocks.
        body.add(labeledField("macOS / Linux", commandBlock(next.unixCommands)));
        body.add(labeledField("Windows (PowerShell or Command Prompt)", commandBlock(next.windowsCommands)));
        if (next.cloudBuild) {
            body.add(stepText("The first cloud build opens your browser and asks you to sign in or create a "
                    + "free account (100 cloud build credits a month). Local builds need no account.",
                    "InitializrStep"));
        }
        WebsiteThemeNative bridge = NativeLookup.create(WebsiteThemeNative.class);
        // Only on the Codename One website itself: anywhere else (a third-party
        // page framing /initializr-app/, localhost, a preview) the address would
        // go to a page we do not control, or nowhere.
        // Not for a Python project or a complete app: BuildCloud's email holds
        // one of the Maven and Gradle step sets (GeneratorModel.stepsCanBeEmailed).
        if (bridge != null && bridge.isSupported() && bridge.canRequestSteps() && model.stepsCanBeEmailed()) {
            body.add(createEmailStepsRow(bridge, model));
        }

        Container bodyWrap = new Container(new BorderLayout());
        bodyWrap.setUIID("InitializrPanelBody");
        bodyWrap.add(BorderLayout.CENTER, body);

        final Container panel = BoxLayout.encloseY(header, bodyWrap);
        panel.setUIID("InitializrPanel");
        close.addActionListener(e -> {
            panel.remove();
            if (nextStepsPanel == panel) {
                nextStepsPanel = null;
            }
            form.revalidate();
        });
        nextStepsPanel = panel;
        if (darkMode) {
            applyTheme(panel, true);
        }
        column.addComponent(0, panel);
        form.revalidate();
        column.scrollComponentToVisible(panel);
    }

    /// "Email me these steps": optional, one email, and the button only lights up
    /// for something that looks like an address. The website page forwards the
    /// request (WebsiteThemeNative#requestSteps); nothing is stored here.
    private Container createEmailStepsRow(WebsiteThemeNative bridge, GeneratorModel model) {
        final TextField email = new TextField("", "you@example.com", 30, TextField.EMAILADDR);
        email.setUIID("InitializrField");
        final Button send = new Button("Email me these steps");
        send.setUIID("InitializrPrimaryButton");
        send.setEnabled(false);
        final SpanLabel note = stepText("We'll email the steps once and may follow up if you get stuck. "
                + "Nothing else.", "InitializrTip");
        final boolean[] requested = new boolean[1];
        email.addDataChangedListener((type, index) -> {
            if (!requested[0]) {
                send.setEnabled(isPlausibleEmail(email.getText()));
            }
        });
        send.addActionListener(e -> {
            final String address = email.getText() == null ? "" : email.getText().trim();
            if (!isPlausibleEmail(address) || requested[0]) {
                return;
            }
            // The bridge waits for the host page to confirm it really sent the
            // request (up to a few seconds), so ask off the EDT and keep the
            // form responsive; the outcome comes back through callSerially.
            requested[0] = true;
            send.setEnabled(false);
            email.setEnabled(false);
            note.setText("Sending...");
            revalidateForm(note);
            new Thread(() -> {
                boolean sent;
                try {
                    sent = bridge.requestSteps(address, model.beaconKey(), model.templateId(), model.ideId(),
                            model.buildKind());
                } catch (Throwable t) {
                    sent = false;
                }
                final boolean ok = sent;
                callSerially(() -> {
                    if (ok) {
                        note.setText("Check your inbox.");
                    } else {
                        // Let them try again, and say where the same steps are.
                        requested[0] = false;
                        send.setEnabled(isPlausibleEmail(email.getText()));
                        email.setEnabled(true);
                        note.setText("Couldn't send the email from here. The README in your project has the same steps.");
                    }
                    revalidateForm(note);
                });
            }, "initializr-steps").start();
        });
        Container row = new Container(new BorderLayout());
        row.add(BorderLayout.CENTER, email);
        row.add(BorderLayout.EAST, send);
        return BoxLayout.encloseY(row, note);
    }

    private static void revalidateForm(Component c) {
        Form f = c.getComponentForm();
        if (f != null) {
            f.revalidate();
        }
    }

    private SpanLabel stepText(String text, String uiid) {
        SpanLabel label = new SpanLabel(text);
        label.setUIID(uiid);
        label.setTextUIID(uiid);
        return label;
    }

    private SpanLabel commandBlock(String commands) {
        SpanLabel block = new SpanLabel(commands);
        block.setUIID("InitializrSummary");
        block.setTextUIID("InitializrSummaryText");
        return block;
    }

    /// Whether `value` looks enough like an email address to send to: one @, a
    /// non-empty local part, a dotted domain with a two-letter-or-longer last
    /// label, and nothing that cannot appear unquoted. Deliberately loose -- the
    /// server is the real check; this only keeps the button off for typos.
    static boolean isPlausibleEmail(String value) {
        if (value == null) {
            return false;
        }
        String s = value.trim();
        if (s.length() < 6 || s.length() > 254) {
            return false;
        }
        int at = s.indexOf('@');
        if (at < 1 || at != s.lastIndexOf('@')) {
            return false;
        }
        String domain = s.substring(at + 1);
        int dot = domain.lastIndexOf('.');
        if (dot < 1 || dot > domain.length() - 3 || domain.startsWith(".") || domain.indexOf("..") >= 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= ' ' || c == 127 || ",;:<>()[]\\\"".indexOf(c) >= 0) {
                return false;
            }
        }
        return true;
    }

    // ---------- panel helper ----------

    private Container labeledField(String label, Component input) {
        Label l = new Label(label);
        l.setUIID("InitializrFieldLabel");
        return BoxLayout.encloseY(l, input);
    }

    static final int HELP_MAIN_CLASS = 0;
    static final int HELP_PACKAGE = 1;

    /// What a field means for the language being written. Both names outlive the
    /// first store upload, and a Python developer never sees either in their own code,
    /// so the Python text says where each one ends up.
    static String fieldHelp(int field, int language) {
        boolean python = language == PYTHON;
        if (field == HELP_PACKAGE) {
            return "Your app's identity in the stores: it becomes the Android application ID and, by default, "
                    + "the iOS bundle identifier. Once the app is uploaded to Google Play or App Store Connect it "
                    + "cannot change; a different package is a different app, with no reviews, ratings or "
                    + "updates for existing users. Use a reverse domain you control, e.g. com.yourcompany.myapp."
                    + (python ? " Your Python code never names it; the build puts the Java it generates "
                    + "from your Python in this package." : "");
        }
        return (python
                ? "Your code is Python, but the build translates it to Java and generates this class to start "
                + "your main module; you never edit it. "
                : "The class your app starts from, created in the package below. ")
                + "Android names the app's launcher activity after it, and home-screen shortcuts point at "
                + "that name, so keep it once the app is published. It is also the name shown under the "
                + "app's icon until you set another"
                + (python ? " (display-name in pyproject.toml, or codename1.displayName in a complete app)."
                : " (codename1.displayName).");
    }

    private Container labeledFieldWithHelp(String label, Component input, String helpTitle, final int field) {
        Label l = new Label(label);
        l.setUIID("InitializrFieldLabel");
        Button help = new Button();
        help.setUIID("InitializrHelpButton");
        FontImage.setMaterialIcon(help, FontImage.MATERIAL_HELP_OUTLINE, 2.8f);
        // Read when the popup opens: the language can change after the form is built.
        help.addActionListener(e -> showHelpPopup(help, helpTitle, fieldHelp(field, language)));
        Container header = new Container(new BorderLayout());
        header.add(BorderLayout.CENTER, l);
        header.add(BorderLayout.EAST, help);
        return BoxLayout.encloseY(header, input);
    }

    /** Shows the field help as a fluid InteractionDialog popup anchored to the
     *  help button, instead of a blocking modal Dialog. */
    private void showHelpPopup(Component source, String title, String body) {
        InteractionDialog dlg = new InteractionDialog(title);
        dlg.setUIID(darkMode ? "InitializrHelpPopupDark" : "InitializrHelpPopup");
        dlg.getTitleComponent().setUIID(darkMode ? "InitializrHelpPopupTitleDark" : "InitializrHelpPopupTitle");
        dlg.setLayout(new BorderLayout());
        SpanLabel content = new SpanLabel(body);
        content.setUIID(darkMode ? "InitializrHelpPopupBodyDark" : "InitializrHelpPopupBody");
        content.setTextUIID(darkMode ? "InitializrHelpPopupBodyDark" : "InitializrHelpPopupBody");
        content.setPreferredW(convertToPixels(58f));
        dlg.add(BorderLayout.CENTER, content);
        dlg.setDisposeWhenPointerOutOfBounds(true);
        dlg.showPopupDialog(source);
    }

    private ProjectOptions.PreviewLanguage findLanguageByLabel(String label) {
        for (ProjectOptions.PreviewLanguage language : ProjectOptions.PreviewLanguage.values()) {
            if (language.label.equals(label)) {
                return language;
            }
        }
        return ProjectOptions.PreviewLanguage.ENGLISH;
    }

    /// The name an IDE goes by, not its constant.
    static String ideLabel(IDE ide) {
        return ide == IDE.INTELLIJ ? "IntelliJ IDEA" : ide == IDE.NETBEANS ? "NetBeans"
                : ide == IDE.VS_CODE ? "VS Code" : "Eclipse";
    }

    // ---------- theme sync ----------

    private void initWebsiteThemeSync(Form form) {
        WebsiteThemeNative websiteThemeNative = NativeLookup.create(WebsiteThemeNative.class);
        if (websiteThemeNative == null || !websiteThemeNative.isSupported()) {
            return;
        }
        boolean dark = websiteThemeNative.isDarkMode();
        applyDarkMode(form, dark);
        UITimer.timer(900, true, form, () -> {
            boolean nowDark = websiteThemeNative.isDarkMode();
            if (nowDark != darkMode) {
                applyDarkMode(form, nowDark);
            }
        });
    }

    private void applyDarkMode(Form form, boolean dark) {
        darkMode = dark;
        Display.getInstance().setDarkMode(dark);
        // Rebuild the preview for the new theme mode FIRST (it creates a fresh
        // InterFormContainer), then re-skin the whole tree so the new preview
        // frame is themed too. Otherwise a light->dark toggle leaves the preview
        // (and its frame) on the previous theme.
        if (uiRefresh != null) {
            uiRefresh.run();
        }
        applyTheme(form, dark);
        form.refreshTheme();
    }

    private void applyTheme(Component component, boolean dark) {
        String uiid = component.getUIID();
        String themed = themedUiid(uiid, dark);
        if (!uiid.equals(themed)) {
            component.setUIID(themed);
            // A material icon is drawn from the style it was made with; remake
            // it from the new UIID's colours.
            Object icon = component.getClientProperty(MATERIAL_ICON);
            if (icon instanceof Character && component instanceof Button) {
                FontImage.setMaterialIcon((Button) component, ((Character) icon).charValue());
            }
        }
        if (component instanceof Container) {
            Container cnt = (Container) component;
            for (int i = 0; i < cnt.getComponentCount(); i++) {
                applyTheme(cnt.getComponentAt(i), dark);
            }
        }
    }

    private String themedUiid(String uiid, boolean dark) {
        if (uiid == null || uiid.length() == 0) {
            return uiid;
        }
        if (dark) {
            if (uiid.endsWith("Dark")) {
                return uiid;
            }
            return isThemeable(uiid) ? uiid + "Dark" : uiid;
        }
        if (!uiid.endsWith("Dark")) {
            return uiid;
        }
        String base = uiid.substring(0, uiid.length() - "Dark".length());
        return isThemeable(base) ? base : uiid;
    }

    /// The browser IDE link for a project: `?new=<kind>&name=&package=&build=`.
    static String browserIdeUrl(String appName, String packageName, Template template,
                                ProjectOptions.ProjectType type, ProjectOptions.BuildTool build) {
        String kind = template.isFullStack() || type == ProjectOptions.ProjectType.APP_WITH_BACKEND ? "fullstack"
                : type.hasNoClient() ? "backend" : "app";
        return "https://cloud.codenameone.com/ide/?new=" + kind
                + "&name=" + com.codename1.io.Util.encodeUrl(appName)
                + "&package=" + com.codename1.io.Util.encodeUrl(packageName)
                // There is more than one full-stack template, and new=fullstack alone
                // would give the browser IDE no way to tell which one was chosen.
                + (template.isFullStack() ? "&template=" + template.name() : "")
                // Full-stack templates (Wayline) are Maven-only (ProjectOptions.forFullStack),
                // whatever the hidden build-tool choice still holds; an ordinary
                // App + backend project keeps the Gradle the user picked.
                + "&build=" + (build == ProjectOptions.BuildTool.GRADLE && !template.isFullStack() ? "gradle" : "maven");
    }

    /// Client property: the material icon a button carries, so a theme switch can redraw it.
    private static final String MATERIAL_ICON = "initializr.materialIcon";

    private boolean isThemeable(String uiid) {
        for (String s : THEMEABLE) {
            if (s.equals(uiid)) {
                return true;
            }
        }
        return false;
    }

    // ---------- summary + validation ----------

    private boolean validateInputs(TextField appNameField, TextField packageField) {
        return classNameProblem(text(appNameField)) == null && packageNameProblem(text(packageField)) == null;
    }

    private static String text(TextField field) {
        return field.getText() == null ? "" : field.getText().trim();
    }

    /// Shows why each field is refused. An empty field says nothing while the form is
    /// being filled in, and is named from the first press of Generate or Open in
    /// browser on, until it is filled.
    private void updateValidationErrorLabels(TextField appNameField, TextField packageField, SpanLabel appNameError,
            SpanLabel packageError) {
        String appName = text(appNameField);
        String packageName = text(packageField);
        String appNameMessage = appName.length() == 0 && !submitAttempted ? "" : orEmpty(classNameProblem(appName));
        String packageMessage = packageName.length() == 0 && !submitAttempted ? ""
                : orEmpty(packageNameProblem(packageName));
        appNameError.setText(appNameMessage);
        show(appNameError, appNameMessage.length() > 0);
        packageError.setText(packageMessage);
        show(packageError, packageMessage.length() > 0);
    }

    /// Why the main class is refused, or null when the project builds with it.
    String classNameProblem(String name) {
        if (name.length() == 0) {
            return "Enter a main class name.";
        }
        if (!isIdentifier(name, 0, name.length())) {
            return "Main class must start with a letter and use only letters and digits.";
        }
        String by = ProjectNames.classNameReservedBy(name, language == KOTLIN);
        return by == null ? null : "Main class cannot be " + name + ": " + by + " reserves that name.";
    }

    /// Why the package is refused, or null when the project builds with it.
    String packageNameProblem(String name) {
        if (name.length() == 0) {
            return "Enter a package name, such as com.example.myapp.";
        }
        if (!isDottedName(name)) {
            return "Package must be two or more names of letters and digits joined by dots, "
                    + "such as com.example.myapp.";
        }
        boolean kotlin = language == KOTLIN;
        String segment = ProjectNames.reservedPackageSegment(name, kotlin);
        return segment == null ? null : "Package cannot use " + segment + ": "
                + ProjectNames.packageSegmentReservedBy(segment, kotlin) + " reserves that name.";
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    /// Brings the first refused field into view with its caption and reason, and focuses
    /// it. Generate is at the top of the page and the fields are in step 3, so a press
    /// from anywhere else left the reason out of sight.
    private void revealInvalidField(Container column, TextField appNameField, Component appNameError,
            TextField packageField, Component packageError) {
        boolean nameRefused = classNameProblem(text(appNameField)) != null;
        TextField field = nameRefused ? appNameField : packageField;
        Component reason = nameRefused ? appNameError : packageError;
        // The caption row and the field share a parent; the reason is the next sibling.
        Component row = field.getParent() != null ? field.getParent() : field;
        int top = row.getAbsoluteY();
        int bottom = reason.isHidden() ? field.getAbsoluteY() + field.getHeight()
                : reason.getAbsoluteY() + reason.getHeight();
        // A view tall, so the row lands at the top of the column whichever way it
        // scrolls: at the bottom edge the reason sat under the toast that follows, and
        // under the website's chat launcher.
        int view = column.getHeight() - column.getStyle().getVerticalPadding();
        // At once, as a browser's own form validation does. Focusing jumps without
        // animation, and a glide started first would resume from the old position.
        boolean smooth = column.isSmoothScrolling();
        column.setSmoothScrolling(false);
        column.scrollRectToVisible(row.getX(), row.getY(), row.getWidth(), Math.max(bottom - top, view), row);
        column.setSmoothScrolling(smooth);
        // The field is in view now, so focusing it scrolls nothing.
        field.requestFocus();
    }

    private boolean isDottedName(String value) {
        int start = 0;
        int dots = 0;
        for (int i = 0; i <= value.length(); i++) {
            boolean atEnd = i == value.length();
            if (atEnd || value.charAt(i) == '.') {
                if (!isIdentifier(value, start, i)) {
                    return false;
                }
                if (!atEnd) {
                    dots++;
                }
                start = i + 1;
            }
        }
        return dots > 0;
    }

    private boolean isIdentifier(String value, int start, int end) {
        if (end <= start || !isAsciiLetter(value.charAt(start))) {
            return false;
        }
        for (int i = start + 1; i < end; i++) {
            if (!isAsciiLetterOrDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private boolean isAsciiLetterOrDigit(char c) {
        return isAsciiLetter(c) || (c >= '0' && c <= '9');
    }
}
