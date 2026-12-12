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
package com.codename1.presentation;

import com.codename1.io.FileSystemStorage;
import com.codename1.media.Media;
import com.codename1.media.MediaManager;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.TopLevelContainer;
import com.codename1.ui.animations.AnimationTime;
import com.codename1.ui.animations.Motion;
import com.codename1.ui.chart.Chart;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.ui.util.UITimer;
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.LayoutPainter;
import com.codename1.wordprocessing.Picture;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;

/// Plays a presentation: slide transitions, builds, and charts that animate in as their
/// slide appears.
///
/// Tap the right two thirds, swipe left, or press right, down, space or fire to advance; tap
/// the left third, swipe right, or press left or up to go back. Hidden slides are skipped.
/// In presenter mode the slide shares the screen with the next slide, the speaker notes and
/// the elapsed time, for a second display or a rehearsal.
///
/// ```java
/// void play(byte[] bytes) throws IOException {
///     Form f = new Form("Deck", new BorderLayout());
///     SlideShow show = new SlideShow(Presentation.read(bytes));
///     show.addSlideListener(e -> Log.p("now on slide " + show.getSlideIndex()));
///     f.add(BorderLayout.CENTER, show);
///     f.show();
/// }
/// ```
///
/// Transitions and builds move on `com.codename1.ui.animations.Motion` against
/// `AnimationTime`, and the frames are painted by `SlideAnimation`, so a frame at any
/// progress can be rendered exactly. Charts on screen are live `com.codename1.ui.chart.Chart`
/// components that play their own entrance animation.
public class SlideShow extends Container {
    private static final int BACKDROP = 0x000000;
    private static final int PANEL = 0x1b1f24;
    private static final int PANEL_TEXT = 0xe6e9ed;

    private final SlideRenderer renderer = new SlideRenderer();
    private final EventDispatcher listeners = new EventDispatcher();
    private Presentation presentation;
    private int index = -1;
    private int step;
    private Slide from;
    private Map<String, SlideRenderer.ElementState> fromStates;
    private Motion transition;
    // the pairing of the two slides' elements, while a Magic Move plays
    private MagicMove magicMove;
    private Motion stepMotion;
    private long slideShownAt;
    private long startedAt;
    private boolean presenter;
    private boolean liveCharts = true;
    private boolean registered;
    private int pressX = -1;
    private int pressY = -1;
    // a recorded narration playing: its clock, the last step taken and the audio segment
    private Recording recording;
    private long recordingStartedAt;
    private int recordingStep;
    private int narrationSegment;
    private Media narration;
    // the temporary file the playing narration segment was written to, or null
    private String narrationFile;
    private static int tempCounter;
    // the show this one mirrors (a presenter view of an audience show), or null
    private SlideShow leader;
    // what a key asking to leave the show runs, or null
    private ActionListener<ActionEvent> exitListener;
    // the clips playing in place on the current slide
    private final java.util.List<PlayingClip> clipsPlaying = new java.util.ArrayList<PlayingClip>();

    /// A slide show of a presentation, on its first visible slide.
    ///
    /// #### Parameters
    ///
    /// - `presentation`: the presentation
    public SlideShow(Presentation presentation) {
        super(new ChartPlacement());
        setUIIDFinal("SlideShow");
        setFocusable(true);
        setGrabsPointerEvents(true);
        setPresentation(presentation);
    }

    /// Shows another presentation from its first visible slide.
    ///
    /// #### Parameters
    ///
    /// - `value`: the presentation
    public final void setPresentation(Presentation value) {
        if (value == null) {
            throw new IllegalArgumentException("presentation");
        }
        stopRecording();
        presentation = value;
        index = -1;
        from = null;
        transition = null;
        int first = nextVisible(-1, 1);
        show(first < 0 ? 0 : first, 0, false);
    }

    /// The presentation.
    ///
    /// #### Returns
    ///
    /// the presentation
    public Presentation getPresentation() {
        return presentation;
    }

    /// The index of the slide showing.
    ///
    /// #### Returns
    ///
    /// the index into `Presentation.getSlides()`
    public int getSlideIndex() {
        return index;
    }

    /// How many click steps of the current slide's builds have played.
    ///
    /// #### Returns
    ///
    /// the step
    public int getBuildStep() {
        return step;
    }

    /// The renderer slides are painted with.
    ///
    /// #### Returns
    ///
    /// the renderer
    public SlideRenderer getRenderer() {
        return renderer;
    }

    /// Turns presenter mode on or off: the next slide, the notes and a timer beside the
    /// slide.
    ///
    /// #### Parameters
    ///
    /// - `value`: true for presenter mode
    public void setPresenterMode(boolean value) {
        presenter = value;
        startedAt = AnimationTime.now();
        setShouldLayout(true);
        revalidateLater();
        repaint();
    }

    /// True in presenter mode.
    ///
    /// #### Returns
    ///
    /// true when presenting
    public boolean isPresenterMode() {
        return presenter;
    }

    /// Chooses whether charts are live components that animate in, the default, or painted
    /// as still pictures.
    ///
    /// #### Parameters
    ///
    /// - `value`: false for still charts
    public void setLiveCharts(boolean value) {
        liveCharts = value;
        syncCharts();
    }

