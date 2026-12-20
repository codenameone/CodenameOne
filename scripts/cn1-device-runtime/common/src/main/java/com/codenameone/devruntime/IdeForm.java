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
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codenameone.devruntime;

import com.codename1.io.Preferences;
import com.codename1.tools.javac.Diagnostic;
import com.codename1.ui.Button;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Sheet;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.Toolbar;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;

/// The on-device IDE: edit a project's sources, then compile and run them on
/// this device, with no computer involved.
///
/// Two layouts from one form. On a phone the editor owns the screen: files
/// are tabs under the toolbar, the project switcher is a sheet behind the
/// title, and the console is a panel that opens when there is something to
/// read. On a tablet the files and projects sit in a permanent sidebar and Run
/// is a labelled button, the way a desktop IDE is laid out.
///
/// Run compiles with the same compiler the Playground uses, packages the
/// classes into the bundle format a desktop push sends, and installs it
/// through the same path a push takes -- so a program behaves identically
/// whichever way it arrived. While it runs, a "Slow interpreted mode" label floats over its
/// screens ({@link IdeRunOverlay}) and brings the editor back.
public class IdeForm extends Form {
    // Every look here is a UIID in css/instanttheme.css. The status kinds name
    // the console line UIID and the status dot UIID together.
    private static final String IDLE = "Muted";
    private static final String BUSY = "Warn";
    private static final String ERROR = "Error";
    private static final String OK = "Ok";
    private static final String PLAIN = "";

    private static IdeForm current;

    private final boolean tablet = Display.getInstance().isTablet();
    private IdeProject project;
    private String path;
    private final CodeEditor editor = new CodeEditor();
    private final Container tabs = new Container(BoxLayout.x());
    private final Container sidebar = new Container(BoxLayout.y());
    private final Label status = new Label();
    private final Button consoleToggle = new Button();
    private final Container consoleBody = new Container(BoxLayout.y()) {
        @Override
        protected Dimension calcPreferredSize() {
            // A third of the screen when open: enough for a stack of errors,
            // never so much that the line they point at is pushed off.
            Dimension d = super.calcPreferredSize();
            d.setHeight(Display.getInstance().getDisplayHeight() / (tablet ? 4 : 3));
            return d;
        }
    };
    private boolean busy;
    private final IdeCompletion completion = new IdeCompletion();
    private final IdeRepl repl = new IdeRepl();
    /// Whether the build or run under way is a console cell's.
    private boolean replRun;

    public IdeForm(IdeProject project) {
        super(APP_TITLE, new BorderLayout());
        this.project = project;
        getContentPane().setUIID("IdeContentPane");

        editor.setLanguage("java");
        editor.setShowLineNumbers(true);
        editor.setCompletionProvider(completion);
        // The completion index reads every class name in a 5 MB library; do
        // it now, off the event thread, rather than on the first keystroke.
        new Thread(IdeCompletion::warmUp, "cn1-ide-index").start();

        buildToolbar();
        Container center = new Container(new BorderLayout());
        Container north = new Container(BoxLayout.y());
        north.add(languageBar());
        if (!tablet) {
            tabs.setScrollableX(true);
            tabs.setUIID("IdeTabBar");
            north.add(tabs);
        }
        center.add(BorderLayout.NORTH, north);
        center.add(BorderLayout.CENTER, editor);
        center.add(BorderLayout.SOUTH, buildConsole());
        add(BorderLayout.CENTER, center);
        if (tablet) {
            add(BorderLayout.WEST, buildSidebarShell());
        }

        List<String> paths = project.getPaths();
        open(paths.isEmpty() ? null : paths.get(0));
        setStatus("Ready", IDLE);
    }

    // ---- chrome ----

    /// The app's name, shown as the title whichever project is open.
    static final String APP_TITLE = "Instant";

