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

import com.codename1.presentation.Presentation;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideAnimation;
import com.codename1.presentation.SlideRenderer;
import com.codename1.presentation.SlideShow;
import com.codename1.presentation.TextFrame;
import com.codename1.presentation.Transition;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TopLevelContainer;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.Style;

/// Keynote's presenter display: the current slide and the next one, the presenter notes, the
/// time of day, an elapsed or countdown timer, the slide counter ("3 of 24") and the bar
/// that is red while a build or transition still plays and green once the next click is
/// safe. Its Customize panel shows or hides each of them, puts the current or the next
/// slide in front and sets the timer; the divider between the large slide and the side
/// column drags. Every choice is kept in `PresenterSettings`.
///
/// It shows on a second display during a show, and in the show's own window in a rehearsal.
/// Before this the presenter's view was the core show's painted side panel: elapsed time,
/// the next slide and the notes at a fixed size, nothing else and nothing to change.
public final class PresenterView extends Container {
    private static final int PANEL = 0x15181c;
    private static final int TEXT = 0xe6e9ed;
    private static final int DIM = 0x9aa3ad;
    private static final int READY = 0x2fb344;
    private static final int BUSY = 0xd8342c;
    private static final int FRAME = 0x4a525c;
    private static final int CONTROL = 0x31373e;

    // the show the slides and builds are read from
    private final SlideShow audience;
    private final Container body;
    private final NextSlide next = new NextSlide();
    private final Pane currentPane;
    private final Pane nextPane;
    private final TextArea notes = new TextArea();
    private final Container notesBox;
    private final Divider divider = new Divider();
    private final Label clock = label("presenterClock", 4f);
    private final MonoText timer = new MonoText("presenterTimer", 9f);
    private final Label counter = label("presenterCounter", 4f);
    private final Label jump = label("presenterJump", 5f);
    private final ReadyBar ready = new ReadyBar();
    private final Container header;
    private final Container options;
    private final Container help;
    private final ActionListener<ActionEvent> slideListener;
    private long startedAt;
    private long fixedNow = -1;
    private long busyUntil;
    private int lastIndex;
    private int lastStep;
    private long lastSecond = -1;
    private boolean registered;

    /// A presenter display for a show.
    ///
    /// #### Parameters
    ///
    /// - `audience`: the show the audience sees, whose slide and builds this follows
    /// - `current`: the show placed here as the current slide: `audience` itself in a
    ///   rehearsal, a follower of it on a second display
    public PresenterView(SlideShow audience, SlideShow current) {
        super(new LayeredLayout());
        this.audience = audience;
        setName("presenterView");
        getAllStyles().setBgColor(PANEL);
        getAllStyles().setBgTransparency(255);
        startedAt = now();
        lastIndex = audience.getSlideIndex();
        lastStep = audience.getBuildStep();

        notes.setName("presenterNotes");
        notes.setEditable(false);
        notes.setFocusable(false);
        notes.setGrowByContent(true);
        notes.setUIID("PresenterNotes");
        Style ns = notes.getAllStyles();
        ns.setFgColor(TEXT);
        ns.setBgTransparency(0);
        ns.setBorder(null);
        ns.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        ns.setPadding(0, 0, 0, 0);
        ns.setMarginUnit(Style.UNIT_TYPE_DIPS);
        ns.setMargin(0, 0, 0, 0);
        notesBox = new Container(BoxLayout.y());
        // Keynote's notes sit in their own darker well, with room around the text
        Style nb = notesBox.getAllStyles();
        nb.setBgColor(0x101215);
        nb.setBgTransparency(255);
        nb.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        nb.setPadding(3, 3, 4, 4);
        nb.setBorder(com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(1.2f)
                .strokeColor(0x2a2f35).strokeOpacity(255).stroke(1, false));
        notesBox.setScrollableY(true);
        notesBox.add(notes);
        notesBox.setName("presenterNotesBox");

        currentPane = new Pane("presenterCurrentPane", "Current Slide", current);
        nextPane = new Pane("presenterNextPane", "Next Slide", next);
        body = new Container(new Split());
        Style bs = body.getAllStyles();
        bs.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        bs.setPadding(2, 3, 3, 3);
        body.add(currentPane);
        body.add(divider);
        body.add(nextPane);
        body.add(notesBox);

        Button smaller = small("presenterNotesSmaller", "A-", () -> notesSize(-1));
        Button bigger = small("presenterNotesBigger", "A+", () -> notesSize(1));
        Button customize = small("presenterCustomize", "Customize", () -> setOptionsShown(!isOptionsShown()));
        Button keys = small("presenterKeys", "?", () -> setHelpShown(!isHelpShown()));
        // Keynote's header: the time of day at the left, the timer large in the middle, the
        // slide counter and the controls at the right. Hidden parts are setHidden too, so
        // they give their room back instead of leaving a gap where they were.
        Container right = BoxLayout.encloseX(counter, smaller, bigger, customize, keys);
        Container middle = FlowLayout.encloseCenterMiddle(timer, jump);
        header = BorderLayout.center(middle).add(BorderLayout.WEST, BoxLayout.encloseYCenter(clock))
                .add(BorderLayout.EAST, BoxLayout.encloseYCenter(right));
        header.setName("presenterHeader");
        Style hs = header.getAllStyles();
        hs.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        hs.setPadding(1, 1, 3, 3);
        // the ready strip runs the whole width along the top edge, as Keynote's does
        Container top = BoxLayout.encloseY(ready, header);
        zero(top);
        zero(ready);
        Container main = new Container(new BorderLayout());
        zero(main);
        main.add(BorderLayout.NORTH, top);
        main.add(BorderLayout.CENTER, body);
        add(main);
        // each overlay is a full-size layer: hidden whole, or the empty layer would take
        // every click meant for the slides under it
        options = FlowLayout.encloseCenterMiddle(optionsPanel());
        options.setVisible(false);
        modal(options);
        add(options);
        help = FlowLayout.encloseCenterMiddle(helpSheet());
        help.setVisible(false);
        modal(help);
        add(help);
        show(jump, false);
        slideListener = e -> slideChanged();
        audience.addSlideListener(slideListener);
        applySettings();
        refreshSlide();
        tick();
    }

