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
package com.codenameone.office.edit;

import com.codename1.io.Log;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.SlideShow;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Desktop;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Monitor;
import com.codename1.ui.Window;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;

/// A deck being presented, as Keynote presents one: the slides full screen on the main
/// display, the presenter view (the current and next slide, the notes and a timer) on a
/// second display when there is one, and a recorded narration playing from the start.
///
/// Before this the show replaced the editor inside the document's own window, so a
/// presentation was never full screen and never reached a second display. On a desktop the
/// show is now a borderless native window covering the main monitor; elsewhere it is a form
/// shown with the platform's full-screen request.
///
/// There is always a way out: Escape, and the Exit button of the control bar at the bottom
/// of the show. The same bar turns the presenter view on and off on a single display (as
/// Keynote's Rehearse view does) and plays or stops the narration, saying which it will do.
public final class Presenting {
    // the presentation on screen, at most one: a slot rather than a field written from an
    // instance, so ending a show clears it
    private static final Presenting[] ACTIVE = new Presenting[1];

    private final Form editor;
    private final PresentShow show;
    private PresentShow presenterShow;
    // the presenter display: on the second screen, or in the show's own window in a
    // rehearsal or after the control bar's Presenter view; null while the audience view shows
    private PresenterView presenterView;
    // what the show's window shows: the audience's slide or the presenter display
    private Container stage;
    // the black or white screen B and W put over the show
    private Container blank;
    // the key help sheet of a show with no presenter display
    private Container help;
    // the slide number being typed, for number + Return
    private String jumpDigits = "";
    private com.codename1.ui.Label jumpLabel;
    private Window audienceWindow;
    private Window presenterWindow;
    private Form audienceForm;
    private boolean fullScreenRequested;
    private Button narration;
    private Button presenterToggle;
    private boolean ended;
    // Record Slideshow: the recorder over the show, and the model its recording goes into
    private com.codename1.presentation.SlideShowRecorder recorder;
    private PresentationModel recordInto;
    // the control bar's holder, shown while the pointer moves and hidden once it rests
    private Component controls;
    private long lastMove;
    private boolean hideScheduled;
    // a clock frozen by tests through setClock; negative reads the system clock
    private long fixedNow = -1;

    /// How long the control bar stays after the pointer last moved, in milliseconds.
    public static final int CONTROLS_IDLE_MS = 2500;

    private Presenting(Form editor, PresentShow show) {
        this.editor = editor;
        this.show = show;
    }

    /// The presentation running, or null.
    ///
    /// #### Returns
    ///
    /// the presentation on screen
    public static Presenting active() {
        return ACTIVE[0];
    }

    /// Presents a deck from a slide.
    ///
    /// #### Parameters
    ///
    /// - `model`: the deck
    /// - `from`: the slide to start from
    ///
    /// #### Returns
    ///
    /// the presentation
    public static Presenting start(PresentationModel model, int from) {
        return start(model, from, false);
    }

    /// Starts the show, or Keynote's rehearsal of it: the presenter's view (next slide, notes
    /// and the clock) in the audience window, with no narration played.
    ///
    /// #### Parameters
    ///
    /// - `model`: the deck
    /// - `from`: the slide to start from
    /// - `rehearse`: true for the rehearsal
    ///
    /// #### Returns
    ///
    /// the presentation
    public static Presenting start(PresentationModel model, int from, boolean rehearse) {
        return start(model, from, rehearse, false);
    }

    /// Keynote's "Record Slideshow": plays the deck from `from` while recording the
    /// presenter's narration and the moment of every slide and build. Leaving the show stores
    /// the recording in the deck, replacing any it had, as one undoable edit; Play Recording
    /// then plays it.
    ///
    /// #### Parameters
    ///
    /// - `model`: the deck
    /// - `from`: the slide to start from
    ///
    /// #### Returns
    ///
    /// the presentation being recorded
    public static Presenting record(PresentationModel model, int from) {
        return start(model, from, false, true);
    }

    /// True while this show records a narration.
    public boolean isRecordingNarration() {
        return recorder != null && recorder.isRecording();
    }