    private void buildToolbar() {
        Toolbar tb = getToolbar();
        // Connecting to a computer mirrors Run: the two ways to start a
        // program, at the two ends of the toolbar. A tablet has room for the
        // words; a phone shows the icons, which keep the words as their
        // accessibility text.
        Command connect = tb.addMaterialCommandToLeftBar(tablet ? "Connect" : "", FontImage.MATERIAL_COMPUTER,
                e -> saveThen(DeviceRuntimeForm::showPushScreen));
        Command run = tb.addMaterialCommandToRightBar(tablet ? "Run" : "", FontImage.MATERIAL_PLAY_ARROW,
                e -> run());
        describe(tb.findCommandComponent(connect), "Connect to a computer");
        describe(tb.findCommandComponent(run), "Run");
        if (IdePython.isPython(project)) {
            Command console = tb.addMaterialCommandToRightBar(tablet ? "Console" : "", FontImage.MATERIAL_TERMINAL,
                    e -> saveThen(this::showReplSheet));
            describe(tb.findCommandComponent(console), "Python console");
        }
        if (!tablet) {
            // The title is the project switcher: one tap away, no menu to hunt
            // through. It reads "Instant", never the project's name: the
            // starter project is called "Hello", and an app titled "Hello" on
            // its first screen is what a reviewer sees. The open project is
            // marked in the sheet and named in the accessibility text.
            Button title = new Button(APP_TITLE, "IdeTitleButton");
            FontImage.setMaterialIcon(title, FontImage.MATERIAL_EXPAND_MORE);
            title.setTextPosition(Component.LEFT);
            title.setAccessibilityText("Project " + project.getName() + ", switch project");
            title.addActionListener(e -> saveThen(this::showProjectSheet));
            tb.setTitleComponent(title);
        }
    }

    /// The Java | Python switch: the same app written in either language,
    /// one tap apart. It opens the project last used in the other language,
    /// else any project in it, else creates that language's starter, so the
    /// two can be compared without hunting through the project list.
    private Container languageBar() {
        boolean py = IdePython.isPython(project);
        Container bar = new Container(new FlowLayout(Component.CENTER), "IdeTabBar");
        bar.add(languageButton("Java", !py, false)).add(languageButton("Python", py, true));
        Preferences.set(lastKey(py), project.getName());
        return bar;
    }

    private Button languageButton(String text, boolean selected, final boolean python) {
        Button b = new Button(text, selected ? "IdeTabSelected" : "IdeTab");
        b.setAccessibilityText(selected ? text + ", current language" : "Switch to " + text);
        if (!selected) {
            b.addActionListener(e -> saveThen(() -> showProject(projectIn(python))));
        }
        return b;
    }

    private static String lastKey(boolean python) {
        return python ? "cn1ide.last.python" : "cn1ide.last.java";
    }

    /// The project to open for `python`: see [#languageBar()].
    static IdeProject projectIn(boolean python) {
        List<String> names = IdeProject.listNames();
        String last = Preferences.get(lastKey(python), null);
        if (last != null && names.contains(last)) {
            IdeProject p = IdeProject.open(last);
            if (IdePython.isPython(p) == python) {
                return p;
            }
        }
        for (String name : names) {
            IdeProject p = IdeProject.open(name);
            if (IdePython.isPython(p) == python) {
                return p;
            }
        }
        if (!python) {
            return IdeProject.open(IdeProject.DEFAULT_NAME);
        }
        java.util.Map<String, String> files = new java.util.HashMap<String, String>();
        files.put("main.py", IdeProject.pythonStarter());
        // A Java project may already hold the name; never write over it.
        String name = PYTHON_STARTER_NAME;
        for (int i = 2; names.contains(name); i++) {
            name = PYTHON_STARTER_NAME + i;
        }
        return IdeProject.create(name, files);
    }

    /// The project the Python side of the switch creates when there is none.
    static final String PYTHON_STARTER_NAME = "HelloPython";

    private static void describe(Component c, String text) {
        if (c != null) {
            c.setAccessibilityText(text);
        }
    }

    private Container buildConsole() {
        Container header = new Container(new BorderLayout(), "IdeConsoleHeader");
        status.setUIID("IdeConsoleStatus");
        consoleToggle.setUIID("IdeConsoleToggle");
        consoleToggle.addActionListener(e -> setConsoleOpen(consoleBody.isHidden()));
        header.add(BorderLayout.CENTER, status).add(BorderLayout.EAST, consoleToggle);
        header.setLeadComponent(consoleToggle);

        consoleBody.setUIID("IdeConsoleBody");
        consoleBody.setScrollableY(true);

        Container panel = new Container(new BorderLayout(), "IdeConsole");
        panel.add(BorderLayout.NORTH, header).add(BorderLayout.CENTER, consoleBody);
        panel.setSafeArea(true);
        setConsoleOpen(false);
        return panel;
    }

