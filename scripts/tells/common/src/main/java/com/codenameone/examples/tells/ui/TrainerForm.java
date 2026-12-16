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
package com.codenameone.examples.tells.ui;

import com.codename1.components.SpanLabel;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.examples.tells.play.Art;
import com.codenameone.examples.tells.play.Table;
import com.codenameone.examples.tells.poker.Card;
import com.codenameone.examples.tells.poker.Equity;
import com.codenameone.examples.tells.poker.HoldemHand;
import com.codenameone.examples.tells.poker.SeededRandom;
import com.codenameone.examples.tells.trainer.CameraFaceFeed;
import com.codenameone.examples.tells.trainer.FaceFeed;
import com.codenameone.examples.tells.trainer.FaceTellAnalyzer;

/// The poker face trainer: a cash game where the five characters can see
/// you. The front camera watches your face, [FaceTellAnalyzer] learns what
/// it does when the cards are good, and the bots get that read every time
/// they decide -- so a twitch over pocket aces really does cost the pot.
///
/// Nothing leaves the phone: frames are reduced to a handful of numbers on
/// the device and dropped. Without a camera, or without consent, the session
/// still plays and simply has no grade.
public class TrainerForm extends PlayForm {
    private static FaceFeed feedFactoryOverride;
    private final FaceFeed feed;
    private final FaceTellAnalyzer analyzer = new FaceTellAnalyzer();
    private final SeededRandom random;
    private boolean watching;
    private Component preview;
    private int handSeen = -1;

    protected TrainerForm(long seed, String cardBack, Outcome outcome, FaceFeed feed) {
        super(Table.TRAINER, seed, cardBack, outcome);
        this.feed = feed;
        this.random = new SeededRandom(seed ^ 0x5eed);
        getTable().setTellSource(hand -> watching ? analyzer.read() : null);
        hud.setOverlay(this::paintMeter);
        addShowListener(e -> {
            if (!watching && preview == null) {
                view.pause();
                consent();
            }
        });
    }

    public static TrainerForm create(long seed, String cardBack, Outcome outcome) {
        FaceFeed f = feedFactoryOverride != null ? feedFactoryOverride : new CameraFaceFeed();
        return new TrainerForm(seed, cardBack, outcome, f);
    }

    /// Tests hand the trainer a scripted face instead of the camera.
    public static void setFeedForTests(FaceFeed feed) {
        feedFactoryOverride = feed;
    }

    public FaceTellAnalyzer getAnalyzer() {
        return analyzer;
    }

    private void consent() {
        Container card = new Container(BoxLayout.y(), "Sheet");
        card.add(new Label("POKER FACE TRAINER", "Eyebrow"));
        boolean can = feed.isAvailable();
        card.add(new Label(can ? "Mind if I watch?" : "Playing blind", "SheetTitle"));
        if (can) {
            card.add(note("The table watches your face through the front camera, and the bots "
                    + "play whatever it gives away."));
            card.add(note("Every frame stays on this phone: it becomes a few numbers and is thrown "
                    + "away. Nothing is recorded or sent. Sit still for a moment first, so it "
                    + "learns your calm face."));
            Button yes = new Button("Watch me", "SheetPrimary");
            yes.setName("trainerCamera");
            yes.addActionListener(e -> begin(true));
            card.add(yes);
        } else {
            card.add(note("No camera here, so the bots play blind and there is no grade."));
        }
        Button no = new Button(can ? "Play without the camera" : "Play anyway", can ? "SheetLink" : "SheetPrimary");
        no.setName("trainerNoCamera");
        no.addActionListener(e -> begin(false));
        card.add(no);
        showOverlay(card);
    }

    private void begin(boolean camera) {
        hideOverlay();
        if (camera) {
            watching = true;
            feed.start(s -> analyzer.sample(s, System.currentTimeMillis()));
            if (!feed.isAvailable()) {
                // The camera would not open after all: play on without it
                // rather than "learning your calm face" forever.
                watching = false;
                Ui.toast("The camera is not available. Playing without it.");
                begin(false);
                return;
            }
            preview = feed.preview();
            if (preview != null) {
                Container corner = FlowLayout.encloseIn(preview);
                layers.add(BorderLayout.west(BoxLayout.encloseY(new Label(" "), corner)));
                layers.revalidate();
            }
        } else {
            preview = new Label();
        }
        view.resume();
    }

