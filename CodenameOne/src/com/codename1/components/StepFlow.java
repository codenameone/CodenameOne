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

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.EventDispatcher;

import java.util.ArrayList;
import java.util.List;

/// A multi-step flow: a checkout, a sign-up or a setup wizard. Each step has a
/// title, an optional subtitle and a body; a row of numbered markers shows
/// where the user is, and Back and Continue buttons move between the steps.
/// It is Flutter's `Stepper`, Material's stepper and the MUI `Stepper`.
///
/// ```java
/// TextField address = new TextField("", "Address");
/// StepFlow flow = new StepFlow()
///         .addStep("Shipping", "Where it goes", address)
///         .addStep("Payment", null, new Label("Card on file"))
///         .addStep("Review", null, new Label("Everything looks right"));
/// flow.setStepValidator((f, step) -> step != 0 || address.getText().length() > 0);
/// flow.addFinishListener(e -> Log.p("Order placed"));
/// Form form = new Form("Checkout", new BorderLayout());
/// form.add(BorderLayout.CENTER, flow);
/// form.show();
/// ```
///
/// Steps before the current one are done and show a check, the current one is
/// filled and later ones are faded. `#setError(int, boolean)` marks a step as
/// failed and `#setStepEnabled(int, boolean)` skips it. A validator runs before
/// the user leaves a step forwards; when it refuses, the step is marked as an
/// error and the flow stays where it is. Going back never validates.
///
/// By default the markers run across the top and the body of the current step
/// fills the space below them. `new StepFlow(true)` lays the steps out in a
/// column instead, with the current step's body and buttons opening under its
/// title, the layout Flutter calls a vertical stepper.
///
/// For a read-only progress display with no bodies (order tracking, a
/// delivery status) use `ActivityTimeline`. The numeric `Stepper` control is
/// unrelated.
///
/// UIIDs: `StepFlow` for the whole component, `StepFlowHeader` for the row of
/// markers, `StepFlowTitle` and `StepFlowSubtitle` for a step's texts,
/// `StepFlowContent` for the body, `StepFlowNavigation` for the button bar,
/// `StepFlowBackButton` and `StepFlowNextButton` for its buttons. The marker
/// colours follow the theme's `Slider` colours unless `StepFlowMarker` is
/// styled; `StepFlowMarkerError` sets the error colour.
public class StepFlow extends Container {
    /// The step's position relative to the current one decides how it is
    /// drawn: before it is done.
    public static final int DONE = 0;
    /// The step being shown.
    public static final int CURRENT = 1;
    /// A step after the current one.
    public static final int PENDING = 2;
    /// A step marked as failed with `#setError(int, boolean)`.
    public static final int ERROR = 3;
    /// A step turned off with `#setStepEnabled(int, boolean)`.
    public static final int DISABLED = 4;

    /// Decides whether the user may leave a step forwards.
    public interface StepValidator {
        /// Called before the flow moves forwards from `step`.
        ///
        /// #### Parameters
        ///
        /// - `flow`: the flow
        ///
        /// - `step`: the index of the step being left
        ///
        /// #### Returns
        ///
        /// true to allow the move, false to stay and mark the step as an error
        boolean validate(StepFlow flow, int step);
    }

    private final boolean vertical;
    private final List<Step> steps = new ArrayList<Step>();
    private final Container header;
    private final Container contentHolder;
    private final Container navigation;
    private final Button backButton;
    private final Button nextButton;
    private final EventDispatcher stepListeners = new EventDispatcher();
    private final EventDispatcher finishListeners = new EventDispatcher();
    private StepValidator validator;
    private int current = -1;
    private boolean tapToJump = true;
    private boolean animated = true;
    private boolean navigationVisible = true;
    private String nextText = "Continue";
    private String finishText = "Finish";

    /// An empty flow with its markers across the top.
    public StepFlow() {
        this(false);
    }