    private void setConsoleOpen(boolean open) {
        consoleBody.setHidden(!open);
        FontImage.setMaterialIcon(consoleToggle, open ? FontImage.MATERIAL_EXPAND_MORE : FontImage.MATERIAL_EXPAND_LESS);
        consoleToggle.setAccessibilityText(open ? "Hide console" : "Show console");
        revalidate();
    }

    /// The status line under the editor: its text and a dot coloured by `kind`.
    private void setStatus(String text, String kind) {
        status.setText(text);
        statusKind = kind;
        updateStatusDot();
    }

    /// The dot is an image drawn from a UIID's colour, so it is made again
    /// when the theme comes back: a status set while a program ran (and its
    /// theme was installed) found no such UIID and drew black.
    private void updateStatusDot() {
        String kind = statusKind;
        String dot = kind.length() == 0 ? "IdeStatusIdle" : "IdeStatus" + (IDLE.equals(kind) ? "Idle"
                : BUSY.equals(kind) ? "Busy" : kind);
        status.setIcon(FontImage.createMaterial(FontImage.MATERIAL_CIRCLE,
                UIManager.getInstance().getComponentStyle(dot), 2.2f));
    }

    private void clearConsole() {
        consoleBody.removeAll();
    }

    /// One line in the console; tapping it runs `onTap` when there is one.
    private String statusKind = IDLE;

    private void log(String text, String kind, Runnable onTap) {
        TextArea line = new TextArea(text);
        line.setEditable(false);
        line.setFocusable(onTap != null);
        line.setGrowByContent(true);
        line.setRows(1);
        line.setColumns(10);
        line.setActAsLabel(true);
        line.setUIID("IdeConsoleLine" + kind);
        if (onTap != null) {
            Button lead = new Button();
            lead.addActionListener(e -> onTap.run());
            Container row = new Container(new BorderLayout());
            row.add(BorderLayout.CENTER, line);
            row.setLeadComponent(lead);
            row.add(BorderLayout.EAST, lead);
            lead.setHidden(true);
            consoleBody.add(row);
        } else {
            consoleBody.add(line);
        }
    }

    // ---- files: tabs on a phone, the sidebar on a tablet ----

    private void refreshFiles() {
        if (tablet) {
            refreshSidebar();
            return;
        }
        tabs.removeAll();
        for (String p : project.getPaths()) {
            final String target = p;
            Button tab = chip(fileName(p), p.equals(path));
            tab.addActionListener(e -> {
                if (!target.equals(path)) {
                    saveThen(() -> open(target));
                }
            });
            tabs.add(tab);
        }
        Button add = chip("", false);
        FontImage.setMaterialIcon(add, FontImage.MATERIAL_ADD);
        add.setAccessibilityText("New file");
        add.addActionListener(e -> newFile());
        tabs.add(add);
        tabs.revalidate();
    }

    private static Button chip(String text, boolean selected) {
        return new Button(text, selected ? "IdeTabSelected" : "IdeTab");
    }

    private Container buildSidebarShell() {
        Container shell = new Container(new BorderLayout()) {
            @Override
            protected Dimension calcPreferredSize() {
                Dimension d = super.calcPreferredSize();
                d.setWidth(Math.min(Display.getInstance().convertToPixels(55),
                        Display.getInstance().getDisplayWidth() / 3));
                return d;
            }
        };
        shell.setUIID("IdeSidebar");
        sidebar.setUIID("IdeSidebarList");
        sidebar.setScrollableY(true);
        Button about = row(FontImage.MATERIAL_INFO_OUTLINE, "About and help", false);
        about.addActionListener(e -> saveThen(() -> AboutForm.show(this)));
        Container bottom = new Container(BoxLayout.y(), "IdeSidebarFooter");
        Button settings = row(FontImage.MATERIAL_SETTINGS, "Settings", false);
        settings.addActionListener(e -> saveThen(() -> DeviceRuntimeSettingsForm.show(this)));
        bottom.add(settings);
        bottom.add(about);
        bottom.setSafeArea(true);
        shell.add(BorderLayout.CENTER, sidebar).add(BorderLayout.SOUTH, bottom);
        return shell;
    }