    /// Adds a listener told after every change of slide or build step.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addSlideListener(ActionListener<ActionEvent> l) {
        listeners.addListener(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeSlideListener(ActionListener<ActionEvent> l) {
        listeners.removeListener(l);
    }

    private int nextVisible(int from, int dir) {
        int n = presentation.slides.size();
        for (int i = from + dir; i >= 0 && i < n; i += dir) {
            if (!presentation.slides.get(i).hidden) {
                return i;
            }
        }
        return -1;
    }

    private Slide current() {
        return index >= 0 && index < presentation.slides.size()
                ? presentation.slides.get(index) : null;
    }

    /// Plays the next build step, or moves to the next slide when every build has played.
    ///
    /// #### Returns
    ///
    /// false at the end of the presentation
    public boolean next() {
        if (leader != null) {
            return leader.next();
        }
        stopRecording();
        Slide s = current();
        if (s == null) {
            return false;
        }
        finishMotions();
        if (step < SlideAnimation.clickSteps(s)) {
            step++;
            startStep();
            fire();
            repaint();
            return true;
        }
        int n = nextVisible(index, 1);
        if (n < 0) {
            return false;
        }
        show(n, 0, true);
        return true;
    }

    /// Undoes the last build step, or moves to the previous slide with all of its builds
    /// played.
    ///
    /// #### Returns
    ///
    /// false at the start of the presentation
    public boolean previous() {
        if (leader != null) {
            return leader.previous();
        }
        stopRecording();
        Slide s = current();
        if (s == null) {
            return false;
        }
        finishMotions();
        if (step > 0) {
            step--;
            stepMotion = null;
            fire();
            repaint();
            return true;
        }
        int n = nextVisible(index, -1);
        if (n < 0) {
            return false;
        }
        show(n, SlideAnimation.clickSteps(presentation.slides.get(n)), false);
        return true;
    }

    /// Jumps to a slide with no transition and none of its click builds played.
    ///
    /// #### Parameters
    ///
    /// - `slideIndex`: the slide
    public void goTo(int slideIndex) {
        if (slideIndex < 0 || slideIndex >= presentation.slides.size()) {
            throw new IndexOutOfBoundsException("slide " + slideIndex);
        }
        if (leader != null) {
            leader.goTo(slideIndex);
            return;
        }
        stopRecording();
        finishMotions();
        show(slideIndex, 0, false);
    }

    /// Makes this show a view of another: it shows whatever slide and build the other shows,
    /// and moving through it (keys, taps, `next()`) moves the other. A presenter view on a
    /// second display follows the audience's show this way, and the other's recorded
    /// narration keeps playing while it is followed.
    ///
    /// #### Parameters
    ///
    /// - `other`: the show to follow, or null to stop following
    public void follow(SlideShow other) {
        leader = other;
        if (other != null) {
            other.addSlideListener(new Follower(this, other));
            mirror(other);
        }
    }

    private void mirror(SlideShow other) {
        if (other.index != index || other.step != step) {
            finishMotions();
            show(other.index, other.step, false);
        }
    }

    // mirrors the leader into the follower as long as the follower still follows it
    private static final class Follower implements ActionListener<ActionEvent> {
        private final SlideShow follower;
        private final SlideShow other;

        Follower(SlideShow follower, SlideShow other) {
            this.follower = follower;
            this.other = other;
        }

        @Override
        public void actionPerformed(ActionEvent ev) {
            if (follower.leader == other) { //NOPMD CompareObjectsWithEquals - the show followed is an identity
                follower.mirror(other);
            }
        }
    }

    /// Sets what Escape runs: the host's way out of the show, back to the editor. A show
    /// always has a way out by the keyboard once this is set.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener, or null
    public void setExitListener(ActionListener<ActionEvent> l) {
        exitListener = l;
    }

    /// Moves to the first visible slide.
    public void first() {
        int n = nextVisible(-1, 1);
        if (n >= 0) {
            goTo(n);
        }
    }

    /// Moves to the last visible slide.
    public void last() {
        int n = nextVisible(presentation.slides.size(), -1);
        if (n >= 0) {
            goTo(n);
        }
    }

    /// Whether the presentation carries a narration recorded over it, as Keynote's "Record
    /// Slideshow" makes.
    ///
    /// #### Returns
    ///
    /// true when `playRecording()` has something to play
    public boolean hasRecording() {
        return presentation.getRecording() != null;
    }

    /// Plays the recorded narration from its start: the slides and builds advance at the
    /// moments they were recorded, and the narration plays on across them. Moving through
    /// the show by hand (`next()`, `previous()`, `goTo(int)`, a tap or a key) stops it.
    /// Nothing happens when there is no recording.
    public void playRecording() {
        Recording r = presentation.getRecording();
        stopRecording();
        if (r == null) {
            return;
        }
        recording = r;
        recordingStartedAt = AnimationTime.now();
        recordingStep = -1;
        narrationSegment = -1;
        tickRecording(0);
    }

    /// Plays the recorded narration from the slide on screen, as Keynote does when a show
    /// with a recording is played from a later slide: the recording is joined at the moment
    /// it first arrived on this slide, and the narration plays from that point on. A slide
    /// the recording never reached plays nothing.
    ///
    /// #### Returns
    ///
    /// true when the narration is playing
    public boolean playRecordingFromCurrentSlide() {
        Recording r = presentation.getRecording();
        stopRecording();
        if (r == null) {
            return false;
        }
        int found = -1;
        for (int i = 0; i < r.steps() && found < 0; i++) {
            if (presentation.indexOf(r.stepSlide(i)) == index) {
                found = i;
            }
        }
        if (found < 0) {
            return false;
        }
        long at = r.stepAt(found);
        recording = r;
        recordingStartedAt = AnimationTime.now() - at;
        recordingStep = found - 1;
        narrationSegment = -1;
        tickRecording(at);
        return recording != null;
    }

    /// Stops a recorded narration that is playing, leaving the show where it is.
    public void stopRecording() {
        recording = null;
        if (narration != null) {
            Media m = narration;
            narration = null;
            m.cleanup();
            deleteTemp(narrationFile);
            narrationFile = null;
        }
    }

    /// Whether a recorded narration is playing.
    ///
    /// #### Returns
    ///
    /// true from `playRecording()` until the recording ends or is stopped
    public boolean isPlayingRecording() {
        return recording != null;
    }

    /// Where the narration's sound is, in milliseconds into the segment playing.
    ///
    /// #### Returns
    ///
    /// the position the platform's player reports, or -1 when no narration sound is playing
    public int getNarrationPosition() {
        Media m = narration;
        return recording != null && m != null && m.isPlaying() ? m.getTime() : -1;
    }

    // the narration segment playing, or -1
    int narrationSegment() {
        return recording == null ? -1 : narrationSegment;
    }

    // where the recording is, in milliseconds: the narration's own position while it plays,
    // so a long narration and the slides cannot drift apart, else the wall clock
    long recordingTime() {
        long now = AnimationTime.now();
        Media m = narration;
        if (m != null && m.isPlaying() && narrationSegment >= 0) {
            long t = recording.audioAt(narrationSegment) + m.getTime();
            recordingStartedAt = now - t;
            return t;
        }
        return now - recordingStartedAt;
    }

    // Takes every recorded step that has begun by `elapsed` and starts the narration segment
    // due by then; ends the playback once the recording has run its length.
    void tickRecording(long elapsed) {
        Recording r = recording;
        if (r == null) {
            return;
        }
        int due = r.stepAtTime(elapsed);
        while (recordingStep < due) {
            recordingStep++;
            int i = presentation.indexOf(r.stepSlide(recordingStep));
            if (i < 0) {
                continue;
            }
            int build = Math.min(r.stepBuild(recordingStep),
                    SlideAnimation.clickSteps(presentation.slides.get(i)));
            if (i != index) {
                finishMotions();
                // a step into a slide plays its transition, as the recording showed it
                show(i, build, build == 0);
            } else if (build != step) {
                finishMotions();
                step = build;
                startStep();
                fire();
                repaint();
            }
        }
        int seg = r.audioAtTime(elapsed);
        if (seg != narrationSegment) {
            narrationSegment = seg;
            startNarration(r, seg, elapsed - r.audioAt(seg));
        }
        if (elapsed >= r.duration && recordingStep >= r.steps() - 1
                && (narration == null || !narration.isPlaying())) {
            stopRecording();
        }
    }

    // plays a segment of narration from `offset` milliseconds into it; a platform that cannot
    // play it leaves the slides advancing on the clock alone
    private void startNarration(Recording r, int seg, long offset) {
        if (narration != null) {
            narration.cleanup();
            narration = null;
            deleteTemp(narrationFile);
            narrationFile = null;
        }
        Media m;
        String[] temp = new String[1];
        try {
            m = openMedia(r.audio(seg), null, temp);
        } catch (IOException err) {
            return;
        }
        if (m == null) {
            return;
        }
        if (offset > 0) {
            m.setTime((int) Math.min(offset, Integer.MAX_VALUE));
        }
        narration = m;
        narrationFile = temp[0];
        m.play();
    }

    private void finishMotions() {
        transition = null;
        from = null;
        stepMotion = null;
    }

    private void show(int i, int atStep, boolean animate) {
        Slide old = current();
        if (i != index) {
            stopClips();
            trims.clear();
        }
        index = i;
        step = atStep;
        Slide s = current();
        if (animate && old != null && s != null && !Transition.NONE.equals(s.transition.type)
                && s.transition.duration > 0) {
            from = old;
            fromStates = SlideAnimation.states(old, SlideAnimation.clickSteps(old),
                    Long.MAX_VALUE / 4);
            transition = motion(s.transition.duration);
            magicMove = Transition.MAGIC_MOVE.equals(s.transition.type)
                    ? MagicMove.plan(old, s) : null;
        } else {
            magicMove = null;
            from = null;
            transition = null;
        }
        slideShownAt = AnimationTime.now();
        // the automatic step plays once the slide is in
        stepMotion = null;
        if (s != null && step == 0 && SlideAnimation.stepDuration(s, 0) > 0) {
            startStep();
        }
        syncCharts();
        if (old != s) { //NOPMD CompareObjectsWithEquals - a new slide, not an equal one
            startClips(s);
        }
        fire();
        repaint();
    }

    private static Motion motion(int duration) {
        Motion m = Motion.createLinearMotion(0, 1000, Math.max(1, duration));
        m.start();
        return m;
    }

    private void startStep() {
        Slide s = current();
        int d = s == null ? 0 : SlideAnimation.stepDuration(s, step);
        stepMotion = d > 0 ? motion(d) : null;
        syncCharts();
    }

    private void fire() {
        if (listeners.hasListeners()) {
            listeners.fireActionEvent(new ActionEvent(this, ActionEvent.Type.Other));
        }
    }

    // ------------------------------------------------------------- live charts

    /// Puts a live chart over every chart element of the current slide that no build or
    /// transition is animating, and takes the others away.
    private void syncCharts() {
        removeAll();
        for (PlayingClip c : clipsPlaying) {
            if (c.video != null) {
                add(c.video);
            }
        }
        Slide s = current();
        if (s != null && liveCharts && transition == null) {
            java.util.List<String> built = SlideAnimation.builtIds(s);
            for (SlideElement e : s.elements) {
                // a 3D chart has no live component: the slide's own image of it stays
                if (e instanceof ChartElement && !built.contains(e.id) && e.rotation == 0
                        && !((ChartElement) e).is3D()) {
                    Chart c = ((ChartElement) e).toChart();
                    c.putClientProperty("cn1$slideElement", e);
                    add(c);
                } else if (e instanceof EmbeddedPartElement && !built.contains(e.id)
                        && e.rotation == 0) {
                    Component c = ((EmbeddedPartElement) e).createComponent();
                    if (c != null) {
                        c.putClientProperty("cn1$slideElement", e);
                        add(c);
                    }
                }
            }
        }
        setShouldLayout(true);
        revalidateLater();
    }

    private Map<String, SlideRenderer.ElementState> statesNow(Slide s) {
        long elapsed = stepMotion == null ? Long.MAX_VALUE / 4 : stepElapsed(s);
        Map<String, SlideRenderer.ElementState> m = SlideAnimation.states(s, step, elapsed);
        // a live chart draws itself
        for (int i = 0; i < getComponentCount(); i++) {
            Object e = getComponentAt(i).getClientProperty("cn1$slideElement");
            if (e instanceof SlideElement) {
                SlideRenderer.ElementState st = new SlideRenderer.ElementState();
                st.hidden = true;
                m.put(((SlideElement) e).id, st);
            }
        }
        return m;
    }

    private long stepElapsed(Slide s) {
        return Math.round(stepMotion.getValue() / 1000.0
                * SlideAnimation.stepDuration(s, step));
    }

    // ------------------------------------------------------------- geometry

    /// The slide area in this component's coordinates: x, y, width, height and the scale.
    float[] slideArea() {
        int w = getWidth();
        int h = getHeight();
        int availW = presenter ? Math.round(w * 0.64f) : w;
        float scale = Math.min(availW / presentation.width, h / presentation.height);
        float sw = presentation.width * scale;
        float sh = presentation.height * scale;
        float sx = presenter ? Math.max(0, (availW - sw) / 2) : (w - sw) / 2;
        float sy = (h - sh) / 2;
        return new float[] {sx, sy, sw, sh, scale};
    }

    /// Sizes a live chart's text and padding in the proportion the painted chart has.
    ///
    /// `SlideRenderer.chartImage` draws a chart at the size it has on a slide shown at its
    /// real size and scales the picture into place, because a chart sizes its text for the
    /// device. A live chart placed at screen pixels did not: on a phone, where a slide is
    /// shown at well under its real size, the title and legend kept their full size and
    /// left the plot a sliver, and every chart visibly jumped when the painted picture
    /// handed over to the live one at the end of a transition. Scaling the font and padding
    /// by the same ratio makes the two agree. A font that is not a TrueType font cannot be
    /// derived to an arbitrary size and is left alone.
    static void fitText(Component c, float scale) {
        float ratio = scale / SlideRenderer.chartPixelsPerPoint();
        // Each state keeps its own font and padding (a selected style may be bold), so each
        // is scaled from its own base.
        fitStyle(c, c.getUnselectedStyle(), "u", ratio);
        fitStyle(c, c.getSelectedStyle(), "s", ratio);
        fitStyle(c, c.getPressedStyle(), "p", ratio);
        fitStyle(c, c.getDisabledStyle(), "d", ratio);
        c.putClientProperty("cn1$textRatio", Float.valueOf(ratio));
    }

    /// Scales one style from its base. The base is the style as the application left it:
    /// when the style no longer holds what the last fit wrote, the application changed it,
    /// and that becomes the new base instead of being overwritten by a stale one.
    private static void fitStyle(Component c, Style s, String key, float ratio) {
        Object saved = c.getClientProperty("cn1$textBase" + key);
        Object[] base = saved instanceof Object[] ? (Object[]) saved : null;
        int[] now = {s.getPaddingTop(), s.getPaddingBottom(), s.getPaddingLeftNoRTL(),
            s.getPaddingRightNoRTL()};
        // Identity on purpose: the font this method wrote last time, not an equal one.
        if (base == null || base[2] != s.getFont() || !samePadding((int[]) base[3], now)) { // NOPMD CompareObjectsWithEquals
            base = new Object[] {s.getFont(), now, null, null};
        } else if (base[4] instanceof Float
                && Math.abs(((Float) base[4]).floatValue() - ratio) < 0.005f) {
            return;
        }
        Font font = (Font) base[0];
        if (font != null && font.isTTFNativeFont()) {
            s.setFont(font.derive(Math.max(1f, font.getPixelSize() * ratio), font.getStyle()));
        }
        int[] pad = (int[]) base[1];
        s.setPaddingUnit(Style.UNIT_TYPE_PIXELS, Style.UNIT_TYPE_PIXELS,
                Style.UNIT_TYPE_PIXELS, Style.UNIT_TYPE_PIXELS);
        s.setPadding(Math.round(pad[0] * ratio), Math.round(pad[1] * ratio),
                Math.round(pad[2] * ratio), Math.round(pad[3] * ratio));
        int[] written = {s.getPaddingTop(), s.getPaddingBottom(), s.getPaddingLeftNoRTL(),
            s.getPaddingRightNoRTL()};
        c.putClientProperty("cn1$textBase" + key,
                new Object[] {base[0], base[1], s.getFont(), written, Float.valueOf(ratio)});
    }

    private static boolean samePadding(int[] a, int[] b) {
        for (int i = 0; i < 4; i++) {
            if (a[i] != b[i]) {
                return false;
            }
        }
        return true;
    }

    /// Places each live chart over its element.
    static final class ChartPlacement extends Layout {
        @Override
        public void layoutContainer(Container parent) {
            if (!(parent instanceof SlideShow)) {
                return;
            }
            float[] a = ((SlideShow) parent).slideArea();
            for (int i = 0; i < parent.getComponentCount(); i++) {
                Component c = parent.getComponentAt(i);
                Object o = c.getClientProperty("cn1$slideElement");
                if (o instanceof SlideElement) {
                    SlideElement e = (SlideElement) o;
                    c.setX(Math.round(a[0] + e.x * a[4]));
                    c.setY(Math.round(a[1] + e.y * a[4]));
                    c.setWidth(Math.max(1, Math.round(e.width * a[4])));
                    c.setHeight(Math.max(1, Math.round(e.height * a[4])));
                    fitText(c, a[4]);
                }
            }
        }

        @Override
        public Dimension getPreferredSize(Container parent) {
            return new Dimension(Display.getInstance().convertToPixels(80),
                    Display.getInstance().convertToPixels(45));
        }
    }

    // ------------------------------------------------------------- painting

    @Override
    public void paintBackground(Graphics g) {
        g.setColor(presenter ? PANEL : BACKDROP);
        g.fillRect(getX(), getY(), getWidth(), getHeight());
    }

    @Override
    public void paint(Graphics g) {
        Slide s = current();
        if (s == null) {
            return;
        }
        float[] a = slideArea();
        int x = getX() + Math.round(a[0]);
        int y = getY() + Math.round(a[1]);
        if (transition != null && from != null) {
            float t = transition.getValue() / 1000f;
            SlideAnimation.paintTransition(g, renderer, presentation, from, fromStates, s,
                    statesNow(s), x, y, a[4], t, magicMove);
        } else {
            renderer.paint(g, presentation, s, x, y, a[4], statesNow(s));
        }
        if (presenter) {
            paintPresenter(g);
        }
        // the live charts
        super.paint(g);
    }

    private void paintPresenter(Graphics g) {
        int left = getX() + Math.round(getWidth() * 0.64f) + 8;
        int w = getX() + getWidth() - left - 8;
        if (w < 20) {
            return;
        }
        int top = getY() + 8;
        Font f = Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL);
        g.setFont(f);
        g.setColor(PANEL_TEXT);
        long secs = (AnimationTime.now() - startedAt) / 1000;
        String clock = (secs / 60) + ":" + (secs % 60 < 10 ? "0" : "") + (secs % 60) + "   "
                + (index + 1) + " / " + presentation.slides.size();
        g.drawString(clock, left, top);
        top += f.getHeight() + 6;
        int n = nextVisible(index, 1);
        if (n >= 0) {
            float scale = w / presentation.width;
            renderer.paint(g, presentation, presentation.slides.get(n), left, top, scale);
            top += Math.round(presentation.height * scale) + 10;
        }
        Slide s = current();
        if (s != null && !s.notes.isEmpty()) {
            float pts = w / 1.5f;
            TextFrame notes = new TextFrame(s.notes);
            DocumentLayout l = new DocumentLayout(notes.toDocument(pts, 10000),
                    renderer.getMeasurer());
            if (l.getPageCount() > 0) {
                g.setColor(0xffffff);
                g.fillRect(left, top, w, getY() + getHeight() - top - 8);
                g.pushClip();
                g.clipRect(left, top, w, getY() + getHeight() - top - 8);
                new LayoutPainter(renderer.getMeasurer()).paint(g, l.getPage(0).getItems(), left,
                        top, 1.5f);
                g.popClip();
            }
        }
    }

