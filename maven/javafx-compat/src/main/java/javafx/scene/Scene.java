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
package javafx.scene;

import java.util.ArrayList;
import java.util.List;

import com.codename1.fxcompat.runtime.EventHandlerManager;
import com.codename1.fxcompat.runtime.SceneHost;
import com.codename1.fxcompat.runtime.Mnemonics;
import com.codename1.fxcompat.runtime.SceneInput;
import com.codename1.fxcompat.runtime.StyleEngine;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ObjectPropertyBase;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;
import javafx.event.Event;
import javafx.event.EventDispatchChain;
import javafx.event.EventHandler;
import javafx.event.EventTarget;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.SwipeEvent;
import javafx.scene.input.TouchEvent;
import javafx.scene.input.TouchPoint;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.stage.Window;

/// The content of a window: a tree of nodes below one root.
///
/// The scene fills the Codename One form, dialog or desktop window that
/// shows its stage. A resizable root takes the size of the scene; layout
/// runs before a frame whenever something asked for it.
///
/// #### Input
///
/// Pointer and key callbacks of the host become JavaFX events here. A
/// mouse event goes to the deepest visible node under the pointer that is
/// not mouse transparent; between a press and its release every event
/// goes to the node that was pressed. A node that is disabled, or below a
/// disabled node, takes the pointer but receives nothing. A key event
/// goes to the focus owner, or to the scene when there is none. Tab and
/// Shift+Tab move the focus through the focus traversable nodes in
/// document order, unless a handler consumed the key. A secondary button
/// release, and a long press on a touch screen, also ask for a context
/// menu.
///
/// The camera, depth buffer, anti-aliasing, mnemonics, accelerators, drag
/// and drop and snapshots of JavaFX are not part of this layer.
public class Scene implements EventTarget {

    private static final double DRAG_THRESHOLD = 4;
    private static final long MULTI_CLICK_MILLIS = 500;
    private static final double SWIPE_DISTANCE = 40;
    private static final long SWIPE_MILLIS = 600;

    private final ReadOnlyDoubleWrapper width = new ReadOnlyDoubleWrapper(this, "width", 0);
    private final ReadOnlyDoubleWrapper height = new ReadOnlyDoubleWrapper(this, "height", 0);
    private final ReadOnlyObjectWrapper<Window> window = new ReadOnlyObjectWrapper<Window>(this, "window");
    private final ReadOnlyObjectWrapper<Node> focusOwner = new ReadOnlyObjectWrapper<Node>(this, "focusOwner");
    private final ObjectProperty<Paint> fill = new SimpleObjectProperty<Paint>(this, "fill", Color.WHITE);
    private final ObjectProperty<Cursor> cursor = new SimpleObjectProperty<Cursor>(this, "cursor");
    private final ObservableList<String> stylesheets = FXCollections.observableArrayList();
    private final EventHandlerManager events = new EventHandlerManager(this);
    private final double initialWidth;
    private final double initialHeight;
    private ObservableMap<Object, Object> properties;
    private ObservableMap<KeyCombination, Runnable> accelerators;
    private Object userData;
    private SceneHost host;

    private final ArrayList<Node> hovered = new ArrayList<Node>();
    private final ArrayList<Node> pressedNodes = new ArrayList<Node>();
    private EventTarget pressTarget;
    private EventTarget touchTarget;
    private int touchSet;
    private MouseButton pressButton = MouseButton.NONE;
    private double pressX;
    private double pressY;
    private long pressTime;
    private boolean still;
    private boolean dragDetected;
    private long lastClickTime;
    private double lastClickX;
    private double lastClickY;
    private int clickCount;
    private int shownCursor = -1;

    private final ObjectProperty<Parent> root = new ObjectPropertyBase<Parent>() {
        private Parent old;

        /// Validates after the value is stored, as OpenJFX does: its
        /// `Scene.rootProperty()` checks in `invalidated()` too (OpenJFX 23,
        /// `Scene$8`), so a rejected `setRoot` throws and the property keeps
        /// the rejected value there as well. Only the scene's own state --
        /// the old root and its scene -- is left untouched, since every
        /// check comes before it is changed.
        @Override
        protected void invalidated() {
            Parent value = get();
            if (value == old) {
                return;
            }
            if (value == null) {
                throw new NullPointerException("The root of a scene must not be null");
            }
            if (value.getParent() != null) {
                throw new IllegalArgumentException(value + " is already inside a scene graph and cannot be a root");
            }
            if (value.getScene() != null && value.getScene() != Scene.this) {
                throw new IllegalArgumentException(value + " is already the root of another scene");
            }
            if (old != null) {
                old.setSceneInternal(null);
            }
            old = value;
            if (!value.getStyleClass().contains("root")) {
                value.getStyleClass().add(0, "root");
            }
            value.setSceneInternal(Scene.this);
            if (host != null) {
                host.rootChanged();
            }
            value.requestLayout();
            cn1RequestPulse();
        }

        @Override
        public Object getBean() {
            return Scene.this;
        }

        @Override
        public String getName() {
            return "root";
        }
    };

