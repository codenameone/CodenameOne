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
package com.codename1.components;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Transform;
import com.codename1.ui.animations.Animation;
import com.codename1.ui.animations.Motion;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.Style;

import java.util.ArrayList;
import java.util.List;

/// A stack of cards the user swipes away one at a time, left or right (and
/// optionally up), as in a dating or flash card app.
///
/// ```java
/// SwipeDeck deck = new SwipeDeck();
/// deck.addCard(new Label("First"));
/// deck.addCard(new Label("Second"));
/// deck.addCard(new Label("Third"));
/// deck.setSwipeListener((card, direction) ->
///         Log.p(direction == SwipeDeck.RIGHT ? "Liked" : "Passed"));
/// ```
///
/// The top card follows the finger and tilts with the drag. Released past a
/// threshold, a third of the deck's width by default, it flies off that side and
/// the listener is told the direction; released short of it, it springs back. The
/// next two cards show behind the top one, a little smaller. `#swipeLeft()`,
/// `#swipeRight()` and `#swipeUp()` dismiss the top card from code, and
/// `#undo()` brings back the last dismissed card. The deck takes the pointer
/// events over its area, so a card shows but its own buttons do not respond to taps.
public class SwipeDeck extends Container {
    /// The card left on the left.
    public static final int LEFT = 1;
    /// The card left on the right.
    public static final int RIGHT = 2;
    /// The card left over the top.
    public static final int UP = 3;

    private static final int VISIBLE = 3;
    private static final int ANIMATION_MS = 250;

    /// Told when a card leaves the deck.
    public interface SwipeListener {
        /// A card was swiped away.
        ///
        /// #### Parameters
        ///
        /// - `card`: the card that left
        ///
        /// - `direction`: `#LEFT`, `#RIGHT` or `#UP`
        void cardSwiped(Component card, int direction);
    }

    private final List<Component> cards = new ArrayList<Component>();
    private final List<Component> dismissed = new ArrayList<Component>();
    private SwipeListener listener;
    private boolean upEnabled;
    private float threshold = 0.33f;
    private int dragX;
    private int dragY;
    private int pressX;
    private int pressY;
    private boolean dragging;
    private Motion motionX;
    private Motion motionY;
    /// The form the animation is registered with, so it is deregistered from
    /// that form even after this component left it.
    private Form animForm;
    private int pendingDirection;
    private final DeckAnimation animation = new DeckAnimation(this);

    /// An empty deck.
    public SwipeDeck() {
        super(new DeckLayout());
        setUIID(Palette.uiid(this, "SwipeDeck", "Container"));
    }

    /// Adds a card to the bottom of the deck.
    ///
    /// #### Parameters
    ///
    /// - `card`: the card
    public void addCard(Component card) {
        cards.add(card);
        sync();
    }

    /// Removes every card and forgets the undo history.
    public void clearCards() {
        cards.clear();
        dismissed.clear();
        sync();
    }

    /// The number of cards still in the deck.
    ///
    /// #### Returns
    ///
    /// the count, including the top card
    public int getCardCount() {
        return cards.size();
    }

    /// The card on top.
    ///
    /// #### Returns
    ///
    /// the top card, or null when the deck is empty
    public Component getTopCard() {
        return cards.isEmpty() ? null : cards.get(0);
    }

    /// Sets the listener told when a card leaves.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener, or null
    public void setSwipeListener(SwipeListener listener) {
        this.listener = listener;
    }

    /// Lets the user swipe a card up as well as sideways.
    ///
    /// #### Parameters
    ///
    /// - `upEnabled`: true to accept an upward swipe
    public void setUpEnabled(boolean upEnabled) {
        this.upEnabled = upEnabled;
    }

    /// Whether an upward swipe dismisses a card.
    ///
    /// #### Returns
    ///
    /// true when enabled
    public boolean isUpEnabled() {
        return upEnabled;
    }

    /// Sets how far a card must travel to be dismissed.
    ///
    /// #### Parameters
    ///
    /// - `threshold`: a fraction of the deck's width (or height for up), 0.33 by default
    public void setThreshold(float threshold) {
        this.threshold = Math.max(0.05f, Math.min(1f, threshold));
    }

    /// Dismisses the top card to the left.
    public void swipeLeft() {
        dismiss(LEFT);
    }

