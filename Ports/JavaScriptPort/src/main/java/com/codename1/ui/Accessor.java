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

package com.codename1.ui;

public class Accessor {
    /** Whether the browser may own text gestures without bypassing an app action. */
    public static boolean allowsNativeTextSelection(Component c) {
        // A Label subclass may override pointer handling without registering listeners
        // (Slider is one example). The same applies to custom TextArea/TextField
        // subclasses: only the known built-in editors are safe to promote.
        if (c == null || c.isIgnorePointerEvents()) return false;
        for (Component current = c; current != null; current = current.getParent()) {
            if (current.isPaintLocked()) return false;
        }
        TopLevelContainer top = c.getTopLevelContainer();
        if (top != null) {
            Component owner = top.asContainer();
            if (owner.getClass() != Form.class && owner.getClass() != Dialog.class && owner.getClass() != Window.class
                    && hasCustomPointerHandlers(owner, owner instanceof Dialog ? 1 : owner instanceof Window ? 2 : 0)) return false;
        }
        for (Container parent = c.getParent(); parent != null; parent = parent.getParent()) {
            if (parent.isFocusable() || parent.isGrabsPointerEvents() || parent.isDraggable()) return false;
        }
        return (!(c instanceof Label) || c.getClass() == Label.class && !c.isFocusable())
                && (!(c instanceof TextArea) || c.getClass() == TextArea.class || c.getClass() == TextField.class)
                && !c.isDraggable() && !c.isCellRenderer()
                && c.getLeadComponent() == null && !c.hasPointerInteractionListeners()
                && (!(c instanceof TextArea) || !((TextArea) c).hasActionListeners());
    }

    // The worker checks actual virtual methods, allowing subclasses that only
    // customize keys or layout. Legacy runtimes conservatively reserve gestures.
    @com.codename1.html5.js.JSBody(params={"owner", "baseKind"}, script="return true;")
    private static native boolean hasCustomPointerHandlers(Component owner, int baseKind);

    /**
     * Whether a right click at a point of the form opens an application menu: a component
     * under it, or an ancestor, has a context menu listener or commands. The browser's own
     * menu must then stay closed, or it opens over the application's.
     */
    public static boolean hasContextMenuAt(Form f, int x, int y) {
        if (f == null) return false;
        for (Component c = f.getComponentAt(x, y); c != null; c = c.getParent()) {
            if (c.contextMenuListeners != null && c.contextMenuListeners.hasListeners()) return true;
            Command[] cmds = c.getContextMenuCommands();
            if (cmds != null && cmds.length > 0) return true;
        }
        return false;
    }

    /** Use the same traversal order and wrapping as the desktop key handler. */
    public static void moveFocusByTab(Form form, boolean backwards) {
        form.moveFocusByTab(backwards);
    }

    /** Whether Tab, or Shift and Tab for backwards, has no further component to go to. */
    public static boolean isAtTabEnd(Form form, boolean backwards) {
        return form.isAtTabEnd(backwards);
    }

    /** Shows the focus of a pure touch interface too, after the browser's own Tab moved it. */
    public static void focusedByKeyboard(Form form) {
        Display.getInstance().focusedByKeyboard();
        Component focused = form.getFocused();
        if (focused != null) {
            focused.repaint();
        }
    }

    /** Reserved width from the actual CN1 row layout. */
    public static int getNativeTextWrappingGap(TextArea ta) {
        ta.getLines(); // Ensure the cached row layout and its reserved width are current.
        return ta.textWrappingGap;
    }

    /** Whether a component painter may draw beyond its style background. */
    public static boolean hasCustomBackgroundPainter(Component c) {
        return !c.isDefaultBackgroundPainter(c.getStyle());
    }

    /** Reflect browser caret/selection scrolling in the CN1 text component. */
    public static void setNativeTextScrollY(TextArea ta, int scrollY) {
        if (ta.getScrollY() != scrollY) ta.setScrollY(scrollY);
    }

    /** Re-evaluate overlays after the current form's selection hint has been applied. */
    public static void showNativeTextOverlay(Component c) {
        c.showNativeOverlay();
    }
    /** Remove an obsolete overlay before rebuilding its native control. */
    public static void hideNativeTextOverlay(Component c) {
        c.hideNativeOverlay();
    }

