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
import com.codename1.ui.util.UITimer;
import com.codenameone.examples.tells.api.ScoreBounds;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Slider;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.tells.play.Hud;
import com.codenameone.examples.tells.play.LocalDriver;
import com.codenameone.examples.tells.play.Sfx;
import com.codenameone.examples.tells.play.Table;
import com.codenameone.examples.tells.play.TableView;
import com.codenameone.examples.tells.play.Venue;
import com.codenameone.examples.tells.poker.ActionType;
import com.codenameone.examples.tells.poker.HoldemHand;

/// A session at a table on this phone: the [TableView] filling the screen,
/// the [Hud] over it, the action bar when it is your turn, and the card that
/// comes up when the session ends.
public class PlayForm extends Form implements LocalDriver.Screen {
    /// Told how a session ended, to submit it and move on.
    public interface Outcome {
        void finished(Table table, PlayForm form);
    }

    protected final TableView view;
    protected final Hud hud;
    protected final Container layers;
    protected final int mode;
    private final LocalDriver driver;
    private final Outcome outcome;
    private final ActionBar bar;
    private Container overlay;
    /// The band under the table that holds the action bar on a phone; null on a desktop.
    private Container barBand;

    public PlayForm(int mode, long seed, String cardBack, Outcome outcome) {
        super(new BorderLayout());
        setName("play");
        this.mode = mode;
        this.outcome = outcome;
        setUIID("Form");
        setScrollable(false);
        getToolbar().setVisible(false);
        getToolbar().setUIID("Container");
        Table table = new Table(mode, seed);
        view = new TableView(Venue.forMode(mode, seed), cardBack);
        hud = new Hud(view);
        driver = new LocalDriver(table, view, this);
        view.setFrameListener(() -> CN.callSerially(this::frame));
        Button pause = new Button("", "HudButton");
        pause.setName("pause");
        FontImage.setMaterialIcon(pause, FontImage.MATERIAL_PAUSE, 4);
        pause.addActionListener(e -> pause());
        bar = new ActionBar() {
            @Override
            protected boolean send(ActionType type, int raiseTo) {
                return driver.act(type, raiseTo);
            }
        };
        layers = new Container(new LayeredLayout());
        layers.add(view).add(hud);
        layers.add(FlowLayout.encloseRight(pause));
        // On a phone the bar gets a band of its own under the table, so the
        // camera frames the table above it and the bar never covers your seat
        // plate. A desktop window is wide: the table leaves the floor under
        // it empty, and the bar floats there instead of taking a band.
        add(BorderLayout.CENTER, layers);
        if (CN.isDesktop()) {
            layers.add(BorderLayout.south(Ui.capped(bar, 130)));
        } else {
            barBand = Ui.capped(bar, 130);
            add(BorderLayout.SOUTH, barBand);
        }
        hud.banner(view.getVenue().name);
        addShowListener(e -> view.start());
    }

    public Table getTable() {
        return driver.getTable();
    }

    public TableView getTableView() {
        return view;
    }

    public LocalDriver getDriver() {
        return driver;
    }

    private void frame() {
        Table t = driver.getTable();
        hud.setTop("Blinds " + t.level().smallBlind() + "/" + t.level().bigBlind()
                + "   Hand " + Math.max(1, t.hands)
                + (mode == Table.DAILY ? " of " + Table.DAILY_HANDS : ""));
        hud.repaint();
    }

    @Override
    public void yourTurn(final HoldemHand hand) {
        final int toCall = hand.toCall();
        final boolean canRaise = hand.canRaise();
        final int min = canRaise ? hand.minRaiseTo() : 0;
        final int max = canRaise ? hand.maxRaiseTo() : 0;
        final int pot = hand.potTotal();
        final int stack = hand.stack(Table.YOU);
        final int already = hand.streetBet(Table.YOU);
        CN.callSerially(() -> bar.show(toCall, canRaise, min, max, pot, stack, already));
    }

    @Override
    public void handOver(HoldemHand hand) {
        CN.callSerially(bar::hide);
    }

    @Override
    public void sessionOver(final Table table) {
        CN.callSerially(() -> {
            bar.hide();
            if (outcome != null) {
                outcome.finished(table, this);
            } else {
                showOver(table, null);
            }
        });
    }

