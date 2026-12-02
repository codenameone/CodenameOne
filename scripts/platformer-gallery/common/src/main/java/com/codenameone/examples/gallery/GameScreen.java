/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.gallery;

import com.codename1.gaming.Gamepad;
import com.codename1.gaming.Gamepads;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;

/// A game on screen: the view, the HUD over it, the game's own overlay, a
/// pause button, and the card at the end of a run.
public final class GameScreen extends Form implements GameView.Host {
    private final Game game;
    private final GameView view;
    private final Container layers;
    private final Label hud;
    private Container overlay;
    private final Label pad;
    private String padText = "";
    private static int inputs = -1;
    private InputDisplay display;

    /// Draws the keyboard or controller in the corner with what the run is
    /// pressing lit up, so a recording shows what the hands are doing.
    ///
    /// - `mode`: `InputDisplay.KEYBOARD`, `InputDisplay.GAMEPAD`, or -1 for none
    public static void setInputDisplay(int mode) {
        inputs = mode;
    }

    /// Starts a run of `game`; with `demo` it plays its recorded run.
    public GameScreen(Game game, long seed, boolean demo) {
        super(new BorderLayout());
        this.game = game;
        setName("game-" + game.id());
        setUIID("PlayForm");
        setScrollable(false);
        getToolbar().setVisible(false);
        getToolbar().setUIID("Container");
        view = new GameView(game, seed);
        view.setName("level");
        view.setHost(this);
        if (demo) {
            view.setDemo(game.demo());
        }
        hud = new Label(view.getHud(), "HudText");
        hud.setName("hud");
        Label title = new Label(game.title(), "HudTitle");
        Button pause = new Button("", "HudButton");
        pause.setName("pause");
        FontImage.setMaterialIcon(pause, FontImage.MATERIAL_PAUSE, iconMm(4.5f));
        pause.addActionListener(e -> pause());
        layers = new Container(new LayeredLayout());
        layers.add(view);
        Component extra = game.overlay(view);
        if (extra != null) {
            layers.add(extra);
        }
        Container top = BoxLayout.encloseY(title, hud);
        top.setUIID("HudBar");
        layers.add(top);
        ((LayeredLayout) layers.getLayout()).setInsets(top, "1mm auto auto 1mm");
        layers.add(pause);
        ((LayeredLayout) layers.getLayout()).setInsets(pause, "1mm 1mm auto auto");
        pad = new Label("", "PadChip");
        pad.setName("pad");
        pad.setVisible(false);
        layers.add(pad);
        ((LayeredLayout) layers.getLayout()).setInsets(pad, "auto auto 2mm 2mm");
        if (inputs >= 0) {
            // Every key the game reads, even one an ability unlocks later.
            display = new InputDisplay(inputs, game.usesDash(), game.usesFire());
            display.setName("inputs");
            layers.add(display);
            ((LayeredLayout) layers.getLayout()).setInsets(display, "auto auto 3mm 3mm");
            // The on-screen controls would draw over it.
            view.setTouchHidden(true);
        }
        add(BorderLayout.CENTER, layers);
        addShowListener(e -> view.start());
        setBackCommand(new com.codename1.ui.Command("Back") {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                if (overlay == null) {
                    pause();
                } else {
                    quit();
                }
            }
        });
    }

    /// An icon size in millimetres, as `FontImage.setMaterialIcon` takes it,
    /// grown on a low-density desktop screen where a millimetre is a few pixels.
    static float iconMm(float mm) {
        float perMm = CN.convertToPixels(100f) / 100f;
        return CN.isDesktop() && perMm > 0 && perMm < 5.5f ? mm * 5.5f / perMm : mm;
    }

    /// The view, for tests and captures.
    public GameView getView() {
        return view;
    }

    @Override
    public void hudChanged(GameView v) {
        hud.setText(v.getHud());
        // The bar caches its own preferred size from the shorter text.
        hud.getParent().setShouldCalcPreferredSize(true);
        // The bar is sized by the layered layout around it: lay that out
        // again now (this runs on the EDT), or "Chips 10" shows as "Chips 1"
        // until some later layout.
        layers.revalidate();
    }

    /// Names the controller that is playing and the buttons it holds, so a
    /// recording shows what the hands are doing.
    @Override
    public void ticked(GameView v) {
        if (display != null) {
            final int bits = v.getLastInput();
            CN.callSerially(() -> display.setBits(bits));
            return;
        }
        Gamepad p = Gamepads.isAnyConnected() ? Gamepads.getGamepads()[0] : null;
        final String text = p != null ? padLine(p) : "";
        final boolean keys = p == null;
        if (!text.equals(padText)) {
            padText = text;
            CN.callSerially(() -> {
                if (text.length() == 0) {
                    pad.setVisible(false);
                } else {
                    FontImage.setMaterialIcon(pad, keys ? FontImage.MATERIAL_KEYBOARD
                            : FontImage.MATERIAL_SPORTS_ESPORTS, iconMm(4f));
                    pad.setText(text);
                    pad.setVisible(true);
                }
                layers.revalidateLater();
            });
        }
    }

    private static final int[] PAD_BUTTONS = {Gamepad.BUTTON_DPAD_LEFT, Gamepad.BUTTON_DPAD_RIGHT,
        Gamepad.BUTTON_DPAD_UP, Gamepad.BUTTON_DPAD_DOWN, Gamepad.BUTTON_A, Gamepad.BUTTON_B,
        Gamepad.BUTTON_X, Gamepad.BUTTON_Y, Gamepad.BUTTON_RIGHT_SHOULDER, Gamepad.BUTTON_LEFT_SHOULDER};
    private static final String[] PAD_NAMES = {"<", ">", "^", "v", "A", "B", "X", "Y", "RB", "LB"};

    static String padLine(Gamepad p) {
        StringBuilder sb = new StringBuilder(p.getName());
        boolean any = false;
        for (int i = 0; i < PAD_BUTTONS.length; i++) {
            if (p.isButtonDown(PAD_BUTTONS[i])) {
                sb.append(any ? " " : "   ").append(PAD_NAMES[i]);
                any = true;
            }
        }
        return sb.toString();
    }

    @Override
    public void finished(GameView v) {
        boolean won = v.getWorld().isComplete();
        Sfx.play(won ? "complete" : "gameover");
        Container card = new Container(BoxLayout.y(), "Card");
        card.setName("result");
        card.add(new Label(game.finishTitle(v.getWorld()), "CardTitle"));
        card.add(new Label(game.finishLine(v.getWorld()), "CardText"));
        Button again = new Button("Again");
        again.setName("again");
        again.addActionListener(e -> {
            view.stop();
            new GameScreen(game, view.getSeed() + 1, false).show();
        });
        Button home = new Button("Gallery", "Secondary");
        home.setName("gallery");
        home.addActionListener(e -> quit());
        card.add(GridLayout.encloseIn(2, again, home));
        showOverlay(card);
    }

    private void pause() {
        if (overlay != null || view.getWorld().isComplete() || view.getWorld().isGameOver()) {
            return;
        }
        view.pause();
        Container card = new Container(BoxLayout.y(), "Card");
        card.setName("paused");
        card.add(new Label("Paused", "CardTitle"));
        card.add(new Label(game.tagline(), "CardText"));
        Button resume = new Button("Resume");
        resume.setName("resume");
        resume.addActionListener(e -> {
            hideOverlay();
            view.resume();
        });
        Button restart = new Button("Restart", "Secondary");
        restart.addActionListener(e -> {
            view.stop();
            new GameScreen(game, view.getSeed(), false).show();
        });
        Button sound = new Button(Sfx.isMuted() ? "Sound on" : "Sound off", "Secondary");
        sound.addActionListener(e -> {
            Sfx.setMuted(!Sfx.isMuted());
            sound.setText(Sfx.isMuted() ? "Sound on" : "Sound off");
        });
        Button quit = new Button("Gallery", "Secondary");
        quit.setName("quit");
        quit.addActionListener(e -> quit());
        card.add(resume).add(restart).add(sound).add(quit);
        showOverlay(card);
    }

    private void quit() {
        view.stop();
        GalleryForm.show(game);
    }

    private void showOverlay(Container card) {
        hideOverlay();
        overlay = new Container(new BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER), "Scrim");
        overlay.add(BorderLayout.CENTER, card);
        layers.add(overlay);
        layers.revalidate();
    }

    private void hideOverlay() {
        if (overlay != null) {
            overlay.remove();
            overlay = null;
            layers.revalidate();
        }
    }
}