    /// Creates a scene that takes its size from its root, or from the
    /// screen where a window cannot be sized.
    public Scene(Parent root) {
        this(root, -1, -1, Color.WHITE);
    }

    /// Creates a scene of a size, in logical pixels.
    public Scene(Parent root, double width, double height) {
        this(root, width, height, Color.WHITE);
    }

    /// Creates a scene with a background.
    public Scene(Parent root, Paint fill) {
        this(root, -1, -1, fill);
    }

    /// Creates a scene of a size with a background.
    public Scene(Parent root, double width, double height, Paint fill) {
        this.initialWidth = width;
        this.initialHeight = height;
        this.fill.set(fill);
        stylesheets.addListener(new ListChangeListener<String>() {
            @Override
            public void onChanged(Change<? extends String> change) {
                StyleEngine.getInstance().stylesheetsChanged(Scene.this);
            }
        });
        if (width >= 0) {
            this.width.set(width);
        }
        if (height >= 0) {
            this.height.set(height);
        }
        setRoot(root);
    }

    // ---------------------------------------------------------- content

    /// Returns the root of the scene graph.
    public final Parent getRoot() {
        return root.get();
    }

    /// Replaces the root of the scene graph.
    public final void setRoot(Parent value) {
        root.set(value);
    }

    /// The root of the scene graph.
    public final ObjectProperty<Parent> rootProperty() {
        return root;
    }

    /// Returns the width of the scene.
    public final double getWidth() {
        return width.get();
    }

    /// The width of the scene.
    public final ReadOnlyDoubleProperty widthProperty() {
        return width.getReadOnlyProperty();
    }

    /// Returns the height of the scene.
    public final double getHeight() {
        return height.get();
    }

    /// The height of the scene.
    public final ReadOnlyDoubleProperty heightProperty() {
        return height.getReadOnlyProperty();
    }

    /// Returns the x of the scene in its window; always 0.
    public final double getX() {
        return 0;
    }

    /// Returns the y of the scene in its window; always 0.
    public final double getY() {
        return 0;
    }

    /// Returns the paint behind the root.
    public final Paint getFill() {
        return fill.get();
    }

    /// Sets the paint behind the root.
    public final void setFill(Paint value) {
        fill.set(value);
        if (host != null) {
            host.rootChanged();
        }
    }

    /// The paint behind the root.
    public final ObjectProperty<Paint> fillProperty() {
        return fill;
    }

    /// Returns the window showing this scene, or `null`.
    public final Window getWindow() {
        return window.get();
    }

    /// The window showing this scene.
    public final ReadOnlyObjectProperty<Window> windowProperty() {
        return window.getReadOnlyProperty();
    }

    /// Returns the cursor of the scene, used where no node sets one.
    public final Cursor getCursor() {
        return cursor.get();
    }

    /// Sets the cursor of the scene.
    public final void setCursor(Cursor value) {
        cursor.set(value);
    }

    /// The cursor of the scene.
    public final ObjectProperty<Cursor> cursorProperty() {
        return cursor;
    }

    /// Returns the style sheet locations of this scene. The list is
    /// passed to the installed style engine; without one it has no effect.
    public final ObservableList<String> getStylesheets() {
        return stylesheets;
    }

    /// Returns the first node a selector matches, or `null`; see
    /// `Node.lookup`.
    public Node lookup(String selector) {
        Parent r = getRoot();
        return r == null ? null : r.lookup(selector);
    }

    /// Returns the application's own object attached to this scene.
    public Object getUserData() {
        return userData;
    }

    /// Attaches an object of the application to this scene.
    public void setUserData(Object value) {
        userData = value;
    }

    /// Returns a map for the application's own values on this scene.
    public final ObservableMap<Object, Object> getProperties() {
        if (properties == null) {
            properties = FXCollections.observableHashMap();
        }
        return properties;
    }

    /// Returns the key combinations of this scene and what each runs. One
    /// is run when a hardware keyboard sends the combination and nothing
    /// in the scene consumed the key press. The accelerators of the items
    /// of a `MenuBar` in the scene are not listed here; they are found in
    /// the menus when a key is pressed, after the ones of this map.
    public ObservableMap<KeyCombination, Runnable> getAccelerators() {
        if (accelerators == null) {
            accelerators = FXCollections.observableHashMap();
        }
        return accelerators;
    }

    private ButtonBase keyArmed;

    private boolean runAccelerator(KeyEvent event) {
        if (accelerators != null && !accelerators.isEmpty()) {
            ArrayList<KeyCombination> keys = new ArrayList<KeyCombination>(accelerators.keySet());
            for (int i = 0; i < keys.size(); i++) {
                KeyCombination key = keys.get(i);
                Runnable run = key == null ? null : accelerators.get(key);
                if (run != null && key.match(event)) {
                    run.run();
                    return true;
                }
            }
        }
        Parent top = getRoot();
        return top != null && runMenuAccelerator(top, event);
    }