    // ------------------------------------------------------------- animation and input

    @Override
    protected void initComponent() {
        super.initComponent();
        // a show full screen is in a desktop Window, which is not a Form: registered with the
        // form alone, a show in a window never advanced on its own nor played a recording
        TopLevelContainer f = getTopLevelContainer();
        if (f != null && !registered) {
            f.registerAnimated(this);
            registered = true;
        }
        if (clipsPlaying.isEmpty()) {
            startClips(current());
        }
        if (startedAt == 0) {
            // only the first time: re-adding the show (a rotation, a form switch) keeps the
            // presenter's clock running
            startedAt = AnimationTime.now();
        }
    }

    @Override
    protected void deinitialize() {
        TopLevelContainer f = getTopLevelContainer();
        if (f != null && registered) {
            f.deregisterAnimated(this);
        }
        registered = false;
        stopRecording();
        stopClips();
        super.deinitialize();
    }

    @Override
    public boolean animate() {
        boolean changed = false;
        if (transition != null) {
            changed = true;
            if (transition.isFinished()) {
                transition = null;
                from = null;
                magicMove = null;
                syncCharts();
            }
        }
        if (stepMotion != null) {
            changed = true;
            if (stepMotion.isFinished()) {
                stepMotion = null;
            }
        }
        for (int i = 0; i < trims.size(); i++) {
            trims.get(i).run();
        }
        Slide s = current();
        if (recording != null) {
            // the recording decides when to advance, not the slides' own timings
            tickRecording(recordingTime());
            changed = true;
        } else if (s != null && transition == null && stepMotion == null && s.transition != null) {
            // advance after a time, once every build is done
            int after = s.transition.advanceAfter;
            if (after >= 0 && step >= SlideAnimation.clickSteps(s)
                    && AnimationTime.now() - slideShownAt >= after) {
                if (!next()) {
                    slideShownAt = Long.MAX_VALUE / 4;
                }
                changed = true;
            }
        }
        if (presenter) {
            changed = true;
        }
        return super.animate() || changed;
    }