    /// The end-of-session sheet: what you walked away with, how that
    /// compares to the buy-in, three numbers worth knowing, and the way on.
    public void showOver(Table t, String note) {
        // The bar is done for this session: give its band back to the table,
        // so the result sheet has the whole height and is never cut short.
        if (barBand != null && !barBand.isHidden()) {
            barBand.setHidden(true);
            revalidate();
        }
        Container card = new Container(BoxLayout.y(), "Sheet");
        String title;
        if (t.score() == 0) {
            title = "Busted";
        } else if (t.score() >= Table.SEATS * ScoreBounds.STARTING_STACK) {
            title = "You own this table";
        } else {
            title = "Cashed out";
        }
        card.add(new Label(mode == Table.TRAINER ? "TRAINING COMPLETE" : "SESSION OVER", "Eyebrow"));
        card.add(new Label(title, "SheetTitle"));
        final long score = t.score();
        final Label number = new Label(Hud.format(0), "ResultNumber");
        card.add(number);
        card.add(new Label("chips", "ResultUnit"));
        long delta = score - ScoreBounds.STARTING_STACK;
        Label pill = new Label(delta == 0 ? "Even with the buy-in"
                : (delta > 0 ? "+" : "-") + Hud.format(Math.abs(delta)) + " on the buy-in",
                delta > 0 ? "DeltaUp" : delta < 0 ? "DeltaDown" : "DeltaEven");
        card.add(FlowLayout.encloseCenter(pill));
        Container stats = new Container(new GridLayout(1, 3), "StatRow");
        stats.add(stat(String.valueOf(t.hands), t.hands == 1 ? "HAND" : "HANDS"));
        stats.add(stat(String.valueOf(t.wins), "WON"));
        stats.add(stat(t.biggestPot > 0 ? Hud.format(t.biggestPot) : "-", "BEST POT"));
        card.add(stats);
        extraResult(card, t);
        if (note != null) {
            SpanLabel n = new SpanLabel(note, "SheetNote");
            n.setTextBlockAlign(CENTER);
            card.add(n);
        }
        Button again = new Button("Deal again", "SheetPrimary");
        again.setName("again");
        again.addActionListener(e -> {
            // The next run is a new form; this one's loop (and, in the
            // trainer, its camera) must not keep running behind it.
            stopTable();
            Runs.play(mode);
        });
        Button home = new Button("Back to lobby", "SheetLink");
        home.setName("menuFromResult");
        home.addActionListener(e -> {
            stopTable();
            Nav.home();
        });
        card.add(again).add(home);
        showOverlay(card);
        countUp(number, score);
    }

    /// One figure over its caption, for the stats row.
    protected static Container stat(String value, String caption) {
        return BoxLayout.encloseY(new Label(value, "StatValue"), new Label(caption, "StatLabel"));
    }

    /// Rolls the label up to `target` over about a second, fast then slow.
    private void countUp(final Label number, final long target) {
        final long start = System.currentTimeMillis();
        final UITimer[] timer = new UITimer[1];
        timer[0] = UITimer.timer(16, true, this, () -> {
            float k = Math.min(1f, (System.currentTimeMillis() - start) / 1100f);
            float eased = 1 - (1 - k) * (1 - k) * (1 - k);
            number.setText(Hud.format((long) (target * eased)));
            number.getParent().revalidateLater();
            if (k >= 1) {
                timer[0].cancel();
            }
        });
    }

    /// Room for a subclass's line on the result card (the trainer's grade).
    protected void extraResult(Container card, Table t) {
    }

    /// Stops the frame loop and anything the subclass started.
    protected void stopTable() {
        view.stop();
    }

    private void pause() {
        if (overlay != null || driver.getTable().over) {
            return;
        }
        view.pause();
        Container card = new Container(BoxLayout.y(), "Sheet");
        card.add(new Label("PAUSED", "Eyebrow"));
        card.add(new Label("Taking a breather", "SheetTitle"));
        Button resume = new Button("Back to the table", "SheetPrimary");
        resume.setName("resume");
        resume.addActionListener(e -> {
            hideOverlay();
            view.resume();
        });
        Button sound = new Button(Sfx.isMuted() ? "Sound on" : "Sound off", "SheetSecondary");
        sound.addActionListener(e -> {
            Sfx.setMuted(!Sfx.isMuted());
            sound.setText(Sfx.isMuted() ? "Sound on" : "Sound off");
        });
        Button cash = new Button("Cash out", "SheetLink");
        cash.setName("cashOut");
        cash.addActionListener(e -> {
            hideOverlay();
            view.resume();
            view.post(() -> driver.getTable().cashOut());
        });
        card.add(resume).add(sound).add(cash);
        showOverlay(card);
    }