    private static boolean runMenuAccelerator(Node node, KeyEvent event) {
        if (!node.isVisible() || node.isDisabled()) {
            return false;
        }
        if (node instanceof MenuBar) {
            List<Menu> menus = ((MenuBar) node).getMenus();
            for (int i = 0; i < menus.size(); i++) {
                if (runItemAccelerator(menus.get(i), event)) {
                    return true;
                }
            }
            return false;
        }
        if (node instanceof Parent) {
            List<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int i = 0; i < children.size(); i++) {
                if (runMenuAccelerator(children.get(i), event)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean runItemAccelerator(MenuItem item, KeyEvent event) {
        if (item == null || item.isDisable() || !item.isVisible()) {
            return false;
        }
        if (item instanceof Menu) {
            List<MenuItem> items = ((Menu) item).getItems();
            for (int i = 0; i < items.size(); i++) {
                if (runItemAccelerator(items.get(i), event)) {
                    return true;
                }
            }
            return false;
        }
        KeyCombination key = item.getAccelerator();
        if (key != null && key.match(event)) {
            item.fire();
            return true;
        }
        return false;
    }

    /// Returns whether [#getProperties()] holds anything.
    public boolean hasProperties() {
        return properties != null && !properties.isEmpty();
    }

    // ---------------------------------------------------------- hosting

    /// Attaches the scene to what shows it, or detaches it with `null`.
    public final void cn1SetHost(SceneHost value, Window owner) {
        host = value;
        window.set(owner);
        shownCursor = -1;
    }

    /// Returns what shows this scene, or `null`.
    public final SceneHost cn1Host() {
        return host;
    }

    /// Returns the width asked for when the scene was created, or -1.
    public final double cn1InitialWidth() {
        return initialWidth;
    }

    /// Returns the height asked for when the scene was created, or -1.
    public final double cn1InitialHeight() {
        return initialHeight;
    }

    /// Asks for layout to run before the next frame.
    public final void cn1RequestPulse() {
        if (host != null) {
            host.requestPulse();
        }
    }

    /// Gives the scene a size and lays out the scene graph in it.
    public final void cn1Layout(double sceneWidth, double sceneHeight) {
        width.set(sceneWidth);
        height.set(sceneHeight);
        Parent r = getRoot();
        if (r == null) {
            return;
        }
        if (r.isResizable()) {
            r.resize(sceneWidth, sceneHeight);
        } else {
            r.autosize();
        }
        // A pass can change the bounds of a group, which the parent of the
        // group then has to place again.
        for (int pass = 0; pass < 4; pass++) {
            r.layout();
            if (!r.isNeedsLayout()) {
                break;
            }
        }
    }

    final void cn1NodeLeft(Node node) {
        if (focusOwner.get() == node) {
            node.cn1SetFocused(false);
            focusOwner.set(null);
        }
        if (hovered.remove(node)) {
            node.cn1SetHover(false);
        }
        if (pressedNodes.remove(node)) {
            node.cn1SetPressed(false);
        }
        if (pressTarget == node) {
            pressTarget = null;
        }
    }

    // ------------------------------------------------------------ focus

    /// Returns the node with the keyboard focus, or `null`.
    public final Node getFocusOwner() {
        return focusOwner.get();
    }

    /// The node with the keyboard focus.
    public final ReadOnlyObjectProperty<Node> focusOwnerProperty() {
        return focusOwner.getReadOnlyProperty();
    }

    /// Moves the focus to a node of this scene, or to nothing with
    /// `null`. With `moveNative` the node is also told to take the native
    /// focus; a control that already has it passes `false`.
    public final void cn1SetFocusOwner(Node node, boolean moveNative) {
        Node old = focusOwner.get();
        if (old == node) {
            return;
        }
        if (old != null) {
            old.cn1SetFocused(false);
        }
        focusOwner.set(node);
        if (node != null) {
            node.cn1SetFocused(true);
            if (moveNative) {
                node.cn1FocusRequested();
            }
        }
    }

    /// Settles the focus of a scene a window has just shown. `chosen` is
    /// the node the application gave the focus before the window opened,
    /// or `null`: it keeps it, whatever the form focused as it came up,
    /// and its widget now exists to be told. With no choice made the
    /// first node that takes the focus gets it: what JavaFX does, and
    /// what makes Space, Enter and the arrow keys mean something in a
    /// window nobody has clicked in yet.
    public final void cn1FocusInitial(Node chosen) {
        if (getRoot() == null) {
            return;
        }
        if (chosen != null && chosen.getScene() == this && chosen.isVisible() && !chosen.isDisabled()) {
            if (focusOwner.get() == chosen) {
                chosen.cn1FocusRequested();
            } else {
                cn1SetFocusOwner(chosen, true);
            }
            return;
        }
        if (focusOwner.get() != null) {
            return;
        }
        ArrayList<Node> order = new ArrayList<Node>();
        collectTraversable(getRoot(), order);
        if (!order.isEmpty()) {
            cn1SetFocusOwner(order.get(0), true);
        }
    }

    private void collectTraversable(Node n, ArrayList<Node> into) {
        if (!n.isVisible() || n.isDisabled()) {
            return;
        }
        if (n.isFocusTraversable()) {
            into.add(n);
        }
        if (n instanceof Parent) {
            ObservableList<Node> children = ((Parent) n).getChildrenUnmodifiable();
            for (int i = 0; i < children.size(); i++) {
                collectTraversable(children.get(i), into);
            }
        }
    }

    private void traverse(boolean backward) {
        ArrayList<Node> order = new ArrayList<Node>();
        if (getRoot() != null) {
            collectTraversable(getRoot(), order);
        }
        if (order.isEmpty()) {
            return;
        }
        int at = order.indexOf(focusOwner.get());
        int next;
        if (at < 0) {
            next = backward ? order.size() - 1 : 0;
        } else {
            next = (at + (backward ? order.size() - 1 : 1)) % order.size();
        }
        cn1SetFocusOwner(order.get(next), true);
    }

    /// Moves the focus from a node to the nearest one that takes it in
    /// the direction of an arrow key, as the arrows do on a button, which
    /// has no use of its own for them. Nearest counts the distance along
    /// the arrow once and the distance across it twice, so a node straight
    /// ahead wins over a closer one off to the side. Answers whether the
    /// key was an arrow.
    private boolean traverseTowards(KeyCode code, Node from) {
        int dx = code == KeyCode.LEFT ? -1 : code == KeyCode.RIGHT ? 1 : 0;
        int dy = code == KeyCode.UP ? -1 : code == KeyCode.DOWN ? 1 : 0;
        if (dx == 0 && dy == 0) {
            return false;
        }
        ArrayList<Node> order = new ArrayList<Node>();
        if (getRoot() != null) {
            collectTraversable(getRoot(), order);
        }
        Bounds here = from.localToScene(from.getBoundsInLocal());
        double hx = (here.getMinX() + here.getMaxX()) / 2;
        double hy = (here.getMinY() + here.getMaxY()) / 2;
        Node best = null;
        double bestCost = 0;
        for (int i = 0; i < order.size(); i++) {
            Node n = order.get(i);
            Bounds b = n == from ? null : n.localToScene(n.getBoundsInLocal());
            if (b == null) {
                continue;
            }
            double ox = (b.getMinX() + b.getMaxX()) / 2 - hx;
            double oy = (b.getMinY() + b.getMaxY()) / 2 - hy;
            double along = dx != 0 ? ox * dx : oy * dy;
            double across = Math.abs(dx != 0 ? oy : ox);
            if (along <= 0 || across > along * 2) {
                continue;
            }
            double cost = along + across * 2;
            if (best == null || cost < bestCost) {
                best = n;
                bestCost = cost;
            }
        }
        if (best != null) {
            cn1SetFocusOwner(best, true);
        }
        return true;
    }

    // ------------------------------------------------------------ input

    private Node pick(double x, double y) {
        Parent r = getRoot();
        return r == null ? null : r.cn1Pick(x, y);
    }

    private static boolean deliverable(EventTarget target) {
        return !(target instanceof Node) || !((Node) target).isDisabled();
    }

    private MouseEvent mouse(EventType<? extends MouseEvent> type, EventTarget target, double x, double y,
            MouseButton button, int clicks, boolean down, boolean popup) {
        boolean primary = down && pressButton == MouseButton.PRIMARY;
        boolean middle = down && pressButton == MouseButton.MIDDLE;
        boolean secondary = down && pressButton == MouseButton.SECONDARY;
        return new MouseEvent(target, target, type, x, y, x, y, button, clicks, SceneInput.shiftDown(),
                SceneInput.controlDown(), SceneInput.altDown(), SceneInput.metaDown(), primary, middle, secondary,
                false, popup, still, new PickResult(target, x, y));
    }

    private void fire(EventTarget target, Event event) {
        if (target != null && deliverable(target)) {
            Event.fireEvent(target, event);
        }
    }

    private static void chain(Node from, ArrayList<Node> into) {
        for (Node n = from; n != null; n = n.getParent()) {
            into.add(n);
        }
    }

    private void updateHover(Node target, double x, double y) {
        ArrayList<Node> now = new ArrayList<Node>();
        chain(target, now);
        for (int i = 0; i < hovered.size(); i++) {
            Node n = hovered.get(i);
            if (!now.contains(n)) {
                n.cn1SetHover(false);
                fire(n, mouse(MouseEvent.MOUSE_EXITED_TARGET, n, x, y, MouseButton.NONE, 0,
                        pressTarget != null, false));
            }
        }
        for (int i = now.size() - 1; i >= 0; i--) {
            Node n = now.get(i);
            if (!hovered.contains(n)) {
                if (!n.isDisabled()) {
                    n.cn1SetHover(true);
                }
                fire(n, mouse(MouseEvent.MOUSE_ENTERED_TARGET, n, x, y, MouseButton.NONE, 0,
                        pressTarget != null, false));
            }
        }
        hovered.clear();
        hovered.addAll(now);
        Cursor wanted = null;
        for (int i = 0; i < now.size() && wanted == null; i++) {
            wanted = now.get(i).getCursor();
        }
        if (wanted == null) {
            wanted = getCursor();
        }
        int code = wanted == null ? Cursor.DEFAULT.cn1Code() : wanted.cn1Code();
        if (code != shownCursor && host != null) {
            shownCursor = code;
            host.showCursor(code);
        }
    }

    /// Takes the pressed look off the nodes under a press, for a scroller
    /// that has taken a drag: on a touch screen that drag is a scroll, not
    /// a press of the row it began on.
    public final void cn1CancelPress() {
        clearPressed();
    }

    private void clearPressed() {
        for (int i = 0; i < pressedNodes.size(); i++) {
            pressedNodes.get(i).cn1SetPressed(false);
        }
        pressedNodes.clear();
    }

    private static EventTarget commonAncestor(EventTarget a, EventTarget b) {
        if (!(a instanceof Node) || !(b instanceof Node)) {
            return a == b ? a : null;
        }
        ArrayList<Node> up = new ArrayList<Node>();
        chain((Node) a, up);
        for (Node n = (Node) b; n != null; n = n.getParent()) {
            if (up.contains(n)) {
                return n;
            }
        }
        return null;
    }

    /// Feeds one pointer event into the scene, at scene coordinates. The
    /// kind is `MOUSE_PRESSED`, `MOUSE_DRAGGED`, `MOUSE_RELEASED` or
    /// `MOUSE_MOVED`. Answers whether a filter consumed what was fired.
    public final boolean cn1Pointer(EventType<MouseEvent> kind, double x, double y, MouseButton button) {
        EventHandlerManager.resetConsumedByFilter();
        Node under = pick(x, y);
        EventTarget target = under == null ? this : under;
        if (SceneInput.touchInput()) {
            touch(kind, target, x, y);
        }
        if (kind == MouseEvent.MOUSE_PRESSED) {
            updateHover(under, x, y);
            pressTarget = target;
            pressButton = button == null || button == MouseButton.NONE ? MouseButton.PRIMARY : button;
            pressX = x;
            pressY = y;
            pressTime = System.currentTimeMillis();
            still = true;
            dragDetected = false;
            if (under != null && !under.isDisabled()) {
                chain(under, pressedNodes);
                for (int i = 0; i < pressedNodes.size(); i++) {
                    pressedNodes.get(i).cn1SetPressed(true);
                }
                for (Node n = under; n != null; n = n.getParent()) {
                    if (n.isFocusTraversable()) {
                        n.requestFocus();
                        break;
                    }
                }
            }
            fire(target, mouse(MouseEvent.MOUSE_PRESSED, target, x, y, pressButton, nextClickCount(x, y), true,
                    false));
        } else if (kind == MouseEvent.MOUSE_DRAGGED) {
            if (pressTarget == null) {
                return false;
            }
            if (still && (Math.abs(x - pressX) > DRAG_THRESHOLD || Math.abs(y - pressY) > DRAG_THRESHOLD)) {
                still = false;
            }
            fire(pressTarget, mouse(MouseEvent.MOUSE_DRAGGED, pressTarget, x, y, pressButton, 0, true, false));
            if (!still && !dragDetected) {
                dragDetected = true;
                fire(pressTarget, mouse(MouseEvent.DRAG_DETECTED, pressTarget, x, y, pressButton, 0, true, false));
            }
        } else if (kind == MouseEvent.MOUSE_RELEASED) {
            if (pressTarget == null) {
                return false;
            }
            EventTarget pressedOn = pressTarget;
            MouseButton b = pressButton;
            boolean popup = b == MouseButton.SECONDARY;
            pressTarget = null;
            clearPressed();
            fire(pressedOn, mouse(MouseEvent.MOUSE_RELEASED, pressedOn, x, y, b, clickCount, false, popup));
            boolean filtered = EventHandlerManager.wasConsumedByFilter();
            EventTarget clicked = commonAncestor(pressedOn, target); // NOPMD StaleAfterCallback - where the press was, whatever came since
            if (clicked != null) {
                fire(clicked, mouse(MouseEvent.MOUSE_CLICKED, clicked, x, y, b, clickCount, false, false));
            }
            if (popup) {
                fire(target, new ContextMenuEvent(target, target, ContextMenuEvent.CONTEXT_MENU_REQUESTED, x, y, x,
                        y, false, new PickResult(target, x, y)));
            }
            // A swipe is a gesture of a finger. A mouse dragged across a JavaFX scene
            // is a drag and nothing else, and an application that moves on a swipe
            // stays where it is under a mouse, as it does on a desktop.
            EventType<SwipeEvent> swipe = b == MouseButton.PRIMARY && SceneInput.touchInput()
                    ? swipe(x - pressX, y - pressY) : null;
            if (swipe != null) {
                fire(pressedOn, new SwipeEvent(pressedOn, pressedOn, swipe, pressX, pressY, pressX, pressY,
                        SceneInput.shiftDown(), SceneInput.controlDown(), SceneInput.altDown(),
                        SceneInput.metaDown(), true, 1, new PickResult(pressedOn, pressX, pressY)));
            }
            pressButton = MouseButton.NONE;
            updateHover(under, x, y);
            return filtered;
        } else {
            updateHover(under, x, y);
            fire(target, mouse(MouseEvent.MOUSE_MOVED, target, x, y, MouseButton.NONE, 0, false, false));
        }
        return EventHandlerManager.wasConsumedByFilter();
    }

    /// The touch a pointer event of a touch screen is, fired ahead of the
    /// mouse event JavaFX makes of the same finger. There is one touch
    /// point: Codename One hands the scene one pointer. Every event of a
    /// touch goes to what the finger came down on, as in JavaFX, and the
    /// events of one touch share an event set of one event each.
    private void touch(EventType<MouseEvent> kind, EventTarget under, double x, double y) {
        EventType<TouchEvent> type;
        TouchPoint.State state;
        if (kind == MouseEvent.MOUSE_PRESSED) {
            touchTarget = under;
            type = TouchEvent.TOUCH_PRESSED;
            state = TouchPoint.State.PRESSED;
        } else if (touchTarget == null) {
            return;
        } else if (kind == MouseEvent.MOUSE_DRAGGED) {
            type = TouchEvent.TOUCH_MOVED;
            state = TouchPoint.State.MOVED;
        } else if (kind == MouseEvent.MOUSE_RELEASED) {
            type = TouchEvent.TOUCH_RELEASED;
            state = TouchPoint.State.RELEASED;
        } else {
            return;
        }
        EventTarget to = touchTarget;
        if (kind == MouseEvent.MOUSE_RELEASED) {
            touchTarget = null;
        }
        touchSet++;
        TouchPoint point = new TouchPoint(1, state, x, y, x, y, to, new PickResult(under, x, y));
        ArrayList<TouchPoint> points = new ArrayList<TouchPoint>();
        points.add(point);
        fire(to, new TouchEvent(to, to, type, point, points, touchSet, SceneInput.shiftDown(),
                SceneInput.controlDown(), SceneInput.altDown(), SceneInput.metaDown()));
    }

    /// The swipe a finished press amounts to: far enough, quick enough
    /// and at least twice as long along one axis as along the other.
    private EventType<SwipeEvent> swipe(double dx, double dy) {
        double ax = Math.abs(dx);
        double ay = Math.abs(dy);
        if (Math.max(ax, ay) < SWIPE_DISTANCE || System.currentTimeMillis() - pressTime > SWIPE_MILLIS) {
            return null;
        }
        if (ax >= ay * 2) {
            return dx < 0 ? SwipeEvent.SWIPE_LEFT : SwipeEvent.SWIPE_RIGHT;
        } else if (ay >= ax * 2) {
            return dy < 0 ? SwipeEvent.SWIPE_UP : SwipeEvent.SWIPE_DOWN;
        }
        return null;
    }

    private int nextClickCount(double x, double y) {
        long now = System.currentTimeMillis();
        if (now - lastClickTime <= MULTI_CLICK_MILLIS && Math.abs(x - lastClickX) <= DRAG_THRESHOLD
                && Math.abs(y - lastClickY) <= DRAG_THRESHOLD) {
            clickCount++;
        } else {
            clickCount = 1;
        }
        lastClickTime = now;
        lastClickX = x;
        lastClickY = y;
        return clickCount;
    }

    /// The pointer left the scene: nothing is hovered any more.
    public final void cn1PointerExited() {
        updateHover(null, -1, -1);
    }

    /// Asks for a context menu at scene coordinates, as a long press
    /// does. Answers whether a filter consumed the request.
    public final boolean cn1ContextMenu(double x, double y) {
        EventHandlerManager.resetConsumedByFilter();
        Node under = pick(x, y);
        EventTarget target = under == null ? this : under;
        fire(target, new ContextMenuEvent(target, target, ContextMenuEvent.CONTEXT_MENU_REQUESTED, x, y, x, y, false,
                new PickResult(target, x, y)));
        return EventHandlerManager.wasConsumedByFilter();
    }

    /// Feeds a turn of the wheel into the scene. Answers whether a filter
    /// consumed it.
    public final boolean cn1Wheel(double x, double y, double deltaX, double deltaY) {
        EventHandlerManager.resetConsumedByFilter();
        Node under = pick(x, y);
        EventTarget target = under == null ? this : under;
        fire(target, new ScrollEvent(target, target, ScrollEvent.SCROLL, x, y, x, y, SceneInput.shiftDown(),
                SceneInput.controlDown(), SceneInput.altDown(), SceneInput.metaDown(), false, false, deltaX, deltaY,
                deltaX, deltaY, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, new PickResult(target, x, y)));
        return EventHandlerManager.wasConsumedByFilter();
    }

    /// Feeds a key event into the scene: `KEY_PRESSED`, `KEY_RELEASED` or
    /// `KEY_TYPED`. Answers whether a filter consumed it.
    public final boolean cn1Key(EventType<KeyEvent> kind, KeyCode code, String text) {
        EventHandlerManager.resetConsumedByFilter();
        Node owner = focusOwner.get();
        EventTarget target = owner == null ? this : owner;
        KeyEvent event = new KeyEvent(target, target, kind, text, text, code, SceneInput.shiftDown(),
                SceneInput.controlDown(), SceneInput.altDown(), SceneInput.metaDown());
        final boolean[] handled = new boolean[1];
        if (deliverable(target)) {
            handled[0] = cn1FireAndReport(target, event);
        }
        if (!handled[0] && kind != KeyEvent.KEY_TYPED && pressFocused(kind, code, owner)) {
            return true;
        }
        if (kind == KeyEvent.KEY_PRESSED && !handled[0] && SceneInput.altDown() && code != null
                && (code.isLetterKey() || code.isDigitKey()) && code.getName().length() == 1
                && mnemonic(getRoot(), Mnemonics.upper(code.getName().charAt(0)))) {
            return EventHandlerManager.wasConsumedByFilter();
        }
        if (kind == KeyEvent.KEY_PRESSED && !handled[0] && runAccelerator(event)) {
            return EventHandlerManager.wasConsumedByFilter();
        }
        if (kind == KeyEvent.KEY_PRESSED && !handled[0] && fireStanding(code, owner)) {
            return true;
        }
        if (kind == KeyEvent.KEY_PRESSED && code == KeyCode.TAB && !handled[0]) {
            traverse(SceneInput.shiftDown());
        }
        if (kind == KeyEvent.KEY_PRESSED && !handled[0] && owner instanceof ButtonBase && traverseTowards(code, owner)) {
            return true;
        }
        return EventHandlerManager.wasConsumedByFilter();
    }

    /// What Space and Enter do to the button with the focus: the press
    /// arms it and the release fires it, as a press and a release of the
    /// pointer over it do. The scene does this itself, and answers that
    /// the key is spoken for, because the native component of the button
    /// is told about a key only by a port that knows it has the focus,
    /// and would then act a second time.
    private boolean pressFocused(EventType<KeyEvent> kind, KeyCode code, Node owner) {
        if ((code != KeyCode.ENTER && code != KeyCode.SPACE) || !(owner instanceof ButtonBase)
                || owner.isDisabled()) {
            return false;
        }
        ButtonBase button = (ButtonBase) owner;
        if (kind == KeyEvent.KEY_PRESSED) {
            keyArmed = button;
            button.arm();
        } else if (keyArmed == button) {
            keyArmed = null;
            if (button.isArmed()) {
                button.disarm();
                button.fire();
            }
        }
        return true;
    }

    /// Enter fires the default button of the scene and Escape its cancel
    /// button, when nothing nearer the focus wanted the key. A text
    /// control keeps Enter: it reports its own action.
    private boolean fireStanding(KeyCode code, Node owner) {
        boolean enter = code == KeyCode.ENTER && !(owner instanceof TextInputControl);
        if (!enter && code != KeyCode.ESCAPE) {
            return false;
        }
        Button standing = standing(getRoot(), enter);
        if (standing == null) {
            return false;
        }
        standing.fire();
        return true;
    }

    private static Button standing(Node node, boolean isDefault) {
        if (node == null || !node.isVisible() || node.isDisabled()) {
            return null;
        }
        if (node instanceof Button) {
            Button b = (Button) node;
            return (isDefault ? b.isDefaultButton() : b.isCancelButton()) ? b : null;
        }
        if (node instanceof Parent) {
            List<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int i = 0; i < children.size(); i++) {
                Button found = standing(children.get(i), isDefault);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /// Acts on the first control under a node that is on screen, enabled
    /// and marks a key as its mnemonic: a button is fired, and a label
    /// that stands for another control hands that control the focus.
    private static boolean mnemonic(Node node, char key) {
        if (node == null || !node.isVisible() || node.isDisabled()) {
            return false;
        }
        if (node instanceof Labeled) {
            Labeled labeled = (Labeled) node;
            if (labeled.isMnemonicParsing() && Mnemonics.key(labeled.getText()) == key) {
                if (labeled instanceof ButtonBase) {
                    ((ButtonBase) labeled).fire();
                    return true;
                }
                if (labeled instanceof Label && ((Label) labeled).getLabelFor() != null) {
                    ((Label) labeled).getLabelFor().requestFocus();
                    return true;
                }
            }
        }
        if (node instanceof Parent) {
            List<Node> children = ((Parent) node).getChildrenUnmodifiable();
            for (int i = 0; i < children.size(); i++) {
                if (mnemonic(children.get(i), key)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Fires an event and answers whether anything consumed it.
    private static boolean cn1FireAndReport(EventTarget target, Event event) {
        EventDispatchChain chain = target.buildEventDispatchChain(
                new com.codename1.fxcompat.runtime.EventDispatchChainImpl());
        return chain.dispatchEvent(event) == null;
    }

    // ----------------------------------------------------------- events

    /// Adds a handler called in the bubbling phase.
    public final <T extends Event> void addEventHandler(EventType<T> eventType,
            EventHandler<? super T> eventHandler) {
        events.addEventHandler(eventType, eventHandler);
    }

    /// Removes a handler.
    public final <T extends Event> void removeEventHandler(EventType<T> eventType,
            EventHandler<? super T> eventHandler) {
        events.removeEventHandler(eventType, eventHandler);
    }

    /// Adds a filter called in the capturing phase.
    public final <T extends Event> void addEventFilter(EventType<T> eventType,
            EventHandler<? super T> eventFilter) {
        events.addEventFilter(eventType, eventFilter);
    }

    /// Removes a filter.
    public final <T extends Event> void removeEventFilter(EventType<T> eventType,
            EventHandler<? super T> eventFilter) {
        events.removeEventFilter(eventType, eventFilter);
    }

    @Override
    public EventDispatchChain buildEventDispatchChain(EventDispatchChain tail) {
        EventDispatchChain chain = tail.prepend(events);
        Window w = getWindow();
        return w == null ? chain : w.buildEventDispatchChain(chain);
    }

    /// Sets the handler of a click anywhere in the scene.
    public final void setOnMouseClicked(EventHandler<? super MouseEvent> value) {
        events.setSlot(MouseEvent.MOUSE_CLICKED, "onMouseClicked", value);
    }

    /// Returns the handler of a click anywhere in the scene.
    public final EventHandler<? super MouseEvent> getOnMouseClicked() {
        return events.getSlot(MouseEvent.MOUSE_CLICKED);
    }

    /// Sets the handler of a button going down.
    public final void setOnMousePressed(EventHandler<? super MouseEvent> value) {
        events.setSlot(MouseEvent.MOUSE_PRESSED, "onMousePressed", value);
    }

    /// Returns the handler of a button going down.
    public final EventHandler<? super MouseEvent> getOnMousePressed() {
        return events.getSlot(MouseEvent.MOUSE_PRESSED);
    }

    /// Sets the handler of a button coming up.
    public final void setOnMouseReleased(EventHandler<? super MouseEvent> value) {
        events.setSlot(MouseEvent.MOUSE_RELEASED, "onMouseReleased", value);
    }

    /// Returns the handler of a button coming up.
    public final EventHandler<? super MouseEvent> getOnMouseReleased() {
        return events.getSlot(MouseEvent.MOUSE_RELEASED);
    }

    /// Sets the handler of the pointer moving with a button down.
    public final void setOnMouseDragged(EventHandler<? super MouseEvent> value) {
        events.setSlot(MouseEvent.MOUSE_DRAGGED, "onMouseDragged", value);
    }

    /// Returns the handler of the pointer moving with a button down.
    public final EventHandler<? super MouseEvent> getOnMouseDragged() {
        return events.getSlot(MouseEvent.MOUSE_DRAGGED);
    }

    /// Sets the handler of the pointer moving with no button down.
    public final void setOnMouseMoved(EventHandler<? super MouseEvent> value) {
        events.setSlot(MouseEvent.MOUSE_MOVED, "onMouseMoved", value);
    }

    /// Returns the handler of the pointer moving with no button down.
    public final EventHandler<? super MouseEvent> getOnMouseMoved() {
        return events.getSlot(MouseEvent.MOUSE_MOVED);
    }

    /// Sets the handler of a key going down.
    public final void setOnKeyPressed(EventHandler<? super KeyEvent> value) {
        events.setSlot(KeyEvent.KEY_PRESSED, "onKeyPressed", value);
    }

    /// Returns the handler of a key going down.
    public final EventHandler<? super KeyEvent> getOnKeyPressed() {
        return events.getSlot(KeyEvent.KEY_PRESSED);
    }

    /// Sets the handler of a key coming up.
    public final void setOnKeyReleased(EventHandler<? super KeyEvent> value) {
        events.setSlot(KeyEvent.KEY_RELEASED, "onKeyReleased", value);
    }

    /// Returns the handler of a key coming up.
    public final EventHandler<? super KeyEvent> getOnKeyReleased() {
        return events.getSlot(KeyEvent.KEY_RELEASED);
    }

    /// Sets the handler of a character being typed.
    public final void setOnKeyTyped(EventHandler<? super KeyEvent> value) {
        events.setSlot(KeyEvent.KEY_TYPED, "onKeyTyped", value);
    }

    /// Returns the handler of a character being typed.
    public final EventHandler<? super KeyEvent> getOnKeyTyped() {
        return events.getSlot(KeyEvent.KEY_TYPED);
    }

    /// Sets the handler of the wheel scrolling.
    public final void setOnScroll(EventHandler<? super ScrollEvent> value) {
        events.setSlot(ScrollEvent.SCROLL, "onScroll", value);
    }

    /// Returns the handler of the wheel scrolling.
    public final EventHandler<? super ScrollEvent> getOnScroll() {
        return events.getSlot(ScrollEvent.SCROLL);
    }

    /// Sets the handler of a context menu being asked for.
    public final void setOnContextMenuRequested(EventHandler<? super ContextMenuEvent> value) {
        events.setSlot(ContextMenuEvent.CONTEXT_MENU_REQUESTED, "onContextMenuRequested", value);
    }

    /// Returns the handler of a context menu being asked for.
    public final EventHandler<? super ContextMenuEvent> getOnContextMenuRequested() {
        return events.getSlot(ContextMenuEvent.CONTEXT_MENU_REQUESTED);
    }
}