    @Override
    public void keyReleased(int keyCode) {
        int action = keyAction(keyCode, Display.getInstance().getGameAction(keyCode));
        if (action == KEY_NEXT) {
            next();
        } else if (action == KEY_PREVIOUS) {
            previous();
        } else if (action == KEY_FIRST) {
            first();
        } else if (action == KEY_LAST) {
            last();
        } else if (action == KEY_EXIT && exitListener != null) {
            exitListener.actionPerformed(new ActionEvent(this, keyCode));
        } else {
            super.keyReleased(keyCode);
        }
    }

    static final int KEY_NONE = 0;
    static final int KEY_NEXT = 1;
    static final int KEY_PREVIOUS = 2;
    static final int KEY_FIRST = 3;
    static final int KEY_LAST = 4;
    static final int KEY_EXIT = 5;

    /// What a key does in a show, as Keynote's keys do: Right, Down, Space, Page Down and
    /// Return go forward; Left, Up, Page Up, Backspace and Delete go back; Home and End jump
    /// to the first and last slide; Escape leaves. Ports send the paging keys differently --
    /// the desktop simulator its AWT key code (33 to 36, which are also the codes of the
    /// characters they stand in for), the Mac port the AppKit function-key character -- so
    /// both are read. Before this only the arrows moved a show.
    static int keyAction(int keyCode, int game) {
        if (keyCode == 27) {
            return KEY_EXIT;
        }
        if (game == Display.GAME_RIGHT || game == Display.GAME_DOWN || game == Display.GAME_FIRE
                || keyCode == ' ' || keyCode == 10 || keyCode == 13 || keyCode == 34 || keyCode == 0xF72D) {
            return KEY_NEXT;
        }
        if (game == Display.GAME_LEFT || game == Display.GAME_UP || keyCode == 8 || keyCode == 127
                || keyCode == 33 || keyCode == 0xF72C || keyCode == 0xF728) {
            return KEY_PREVIOUS;
        }
        if (keyCode == 36 || keyCode == 0xF729) {
            return KEY_FIRST;
        }
        if (keyCode == 35 || keyCode == 0xF72B) {
            return KEY_LAST;
        }
        return KEY_NONE;
    }

