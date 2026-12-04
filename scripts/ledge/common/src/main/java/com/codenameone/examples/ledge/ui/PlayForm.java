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
package com.codenameone.examples.ledge.ui;

import com.codename1.components.SpanLabel;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.Replay;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.play.Hud;
import com.codenameone.examples.ledge.play.LedgeView;
import com.codenameone.examples.ledge.play.Sfx;

/// A run: the [LedgeView] filling the screen, the [Hud] over it, a pause
/// button, and the card that comes up when the level is cleared or the
/// lives run out.
public final class PlayForm extends Form implements LedgeView.Host {
    /// Told how a run ended, to submit it and move on.
    public interface Outcome {
        void finished(LedgeView view, PlayForm form);
    }

    private final LedgeView view;
    private final Hud hud;
    private final Container layers;
    private final boolean daily;
    private final Outcome outcome;
    private Container overlay;
    private Runnable back;

    public PlayForm(int level, long seed, boolean daily, Outcome outcome) {
        this(new LedgeView(level, seed), daily, outcome,
                (daily ? "Daily  " : LevelPack.IDS[level] + "  ") + LevelPack.NAMES[level]);
    }

    /// A play-test of a level from the editor: no scoring, no submission, and
    /// every way out goes `back`.
    public static PlayForm test(LedgeView view, String title, Runnable back) {
        PlayForm f = new PlayForm(view, false, null, title);
        f.back = back;
        return f;
    }

    private PlayForm(LedgeView view, boolean daily, Outcome outcome, String title) {
        super(new BorderLayout());
        setName("play");
        this.daily = daily;
        this.outcome = outcome;
        setUIID("PlayForm");
        setScrollable(false);
        getToolbar().setVisible(false);
        getToolbar().setUIID("Container");
        this.view = view;
        view.setName("level");
        view.setHost(this);
        hud = new Hud(view);
        Button pause = new Button("", "HudButton");
        pause.setName("pause");
        FontImage.setMaterialIcon(pause, FontImage.MATERIAL_PAUSE, Ui.iconMm(4.5f));
        pause.addActionListener(e -> pause());
        layers = new Container(new LayeredLayout());
        layers.add(view).add(BorderLayout.north(hud));
        layers.add(pause);
        ((LayeredLayout) layers.getLayout()).setInsets(pause, "1mm 1mm auto auto");
        hud.setRightInset(CN.convertToPixels(12));
        add(BorderLayout.CENTER, layers);
        hud.banner(title);
        addShowListener(e -> view.start());
    }

    public LedgeView getView() {
        return view;
    }

    @Override
    public void hudChanged(LedgeView v) {
        hud.repaint();
    }

    @Override
    public void finished(LedgeView v) {
        if (outcome != null) {
            outcome.finished(v, this);
        } else {
            showResult(v, -1, null);
        }
    }

    /// The end-of-run card. `stars` is the server's verdict when it has one,
    /// -1 to work it out here (a guest's run, or the server unreachable).
    public void showResult(LedgeView v, int stars, String note) {
        PlatformWorld w = v.getWorld();
        int index = v.getLevelIndex();
        boolean cleared = w.isComplete();
        if (back != null) {
            showTestResult(w);
            return;
        }
        Container card = new Container(BoxLayout.y(), "Card");
        card.setName("result");
        card.add(new Label(cleared ? "Cleared!" : "Out of lives", "CardTitle"));
        if (cleared) {
            Replay.Result r = new Replay.Result(w);
            card.add(starRow(stars >= 0 ? stars : Scoring.stars(index, r)));
            card.add(new Label(Hud.format(Scoring.points(index, r)), "BigScore"));
            String line = Scoring.time(w.getTick()) + "   par " + Scoring.time(LevelPack.PAR[index] * Scoring.TICKS_PER_SECOND)
                    + "   " + w.getCoins() + " coins";
            card.add(new Label(line, "CardText"));
            Sfx.play("complete");
        } else {
            card.add(new Label("Reached " + Scoring.time(w.getTick()) + " in", "CardText"));
            Sfx.play("gameover");
        }
        if (note != null) {
            SpanLabel n = new SpanLabel(note, "Accent");
            n.setName("resultNote");
            card.add(n);
        }
        Button again = new Button("Again");
        again.setName("again");
        again.addActionListener(e -> Runs.play(daily ? Runs.DAILY : LevelPack.IDS[index]));
        Container buttons = new Container(new GridLayout(1, 1));
        buttons.add(again);
        if (cleared && !daily && index + 1 < LevelPack.IDS.length) {
            Button next = new Button("Next");
            next.setName("next");
            next.addActionListener(e -> Runs.play(LevelPack.IDS[index + 1]));
            buttons.setLayout(new GridLayout(1, 2));
            buttons.add(next);
        }
        Button home = new Button(daily ? "Home" : "World map", "Secondary");
        home.setName("menuFromResult");
        home.addActionListener(e -> {
            if (daily) {
                Nav.home();
            } else {
                WorldMapForm.show();
            }
        });
        card.add(buttons).add(home);
        showOverlay(card);
    }

