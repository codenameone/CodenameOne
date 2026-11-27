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

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.ButtonGroup;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.RadioButton;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Design to form in four steps: choose the design, choose the screen in it, review what the
/// import decided (the workbench, where any role, layout or style can be changed and any issue
/// accepted), and write the form into the project.
///
/// `cn1:import-design` and `importDesign` open it when no design is named, or with
/// `-Dcn1.design.gui=true`. Like the workbench it does everything through
/// [DesignImportService], so what it writes is what the headless import writes for the
/// same choices.
public final class ImportWizard {
    /// Where the wizard starts and where it writes. Every field may be null.
    public static final class Config {
        /// The application module the form is written into (it holds `src/main/css`); null
        /// asks for a directory on the last step.
        public String project;
        /// A design to start from; the first step is then already filled in.
        public String design;
        public String className;
        public String packageName;
        /// A frame to preselect: an id, a name path or an index path.
        public String frame;
        /// Run on the EDT once the form was written and the summary dismissed.
        public Runnable onFinish;
    }

    /// Asks the person for a design file; answers the chosen path or null.
    public interface Chooser {
        String choose(String current);
    }

    static final String[] STEPS = {"Design", "Screen", "Review", "Write"};

    private final DesignImportService service;
    private final Config config;
    private final Chooser chooser;
    private final Form form = new Form("Design Import", new BorderLayout());
    private final Container steps = new Container(new GridLayout(1, STEPS.length), "WizardSteps");
    private final Container body = new Container(new BorderLayout(), "Workbench");
    private final Label status = new Label("", "WorkbenchStatus");
    private final Button back = new Button("Back", "WorkbenchButton");
    private final Button next = new Button("Next", "WorkbenchPrimary");
    private final TextField path = new TextField("", "Design file (.fig, .sketch, .psd, .svg)", 50, TextField.ANY);
    private final TextField className = new TextField("", "Class name", 24, TextField.ANY);
    private final TextField packageName = new TextField("", "Package", 24, TextField.ANY);
    private final TextField outDir = new TextField("", "Directory to write into", 50, TextField.ANY);
    private Workbench workbench;
    private List<Map<String, Object>> frames = new ArrayList<Map<String, Object>>();
    private String chosenFrame;
    private String openedPath;
    private int step = -1;
    private boolean finished;