    @Override
    public void pointerPressed(int x, int y) {
        pressX = x;
        pressY = y;
        super.pointerPressed(x, y);
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        if (pressX < 0) {
            return;
        }
        int dx = x - pressX;
        int dy = y - pressY;
        int threshold = Display.getInstance().convertToPixels(6);
        pressX = -1;
        if (Math.abs(dx) > threshold && Math.abs(dx) > Math.abs(dy)) {
            if (dx < 0) {
                next();
            } else {
                previous();
            }
        } else if (Math.abs(dx) <= threshold && Math.abs(dy) <= threshold) {
            float[] a = slideArea();
            String link = linkAt(current(), (x - getAbsoluteX() - a[0]) / a[4], (y - getAbsoluteY() - a[1]) / a[4]);
            if (link != null) {
                // a document's link is followed only for web, mail and phone schemes
                if (com.codename1.impl.office.OfficeLinks.isSafeExternal(link)) {
                    Display.getInstance().execute(link);
                }
                return;
            }
            PictureElement clip = clipAt(current(), (x - getAbsoluteX() - a[0]) / a[4],
                    (y - getAbsoluteY() - a[1]) / a[4]);
            if (clip != null) {
                play(clip);
                return;
            }
            if (x - getAbsoluteX() < getWidth() / 3) {
                previous();
            } else {
                next();
            }
        }
    }

