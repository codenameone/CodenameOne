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
package com.codename1.appadvisor;

import com.codename1.components.Confetti;
import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.CodeCompletion;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeEditor;
import com.codename1.ui.CodeLineHighlight;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/// Fixes one finding: what is wrong, the suggested fix and the file in an editor. Saving reviews the
/// application again, and the finding's mark turns into a check mark when its rule passes.
final class FixView extends Container {
    /// How long the typing has to rest before the file is compiled.
    private static final int REST = 600;
    private static final int PIECES = 60;
    private static final int ALL_CLEAR = 260;

    private final AppAdvisor app;
    /// The finding, or null for a file that is only looked at, and its number in the report.
    private Map<String, Object> check;
    private int number;
    private final CheckMark mark;
    private final ProgressBar progress;
    private final Label settled = new Label("", "StudioSubject");
    private final SpanLabel status = new SpanLabel("", "StudioHint");
    private final Container tabs = new Container(new FlowLayout(Component.LEFT, Component.CENTER));
    private final Container body = new Container(new BorderLayout());
    private final Container card = new Container(BoxLayout.y());
    private final Button save = new Button("Save and check", "StudioToolOn");
    private final Button undo = new Button("Undo my change", "StudioTool");
    private final Button accept = new Button("Dismiss...", "StudioTool");
    private final Button next = new Button("Next finding", "StudioToolOn");
    private CodeEditor editor;
    private UITimer timer;
    private String path = "";
    private String base = "";
    private String text = "";
    private String suggested;
    private int suggestedLine;
    private boolean busy;
    /// How many findings like this one were open, and how many in all, when it was last settled or opened.
    private int before;
    private int all;
    /// Counts the texts the compiler was asked about: an answer about an older one is not shown.
    private int asked;

    FixView(AppAdvisor app, int number, String path, int line, boolean apply) {
        super(new BorderLayout());
        this.app = app;
        this.number = number;
        List<Map<String, Object>> checks = Data.maps(app.getReport(), "checks");
        check = number < 0 || number >= checks.size() ? null : checks.get(number);
        before = check == null ? 0 : Data.open(app.getReport(), Data.key(check));
        all = Data.open(app.getReport(), null);
        mark = check == null ? null : new CheckMark(Data.s(check, "outcome", "NOTE"));
        progress = new ProgressBar(Views.settled(app.getReport()));
        add(BorderLayout.NORTH, head());
        Container middle = new Container(new BorderLayout());
        middle.add(BorderLayout.NORTH, BoxLayout.encloseY(card, tabs));
        middle.add(BorderLayout.CENTER, body);
        middle.setUIID("AdvisorFixBody");
        add(BorderLayout.CENTER, middle);
        add(BorderLayout.SOUTH, foot());
        open(path, line, apply);
    }

    // ------------------------------------------------------------------ parts