    public ImportWizard(DesignImportService service, Config config, Chooser chooser) {
        this.service = service;
        this.config = config;
        this.chooser = chooser;
        form.setUIID("Workbench");
        form.add(BorderLayout.NORTH, steps);
        form.add(BorderLayout.CENTER, body);
        Container nav = BorderLayout.centerEastWest(status, FlowLayout.encloseRight(back, next), null);
        nav.setUIID("WorkbenchBottom");
        form.add(BorderLayout.SOUTH, nav);
        back.addActionListener(e -> go(step == 2 && frames.size() < 2 ? 0 : step - 1));
        next.addActionListener(e -> forward());
        path.setUIID("WorkbenchField");
        className.setUIID("WorkbenchField");
        packageName.setUIID("WorkbenchField");
        outDir.setUIID("WorkbenchField");
        if (config.design != null) {
            path.setText(config.design);
        }
        if (config.project != null) {
            outDir.setText(config.project);
        }
        chosenFrame = config.frame;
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
            go(frames.size() < 2 ? 2 : 1);
        }
    }

    int step() {
        return step;
    }

    static boolean isDesign(String name) {
        String n = Text.lower(name);
        return n.endsWith(".fig") || n.endsWith(".sketch") || n.endsWith(".psd") || n.endsWith(".svg");
    }

    void forward() {
        if (finished) {
            if (config.onFinish != null) {
                config.onFinish.run();
            }
            return;
        }
        switch (step) {
            case 0:
                if (open()) {
                    go(frames.size() < 2 ? 2 : 1);
                }
                break;
            case 1:
            case 2:
                go(step + 1);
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
            steps.add(new Label((i + 1) + "  " + STEPS[i], i == step ? "WizardStepOn"
                    : i < step ? "WizardStepDone" : "WizardStep"));
        }
        body.removeAll();
        back.setVisible(step > 0);
        next.setText(step == STEPS.length - 1 ? "Write the form" : "Next");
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
                }
                body.add(BorderLayout.CENTER, workbench.embed());
                workbench.showSession();
                status.setText("Change anything that is wrong, accept what is fine, then go on.");
                break;
            default:
                body.add(BorderLayout.CENTER, writePage());
                break;
        }
        form.revalidateLater();
    }

    private Container page(String heading, String hint) {
        Container c = new Container(BoxLayout.y(), "WizardPage");
        c.add(new Label(heading, "WizardHeading"));
        c.add(new SpanLabel(hint, "WorkbenchHint"));
        c.setScrollableY(true);
        return c;
    }

    private Component designPage() {
        Container c = page("Choose a design",
                "A Figma (.fig), Sketch (.sketch), Photoshop (.psd) or SVG file. The import reads it here;"
                        + " nothing is uploaded anywhere.");
        Button browse = new Button("Browse...", "WorkbenchButton");
        browse.setEnabled(chooser != null);
        browse.addActionListener(e -> {
            String f = chooser.choose(path.getText());
            if (f != null) {
                path.setText(f);
                forward();
            }
        });
        c.add(BorderLayout.centerEastWest(path, browse, null));
        status.setText(config.project == null ? "" : "The form will be written into " + config.project);
        return c;
    }

    /// Opens the design in the path field and runs the import once, with the automatic
    /// choice of screen. Answers false, having said why, when it cannot.
    private boolean open() {
        String file = path.getText().trim();
        if (file.length() == 0) {
            status.setText("Choose a design first.");
            return false;
        }
        if (!isDesign(file)) {
            status.setText("That is not a .fig, .sketch, .psd or .svg file.");
            return false;
        }
        if (file.equals(openedPath) && service.getSession() != null) {
            return true;
        }
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("path", file);
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        if (config.className != null) {
            o.put("className", config.className);
        }
        if (config.packageName != null) {
            o.put("packageName", config.packageName);
        }
        a.put("options", o);
        if (!ok(service.call("open", a))) {
            return false;
        }
        openedPath = file;
        frames = new ArrayList<Map<String, Object>>();
        Object fs = service.call("frames", null).get("frames");
        if (fs instanceof List) {
            for (Object f : (List<?>) fs) {
                if (f instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) f;
                    frames.add(m);
                }
            }
        }
        return scope(chosenFrame);
    }

    /// Imports the given frame alone, or lets the import choose (and pair a phone frame with
    /// its tablet twin) for null.
    boolean scope(String frame) {
        chosenFrame = frame;
        List<Object> vs = new ArrayList<Object>();
        if (frame != null) {
            Map<String, Object> v = new LinkedHashMap<String, Object>();
            v.put("scope", frame);
            v.put("kind", kindOf(frame));
            vs.add(v);
        }
        Map<String, Object> set = new LinkedHashMap<String, Object>();
        set.put("variants", vs);
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("set", set);
        return ok(service.call("options", a)) && ok(service.call("run", null));
    }

    private String kindOf(String frame) {
        for (Map<String, Object> f : frames) {
            if (frame.equals(f.get("path")) || frame.equals(f.get("id"))) {
                return String.valueOf(f.get("kind"));
            }
        }
        return "phone";
    }

    private Component screenPage() {
        Container list = page("Choose the screen",
                "The design holds " + frames.size() + " frames. Pick the one to turn into a form, or let"
                        + " the import pick: it takes the most screen-like frame and pairs it with a tablet"
                        + " frame of the same name.");
        final Container shown = new Container(new BorderLayout(), "WorkbenchCanvas");
        ButtonGroup g = new ButtonGroup();
        RadioButton auto = choice("Let the import choose");
        g.add(auto);
        list.add(auto);
        auto.setSelected(chosenFrame == null);
        auto.addActionListener(e -> {
            scope(null);
            showDesign(shown);
        });
        for (final Map<String, Object> f : frames) {
            String p = String.valueOf(f.get("path"));
            Object b = f.get("bounds");
            String size = "";
            if (b instanceof List && ((List<?>) b).size() == 4) {
                // [x, y, width, height] in design pixels
                size = ", " + num(((List<?>) b).get(2)) + " x " + num(((List<?>) b).get(3));
            }
            Object name = f.get("name");
            RadioButton r = choice((name == null ? p : String.valueOf(name)) + "  (" + f.get("kind") + size + ")");
            g.add(r);
            list.add(r);
            r.setSelected(p.equals(chosenFrame) || String.valueOf(f.get("id")).equals(chosenFrame));
            r.addActionListener(e -> {
                scope(p);
                showDesign(shown);
            });
        }
        showDesign(shown);
        Container c = new Container(new GridLayout(1, 2), "Workbench");
        c.add(list);
        c.add(shown);
        return c;
    }

    /// A whole-width row that shows its selection by its colour.
    private static RadioButton choice(String text) {
        RadioButton r = new RadioButton(text);
        r.setToggle(true);
        r.setUIID("WizardChoice");
        return r;
    }

    private static String num(Object o) {
        return o instanceof Number ? String.valueOf(Math.round(((Number) o).doubleValue())) : String.valueOf(o);
    }

    private void showDesign(Container target) {
        target.removeAll();
        ImportSession s = service.getSession();
        if (s != null && !s.variants.isEmpty()) {
            ImportSession.Variant v = s.primary();
            int[] size = Fidelity.size(s, v);
            target.add(BorderLayout.CENTER, new Label(Preview.designImage(s, v, size[0], size[1]), "WorkbenchImage"));
            status.setText(s.variants.size() == 1 ? "1 variant" : s.variants.size() + " variants: phone and tablet");
        }
        target.revalidateLater();
    }

    private Component writePage() {
        ImportSession s = service.getSession();
        Container c = page("Write the form",
                "The base class and the stylesheet are rewritten by every import; the subclass is yours to edit"
                        + " and is written only the first time.");
        if (s != null && s.getCode() != null) {
            if (className.getText().length() == 0) {
                className.setText(s.getCode().className);
            }
            if (packageName.getText().length() == 0) {
                packageName.setText(s.getCode().packageName);
            }
        }
        c.add(new Label("Class", "WorkbenchFieldLabel"));
        c.add(className);
        c.add(new Label("Package", "WorkbenchFieldLabel"));
        c.add(packageName);
        c.add(new Label("Into", "WorkbenchFieldLabel"));
        if (config.project != null) {
            c.add(new Label(config.project, "WorkbenchHint"));
        } else {
            c.add(outDir);
        }
        if (s != null) {
            int open = s.openIssueCount();
            status.setText(open == 0 ? "No open issues." : open + " open issue(s) will be listed in the build log.");
        }
        return c;
    }

    private void write() {
        String dir = config.project != null ? config.project : outDir.getText().trim();
        if (dir.length() == 0) {
            status.setText("Name the directory to write into.");
            return;
        }
        Map<String, Object> set = new LinkedHashMap<String, Object>();
        set.put("className", className.getText().trim());
        set.put("packageName", packageName.getText().trim());
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("set", set);
        if (!ok(service.call("options", a)) || !ok(service.call("run", null))) {
            return;
        }
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        e.put("dir", new File(dir).getAbsolutePath());
        Map<String, Object> r = service.call("emit", e);
        if (!ok(r)) {
            return;
        }
        done(dir, r.get("written"));
    }

    private void done(String dir, Object written) {
        ImportSession s = service.getSession();
        GeneratedCode code = s.getCode();
        System.out.println("Imported " + new File(openedPath).getName() + " as " + code.packageName + "."
                + code.className);
        Container c = page("Done", code.packageName + "." + code.className + " was written into " + dir + ".");
        if (written instanceof List) {
            for (Object f : (List<?>) written) {
                System.out.println("  wrote " + f);
                c.add(new Label(String.valueOf(f), "WorkbenchHint"));
            }
        }
        for (Issue i : s.getIssues()) {
            if (!i.resolved) {
                System.out.println("  " + i.severity + " [" + i.stage + "] " + i.message);
            }
        }
        System.out.flush();
        body.removeAll();
        body.add(BorderLayout.CENTER, c);
        back.setVisible(false);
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
