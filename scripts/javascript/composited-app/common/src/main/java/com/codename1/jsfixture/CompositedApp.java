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
package com.codename1.jsfixture;

import com.codename1.components.SpanLabel;
import com.codename1.gaming.SoundEffect;
import com.codename1.gaming.SoundPool;
import com.codename1.media.AsyncMedia;
import com.codename1.media.Media;
import com.codename1.media.MediaManager;
import com.codename1.media.audio.AudioBufferSourceNode;
import com.codename1.media.audio.AudioContext;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Button;
import com.codename1.ui.ComboBox;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.spinner.Picker;
import java.io.ByteArrayInputStream;

/// The application scripts/test-javascript-composited-rendering.mjs drives: the Initializr's
/// Hello World screen plus one long SpanLabel, which is exactly the app issues #5910 and #5912
/// were reported against. Kept that small on purpose -- every failure the test looks for
/// showed up on this screen and nothing more is needed to see them.
public class CompositedApp extends Lifecycle {
    private static final String LOREM = "Lorem ipsum dolor sit amet, consectetuer adipiscing elit. Aenean commodo ligula eget dolor. Aenean massa. Cum sociis natoque penatibus et magnis dis parturient montes, nascetur ridiculus mus. Donec quam felis, ultricies nec, pellentesque eu, pretium quis, sem. Nulla consequat massa quis enim. Donec pede justo, fringilla vel, aliquet nec, vulputate eget, arcu. ";

