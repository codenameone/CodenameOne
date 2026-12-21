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
package com.codenameone.office;

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.presentation.SlideShow;
import com.codename1.presentation.SlideView;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Desktop;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.Window;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.util.ImageIO;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.edit.EditorTools;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.Presenting;
import com.codenameone.office.edit.ToolStrips;
import com.codenameone.office.ui.EditorShell;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/// A scripted user journey through the app, for checking a build before a person uses it:
/// open a file the way Finder hands it over, read what the window says, present it through
/// the Play entry point and the keyboard, rename it, show Get Info, save and reopen it. Every
/// step goes through the entry point a menu or a key uses; what each one left on screen is
/// written to a report, with a picture of the window, and the checks are judged at the end.
///
/// Inert unless the environment variable `CN1_OFFICE_JOURNEY` names a script file. The
/// script is one step per line (`#` starts a comment):
///
/// - `out <dir>`: where the report (`report.txt`) and the pictures go
/// - `open <path>`: opens a file through the platform's open-file callback
/// - `wait <ms>`, `shot <name>`, `state`
/// - `present`: Slide > Play from Start; `key right|left|space|escape`; `pointer`;
///   `narration` (samples the recorded narration's position twice)
/// - `rename <name>`, `info`, `save`, `reopen` (closes the file and opens it again)
/// - `deadline <seconds>`: the whole run's limit, 240 by default
/// - `quit`
///
/// The report has a line per observation, `OBS <step> <key> <value>`, and a line per check,
/// `CHECK <name> PASS|FAIL|SKIP <detail>`, tab separated; `scripts/office-native-journey.sh`
/// reads the checks.
final class Journey implements Runnable {
    // the run in progress, at most one; read and written on the EDT only
    private static final Journey[] ACTIVE = new Journey[1];

    private final OfficeApp app;
    private final List<String> steps;
    private final boolean quitAtEnd;
    private final StringBuilder report = new StringBuilder(); //NOPMD AvoidStringBufferField - the report grows for the whole run
    private final List<String> exceptions = new ArrayList<String>();
    private final List<String> problems = new ArrayList<String>();
    private final List<String> dialogs = new ArrayList<String>();
    private String out;
    private String opened;
    private String step = "start";
    private int stepNo;
    private long deadline = 240000L;
    private boolean finished;

    // what the checks are judged on, gathered as the steps run (on the EDT)
    private boolean openedOk;
    private String saveStatus;
    private boolean inRecent;
    private boolean isDeck;
    private boolean presented;
    private boolean fullScreen;
    private String fullScreenDetail = "";
    private boolean windowFocused;
    private int keysTried;
    private int keysMoved;
    private String keyDetail = "";
    private boolean escaped;
    private boolean escapeTried;
    private boolean controlsTried;
    private boolean controlsShown;
    private boolean narrationTried;
    private boolean hasNarration;
    private boolean narrationAdvanced;
    private String narrationDetail = "";
    private String renamedTo;
    private String reopenedTitle;
    private boolean reopenTried;
    private boolean infoTried;
    private boolean infoShown;

    Journey(OfficeApp app, String script, boolean quitAtEnd) {
        this.app = app;
        this.quitAtEnd = quitAtEnd;
        steps = new ArrayList<String>();
        int at = 0;
        while (at <= script.length()) {
            int end = script.indexOf('\n', at);
            if (end < 0) {
                end = script.length();
            }
            String line = script.substring(at, end).trim();
            if (line.length() > 0 && line.charAt(0) != '#') {
                steps.add(line);
            }
            at = end + 1;
        }
    }

    /// Starts the journey `CN1_OFFICE_JOURNEY` names, if it names one. Called on the EDT once
    /// the file list shows.
    static boolean startIfAsked(OfficeApp app) {
        String script;
        try {
            script = System.getenv("CN1_OFFICE_JOURNEY");
        } catch (RuntimeException ex) {
            return false;
        }
        if (script == null || script.length() == 0) {
            return false;
        }
        String text;
        try {
            text = read(script);
        } catch (IOException ex) {
            Log.p("Journey script unreadable: " + script);
            return false;
        }
        start(app, text, true);
        return true;
    }