    // An open overlay owns every click over it. Its controls are not focusable, so that the
    // keys stay with the show, and a component that is neither focusable nor grabbing is no
    // pointer target: the hit test went past the checkbox to the show in the layer under it,
    // and a click on "Next slide larger than current" advanced the slide instead.
    private static void modal(Container layer) {
        layer.setGrabsPointerEvents(true);
    }

    private static Label label(String name, float mm) {
        Label l = new Label(" ");
        l.setName(name);
        l.getAllStyles().setFgColor(TEXT);
        l.getAllStyles().setBgTransparency(0);
        l.getAllStyles().setFont(Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR, mm));
        l.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS);
        l.getAllStyles().setPadding(1, 1, 2, 2);
        return l;
    }

    private static Button small(String name, String text, Runnable r) {
        Button b = new Button(text);
        b.setName(name);
        b.setUIID("PresentControl");
        b.setFocusable(false);
        b.setGrabsPointerEvents(true);
        // a dark rounded push button, like the controls along Keynote's presenter header
        for (Style s : new Style[] {b.getUnselectedStyle(), b.getSelectedStyle(), b.getPressedStyle()}) {
            s.setFgColor(TEXT);
            s.setBgTransparency(0);
            s.setFont(Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR, 3f));
            s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
            s.setPadding(1, 1, 3, 3);
            s.setMarginUnit(Style.UNIT_TYPE_DIPS);
            s.setMargin(1, 1, 1, 1);
            s.setBorder(com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(1f)
                    .strokeColor(0x4a525c).strokeOpacity(255).stroke(1, false));
            s.setBgColor(s == b.getPressedStyle() ? 0x4a525c : CONTROL); //NOPMD CompareObjectsWithEquals - which of the button's own styles this is
            s.setBgTransparency(255);
        }
        b.addActionListener(e -> r.run());
        return b;
    }

    // ------------------------------------------------------------- settings

    private Container optionsPanel() {
        Container p = new Container(BoxLayout.y());
        p.setName("presenterOptions");
        panelStyle(p);
        p.add(heading("Customize Presenter Display"));
        String[][] rows = {
            {PresenterSettings.CURRENT, "Current slide"}, {PresenterSettings.NEXT, "Next slide"},
            {PresenterSettings.NOTES, "Presenter notes"}, {PresenterSettings.CLOCK, "Clock"},
            {PresenterSettings.TIMER, "Timer"}, {PresenterSettings.COUNTER, "Slide number"},
            {PresenterSettings.READY, "Ready to advance indicator"},
        };
        for (String[] r : rows) {
            final String key = r[0];
            final CheckBox c = check("presenterOption." + key, r[1], PresenterSettings.isShown(key));
            c.addActionListener(e -> {
                PresenterSettings.setShown(key, c.isSelected());
                applySettings();
            });
            p.add(c);
        }
        final CheckBox front = check("presenterOption.nextProminent", "Next slide larger than current",
                PresenterSettings.isNextProminent());
        front.addActionListener(e -> {
            PresenterSettings.setNextProminent(front.isSelected());
            applySettings();
        });
        p.add(front);
        final CheckBox down = check("presenterOption.countdown", "Timer counts down",
                PresenterSettings.isCountdown());
        down.addActionListener(e -> {
            PresenterSettings.setCountdown(down.isSelected());
            tick();
        });
        p.add(down);
        final Label minutes = label("presenterOption.countdownMinutes", 3.5f);
        minutes.setText(PresenterSettings.getCountdownMinutes() + " min");
        Button less = small("presenterOption.countdownLess", "-", () -> {
            PresenterSettings.setCountdownMinutes(PresenterSettings.getCountdownMinutes() - 5);
            minutes.setText(PresenterSettings.getCountdownMinutes() + " min");
            tick();
        });
        Button more = small("presenterOption.countdownMore", "+", () -> {
            PresenterSettings.setCountdownMinutes(PresenterSettings.getCountdownMinutes() + 5);
            minutes.setText(PresenterSettings.getCountdownMinutes() + " min");
            tick();
        });
        p.add(FlowLayout.encloseIn(less, minutes, more));
        p.add(FlowLayout.encloseRight(small("presenterOptionsDone", "Done", () -> setOptionsShown(false))));
        return p;
    }

    private static void panelStyle(Container p) {
        Style s = p.getAllStyles();
        s.setBgColor(0x262b31);
        s.setBgTransparency(245);
        s.setPaddingUnit(Style.UNIT_TYPE_DIPS);
        s.setPadding(3, 3, 4, 4);
        s.setBorder(com.codename1.ui.plaf.RoundRectBorder.create().cornerRadius(2));
    }

    private static Label heading(String text) {
        Label l = label(null, 4.5f);
        l.setText(text);
        return l;
    }

    private static CheckBox check(String name, String text, boolean on) {
        CheckBox c = new CheckBox(text);
        c.setName(name);
        c.setSelected(on);
        c.setFocusable(false);
        c.setGrabsPointerEvents(true);
        c.getAllStyles().setFgColor(TEXT);
        c.getAllStyles().setBgTransparency(0);
        c.getAllStyles().setFont(Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR, 3.5f));
        return c;
    }

    // Keynote's keyboard help sheet, opened with '?'
    private static Container helpSheet() {
        Container p = new Container(BoxLayout.y());
        p.setName("presenterHelp");
        panelStyle(p);
        p.add(heading("Keyboard Shortcuts"));
        String[][] rows = {
            {"Right, Down, Space, Return", "Next build or slide"},
            {"Left, Up, Delete", "Previous build or slide"},
            {"Home / End", "First / last slide"},
            {"Slide number, then Return", "Go to that slide"},
            {"B", "Black screen (any key returns)"},
            {"W", "White screen (any key returns)"},
            {"R", "Reset the timer"},
            {"S", "Show or hide the slide number"},
            {"+ / -", "Larger / smaller notes"},
            {"?", "Show or hide this list"},
            {"Esc", "End the show"},
        };
        for (String[] r : rows) {
            Label k = label(null, 3.5f);
            k.setText(r[0]);
            Label v = label(null, 3.5f);
            v.setText(r[1]);
            v.getAllStyles().setFgColor(DIM);
            p.add(BorderLayout.west(k).add(BorderLayout.EAST, v));
        }
        return p;
    }

    /// Shows or hides each element as `PresenterSettings` says, and sets the notes size.
    public void applySettings() {
        show(clock, PresenterSettings.isShown(PresenterSettings.CLOCK));
        show(timer, PresenterSettings.isShown(PresenterSettings.TIMER));
        show(counter, PresenterSettings.isShown(PresenterSettings.COUNTER));
        show(ready, PresenterSettings.isShown(PresenterSettings.READY));
        notes.getAllStyles().setFont(Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR,
                PresenterSettings.getNotesSize()));
        notes.setShouldCalcPreferredSize(true);
        if (body.getWidth() > 0) {
            body.forceRevalidate();
        }
        revalidateLater();
        repaint();
    }

    private static void zero(Component c) {
        Style s = c.getAllStyles();
        s.setPadding(0, 0, 0, 0);
        s.setMargin(0, 0, 0, 0);
        s.setBorder(null);
    }

    private static void show(Component c, boolean on) {
        c.setVisible(on);
        c.setHidden(!on);
    }

    private void notesSize(int delta) {
        PresenterSettings.setNotesSize(PresenterSettings.getNotesSize() + delta);
        applySettings();
    }

    /// Makes the notes text larger or smaller by a step, as `+` and `-` do.
    ///
    /// #### Parameters
    ///
    /// - `delta`: +1 or -1
    public void changeNotesSize(int delta) {
        notesSize(delta);
    }

    /// Shows or hides the Customize panel.
    ///
    /// #### Parameters
    ///
    /// - `shown`: true to show it
    public void setOptionsShown(boolean shown) {
        options.setVisible(shown);
        repaint();
    }

    /// Whether the Customize panel shows.
    ///
    /// #### Returns
    ///
    /// true when open
    public boolean isOptionsShown() {
        return options.isVisible();
    }

    /// Shows or hides the keyboard shortcuts sheet.
    ///
    /// #### Parameters
    ///
    /// - `shown`: true to show it
    public void setHelpShown(boolean shown) {
        help.setVisible(shown);
        repaint();
    }

    /// Whether the keyboard shortcuts sheet shows.
    ///
    /// #### Returns
    ///
    /// true when open
    public boolean isHelpShown() {
        return help.isVisible();
    }

    /// Shows the slide number being typed, or hides it for null.
    ///
    /// #### Parameters
    ///
    /// - `digits`: the number so far, or null
    public void setJump(String digits) {
        show(jump, digits != null);
        jump.setText(digits == null ? " " : "Go to slide " + digits);
        header.revalidateLater();
    }

    /// Starts the timer again from zero, as `R` does.
    public void resetTimer() {
        startedAt = now();
        lastSecond = -1;
        tick();
    }

    // ------------------------------------------------------------- time and slides

    private long now() {
        return fixedNow >= 0 ? fixedNow : System.currentTimeMillis();
    }

    /// Freezes the clock this view reads at `millis`; negative returns it to the system
    /// clock. For tests.
    void setClock(long millis) {
        fixedNow = millis;
        lastSecond = -1;
        tick();
    }

    private void slideChanged() {
        int idx = audience.getSlideIndex();
        int st = audience.getBuildStep();
        Slide s = slide(idx);
        int busy = 0;
        if (s != null) {
            if (idx != lastIndex) {
                if (idx > lastIndex && s.transition != null && !Transition.NONE.equals(s.transition.type)) {
                    busy = Math.max(0, s.transition.duration);
                }
                if (st == 0) {
                    busy += SlideAnimation.stepDuration(s, 0);
                }
            } else if (st > lastStep) {
                busy = SlideAnimation.stepDuration(s, st);
            }
        }
        lastIndex = idx;
        lastStep = st;
        busyUntil = now() + busy;
        refreshSlide();
        tick();
    }

    private Slide slide(int i) {
        Presentation p = audience.getPresentation();
        return i >= 0 && i < p.slides.size() ? p.slides.get(i) : null;
    }

    private void refreshSlide() {
        Slide s = slide(audience.getSlideIndex());
        String text = s == null || s.notes.isEmpty() ? "" : new TextFrame(s.notes).plainText();
        notes.setText(text.length() == 0 ? "No notes for this slide." : text);
        notes.getAllStyles().setFgColor(text.length() == 0 ? DIM : TEXT);
        counter.setText((audience.getSlideIndex() + 1) + " of " + audience.getPresentation().slides.size());
        next.repaint();
        revalidateLater();
    }

    /// True once every build and transition started by the last click has finished: the
    /// bar is green and the next click starts something new rather than cutting one short.
    ///
    /// #### Returns
    ///
    /// true when ready to advance
    public boolean isReady() {
        return now() >= busyUntil;
    }

    private void tick() {
        long t = now();
        long second = t / 1000;
        boolean readyNow = isReady();
        if (readyNow != ready.green) {
            ready.green = readyNow;
            ready.repaint();
        }
        if (second == lastSecond) {
            return;
        }
        lastSecond = second;
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(new java.util.Date(t));
        int h = c.get(java.util.Calendar.HOUR_OF_DAY);
        int m = c.get(java.util.Calendar.MINUTE);
        clock.setText((h % 12 == 0 ? 12 : h % 12) + ":" + two(m) + (h < 12 ? " AM" : " PM"));
        long elapsed = Math.max(0, t - startedAt) / 1000;
        if (PresenterSettings.isCountdown()) {
            long left = PresenterSettings.getCountdownMinutes() * 60L - elapsed;
            timer.setText((left < 0 ? "+" : "") + duration(Math.abs(left)) + " left");
            timer.getAllStyles().setFgColor(left < 0 ? BUSY : TEXT);
            timer.repaint();
        } else {
            timer.setText(duration(elapsed));
            timer.getAllStyles().setFgColor(TEXT);
            timer.repaint();
        }
        header.revalidateLater();
    }

    private static String duration(long secs) {
        long h = secs / 3600;
        long m = secs / 60 % 60;
        long s = secs % 60;
        return (h > 0 ? h + ":" + two((int) m) : Long.toString(m)) + ":" + two((int) s);
    }

    private static String two(int v) {
        return v < 10 ? "0" + v : Integer.toString(v);
    }

    /// The clock text, the timer, the counter: what the header shows now.
    ///
    /// #### Returns
    ///
    /// the clock, timer and counter texts
    public String[] getHeaderTexts() {
        return new String[] {clock.getText(), timer.getText(), counter.getText()};
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        TopLevelContainer f = getTopLevelContainer();
        if (f != null && !registered) {
            f.registerAnimated(this);
            registered = true;
        }
    }

    @Override
    protected void deinitialize() {
        TopLevelContainer f = getTopLevelContainer();
        if (f != null && registered) {
            f.deregisterAnimated(this);
        }
        registered = false;
        super.deinitialize();
    }

    @Override
    public boolean animate() {
        tick();
        return super.animate();
    }

    /// Stops following the show, before the view is thrown away.
    public void detach() {
        audience.removeSlideListener(slideListener);
    }

    // ------------------------------------------------------------- the parts

    // the large slide, the divider, and the side column of the small slide over the notes
    private final class Split extends Layout {
        @Override
        public void layoutContainer(Container parent) {
            int x0 = parent.getStyle().getPaddingLeftNoRTL();
            int y0 = parent.getStyle().getPaddingTop();
            int w = parent.getLayoutWidth() - x0 - parent.getStyle().getPaddingRightNoRTL();
            int h = parent.getLayoutHeight() - y0 - parent.getStyle().getPaddingBottom();
            boolean nextFront = PresenterSettings.isNextProminent();
            Component big = nextFront ? nextPane : currentPane;
            Component smallSlide = nextFront ? currentPane : nextPane;
            boolean bigOn = PresenterSettings.isShown(nextFront ? PresenterSettings.NEXT : PresenterSettings.CURRENT);
            boolean smallOn = PresenterSettings.isShown(nextFront ? PresenterSettings.CURRENT : PresenterSettings.NEXT);
            boolean notesOn = PresenterSettings.isShown(PresenterSettings.NOTES);
            boolean sideOn = smallOn || notesOn;
            int gap = Display.getInstance().convertToPixels(2.5f);
            int bigW;
            if (bigOn && sideOn) {
                bigW = w * PresenterSettings.getDivider() / 1000;
            } else if (bigOn) {
                bigW = w;
            } else {
                bigW = 0;
            }
            place(big, bigOn, x0, y0, bigW, h);
            boolean divOn = bigOn && sideOn;
            place(divider, divOn, x0 + bigW, y0, divOn ? gap : 0, h);
            int sx = x0 + bigW + (divOn ? gap : 0);
            int sw = w - (sx - x0);
            Presentation p = audience.getPresentation();
            int slideW = sw - 2 * Display.getInstance().convertToPixels(1.5f);
            int sh = smallOn ? Math.round(slideW * p.height / Math.max(1f, p.width)) + nextPane.captionHeight() : 0;
            if (notesOn && sh > h / 2) {
                sh = h / 2;
            }
            if (!notesOn) {
                sh = h;
            }
            place(smallSlide, smallOn, sx, y0, sw, sh);
            int ngap = smallOn ? gap : 0;
            // the notes line up with the slide above them, inside the same inset
            int inset = smallOn ? Display.getInstance().convertToPixels(1.5f) : 0;
            place(notesBox, notesOn, sx + inset, y0 + sh + ngap, sw - 2 * inset, h - sh - ngap);
        }

        private void place(Component c, boolean on, int x, int y, int w, int h) {
            c.setVisible(on);
            c.setX(x);
            c.setY(y);
            c.setWidth(on ? Math.max(0, w) : 0);
            c.setHeight(on ? Math.max(0, h) : 0);
        }

        @Override
        public Dimension getPreferredSize(Container parent) {
            return new Dimension(Display.getInstance().convertToPixels(120),
                    Display.getInstance().convertToPixels(70));
        }
    }

    /// The divider's position follows a drag, in thousandths of the body's width.
    void dragDividerTo(int absoluteX) {
        int w = Math.max(1, body.getWidth());
        PresenterSettings.setDivider((absoluteX - body.getAbsoluteX()) * 1000 / w);
        body.forceRevalidate();
        repaint();
    }

    private final class Divider extends Component {
        Divider() {
            setName("presenterDivider");
            setFocusable(false);
            zero(this);
            getAllStyles().setBgTransparency(0);
            setGrabsPointerEvents(true);
        }

        @Override
        public void pointerDragged(int x, int y) {
            dragDividerTo(x);
        }

        @Override
        public void pointerReleased(int x, int y) {
            dragDividerTo(x);
        }

        @Override
        public void paint(Graphics g) {
            g.setColor(0x3a4048);
            int cx = getX() + getWidth() / 2;
            g.fillRect(cx - 1, getY(), 2, getHeight());
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(Display.getInstance().convertToPixels(2), 1);
        }
    }

    // the next visible slide, fitted, or "End of show"
    private final class NextSlide extends Component {
        private final SlideRenderer renderer = new SlideRenderer();

        NextSlide() {
            setName("presenterNext");
            setFocusable(false);
            zero(this);
            getAllStyles().setBgTransparency(0);
        }

        @Override
        public void paint(Graphics g) {
            Presentation p = audience.getPresentation();
            int n = -1;
            for (int i = audience.getSlideIndex() + 1; i < p.slides.size(); i++) {
                if (!p.slides.get(i).hidden) {
                    n = i;
                    break;
                }
            }
            if (n < 0) {
                // Keynote's placeholder past the last slide: a dark card, the words centred
                g.setColor(0x0c0e10);
                g.fillRect(getX(), getY(), getWidth(), getHeight());
                Font f = Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR, 4f);
                g.setFont(f);
                g.setColor(DIM);
                String t = "End of show";
                g.drawString(t, getX() + (getWidth() - f.stringWidth(t)) / 2,
                        getY() + (getHeight() - f.getHeight()) / 2);
                return;
            }
            float scale = Math.min(getWidth() / p.width, getHeight() / p.height);
            int w = Math.round(p.width * scale);
            int h = Math.round(p.height * scale);
            renderer.paint(g, p, p.slides.get(n), getX() + (getWidth() - w) / 2,
                    getY() + (getHeight() - h) / 2, scale);
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(Display.getInstance().convertToPixels(40),
                    Display.getInstance().convertToPixels(22));
        }
    }

    /// Whether the next slide pane shows "End of show": the current slide is the last one
    /// the show will play.
    ///
    /// #### Returns
    ///
    /// true past the last visible slide
    public boolean isEndOfShow() {
        Presentation p = audience.getPresentation();
        for (int i = audience.getSlideIndex() + 1; i < p.slides.size(); i++) {
            if (!p.slides.get(i).hidden) {
                return false;
            }
        }
        return true;
    }

    // a caption over a slide fitted to the pane, aspect kept, centred, in a thin frame
    private final class Pane extends Container {
        private final Label caption;
        private final Component slide;

        Pane(String name, String title, Component slide) {
            this.slide = slide;
            setName(name);
            zero(this);
            caption = label(name + "Caption", 3f);
            caption.setText(title);
            caption.getAllStyles().setFgColor(DIM);
            caption.getAllStyles().setPadding(0, 1, 0, 0);
            setLayout(new Layout() {
                @Override
                public void layoutContainer(Container parent) {
                    Presentation p = audience.getPresentation();
                    int ch = captionHeight();
                    // room on either side, so neither slide runs into the divider
                    int inset = Display.getInstance().convertToPixels(1.5f);
                    int w = Math.max(1, parent.getWidth() - 2 * inset);
                    int h = Math.max(1, parent.getHeight() - ch);
                    float scale = Math.min(w / Math.max(1f, p.width), h / Math.max(1f, p.height));
                    int sw = Math.max(1, Math.round(p.width * scale) - 2);
                    int sh = Math.max(1, Math.round(p.height * scale) - 2);
                    int sx = inset + (w - sw) / 2;
                    // top aligned, so the two captions sit on one line as Keynote's do
                    int sy = ch;
                    caption.setX(sx);
                    caption.setY(0);
                    caption.setWidth(sw);
                    caption.setHeight(ch);
                    slide.setX(sx);
                    slide.setY(sy);
                    slide.setWidth(sw);
                    slide.setHeight(sh);
                }

                @Override
                public Dimension getPreferredSize(Container parent) {
                    return new Dimension(Display.getInstance().convertToPixels(40),
                            Display.getInstance().convertToPixels(30));
                }
            });
            add(caption);
            add(slide);
        }

        int captionHeight() {
            return caption.getPreferredH();
        }

        @Override
        public void paint(Graphics g) {
            super.paint(g);
            g.setColor(FRAME);
            g.drawRect(getX() + slide.getX() - 1, getY() + slide.getY() - 1, slide.getWidth() + 1,
                    slide.getHeight() + 1);
        }
    }

    // digits in equal cells, so the timer does not jitter as they change
    private static final class MonoText extends Component {
        private String text = " ";
        private final Font font;

        MonoText(String name, float mm) {
            setName(name);
            setFocusable(false);
            font = Font.createTrueTypeFont(Font.NATIVE_MAIN_LIGHT, mm);
            getAllStyles().setFgColor(TEXT);
            getAllStyles().setBgTransparency(0);
            getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS);
            getAllStyles().setPadding(0, 0, 2, 2);
        }

        String getText() {
            return text;
        }

        void setText(String t) {
            if (!t.equals(text)) {
                text = t;
                setShouldCalcPreferredSize(true);
                repaint();
            }
        }

        private int cell() {
            int c = 0;
            for (char d = '0'; d <= '9'; d++) {
                c = Math.max(c, font.charWidth(d));
            }
            return c;
        }

        private int width(char ch, int cell) {
            return ch >= '0' && ch <= '9' ? cell : font.charWidth(ch);
        }

        @Override
        protected Dimension calcPreferredSize() {
            int cell = cell();
            int w = 0;
            for (int i = 0; i < text.length(); i++) {
                w += width(text.charAt(i), cell);
            }
            Style s = getStyle();
            return new Dimension(w + s.getHorizontalPadding(), font.getHeight() + s.getVerticalPadding());
        }

        @Override
        public void paint(Graphics g) {
            g.setFont(font);
            g.setColor(getStyle().getFgColor());
            int cell = cell();
            int x = getX() + getStyle().getPaddingLeftNoRTL();
            int y = getY() + (getHeight() - font.getHeight()) / 2;
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                int cw = width(ch, cell);
                g.drawString(String.valueOf(ch), x + (cw - font.charWidth(ch)) / 2, y);
                x += cw;
            }
        }
    }

    // red while a build or transition plays, green when the next click is safe
    private static final class ReadyBar extends Component {
        boolean green = true;

        ReadyBar() {
            setName("presenterReady");
            setFocusable(false);
        }

        @Override
        public void paint(Graphics g) {
            g.setColor(green ? READY : BUSY);
            g.fillRect(getX(), getY(), getWidth(), getHeight());
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(Display.getInstance().convertToPixels(20),
                    Display.getInstance().convertToPixels(0.9f));
        }
    }
}