    private static Presenting start(PresentationModel model, int from, boolean rehearse, boolean record) {
        if (ACTIVE[0] != null) {
            ACTIVE[0].exit();
        }
        Form editor = CN.getCurrentForm();
        if (editor != null) {
            // A text field still being edited keeps the keyboard: on the Mac port its input
            // session takes every key, so a show opened over it never saw an arrow.
            editor.stopEditing(null);
        }
        PresentShow s = new PresentShow(model.getPresentation());
        Presenting p = new Presenting(editor, s);
        s.setKeys(k -> p.key(k));
        ACTIVE[0] = p;
        s.setExitListener(e -> p.exit());
        // the narration's button says what it will do, and moving by hand stops the narration
        s.addSlideListener(e -> p.refreshBar());
        int first = s.getSlideIndex();
        if (from > 0) {
            s.goTo(Math.min(from, model.getPresentation().slides.size() - 1));
        }
        p.open(rehearse);
        if (record) {
            p.recordInto = model;
            p.recorder = new com.codename1.presentation.SlideShowRecorder(s);
            p.recorder.start();
            p.recordingBadge();
        } else if (!rehearse && s.hasRecording()) {
            // Keynote's "Play Recording": a deck with a narration recorded over it plays it.
            // From the first slide the recording plays from its start; from a later slide it
            // is joined where it reached that slide, so Play does not jump back to slide 1.
            if (s.getSlideIndex() == first) {
                s.playRecording();
            } else {
                s.playRecordingFromCurrentSlide();
            }
        }
        p.refreshBar();
        return p;
    }

    // a red "Recording" mark in the corner for as long as the narration records
    private void recordingBadge() {
        com.codename1.ui.Label rec = new com.codename1.ui.Label("\u25cf Recording");
        rec.setName("presentRecording");
        rec.getAllStyles().setFgColor(0xff453a);
        rec.getAllStyles().setBgColor(0x202428);
        rec.getAllStyles().setBgTransparency(180);
        rec.getAllStyles().setPadding(1, 1, 2, 2);
        Container layer = FlowLayout.encloseRight(rec);
        Container content = stage.getParent();
        content.add(layer);
        content.revalidate();
    }