    @Override
    public void runApp() {
        String query = Display.getInstance().getProperty("browser.window.location.search", "");
        if (query.indexOf("screen=picker") >= 0) {
            showPicker();
            return;
        }
        if (query.indexOf("screen=combo") >= 0) {
            showCombo();
            return;
        }
        if (query.indexOf("screen=media") >= 0) {
            showMedia(query.indexOf("autoplay") >= 0, query.indexOf("pauseprompt") < 0 && query.indexOf("replayprompt") < 0 ? -1
                    : query.indexOf("pausepromptnow") >= 0 ? 0 : 3000,
                    query.indexOf("toggleprompt") >= 0, query.indexOf("replayprompt") >= 0);
            return;
        }
        Form hi = new Form("Hi World", BoxLayout.y());
        Button helloButton = new Button("Hello World");
        hi.add(helloButton);
        helloButton.addActionListener(e -> hello());
        hi.getToolbar().addMaterialCommandToSideMenu("Hello Command",
                FontImage.MATERIAL_CHECK, 4, e -> hello());
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            text.append(LOREM);
        }
        hi.add(new SpanLabel(text.toString().trim()));
        hi.show();
    }

    /// A string Picker left exactly as an application gets it: nothing forces the lightweight
    /// popup, so on this port it takes the native path and puts a `<select>` on the page. Kept
    /// off the default screen, whose layout the scrolling checks measure.
    ///
    /// The button ahead of it takes focus first, so the click that opens the Picker also moves
    /// focus onto it, as on any form with more than one control. That focus change used to
    /// close the list as soon as it opened.
    ///
    /// The second Picker leads a row with a label, the way a settings row is built. The row
    /// takes the focus for it, so a press on the label focuses the row rather than the Picker.
    private void showPicker() {
        Form form = new Form("Picker", BoxLayout.y());
        form.add(new Button("Elsewhere"));
        Picker picker = stringPicker("One", "Two", "Three");
        Label picked = new Label("Picked nothing");
        picker.addActionListener(e -> {
            picked.setText("Picked " + picker.getSelectedString());
            form.revalidate();
        });
        form.add(picker);
        form.add(picked);
        Picker size = stringPicker("Small", "Medium", "Large");
        Label sized = new Label("Measured nothing");
        size.addActionListener(e -> {
            sized.setText("Measured " + size.getSelectedString());
            form.revalidate();
        });
        Container row = BoxLayout.encloseX(new Label("Size"), size);
        row.setLeadComponent(size);
        form.add(row);
        form.add(sized);
        form.show();
    }

    private static Picker stringPicker(String... strings) {
        Picker picker = new Picker();
        picker.setType(Display.PICKER_TYPE_STRINGS);
        picker.setStrings(strings);
        picker.setSelectedString(strings[0]);
        return picker;
    }

    /// A ComboBox for the keyboard checks: its popup is a list, which the accessibility tree
    /// mirrors as a focused `listbox` element, and that is where the page's key events land.
    private void showCombo() {
        Form form = new Form("Combo", BoxLayout.y());
        ComboBox<String> combo = new ComboBox<String>("Alpha", "Beta", "Gamma", "Delta");
        Label chose = new Label("Chose nothing");
        combo.addActionListener(e -> {
            chose.setText("Chose " + combo.getSelectedItem());
            form.revalidate();
        });
        form.add(combo);
        form.add(chose);
        form.show();
    }

    /// Sound through the plain Media API, which was silent in every browser (issue #6509): the
    /// port called play() and load() on the worker's stand-in for the audio element. Each label
    /// changes only on what the API reports back, so none of them can pass on a swallowed error.
    private void showMedia(boolean autoplay, int pausePrompt, boolean togglePrompt, boolean replay) {
        Form form = new Form("Media", BoxLayout.y());
        Label clip = new Label("Clip idle");
        Label tone = new Label("Tone idle");
        Label broken = new Label("Broken idle");
        Button playClip = new Button("Play clip");
        playClip.addActionListener(e -> playClip(clip));
        Media[] held = new Media[1];
        // Plays again from the error of a play that was called off, while its prompt is leaving.
        boolean[] again = {replay};
        Button hold = new Button("Hold tone");
        hold.addActionListener(e -> {
            try {
                held[0] = MediaManager.createMedia(new ByteArrayInputStream(wav(20000)), "audio/wav");
                ((AsyncMedia) held[0]).playAsync().ready(m -> say(tone, "Tone " + held[0].isPlaying()))
                        .except(err -> {
                            say(tone, "Tone failed " + err);
                            if (again[0]) {
                                again[0] = false;
                                ((AsyncMedia) held[0]).playAsync()
                                        .ready(m -> say(tone, "Replay " + held[0].isPlaying()))
                                        .except(e2 -> say(tone, "Replay failed " + e2));
                            }
                        });
            } catch (Exception err) {
                say(tone, "Tone failed " + err);
            }
        });
        Button release = new Button("Release tone");
        release.addActionListener(e -> ((AsyncMedia) held[0]).pauseAsync()
                .ready(m -> say(tone, "Tone paused " + !held[0].isPlaying()))
                .except(err -> say(tone, "Tone failed " + err)));
        Button resume = new Button("Resume tone");
        resume.addActionListener(e -> ((AsyncMedia) held[0]).playAsync()
                .ready(m -> say(tone, "Tone resumed " + held[0].isPlaying()))
                .except(err -> say(tone, "Tone failed " + err)));
        if (pausePrompt >= 0) {
            // The port announces its prompt with message 426. Pausing calls the question off,
            // while its sheet is still coming in as well as when it has been up for a while.
            Runnable pause = () -> ((AsyncMedia) held[0]).pauseAsync().ready(m -> say(tone, "Prompt paused"));
            boolean[] asked = new boolean[1];
            Display.getInstance().addMessageListener(e -> {
                if (asked[0]) {
                    return;
                }
                asked[0] = true;
                if (pausePrompt == 0) {
                    Display.getInstance().callSerially(pause);
                } else {
                    Display.getInstance().setTimeout(pausePrompt, pause);
                }
            });
        }
        Button toggle = new Button("Toggle tone");
        toggle.addActionListener(e -> {
            // All three are made before the browser has answered the first.
            try {
                held[0] = MediaManager.createMedia(new ByteArrayInputStream(wav(20000)), "audio/wav");
                AsyncMedia media = (AsyncMedia) held[0];
                media.playAsync();
                media.pauseAsync();
                media.playAsync().ready(m -> {
                    say(tone, "Toggle " + media.isPlaying());
                    media.pauseAsync().ready(n -> say(tone, "Toggle paused " + !media.isPlaying()));
                }).except(err -> say(tone, "Toggle failed " + err));
            } catch (Exception err) {
                say(tone, "Toggle failed " + err);
            }
        });
        Button drop = new Button("Drop tone");
        drop.addActionListener(e -> {
            try {
                AsyncMedia media = (AsyncMedia) MediaManager.createMedia(
                        new ByteArrayInputStream(wav(20000)), "audio/wav");
                media.playAsync().ready(m -> {
                    media.pauseAsync().ready(n -> say(tone, "Drop settled"))
                            .except(err -> say(tone, "Drop settled"));
                    media.cleanup();
                }).except(err -> say(tone, "Drop failed " + err));
            } catch (Exception err) {
                say(tone, "Drop failed " + err);
            }
        });
        Button bad = new Button("Bad clip");
        bad.addActionListener(e -> {
            try {
                MediaManager.createMedia(new ByteArrayInputStream(new byte[2000]), "audio/wav");
                say(broken, "Broken accepted");
            } catch (Exception err) {
                say(broken, "Broken refused");
            }
        });
        Button effect = new Button("Play effects");
        effect.addActionListener(e -> playEffects(tone));
        Button graph = new Button("Play graph");
        graph.addActionListener(e -> playGraph(tone));
        form.addAll(playClip, clip, hold, release, resume, toggle, drop, effect, graph, tone, bad, broken);
        form.show();
        if (autoplay) {
            playClip(clip);
        }
        if (pausePrompt >= 0) {
            hold.pressed();
            hold.released();
        }
        if (togglePrompt) {
            toggle.pressed();
            toggle.released();
        }
    }

    /// A pool of two voices: a third sound has none, a sound that ends is reported, and one that is stopped is not.
    private void playEffects(Label status) {
        try {
            SoundPool pool = SoundPool.create(2);
            SoundEffect sound = pool.load(new ByteArrayInputStream(wav(300)), "audio/wav");
            int[] ids = new int[2];
            pool.setVoiceListener(id -> {
                say(status, "Effect ended " + (id == ids[0]));
                pool.release();
            });
            ids[0] = sound.play(0.5f, -1, 1, 1);
            ids[1] = sound.play(0.25f, 1, 2, -1);
            say(status, "Effects " + pool.isNativeAccelerated() + " " + (ids[0] > 0) + " " + (ids[1] > 0) + " " + sound.play());
            pool.stop(ids[1]);
            try {
                pool.load(new ByteArrayInputStream(new byte[2000]), "audio/wav");
                say(status, "Bad effect accepted");
            } catch (java.io.IOException refused) {
                say(status, "Bad effect refused");
            }
        } catch (Exception err) {
            say(status, "Effect failed " + err);
        }
    }

    /// The audio graph renders in the application, and the page plays what it is handed.
    private void playGraph(Label status) {
        AudioContext context = AudioContext.create();
        if (context == null) {
            say(status, "Graph has no output");
            return;
        }
        AudioBufferSourceNode source = context.createBufferSource();
        source.setBuffer(context.decodeAudioData(wav(300)));
        source.connect(context.getDestination());
        source.setOnEnded(() -> {
            say(status, "Graph ended");
            context.close();
        });
        source.start();
    }

    private void playClip(Label status) {
        try {
            Media[] media = new Media[1];
            media[0] = MediaManager.createMedia(new ByteArrayInputStream(wav(400)), "audio/wav",
                    () -> Display.getInstance().callSerially(() -> {
                        media[0].cleanup();
                        say(status, "Clip completed");
                    }));
            media[0].play();
        } catch (Exception err) {
            say(status, "Clip failed " + err);
        }
    }

    /// Printed as well: a changed label may be painted on the canvas, where the test cannot
    /// read it, and the console reaches it in every browser.
    private static void say(Label label, String text) {
        System.out.println("MEDIA: " + text);
        Display.getInstance().callSerially(() -> {
            label.setText(text);
            label.getComponentForm().revalidate();
        });
    }

    /// A 440 Hz mono tone, 16 bit at 8 kHz.
    private static byte[] wav(int millis) {
        int data = millis * 16;
        byte[] out = new byte[44 + data];
        ascii(out, 0, "RIFF");
        little(out, 4, 36 + data, 4);
        ascii(out, 8, "WAVEfmt ");
        little(out, 16, 16, 4);
        little(out, 20, 1, 2);
        little(out, 22, 1, 2);
        little(out, 24, 8000, 4);
        little(out, 28, 16000, 4);
        little(out, 32, 2, 2);
        little(out, 34, 16, 2);
        ascii(out, 36, "data");
        little(out, 40, data, 4);
        for (int i = 0; i < data / 2; i++) {
            little(out, 44 + i * 2, (int) (Math.sin(i * 440 * 2 * Math.PI / 8000) * 8000), 2);
        }
        return out;
    }

    private static void ascii(byte[] out, int at, String text) {
        for (int i = 0; i < text.length(); i++) {
            out[at + i] = (byte) text.charAt(i);
        }
    }

    private static void little(byte[] out, int at, int value, int bytes) {
        for (int i = 0; i < bytes; i++) {
            out[at + i] = (byte) (value >> (8 * i));
        }
    }

    private void hello() {
        Dialog.show("Hello Codename One", "Welcome to Codename One", "OK", null);
    }
}