    /// An in-form overlay rather than a Dialog: a dialog over a GPU view
    /// paints grey on some ports, and this keeps the table visible behind it.
    protected void showOverlay(Container card) {
        hideOverlay();
        overlay = new Container(new BorderLayout(BorderLayout.CENTER_BEHAVIOR_CENTER), "Scrim");
        overlay.add(BorderLayout.CENTER, Ui.capped(card, 110));
        layers.add(overlay);
        layers.revalidate();
        // The sheet rises into place over the dimmed table.
        card.setY(card.getY() + CN.convertToPixels(24));
        overlay.animateLayout(380);
    }

    protected void hideOverlay() {
        if (overlay != null) {
            overlay.remove();
            overlay = null;
            layers.revalidate();
        }
    }

    @Override
    protected void onShowCompleted() {
        super.onShowCompleted();
        Sfx.play(Sfx.DEAL);
    }

    /// Fold, check or call, raise: shown when it is your turn, with a slider
    /// for the raise and the three sizes people actually use.
    public abstract static class ActionBar extends Container {
        private final Button fold = new Button("Fold", "ActFold");
        private final Button call = new Button("Check", "ActCall");
        private final Button raise = new Button("Raise", "ActRaise");
        private final Slider amount = new Slider();
        private final Container sizes = new Container(new GridLayout(1, 3));
        private int toCall;
        private int min;
        private int max;
        private int already;

        protected ActionBar() {
            super(BoxLayout.y(), "ActionBar");
            fold.setName("fold");
            call.setName("call");
            raise.setName("raise");
            amount.setName("raiseAmount");
            amount.setEditable(true);
            amount.setRenderValueOnTop(false);
            amount.addDataChangedListener((type, index) -> raise.setText(raiseText(value())));
            Button minB = new Button("Min", "ActSize");
            Button potB = new Button("Pot", "ActSize");
            Button allB = new Button("All in", "ActSize");
            allB.setName("allIn");
            potB.setName("potSize");
            minB.addActionListener(e -> setValue(min));
            allB.addActionListener(e -> setValue(max));
            potB.addActionListener(e -> setValue(potSize));
            sizes.add(minB).add(potB).add(allB);
            fold.addActionListener(e -> {
                if (send(toCall == 0 ? ActionType.CHECK : ActionType.FOLD, 0)) {
                    hide();
                }
            });
            call.addActionListener(e -> {
                if (send(toCall == 0 ? ActionType.CHECK : ActionType.CALL, 0)) {
                    hide();
                }
            });
            raise.addActionListener(e -> {
                if (send(ActionType.RAISE, value())) {
                    hide();
                }
            });
            // Two rows: the raise sizing on one line, the three answers under it.
            add(BorderLayout.centerEastWest(amount, sizes, null)).add(GridLayout.encloseIn(3, fold, call, raise));
            setVisible(false);
        }

        private int potSize;

        /// Sends the action; answers false if the table refused it.
        protected abstract boolean send(ActionType type, int raiseTo);

        public void show(int toCall, boolean canRaise, int min, int max, int pot, int stack, int already) {
            this.toCall = toCall;
            this.min = min;
            this.max = max;
            this.already = already;
            // A pot-sized raise: call, then raise by the pot after calling.
            this.potSize = Math.max(min, Math.min(max, already + toCall * 2 + pot));
            fold.setText(toCall == 0 ? "Check" : "Fold");
            fold.setUIID(toCall == 0 ? "ActCall" : "ActFold");
            call.setText(toCall == 0 ? "Check" : (toCall >= stack ? "All in " : "Call ") + Hud.format(toCall));
            call.setVisible(toCall > 0);
            raise.setVisible(canRaise);
            amount.setVisible(canRaise && max > min);
            sizes.setVisible(canRaise);
            if (canRaise) {
                amount.setMinValue(0);
                amount.setMaxValue(1000);
                setValue(min);
            }
            setVisible(true);
            getParent().revalidate();
        }

        public void hide() {
            if (isVisible()) {
                setVisible(false);
                if (getParent() != null) {
                    getParent().revalidate();
                }
            }
        }

        /// The raise as a street total, snapped to the big blind's chips.
        int value() {
            if (max <= min) {
                return max;
            }
            int v = min + (int) ((long) (max - min) * amount.getProgress() / 1000);
            return v >= max - 1 ? max : v;
        }

        void setValue(int v) {
            int clamped = Math.max(min, Math.min(max, v));
            amount.setProgress(max <= min ? 1000 : (int) ((long) (clamped - min) * 1000 / (max - min)));
            raise.setText(raiseText(clamped));
        }

        private String raiseText(int v) {
            return (v >= max ? "All in " : (already == 0 && toCall == 0 ? "Bet " : "Raise ")) + Hud.format(v);
        }
    }
}