    /// Dismisses the top card to the right.
    public void swipeRight() {
        dismiss(RIGHT);
    }

    /// Dismisses the top card over the top.
    public void swipeUp() {
        dismiss(UP);
    }

    /// Brings back the last dismissed card to the top of the deck.
    ///
    /// #### Returns
    ///
    /// true if there was a card to bring back
    public boolean undo() {
        finishAnimation();
        if (dismissed.isEmpty()) {
            return false;
        }
        cards.add(0, dismissed.remove(dismissed.size() - 1));
        sync();
        return true;
    }

    /// Whether a card is flying off or springing back.
    ///
    /// #### Returns
    ///
    /// true while animating
    public boolean isAnimating() {
        return motionX != null;
    }

    /// The direction a release at an offset decides, before any animation.
    ///
    /// #### Parameters
    ///
    /// - `dx`: horizontal travel of the top card
    ///
    /// - `dy`: vertical travel, negative upward
    ///
    /// #### Returns
    ///
    /// `#LEFT`, `#RIGHT`, `#UP`, or 0 for springing back
    public int directionFor(int dx, int dy) {
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        if (upEnabled && -dy > h * threshold && -dy > Math.abs(dx)) {
            return UP;
        }
        if (dx > w * threshold) {
            return RIGHT;
        }
        if (-dx > w * threshold) {
            return LEFT;
        }
        return 0;
    }

    private void sync() {
        removeAll();
        int n = Math.min(VISIBLE, cards.size());
        for (int i = n - 1; i >= 0; i--) {
            addComponent(cards.get(i));
        }
        dragX = 0;
        dragY = 0;
        if (isInitialized()) {
            revalidate();
        }
    }

    private void dismiss(int direction) {
        finishAnimation();
        if (cards.isEmpty()) {
            return;
        }
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        int tx = direction == LEFT ? -w * 3 / 2 : direction == RIGHT ? w * 3 / 2 : dragX;
        int ty = direction == UP ? -h * 3 / 2 : dragY;
        pendingDirection = direction;
        animateTo(tx, ty);
    }

    private void animateTo(int tx, int ty) {
        Form f = getComponentForm();
        if (f == null || !isInitialized()) {
            completeAnimation();
            return;
        }
        motionX = Motion.createEaseInOutMotion(dragX, tx, ANIMATION_MS);
        motionY = Motion.createEaseInOutMotion(dragY, ty, ANIMATION_MS);
        motionX.start();
        motionY.start();
        register(f);
    }

    private void register(Form f) {
        if (animForm != null && animForm != f) { //NOPMD CompareObjectsWithEquals
            animForm.deregisterAnimated(animation);
        }
        animForm = f;
        f.registerAnimated(animation);
    }

    private void unregister() {
        if (animForm != null) {
            animForm.deregisterAnimated(animation);
            animForm = null;
        }
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        Form f = getComponentForm();
        if (motionX != null && f != null) {
            register(f);
        }
    }

    @Override
    protected void deinitialize() {
        unregister();
        super.deinitialize();
    }

    /// Ends a running animation at once, as if it had played out.
    void finishAnimation() {
        if (motionX != null) {
            completeAnimation();
        }
    }

    private void completeAnimation() {
        unregister();
        motionX = null;
        motionY = null;
        int direction = pendingDirection;
        pendingDirection = 0;
        if (direction != 0 && !cards.isEmpty()) {
            Component card = cards.remove(0);
            dismissed.add(card);
            sync();
            if (listener != null) {
                listener.cardSwiped(card, direction);
            }
        } else {
            dragX = 0;
            dragY = 0;
            layoutTop();
        }
    }

    boolean stepAnimation() {
        if (motionX == null) {
            return false;
        }
        dragX = motionX.getValue();
        dragY = motionY.getValue();
        layoutTop();
        if (motionX.isFinished() && motionY.isFinished()) {
            completeAnimation();
        }
        return true;
    }

    private void layoutTop() {
        if (!cards.isEmpty() && cards.get(0).getParent() == this) { //NOPMD CompareObjectsWithEquals
            getLayout().layoutContainer(this);
        }
        repaint();
    }