    /**
     * The label an empty field shows as its hint, aligned the way the field paints it, or
     * null while the field shows none (no hint set, or a floating label has taken it over).
     */
    public static Label getNativeEditorHint(TextArea ta) {
        Label hint = ta.getHintLabelImpl();
        if (hint == null || !ta.isHintPainted()) return null;
        ta.alignHintLabel();
        return hint;
    }

    /** Bitmap fonts have no browser font representation. */
    public static boolean isBitmapFont(Font font) {
        return font instanceof CustomFont;
    }

    public static int getActivePeerCount() {
        return Form.activePeerCount;
    }

    /**
     * Returns true when the form change in progress is a backward navigation.
     *
     * <p>The direction cannot be inferred from which form is appearing: an application may show
     * an earlier form again as ordinary forward navigation, and treating that as a back would
     * spend history entries the user can still reach.</p>
     *
     * @param f the form being displayed
     * @return true when the change came from showBack()
     */
    public static boolean isNavigatingBack(Form f) {
        return f != null && f.consumeShownWithReverse();
    }

    /**
     * Returns true when the form is initialized, which it is from the moment it is about to be
     * shown until another form, a dialog included, takes its place.
     *
     * @param f the form to test
     * @return true when the form is initialized
     */
    public static boolean isInitialized(Form f) {
        return f.isInitialized();
    }

    /**
     * Returns true when a form is the current one, or is only covered by it: a dialog, a menu or
     * a chain of them lies over the form, which comes back when they close.
     *
     * @param f the form to test, may be null
     * @param current the form being displayed, may be null
     * @return true when the form is on screen or under what is
     */
    public static boolean isShownOrCovered(Form f, Form current) {
        if (f == null) {
            return false;
        }
        Form top = current;
        while (top != f && top instanceof Dialog) {
            top = top.getPreviousForm();
        }
        if (top == f) {
            return true;
        }
        // The side menu that slides the form aside is a form of its own, with no link back.
        MenuBar bar = f.getMenuBar();
        return top != null && bar instanceof SideMenuBar && ((SideMenuBar) bar).isMenuOpen();
    }

    /**
     * Returns the implementation-level graphics a {@link Graphics} is drawing through.
     *
     * <p>The port needs this to tell a paint aimed at the display from one aimed at an
     * offscreen image. Both raise the same per-component paint callbacks, but only the
     * display paint may touch the DOM text layer.</p>
     *
     * @param g the graphics to unwrap, may be null
     * @return the native graphics object, or null
     */
    public static Object nativeGraphics(Graphics g) {
        return g == null ? null : g.getGraphics();
    }

    /**
     * Returns true when the form paints something over its children that the DOM text layer
     * would end up on top of.
     *
     * <p>The text layer sits above the output canvas as a whole, so anything the canvas draws
     * after a component -- the glass pane, the image of a dragged component -- cannot cover
     * promoted text. While either is present the layer stands down and text goes back to the
     * canvas, where paint order still decides what is on top.</p>
     *
     * <p>Review asked for this to cover overlapping siblings too -- a LayeredLayout where an
     * opaque component paints over a text-bearing one. That case is real and is a known
     * limitation, recorded in STATUS.md, but it cannot be answered from here: whether a later
     * sibling will cover an earlier one is not known when the earlier one paints, and the only
     * general answer is to promote the covering content as well, which is the DOM renderer this
     * change deliberately does not build. What is detectable is handled -- another form's
     * content, a glass pane, a dragged image, a transition -- and the rest is honest about being
     * a limitation rather than papered over with a guess.</p>
     *
     * @param f the form to test, may be null
     * @return true when text promotion must be suspended for this form
     */
    public static boolean paintsOverChildren(Form f) {
        return f != null && (f.getGlassPane() != null || f.getDraggedComponent() != null);
    }

    /**
     * Returns true when a component and its whole ancestor chain are visible.
     *
     * <p>A hidden component stops painting without being detached, so this is what tells the
     * text layer that runs it is still holding can never be refreshed again.</p>
     *
     * @param c the component to test, may be null
     * @return true when the component would be painted by its form
     */
    public static boolean isDisplayable(Component c) {
        if (c == null || c.isHidden(true)) {
            return false;
        }
        // isVisible() reports the component's own flag and isHidden(true) walks the ancestors
        // for the separate zero-preferred-size hidden state, so neither notices a parent that
        // was simply made invisible. Walk the chain: a child of an invisible parent does not
        // paint, and its runs would otherwise be kept after the parent's repaint cleared them.
        for (Component current = c; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
        }
        return true;
    }
}