    private void refreshSidebar() {
        sidebar.removeAll();
        sidebar.add(sectionHeader("FILES"));
        for (String p : project.getPaths()) {
            final String target = p;
            Button b = row(FontImage.MATERIAL_DESCRIPTION, fileName(p), p.equals(path));
            b.addActionListener(e -> {
                if (!target.equals(path)) {
                    saveThen(() -> open(target));
                }
            });
            sidebar.add(b);
        }
        Button add = actionRow(FontImage.MATERIAL_ADD, "New file");
        add.addActionListener(e -> newFile());
        sidebar.add(add);
        if (path != null && project.getPaths().size() > 1) {
            Button del = row(FontImage.MATERIAL_DELETE_OUTLINE, "Delete " + fileName(path), false);
            del.addActionListener(e -> deleteCurrentFile());
            sidebar.add(del);
        }

        sidebar.add(sectionHeader("PROJECTS"));
        for (String name : IdeProject.listNames()) {
            final String target = name;
            Button b = row(FontImage.MATERIAL_FOLDER, name, name.equals(project.getName()));
            b.addActionListener(e -> {
                if (!target.equals(project.getName())) {
                    saveThen(() -> showProject(IdeProject.open(target)));
                }
            });
            sidebar.add(b);
        }
        Button addProject = actionRow(FontImage.MATERIAL_CREATE_NEW_FOLDER, "New project");
        addProject.addActionListener(e -> newProject(false));
        sidebar.add(addProject);
        Button addPython = actionRow(FontImage.MATERIAL_CODE, "New Python project");
        addPython.addActionListener(e -> newProject(true));
        sidebar.add(addPython);
        sidebar.revalidate();
    }

    private static Label sectionHeader(String text) {
        return new Label(text, "IdeSectionHeader");
    }

    /// A list row for the sidebar and the sheets: icon, text, highlighted when
    /// it is the open item. Selection is a different UIID with the same box,
    /// so marking a row selected never changes its size.
    static Button row(char icon, String text, boolean selected) {
        Button b = new Button(text, selected ? "IdeRowSelected" : "IdeRow");
        FontImage.setMaterialIcon(b, icon);
        return b;
    }

    /// A row that creates something rather than opening it.
    private static Button actionRow(char icon, String text) {
        Button b = new Button(text, "IdeRowAction");
        FontImage.setMaterialIcon(b, icon);
        return b;
    }

    static String fileName(String p) {
        return p.substring(p.lastIndexOf('/') + 1);
    }

    // ---- sheets (phone) ----

    private void showProjectSheet() {
        final Sheet sheet = new Sheet(null, "Projects");
        Container c = sheet.getContentPane();
        c.setLayout(BoxLayout.y());
        c.setScrollableY(true);
        for (String name : IdeProject.listNames()) {
            final String target = name;
            Button b = row(FontImage.MATERIAL_FOLDER, name, name.equals(project.getName()));
            b.addActionListener(e -> {
                sheet.back();
                if (!target.equals(project.getName())) {
                    // Saved first, as the sidebar does: switching used to drop
                    // every edit since the last Run.
                    saveThen(() -> showProject(IdeProject.open(target)));
                }
            });
            c.add(b);
        }
        Button create = actionRow(FontImage.MATERIAL_CREATE_NEW_FOLDER, "New project");
        create.addActionListener(e -> {
            sheet.back();
            newProject(false);
        });
        c.add(create);
        Button createPython = actionRow(FontImage.MATERIAL_CODE, "New Python project");
        createPython.addActionListener(e -> {
            sheet.back();
            newProject(true);
        });
        c.add(createPython);
        if (path != null && project.getPaths().size() > 1) {
            Button del = row(FontImage.MATERIAL_DELETE_OUTLINE, "Delete " + fileName(path), false);
            del.addActionListener(e -> {
                sheet.back();
                deleteCurrentFile();
            });
            c.add(del);
        }
        Button about = row(FontImage.MATERIAL_INFO_OUTLINE, "About and help", false);
        about.addActionListener(e -> {
            sheet.back();
            saveThen(() -> AboutForm.show(this));
        });
        Button settings = row(FontImage.MATERIAL_SETTINGS, "Settings", false);
        settings.addActionListener(e -> {
            sheet.back();
            saveThen(() -> DeviceRuntimeSettingsForm.show(this));
        });
        c.add(settings);
        c.add(about);
        sheet.show();
    }

