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
package com.codename1.codevisualizer;

import com.codename1.components.SpanLabel;
import com.codename1.io.Log;
import com.codename1.system.Lifecycle;
import com.codename1.ui.CN;
import com.codename1.ui.AutoCompleteTextField;
import com.codename1.ui.Command;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.util.UITimer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The Code Visualizer: a desktop review tool for what a branch changed, and a map of the
/// code base it changed.
///
/// One window in the platform's own look: a native menu bar, a toolbar, the content and a
/// status bar. The toolbar switches between the summary of the branch, the graph of the
/// classes it changed, and the call graph and flowchart of the method picked last, and
/// narrows all of them to one commit. Back and Forward walk the history like a
/// browser. The model lives behind a `ModelService`, which the desktop launcher supplies;
/// `VisualizerMcp` gives an assistant the same navigation.
public class CodeVisualizer extends Lifecycle {
    private final Ask ask = new Ask(this);
    /// The name of the toolbar switch between every change and only unapproved ones.
    static final String APPROVED_NAME = "Approved changes";
    private Approvals approvals;
    private com.codename1.ui.Button approvedButton;
    private boolean hidingSent = Approvals.isHiding();
    private static ModelService service;
    private static CodeVisualizer instance;

    private final List<Place> history = new ArrayList<Place>();
    private int position = -1;
    /// The method the Calls and Flow modes show: the one picked last.
    private String selectedId;
    private String selectedTitle;
    private boolean selectedChanged;
    private final Map<String, com.codename1.ui.Button> modeButtons = new HashMap<String, com.codename1.ui.Button>();
    private com.codename1.ui.Button commitButton;
    /// The commit focused, or null for the whole branch.
    private Map<String, Object> focusCommit;
    private com.codename1.ui.Button backButton;
    private com.codename1.ui.Button forwardButton;
    private final Map<String, List<int[]>> changedRanges = new HashMap<String, List<int[]>>();
    private final List<Runnable> placeListeners = new ArrayList<Runnable>();
    private final List<Answer> diffWaiters = new ArrayList<Answer>();
    private Form form;
    private Container content;
    private Container noteBox;
    private Label status;
    private Map<String, Object> summary;
    private Map<String, Object> diff;
    private boolean diffRequested;
    private String note;
    private int loadSeq;
    private Component currentMain;
    private String statusText = "";
    private Command darkCommand;
    /// The menu's items for what changed, which need a base.
    private final List<Command> changeCommands = new ArrayList<Command>();
    /// The commit of the comparison the code was last told to follow.
    private String followed;
    private ScreensView screens;

    /// Sets where the model comes from; the launcher calls it before `start()`.
    public static void setService(ModelService s) {
        service = s;
    }

    /// The model in use, which `ask` goes to as well.
    static ModelService service() {
        return service;
    }

    /// The running visualizer, or null before `runApp`.
    public static CodeVisualizer getInstance() {
        return instance;
    }

    @Override
    public void runApp() {
        instance = this;
        com.codename1.ui.TooltipManager.enableTooltips();
        Theme.load();
        buildForm();
        form.show();
        configureMcp();
        if (service == null) {
            showMessage("No code model: launch through cn1:visualize.");
            return;
        }
        showMessage("Indexing " + service.getRoot());
        watchProgress();
        approvals = new Approvals(service.getRoot());
        updateApprovedButton();
        // The first request indexes; with approvals hidden it also leaves them out.
        ask(opening(), a -> {
            summary = a;
            if (Data.error(a) != null) {
                showMessage(Data.error(a));
                return;
            }
            showHome();
            // The first launch offers the tour once the first view has had time to draw.
            com.codename1.ui.util.UITimer.timer(1500, false, form, () -> Tour.offer(this));
            if (hasBase()) {
                diff(d -> { });
            } else {
                setStatus(service.getRoot());
            }
        });
    }

    private String opening() {
        return hasBase() && Approvals.isHiding() ? approvals.hideRequest() : "summary";
    }

    /// Compares the code with commit `sha`, which the screens on show were compared with, when the
    /// window was opened without a base: before the first comparison was made, or before the last.
    void followScreens(String sha) {
        if (sha.length() == 0 || sha.equals(followed)) {
            return;
        }
        followed = sha;
        ask("ui follow " + sha, a -> {
            if (!"true".equals(String.valueOf(a.get("changed")))) {
                return;
            }
            focusCommit = null;
            diff = null;
            diffRequested = false;
            changedRanges.clear();
            hidingSent = Approvals.isHiding();
            for (Command c : changeCommands) {
                c.setEnabled(hasBase());
            }
            rebuild();
            setStatus("Comparing the code with " + service.getBase());
            ask(opening(), s -> {
                summary = s;
                if (Data.error(s) != null) {
                    setStatus(Data.error(s));
                    return;
                }
                diff(d -> { });
            });
        });
    }

