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

    // the show the slides and builds are read from, and the one shown as the current slide
    private final SlideShow audience;
    private final SlideShow current;
    private final Container body;
    private final NextSlide next = new NextSlide();
    private final TextArea notes = new TextArea();
    private final Container notesBox;
    private final Divider divider = new Divider();
    private final Label clock = label("presenterClock", 5f);
    private final Label timer = label("presenterTimer", 5f);
    private final Label counter = label("presenterCounter", 5f);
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
        this.current = current;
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
        notesBox = new Container(BoxLayout.y());
        notesBox.setScrollableY(true);
        notesBox.add(notes);
        notesBox.setName("presenterNotesBox");

        body = new Container(new Split());
        body.add(current);
        body.add(divider);
        body.add(next);
        body.add(notesBox);

        Button smaller = small("presenterNotesSmaller", "A-", () -> notesSize(-1));
        Button bigger = small("presenterNotesBigger", "A+", () -> notesSize(1));
        Button customize = small("presenterCustomize", "Customize", () -> setOptionsShown(!isOptionsShown()));
        Button keys = small("presenterKeys", "?", () -> setHelpShown(!isHelpShown()));
        // one row each: a flow wraps its last button to a second line in an EAST slot
        Container left = BoxLayout.encloseX(clock, timer);
        Container right = BoxLayout.encloseX(smaller, bigger, customize, keys);
        header = BorderLayout.center(FlowLayout.encloseCenter(counter, jump)).add(BorderLayout.WEST, left)
                .add(BorderLayout.EAST, right);
        Container top = BoxLayout.encloseY(header, ready);
        Container main = new Container(new BorderLayout());
        main.add(BorderLayout.NORTH, top);
        main.add(BorderLayout.CENTER, body);
        add(main);
        // each overlay is a full-size layer: hidden whole, or the empty layer would take
        // every click meant for the slides under it
        options = FlowLayout.encloseCenterMiddle(optionsPanel());
        options.setVisible(false);
        add(options);
        help = FlowLayout.encloseCenterMiddle(helpSheet());
        help.setVisible(false);
        add(help);
        jump.setVisible(false);
        slideListener = e -> slideChanged();
        audience.addSlideListener(slideListener);
        applySettings();
        refreshSlide();
        tick();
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
        b.getAllStyles().setFgColor(TEXT);
        b.getAllStyles().setBgTransparency(0);
        b.getAllStyles().setFont(Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR, 3.5f));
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
        clock.setVisible(PresenterSettings.isShown(PresenterSettings.CLOCK));
        timer.setVisible(PresenterSettings.isShown(PresenterSettings.TIMER));
        counter.setVisible(PresenterSettings.isShown(PresenterSettings.COUNTER));
        ready.setVisible(PresenterSettings.isShown(PresenterSettings.READY));
        ready.setHidden(!PresenterSettings.isShown(PresenterSettings.READY));
        notes.getAllStyles().setFont(Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR,
                PresenterSettings.getNotesSize()));
        notes.setShouldCalcPreferredSize(true);
        if (body.getWidth() > 0) {
            body.forceRevalidate();
        }
        revalidateLater();
        repaint();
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
        jump.setVisible(digits != null);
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
        } else {
            timer.setText(duration(elapsed));
            timer.getAllStyles().setFgColor(TEXT);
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
            Component big = nextFront ? next : current;
            Component smallSlide = nextFront ? current : next;
            boolean bigOn = PresenterSettings.isShown(nextFront ? PresenterSettings.NEXT : PresenterSettings.CURRENT);
            boolean smallOn = PresenterSettings.isShown(nextFront ? PresenterSettings.CURRENT : PresenterSettings.NEXT);
            boolean notesOn = PresenterSettings.isShown(PresenterSettings.NOTES);
            boolean sideOn = smallOn || notesOn;
            int gap = Display.getInstance().convertToPixels(2);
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
            int sh = smallOn ? Math.round(sw * p.height / Math.max(1f, p.width)) : 0;
            if (notesOn && sh > h / 2) {
                sh = h / 2;
            }
            if (!notesOn) {
                sh = h;
            }
            place(smallSlide, smallOn, sx, y0, sw, sh);
            place(notesBox, notesOn, sx, y0 + sh, sw, h - sh);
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
                g.setColor(DIM);
                g.setFont(Font.createTrueTypeFont(Font.NATIVE_MAIN_REGULAR, 4f));
                g.drawString("End of show", getX() + 8, getY() + 8);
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
                    Display.getInstance().convertToPixels(1.2f));
        }
    }
}