    private Component head() {
        Container head = new Container(new BorderLayout(), "StudioHeader");
        Container words = new Container(BoxLayout.y());
        words.add(new SpanLabel(check == null ? "Source" : Data.s(check, "message", ""), "AdvisorFixTitle"));
        if (check != null && Data.s(check, "advice") != null) {
            words.add(new SpanLabel(Data.s(check, "advice"), "StudioMessage"));
        }
        head.add(BorderLayout.CENTER, words);
        if (mark != null) {
            head.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(mark));
        }
        count();
        head.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(BoxLayout.encloseY(settled, progress)));
        return head;
    }

    private void count() {
        int fixed = app.getFixed();
        settled.setText(Views.settledText(app.getReport()) + (fixed == 0 ? "" : ", " + fixed + " fixed"));
    }

    private Component foot() {
        Container foot = new Container(new BorderLayout(), "AdvisorFixFoot");
        Button back = new Button("Back to the list", "StudioTool");
        back.addActionListener(e -> Changes.leave(this, app::back));
        save.addActionListener(e -> save());
        undo.addActionListener(e -> undo());
        undo.setVisible(false);
        accept.setVisible(check != null && Changes.canDismiss(check));
        accept.addActionListener(e -> Changes.accept(app, check));
        next.setHidden(true);
        next.addActionListener(e -> Changes.leave(this, () -> app.fixNext()));
        foot.add(BorderLayout.WEST, back);
        foot.add(BorderLayout.CENTER, status);
        foot.add(BorderLayout.EAST, FlowLayout.encloseRight(undo, accept, save, next));
        return foot;
    }

    /// The files that have to do with the finding: where it is fixed, and what caused it.
    private void tabs() {
        tabs.removeAll();
        Map<String, Object> change = check == null ? null : Data.map(check, "change");
        if (change != null) {
            tab(Data.s(change, "path", ""), Data.i(change, "line", 0), "Fix it in");
        }
        String where = check == null ? "" : Data.s(check, "where", "");
        if (Views.isSource(where)) {
            String cause = where.substring(0, where.lastIndexOf(':'));
            if (change == null || !cause.equals(Data.s(change, "path"))) {
                tab(cause, Views.line(where), change == null ? "Found in" : "Because of");
            }
        }
        if (tabs.getComponentCount() == 0) {
            tab(path, 0, "In");
        }
    }

    private void tab(String to, int line, String why) {
        tabs.add(new Label(why, "AdvisorWhy"));
        Button b = new Button(Views.shortPlace(to), to.equals(path) ? "AdvisorTabOn" : "AdvisorTab");
        b.addActionListener(e -> {
            if (!to.equals(path)) {
                Changes.leave(this, () -> open(to, line, false));
            }
        });
        tabs.add(b);
    }

    /// What the suggestion takes out and puts in, with the button that does it.
    private void card() {
        card.removeAll();
        Map<String, Object> s = check == null || mark.isFixed() ? null : Data.map(check, "suggestion");
        boolean icon = check != null && !mark.isFixed() && "ICON-ALPHA".equals(Data.s(check, "id"));
        if (s == null && !icon) {
            return;
        }
        Container c = new Container(BoxLayout.y(), "AdvisorSuggestion");
        c.add(new Label("Suggested fix", "AdvisorSuggested"));
        c.add(new SpanLabel(icon ? "Fill what is transparent with the picture's own background colour" : Data.s(s, "title", ""),
                "StudioMessage"));
        if (s != null) {
            Views.diff(c, s);
        }
        boolean code = s != null && Data.b(s, "code");
        if (icon || code || suggested != null) {
            Button use = new Button(icon ? "Fill the background" : code ? "Insert at the cursor"
                    : Data.b(s, "ready") ? "Use this fix" : "Put it in the editor", "AdvisorUse");
            use.addActionListener(e -> {
                if (icon) {
                    write(() -> AppAdvisor.getService().fillIcon(path), null);
                } else if (code) {
                    insert();
                } else {
                    use(Data.b(s, "ready"));
                }
            });
            c.add(FlowLayout.encloseIn(use));
        }
        card.add(c);
    }

    // ------------------------------------------------------------------ the file

    private void open(String to, int line, boolean apply) {
        open(to, line, apply, null);
    }

    /// @param then what is done once the file is shown, or null
    private void open(final String to, final int line, final boolean apply, final Runnable then) {
        if (busy) {
            // A change is being written, and its answer is about the file that is open.
            return;
        }
        busy = true;
        AppAdvisor.off(() -> {
            final Map<String, Object> f = Data.parse(AppAdvisor.getService().edit(to, line, number));
            CN.callSerially(() -> {
                busy = false;
                path = to; // NOPMD LateCallback - one at a time, see busy
                show(f, line, apply);
                if (then != null) {
                    then.run();
                }
            });
        });
    }

    private void show(Map<String, Object> f, int line, boolean apply) {
        String problem = Data.error(f);
        body.removeAll();
        editor = null;
        base = Data.s(f, "text", "");
        text = base;
        suggested = Data.s(f, "suggested");
        suggestedLine = Data.i(f, "suggestedLine", 1);
        undo.setVisible(Data.b(f, "undo"));
        tabs();
        card();
        if (problem != null) {
            // A picture or a directory: it is changed in another program, and looked at again here.
            body.add(BorderLayout.CENTER, FlowLayout.encloseCenterMiddle(new Label(path, "StudioSubtle")));
            save.setText("Check again");
            say("Change it, then check again.", false);
            layout();
            return;
        }
        save.setText("Save and check");
        editor = new CodeEditor(Data.s(f, "language", "text"), base);
        editor.setUIID("AdvisorEditor");
        editor.setTheme(Boolean.TRUE.equals(CN.isDarkMode()) ? "dark" : "light");
        final CodeEditor made = editor;
        // The editor makes the part that draws the text later, and that part has the font.
        made.addReadyListener(e -> {
            for (Component view : made) {
                view.getAllStyles().setFont(Font.createSystemFont(Font.FACE_MONOSPACE, Font.STYLE_PLAIN, Font.SIZE_LARGE));
            }
            made.revalidateLater();
        });
        editor.setCompletionProvider((ed, code, cursor, results) -> AppAdvisor.off(() -> {
            final List<CodeCompletion> items = new ArrayList<CodeCompletion>();
            for (Map<String, Object> i : Data.maps(Data.parse(AppAdvisor.getService().complete(path, code, cursor)), "items")) {
                items.add(new CodeCompletion(Data.s(i, "shown", ""), Data.s(i, "inserted", "")).setType(Data.s(i, "type", ""))
                        .setDetail(Data.s(i, "detail", "")));
            }
            CN.callSerially(() -> results.onSucess(items));
        }));
        editor.addChangeListener(e -> changed());
        body.add(BorderLayout.CENTER, editor);
        say(Data.b(f, "there") ? "" : "The file is made when you save it.", false);
        layout();
        Map<String, Object> s = check == null ? null : Data.map(check, "suggestion");
        if (apply && suggested != null) {
            use(true);
        } else if (suggested != null && s != null && !Data.b(s, "ready") && !mark.isFixed()) {
            // Only its words are missing, so it opens written, with the cursor where they go.
            use(false);
        } else {
            goTo(Math.max(1, line), true);
        }
    }

    private void layout() {
        if (getComponentForm() != null) {
            getComponentForm().revalidate();
        }
    }

    /// Puts the cursor on a line and marks the line as the one the finding is about. The cursor goes
    /// to the end where something is written next, and else to the start: the end of a long line
    /// would scroll the start of every line out of view.
    private void goTo(int line, boolean finding) {
        List<String> lines = Views.lines(text);
        int at = Math.min(line, lines.size());
        int offset = 0;
        for (int i = 0; i < at; i++) {
            offset += lines.get(i).length() + (i == 0 ? 0 : 1);
        }
        boolean open = check != null && !mark.isFixed();
        editor.setLineHighlights(Collections.singletonList(new CodeLineHighlight(at, at,
                getUIManager().getComponentStyle(open && finding ? "AdvisorRemoved" : "AdvisorAdded").getFgColor(), 40)));
        if (open && finding) {
            List<CodeDiagnostic> marks = new ArrayList<CodeDiagnostic>();
            marks.add(new CodeDiagnostic(at, 1, at, lines.get(at - 1).length() + 1, Data.s(check, "message", ""))
                    .setSeverity("BLOCKER".equals(Data.s(check, "outcome")) ? CodeDiagnostic.ERROR : CodeDiagnostic.WARNING));
            editor.setDiagnostics(marks);
        } else {
            editor.setDiagnostics(null);
        }
        Map<String, Object> s = check == null || mark.isFixed() ? null : Data.map(check, "suggestion");
        final int cursor = s != null && !Data.b(s, "ready") ? offset : offset - lines.get(at - 1).length();
        final int before = Math.max(1, at - 5);
        final int after = Math.min(lines.size(), at + 5);
        final CodeEditor on = editor;
        CN.callSerially(() -> {
            // Each of these takes the cursor along, so the cursor goes back to its line last.
            on.scrollToLine(after);
            on.scrollToLine(before);
            on.setCursorPosition(cursor);
            on.requestFocus();
        });
    }

    private void changed() {
        final CodeEditor of = editor;
        of.getText(now -> {
            if (of != editor || now == null || now.equals(text)) {
                return;
            }
            text = now;
            say(isDirty() ? "Not saved" : "", false);
            asked++;
            if (timer != null) {
                timer.cancel();
            }
            if (getComponentForm() != null) {
                timer = UITimer.timer(REST, false, getComponentForm(), this::compile);
            }
        });
    }

    /// Marks what the compiler says of the text as it is now.
    private void compile() {
        final int ask = asked;
        final String of = path;
        final String now = text;
        final CodeEditor on = editor;
        AppAdvisor.off(() -> {
            final Map<String, Object> answer = Data.parse(AppAdvisor.getService().check(of, now));
            CN.callSerially(() -> {
                if (ask == asked && on != null && on == editor && Data.error(answer) == null) {
                    errors(answer);
                }
            });
        });
    }

    /// Marks the errors in this file and answers the first one's text, or null.
    private String errors(Map<String, Object> answer) {
        return errors(answer, true);
    }

    /// @param clear whether no error takes the marks there are away
    private String errors(Map<String, Object> answer, boolean clear) {
        List<CodeDiagnostic> marks = new ArrayList<CodeDiagnostic>();
        String first = null;
        for (Map<String, Object> e : Data.maps(answer, "errors")) {
            String message = Data.s(e, "message", "");
            int line = Data.i(e, "line", 1);
            if (first == null) {
                first = Views.shortPlace(Data.s(e, "path", "")) + ':' + line + ": " + message;
            }
            if (path.equals(Data.s(e, "path"))) {
                marks.add(new CodeDiagnostic(line, Data.i(e, "column", 1), message));
            }
        }
        if (editor != null && (clear || first != null)) {
            editor.setDiagnostics(marks);
        }
        return first;
    }

    private void use(boolean save) {
        String now = suggested;
        text = now;
        editor.setText(now);
        goTo(suggestedLine, false);
        if (save) {
            save();
        } else {
            say("Finish the line, then save.", false);
        }
    }

    private void insert() {
        final CodeEditor on = editor;
        on.getCursorPosition(at -> {
            final String now = text;
            AppAdvisor.off(() -> {
                final Map<String, Object> answer = Data.parse(AppAdvisor.getService().insert(number, now, at.intValue()));
                CN.callSerially(() -> {
                    if (on == editor) {
                        on.getText(current -> inserted(on, now, current, answer));
                    }
                });
            });
        });
    }

    /// Shows the text with the code in it, unless somebody typed since: what was typed is not in it.
    private void inserted(CodeEditor on, String from, String current, Map<String, Object> answer) {
        if (on != editor) {
            return;
        }
        if (Data.error(answer) != null) {
            say(Data.error(answer), true);
            return;
        }
        if (current != null && !current.equals(from)) {
            say("The text changed meanwhile. Insert the code again.", true);
            return;
        }
        text = Data.s(answer, "text", from);
        editor.setText(text);
        goTo(Data.i(answer, "line", 1), false);
        say("Fit it to your screen, then save.", false);
        asked++;
        compile();
    }

    // ------------------------------------------------------------------ saving

    private interface Change {
        String make();
    }

    void save() {
        if (busy) {
            return;
        }
        final String of = path;
        final String from = base;
        if (editor == null) {
            write(null, null);
            return;
        }
        editor.getText(now -> {
            final String to = now == null ? text : now;
            text = to;
            write(to.equals(from) ? null : () -> AppAdvisor.getService().save(of, from, to), to);
        });
    }

    private void undo() {
        // The file is read again after it, so what is only typed would go.
        Changes.leave(this, () -> write(() -> AppAdvisor.getService().undo(path), null));
    }

    /// Makes a change, reviews again and says what came of it.
    ///
    /// @param change null to only review
    /// @param to what the file has then, or null to read it again
    private void write(final Change change, final String to) {
        if (busy) {
            return;
        }
        busy = true;
        asked++;
        save.setEnabled(false);
        final CodeEditor on = editor;
        final boolean again = change != null && to == null;
        if (again && on != null) {
            // The file is read again after this, and what is typed until then would be gone.
            on.setReadOnly(true);
        }
        say("Checking...", false);
        AppAdvisor.off(() -> {
            final Map<String, Object> answer = change == null ? null : Data.parse(change.make());
            if (answer == null || Data.error(answer) == null) {
                app.review(change == null);
            }
            CN.callSerially(() -> {
                busy = false;
                save.setEnabled(true);
                if (app.getFixView() != this) {
                    // Somebody went on meanwhile: the change is made, and what is up is about the new report.
                    app.reviewed();
                    return;
                }
                if (answer != null && Data.error(answer) != null) {
                    if (again && on != null) {
                        on.setReadOnly(false);
                    }
                    say(Data.error(answer), true);
                    return;
                }
                if (to != null) {
                    base = to; // NOPMD LateCallback - getFixView() above tells whether it is still up
                }
                done(answer, change != null);
                if (again) {
                    // The new editor starts empty of all that was just said about the file.
                    final String said = status.getText();
                    final String look = status.getTextUIID();
                    open(path, 1, false, () -> {
                        if (errors(answer, false) != null || !isDirty()) {
                            say(said, "AdvisorProblem".equals(look));
                        }
                    });
                }
            });
        });
    }

    private void done(Map<String, Object> answer, boolean changed) {
        String error = answer == null ? null : errors(answer);
        undo.setVisible(undo.isVisible() || changed);
        if (app.getReport() == null) {
            say(app.getFailure(), true);
            return;
        }
        progress.moveTo(Views.settled(app.getReport()));
        int left = check == null ? 0 : Data.open(app.getReport(), Data.key(check));
        int more = Data.open(app.getReport(), null) - (all - (before - left));
        String wrong = error == null ? null : "Saved, and it does not compile. " + error;
        if (check == null || mark.isFixed() && left <= before) {
            count();
            say(error == null ? "Saved" : wrong, error != null);
        } else if (mark.isFixed()) {
            mark.reopen();
            app.reopened();
            settle(left);
            find();
            count();
            next.setHidden(true);
            accept.setVisible(Changes.canDismiss(check));
            say("The finding is back.", true);
        } else if (left < before && error == null && Data.isSettled(app.getReport(), Data.s(check, "id", ""), more)) {
            settle(left);
            fixed(more);
        } else {
            find();
            count();
            String still = answer != null && Data.b(answer, "needsBuild")
                    ? "Saved. This rule reads the compiled classes: build the project, then check again."
                    : left < before ? "The rule has nothing to check now, so this is not fixed. See the other findings."
                    : "The rule still finds this" + (changed ? " after the change." : ".");
            say(error == null ? still : wrong, true);
        }
        layout();
    }

    private void settle(int left) {
        before = left;
        all = Data.open(app.getReport(), null);
    }

    /// Lines move while a file is edited, and the finding may have a new number.
    private void find() {
        number = Data.number(app.getReport(), check);
        if (number >= 0) {
            check = Data.maps(app.getReport(), "checks").get(number);
        }
    }

    /// There is a new report, and the file here is not saved: it stays, with the finding's new number.
    void reviewed() {
        if (busy || app.getReport() == null) {
            return;
        }
        if (check != null && !mark.isFixed()) {
            find();
        }
        progress.moveTo(Views.settled(app.getReport()));
        count();
        layout();
    }

    private void fixed(int more) {
        app.countFixed();
        mark.fix();
        count();
        card();
        accept.setVisible(false);
        int left = Data.open(app.getReport(), null);
        next.setHidden(left == 0);
        next.setText("Next finding (" + left + " left)");
        if (editor != null) {
            editor.setLineHighlights(null);
        }
        say(left == 0 ? "Fixed. Nothing is open any more." : more > 0 ? "Fixed. The change brought up " + more
                + (more == 1 ? " new finding." : " new findings.") : "Fixed.", false);
        Confetti.burst(getComponentForm(), left == 0 ? ALL_CLEAR : PIECES);
    }

    private void say(String what, boolean problem) {
        status.setTextUIID(problem ? "AdvisorProblem" : "StudioHint");
        status.setText(what == null ? "" : what);
        if (getComponentForm() != null) {
            status.getParent().revalidateLater();
        }
    }

    // ------------------------------------------------------------------ state

    String getPath() {
        return path;
    }

    boolean isDirty() {
        return editor != null && !text.equals(base);
    }

    boolean isFixed() {
        return mark != null && mark.isFixed();
    }

    boolean isBusy() {
        return busy;
    }

    CodeEditor getEditor() {
        return editor;
    }

    String getStatus() {
        return status.getText();
    }
}