    private void open(boolean rehearse) {
        Container content = new Container(new LayeredLayout());
        content.setUIID("SlideShowForm");
        stage = new Container(new BorderLayout());
        content.add(stage);
        if (rehearse) {
            // Keynote's Rehearse: the presenter display on the one screen
            presenterView = new PresenterView(show, show);
            stage.add(BorderLayout.CENTER, presenterView);
        } else {
            stage.add(BorderLayout.CENTER, show);
        }
        blank = new Container();
        blank.setName("presentBlank");
        blank.getAllStyles().setBgTransparency(255);
        blank.setVisible(false);
        content.add(blank);
        jumpLabel = new com.codename1.ui.Label(" ");
        jumpLabel.setName("presentJump");
        jumpLabel.getAllStyles().setFgColor(0xffffff);
        jumpLabel.getAllStyles().setBgColor(0x202428);
        jumpLabel.getAllStyles().setBgTransparency(200);
        jumpLabel.getAllStyles().setFont(com.codename1.ui.Font.createTrueTypeFont(
                com.codename1.ui.Font.NATIVE_MAIN_REGULAR, 6f));
        jumpLabel.setVisible(false);
        content.add(FlowLayout.encloseIn(jumpLabel));
        help = FlowLayout.encloseCenterMiddle(keyHelp());
        help.setVisible(false);
        content.add(help);
        controls = controlBar();
        // Keynote's show is the slide alone: its controls appear when the pointer moves and
        // leave when it rests, never covering the slide while presenting
        controls.setVisible(false);
        content.add(controls);
        Monitor[] monitors = Desktop.isSupported() ? Desktop.getInstance().getMonitors() : new Monitor[0];
        if (monitors.length > 0) {
            Monitor main = Desktop.getInstance().getPrimaryMonitor();
            audienceWindow = borderless("Presenting", main.getBounds(), content);
            Monitor other = null;
            // a rehearsal is on one screen, as Keynote's is
            for (Monitor m : rehearse ? new Monitor[0] : monitors) {
                if (!m.equals(main)) {
                    other = m;
                    break;
                }
            }
            if (other != null) {
                presenterShow = new PresentShow(show.getPresentation());
                presenterShow.follow(show);
                presenterShow.setExitListener(e -> exit());
                presenterShow.setKeys(k -> key(k));
                presenterView = new PresenterView(show, presenterShow);
                Container pc = new Container(new BorderLayout());
                pc.add(BorderLayout.CENTER, presenterView);
                presenterWindow = borderless("Presenter", other.getBounds(), pc);
                presenterWindow.show();
            }
            // over the menu bar and the Dock, which a window at the monitor's bounds left
            // showing on the Mac
            audienceWindow.setFullScreen(true);
            audienceWindow.show();
            audienceWindow.requestWindowFocus();
            audienceWindow.setFocused(show);
            return;
        }
        audienceForm = new Form("Presenting", new BorderLayout()) {
            @Override
            public void pointerHover(int[] x, int[] y) {
                super.pointerHover(x, y);
                pointerMoved();
            }
        };
        audienceForm.setUIID("SlideShowForm");
        audienceForm.getToolbar().hideToolbar();
        audienceForm.add(BorderLayout.CENTER, content);
        audienceForm.setBackCommand(new com.codename1.ui.Command("Back") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent e) {
                exit();
            }
        });
        audienceForm.show();
        fullScreenRequested = CN.isFullScreenSupported() && CN.requestFullScreen();
        show.requestFocus();
    }

    private Window borderless(String title, Rectangle bounds, Container content) {
        Window w = new Window(title, new BorderLayout()) {
            @Override
            public void pointerHover(int[] x, int[] y) {
                super.pointerHover(x, y);
                pointerMoved();
            }
        };
        w.setDecorated(false);
        w.setResizable(false);
        w.setAlwaysOnTop(true);
        w.setWindowBounds(bounds);
        w.add(BorderLayout.CENTER, content);
        // Escape reaches the show rather than closing the window at once: it first closes
        // the key help or drops a slide number being typed, as Keynote's does, and only then
        // ends the show. Any other close request (Cmd-W) ends it through exit(), which
        // disposes both windows.
        w.setCloseOperation(Window.DO_NOTHING_ON_CLOSE);
        w.addCloseListener(e -> exit());
        return w;
    }

    // the bar at the bottom of the show: the way out, the slides, the presenter view and
    // the narration
    private Component controlBar() {
        Button exit = button("Exit", FontImage.MATERIAL_CLOSE, () -> exit());
        exit.setName("presentExit");
        Button back = button("", FontImage.MATERIAL_CHEVRON_LEFT, () -> show.previous());
        Button forward = button("", FontImage.MATERIAL_CHEVRON_RIGHT, () -> show.next());
        presenterToggle = button("Presenter view", FontImage.MATERIAL_VIEW_SIDEBAR, () -> togglePresenter());
        presenterToggle.setName("presentPresenterView");
        narration = button("", FontImage.MATERIAL_MIC, () -> toggleNarration());
        narration.setName("presentNarration");
        Container bar = FlowLayout.encloseCenter(exit, back, forward, presenterToggle, narration);
        bar.setUIID("PresentControlBar");
        bar.getAllStyles().setBgColor(0x202428);
        bar.getAllStyles().setBgTransparency(170);
        bar.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        bar.getAllStyles().setPadding(1.5f, 1.5f, 3, 3);
        bar.getAllStyles().setMarginUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        bar.getAllStyles().setMarginBottom(6);
        bar.getAllStyles().setBorder(com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(2));
        Container holder = BorderLayout.south(FlowLayout.encloseCenter(bar));
        holder.setName("presentControls");
        return holder;
    }

    private Button button(String text, char icon, Runnable r) {
        Button b = new Button(text);
        b.setUIID("PresentControl");
        b.getAllStyles().setFgColor(0xffffff);
        b.getAllStyles().setBgTransparency(0);
        // sized to be read from a chair, as Keynote's are: the theme's small toolbar text and
        // a 3.5 mm icon made a strip nobody could read on a projected display
        b.getAllStyles().setFont(com.codename1.ui.Font.createTrueTypeFont(
                com.codename1.ui.Font.NATIVE_MAIN_REGULAR, 4f));
        b.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        b.getAllStyles().setPadding(1, 1, 2, 2);
        FontImage.setMaterialIcon(b, icon, 6f);
        // a click on the bar must not also reach the slide under it
        b.setFocusable(false);
        b.addActionListener(e -> {
            r.run();
            refreshBar();
            show.requestFocus();
        });
        return b;
    }

    /// The pointer moved over the show: the control bar appears and stays until the pointer
    /// has rested for `CONTROLS_IDLE_MS`. One pending check at a time, rescheduled for what
    /// is left of the wait, so a moving pointer starts no timer per event.
    void pointerMoved() {
        if (ended || controls == null) {
            return;
        }
        lastMove = now();
        if (!controls.isVisible()) {
            controls.setVisible(true);
            controls.getParent().repaint();
        }
        if (!hideScheduled) {
            hideScheduled = true;
            CN.setTimeout(CONTROLS_IDLE_MS, () -> hideIfIdle());
        }
    }

    private long now() {
        return fixedNow >= 0 ? fixedNow : System.currentTimeMillis();
    }

    /// Freezes the clock the control bar's auto-hide reads at `millis`; a negative value
    /// returns it to the system clock. While frozen, the pending timer only reschedules, so
    /// the bar leaves exactly when `tickControls` runs at a time past the idle wait.
    void setClock(long millis) {
        fixedNow = millis;
    }

    /// Runs the auto-hide check now, against the current clock. Called on the EDT.
    void tickControls() {
        hideIfIdle();
    }

    private void hideIfIdle() {
        hideScheduled = false;
        if (ended || controls == null || !controls.isVisible()) {
            return;
        }
        long rest = lastMove + CONTROLS_IDLE_MS - now();
        if (rest > 0) {
            hideScheduled = true;
            CN.setTimeout((int) rest, () -> hideIfIdle());
            return;
        }
        controls.setVisible(false);
        controls.getParent().repaint();
    }

    /// Whether the control bar shows now.
    ///
    /// #### Returns
    ///
    /// true while the pointer has moved within the last `CONTROLS_IDLE_MS`
    public boolean isControlsShown() {
        return controls != null && controls.isVisible();
    }

    private void refreshBar() {
        if (narration == null) {
            return;
        }
        narration.setVisible(show.hasRecording());
        narration.setText(show.isPlayingRecording() ? "Stop narration" : "Play narration");
        presenterToggle.setHidden(presenterWindow != null);
        presenterToggle.setText(presenterView != null ? "Audience view" : "Presenter view");
        Container p = narration.getParent();
        if (p != null) {
            p.revalidateLater();
        }
    }

    private void togglePresenter() {
        if (presenterWindow != null || stage == null) {
            return;
        }
        stage.removeAll();
        if (presenterView != null) {
            presenterView.detach();
            show.remove();
            presenterView = null;
            stage.add(BorderLayout.CENTER, show);
        } else {
            show.remove();
            presenterView = new PresenterView(show, show);
            stage.add(BorderLayout.CENTER, presenterView);
        }
        stage.revalidate();
    }

    /// Whether the presenter display shows: on the second screen, or in the show's window.
    ///
    /// #### Returns
    ///
    /// true with a presenter display
    public boolean isPresenterViewShown() {
        return presenterView != null;
    }

    /// The presenter display, or null while only the audience's slide shows.
    ///
    /// #### Returns
    ///
    /// the presenter display
    public PresenterView getPresenterView() {
        return presenterView;
    }

    /// The colour of the blank screen B or W put up, or -1 when the show is visible.
    ///
    /// #### Returns
    ///
    /// 0x000000, 0xffffff or -1
    public int getBlank() {
        return blank != null && blank.isVisible() ? blank.getStyle().getBgColor() : -1;
    }

    /// Whether the key help sheet shows, on the presenter display or over the show.
    ///
    /// #### Returns
    ///
    /// true while it shows
    public boolean isKeyHelpShown() {
        return presenterView != null ? presenterView.isHelpShown() : help != null && help.isVisible();
    }

    private void setKeyHelp(boolean on) {
        if (presenterView != null) {
            presenterView.setHelpShown(on);
        } else if (help != null) {
            help.setVisible(on);
            help.getParent().repaint();
        }
    }

    // the sheet '?' opens when there is no presenter display to open it on
    private static Container keyHelp() {
        Container p = new Container(com.codename1.ui.layouts.BoxLayout.y());
        p.setName("presentHelp");
        p.getAllStyles().setBgColor(0x202428);
        p.getAllStyles().setBgTransparency(235);
        p.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        p.getAllStyles().setPadding(3, 3, 4, 4);
        String[] rows = {"Keyboard Shortcuts", "Next: Right, Down, Space, Return",
            "Previous: Left, Up, Delete", "First / last slide: Home / End",
            "Go to slide: its number, then Return", "Black screen: B   White screen: W",
            "Show or hide this list: ?", "End the show: Esc"};
        for (String r : rows) {
            com.codename1.ui.Label l = new com.codename1.ui.Label(r);
            l.getAllStyles().setFgColor(0xffffff);
            l.getAllStyles().setBgTransparency(0);
            l.getAllStyles().setFont(com.codename1.ui.Font.createTrueTypeFont(
                    com.codename1.ui.Font.NATIVE_MAIN_REGULAR, 4f));
            p.add(l);
        }
        return p;
    }

    /// The keys Keynote's show has beyond moving: a slide number and Return jumps there, B
    /// and W blank the screen black or white until any key, `?` shows the key list, R resets
    /// the presenter's timer, S shows or hides the slide number, `+` and `-` size the notes.
    /// Answers true for a key used here, so the show does not also act on it.
    boolean key(int k) {
        if (ended) {
            return false;
        }
        if (isKeyHelpShown()) {
            setKeyHelp(false);
            return true;
        }
        if (k == '?') {
            setKeyHelp(true);
            return true;
        }
        if (k >= '0' && k <= '9') {
            jumpDigits = jumpDigits + (char) k;
            showJump();
            return true;
        }
        if (jumpDigits.length() > 0) {
            if (k == 10 || k == 13) {
                int n = Integer.parseInt(jumpDigits);
                jumpDigits = "";
                showJump();
                int count = show.getPresentation().slides.size();
                show.goTo(Math.max(0, Math.min(count, n) - 1));
                return true;
            }
            if (k == 8 || k == 127) {
                jumpDigits = jumpDigits.substring(0, jumpDigits.length() - 1);
                showJump();
                return true;
            }
            if (k == 27) {
                jumpDigits = "";
                showJump();
                return true;
            }
        }
        if (k == 'b' || k == 'B' || k == 'w' || k == 'W') {
            int color = k == 'b' || k == 'B' ? 0x000000 : 0xffffff;
            boolean on = getBlank() != color;
            blank.getAllStyles().setBgColor(color);
            blank.setVisible(on);
            blank.getParent().repaint();
            return true;
        }
        if (getBlank() >= 0) {
            // any key brings the show back, and does nothing else
            blank.setVisible(false);
            blank.getParent().repaint();
            return true;
        }
        if (presenterView != null) {
            if (k == 'r' || k == 'R') {
                presenterView.resetTimer();
                return true;
            }
            if (k == 's' || k == 'S') {
                PresenterSettings.setShown(PresenterSettings.COUNTER,
                        !PresenterSettings.isShown(PresenterSettings.COUNTER));
                presenterView.applySettings();
                return true;
            }
            if (k == '+' || k == '=') {
                presenterView.changeNotesSize(1);
                return true;
            }
            if (k == '-' || k == '_') {
                presenterView.changeNotesSize(-1);
                return true;
            }
        }
        return false;
    }

    private void showJump() {
        String d = jumpDigits.length() == 0 ? null : jumpDigits;
        if (presenterView != null) {
            presenterView.setJump(d);
        }
        if (jumpLabel != null) {
            jumpLabel.setVisible(d != null);
            jumpLabel.setText(d == null ? " " : "Go to slide " + d);
            jumpLabel.getParent().revalidateLater();
        }
    }

    private void toggleNarration() {
        if (show.isPlayingRecording()) {
            show.stopRecording();
        } else {
            show.playRecording();
        }
    }

    /// Ends the presentation and returns to the editor.
    public void exit() {
        if (ended) {
            return;
        }
        ended = true;
        if (ACTIVE[0] == this) { //NOPMD CompareObjectsWithEquals - the presentation running
            ACTIVE[0] = null;
        }
        show.stopRecording();
        if (recorder != null && recordInto != null && recorder.isRecording()) {
            recordInto.setPresentation(recorder.stop());
        }
        if (presenterView != null) {
            presenterView.detach();
        }
        try {
            if (audienceWindow != null) {
                audienceWindow.setFullScreen(false);
            }
            if (presenterWindow != null) {
                presenterWindow.dispose();
            }
            if (audienceWindow != null) {
                audienceWindow.dispose();
            }
            if (fullScreenRequested) {
                CN.exitFullScreen();
            }
            if (audienceForm != null && editor != null) {
                editor.showBack();
            }
        } catch (RuntimeException err) {
            // leaving a show must always work; a port that fails to close a window logs it
            Log.e(err);
        }
    }

    /// The audience's show.
    ///
    /// #### Returns
    ///
    /// the show on the main display
    public SlideShow getShow() {
        return show;
    }

    /// The presenter view on a second display, or null with one display.
    ///
    /// #### Returns
    ///
    /// the presenter's show
    public SlideShow getPresenterShow() {
        return presenterShow;
    }

    /// The window the audience sees, or null where there are no desktop windows.
    ///
    /// #### Returns
    ///
    /// the full-screen window
    public Window getAudienceWindow() {
        return audienceWindow;
    }

    /// The presenter's own window on a second display, or null when there is none (a
    /// rehearsal shows the presenter display in the audience's window).
    ///
    /// #### Returns
    ///
    /// the presenter's window
    public Window getPresenterWindow() {
        return presenterWindow;
    }

    /// The form the audience sees where there are no desktop windows, or null.
    ///
    /// #### Returns
    ///
    /// the full-screen form
    public Form getAudienceForm() {
        return audienceForm;
    }

    /// True once the presentation has been left.
    ///
    /// #### Returns
    ///
    /// true after `exit()`
    public boolean isEnded() {
        return ended;
    }
}