    private void showTestResult(PlatformWorld w) {
        Container card = new Container(BoxLayout.y(), "Card");
        card.setName("result");
        card.add(new Label(w.isComplete() ? "It can be won" : "Out of lives", "CardTitle"));
        card.add(new Label(Scoring.time(w.getTick()) + "   " + w.getCoins() + " coins", "CardText"));
        Sfx.play(w.isComplete() ? "complete" : "gameover");
        Button edit = new Button("Back to editing");
        edit.setName("backToEditor");
        edit.addActionListener(e -> back.run());
        card.add(FlowLayout.encloseCenter(edit));
        showOverlay(card);
    }

    private static Container starRow(int stars) {
        Container row = new Container(new FlowLayout(CENTER));
        row.setName("stars");
        for (int i = 0; i < 3; i++) {
            Label l = new Label("", i < stars ? "StarOn" : "StarOff");
            FontImage.setMaterialIcon(l, FontImage.MATERIAL_STAR, Ui.iconMm(9));
            row.add(l);
        }
        return row;
    }

    private void pause() {
        if (overlay != null || view.getWorld().isComplete() || view.getWorld().isGameOver()) {
            return;
        }
        view.pause();
        Container card = new Container(BoxLayout.y(), "Card");
        card.add(new Label("Paused", "CardTitle"));
        Button resume = new Button("Resume");
        resume.setName("resume");
        resume.addActionListener(e -> {
            hideOverlay();
            view.resume();
        });
        Button sound = new Button(Sfx.isMuted() ? "Sound on" : "Sound off", "Secondary");
        sound.addActionListener(e -> {
            Sfx.setMuted(!Sfx.isMuted());
            sound.setText(Sfx.isMuted() ? "Sound on" : "Sound off");
        });
        Button restart = new Button("Restart", "Secondary");
        restart.addActionListener(e -> {
            view.stop();
            if (back != null) {
                back.run();
            } else {
                Runs.play(daily ? Runs.DAILY : LevelPack.IDS[view.getLevelIndex()]);
            }
        });
        Button quit = new Button("Quit", "Secondary");
        quit.setName("quit");
        quit.addActionListener(e -> {
            view.stop();
            if (back != null) {
                back.run();
            } else {
                Nav.home();
            }
        });
        card.add(resume).add(restart).add(sound).add(quit);
        showOverlay(card);
    }

    /// An in-form overlay rather than a Dialog: a dialog over a GPU view
    /// paints grey on some ports, and this keeps the level visible behind it.
    private void showOverlay(Container card) {
        hideOverlay();
        overlay = new Container(new BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER), "Scrim");
        overlay.add(BorderLayout.CENTER, card);
        layers.add(overlay);
        layers.revalidate();
        // A wrapping note only knows its height once it has a width, which
        // the first pass gives it; the second sizes the card around it, or
        // the last button falls off the bottom.
        CN.callSerially(layers::revalidate);
    }

    private void hideOverlay() {
        if (overlay != null) {
            overlay.remove();
            overlay = null;
            layers.revalidate();
        }
    }

    @Override
    protected void onShowCompleted() {
        super.onShowCompleted();
        CN.callSerially(view::requestFocus);
    }
}