    /// Asks for one name in a sheet: a field, a Create button, and the
    /// keyboard already up.
    private void askName(String title, String hint, String initial, final SuccessCallback<String> done) {
        final Sheet sheet = new Sheet(null, title);
        Container c = sheet.getContentPane();
        c.setLayout(BoxLayout.y());
        c.setUIID("IdeSheetBody");
        final TextField field = new TextField(initial, hint, 20, TextField.ANY);
        Label help = new Label(hint, "IdeHelpText");
        Button create = new Button("Create", "IdePrimaryButton");
        create.addActionListener(e -> {
            String v = field.getText().trim();
            sheet.back();
            if (v.length() > 0) {
                done.onSucess(v);
            }
        });
        field.setDoneListener(e -> create.pressed());
        c.add(field).add(help).add(FlowLayout.encloseRight(create));
        sheet.show();
        field.startEditingAsync();
    }

    // ---- actions ----

    private void open(String p) {
        path = p;
        boolean py = p != null && p.endsWith(".py");
        editor.setLanguage(py ? "python" : "java");
        completion.setPython(py);
        editor.setText(p == null ? "" : project.getText(p));
        editor.setDiagnostics(null);
        refreshFiles();
        revalidate();
    }

    /// Reads the editor back into the project -- the editor answers
    /// asynchronously -- saves, and then continues on the event thread.
    private void saveThen(final Runnable next) {
        if (path == null) {
            next.run();
            return;
        }
        final String p = path;
        editor.getText(text -> {
            project.setText(p, text);
            project.save();
            next.run();
        });
    }

    private void newFile() {
        if (IdePython.isPython(project)) {
            newPythonFile();
            return;
        }
        String pkg = "com/example/";
        if (path != null && path.lastIndexOf('/') > 0) {
            pkg = path.substring(0, path.lastIndexOf('/') + 1);
        }
        final String dir = pkg;
        askName("New file", "A class name, or a path such as " + dir + "Helper", "", name -> {
            String p = name.trim();
            while (p.startsWith("/")) {
                p = p.substring(1);
            }
            p = p.indexOf('/') >= 0 ? p : dir + p;
            if (!p.endsWith(".java")) {
                p = p + ".java";
            }
            if (!isJavaPath(p)) {
                // skeleton() would write "public class 1abc", and the project
                // would then fail to build with an error about a file the user
                // just made.
                Dialog.show("New file", "\"" + name + "\" is not a Java class name. Use letters "
                        + "and digits, starting with a letter, such as Helper.", "OK", null);
                return;
            }
            if (project.contains(p)) {
                final String existing = p;
                saveThen(() -> open(existing));
                return;
            }
            final String created = p;
            saveThen(() -> {
                project.setText(created, skeleton(created));
                project.save();
                open(created);
            });
        });
    }

    /// A module of a Python project: `helper` or `pkg/helper`, saved as `.py`.
    private void newPythonFile() {
        askName("New file", "A module name, such as helper", "", name -> {
            String p = name.trim();
            while (p.startsWith("/")) {
                p = p.substring(1);
            }
            if (!p.endsWith(".py")) {
                p = p + ".py";
            }
            if (!isPythonPath(p)) {
                Dialog.show("New file", "\"" + name + "\" is not a Python module name. Use letters, "
                        + "digits and _, starting with a letter, such as helper.", "OK", null);
                return;
            }
            final String created = p;
            saveThen(() -> {
                if (!project.contains(created)) {
                    project.setText(created, "");
                    project.save();
                }
                open(created);
            });
        });
    }