    /// Opens the first view, unless one was asked for while the project was being indexed: an
    /// assistant opens the window and asks for a screen at once. Then Back leads to the first view.
    private void showHome() {
        if (position < 0) {
            go(home());
            return;
        }
        history.add(0, home());
        position++;
        updateHistoryButtons();
    }

    private Place home() {
        return hasBase() ? new Place("summary", "", "Summary") : new Place("overview", "", "Code base");
    }

    // ------------------------------------------------------------------ window

    private void buildForm() {
        if (form == null) {
            form = new Form("Code Visualizer", new BorderLayout());
            installCommands();
            ask.install(form);
        }
        content = new Container(new BorderLayout());
        content.setUIID("VizContent");
        noteBox = new Container(new BorderLayout());
        Container main = new Container(new BorderLayout());
        main.setUIID("VizContent");
        main.add(BorderLayout.NORTH, noteBox);
        main.add(BorderLayout.CENTER, content);
        form.add(BorderLayout.CENTER, main);
        form.add(BorderLayout.NORTH, toolbar());
        Container bar = new Container(new BorderLayout());
        bar.setUIID("VizStatusBar");
        status = new Label(statusText, "VizStatusText");
        bar.add(BorderLayout.CENTER, status);
        form.add(BorderLayout.SOUTH, bar);
        Theme.applyScale(form);
    }

    /// The row above the content: history on the left, the view switch in the middle with
    /// the commit picker, and find, text size and theme on the right.
    private Component toolbar() {
        Container bar = new Container(new BorderLayout());
        bar.setUIID("VizToolbar");
        backButton = tool(FontImage.MATERIAL_ARROW_BACK, "Back", this::back);
        forwardButton = tool(FontImage.MATERIAL_ARROW_FORWARD, "Forward", this::forward);
        Container left = new Container(new com.codename1.ui.layouts.FlowLayout(Component.LEFT));
        left.add(backButton);
        left.add(forwardButton);
        Container middle = new Container(new com.codename1.ui.layouts.FlowLayout(Component.CENTER));
        modeButtons.clear();
        Container seg = new Container(new com.codename1.ui.layouts.BoxLayout(com.codename1.ui.layouts.BoxLayout.X_AXIS));
        seg.setUIID("VizSegment");
        seg.setName("Views");
        if (hasBase()) {
            seg.add(mode("summary", "Summary", () -> go(new Place("summary", "", "Summary"))));
            seg.add(mode("highlights", "Highlights", () -> go(new Place("highlights", "0", "Highlights"))));
            seg.add(mode("graph", "Graph", () -> go(new Place("graph", "", "Change graph"))));
        } else {
            seg.add(mode("overview", "Code Base", () -> go(new Place("overview", "", "Code base"))));
        }
        if (service != null && service.hasScreens()) {
            seg.add(mode("screens", "Screens", () -> go(new Place("screens", "", "Screens"))));
        }
        seg.add(mode("calls", "Calls", () -> {
            if (selectedId != null) {
                go(new Place("calls", selectedId, selectedTitle));
            }
        }));
        seg.add(mode("flow", "Flow", () -> {
            if (selectedId != null) {
                go(new Place(selectedChanged ? "change" : "flow", selectedId, selectedTitle));
            }
        }));
        middle.add(seg);
        if (hasBase()) {
            commitButton = new com.codename1.ui.Button("", "VizCommitPicker");
            commitButton.setName("Commits");
            commitButton.setMaterialIcon(FontImage.MATERIAL_COMMIT, 3.5f);
            commitButton.addActionListener(e -> pickCommit());
            updateCommitButton();
            middle.add(commitButton);
        }
        Container right = new Container(new com.codename1.ui.layouts.FlowLayout(Component.RIGHT));
        if (hasBase()) {
            approvedButton = tool(Approvals.isHiding() ? FontImage.MATERIAL_VISIBILITY_OFF
                    : FontImage.MATERIAL_VISIBILITY, APPROVED_NAME, this::toggleApproved);
            updateApprovedButton();
            right.add(approvedButton);
        }
        right.add(ask.button());
        right.add(tool(FontImage.MATERIAL_SEARCH, "Find", this::showFind));
        right.add(tool(FontImage.MATERIAL_TEXT_DECREASE, "Smaller text", () -> setScale(Theme.getScale() - 0.1f)));
        right.add(tool(FontImage.MATERIAL_TEXT_INCREASE, "Bigger text", () -> setScale(Theme.getScale() + 0.1f)));
        right.add(tool(FontImage.MATERIAL_DARK_MODE, "Dark mode", () -> setDark(!Theme.isDark())));
        right.add(tool(FontImage.MATERIAL_HELP_OUTLINE, "Take the tour", () -> Tour.show(this)));
        bar.add(BorderLayout.WEST, left);
        bar.add(BorderLayout.CENTER, middle);
        bar.add(BorderLayout.EAST, right);
        updateHistoryButtons();
        updateModeButtons(current());
        return bar;
    }