    // the topmost clip poster under a point of a slide, in slide points, or null
    private static PictureElement clipAt(Slide slide, float sx, float sy) {
        if (slide == null) {
            return null;
        }
        for (int i = slide.elements.size() - 1; i >= 0; i--) {
            SlideElement e = slide.elements.get(i);
            if (e instanceof PictureElement && ((PictureElement) e).isMedia() && sx >= e.x && sy >= e.y
                    && sx <= e.x + e.width && sy <= e.y + e.height) {
                return (PictureElement) e;
            }
        }
        return null;
    }

    // stops a clip and closes the sheet it plays in
    // Opens a clip for playing. One held in memory is handed over as it is; one left in its
    // package (a large Keynote movie) is copied a buffer at a time into a temporary file the
    // player reads, so it is never whole in memory. The file's path goes into temp[0], for
    // deleteTemp once the media is cleaned up.
    private static Media openMedia(Picture p, Runnable onEnd, String[] temp) throws IOException {
        if (!p.isStreamed()) {
            return MediaManager.createMedia(new ByteArrayInputStream(p.data()), p.mimeType, onEnd);
        }
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = fs.hasCachesDir() ? fs.getCachesDir() : fs.getAppHomePath();
        char sep = fs.getFileSystemSeparator();
        if (dir.length() > 0 && dir.charAt(dir.length() - 1) != sep) {
            dir += sep;
        }
        tempCounter++;
        String file = dir + "cn1-clip-" + System.currentTimeMillis() + "-" + tempCounter + "."
                + extensionOf(p.mimeType);
        Media m = null;
        try {
            InputStream in = p.openStream();
            try {
                OutputStream out = fs.openOutputStream(file);
                try {
                    byte[] b = new byte[65536];
                    for (int n = in.read(b); n > 0; n = in.read(b)) {
                        out.write(b, 0, n);
                    }
                } finally {
                    out.close();
                }
            } finally {
                in.close();
            }
            m = MediaManager.createMedia(file, p.mimeType.startsWith("video/"), onEnd);
        } finally {
            if (m == null) {
                deleteTemp(file);
            }
        }
        temp[0] = file;
        return m;
    }