    /// Every segment a Python identifier: what `import` can name.
    static boolean isPythonPath(String p) {
        String body = p.substring(0, p.length() - ".py".length());
        // tokenize drops empty segments, so pkg//a.py and pkg/.py are
        // refused here: their module names would hold an empty part.
        if (body.length() == 0 || body.startsWith("/") || body.endsWith("/") || body.indexOf("//") >= 0) {
            return false;
        }
        for (String seg : com.codename1.util.StringUtil.tokenize(body, '/')) {
            if (seg.length() == 0 || seg.charAt(0) >= '0' && seg.charAt(0) <= '9') {
                return false;
            }
            for (int i = 0; i < seg.length(); i++) {
                char c = seg.charAt(i);
                if (!(c == '_' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9')) {
                    return false;
                }
            }
        }
        return true;
    }

    /// Every segment a Java identifier that is not a keyword.
    static boolean isJavaPath(String p) {
        String body = p.substring(0, p.length() - ".java".length());
        if (body.length() == 0) {
            return false;
        }
        for (String seg : com.codename1.util.StringUtil.tokenize(body, '/')) {
            if (seg.length() == 0 || !Character.isJavaIdentifierStart(seg.charAt(0))
                    || KEYWORDS.contains(seg)) {
                return false;
            }
            for (int i = 1; i < seg.length(); i++) {
                if (!Character.isJavaIdentifierPart(seg.charAt(i))) {
                    return false;
                }
            }
        }
        return body.indexOf("//") < 0 && !body.endsWith("/");
    }

    private static final java.util.Set<String> KEYWORDS = new java.util.HashSet<String>(
            java.util.Arrays.asList("abstract", "assert", "boolean", "break", "byte", "case",
                    "catch", "char", "class", "const", "continue", "default", "do", "double",
                    "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
                    "implements", "import", "instanceof", "int", "interface", "long", "native",
                    "new", "package", "private", "protected", "public", "return", "short",
                    "static", "strictfp", "super", "switch", "synchronized", "this", "throw",
                    "throws", "transient", "try", "void", "volatile", "while", "true", "false",
                    "null", "var", "record"));

    private void deleteCurrentFile() {
        final String doomed = path;
        if (doomed == null) {
            return;
        }
        if (!Dialog.show("Delete " + fileName(doomed) + "?",
                "The file is removed from this project. This cannot be undone.",
                "Delete", "Cancel")) {
            return;
        }
        project.remove(doomed);
        project.save();
        List<String> left = project.getPaths();
        path = null;
        open(left.isEmpty() ? null : left.get(0));
    }

    private void newProject(final boolean python) {
        askName("New project", "Letters and digits, such as MyApp", "", name -> {
            final String n = IdeProject.javaName(name);
            if (IdeProject.listNames().contains(n)) {
                // "My App" and "MyApp" are one project once normalised; opening
                // the existing one here would look like a fresh project and
                // invite overwriting its files.
                Dialog.show("New project", "A project named " + n + " already exists.", "OK", null);
                return;
            }
            if (python) {
                java.util.Map<String, String> files = new java.util.HashMap<String, String>();
                files.put("main.py", IdeProject.pythonStarter());
                saveThen(() -> showProject(IdeProject.create(n, files)));
            } else {
                saveThen(() -> showProject(IdeProject.open(n)));
            }
        });
    }

    static String skeleton(String path) {
        int slash = path.lastIndexOf('/');
        String cls = path.substring(slash + 1, path.length() - ".java".length());
        String pkg = slash < 0 ? "" : path.substring(0, slash).replace('/', '.');
        return (pkg.length() == 0 ? "" : "package " + pkg + ";\n\n")
                + "public class " + cls + " {\n}\n";
    }

    private void run() {
        if (busy) {
            return;
        }
        replRun = false;
        busy = true;
        clearConsole();
        setStatus("Compiling...", BUSY);
        revalidate();
        saveThen(() -> {
            // A copy, taken here on the event thread: the editor can save
            // while the build runs, and what is transpiled, compiled and
            // packaged as the program's source must be one version.
            final IdeProject p = IdeProject.snapshot(project);
            // Off the event thread: compiling takes a moment, and the screen
            // should keep drawing while it does.
            new Thread(() -> {
                final IdeBuild.Result r = IdeBuild.build(p);
                Display.getInstance().callSerially(() -> built(r, null));
            }, "cn1-ide-compile").start();
        });
    }

    /// `onSuccess`, when not null, runs once the program has returned
    /// without an error: the console keeps the cell it ran.
    private void built(IdeBuild.Result r, final Runnable onSuccess) {
        System.out.println("CN1SS:IDE build " + r.summary());
        int errors = showDiagnostics(r);
        if (!r.isSuccess()) {
            busy = false;
            setStatus(errors == 1 ? "Build failed: 1 error" : "Build failed: " + errors + " errors", ERROR);
            setConsoleOpen(true);
            return;
        }
        setStatus("Running " + simpleName(r.getMainClass()), OK);
        log("Starting " + r.getMainClass().replace('/', '.'), PLAIN, null);
        DeviceRuntimeService.getInstance().runLocalBundle(r.getBundle(),
                (result, error) -> {
                    busy = false;
                    System.out.println("CN1SS:IDE run " + (error == null ? "ok " + result : "error " + error));
                    if (error != null) {
                        setStatus("Stopped with an error", ERROR);
                        log(error, ERROR, null);
                        if (replRun && !repl.cells().isEmpty()) {
                            // Earlier cells run again first; one that cannot
                            // (a file it read is gone) fails every later cell.
                            log("Earlier cells ran again first. If one of them failed, Forget cells starts over.",
                                    PLAIN, null);
                        }
                        setConsoleOpen(true);
                        if (Display.getInstance().getCurrent() != IdeForm.this) {
                            show();
                        }
                    } else {
                        setStatus("Ready", IDLE);
                        IdeRunOverlay.install();
                        if (onSuccess != null) {
                            onSuccess.run();
                        }
                    }
                });
    }

    // ---- the Python console ----

    private void showReplSheet() {
        final Sheet sheet = new Sheet(null, "Python console");
        Container c = sheet.getContentPane();
        c.setLayout(BoxLayout.y());
        c.setUIID("IdeSheetBody");
        final TextArea cell = new TextArea("", 4, 20);
        cell.setHint("print(\"hello\")");
        cell.getAllStyles().setFont(Font.createSystemFont(Font.FACE_MONOSPACE, Font.STYLE_PLAIN, Font.SIZE_SMALL));
        int kept = repl.cells().size();
        Label help = new Label(kept == 0
                ? "Runs a cell with this project's modules importable. Names a cell defines stay for the next."
                : kept + (kept == 1 ? " cell" : " cells") + " kept. They run again before each new cell, "
                        + "with their output hidden.", "IdeHelpText");
        Button runCell = new Button("Run", "IdePrimaryButton");
        runCell.addActionListener(e -> {
            String text = cell.getText();
            sheet.back();
            if (text.trim().length() > 0) {
                runCell(text);
            }
        });
        Button reset = new Button("Forget cells", "IdeSecondaryButton");
        reset.setEnabled(kept > 0);
        reset.addActionListener(e -> {
            repl.clear();
            sheet.back();
            log("Console reset", IDLE, null);
            setConsoleOpen(true);
        });
        c.add(cell).add(help).add(FlowLayout.encloseRight(reset, runCell));
        sheet.show();
        cell.startEditingAsync();
    }

    private void runCell(final String cell) {
        if (busy) {
            return;
        }
        replRun = true;
        for (String line : com.codename1.util.StringUtil.tokenize(cell.trim(), '\n')) {
            log(">>> " + line, PLAIN, null);
        }
        setConsoleOpen(true);
        final String program;
        try {
            program = repl.program(cell);
        } catch (com.codename1.python.transpiler.api.PythonSyntaxError err) {
            log("line " + err.line + ": " + err.reason, ERROR, null);
            return;
        }
        busy = true;
        setStatus("Compiling...", BUSY);
        final IdeProject p = IdeProject.withEntry(project, IdeRepl.PATH, program, IdeRepl.MODULE);
        new Thread(() -> {
            final IdeBuild.Result r = IdeBuild.build(p);
            Display.getInstance().callSerially(() -> built(r, () -> repl.accept(cell)));
        }, "cn1-ide-compile").start();
    }

    /// Writes what a program prints into the console of the editor that is
    /// open, a line at a time, as well as to the platform output.
    static final class ProgramOutput implements com.codename1.python.runtime.Builtins.Output {
        private static boolean installed;
        private final StringBuilder pending = new StringBuilder();

        static void install() {
            if (!installed) {
                installed = true;
                com.codename1.python.runtime.Builtins.setOutput(new ProgramOutput());
            }
        }

        @Override
        public void write(String s) {
            System.out.print(s);
            pending.append(s);
            int nl;
            while ((nl = pending.indexOf("\n")) >= 0) { //NOPMD AssignmentInOperand - drain every complete line
                final String line = pending.substring(0, nl);
                pending.delete(0, nl + 1);
                Display.getInstance().callSerially(() -> {
                    IdeForm f = current;
                    if (f != null) {
                        f.log(line, PLAIN, null);
                        f.setConsoleOpen(true);
                    }
                });
            }
        }
    }

    private static String simpleName(String internal) {
        return internal.substring(internal.lastIndexOf('/') + 1);
    }

    /// Fills the console with the build's messages and marks this file's in
    /// the editor; answers the number of errors. A message in any file is a
    /// link to its line.
    private int showDiagnostics(IdeBuild.Result r) {
        List<CodeDiagnostic> here = new ArrayList<CodeDiagnostic>();
        int errors = 0;
        log(r.summary(), IDLE, null);
        for (final Diagnostic d : r.getDiagnostics()) {
            if (d.error) {
                errors++;
            }
            if (replRun && d.file != null && d.file.endsWith(IdeRepl.PATH)) {
                // A console cell: the file is generated and never shown, so
                // the message names the cell's own line and links nowhere.
                int l = repl.cellLine(d.line);
                log((l > 0 ? "line " + l + "  " : "earlier cell  ") + d.message, d.error ? ERROR : BUSY, null);
                continue;
            }
            String where = d.file == null ? "" : fileName(d.file) + ":" + d.line + "  ";
            log(where + d.message, d.error ? ERROR : BUSY,
                    d.file == null ? null : () -> reveal(d.file, d.line, d.column));
            if (d.file != null && d.file.equals(path)) {
                CodeDiagnostic cd = new CodeDiagnostic(Math.max(1, d.line), Math.max(1, d.column), d.message);
                cd.setSeverity(d.error ? CodeDiagnostic.ERROR : CodeDiagnostic.WARNING);
                here.add(cd);
            }
        }
        editor.setDiagnostics(here);
        revalidate();
        return errors;
    }

    /// Opens `file` if it is not the one showing and puts the caret on the
    /// line and column a message points at.
    private void reveal(final String file, final int line, final int column) {
        Runnable go = () -> {
            String text = project.getText(file);
            if (text == null) {
                return;
            }
            int off = 0;
            for (int l = 1; l < line && off >= 0; l++) {
                off = text.indexOf('\n', off);
                if (off >= 0) {
                    off++;
                }
            }
            if (off < 0) {
                off = text.length();
            }
            editor.setCursorPosition(Math.min(text.length(), off + Math.max(0, column - 1)));
            if (!tablet) {
                setConsoleOpen(false);
            }
        };
        if (file.equals(path)) {
            go.run();
        } else {
            saveThen(() -> {
                open(file);
                go.run();
            });
        }
    }

    /// A test hook: `scripts/run-device-runtime-ios.sh` drops `cn1ide-autorun`
    /// into the first file system root -- `Documents` on iOS; the app home is
    /// a directory below it named after the app, which the script cannot
    /// know -- and the first editor shown runs its project as if Run had been
    /// tapped. The marker is deleted first, so it fires once.
    private static void autorunIfAsked() {
        com.codename1.io.FileSystemStorage fs = com.codename1.io.FileSystemStorage.getInstance();
        String root = fs.getRoots()[0];
        String marker = root + (root.endsWith("/") ? "" : "/") + "cn1ide-autorun";
        if (fs.exists(marker)) {
            fs.delete(marker);
            System.out.println("CN1SS:IDE autorun");
            current.run();
        } else if (fs.exists(marker + "-python")) {
            // The same for Python: a new project from the Python starter,
            // translated, compiled and run on the device.
            fs.delete(marker + "-python");
            System.out.println("CN1SS:IDE autorun python");
            java.util.Map<String, String> files = new java.util.LinkedHashMap<String, String>();
            files.put("main.py", IdeProject.pythonStarter());
            showProject(IdeProject.create("PythonAutorun", files));
            current.run();
        } else if (fs.exists(marker + "-toggle")) {
            // The language switch: the Java editor first, then the switch to
            // Python as a tap on it would do, then Run, with time between
            // for a screenshot of each.
            fs.delete(marker + "-toggle");
            System.out.println("CN1SS:IDE toggle java " + current.project.getName());
            new Thread(() -> {
                pause(12000);
                Display.getInstance().callSerially(() -> current.saveThen(() -> {
                    showProject(projectIn(true));
                    System.out.println("CN1SS:IDE toggle python " + current.project.getName());
                }));
                pause(12000);
                Display.getInstance().callSerially(() -> current.run());
            }, "cn1ide-toggle").start();
        }
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static void showProject(IdeProject p) {
        ProgramOutput.install();
        current = new IdeForm(p);
        current.show();
    }

    /// Shows the editor -- the one already open, if there is one -- from any
    /// thread.
    /// Re-reads the theme into the cached IDE screen. It is shown back rather
    /// than rebuilt, so a theme change made while a program ran (and walked
    /// this form while it was current) would otherwise stay on it.
    static void refreshCachedTheme() {
        if (current != null) {
            current.refreshTheme();
            current.updateStatusDot();
        }
    }

    public static void showIt() {
        Display.getInstance().callSerially(() -> {
            Toolbar.setGlobalToolbar(true);
            if (current != null) {
                current.showBack();
            } else {
                showProject(IdeProject.open(IdeProject.DEFAULT_NAME));
                autorunIfAsked();
                SamplePush.autorunIfAsked();
            }
        });
    }
}