    /// Runs a script on a thread of its own, each step handed to the EDT. Called on the EDT.
    static Journey start(OfficeApp app, String script, boolean quitAtEnd) {
        Journey j = new Journey(app, script, quitAtEnd);
        ACTIVE[0] = j;
        Thread t = new Thread(j, "OfficeJourney");
        t.start();
        return j;
    }

    /// An exception the EDT did not handle. Called on the EDT.
    static void uncaught(Throwable t) {
        Journey j = ACTIVE[0];
        if (j != null && !j.finished) {
            j.exceptions.add(j.step + ": " + t);
            j.obs("exception", String.valueOf(t));
        }
    }

    /// Something the app said went wrong without an exception, such as a file it could not
    /// open. Called on the EDT.
    static void note(String key, String value) {
        Journey j = ACTIVE[0];
        if (j != null && !j.finished) {
            j.problems.add(j.step + ": " + value);
            j.obs(key, value);
        }
    }

    @Override
    public void run() {
        final long started = System.currentTimeMillis();
        for (int i = 0; i < steps.size(); i++) {
            final String line = steps.get(i);
            if (System.currentTimeMillis() - started > deadline) {
                edt(() -> {
                    obs("deadline", "passed before " + line);
                    problems.add("deadline passed before " + line);
                });
                break;
            }
            final int no = i + 1;
            edt(() -> {
                stepNo = no;
                step = line;
            });
            if ("quit".equals(line)) {
                break;
            }
            perform(line);
            // a step that left a prompt up (an error, or a question nobody asked for) is
            // recorded and dismissed, so the journey carries on and says what it saw
            edt(() -> {
                dismissDialog();
            });
        }
        edt(() -> {
            finish();
        });
        if (quitAtEnd) {
            // on the EDT, as the Quit menu does; called from this thread the native app
            // stayed up until the runner's timeout killed it
            CN.callSerially(() -> Display.getInstance().exitApplication());
            sleep(8000);
            System.exit(0);
        }
    }

    /// True once the report is written.
    boolean isFinished() {
        return finished;
    }

    /// The checks as written to the report, for a test to read.
    String getReport() {
        return report.toString();
    }