    private com.codename1.ui.Button mode(String kind, String text, final Runnable action) {
        com.codename1.ui.Button b = new com.codename1.ui.Button(text, "VizSegButton");
        b.setName(text);
        b.addActionListener(e -> action.run());
        modeButtons.put(kind, b);
        return b;
    }

    /// Marks the mode of `p` as the one on, and enables Calls and Flow once a method is picked.
    private void updateModeButtons(Place p) {
        String on = p == null ? "" : "change".equals(p.kind) || "flow".equals(p.kind) ? "flow"
                : "graph".equals(p.kind) || "summary".equals(p.kind) || "calls".equals(p.kind)
                || "highlights".equals(p.kind) || "screens".equals(p.kind)
                || "overview".equals(p.kind) ? p.kind : "";
        for (Map.Entry<String, com.codename1.ui.Button> e : modeButtons.entrySet()) {
            e.getValue().setUIID(e.getKey().equals(on) ? "VizSegButtonOn" : "VizSegButton");
            boolean needsMethod = "calls".equals(e.getKey()) || "flow".equals(e.getKey());
            e.getValue().setEnabled(!needsMethod || selectedId != null);
            if (needsMethod) {
                e.getValue().setTooltip(selectedId == null ? "Select a method first"
                        : ("calls".equals(e.getKey()) ? "Call graph of " : "Flowchart of ") + selectedTitle);
            }
        }
    }

    /// Picks the method the Calls and Flow modes show; `changed` when it has a before.
    void select(String id, String title, boolean changed) {
        selectedId = id;
        selectedTitle = title;
        selectedChanged = changed;
        updateModeButtons(current());
    }

    /// The commit focused, or null for the whole branch.
    Map<String, Object> getFocusCommit() {
        return focusCommit;
    }

    private void updateCommitButton() {
        if (commitButton == null) {
            return;
        }
        commitButton.setText(focusCommit == null ? "All commits" : Data.s(focusCommit, "short", "") + "  "
                + Data.shortName(Data.s(focusCommit, "s", ""), 40));
        commitButton.setUIID(focusCommit == null ? "VizCommitPicker" : "VizCommitPickerOn");
    }

    /// Lists the branch's commits under the picker; choosing one narrows every view to it.
    private void pickCommit() {
        ask("commits", a -> {
            final com.codename1.ui.Dialog d = new com.codename1.ui.Dialog(new BorderLayout());
            d.setDialogUIID("VizPopup");
            d.getTitleComponent().setVisible(false);
            Container list = new Container(com.codename1.ui.layouts.BoxLayout.y());
            list.setScrollableY(true);
            list.add(commitRow(d, null, "All commits", "The whole branch"));
            for (Map<String, Object> c : Data.maps(a, "commits")) {
                list.add(commitRow(d, c, Data.s(c, "s", ""), Data.s(c, "short", "") + "  -  +" + Data.i(c, "a", 0)
                        + " -" + Data.i(c, "d", 0) + "  -  " + Data.i(c, "files", 0) + " files"));
            }
            d.add(BorderLayout.CENTER, list);
            Theme.applyScale(d);
            d.showPopupDialog(commitButton);
        });
    }