    /// An empty flow.
    ///
    /// #### Parameters
    ///
    /// - `vertical`: true to stack the steps in a column, with the current
    ///   step's body under its title; false for markers across the top
    public StepFlow(boolean vertical) {
        super(vertical ? BoxLayout.y() : new BorderLayout());
        this.vertical = vertical;
        setUIID("StepFlow");
        header = new Container(vertical ? BoxLayout.y() : new GridLayout(1, 1));
        header.setUIID(themed("StepFlowHeader", "Container"));
        contentHolder = new Container(new BorderLayout());
        contentHolder.setUIID(themed("StepFlowContent", "Container"));
        backButton = new Button("Back", themed("StepFlowBackButton", "Button"));
        nextButton = new Button(nextText, themed("StepFlowNextButton",
                getUIManager().isThemeStyleDefined("RaisedButton") ? "RaisedButton" : "Button"));
        backButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                back();
            }
        });
        nextButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                next();
            }
        });
        navigation = BorderLayout.centerEastWest(null, nextButton, backButton);
        navigation.setUIID(themed("StepFlowNavigation", "Container"));
        if (vertical) {
            add(header);
        } else {
            add(BorderLayout.NORTH, header);
            add(BorderLayout.CENTER, contentHolder);
            add(BorderLayout.SOUTH, navigation);
        }
    }

    @Override
    protected void initUnselectedStyle(Style unselectedStyle) {
        super.initUnselectedStyle(unselectedStyle);
        if (unselectedStyle != null && !getUIManager().isThemeStyleDefined(getUIID())) {
            unselectedStyle.setBgTransparency(0);
        }
    }

    private String themed(String uiid, String fallback) {
        return getUIManager().isThemeStyleDefined(uiid) ? uiid : fallback;
    }

    /// Whether the steps are stacked in a column.
    ///
    /// #### Returns
    ///
    /// true for a vertical flow
    public boolean isVertical() {
        return vertical;
    }

    /// Adds a step at the end. The first step added becomes the current one.
    ///
    /// #### Parameters
    ///
    /// - `title`: the step's title
    ///
    /// - `subtitle`: a short line under the title, or null
    ///
    /// - `content`: the step's body, or null for a step with no body
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public StepFlow addStep(String title, String subtitle, Component content) {
        final Step step = new Step(steps.size(), title, subtitle, content);
        steps.add(step);
        if (vertical) {
            header.add(step.row);
        } else {
            header.add(step.row);
            header.setLayout(new GridLayout(1, steps.size()));
        }
        if (current < 0) {
            showStep(0, false, false);
        } else {
            refresh();
        }
        return this;
    }

    /// Removes every step.
    public void clearSteps() {
        // a vertical flow parents the navigation and the step bodies' content
        // inside the old step rows; detach them so they can be added again
        navigation.remove();
        for (Step e : steps) {
            Component c = e.content;
            if (c != null) {
                c.remove();
            }
        }
        steps.clear();
        header.removeAll();
        contentHolder.removeAll();
        current = -1;
    }

    /// The number of steps.
    ///
    /// #### Returns
    ///
    /// the step count
    public int getStepCount() {
        return steps.size();
    }

    /// The index of the step being shown.
    ///
    /// #### Returns
    ///
    /// the current step, or -1 when the flow is empty
    public int getCurrentStep() {
        return current;
    }

    /// Shows a step without running the validator. Use it to restore a flow or
    /// to move the user from code; the user's own moves go through `#next()`,
    /// `#back()` and taps on the markers.
    ///
    /// #### Parameters
    ///
    /// - `index`: the step to show
    public void setCurrentStep(int index) {
        checkIndex(index);
        if (index != current) {
            showStep(index, index < current, true);
        }
    }

    /// How a step is drawn now: `#DONE`, `#CURRENT`, `#PENDING`, `#ERROR` or
    /// `#DISABLED`.
    ///
    /// #### Parameters
    ///
    /// - `index`: the step's index
    ///
    /// #### Returns
    ///
    /// the step's state
    public int getState(int index) {
        checkIndex(index);
        Step s = steps.get(index);
        if (!s.enabled) {
            return DISABLED;
        }
        if (s.error) {
            return ERROR;
        }
        if (index == current) {
            return CURRENT;
        }
        return index < current ? DONE : PENDING;
    }

    /// Marks a step as failed, or clears the mark. A step the validator refused
    /// is marked automatically and cleared when it next passes.
    ///
    /// #### Parameters
    ///
    /// - `index`: the step's index
    ///
    /// - `error`: true to show the step as an error
    public void setError(int index, boolean error) {
        checkIndex(index);
        steps.get(index).error = error;
        refresh();
    }

    /// Turns a step on or off. `#next()` and `#back()` skip a disabled step,
    /// and a tap on it does nothing.
    ///
    /// #### Parameters
    ///
    /// - `index`: the step's index
    ///
    /// - `enabled`: false to skip the step
    public void setStepEnabled(int index, boolean enabled) {
        checkIndex(index);
        steps.get(index).enabled = enabled;
        refresh();
    }

    /// Whether a step is on.
    ///
    /// #### Parameters
    ///
    /// - `index`: the step's index
    ///
    /// #### Returns
    ///
    /// false when the step is skipped
    public boolean isStepEnabled(int index) {
        checkIndex(index);
        return steps.get(index).enabled;
    }

    /// The body of a step.
    ///
    /// #### Parameters
    ///
    /// - `index`: the step's index
    ///
    /// #### Returns
    ///
    /// the component passed to `#addStep(String, String, Component)`
    public Component getStepContent(int index) {
        checkIndex(index);
        return steps.get(index).content;
    }

    /// Sets the validator that runs before the user moves forwards.
    ///
    /// #### Parameters
    ///
    /// - `validator`: the validator, or null to allow every move
    public void setStepValidator(StepValidator validator) {
        this.validator = validator;
    }

    /// Whether a tap on a step's marker or title moves to it. Moving back is
    /// always allowed; moving forwards validates every step in between. On by
    /// default.
    ///
    /// #### Parameters
    ///
    /// - `tapToJump`: false to move only with the buttons
    public void setTapToJump(boolean tapToJump) {
        this.tapToJump = tapToJump;
    }

    /// Whether taps on the steps move to them.
    ///
    /// #### Returns
    ///
    /// true when a tap moves to the step
    public boolean isTapToJump() {
        return tapToJump;
    }

    /// Whether moving between steps slides the body. On by default.
    ///
    /// #### Parameters
    ///
    /// - `animated`: false to switch bodies at once
    public void setAnimated(boolean animated) {
        this.animated = animated;
    }

    /// Shows or hides the Back and Continue buttons, for a flow driven from
    /// the application's own buttons through `#next()` and `#back()`.
    ///
    /// #### Parameters
    ///
    /// - `visible`: false to hide the button bar
    public void setNavigationVisible(boolean visible) {
        navigationVisible = visible;
        navigation.setHidden(!visible);
        navigation.setVisible(visible);
        revalidateLater();
    }

    /// Sets the button texts.
    ///
    /// #### Parameters
    ///
    /// - `back`: the Back button's text
    ///
    /// - `next`: the text of the button that moves forwards
    ///
    /// - `finish`: the text that button shows on the last step
    public void setButtonTexts(String back, String next, String finish) {
        backButton.setText(back);
        nextText = next;
        finishText = finish;
        refresh();
    }

    /// The Back button, to restyle it or give it an icon.
    ///
    /// #### Returns
    ///
    /// the Back button
    public Button getBackButton() {
        return backButton;
    }

    /// The Continue / Finish button.
    ///
    /// #### Returns
    ///
    /// the button that moves forwards
    public Button getNextButton() {
        return nextButton;
    }

    /// Listens for the current step changing. The event's source is this
    /// flow; read `#getCurrentStep()`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addStepListener(ActionListener l) {
        stepListeners.addListener(l);
    }

    /// Removes a step listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeStepListener(ActionListener l) {
        stepListeners.removeListener(l);
    }

    /// Listens for the user finishing the flow: Continue pressed on the last
    /// step after it validated.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addFinishListener(ActionListener l) {
        finishListeners.addListener(l);
    }

    /// Removes a finish listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeFinishListener(ActionListener l) {
        finishListeners.removeListener(l);
    }

    /// Moves to the next enabled step after validating the current one. On the
    /// last step it validates and then notifies the finish listeners.
    ///
    /// #### Returns
    ///
    /// true if the flow moved on or finished
    public boolean next() {
        if (current < 0 || !validate(current)) {
            return false;
        }
        int target = nextEnabled(current, 1);
        if (target < 0) {
            finishListeners.fireActionEvent(new ActionEvent(this));
            return true;
        }
        showStep(target, false, true);
        return true;
    }

    /// Moves to the previous enabled step, without validating.
    ///
    /// #### Returns
    ///
    /// false when there is no earlier step
    public boolean back() {
        int target = current < 0 ? -1 : nextEnabled(current, -1);
        if (target < 0) {
            return false;
        }
        showStep(target, true, true);
        return true;
    }

    private boolean validate(int index) {
        Step s = steps.get(index);
        if (validator != null && !validator.validate(this, index)) {
            s.error = true;
            refresh();
            return false;
        }
        if (s.error) {
            s.error = false;
            refresh();
        }
        return true;
    }

    private int nextEnabled(int from, int dir) {
        for (int i = from + dir; i >= 0 && i < steps.size(); i += dir) {
            if (steps.get(i).enabled) {
                return i;
            }
        }
        return -1;
    }

    private void jumpTo(int index) {
        if (!tapToJump || index == current || !steps.get(index).enabled) {
            return;
        }
        if (index > current) {
            for (int i = current; i < index; i++) {
                if (steps.get(i).enabled && !validate(i)) {
                    if (i != current) {
                        showStep(i, false, true);
                    }
                    return;
                }
            }
        }
        showStep(index, index < current, true);
    }

    private void checkIndex(int index) {
        if (index < 0 || index >= steps.size()) {
            throw new IndexOutOfBoundsException("Step " + index + " of " + steps.size());
        }
    }

    private boolean canAnimate() {
        return animated && isInitialized() && getComponentForm() != null
                && getComponentForm().isVisible();
    }

    private void showStep(int index, boolean backwards, boolean notify) {
        int previous = current;
        current = index;
        Step step = steps.get(index);
        if (vertical) {
            if (previous >= 0 && previous < steps.size()) {
                steps.get(previous).body.removeAll();
            }
            if (step.content != null) {
                step.body.add(step.content);
            }
            step.body.add(navigation);
            refresh();
            if (canAnimate()) {
                animateLayout(200);
            } else {
                revalidateLater();
            }
        } else {
            Component content = step.content == null ? new Container() : step.content;
            Component old = contentHolder.getComponentCount() > 0
                    ? contentHolder.getComponentAt(0) : null;
            refresh();
            if (old == null) {
                contentHolder.add(BorderLayout.CENTER, content);
                revalidateLater();
            } else if (old != content) { //NOPMD CompareObjectsWithEquals - the same component instance, not an equal one
                if (canAnimate()) {
                    contentHolder.replace(old, content, CommonTransitions.createSlide(
                            CommonTransitions.SLIDE_HORIZONTAL, backwards, 250));
                } else {
                    contentHolder.replace(old, content, null);
                    revalidateLater();
                }
            }
        }
        if (notify && previous != index) {
            stepListeners.fireActionEvent(new ActionEvent(this));
        }
    }

    private void refresh() {
        int n = steps.size();
        for (int i = 0; i < n; i++) {
            Step s = steps.get(i);
            s.marker.first = i == 0;
            s.marker.last = i == n - 1;
            s.title.setEnabled(s.enabled);
        }
        boolean hasBack = current >= 0 && nextEnabled(current, -1) >= 0;
        backButton.setVisible(hasBack);
        backButton.setEnabled(hasBack);
        boolean last = current >= 0 && nextEnabled(current, 1) < 0;
        nextButton.setText(last ? finishText : nextText);
        navigation.setHidden(!navigationVisible || current < 0);
        repaint();
    }

    /// One step: the marker, the texts and, in a vertical flow, the body.
    private final class Step {
        final int index;
        final Component content;
        final Marker marker;
        final Button title;
        final Container row;
        final Container body;
        boolean error;
        boolean enabled = true;

        Step(int index, String titleText, String subtitle, Component content) {
            this.index = index;
            this.content = content;
            marker = new Marker(this);
            title = new Button(titleText == null ? "" : titleText,
                    themed("StepFlowTitle", "Label"));
            title.addActionListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    jumpTo(Step.this.index);
                }
            });
            Container texts = new Container(BoxLayout.y());
            texts.add(title);
            Label sub = null;
            if (subtitle != null) {
                sub = new Label(subtitle, themed("StepFlowSubtitle", "Label"));
                texts.add(sub);
            }
            body = new Container(BoxLayout.y());
            if (vertical) {
                Container center = BoxLayout.encloseY(texts, body);
                row = BorderLayout.center(center).add(BorderLayout.WEST, marker);
            } else {
                title.getAllStyles().setAlignment(CENTER);
                if (sub != null) {
                    sub.getAllStyles().setAlignment(CENTER);
                }
                row = BorderLayout.center(texts).add(BorderLayout.NORTH, marker);
            }
            // The title button leads the row, so a tap anywhere on the step --
            // marker included -- is one press, and accessibility reads one item.
            row.setLeadComponent(title);
        }
    }

    /// The numbered dot and the connecting line beside a step.
    private final class Marker extends Component {
        final Step step;
        boolean first;
        boolean last;

        Marker(Step step) {
            this.step = step;
            setUIID("Container");
            getAllStyles().setBgTransparency(0);
        }

        @Override
        protected Dimension calcPreferredSize() {
            if (vertical) {
                return new Dimension(CN.convertToPixels(10), CN.convertToPixels(8));
            }
            return new Dimension(CN.convertToPixels(8), CN.convertToPixels(8));
        }

        @Override
        public void paint(Graphics g) {
            int state = getState(step.index);
            int dot = CN.convertToPixels(6);
            int line = Math.max(1, CN.convertToPixels(0.4f));
            int cx = getX() + getWidth() / 2;
            int cy = getY() + CN.convertToPixels(1) + dot / 2;
            int accent = Palette.accent(StepFlow.this, "StepFlowMarker");
            int faded = Palette.track(StepFlow.this, "StepFlowMarker");
            int errorColor = getUIManager().isThemeStyleDefined("StepFlowMarkerError")
                    ? getUIManager().getComponentStyle("StepFlowMarkerError").getFgColor() : 0xb3261e;
            int color = g.getColor();
            Font font = g.getFont();
            boolean aa = g.isAntiAliased();
            g.setAntiAliased(true);
            int gap = dot / 2 + CN.convertToPixels(1);
            if (vertical) {
                // the line runs down the whole row, body included, past the dot
                if (!first) {
                    g.setColor(step.index <= current ? accent : faded);
                    g.fillRect(cx - line / 2, getY(), line, Math.max(0, cy - gap - getY()));
                }
                if (!last) {
                    g.setColor(step.index < current ? accent : faded);
                    int y = cy + gap;
                    g.fillRect(cx - line / 2, y, line, Math.max(0, getY() + getHeight() - y));
                }
            } else {
                boolean rtl = StepFlow.this.isRTL();
                int leftEnd = cx - gap;
                int rightStart = cx + gap;
                int before = step.index <= current ? accent : faded;
                int after = step.index < current ? accent : faded;
                if (!first) {
                    g.setColor(before);
                    if (rtl) {
                        g.fillRect(rightStart, cy - line / 2, getX() + getWidth() - rightStart, line);
                    } else {
                        g.fillRect(getX(), cy - line / 2, Math.max(0, leftEnd - getX()), line);
                    }
                }
                if (!last) {
                    g.setColor(after);
                    if (rtl) {
                        g.fillRect(getX(), cy - line / 2, Math.max(0, leftEnd - getX()), line);
                    } else {
                        g.fillRect(rightStart, cy - line / 2, getX() + getWidth() - rightStart, line);
                    }
                }
            }
            int fill;
            switch (state) {
                case ERROR:
                    fill = errorColor;
                    break;
                case DONE:
                case CURRENT:
                    fill = accent;
                    break;
                default:
                    fill = faded;
                    break;
            }
            g.setColor(fill);
            g.fillArc(cx - dot / 2, cy - dot / 2, dot, dot, 0, 360);
            int ink = Palette.isDark(fill) ? 0xffffff : 0x000000;
            g.setColor(ink);
            if (state == DONE || state == ERROR) {
                Font icons = FontImage.getMaterialDesignFont().derive(dot * 0.7f, Font.STYLE_PLAIN);
                g.setFont(icons);
                String glyph = String.valueOf(state == DONE ? FontImage.MATERIAL_CHECK
                        : FontImage.MATERIAL_PRIORITY_HIGH);
                g.drawString(glyph, cx - icons.stringWidth(glyph) / 2, cy - icons.getHeight() / 2);
            } else {
                Font f = getUIManager().getComponentStyle(themed("StepFlowTitle", "Label")).getFont();
                g.setFont(f);
                String n = String.valueOf(step.index + 1);
                g.drawString(n, cx - f.stringWidth(n) / 2, cy - f.getHeight() / 2);
            }
            g.setFont(font);
            g.setColor(color);
            g.setAntiAliased(aa);
        }
    }
}
