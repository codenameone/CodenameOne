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
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Slider;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/// Plays the two films of an action below the pictures of the screen it leads to. Both sides are always at
/// the same millisecond. After the last frame comes the screen itself, at rest.
final class FilmStrip extends Container {
    /// Shows a moment of the animation, or the screen at rest for -1.
    interface Viewer {
        void show(int ms);
    }

    /// How much slower slow motion is: a frame stays long enough to be looked at.
    private static final int SLOW = 6;
    private static final int REST = -1;

    private final int[] times;
    private final Viewer viewer;
    private final Button play;
    private final Button slow = new Button("Slow", "VizSegButton");
    private final Label time = new Label("", "VizMeta");
    private final Slider slider = new Slider();
    private int index;
    private boolean moving;
    private UITimer timer;
    private long since;
    /// Where the film was at `since`.
    private int from;

    FilmStrip(Map<String, Object> film, Viewer viewer) {
        super(BoxLayout.y());
        setUIID("VizHighlightBar");
        setName("Animation");
        this.viewer = viewer;
        TreeSet<Integer> all = new TreeSet<Integer>();
        for (String side : new String[]{"before", "after"}) {
            for (Map<String, Object> f : Data.maps(Data.map(film, side), "frames")) {
                all.add(Integer.valueOf(Data.i(f, "ms", 0)));
            }
        }
        times = new int[all.size()];
        int n = 0;
        for (Integer ms : all) {
            times[n++] = ms.intValue();
        }
        index = times.length;
        play = button(FontImage.MATERIAL_PLAY_ARROW, "Play", "Play the animation");
        play.addActionListener(e -> {
            if (timer == null) {
                start();
            } else {
                stop();
                // While it played nobody asked what this frame consists of.
                viewer.show(getTime());
            }
        });
        slow.setName("Slow motion");
        slow.addActionListener(e -> {
            boolean on = !isSlow();
            slow.setUIID(on ? "VizSegButtonOn" : "VizSegButton");
            Theme.applyScale(slow);
            if (timer != null) {
                start();
            }
            slow.getParent().revalidate();
        });
        Button back = button(FontImage.MATERIAL_SKIP_PREVIOUS, "", "Previous frame");
        back.addActionListener(e -> step(-1));
        Button on = button(FontImage.MATERIAL_SKIP_NEXT, "", "Next frame");
        on.addActionListener(e -> step(1));
        Container buttons = new Container(BoxLayout.x());
        buttons.setUIID("VizSegment");
        buttons.addAll(play, slow, back, on);
        slider.setEditable(true);
        slider.setMinValue(0);
        slider.setMaxValue(times.length);
        slider.setProgress(index);
        slider.setName("Frame");
        slider.setTooltip("Drag to any moment of the animation");
        slider.addDataChangedListener((type, i) -> {
            if (!moving) {
                seek(slider.getProgress());
            }
        });
        time.setName("Animation time");
        add(BorderLayout.centerEastWest(slider, time, buttons));
        problems(film);
        label();
    }

    private static Button button(char icon, String text, String name) {
        Button b = new Button(text, "VizSegButton");
        b.setMaterialIcon(icon, 3.2f);
        b.setName(name);
        b.setTooltip(name);
        if (text.length() == 0) {
            // An icon alone says nothing to a screen reader, or to an agent that taps by label.
            b.setAccessibilityText(name);
        }
        return b;
    }

    private void problems(Map<String, Object> film) {
        Container marks = new Container(new FlowLayout());
        for (Map<String, Object> p : Data.maps(film, "problems")) {
            final int ms = Data.i(p, "ms", 0);
            boolean hint = Boolean.TRUE.equals(p.get("hint")) || "true".equals(String.valueOf(p.get("hint")));
            boolean known = "true".equals(String.valueOf(p.get("known")));
            Button b = new Button(ms + " ms: " + Data.s(p, "component", "") + (hint ? " (a hint)"
                    : known ? " (at the base too)" : ""), "VizAction");
            if (!hint) {
                b.setMaterialIcon(FontImage.MATERIAL_WARNING, 2.8f);
            }
            b.setName("Problem at " + ms);
            b.setTooltip(Data.s(p, "what", ""));
            b.addActionListener(e -> showAt(ms));
            marks.add(b);
        }
        List<String> notes = new ArrayList<String>();
        for (String side : new String[]{"before", "after"}) {
            Map<String, Object> one = Data.map(film, side);
            notes.add((side.equals("before") ? "Before: " : "After: ") + (one == null ? "not filmed"
                    : Data.s(one, "length", "")));
        }
        // In one row: what is above it needs the room.
        marks.add(new Label(notes.get(0) + ". " + notes.get(1) + ".", "VizMeta"));
        ((FlowLayout) marks.getLayout()).setValignByRow(true);
        ((FlowLayout) marks.getLayout()).setValign(Component.CENTER);
        add(marks);
        String note = Data.s(film, "note", "");
        if (note.length() > 0) {
            add(new SpanLabel("Note: " + note + ".", "VizMeta"));
        }
    }

    boolean isSlow() {
        return "VizSegButtonOn".equals(slow.getUIID());
    }

    boolean isPlaying() {
        return timer != null;
    }

    /// The moment on screen, or -1 for the screen at rest.
    int getTime() {
        return index >= times.length ? REST : times[index];
    }

    /// Goes to the frame that is on the screen at `ms`.
    void showAt(int ms) {
        seek(at(ms));
    }

    private int at(int ms) {
        int i = 0;
        while (i + 1 < times.length && times[i + 1] <= ms) {
            i++;
        }
        return i;
    }

    private void step(int by) {
        seek(index + by);
    }

    /// Stops there, also where it already is.
    private void seek(int to) {
        boolean played = isPlaying();
        int was = index;
        stop();
        go(to);
        if (played && index == was) {
            viewer.show(getTime());
        }
    }

    private void go(int to) {
        int next = Math.max(0, Math.min(times.length, to));
        if (next == index) {
            return;
        }
        index = next;
        moving = true;
        slider.setProgress(index);
        moving = false;
        label();
        viewer.show(getTime());
    }

    private void label() {
        time.setText(getTime() == REST ? "At rest" : getTime() + " ms");
        if (time.getParent() != null && time.getParent().getWidth() > 0) {
            time.getParent().revalidate();
        }
    }

    private void start() {
        Form f = getComponentForm();
        if (f == null || times.length == 0) {
            return;
        }
        stop();
        if (index >= times.length) {
            go(0);
        }
        from = times[index];
        since = System.currentTimeMillis();
        timer = UITimer.timer(16, true, f, this::tick);
        face(FontImage.MATERIAL_PAUSE, "Pause");
    }

    private void tick() {
        int ms = from + (int) ((System.currentTimeMillis() - since) / (isSlow() ? SLOW : 1));
        // The last frame stays as long as any other before the film ends.
        if (ms > times[times.length - 1] + 48) {
            stop();
            go(times.length);
        } else {
            go(at(ms));
        }
    }

    private void stop() {
        if (timer != null) {
            timer.cancel();
            timer = null;
            face(FontImage.MATERIAL_PLAY_ARROW, "Play");
        }
    }

    private void face(char icon, String text) {
        play.setText(text);
        play.setMaterialIcon(icon, 3.2f);
        play.getParent().getParent().revalidate();
    }

    @Override
    protected void deinitialize() {
        stop();
        super.deinitialize();
    }
}