    private Component commitRow(final com.codename1.ui.Dialog d, final Map<String, Object> c, String title,
                                String meta) {
        boolean on = c == null ? focusCommit == null : focusCommit != null
                && Data.s(focusCommit, "sha", "").equals(Data.s(c, "sha", ""));
        com.codename1.components.MultiButton row = new com.codename1.components.MultiButton(
                Data.shortName(title, 70));
        row.setTextLine2(meta);
        row.setUIID(on ? "VizCommitRowOn" : "VizCommitRow");
        row.setUIIDLine1("VizCommitRowTitle");
        row.setUIIDLine2("VizMeta");
        row.addActionListener(e -> {
            d.dispose();
            focusOn(c == null ? null : Data.s(c, "sha", ""));
        });
        return row;
    }

    // ------------------------------------------------------------------ approvals

    Approvals approvals() {
        return approvals;
    }

    /// Approves a method or file at its current fingerprint; with approved changes hidden,
    /// it leaves every view at once.
    void approve(String key, String fingerprint) {
        approvals.approve(key, fingerprint);
        // Approving says "done with this": it leaves the view at once, which means showing
        // only what is still unapproved. The toolbar switch brings everything back.
        if (!Approvals.isHiding()) {
            Approvals.setHiding(true);
            setStatusNote("Approved. Showing unapproved changes only; All Changes shows everything again.");
        }
        approvalsChanged();
    }

    /// Takes an approval back.
    void revoke(String key) {
        approvals.revoke(key);
        approvalsChanged();
    }

    /// Switches between the whole branch and only what is not approved yet.
    public void toggleApproved() {
        Approvals.setHiding(!Approvals.isHiding());
        approvalsChanged();
    }

    private void approvalsChanged() {
        updateApprovedButton();
        if (!Approvals.isHiding() && !hidingSent) {
            reload();
            return;
        }
        hidingSent = Approvals.isHiding();
        ask(Approvals.isHiding() ? approvals.hideRequest() : "hide", a -> {
            diff = null;
            diffRequested = false;
            changedRanges.clear();
            reload();
            diff(d -> { });
        });
    }

    private void updateApprovedButton() {
        if (approvedButton == null) {
            return;
        }
        boolean hiding = Approvals.isHiding();
        approvedButton.setMaterialIcon(hiding ? FontImage.MATERIAL_VISIBILITY_OFF
                : FontImage.MATERIAL_VISIBILITY, 4);
        String tip = (hiding ? "Showing only changes not approved yet" : "Showing every change")
                + " (" + (approvals == null ? 0 : approvals.size()) + " approved). Click to switch.";
        approvedButton.setTooltip(tip);
        // A word beside the eye: the icon alone did not say what it switches.
        approvedButton.setText(hiding ? "Unapproved Only" : "All Changes");
        approvedButton.setName(APPROVED_NAME);
    }

    /// Narrows every view to commit `sha`, or widens them to the whole branch with null.
    public void focusOn(String sha) {
        ask("commit " + (sha == null ? "all" : sha), a -> {
            if (Data.error(a) != null) {
                setStatus(Data.error(a));
                return;
            }
            applyFocus(a, true);
        });
    }

    /// Takes the answer of a `commit` request the model already applied: the commit picker,
    /// the cached diff and, when `reloadView`, the view on screen follow it. The MCP tools
    /// ask the model themselves and call this before showing their own view.
    void applyFocus(Map<String, Object> answer, boolean reloadView) {
        Object f = answer.get("focus");
        focusCommit = f instanceof Map ? Data.map(f) : null;
        updateCommitButton();
        diff = null;
        diffRequested = false;
        changedRanges.clear();
        if (reloadView) {
            reload();
        }
        diff(d -> { });
    }

    private static com.codename1.ui.Button tool(char icon, String tip, final Runnable action) {
        com.codename1.ui.Button b = new com.codename1.ui.Button("", "VizTool");
        b.setMaterialIcon(icon, 4);
        b.setTooltip(tip);
        b.setName(tip);
        b.addActionListener(e -> action.run());
        return b;
    }

    private void updateHistoryButtons() {
        if (backButton != null) {
            backButton.setEnabled(position > 0);
            forwardButton.setEnabled(position < history.size() - 1);
        }
    }