    // the extension a player expects for a clip's MIME type
    private static String extensionOf(String mime) {
        int slash = mime == null ? -1 : mime.indexOf('/');
        String sub = slash < 0 ? "" : mime.substring(slash + 1);
        boolean audio = mime != null && mime.startsWith("audio/");
        if ("quicktime".equals(sub)) {
            return "mov";
        }
        if ("mp4".equals(sub) || "x-m4a".equals(sub) || "x-m4v".equals(sub)) {
            return audio ? "m4a" : "mp4";
        }
        if ("mpeg".equals(sub)) {
            return audio ? "mp3" : "mpg";
        }
        if ("wav".equals(sub) || "x-wav".equals(sub)) {
            return "wav";
        }
        if ("aiff".equals(sub) || "x-aiff".equals(sub)) {
            return "aif";
        }
        if ("x-caf".equals(sub)) {
            return "caf";
        }
        return sub.length() > 0 && sub.length() < 6 && sub.indexOf('-') < 0 ? sub : "bin";
    }

    private static void deleteTemp(String file) {
        if (file != null) {
            FileSystemStorage fs = FileSystemStorage.getInstance();
            if (fs.exists(file)) {
                fs.delete(file);
            }
        }
    }

    // Keeps a clip inside its trim: starts it at the trim's start, and at the trim's end, or
    // when the clip itself ends, starts it over when it loops or stops it when it does not
    static final class ClipTrim implements Runnable {
        private final int start;
        private final int end;
        private final boolean loop;
        private Media media;
        private boolean ended;

        ClipTrim(PictureElement clip) {
            start = Math.round(clip.getMediaStart() * 1000);
            end = Math.round(clip.getMediaEnd() * 1000);
            loop = clip.isMediaLoop();
        }

        boolean isTrimmed() {
            return start > 0 || end > 0 || loop;
        }

        void attach(Media m) {
            media = m;
            if (start > 0) {
                m.setTime(start);
            }
        }