    private void perform(String line) {
        int sp = line.indexOf(' ');
        String cmd = sp < 0 ? line : line.substring(0, sp);
        final String arg = sp < 0 ? "" : line.substring(sp + 1).trim();
        if ("out".equals(cmd)) {
            out = arg.startsWith("/") ? "file://" + arg : arg;
            FileSystemStorage.getInstance().mkdir(out);
        } else if ("deadline".equals(cmd)) {
            deadline = Long.parseLong(arg) * 1000L;
        } else if ("wait".equals(cmd)) {
            sleep(Integer.parseInt(arg));
        } else if ("open".equals(cmd)) {
            open(arg);
        } else if ("browse".equals(cmd)) {
            // opens a file the way choosing it in the file browser does: through the
            // storage provider showing it, not the platform's open-file callback
            edt(() -> {
                obs("browse.found", String.valueOf(app.openFromBrowser(arg)));
            });
        } else if ("state".equals(cmd)) {
            edt(() -> {
                state();
            });
        } else if ("shot".equals(cmd)) {
            shot(arg);
        } else if ("present".equals(cmd)) {
            present();
        } else if ("key".equals(cmd)) {
            key(arg);
        } else if ("pointer".equals(cmd)) {
            pointer();
        } else if ("narration".equals(cmd)) {
            narration();
        } else if ("rename".equals(cmd)) {
            edt(() -> {
                EditorShell shell = app.journeyShell();
                if (shell != null) {
                    renamedTo = arg;
                    shell.rename(arg);
                }
                obs("title", app.journeyTitle());
            });
            sleep(500);
        } else if ("info".equals(cmd)) {
            info();
        } else if ("save".equals(cmd)) {
            command("file.save");
            sleep(1500);
            edt(() -> {
                obs("saveStatus", saveStatusText());
                obs("path", app.journeyLocalPath());
            });
        } else if ("reopen".equals(cmd)) {
            reopen();
        } else if ("cmd".equals(cmd)) {
            // a command as its button or menu item runs it: later on the EDT, so a dialog it
            // opens stays up for the step's screenshot instead of blocking the runner
            CN.callSerially(() -> {
                CommandSet cmds = app.journeyCommands();
                String why = cmds == null ? "no file open" : cmds.run(arg, null);
                if (why != null) {
                    obs("command", arg + ": " + why);
                }
            });
            sleep(1500);
        } else if ("appearance".equals(cmd)) {
            edt(() -> {
                com.codenameone.office.ui.Appearance.setMode("dark".equals(arg)
                        ? com.codenameone.office.ui.Appearance.DARK : com.codenameone.office.ui.Appearance.LIGHT);
            });
            sleep(1000);
        } else if ("invert".equals(cmd)) {
            // the Dark page while dark setting, as its switch in Settings sets it
            edt(() -> {
                com.codenameone.office.ui.Appearance.setInvertEditing("on".equals(arg));
                com.codename1.ui.Form f = CN.getCurrentForm();
                if (f != null) {
                    com.codenameone.office.ui.Appearance.decorate(f.getContentPane());
                }
            });
            sleep(1000);
        } else if ("tap".equals(cmd)) {
            // a press and release at the middle of the shown component with this name
            tap(arg);
            sleep(1200);
        } else {
            edt(() -> {
                problems.add("unknown step " + step);
            });
        }
        if (!"wait".equals(cmd) && !"shot".equals(cmd) && !"out".equals(cmd) && !"deadline".equals(cmd)) {
            shot(stepNo + "-" + cmd);
        }
    }

    private void open(String path) {
        final String p = path.startsWith("file:") ? path : "file://" + path;
        edt(() -> {
            opened = p;
        });
        // Finder's route: the platform's open-URL callback
        app.shouldApplicationHandleURL(p, null);
        // rendered once the editor is up and the EDT has painted it
        for (int i = 0; i < 60 && !hasDoc(); i++) {
            sleep(250);
        }
        sleep(2000);
        edt(() -> {
            openedOk = app.journeyEditor() != null;
            obs("opened", String.valueOf(openedOk));
            PartEditor ed = app.journeyEditor();
            isDeck = ed != null && EditorTools.slideView(ed) != null;
            state();
        });
    }

    private boolean hasDoc() {
        final boolean[] r = new boolean[1];
        edt(() -> {
            r[0] = app.journeyEditor() != null;
        });
        return r[0];
    }

    // the title, the saved state and Recent, as the window shows them now
    private void state() {
        obs("title", app.journeyTitle());
        saveStatus = saveStatusText();
        obs("saveStatus", saveStatus);
        List<String> recent = app.journeyRecent();
        inRecent = false;
        String bare = opened == null ? null : bare(opened);
        for (String r : recent) {
            if (bare != null && bare.equals(bare(r))) {
                inRecent = true;
            }
        }
        obs("inRecent", String.valueOf(inRecent));
        obs("recentCount", String.valueOf(recent.size()));
    }

    private static String bare(String path) {
        String p = path;
        while (p.startsWith("file:")) {
            p = p.substring(5);
        }
        while (p.startsWith("//")) {
            p = p.substring(1);
        }
        return p;
    }

    private String saveStatusText() {
        Form f = CN.getCurrentForm();
        Component c = f == null ? null : findUiid(f, "SaveStatus");
        return c instanceof Label ? ((Label) c).getText() : null;
    }