    /// The toolbar's buttons and the native menu bar. In native title-bar mode the desktop
    /// port turns every command with a desktop menu into a real menu item.
    private void installCommands() {
        menu("Find...", Command.DESKTOP_MENU_EDIT, 'F', this::showFind);
        changeCommands.add(menu("Summary", Command.DESKTOP_MENU_VIEW, '1',
                () -> go(new Place("summary", "", "Summary"))));
        changeCommands.add(menu("Change Graph", Command.DESKTOP_MENU_VIEW, '2',
                () -> go(new Place("graph", "", "Change graph"))));
        changeCommands.add(menu("Impact", Command.DESKTOP_MENU_VIEW, '3', () -> go(new Place("impact", "", "Impact"))));
        for (Command c : changeCommands) {
            c.setEnabled(hasBase());
        }
        if (service != null && service.hasScreens()) {
            menu("Screens", Command.DESKTOP_MENU_VIEW, '5', () -> go(new Place("screens", "", "Screens")));
        }
        menu("Code Base Map", Command.DESKTOP_MENU_VIEW, '4', () -> go(new Place("overview", "", "Code base")));
        form.getToolbar().addCommandToOverflowMenu(Command.createDesktopSeparator(Command.DESKTOP_MENU_VIEW));
        darkCommand = menu("Dark Mode", Command.DESKTOP_MENU_VIEW, 'D', () -> setDark(!Theme.isDark()));
        darkCommand.setDesktopChecked(Theme.isDark());
        menu("Bigger Text", Command.DESKTOP_MENU_VIEW, '+', () -> setScale(Theme.getScale() + 0.1f));
        menu("Smaller Text", Command.DESKTOP_MENU_VIEW, '-', () -> setScale(Theme.getScale() - 0.1f));
        menu("Actual Size", Command.DESKTOP_MENU_VIEW, '0', () -> setScale(1f));
        menu("Back", "Go", '[', this::back);
        menu("Forward", "Go", ']', this::forward);
    }

    private Command menu(String name, String menu, char key, final Runnable action) {
        Command c = new Command(name) {
            @Override
            public void actionPerformed(ActionEvent evt) {
                action.run();
            }
        };
        c.setDesktopMenu(menu);
        c.setDesktopShortcut(key);
        form.getToolbar().addCommandToOverflowMenu(c);
        return c;
    }

    /// Changes the text size and lays everything out at it.
    public void setScale(float scale) {
        Theme.setScale(scale);
        Theme.applyScale(form);
        reload();
    }

    /// Switches between the dark and the light theme.
    public void setDark(boolean dark) {
        Theme.setDark(dark);
        rebuild();
        darkCommand.setDesktopChecked(dark);
    }

    /// Builds the window's content again: its colors changed, or which views there are.
    private void rebuild() {
        form.removeAll();
        // The status bar is built again: the working status moves to the new one.
        working = null;
        buildForm();
        setWorking(workingMessage, workingSpins, workingClick);
        form.refreshTheme(false);
        reload();
    }

    void reloadView() {
        reload();
    }

    ScreensView screens() {
        if (screens == null) {
            screens = new ScreensView(this);
        }
        return screens;
    }

    /// Shows `main` in place of the current view's content, keeping the place.
    void showFailure(Component main) {
        show(main);
    }

    private void reload() {
        Place p = current();
        if (p != null) {
            load(p);
        } else {
            form.revalidate();
        }
    }

    private void watchProgress() {
        final UITimer[] timer = new UITimer[1];
        timer[0] = UITimer.timer(250, true, form, () -> {
            if (summary != null) {
                timer[0].cancel();
                return;
            }
            String p = service.progress();
            if (p != null) {
                setStatus(p);
            }
        });
    }

    /// Shows `text` in the status bar until it is cleared with null.
    Form form() {
        return form;
    }

    private Container working;
    private String workingMessage;
    private boolean workingSpins;
    private Runnable workingClick;

    /// Shows `message` with a spinner at the start of the status bar, or clears it for
    /// null. In the window itself: a ToastBar attaches to the display's current form,
    /// which for an application that lives in a window is not the surface on screen.
    void setWorking(String message, boolean spinning, final Runnable onClick) {
        workingMessage = message;
        workingSpins = spinning;
        workingClick = onClick;
        Container bar = status.getParent();
        if (working != null) {
            working.remove();
            working = null;
        }
        if (message != null) {
            com.codename1.ui.Button b = new com.codename1.ui.Button(message, "VizWorking");
            b.addActionListener(e -> onClick.run());
            working = new Container(new BorderLayout(), "VizWorkingBox");
            if (spinning) {
                working.add(BorderLayout.WEST, new com.codename1.components.InfiniteProgress());
            }
            working.add(BorderLayout.CENTER, b);
            bar.add(BorderLayout.WEST, working);
        }
        bar.revalidate();
    }