        // the player's end of clip, from whatever thread it reports on
        Runnable onEnd() {
            return new Runnable() {
                @Override
                public void run() {
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            ended = true;
                            ClipTrim.this.run();
                        }
                    });
                }
            };
        }

        // a tick of the sheet's timer, on the EDT
        @Override
        public void run() {
            if (media == null) {
                return;
            }
            boolean past = ended || end > 0 && media.getTime() >= end;
            if (!past) {
                return;
            }
            ended = false;
            if (loop) {
                media.setTime(start);
                media.play();
            } else if (media.isPlaying()) {
                media.pause();
            }
        }
    }

    // A clip playing in place over its poster, with what it needs to be stopped.
    private static final class PlayingClip {
        final PictureElement clip;
        final Media media;
        final String temp;
        final UITimer timer;
        final Component video;

        PlayingClip(PictureElement clip, Media media, String temp, UITimer timer, Component video) {
            this.clip = clip;
            this.media = media;
            this.temp = temp;
            this.timer = timer;
            this.video = video;
        }

        void stop() {
            if (timer != null) {
                timer.cancel();
            }
            media.cleanup();
            deleteTemp(temp);
        }
    }

    /// True while a clip of the current slide plays in place.
    ///
    /// #### Returns
    ///
    /// true when a movie or sound of this slide is playing
    public boolean isPlayingClip() {
        for (PlayingClip c : clipsPlaying) {
            if (c.media.isPlaying()) {
                return true;
            }
        }
        return false;
    }

    // stops every clip the show plays
    private void stopClips() {
        if (clipsPlaying.isEmpty()) {
            return;
        }
        for (PlayingClip c : clipsPlaying) {
            c.stop();
            if (c.video != null && c.video.getParent() == this) { //NOPMD CompareObjectsWithEquals - this show
                removeComponent(c.video);
            }
        }
        clipsPlaying.clear();
    }

    // the clips of a slide that has just come in start, as Keynote starts a slide's movies
    private void startClips(Slide s) {
        if (s == null || leader != null || getTopLevelContainer() == null) {
            // not on screen yet (initComponent starts them), or a view following another shows the posters; the audience's show plays the sound
            return;
        }
        for (SlideElement e : s.elements) {
            if (e instanceof PictureElement && ((PictureElement) e).isMedia()) {
                play((PictureElement) e);
            }
        }
    }

    // Plays a clip in place, over its poster on the slide, inside its trim; a second click on
    // a playing clip pauses it, a third resumes it. The poster is hidden while a movie shows,
    // as statesNow hides every element a component stands over. A clip once played in a sheet
    // over the show, which hid the slide and needed a Close.
    private void play(PictureElement clip) {
        for (PlayingClip c : clipsPlaying) {
            if (c.clip == clip) { //NOPMD CompareObjectsWithEquals - the element on the slide
                if (c.media.isPlaying()) {
                    c.media.pause();
                } else {
                    c.media.play();
                }
                return;
            }
        }
        final Media m;
        ClipTrim trim = new ClipTrim(clip);
        String[] temp = new String[1];
        try {
            m = openMedia(clip.media, trim.isTrimmed() ? trim.onEnd() : null, temp);
        } catch (IOException err) {
            com.codename1.io.Log.p("A clip cannot be played here: " + err.getMessage());
            return;
        } catch (RuntimeException err) {
            // a platform without a player for the format: the poster stays
            com.codename1.io.Log.e(err);
            return;
        }
        if (m == null) {
            return;
        }
        Component video = m.isVideo() ? m.getVideoComponent() : null;
        if (video != null) {
            video.putClientProperty("cn1$slideElement", clip);
            // the show keeps the keyboard: a movie's player took the focus when it was added,
            // and from then on Right, Left and Space went to the player and the show stood
            // still on the movie's slide (found by the Office native journey)
            video.setFocusable(false);
            boolean hadFocus = hasFocus();
            add(video);
            if (hadFocus) {
                requestFocus();
            }
            setShouldLayout(true);
            revalidateLater();
        }
        UITimer timer = null;
        if (trim.isTrimmed()) {
            trim.attach(m);
            timer = new UITimer(trim);
            TopLevelContainer top = getTopLevelContainer();
            if (top instanceof Form) {
                timer.schedule(200, true, (Form) top);
            } else {
                timer = null;
                registerTrim(trim);
            }
        }
        clipsPlaying.add(new PlayingClip(clip, m, temp[0], timer, video));
        m.play();
    }

    // a trim in a show outside a Form (a desktop Window) is ticked by the show's own animation
    private final java.util.List<ClipTrim> trims = new java.util.ArrayList<ClipTrim>();

    private void registerTrim(ClipTrim t) {
        trims.add(t);
    }

    /// The hyperlink a tap at a point of a slide follows: the first link in the text of the
    /// topmost shape under the point, or null when that shape's text carries none. Rotation is
    /// ignored; the point is in slide points.
    ///
    /// #### Parameters
    ///
    /// - `slide`: the slide, or null
    ///
    /// - `x`: the point's x in slide points
    ///
    /// - `y`: the point's y in slide points
    ///
    /// #### Returns
    ///
    /// the link's address, or null
    public static String linkAt(Slide slide, float x, float y) {
        if (slide == null) {
            return null;
        }
        for (int i = slide.elements.size() - 1; i >= 0; i--) {
            SlideElement e = slide.elements.get(i);
            if (x >= e.x && y >= e.y && x <= e.x + e.width && y <= e.y + e.height) {
                return e instanceof ShapeElement ? firstLink((ShapeElement) e) : null;
            }
        }
        return null;
    }

    private static String firstLink(ShapeElement e) {
        if (e.text == null) {
            return null;
        }
        for (com.codename1.wordprocessing.Block b : e.text.blocks) {
            if (b instanceof com.codename1.wordprocessing.Paragraph) {
                com.codename1.wordprocessing.RichText t = ((com.codename1.wordprocessing.Paragraph) b).text;
                for (int r = 0; r < t.runCount(); r++) {
                    String l = t.runStyle(r).link;
                    if (l != null && l.length() > 0) {
                        return l;
                    }
                }
            }
        }
        return null;
    }
}