    @Override
    public Component getComponentAt(int x, int y) {
        if (contains(x, y)) {
            return this;
        }
        return super.getComponentAt(x, y);
    }

    @Override
    protected boolean isStickyDrag() {
        return dragging;
    }

    @Override
    public void pointerPressed(int x, int y) {
        super.pointerPressed(x, y);
        if (isAnimating() || cards.isEmpty()) {
            return;
        }
        pressX = x;
        pressY = y;
        dragging = true;
    }

    @Override
    public void pointerDragged(int x, int y) {
        if (!dragging) {
            super.pointerDragged(x, y);
            return;
        }
        dragX = x - pressX;
        dragY = y - pressY;
        layoutTop();
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        if (!dragging) {
            return;
        }
        dragging = false;
        int direction = directionFor(dragX, dragY);
        if (direction != 0) {
            dismiss(direction);
        } else {
            pendingDirection = 0;
            animateTo(0, 0);
        }
    }

    /// The tilt of the top card for its horizontal travel.
    ///
    /// #### Returns
    ///
    /// the angle in radians, up to about 15 degrees either way
    float tilt() {
        int w = Math.max(1, getWidth());
        float f = Math.max(-1f, Math.min(1f, dragX / (float) w));
        return f * 0.26f;
    }

    @Override
    public void paint(Graphics g) {
        Component top = getTopCard();
        if (top == null || dragX == 0 || !g.isAffineSupported()) {
            super.paint(g);
            return;
        }
        g.translate(getX(), getY());
        int count = getComponentCount();
        for (int i = 0; i < count; i++) {
            Component c = getComponentAt(i);
            if (c == top) { //NOPMD CompareObjectsWithEquals
                Transform t = g.getTransform();
                Transform orig = t.copy();
                float px = g.getTranslateX() + c.getX() + c.getWidth() / 2f;
                float py = g.getTranslateY() + c.getY() + c.getHeight();
                t.rotate(tilt(), px, py);
                g.setTransform(t);
                c.paintComponent(g);
                g.setTransform(orig);
            } else {
                c.paintComponent(g);
            }
        }
        g.translate(-getX(), -getY());
    }

    private static final class DeckAnimation implements Animation {
        private final SwipeDeck deck;

        DeckAnimation(SwipeDeck deck) {
            this.deck = deck;
        }

        @Override
        public boolean animate() {
            return deck.stepAnimation();
        }

        @Override
        public void paint(Graphics g) {
        }
    }

    /// Stacks the cards: the top one full size and moved by the drag, the two behind
    /// it inset and lowered so their edges show.
    private static final class DeckLayout extends Layout {
        @Override
        public void layoutContainer(Container parent) {
            if (!(parent instanceof SwipeDeck)) {
                return;
            }
            SwipeDeck deck = (SwipeDeck) parent;
            Style s = parent.getStyle();
            int left = s.getPaddingLeftNoRTL();
            int top = s.getPaddingTop();
            int step = CN.convertToPixels(3);
            int w = parent.getLayoutWidth() - s.getHorizontalPadding();
            int h = parent.getLayoutHeight() - s.getVerticalPadding() - step * (VISIBLE - 1);
            int n = deck.cards.size();
            for (int i = 0; i < Math.min(VISIBLE, n); i++) {
                Component c = deck.cards.get(i);
                int inset = step * i;
                if (i == 0) {
                    c.setX(left + deck.dragX);
                    c.setY(top + deck.dragY);
                    c.setWidth(w);
                    c.setHeight(h);
                } else {
                    c.setX(left + inset);
                    c.setY(top + inset * 2);
                    c.setWidth(Math.max(1, w - inset * 2));
                    c.setHeight(Math.max(1, h - inset));
                }
            }
        }

        @Override
        public Dimension getPreferredSize(Container parent) {
            int w = 0;
            int h = 0;
            int count = parent.getComponentCount();
            for (int i = 0; i < count; i++) {
                Dimension d = parent.getComponentAt(i).getPreferredSize();
                w = Math.max(w, d.getWidth());
                h = Math.max(h, d.getHeight());
            }
            Style s = parent.getStyle();
            int step = CN.convertToPixels(3);
            return new Dimension(w + s.getHorizontalPadding(),
                    h + s.getVerticalPadding() + step * (VISIBLE - 1));
        }
    }
}