    void setStatusNote(String text) {
        status.setText(text == null ? statusText : text);
        status.getParent().revalidate();
    }

    Ask asker() {
        return ask;
    }

    void setStatus(String text) {
        statusText = text == null ? "" : text;
        status.setText(statusText);
        status.getParent().revalidate();
    }

    private void showMessage(String text) {
        Container c = new Container(new BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE));
        c.add(BorderLayout.CENTER, new Label(text, "VizEmpty"));
        setContent(c);
    }

    private void setContent(Component main) {
        content.removeAll();
        content.add(BorderLayout.CENTER, main);
        currentMain = main;
        Theme.applyScale(main);
        form.revalidate();
    }

    // ------------------------------------------------------------------ MCP

    /// Registers the assistant's tools and, when `codevisualizer.mcp.port` is set, serves
    /// them on that loopback port.
    private void configureMcp() {
        if (service == null) {
            return;
        }
        new VisualizerMcp(this, service).register();
        String port = Display.getInstance().getProperty("codevisualizer.mcp.port", null);
        if (port == null) {
            port = System.getProperty("codevisualizer.mcp.port");
        }
        if (port == null || port.trim().length() == 0 || com.codename1.mcp.MCP.isRunning()) {
            return;
        }
        try {
            com.codename1.mcp.MCP.startSocketServer(Integer.parseInt(port.trim()));
        } catch (RuntimeException e) {
            Log.e(e);
        }
    }

    // ------------------------------------------------------------------ model

    /// Receives one parsed answer on the EDT.
    interface Answer {
        void answered(Map<String, Object> answer);
    }

    /// Asks the model on a worker thread and answers on the EDT.
    void ask(final String request, final Answer answer) {
        final ModelService s = service;
        if (s == null) {
            answer.answered(Data.error("no model"));
            return;
        }
        CN.startThread(() -> {
            String json;
            try {
                json = s.ask(request);
            } catch (RuntimeException | Error e) {
                // Whoever asked waits for an answer, whatever it is.
                json = null;
                Log.e(e);
            }
            final Map<String, Object> parsed = json == null ? Data.error("the model failed") : Data.parse(json);
            CN.callSerially(() -> answer.answered(parsed));
        }, "code-model").start();
    }

    /// Asks the model and waits, keeping the EDT painting: for the sidebar tree, whose model
    /// answers its children synchronously.
    Map<String, Object> askAndWait(final String request) {
        final Object[] out = new Object[1];
        Display.getInstance().invokeAndBlock(() -> {
            String json = null;
            try {
                json = service == null ? null : service.ask(request);
            } catch (RuntimeException | Error e) {
                Log.e(e);
            }
            out[0] = json == null ? Data.error("the model failed") : Data.parse(json);
        });
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) out[0];
        return m;
    }

    /// The branch's `diff` answer, asked once and kept.
    void diff(Answer answer) {
        if (diff != null) {
            answer.answered(diff);
            return;
        }
        diffWaiters.add(answer);
        if (diffRequested) {
            return;
        }
        diffRequested = true;
        ask("diff", a -> {
            diff = a;
            for (Map<String, Object> f : Data.maps(a, "files")) {
                List<int[]> ranges = new ArrayList<int[]>();
                for (Object r : Data.list(f.get("rg"))) {
                    List<Object> pair = Data.list(r);
                    if (pair.size() == 2) {
                        ranges.add(new int[]{Data.num(pair.get(0), 0), Data.num(pair.get(1), 0)});
                    }
                }
                changedRanges.put(Data.s(f, "p", ""), ranges);
            }
            updateSummaryStatus(a);
            List<Answer> waiting = new ArrayList<Answer>(diffWaiters);
            diffWaiters.clear();
            for (Answer w : waiting) {
                w.answered(a);
            }
        });
    }

    private void updateSummaryStatus(Map<String, Object> d) {
        int added = 0;
        int deleted = 0;
        List<Map<String, Object>> files = Data.maps(d, "files");
        for (Map<String, Object> f : files) {
            added += Data.i(f, "add", 0);
            deleted += Data.i(f, "del", 0);
        }
        setStatus((Approvals.isHiding() && approvals.size() > 0 ? "Not approved yet: " : "")
                + (focusCommit == null ? "" : "Commit " + Data.s(focusCommit, "short", "") + ": ")
                + files.size() + " files changed, +" + added + " -" + deleted + " lines, "
                + Data.maps(d, "methods").size() + " methods  |  " + service.getRoot() + " compared with "
                + service.getBase());
    }

    /// The `diff` answer's entry for file `path`, or null before it arrives or when the
    /// file is unchanged.
    Map<String, Object> diffFile(String path) {
        if (diff != null) {
            for (Map<String, Object> f : Data.maps(diff, "files")) {
                if (path.equals(Data.s(f, "p", ""))) {
                    return f;
                }
            }
        }
        return null;
    }

    /// The changed line ranges of a file, `{start, end}` inclusive; empty when unchanged
    /// or before the diff has arrived.
    List<int[]> changedRanges(String path) {
        List<int[]> r = changedRanges.get(path);
        return r == null ? new ArrayList<int[]>() : r;
    }

    Map<String, Object> getSummary() {
        return summary;
    }

    boolean hasBase() {
        return service != null && service.getBase() != null;
    }

    // ------------------------------------------------------------------ navigation

    /// Shows `p` and records it in the history, dropping anything Forward could reach.
    public void go(Place p) {
        Place cur = current();
        if (p.isSame(cur)) {
            if (cur.endLine == p.endLine && (p.title == null || p.title.equals(cur.title))) {
                load(cur);
            } else {
                // The same view with another range or title: one history entry, the new one.
                replace(p);
            }
            return;
        }
        if (cur != null && isMethodTab(cur.kind) && isMethodTab(p.kind) && cur.arg.equals(p.arg)) {
            // Diff, Flow Chart and Callers are tabs of one method: one history entry.
            replace(p);
            return;
        }
        while (history.size() > position + 1) {
            history.remove(history.size() - 1);
        }
        history.add(p);
        position = history.size() - 1;
        load(p);
    }

    private static boolean isMethodTab(String kind) {
        return "method".equals(kind) || "flow".equals(kind) || "calls".equals(kind) || "change".equals(kind);
    }

    /// Opens a view from its textual form, as the MCP tools do.
    public void go(String kind, String arg, String title, int line, int endLine) {
        if (title == null || title.length() == 0) {
            Place cur = current();
            // No title asked for: the view already open keeps the title it has.
            title = cur != null && cur.kind.equals(kind) && cur.arg.equals(arg) && cur.line == line
                    ? cur.title : defaultTitle(kind, arg);
        }
        go(new Place(kind, arg, title, line, endLine));
    }

    /// Shows `p` in place of the view on screen: another tab of the same thing.
    void replace(Place p) {
        if (position < 0) {
            go(p);
            return;
        }
        history.set(position, p);
        load(p);
    }

    static String defaultTitle(String kind, String arg) {
        if ("graph".equals(kind)) {
            return arg.length() == 0 ? "Change graph" : "Change graph: " + arg;
        }
        if ("screens".equals(kind)) {
            return arg.length() == 0 ? "Screens" : "Screen " + arg;
        }
        if ("queue".equals(kind)) {
            return "Changed files";
        }
        if ("map".equals(kind)) {
            return "Change map";
        }
        if ("impact".equals(kind)) {
            return "Impact";
        }
        if ("overview".equals(kind)) {
            return "Code base";
        }
        if ("search".equals(kind)) {
            return "Find \"" + arg + "\"";
        }
        if ("file".equals(kind)) {
            return Data.fileName(arg);
        }
        if ("members".equals(kind)) {
            return "What changed: " + Data.fileName(arg);
        }
        int dot = arg.lastIndexOf('.');
        return dot < 0 ? arg : arg.substring(dot + 1);
    }

    /// Goes back in the history, when there is somewhere to go back to.
    public boolean back() {
        if (position > 0) {
            position--;
            load(history.get(position));
            return true;
        }
        return false;
    }

    /// Goes forward again after `back`.
    public void forward() {
        if (position < history.size() - 1) {
            position++;
            load(history.get(position));
        }
    }

    /// Renames `p` once its screen knows a readable name. The answer that names it can
    /// arrive after the person has moved on, so only the window title of the place still
    /// on screen changes; the breadcrumb of the place that asked gets the name either way.
    void retitle(Place p, String title) {
        if (p == null || title == null) {
            return;
        }
        p.title = title;
        if (p == current()) {
            form.setTitle(title + " - Code Visualizer");
        }
    }

    /// The place on screen, or null.
    public Place current() {
        return position < 0 ? null : history.get(position);
    }

    /// The history up to the place on screen, oldest first.
    List<Place> trail() {
        return new ArrayList<Place>(history.subList(0, position + 1));
    }

    /// Called after every view change, on the EDT.
    void addPlaceListener(Runnable r) {
        placeListeners.add(r);
    }

    private void load(final Place p) {
        // An explanation or coach marks belong to the view they were shown over.
        ask.closeCallout();
        Tour.dismiss();
        final int seq = ++loadSeq;
        updateHistoryButtons();
        form.setTitle(p.title + " - Code Visualizer");
        updateModeButtons(p);
        if (("method".equals(p.kind) || "calls".equals(p.kind) || "change".equals(p.kind) || "flow".equals(p.kind))
                && !p.arg.equals(selectedId)) {
            select(p.arg, p.title, "change".equals(p.kind) || selectedChanged && p.arg.equals(selectedId));
        }
        Screens.build(this, p, new Screens.Callback() {
            @Override
            public void ready(Component main) {
                if (seq == loadSeq) {
                    show(main);
                }
            }

            @Override
            public void failed(String message) {
                if (seq == loadSeq) {
                    showMessage(message);
                    for (Runnable r : new ArrayList<Runnable>(placeListeners)) {
                        r.run();
                    }
                }
            }
        });
    }

    private void show(Component main) {
        setContent(main);
        for (Runnable r : new ArrayList<Runnable>(placeListeners)) {
            r.run();
        }
    }

    /// The main component of the view on screen, for tests and tools.
    Component getCurrentCenter() {
        return currentMain;
    }

    /// Shows a callout above the view, or clears it with null: how an assistant explains
    /// what the view is showing.
    public void annotate(String text) {
        note = text == null || text.trim().length() == 0 ? null : text;
        noteBox.removeAll();
        if (note != null) {
            Container box = new Container(new BorderLayout());
            box.setUIID("VizPaneHeader");
            box.add(BorderLayout.CENTER, new SpanLabel(note));
            noteBox.add(BorderLayout.CENTER, box);
            Theme.applyScale(box);
        }
        form.revalidate();
    }

    String getNote() {
        return note;
    }

    private void showFind() {
        // Suggestions as you type, from the model's own search: picking one opens it at once,
        // and Find on free text opens the full list of matches.
        final com.codename1.ui.list.DefaultListModel<String> options =
                new com.codename1.ui.list.DefaultListModel<String>();
        final Map<String, Place> places = new java.util.HashMap<String, Place>();
        final AutoCompleteTextField tf = new AutoCompleteTextField(options) {
            @Override
            protected boolean filter(final String text) {
                final String t = text.trim();
                if (t.length() < 2) {
                    return false;
                }
                ask("search " + t, a -> {
                    if (!t.equals(getText().trim()) || Data.error(a) != null) {
                        return;
                    }
                    options.removeAll();
                    places.clear();
                    for (Map<String, Object> ty : Data.maps(a, "types")) {
                        String label = Data.s(ty, "n", "?") + "  (" + Data.s(ty, "q", "") + ")";
                        places.put(label, new Place("type", Data.s(ty, "q", ""), Data.s(ty, "n", "?")));
                        options.addItem(label);
                    }
                    for (Map<String, Object> m : Data.maps(a, "methods")) {
                        String title = Data.s(m, "on", "") + "." + Data.s(m, "n", "?");
                        String label = title + "()";
                        places.put(label, new Place("method", String.valueOf(Data.i(m, "id", -1)), title));
                        options.addItem(label);
                    }
                    updateFilterList();
                });
                return false;
            }
        };
        tf.setHint("Class or method name");
        tf.setMinimumLength(2);
        tf.setMinimumElementsShownInPopup(8);
        tf.setColumns(40);
        final Dialog d = new Dialog("Find", new BorderLayout());
        d.add(BorderLayout.CENTER, tf);
        final Command ok = new Command("Find");
        final Command cancel = new Command("Cancel");
        final Place[] picked = new Place[1];
        tf.addListListener(e -> {
            Place p = places.get(tf.getText());
            if (p != null) {
                picked[0] = p;
                d.dispose();
            }
        });
        d.placeButtonCommands(new Command[]{cancel, ok});
        d.setDefaultCommand(ok);
        Command r = d.showDialog();
        if (picked[0] != null) {
            go(picked[0]);
        } else if (r == ok && tf.getText().trim().length() > 0) {
            Place p = places.get(tf.getText());
            String q = tf.getText().trim();
            go(p != null ? p : new Place("search", q, defaultTitle("search", q)));
        }
    }
}