    /// Each decision is a moment worth watching: the first look at the hole
    /// cards, and every bet you face after.
    @Override
    public void yourTurn(HoldemHand hand) {
        if (watching) {
            Card[] hole = hand.hole(Table.YOU);
            Card[] board = hand.board();
            int opponents = 0;
            for (int i = 1; i < hand.seats(); i++) {
                if (hand.isLive(i)) {
                    opponents++;
                }
            }
            double strength = Equity.estimate(hole, board, Math.max(1, opponents), 120, random);
            int id = getTable().hands;
            String label;
            if (handSeen != id) {
                handSeen = id;
                label = "your first look at " + hole[0] + " " + hole[1];
            } else if (hand.toCall() > 0) {
                label = "facing " + hand.toCall() + " with " + hole[0] + " " + hole[1];
            } else {
                String[] streets = {"preflop", "flop", "turn", "river", "showdown"};
                int st = Math.min(streets.length - 1, hand.street().ordinal());
                label = "the " + streets[st] + " with " + hole[0] + " " + hole[1];
            }
            analyzer.moment(label, strength, System.currentTimeMillis());
        }
        super.yourTurn(hand);
    }

    /// A centered paragraph for a sheet.
    private static SpanLabel note(String text) {
        SpanLabel l = new SpanLabel(text, "SheetNote");
        l.setTextBlockAlign(CENTER);
        return l;
    }

    @Override
    public void sessionOver(Table table) {
        table.faceScore = watching ? analyzer.composure() : 0;
        super.sessionOver(table);
    }

    @Override
    protected void extraResult(Container card, Table t) {
        if (!watching) {
            card.add(note("No camera, so no grade this time."));
            return;
        }
        int c = analyzer.composure();
        Container row = new Container(new GridLayout(1, 2), "StatRow");
        row.add(stat(FaceTellAnalyzer.grade(c), "POKER FACE"));
        row.add(stat(String.valueOf(c), "COMPOSURE"));
        card.add(row);
        FaceTellAnalyzer.Reaction worst = analyzer.worst();
        String line = null;
        if (worst != null && worst.size > 2.2) {
            line = "Your biggest tell: " + worst.label;
        } else if (analyzer.reactionCount() > 0) {
            line = "Stone cold. The bots learned nothing.";
        }
        if (line != null) {
            SpanLabel l = new SpanLabel(line, "SheetNote");
            l.setTextBlockAlign(CENTER);
            card.add(l);
        }
    }

    @Override
    protected void stopTable() {
        feed.stop();
        super.stopTable();
    }

    /// The meter in the corner: the grade so far, or what the camera needs.
    private void paintMeter(Graphics g, int width, int height) {
        if (!watching) {
            return;
        }
        Font f = Art.body(2.8f);
        g.setFont(f);
        String text;
        int color;
        if (analyzer.isLookingAway()) {
            text = "Look at the table!";
            color = Art.DANGER;
        } else if (!analyzer.isCalibrated()) {
            text = "Learning your calm face...";
            color = Art.MUTED;
        } else {
            int c = analyzer.composure();
            text = "Poker face " + FaceTellAnalyzer.grade(c);
            color = c >= 76 ? Art.GOOD : c >= 60 ? Art.GOLD : Art.DANGER;
        }
        int pad = CN.convertToPixels(1.5f);
        int w = f.stringWidth(text) + pad * 2;
        int x = width - w - pad;
        int y = CN.convertToPixels(9);
        g.setColor(0x000000);
        g.setAlpha(150);
        g.fillRoundRect(x, y, w, f.getHeight() + pad, 18, 18);
        g.setAlpha(255);
        g.setColor(color);
        g.drawString(text, x + pad, y + pad / 2);
    }
}
