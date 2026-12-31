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

import com.codename1.components.ClearableTextField;
import com.codename1.components.EmptyState;
import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.ComboBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Design to forms in four steps: choose the design, choose the screens in it (each becomes a
/// form of its own; a phone and a tablet frame of one screen become one adaptive form), review
/// what the import decided, screen by screen, and write the forms into the project.
///
/// `cn1:import-design` and `importDesign` open it when no design is named, or with
/// `-Dcn1.design.gui=true`. Like the workbench it does everything through
/// [DesignImportService], so what it writes is what the headless import writes for the
/// same choices.
public final class ImportWizard {
    /// Where the wizard starts and where it writes. Every field may be null.
    public static final class Config {
        /// The application module the forms are written into (it holds `src/main/css`); null
        /// asks for a directory on the last step.
        public String project;
        /// A design to start from; the first step is then already filled in.
        public String design;
        /// The class name when one screen is imported; with several each is named after its
        /// screen.
        public String className;
        public String packageName;
        /// A frame to preselect alone: an id, a name path or an index path.
        public String frame;
        /// Run on the EDT once the forms were written and the summary dismissed.
        public Runnable onFinish;
    }

    /// Asks the person for a design file; answers the chosen path or null.
    public interface Chooser {
        String choose(String current);
    }

    /// One screen of the design: its frames (a phone frame and its tablet twin when the
    /// design has both), whether it is chosen, and the class it becomes.
    static final class Screen {
        final String name;
        final List<Map<String, Object>> frames = new ArrayList<Map<String, Object>>();
        boolean chosen = true;
        String className;

        Screen(String name) {
            this.name = name;
        }

        Map<String, Object> first() {
            return frames.get(0);
        }
    }

    static final String[] STEPS = {"Design", "Screens", "Review", "Write"};

    private final DesignImportService service;
    private final Config config;
    private final Chooser chooser;
    private final TextField figmaToken = figmaTokenField();
    private final Form form = new Form("Design Import", new BorderLayout());
    private final Container steps = new Container(BoxLayout.x(), "WizardSteps");
    /// The step's own controls, in the bar at the top: the screen under review and the size
    /// of the form on the review step, nothing on the others.
    private final Container tools = new Container(LiveView.row(Component.LEFT), "Container");
    private final Container body = new Container(new BorderLayout(), "Workbench");
    private final Label status = new Label("", "WorkbenchStatus");
    private final Button back = new Button("Back", "WorkbenchButton");
    private final Button next = new Button("Next", "WorkbenchPrimary");
    private final TextField path = new TextField("", "A design file (.sketch, .psd, .svg, .html) or a Figma link", 50, TextField.ANY);
    private final TextField className = new TextField("", "Class name", 24, TextField.ANY);
    private final TextField packageName = new TextField("", "Package", 24, TextField.ANY);
    /// Where the forms go: the module that holds src/main/java. The package names the folder
    /// below it, so only the application is chosen, never a directory.
    private String projectDir;
    private final Label into = new Label("", "WorkbenchHint");
    private final TextField filter = new TextField("", "Filter screens by name", 30, TextField.ANY);
    /// Made once: wrapping the field again on a second visit to the step would find it
    /// still inside the first wrapper.
    private final ClearableTextField filterBox;
    /// The screen cards; the filter refills it without rebuilding the page around the field.
    private final Container grid = new Container(GridLayout.autoFit(), "Container");
    private final Map<String, Image> thumbs = new HashMap<String, Image>();
    private Workbench workbench;
    private final List<Screen> screens = new ArrayList<Screen>();
    /// The screen the session holds now.
    private Screen active;
    private String openedPath;
    private int step = -1;
    private boolean finished;
    private boolean writing;

    public ImportWizard(DesignImportService service, Config config, Chooser chooser) {
        this.service = service;
        this.config = config;
        this.chooser = chooser;
        form.setUIID("Workbench");
        Button smaller = icon(FontImage.MATERIAL_TEXT_DECREASE, "Smaller text");
        smaller.addActionListener(e -> DesignImportApp.zoomText(1 / 1.15));
        Button bigger = icon(FontImage.MATERIAL_TEXT_INCREASE, "Bigger text");
        bigger.addActionListener(e -> DesignImportApp.zoomText(1.15));
        Button help = icon(FontImage.MATERIAL_HELP_OUTLINE, "Show me around this step");
        help.addActionListener(e -> tour());
        Container header = BorderLayout.centerEastWest(tools, FlowLayout.encloseRightMiddle(help, smaller, bigger), null);
        header.setUIID("WizardHeader");
        form.add(BorderLayout.NORTH, header);
        form.add(BorderLayout.CENTER, body);
        // One line at the bottom: where the import is, what it says, and the way on.
        // A box, not a FlowLayout: Next turns into "Write 132 forms" on the last step, and a flow
        // measured at the width it had for "Next" wrapped the two buttons and doubled the bar.
        Container nav = BorderLayout.centerEastWest(status, BoxLayout.encloseXNoGrow(back, next), steps);
        nav.setUIID("WorkbenchBottom");
        form.add(BorderLayout.SOUTH, nav);
        back.addActionListener(e -> go(step == 2 && screens.size() < 2 ? 0 : step - 1));
        next.addActionListener(e -> forward());
        path.setUIID("WorkbenchField");
        className.setUIID("WorkbenchField");
        packageName.setUIID("WorkbenchField");
        packageName.addDataChangedListener((t, i) -> updateInto());
        filter.setUIID("WorkbenchField");
        filterBox = ClearableTextField.wrap(filter);
        filter.addDataChangedListener((t, i) -> {
            if (step == 1) {
                fillGrid();
                // A new filter starts at the top of its results: the old scroll position could
                // leave the matches above the view and read as "nothing found".
                Container sc = grid.getParent();
                if (sc != null) {
                    boolean smooth = sc.isSmoothScrolling();
                    sc.setSmoothScrolling(false);
                    sc.scrollRectToVisible(0, 0, 1, 1, sc);
                    sc.setSmoothScrolling(smooth);
                }
                form.revalidateLater();
            }
        });
        if (config.design != null) {
            path.setText(config.design);
        }
        if (config.packageName != null) {
            packageName.setText(config.packageName);
        }
        if (config.project != null) {
            useProject(config.project);
        }
    }

    /// Walks the current step with coach marks: what each part of the page is for.
    void tour() {
        if (step == 2) {
            com.codename1.components.CoachMarks.resetShowOnce(Workbench.TOUR);
            if (workbench != null) {
                workbench.tour();
            }
            return;
        }
        com.codename1.components.CoachMarks t = new com.codename1.components.CoachMarks(form);
        switch (step) {
            case 0:
                t.add(path, "The design", "A Sketch, Photoshop or SVG file, an HTML prototype, or a Figma link:"
                        + " in Figma, Share > Copy link.");
                t.add(figmaToken, "Figma access", "A Figma link is read through Figma's API with your personal access"
                        + " token. It is used only to read the file and is never saved.");
                t.add(steps, "Four steps", "Choose the design, pick its screens, review what each became, and write"
                        + " the forms into this project.");
                break;
            case 1:
                t.add(filterBox, "Find a screen", "Filter the design's screens by name.");
                t.add(grid, "Pick the screens", "Each chosen screen becomes a form. A phone and a tablet frame of"
                        + " the same screen become one form that adapts.");
                break;
            default:
                t.add(packageName, "Where it goes", "The package of the generated forms, taken from the project.");
                t.add(into, "Into the project", "The base classes and CSS are rewritten on every import; the"
                        + " subclasses are yours to edit.");
                break;
        }
        t.add(next, "On to the next step", step == STEPS.length - 1 ? "Write the forms, their CSS, images and"
                + " tests." : "Move on when this step is done.");
        t.show();
    }

    private static Button icon(char material, String tip) {
        Button b = new Button("", "WorkbenchIcon");
        FontImage.setMaterialIcon(b, material);
        b.setTooltip(tip);
        return b;
    }

    public Form getForm() {
        return form;
    }

    /// Shows the form at its first step, or straight at the screen step when a design was
    /// named and opens.
    public void start() {
        form.show();
        go(0);
        if (config.design != null && open()) {
            go(screens.size() < 2 ? 2 : 1);
        }
    }

    int step() {
        return step;
    }

    boolean finished() {
        return finished;
    }

    List<Screen> screens() {
        return screens;
    }

    Workbench workbench() {
        return workbench;
    }

    static boolean isDesign(String name) {
        String n = Text.lower(name);
        return DesignImportService.figmaKey(name) != null || n.endsWith(".json") || n.endsWith(".sketch") || n.endsWith(".psd") || n.endsWith(".svg")
                || HtmlPrototypeReader.handles(name);
    }

    void forward() {
        if (finished) {
            if (config.onFinish != null) {
                config.onFinish.run();
            }
            return;
        }
        if (writing) {
            return;
        }
        switch (step) {
            case 0:
                if (open()) {
                    go(screens.size() < 2 ? 2 : 1);
                }
                break;
            case 1:
                if (chosen().isEmpty()) {
                    status.setText("Choose at least one screen.");
                    form.revalidateLater();
                    return;
                }
                go(2);
                break;
            case 2:
                go(3);
                break;
            default:
                write();
                break;
        }
    }

    void go(int s) {
        step = Math.max(0, Math.min(STEPS.length - 1, s));
        steps.removeAll();
        for (int i = 0; i < STEPS.length; i++) {
            if (i > 0) {
                Label sep = new Label("", "WizardStep");
                FontImage.setMaterialIcon(sep, FontImage.MATERIAL_CHEVRON_RIGHT);
                steps.add(sep);
            }
            Button l = new Button((i + 1) + "  " + STEPS[i], i == step ? "WizardStepOn"
                    : i < step ? "WizardStepDone" : "WizardStep");
            if (i < step) {
                // A step already passed is a way back to it.
                FontImage.setMaterialIcon(l, FontImage.MATERIAL_CHECK_CIRCLE);
                final int to = i;
                l.addActionListener(e -> go(to));
                l.setTooltip("Back to " + STEPS[i]);
            } else {
                l.setEnabled(i == step);
                l.setFocusable(false);
            }
            steps.add(l);
        }
        body.removeAll();
        tools.removeAll();
        back.setVisible(step > 0);
        next.setText(step == STEPS.length - 1 ? writeLabel() : "Next");
        switch (step) {
            case 0:
                body.add(BorderLayout.CENTER, designPage());
                break;
            case 1:
                body.add(BorderLayout.CENTER, screenPage());
                break;
            case 2:
                if (workbench == null) {
                    workbench = new Workbench(service);
                    workbench.reportTo(status);
                }
                Container review = new Container(new BorderLayout(), "Workbench");
                if (chosen().size() > 1) {
                    tools.add(screenSwitcher());
                }
                review.add(BorderLayout.CENTER, workbench.embed());
                tools.add(detached(workbench.liveView().controls()));
                body.add(BorderLayout.CENTER, review);
                List<Screen> c = chosen();
                if (active == null || !c.contains(active)) {
                    scope(c.isEmpty() ? null : c.get(0));
                }
                workbench.showSession();
                status.setText("Click any element to see what it became; the guide on the right walks the doubts.");
                CN.callSerially(() -> {
                    if (step == 2 && workbench != null) {
                        workbench.tour();
                    }
                });
                break;
            default:
                body.add(BorderLayout.CENTER, writePage());
                break;
        }
        form.revalidateLater();
    }

    private String writeLabel() {
        int n = chosen().size();
        return n > 1 ? "Write " + n + " forms" : "Write the form";
    }

    private Container page(String heading, String hint) {
        Container c = new Container(BoxLayout.y(), "WizardPage");
        c.add(new Label(heading, "WizardHeading"));
        c.add(new SpanLabel(hint, "WorkbenchHint"));
        c.setScrollableY(true);
        return c;
    }

    private Component designPage() {
        EmptyState empty = new EmptyState(FontImage.MATERIAL_UPLOAD_FILE, "Choose a design",
                "A Figma link, a Sketch (.sketch), Photoshop (.psd) or SVG file, or a React/HTML prototype (.html)."
                        + " It is read here; nothing is uploaded anywhere.");
        if (chooser != null) {
            empty.setAction("Browse...", e -> {
                String f = chooser.choose(path.getText());
                if (f != null) {
                    path.setText(f);
                    forward();
                }
            });
        }
        Container c = new Container(BoxLayout.y(), "WizardPage");
        c.add(empty);
        // The field outlives the page: Back rebuilds the page around the same one.
        path.remove();
        Container row = BorderLayout.center(path);
        row.add(BorderLayout.NORTH, new Label("Or paste its path, or a Figma link", "WorkbenchFieldLabel"));
        c.add(row);
        // Figma's API needs the user's token. It lives in this field for the session and goes
        // only to api.figma.com; FIGMA_TOKEN in the environment fills it in.
        figmaToken.remove();
        Container tok = BorderLayout.center(figmaToken);
        tok.add(BorderLayout.NORTH, new Label("Figma personal access token (for a Figma link)", "WorkbenchFieldLabel"));
        tok.add(BorderLayout.SOUTH, new SpanLabel("To get a token: in Figma, open the account menu (your name,"
                + " top left) > Settings > Security. Under Personal access tokens choose Generate new token, give"
                + " it read access to File content, and copy it here; Figma shows it only once. To get the link:"
                + " open the file and choose Share > Copy link. The token is used only to read the file and is"
                + " never saved.", "WorkbenchHint"));
        c.add(tok);
        status.setText(config.project == null ? "" : "The forms will be written into " + config.project);
        return c;
    }

    /// Opens the design in the path field and lists its screens. Answers false, having said
    /// why, when it cannot.
    private boolean open() {
        String file = path.getText().trim();
        if (file.length() == 0) {
            status.setText("Choose a design first.");
            return false;
        }
        if (!isDesign(file)) {
            status.setText("That is not a Figma link, or a .sketch, .psd, .svg or .html file.");
            return false;
        }
        if (file.equals(openedPath) && service.getSession() != null) {
            return true;
        }
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("path", file);
        if (figmaToken.getText().trim().length() > 0) {
            a.put("figmaToken", figmaToken.getText().trim());
        }
        a.put("options", new LinkedHashMap<String, Object>());
        // Figma is read over the network and a large file takes a while: say so, so the
        // wizard does not look stuck. The read waits in invokeAndBlock, so this paints.
        status.setText(DesignImportService.figmaKey(file) != null ? "Reading the design from Figma..."
                : "Reading the design...");
        form.revalidate();
        Map<String, Object> opened = service.call("open", a);
        if (!ok(opened)) {
            return false;
        }
        if (opened.get("note") instanceof String) {
            com.codename1.components.ToastBar.showInfoMessage((String) opened.get("note"));
        }
        openedPath = file;
        thumbs.clear();
        active = null;
        screens.clear();
        screens.addAll(group(frames(service.call("frames", null))));
        name(screens, "");
        if (config.frame != null) {
            for (Screen s : screens) {
                s.chosen = false;
                for (Map<String, Object> f : s.frames) {
                    if (config.frame.equals(f.get("path")) || config.frame.equals(f.get("id"))) {
                        s.chosen = true;
                    }
                }
            }
        }
        if (screens.size() == 1 && config.className != null) {
            screens.get(0).className = config.className;
        }
        if (screens.isEmpty()) {
            // Nothing looks like a screen; the import takes the whole document.
            return ok(service.call("run", null));
        }
        return true;
    }

    /// The frames in the answer of the `frames` operation.
    static List<Map<String, Object>> frames(Map<String, Object> answer) {
        List<Map<String, Object>> frames = new ArrayList<Map<String, Object>>();
        Object fs = answer.get("frames");
        if (fs instanceof List) {
            for (Object f : (List<?>) fs) {
                if (f instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) f;
                    frames.add(m);
                }
            }
        }
        return frames;
    }

    /// A phone frame and a tablet frame with the same name (less the form factor words) are
    /// one screen; every other frame is a screen of its own.
    static List<Screen> group(List<Map<String, Object>> frames) {
        List<Screen> out = new ArrayList<Screen>();
        Map<String, Screen> byStem = new HashMap<String, Screen>();
        for (Map<String, Object> f : frames) {
            String name = f.get("name") == null ? String.valueOf(f.get("path")) : String.valueOf(f.get("name"));
            String stem = ScopeStage.stem(name);
            Screen s = stem.length() == 0 ? null : byStem.get(stem);
            if (s != null && !hasKind(s, String.valueOf(f.get("kind")))) {
                // One frame per form factor: phone, tablet and desktop of one screen.
                s.frames.add(f);
                continue;
            }
            s = new Screen(name);
            s.frames.add(f);
            out.add(s);
            if (stem.length() > 0 && !byStem.containsKey(stem)) {
                byStem.put(stem, s);
            }
        }
        return out;
    }

    private static boolean hasKind(Screen s, String kind) {
        for (Map<String, Object> f : s.frames) {
            if (kind.equals(String.valueOf(f.get("kind")))) {
                return true;
            }
        }
        return false;
    }

    /// A class per screen, `prefix` and the screen's name, never two alike -- not in case
    /// either, since the class names files and images.
    static void name(List<Screen> screens, String prefix) {
        Set<String> used = new HashSet<String>();
        for (Screen s : screens) {
            String base = Text.pascal(ScopeStage.stem(s.name).length() > 0 ? s.name : "Screen");
            if (base.length() == 0 || !Character.isJavaIdentifierStart(base.charAt(0))) {
                base = "Screen" + base;
            }
            if (base.endsWith("Form")) {
                base = base.substring(0, base.length() - 4);
            }
            String n = prefix + base + "Form";
            for (int i = 2; !used.add(Text.lower(n)); i++) {
                n = prefix + base + i + "Form";
            }
            s.className = n;
        }
    }

    List<Screen> chosen() {
        List<Screen> out = new ArrayList<Screen>();
        for (Screen s : screens) {
            if (s.chosen) {
                out.add(s);
            }
        }
        return out;
    }

    /// Puts one screen in the session and runs the import on it.
    boolean scope(Screen s) {
        active = s; // NOPMD LateCallback - the wizard shows one screen at a time
        return ok(service.call("options", scopeOptions(s, packageName.getText().trim()))) && ok(service.call("run", null));
    }

    /// The arguments of the `options` operation that put one screen in the session; a null
    /// screen leaves the choice of frames to the import, and an empty package keeps the one set.
    static Map<String, Object> scopeOptions(Screen s, String pkg) {
        List<Object> vs = new ArrayList<Object>();
        Map<String, Object> set = new LinkedHashMap<String, Object>();
        if (s != null) {
            for (Map<String, Object> f : s.frames) {
                Map<String, Object> v = new LinkedHashMap<String, Object>();
                v.put("scope", f.get("id") != null ? f.get("id") : f.get("path"));
                v.put("kind", String.valueOf(f.get("kind")));
                vs.add(v);
            }
            set.put("className", s.className);
        }
        set.put("variants", vs);
        if (pkg.length() > 0) {
            set.put("packageName", pkg);
        }
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("set", set);
        return a;
    }

    // ---- the screens step ----

    private Component screenPage() {
        Container c = new Container(new BorderLayout(), "WizardPage");
        Container head = new Container(BoxLayout.y(), "Container");
        head.add(new Label("Choose the screens", "WizardHeading"));
        head.add(new SpanLabel("Each screen becomes a form of its own. A phone frame and a tablet frame of the same"
                + " screen become one form that adapts between them.", "WorkbenchHint"));
        Button all = new Button("Select all", "WorkbenchLink");
        all.addActionListener(e -> {
            for (Screen s : visible()) {
                s.chosen = true;
            }
            go(1);
        });
        Button none = new Button("Select none", "WorkbenchLink");
        none.addActionListener(e -> {
            for (Screen s : visible()) {
                s.chosen = false;
            }
            go(1);
        });
        filterBox.remove();
        Container tools = BorderLayout.centerEastWest(filterBox,
                FlowLayout.encloseRightMiddle(new Label(" ", "WorkbenchHint"), all, new Label("  ", "WorkbenchHint"), none), null);
        head.add(tools);
        c.add(BorderLayout.NORTH, head);
        // Cards keep their own height: the grid sits in a scrolling column rather than being
        // stretched over the page.
        grid.remove();
        Container scroll = BoxLayout.encloseY(grid);
        scroll.setScrollableY(true);
        c.add(BorderLayout.CENTER, scroll);
        fillGrid();
        countStatus();
        return c;
    }

    private void fillGrid() {
        grid.removeAll();
        List<Screen> shown = visible();
        for (int i = 0; i < shown.size(); i++) {
            Screen s = shown.get(i);
            if (i < 12 && !thumbs.containsKey(key(s))) {
                Image img = thumbnail(s.first());
                if (img != null) {
                    thumbs.put(key(s), img);
                }
            }
            grid.add(card(s));
        }
        thumbnails(new ArrayList<Screen>(shown), 0);
    }

    private List<Screen> visible() {
        String q = Text.lower(filter.getText().trim());
        List<Screen> out = new ArrayList<Screen>();
        for (Screen s : screens) {
            if (q.length() == 0 || Text.lower(s.name).indexOf(q) >= 0) {
                out.add(s);
            }
        }
        return out;
    }

    private void countStatus() {
        int n = chosen().size();
        status.setText(n + " of " + screens.size() + " screens chosen");
        next.setText(step == STEPS.length - 1 ? writeLabel() : "Next");
    }

    private Component card(final Screen s) {
        final Container card = new Container(new BorderLayout(), s.chosen ? "WizardCardOn" : "WizardCard");
        final Label thumb = new Label("", "WizardThumb");
        thumb.getAllStyles().setAlignment(Component.CENTER);
        int tw = CN.convertToPixels(24);
        int th = CN.convertToPixels(40);
        thumb.setPreferredW(tw + thumb.getStyle().getHorizontalPadding());
        thumb.setPreferredH(th);
        Image cached = thumbs.get(key(s));
        if (cached != null) {
            thumb.setIcon(cached);
        }
        thumb.setName("thumb:" + key(s));
        StringBuilder meta = new StringBuilder();
        for (int i = 0; i < s.frames.size(); i++) {
            Map<String, Object> f = s.frames.get(i);
            if (i > 0) {
                meta.append(" + ");
            }
            meta.append(f.get("kind"));
            Object b = f.get("bounds");
            if (b instanceof List && ((List<?>) b).size() == 4) {
                meta.append(' ').append(num(((List<?>) b).get(2))).append('x').append(num(((List<?>) b).get(3)));
            }
        }
        Label name = new Label(s.name, "WizardCardName");
        Label check = new Label("", "WizardCardMeta");
        FontImage.setMaterialIcon(check, s.chosen ? FontImage.MATERIAL_CHECK_BOX : FontImage.MATERIAL_CHECK_BOX_OUTLINE_BLANK);
        Container text = BoxLayout.encloseY(name, new Label(meta.toString(), "WizardCardMeta"));
        card.add(BorderLayout.CENTER, FlowLayout.encloseCenter(thumb));
        card.add(BorderLayout.SOUTH, BorderLayout.centerEastWest(text, check, null));
        Button lead = new Button();
        lead.setUIID("Container");
        lead.addActionListener(e -> {
            s.chosen = !s.chosen;
            card.setUIID(s.chosen ? "WizardCardOn" : "WizardCard");
            FontImage.setMaterialIcon(check, s.chosen ? FontImage.MATERIAL_CHECK_BOX
                    : FontImage.MATERIAL_CHECK_BOX_OUTLINE_BLANK);
            countStatus();
            form.revalidateLater();
        });
        card.add(BorderLayout.NORTH, lead);
        card.setLeadComponent(lead);
        return card;
    }

    private static String key(Screen s) {
        return String.valueOf(s.first().get("id"));
    }

    /// Renders the thumbnails a few at a time, so a design with a hundred screens shows its
    /// grid at once and fills it in rather than freezing while it draws them all.
    private void thumbnails(final List<Screen> todo, final int from) {
        if (from >= todo.size() || step != 1) {
            return;
        }
        int end = Math.min(todo.size(), from + 6);
        for (int i = from; i < end; i++) {
            Screen s = todo.get(i);
            String k = key(s);
            Image img = thumbs.get(k);
            if (img == null) {
                img = thumbnail(s.first());
                if (img != null) {
                    thumbs.put(k, img);
                }
            }
            Label l = (Label) find(body, "thumb:" + k);
            if (l != null && img != null && l.getIcon() == null) {
                l.setIcon(img);
            }
        }
        form.revalidateLater();
        CN.callSerially(() -> thumbnails(todo, end));
    }

    private Image thumbnail(Map<String, Object> frame) {
        ImportSession s = service.getSession();
        Object b = frame.get("bounds");
        if (s == null || !(b instanceof List) || ((List<?>) b).size() != 4) {
            return null;
        }
        List<?> bl = (List<?>) b;
        ImportSession.Variant v = new ImportSession.Variant(String.valueOf(frame.get("id")), ImportSession.Kind.PHONE);
        v.originX = dbl(bl.get(0));
        v.originY = dbl(bl.get(1));
        v.width = Math.max(1, dbl(bl.get(2)));
        v.height = Math.max(1, dbl(bl.get(3)));
        int tw = CN.convertToPixels(24);
        int th = CN.convertToPixels(40);
        double f = Math.min(tw / v.width, th / v.height);
        int w = Math.max(1, (int) (v.width * f));
        int h = Math.max(1, (int) (v.height * f));
        // Text drawn straight at a few pixels a line runs its glyphs together; drawn at three
        // times the size and scaled down, it reads as a smooth, faithful miniature.
        Image big = Preview.designImage(s, v, w * 3, h * 3);
        return big == null ? null : big.scaled(w, h);
    }

    private static double dbl(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : 0;
    }

    private static Component find(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static String num(Object o) {
        return o instanceof Number ? String.valueOf(Math.round(((Number) o).doubleValue())) : String.valueOf(o);
    }

    // ---- the review step ----

    /// A compact drop-down of the chosen screens, numbered, beside previous and next: every
    /// screen is two clicks away and the bar stays one line high however many there are.
    private Component screenSwitcher() {
        final List<Screen> c = chosen();
        int at = Math.max(0, c.indexOf(active));
        final ComboBox<String> pick = new ComboBox<String>();
        pick.setUIID("WizardScreenPick");
        pick.setName("screens");
        for (int i = 0; i < c.size(); i++) {
            Screen sc = c.get(i);
            pick.addItem((i + 1) + ". " + sc.name + (sc.frames.size() > 1 ? "  (" + sc.frames.size() + " sizes)" : ""));
        }
        pick.setSelectedIndex(at);
        pick.addActionListener(e -> {
            int i = pick.getSelectedIndex();
            if (i >= 0 && i < c.size()) {
                show(c.get(i));
            }
        });
        Button prev = icon(FontImage.MATERIAL_CHEVRON_LEFT, "Previous screen");
        prev.setEnabled(at > 0);
        prev.addActionListener(e -> show(c.get(Math.max(0, c.indexOf(active) - 1))));
        Button nxt = icon(FontImage.MATERIAL_CHEVRON_RIGHT, "Next screen");
        nxt.setEnabled(at < c.size() - 1);
        nxt.addActionListener(e -> show(c.get(Math.min(c.size() - 1, c.indexOf(active) + 1))));
        Container bar = new Container(LiveView.row(Component.LEFT));
        bar.addAll(new Label("Screen", "WorkbenchHint"), prev, pick, nxt, new Label("of " + c.size(), "WorkbenchHint"));
        bar.setUIID("Container");
        return bar;
    }

    /// Reviews another of the chosen screens. Changes made to the last one are kept: they
    /// are overrides on its own layers, which the session holds for every screen.
    void show(Screen s) {
        if (s == active) { // NOPMD CompareObjectsWithEquals - identity
            return;
        }
        scope(s);
        go(2);
    }

    // ---- the write step ----

    private Component writePage() {
        List<Screen> c = chosen();
        Container p = page(c.size() > 1 ? "Write " + c.size() + " forms" : "Write the form",
                "The base classes and the stylesheets are rewritten by every import; the subclasses are yours to"
                        + " edit and are written only the first time.");
        ImportSession s = service.getSession();
        if (packageName.getText().length() == 0 && s != null && s.getCode() != null) {
            packageName.setText(s.getCode().packageName);
        }
        if (c.size() <= 1) {
            Screen one = c.isEmpty() ? null : c.get(0);
            if (className.getText().length() == 0) {
                className.setText(one != null ? one.className : s != null && s.getCode() != null ? s.getCode().className : "");
            }
            p.add(new Label("Class", "WorkbenchFieldLabel"));
            p.add(detached(className));
        }
        p.add(new Label("Package", "WorkbenchFieldLabel"));
        p.add(detached(packageName));
        p.add(new Label("Into", "WorkbenchFieldLabel"));
        updateInto();
        p.add(detached(into));
        if (c.size() > 1) {
            p.add(new Label("Forms", "WorkbenchFieldLabel"));
            for (Screen sc : c) {
                p.add(new Label(sc.className + "   from \"" + sc.name + "\"", "WorkbenchHint"));
            }
        }
        countStatus();
        return p;
    }

    /// Takes an application's folder: the module that holds its sources (`common` in a Maven
    /// project) and, when no package is set yet, the application's own package.
    void useProject(String folder) {
        File f = new File(folder);
        File common = new File(f, "common");
        File module = new File(common, "src/main").isDirectory() ? common : f;
        projectDir = module.getAbsolutePath();
        if (packageName.getText().trim().length() == 0) {
            String pkg = appPackage(module, f);
            if (pkg != null) {
                packageName.setText(pkg);
            }
        }
        updateInto();
    }

    /// The package in codenameone_settings.properties, or null.
    static String appPackage(File... dirs) {
        for (File d : dirs) {
            File props = new File(d, "codenameone_settings.properties");
            if (props.isFile()) {
                java.util.Properties p = new java.util.Properties();
                try (java.io.InputStream in = new java.io.FileInputStream(props)) {
                    p.load(in);
                } catch (java.io.IOException e) {
                    continue;
                }
                String pkg = p.getProperty("codename1.packageName");
                if (pkg != null && pkg.trim().length() > 0) {
                    return pkg.trim();
                }
            }
        }
        return null;
    }

    private static TextField figmaTokenField() {
        TextField t = new TextField("", "figd_...", 30, TextField.PASSWORD);
        String env = System.getenv("FIGMA_TOKEN");
        if (env != null) {
            t.setText(env);
        }
        return t;
    }

    TextField filterField() {
        return filter;
    }

    Container screenGrid() {
        return grid;
    }

    String intoText() {
        return into.getText();
    }

    void setPackage(String pkg) {
        packageName.setText(pkg);
        updateInto();
    }

    private void updateInto() {
        if (projectDir == null) {
            into.setText("No Codename One project: the tool is started from one, by cn1:import-design.");
            return;
        }
        String pkg = packageName.getText().trim();
        into.setText(new File(projectDir, "src/main/java" + (pkg.length() == 0 ? "" : "/" + pkg.replace('.', '/')))
                .getPath());
        if (into.getParent() != null) {
            into.getParent().revalidateLater();
        }
    }

    /// The fields outlive the page: a second visit to it (Back, then Next again) builds a new
    /// page while the old one still holds them, and adding them again threw.
    private static Component detached(Component c) {
        if (c.getParent() != null) {
            c.remove();
        }
        return c;
    }

    private void write() {
        final String dir = projectDir == null ? "" : projectDir;
        if (dir.length() == 0) {
            status.setText("There is no Codename One project to write into.");
            form.revalidateLater();
            return;
        }
        final List<Screen> c = chosen();
        if (c.size() <= 1 && className.getText().trim().length() > 0) {
            if (c.isEmpty()) {
                Map<String, Object> set = new LinkedHashMap<String, Object>();
                set.put("className", className.getText().trim());
                Map<String, Object> a = new LinkedHashMap<String, Object>();
                a.put("set", set);
                if (!ok(service.call("options", a))) {
                    return;
                }
            } else {
                c.get(0).className = className.getText().trim();
            }
        }
        writing = true;
        next.setEnabled(false);
        back.setEnabled(false);
        writeFrom(c, 0, dir, new ArrayList<String>());
    }

    /// Writes one screen and schedules the next, so the window says how far it got.
    private void writeFrom(final List<Screen> c, final int i, final String dir, final List<String> done) {
        if (i >= c.size() && !c.isEmpty()) {
            done(dir, done);
            return;
        }
        Screen s = c.isEmpty() ? null : c.get(i);
        status.setText(c.size() > 1 ? "Writing " + (i + 1) + " of " + c.size() + ": " + s.className : "Writing...");
        status.getParent().revalidateLater();
        if (s != null && !scope(s)) {
            fail();
            return;
        }
        if (s == null && !ok(service.call("run", null))) {
            fail();
            return;
        }
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        e.put("dir", new File(dir).getAbsolutePath());
        Map<String, Object> r = service.call("emit", e);
        if (!ok(r)) {
            fail();
            return;
        }
        report(s, r.get("written"), done);
        if (c.isEmpty()) {
            done(dir, done);
            return;
        }
        CN.callSerially(() -> writeFrom(c, i + 1, dir, done));
    }

    private void fail() {
        writing = false;
        next.setEnabled(true);
        back.setEnabled(true);
    }

    private void report(Screen s, Object written, List<String> done) {
        ImportSession session = service.getSession();
        GeneratedCode code = session.getCode();
        String cls = code.packageName + "." + code.className;
        System.out.println("Imported " + (s == null ? new File(openedPath).getName() : "\"" + s.name + "\"") + " as " + cls);
        done.add(cls);
        if (written instanceof List) {
            for (Object f : (List<?>) written) {
                System.out.println("  wrote " + f);
            }
        }
        for (Issue is : session.getIssues()) {
            if (!is.resolved) {
                System.out.println("  " + is.severity + " [" + is.stage + "] " + is.message);
            }
        }
        System.out.flush();
    }

    private void done(String dir, List<String> classes) {
        writing = false;
        Container c = page("Done", (classes.size() == 1 ? classes.get(0) + " was" : classes.size() + " forms were")
                + " written into " + dir + ".");
        for (String cls : classes) {
            Label l = new Label(cls, "WorkbenchHint");
            FontImage.setMaterialIcon(l, FontImage.MATERIAL_CHECK_CIRCLE);
            c.add(l);
        }
        body.removeAll();
        body.add(BorderLayout.CENTER, c);
        back.setVisible(false);
        next.setEnabled(true);
        next.setText("Close");
        finished = true;
        status.setText("");
        form.revalidateLater();
    }

    private boolean ok(Map<String, Object> r) {
        if (r != null && r.get("error") != null) {
            status.setText(String.valueOf(r.get("error")));
            form.revalidateLater();
            return false;
        }
        return true;
    }
}