    private static Component findUiid(Container root, String uiid) {
        for (int i = 0; i < root.getComponentCount(); i++) {
            Component c = root.getComponentAt(i);
            if (uiid.equals(c.getUIID())) {
                return c;
            }
            if (c instanceof Container) {
                Component found = findUiid((Container) c, uiid);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void present() {
        edt(() -> {
            PartEditor ed = app.journeyEditor();
            SlideView slides = ed == null ? null : EditorTools.slideView(ed);
            if (slides == null) {
                obs("present", "not a deck");
                return;
            }
            // Slide > Play from Start
            ToolStrips.present(slides.getModel(), 0);
        });
        sleep(1500);
        edt(() -> {
            Presenting p = Presenting.active();
            if (p == null) {
                if (isDeck) {
                    problems.add("present: no show started");
                }
                return;
            }
            presented = true;
            Window w = p.getAudienceWindow();
            if (w != null) {
                Rectangle b = w.getWindowBounds();
                Rectangle m = Desktop.getInstance().getPrimaryMonitor().getBounds();
                fullScreen = b != null && m != null && b.getX() <= m.getX() && b.getY() <= m.getY()
                        && b.getX() + b.getWidth() >= m.getX() + m.getWidth()
                        && b.getY() + b.getHeight() >= m.getY() + m.getHeight();
                fullScreenDetail = "window " + b + " monitor " + m;
                windowFocused = w.isWindowFocused();
                obs("windowFocused", String.valueOf(windowFocused));
                obs("focusOwner", String.valueOf(w.getFocused() == p.getShow())); //NOPMD CompareObjectsWithEquals - the show itself
            } else {
                // a port with no full-screen mode (a phone, the simulator) shows the form over
                // the whole display, which is all it can do
                Form f = p.getAudienceForm();
                boolean whole = f != null && f.getWidth() >= Display.getInstance().getDisplayWidth()
                        && f.getHeight() >= Display.getInstance().getDisplayHeight();
                fullScreen = CN.isInFullScreenMode() || !CN.isFullScreenSupported() && whole;
                fullScreenDetail = "form: full-screen mode " + CN.isInFullScreenMode() + ", supported "
                        + CN.isFullScreenSupported() + ", covers the display " + whole;
            }
            obs("fullScreen", fullScreenDetail);
            SlideShow s = p.getShow();
            hasNarration = s.hasRecording();
            obs("slide", String.valueOf(s.getSlideIndex()));
            obs("narration", hasNarration ? (s.isPlayingRecording() ? "playing" : "stopped") : "none");
        });
    }

    private void key(String name) {
        final int code;
        Display d = Display.getInstance();
        if ("right".equals(name)) {
            code = d.getKeyCode(Display.GAME_RIGHT);
        } else if ("left".equals(name)) {
            code = d.getKeyCode(Display.GAME_LEFT);
        } else if ("space".equals(name)) {
            code = ' ';
        } else if ("escape".equals(name)) {
            code = 27;
        } else {
            code = Integer.parseInt(name);
        }
        final int[] before = new int[]{-1, 0};
        edt(() -> {
            Presenting p = Presenting.active();
            if (p == null) {
                return;
            }
            before[0] = p.getShow().getSlideIndex();
            before[1] = p.getShow().getBuildStep();
            Window w = p.getAudienceWindow();
            // the window's own key path, as the port delivers a key to that window
            if (w != null) {
                Desktop.getInstance().windowKeyPressed(w.getWindowId(), code);
                Desktop.getInstance().windowKeyReleased(w.getWindowId(), code);
            } else {
                Display.getInstance().keyPressed(code);
                Display.getInstance().keyReleased(code);
            }
        });
        sleep(900);
        final boolean escape = code == 27;
        final boolean back = "left".equals(name);
        edt(() -> {
            if (before[0] < 0) {
                obs("key", "no show");
                return;
            }
            Presenting p = Presenting.active();
            if (escape) {
                escapeTried = true;
                escaped = p == null;
                obs("ended", String.valueOf(escaped));
                // the editor is back
                obs("form", String.valueOf(CN.getCurrentForm() == null ? null : CN.getCurrentForm().getTitle()));
                return;
            }
            keysTried++;
            if (p == null) {
                keyDetail += " " + step + ":show-ended";
                return;
            }
            int idx = p.getShow().getSlideIndex();
            int build = p.getShow().getBuildStep();
            boolean moved = back ? idx < before[0] || build < before[1] && idx == before[0]
                    : idx > before[0] || build > before[1] && idx == before[0];
            if (moved) {
                keysMoved++;
            } else {
                keyDetail += " " + step + ":" + before[0] + "->" + idx;
            }
            obs("slide", idx + "." + build);
            Window w = p.getAudienceWindow();
            if (w != null) {
                // where a real key would go: the window AppKit made key, and the component
                // in it that has the focus
                Component fo = w.getFocused();
                obs("focus", w.isWindowFocused() + " " + (fo == null ? "none" : fo.getClass().getName()));
            }
        });
    }

    private void pointer() {
        edt(() -> {
            Presenting p = Presenting.active();
            if (p == null) {
                return;
            }
            controlsTried = true;
            int x = p.getShow().getAbsoluteX() + p.getShow().getWidth() / 2;
            int y = p.getShow().getAbsoluteY() + p.getShow().getHeight() / 2;
            Window w = p.getAudienceWindow();
            if (w != null) {
                Desktop.getInstance().windowPointerHover(w.getWindowId(), new int[]{x}, new int[]{y});
                Desktop.getInstance().windowPointerHover(w.getWindowId(), new int[]{x + 7}, new int[]{y + 5});
            } else {
                Display.getInstance().pointerHover(new int[]{x}, new int[]{y});
                Display.getInstance().pointerHover(new int[]{x + 7}, new int[]{y + 5});
            }
        });
        sleep(400);
        edt(() -> {
            Presenting p = Presenting.active();
            controlsShown = p != null && p.isControlsShown();
            obs("controls", String.valueOf(controlsShown));
        });
    }

    private void narration() {
        final int[] pos = new int[]{-1, -1};
        final boolean[] has = new boolean[1];
        edt(() -> {
            Presenting p = Presenting.active();
            if (p != null && p.getShow().hasRecording()) {
                has[0] = true;
                pos[0] = p.getShow().getNarrationPosition();
            }
        });
        if (!has[0]) {
            edt(() -> {
                obs("narration", "none");
            });
            return;
        }
        sleep(2500);
        edt(() -> {
            Presenting p = Presenting.active();
            narrationTried = true;
            if (p != null) {
                pos[1] = p.getShow().getNarrationPosition();
            }
            narrationAdvanced = pos[1] > pos[0];
            narrationDetail = pos[0] + "ms -> " + pos[1] + "ms";
            obs("narrationPosition", narrationDetail);
        });
    }

    private void info() {
        command("file.info");
        sleep(1200);
        edt(() -> {
            infoTried = true;
            Form f = CN.getCurrentForm();
            infoShown = f instanceof Dialog || f != null && findUiid(f, "InfoPanel") != null
                    || hasOpenDialog();
            obs("info", String.valueOf(infoShown));
        });
        shot(stepNo + "-info-panel");
        edt(() -> {
            // the panel is what was asked for, not a prompt to report
            Form f = CN.getCurrentForm();
            if (f instanceof Dialog) {
                ((Dialog) f).dispose();
            }
        });
        sleep(500);
    }

    private static boolean hasOpenDialog() {
        Form f = CN.getCurrentForm();
        return f != null && f.getLayeredPane(Dialog.class, true).getComponentCount() > 0;
    }

    private void reopen() {
        final String[] path = new String[1];
        edt(() -> {
            reopenTried = true;
            path[0] = app.journeyLocalPath();
            obs("closing", path[0]);
        });
        command("file.close");
        sleep(1500);
        if (path[0] == null) {
            edt(() -> {
                problems.add("reopen: the file has no path on the device");
            });
            return;
        }
        open(path[0]);
        edt(() -> {
            reopenedTitle = app.journeyTitle();
            obs("reopenedTitle", reopenedTitle);
        });
    }

    private void tap(final String name) {
        final int[] at = new int[2];
        edt(() -> {
            com.codename1.ui.Component c = find(CN.getCurrentForm(), name);
            obs("tap." + name, String.valueOf(c != null));
            if (c != null) {
                at[0] = c.getAbsoluteX() + c.getWidth() / 2;
                at[1] = c.getAbsoluteY() + c.getHeight() / 2;
            }
        });
        if (at[0] == 0 && at[1] == 0) {
            return;
        }
        CN.callSerially(() -> {
            Display.getInstance().getCurrent().pointerPressed(at[0], at[1]);
            Display.getInstance().getCurrent().pointerReleased(at[0], at[1]);
        });
    }

    private static com.codename1.ui.Component find(com.codename1.ui.Container root, String name) {
        if (root == null) {
            return null;
        }
        for (int i = 0; i < root.getComponentCount(); i++) {
            com.codename1.ui.Component c = root.getComponentAt(i);
            if (name.equals(c.getName()) && c.isVisible()) {
                return c;
            }
            if (c instanceof com.codename1.ui.Container) {
                com.codename1.ui.Component r = find((com.codename1.ui.Container) c, name);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private void command(final String id) {
        edt(() -> {
            CommandSet cmds = app.journeyCommands();
            String why = cmds == null ? "no file open" : cmds.run(id, null);
            if (why != null) {
                obs("command", id + ": " + why);
            }
        });
    }

    // a dialog still up after a step: its title and text are recorded, then it is closed
    private void dismissDialog() {
        Form f = CN.getCurrentForm();
        if (!(f instanceof Dialog)) {
            return;
        }
        Dialog d = (Dialog) f;
        StringBuilder text = new StringBuilder(String.valueOf(d.getTitle()));
        collectText(d.getContentPane(), text);
        dialogs.add(step + ": " + text);
        obs("dialog", text.toString());
        // the save of a Word, Excel or PowerPoint file asks before it drops markup the format
        // cannot keep; a person answers it, and closing it unanswered cancelled the save, so
        // a rename (which saves under the new name) was lost on reopen -- in this journey,
        // not the product. It is answered as a person would, by saving.
        String title = String.valueOf(d.getTitle());
        if (title.startsWith("Save as")) {
            // the default answer is the raised button, wherever the row puts it (the primary
            // sits rightmost, after the alternative)
            Button save = raisedButton(d.getContentPane());
            if (save == null) {
                save = firstButton(d.getContentPane());
            }
            if (save == null) {
                save = firstButton(d.getDialogComponent());
            }
            if (save != null) {
                obs("answered", save.getText());
                save.pressed();
                save.released();
                return;
            }
        }
        d.dispose();
    }

    // the dialog's affirmative button: the first that does not cancel or decline
    private static Button raisedButton(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Button && "RaisedButton".equals(k.getUIID())) {
                return (Button) k;
            } else if (k instanceof Container) {
                Button b = raisedButton((Container) k);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    private static Button firstButton(Container c) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Button) {
                String t = String.valueOf(((Button) k).getText());
                if (t.indexOf("Cancel") < 0 && t.indexOf("Don") < 0 && t.length() > 0) {
                    return (Button) k;
                }
            } else if (k instanceof Container) {
                Button b = firstButton((Container) k);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    private static void collectText(Container c, StringBuilder out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof Label) {
                out.append(" | ").append(((Label) k).getText());
            } else if (k instanceof TextArea) {
                out.append(" | ").append(((TextArea) k).getText());
            } else if (k instanceof Container) {
                collectText((Container) k, out);
            }
        }
    }

    // a picture of what is on screen: the show's window while presenting, else the form
    private void shot(final String name) {
        if (out == null) {
            return;
        }
        edt(() -> {
            try {
                Presenting p = Presenting.active();
                Container root = p != null && p.getAudienceWindow() != null
                        ? p.getAudienceWindow().asContainer() : CN.getCurrentForm();
                if (root == null || root.getWidth() <= 0 || root.getHeight() <= 0) {
                    return;
                }
                Image img = Image.createImage(root.getWidth(), root.getHeight(), 0xff000000);
                root.paintComponent(img.getGraphics(), true);
                OutputStream os = FileSystemStorage.getInstance().openOutputStream(out + "/" + safe(name) + ".png");
                try {
                    ImageIO.getImageIO().save(img, os, ImageIO.FORMAT_PNG, 1f);
                } finally {
                    os.close();
                }
            } catch (IOException ex) {
                obs("shot", name + ": " + ex);
            } catch (RuntimeException ex) {
                obs("shot", name + ": " + ex);
            }
        });
    }

    private static String safe(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' ? c : '_');
        }
        return b.toString();
    }

    private void obs(String key, String value) {
        report.append("OBS\t").append(stepNo).append(' ').append(step).append('\t').append(key).append('\t')
                .append(flat(value)).append('\n');
    }

    private static String flat(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c == '\n' || c == '\t' || c == '\r' ? ' ' : c);
        }
        return b.toString();
    }

    private void check(String name, boolean applies, boolean pass, String detail) {
        report.append("CHECK\t").append(name).append('\t').append(!applies ? "SKIP" : pass ? "PASS" : "FAIL")
                .append('\t').append(flat(detail)).append('\n');
    }

    private void finish() {
        if (finished) {
            return;
        }
        step = "end";
        check("no-exception", true, exceptions.isEmpty() && problems.isEmpty() && errorDialogs().length() == 0,
                exceptions + " " + problems + errorDialogs());
        check("opened", opened != null, openedOk, String.valueOf(opened));
        check("saved-state", openedOk, saveStatus == null || saveStatus.indexOf("Not saved yet") < 0,
                String.valueOf(saveStatus));
        check("in-recent", openedOk, inRecent, String.valueOf(opened));
        check("presented", isDeck, presented, "");
        check("full-screen", presented, fullScreen, fullScreenDetail);
        check("window-focused", presented && fullScreenDetail.startsWith("window"), windowFocused,
                "the show's window has the keyboard");
        check("keys-move", keysTried > 0, keysMoved == keysTried, keysMoved + "/" + keysTried + keyDetail);
        check("escape-ends", escapeTried, escaped, "");
        check("controls-on-move", controlsTried, controlsShown, "");
        check("narration-advances", narrationTried, narrationAdvanced, narrationDetail);
        check("info", infoTried, infoShown, "");
        check("reopen", reopenTried && renamedTo != null, renamedTo != null && renamedTo.equals(reopenedTitle),
                renamedTo + " -> " + reopenedTitle);
        check("dialogs", true, true, dialogs.toString());
        finished = true;
        if (ACTIVE[0] == this) { //NOPMD CompareObjectsWithEquals - the run in progress
            ACTIVE[0] = null;
        }
        if (out != null) {
            try {
                OutputStream os = FileSystemStorage.getInstance().openOutputStream(out + "/report.txt");
                try {
                    os.write(report.toString().getBytes("UTF-8"));
                } finally {
                    os.close();
                }
            } catch (IOException ex) {
                Log.e(ex);
            }
        }
    }

    // prompts that report a failure, as opposed to a question a step asked on purpose
    private String errorDialogs() {
        StringBuilder b = new StringBuilder();
        for (String d : dialogs) {
            if (d.indexOf("Cannot") >= 0 || d.indexOf("rror") >= 0 || d.indexOf("Exception") >= 0
                    || d.indexOf("could not") >= 0) {
                b.append(' ').append(d);
            }
        }
        return b.toString();
    }

    private static void edt(Runnable r) {
        if (CN.isEdt()) {
            r.run();
        } else {
            CN.callSeriallyAndWait(r, 20000);
        }
    }

    private static void sleep(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static String read(String path) throws IOException {
        String p = path.startsWith("/") ? "file://" + path : path;
        InputStream in = FileSystemStorage.getInstance().openInputStream(p);
        try {
            return new String(Util.readInputStream(in), "UTF-8");
        } finally {
            in.close();
        }
    }
}
