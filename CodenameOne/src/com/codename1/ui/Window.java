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

import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.impl.WindowManager;
import com.codename1.io.Log;
import com.codename1.ui.animations.Animation;
import com.codename1.ui.animations.Transition;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.PointerEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.WindowEvent;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.EventDispatcher;

import java.util.ArrayList;
import java.util.HashMap;

/// A separate native operating system window, with its own Codename One component
/// hierarchy inside it.
///
/// A `Window` is the desktop counterpart of `Form`. The application's main surface
/// stays a `Form` and keeps behaving exactly as it always has; a `Window` is an
/// *additional* top level, rendered into its own native window, with its own focus
/// owner, its own animations and its own dirty region.
///
/// ```java
/// if (Desktop.isSupported()) {
///     Window w = new Window("Inspector", new BorderLayout());
///     w.add(BorderLayout.CENTER, new Label("Hello from a second window"));
///     w.setWindowSize(400, 300);
///     w.show();
/// }
/// ```
///
/// A `Window` is not a `Form`, so `Component#getComponentForm()` returns null for the
/// components inside one. Code that has to work in both places should ask for
/// `Component#getTopLevelContainer()` instead.
///
/// Windows exist only where the platform has a windowing system. Every constructor
/// throws `UnsupportedOperationException` when it does not, so guard with
/// `Desktop#isSupported()`. There is deliberately no silent fallback to showing a
/// `Form`: a window that quietly is not a window produces layout and lifecycle bugs
/// that are far harder to find than an exception on the first line.
public class Window extends Container implements TopLevelContainer {

    /// Closing the window disposes it and releases the native window. The default.
    public static final int DISPOSE_ON_CLOSE = 0;

    /// Closing the window hides it, leaving it able to be shown again.
    public static final int HIDE_ON_CLOSE = 1;

    /// Closing the window does nothing, leaving the application to call
    /// `#dispose()` itself from a close listener.
    public static final int DO_NOTHING_ON_CLOSE = 2;

    /// The window does not block input to any other window.
    public static final int MODALITY_NONE = 0;

    /// The window blocks input to the window that owns it.
    public static final int MODALITY_WINDOW = 1;

    /// The window blocks input to every other window and to the main form.
    public static final int MODALITY_APPLICATION = 2;

    private final int windowId;
    private Object nativePeer;
    private com.codename1.impl.PaintSurface paintSurface;

    /// This window's drag-activation filter. Owned here rather than in a table keyed
    /// by window id on the implementation, so it dies with the window and nothing
    /// caps how many windows can be dragged at once.
    private final com.codename1.impl.PointerDragActivation dragActivation =
            new com.codename1.impl.PointerDragActivation();
    /// Which component the pointer is over, and the scrollbar thumb it lit. Shared with Form
    /// rather than reimplemented: a window that tracked this differently would be a second
    /// definition of what hover means.
    private final HoverTracker hoverTracker = new HoverTracker();

    @Override
    HoverTracker getHoverTracker() {
        return hoverTracker;
    }


    private Graphics windowGraphics;
    /// Set as soon as dispose() begins, so re-entering it is a no-op.
    private boolean disposing;
    /// True while internalPaintImpl is running, so paint() does not repeat the
    /// background it has already drawn. Mirrors the guard Form carries.
    private boolean inInternalPaint;
    /// Published under Display.lock once teardown is complete; showModal waits on it,
    /// and isWindowDisposed() reads it under the same monitor rather than relying on
    /// volatile, so the write is visible to a parked caller on any thread.
    private boolean disposed;
    private boolean nativeVisible;
    /// Set while this window holds a modal blocker, so it is pushed and popped once.
    private boolean modalRegistered;
    /// Set while the platform has the window minimized, which is not the same as
    /// hidden: it is still open, and still modal if it was.
    private boolean iconified;

    /// Mirrors Form's flag of the same name, read from the same property.
    private final boolean revalidateFromRoot =
            "true".equals(CN.getProperty("Form.revalidateFromRoot", "true"));

    /// Held while a caller owns the right to start an animation; see
    /// `#grabAnimationLock()`.
    private boolean animationLock;

    /// Vibration length for a tactile touch, in milliseconds; -1 until read from the
    /// look and feel, the same value `Form` uses so a window feels like the rest of
    /// the application.
    private int tactileTouchDuration = -1;

    private final Container contentPane;
    private Container layeredPane;
    private Container windowLayeredPane;
    private Painter glassPane;

    private ArrayList<Component> componentsAwaitingRelease;
    private Component focused;
    private Component dragged;
    private Component pressedCmp;
    private Object currentPointerPress;
    private int initialPressX;
    private int initialPressY;
    private boolean cyclicFocus = true;

    /// This window's own gesture state.
    ///
    /// Fields, not entries in a table keyed by window id. The table version had to
    /// lease a slot on the first event and hand it back on the last, and every way of
    /// getting that wrong is a real defect: a window disposed mid-press never returned
    /// its slot, and once the fixed number of slots was gone the drag filter silently
    /// switched off for every window. Held here, the state is created with the window
    /// and collected with it, and none of those failures can be expressed.
    private PointerDragHistory dragHistory;
    private boolean dragOccured;
    /// A contact is down in this window and has not been released or dragged yet, and
    /// where it went down. In this window's coordinates, which is why it cannot be a
    /// global: the coordinates of two windows are not comparable.
    private boolean selectionPressed;
    private int selectionPressedX;
    private int selectionPressedY;

    private final AnimationManager animMananger = new AnimationManager(this);
    private final ArrayList<Animation> animatableComponents = new ArrayList<Animation>();
    private final ArrayList<Animation> internalAnimatableComponents = new ArrayList<Animation>();
    private final ArrayList<Container> revalidateQueue = new ArrayList<Container>();
    private final ArrayList<Container> pendingRevalidateQueue = new ArrayList<Container>();

    private UIManager uiManager;
    private int tintColor;
    /// Whether `#tintColor` has been resolved yet. The default comes from the look and
    /// feel, which a window cannot read at construction time -- its `UIManager` may be
    /// set afterwards -- so it is resolved on first use rather than in the constructor.
    private boolean tintColorSet;
    private VirtualInputDevice currentInputDevice;
    private final TextSelection textSelection = new TextSelection(this);
    private boolean enableCursors;

    private HashMap<Integer, ArrayList<ActionListener>> keyListeners;
    private final ArrayList<Command> commands = new ArrayList<Command>();
    private final EventDispatcher commandListeners = new EventDispatcher();
    private final EventDispatcher showListeners = new EventDispatcher();
    private final EventDispatcher sizeChangedListeners = new EventDispatcher();
    private final EventDispatcher closeListeners = new EventDispatcher();
    private final EventDispatcher windowListeners = new EventDispatcher();

    private String pendingTitle = "";
    private boolean documentModified;
    // See Form.documentModifiedReported.
    private boolean documentModifiedReported;
    // Counts the reports, so a command re-added after a later one still takes it.
    private int documentModifiedRevision;
    private int pendingX;
    private int pendingY;
    /// Whether the application chose a position. A negative coordinate is a perfectly
    /// ordinary one -- a monitor to the left of or above the primary display has a
    /// negative origin -- so it cannot double as "no position was asked for", or a
    /// window restored onto such a monitor would be centred on the primary one instead.
    private boolean pendingPositionSet;
    private int pendingWidth = 400;
    private int pendingHeight = 300;
    private boolean decorated = true;
    private boolean resizable = true;
    private boolean alwaysOnTop;
    private boolean fullScreen;
    private boolean utilityWindow;
    private Image windowIcon;
    private Dimension minimumWindowSize;
    private int closeOperation = DISPOSE_ON_CLOSE;
    private int modalityType = MODALITY_NONE;
    private TopLevelContainer ownerWindow;

    /// Windows that named this one as their owner, whether or not they have been shown.
    ///
    /// `Desktop`'s registry holds only windows that have been shown, so an owner asked
    /// which windows it owns could not see a child that was constructed, given an owner
    /// and then disposed of before ever being shown. Disposing the owner left that child
    /// alive against the contract on `#setOwnerWindow(TopLevelContainer)`, and it could
    /// no longer be opened either: `#show()` shows an unshown owner first, and that
    /// owner was disposed.
    private final ArrayList<Window> ownedWindows = new ArrayList<Window>();
    private Monitor currentMonitor;

    /// Creates a window whose content is laid out with a `FlowLayout`.
    public Window() {
        this(null, new FlowLayout());
    }

    /// Creates a window with the given content layout.
    ///
    /// #### Parameters
    ///
    /// - `contentPaneLayout`: the layout for the content pane
    public Window(Layout contentPaneLayout) {
        this(null, contentPaneLayout);
    }

    /// Creates a window with the given title, laid out with a `FlowLayout`.
    ///
    /// #### Parameters
    ///
    /// - `title`: the window title
    public Window(String title) {
        this(title, new FlowLayout());
    }

    /// Creates a window with the given title and content layout.
    ///
    /// #### Parameters
    ///
    /// - `title`: the window title
    ///
    /// - `contentPaneLayout`: the layout for the content pane
    public Window(String title, Layout contentPaneLayout) {
        super(new BorderLayout());
        // Fail here rather than at show(): a developer who guessed wrong about the
        // platform finds out on the line that constructed the window.
        TopLevelSupport.requireMultiWindow();
        windowId = Desktop.getInstance().nextWindowId();
        setSafeAreaRoot(true);
        // A window is a top level surface, so it takes the styles a theme already
        // defines for one. Naming these "Window" and "WindowContentPane" instead
        // would leave every theme written before desktop windows existed with no
        // entry for them, and an unstyled top level paints nothing at all -- the
        // window would come up as an unpainted rectangle. A theme or an application
        // that wants windows to look different from forms sets its own UIID.
        setUIID("Form");
        setVisible(false);
        contentPane = new Container(contentPaneLayout);
        contentPane.setUIID("ContentPane");
        // The same default a Form's content pane gets. Without it, content taller than
        // the window is simply clipped and unreachable, and identical content moved
        // from a Form to a Window silently stopped scrolling unless the application
        // knew to opt in. A BorderLayout content pane ignores this, as it does on a
        // Form -- setScrollableY forces false for one.
        contentPane.setScrollableY(true);
        // No title area and no toolbar. A window's title is its native chrome, drawn
        // by the platform, so a second one inside the content would be a mobile idiom
        // in a desktop window -- and it would eat content space to duplicate what the
        // title bar already says.
        super.addComponent(BorderLayout.CENTER, contentPane);
        if (title != null) {
            setTitle(title);
        }
        setWidth(pendingWidth);
        setHeight(pendingHeight);
        // Hardcoded for the same reason Form hardcodes it: a top level surface has
        // nothing behind it, so a translucent one shows whatever the raster happened
        // to contain.
        getStyle().setBgTransparency(0xFF);
    }

    // ---- identity -------------------------------------------------------------

    /// Returns the framework assigned id of this window.
    ///
    /// This is the id a port stores at creation and echoes back on every event, so it
    /// is also how a window is looked up from
    /// `Desktop#windowById(int)`.
    ///
    /// #### Returns
    ///
    /// the window id
    public int getWindowId() {
        return windowId;
    }

    Object getNativePeer() {
        return nativePeer;
    }

    com.codename1.impl.PointerDragActivation getDragActivation() {
        return dragActivation;
    }

    com.codename1.impl.PaintSurface getPaintSurface() {
        return paintSurface;
    }

    /// Drops everything queued on this window's surface, if it has one yet. A window
    /// that was never shown has no surface, and callers below can be reached in that
    /// state -- hide() most obviously. The handle-based API this replaced tolerated a
    /// null surface, and dropping that tolerance would turn those into a failure.
    private void clearPaintSurface() {
        if (paintSurface != null) {
            paintSurface.clear();
        }
    }

    Graphics getWindowGraphics() {
        return windowGraphics;
    }

    private static WindowManager manager() {
        return Display.impl.getWindowManager();
    }

    private void requireLive() {
        if (disposing) {
            throw new IllegalStateException("This Window has been disposed");
        }
    }

    // ---- TopLevelContainer ------------------------------------------------------

    /// {@inheritDoc}
    @Override
    public Container asContainer() {
        return this;
    }

    /// {@inheritDoc}
    @Override
    public TopLevelContainer getTopLevelContainer() {
        if (getParent() != null) {
            return super.getTopLevelContainer();
        }
        return this;
    }

    /// {@inheritDoc}
    @Override
    public Container getContentPane() {
        return contentPane;
    }

    /// {@inheritDoc}
    @Override
    public Container getLayeredPane() {
        return getLayeredPane(null, false);
    }

    /// {@inheritDoc}
    @Override
    public Container getLayeredPane(Class c, boolean top) {
        return TopLevelSupport.layeredPane(getLayeredPaneImpl(), c, top);
    }

    /// {@inheritDoc}
    @Override
    public Container getLayeredPane(Class c, int zIndex) {
        return TopLevelSupport.layeredPane(getLayeredPaneImpl(), c, zIndex);
    }

    private Container getLayeredPaneImpl() {
        if (layeredPane == null) {
            layeredPane = new Container(new LayeredLayout());
            Container parent = contentPane.wrapInLayeredPane();
            layeredPane.add(new Container());
            parent.addComponent(layeredPane);
            revalidateWithAnimationSafety();
        }
        return layeredPane;
    }

    /// {@inheritDoc}
    ///
    /// The name mirrors `Form#getFormLayeredPane(java.lang.Class, boolean)` on
    /// purpose: `Sheet`, `InteractionDialog` and `ToastBar` attach through this
    /// method, and renaming it for windows would fork them.
    @Override
    public Container getFormLayeredPane(Class c, boolean top) {
        if (windowLayeredPane == null) {
            windowLayeredPane = new Container(new LayeredLayout()) {
                @Override
                protected void paintBackground(Graphics g) {
                    if (getComponentCount() > 0 && super.isVisible()) {
                        super.setVisible(false);
                        // Clear inInternalPaint across this call so the window paints its
                        // background too. This runs while the window is mid-paint, and
                        // paint() skips the background in that state -- correctly, for the
                        // window's own pass, which has already drawn it. This pass is a
                        // different thing: it is the backdrop for whatever sits in this
                        // pane, so it has to be a whole window, background included.
                        // Without it the children were redrawn straight over the pixels
                        // already on screen. Anything opaque repainted its own background
                        // and hid that, but the title area is transparent, so its text was
                        // composited over the identical text underneath and came out
                        // heavier -- the one visible symptom of a window being drawn twice.
                        boolean wasInInternalPaint = inInternalPaint;
                        inInternalPaint = false;
                        try {
                            Window.this.paint(g);
                        } finally {
                            inInternalPaint = wasInInternalPaint;
                            super.setVisible(true);
                        }
                    }
                }
            };
            windowLayeredPane.setShouldLayout(false);
            super.addComponent(BorderLayout.OVERLAY, windowLayeredPane);
            windowLayeredPane.setWidth(getWidth());
            windowLayeredPane.setHeight(getHeight());
        }
        // The whole window overlay has its layout disabled, exactly as Form's does, so
        // nothing sizes the layers inside it. Form assigns each one the top level's
        // size at creation; without the same here every layer stays at zero and the
        // overlays that attach through this method -- Sheet, InteractionDialog,
        // ToastBar -- have no area to render into. Applied on every call rather than
        // only at creation, so a layer created before a resize is corrected too.
        Container layer = TopLevelSupport.layeredPane(windowLayeredPane, c, top);
        layer.setShouldLayout(false);
        layer.setWidth(getWidth());
        layer.setHeight(getHeight());
        return layer;
    }

    /// {@inheritDoc}
    @Override
    Container getFormLayeredPaneIfExists() {
        return windowLayeredPane;
    }

    /// {@inheritDoc}
    @Override
    Container getLayeredPaneIfExists() {
        return layeredPane;
    }

    /// {@inheritDoc}
    @Override
    public Painter getGlassPane() {
        return glassPane;
    }

    /// {@inheritDoc}
    @Override
    public void setGlassPane(Painter glassPane) {
        this.glassPane = glassPane;
        repaint();
    }

    /// {@inheritDoc}
    @Override
    public String getTitle() {
        return pendingTitle;
    }

    @Override
    public void setTitle(final String title) {
        // Straight to the platform. The window's title is the one the OS draws in its
        // title bar; there is no in-content label to keep in step with it.
        pendingTitle = title;
        onPeer(new Runnable() {
            @Override
            public void run() {
                manager().setTitle(nativePeer, title);
                if (documentModified) {
                    // Again over the title just set: a port that marks the state in the
                    // title (the default) has to mark the new one.
                    manager().setDocumentModified(nativePeer, true, title);
                }
            }
        });
    }

    /// Marks the document this window shows as having unsaved changes, the way the platform
    /// shows it: the dot in the close button on macOS, a leading `*` in the title elsewhere.
    /// `#getTitle()` keeps answering the title as set. Commands that follow the modified
    /// state (the `Command#DESKTOP_ROLE_SAVE` role by default) are enabled while it is set
    /// and disabled once it is cleared, see `Command#setDesktopEnabledWhenModified(boolean)`.
    ///
    /// #### Parameters
    ///
    /// - `modified`: true while the document has unsaved changes
    public void setDocumentModified(final boolean modified) {
        documentModified = modified;
        documentModifiedReported = true;
        documentModifiedRevision++;
        Command.followDocumentModified(commands, modified, this, documentModifiedRevision);
        onPeer(new Runnable() {
            @Override
            public void run() {
                manager().setDocumentModified(nativePeer, modified, pendingTitle);
            }
        });
    }

    /// True while the window's document has unsaved changes, see
    /// `#setDocumentModified(boolean)`.
    ///
    /// #### Returns
    ///
    /// the modified state
    public boolean isDocumentModified() {
        return documentModified;
    }

    /// {@inheritDoc}
    @Override
    public void addCommand(final Command cmd) {
        onEdt(new Runnable() {
            @Override
            public void run() {
                commands.add(cmd);
                publishCommands();
            }
        });
    }

    /// {@inheritDoc}
    @Override
    public void removeCommand(final Command cmd) {
        onEdt(new Runnable() {
            @Override
            public void run() {
                commands.remove(cmd);
                publishCommands();
            }
        });
    }

    /// {@inheritDoc}
    @Override
    public void removeAllCommands() {
        onEdt(new Runnable() {
            @Override
            public void run() {
                commands.clear();
                publishCommands();
            }
        });
    }

    /// Hands the current command list to the port so it can put them wherever this
    /// platform shows a window's commands -- a native menu bar on the window's own
    /// frame, where one exists.
    ///
    /// Without this the list was private bookkeeping: nothing consumed it, so a command
    /// added to a window was never displayed and never activated, while the same call
    /// on a `Form` works. A port with no command surface leaves them undisplayed, and
    /// `#dispatchCommand(Command, ActionEvent)` remains the programmatic path.
    private void publishCommands() {
        if (nativePeer == null) {
            return;
        }
        Command.settleRadioGroups(commands);
        if (documentModifiedReported) {
            Command.applyDocumentModifiedOnPublish(commands, documentModified, this, documentModifiedRevision);
        }
        manager().setCommands(nativePeer,
                commands.toArray(new Command[commands.size()]));
    }

    /// Whether this window still lists `c` among its commands.
    boolean publishesDocumentCommand(Command c) {
        return Command.containsIdentical(commands, c);
    }

    /// The commands this window shows in its native menu, empty while it has no native peer.
    java.util.List<Command> publishedNativeMenuCommands() {
        if (nativePeer == null) {
            return new ArrayList<Command>();
        }
        return commands;
    }

    /// Republishes the commands, so a change in their enabled or checked state reaches the
    /// window's native menu, see `Display#refreshNativeMenu()`.
    void republishNativeMenu() {
        if (nativePeer != null && !commands.isEmpty()) {
            publishCommands();
        }
    }

    /// {@inheritDoc}
    @Override
    public int getCommandCount() {
        return commands.size();
    }

    /// {@inheritDoc}
    @Override
    public Command getCommand(int index) {
        return commands.get(index);
    }

    /// {@inheritDoc}
    @Override
    public void addCommandListener(ActionListener l) {
        commandListeners.addListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void removeCommandListener(ActionListener l) {
        commandListeners.removeListener(l);
    }

    /// Dispatches a command to the listeners registered on this window.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the command that was activated
    ///
    /// - `ev`: the event describing the activation
    /// Notifies this window's command listeners of an activation whose command action
    /// has already run.
    ///
    /// The counterpart of `Form`'s no-recurse dispatch, and needed for the same reason:
    /// a `Button` backed by a `Command` invokes the command itself and then tells its
    /// top level, which must not invoke it again.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the command that was activated
    ///
    /// - `ev`: the event describing the activation
    void dispatchCommandNoRecurse(Command cmd, ActionEvent ev) {
        if (cmd == null || ev.isConsumed()) {
            return;
        }
        commandListeners.fireActionEvent(ev);
    }

    /// Adds a component to the window's own border layout, outside the content pane,
    /// which is where structural furniture such as a permanent side menu belongs. The
    /// counterpart of `Form`'s form-level add.
    ///
    /// #### Parameters
    ///
    /// - `constraints`: the layout constraint
    ///
    /// - `cmp`: the component to add
    @Override
    final void addComponentToTopLevel(Object constraints, Component cmp) {
        super.addComponent(constraints, cmp);
    }

    /// Removes a component previously added with
    /// `#addComponentToTopLevel(Object, Component)`.
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the component to remove
    @Override
    void removeComponentFromTopLevel(Component cmp) {
        super.removeComponent(cmp);
    }

    @Override
    boolean isNativeWindow() {
        return true;
    }

    @Override
    public boolean isTopLevelShowing() {
        return isWindowShowing();
    }

    @Override
    Object topLevelNativePeer() {
        return nativePeer;
    }

    @Override
    void commandActivatedFromList(Command cmd, ActionEvent ev) {
        dispatchCommandNoRecurse(cmd, ev);
    }

    @Override
    void commandActivatedFromComponent(Command cmd, ActionEvent ev) {
        dispatchCommandNoRecurse(cmd, ev);
    }

    /// {@inheritDoc}
    @Override
    boolean isCommandHost() {
        return getParent() == null;
    }

    @Override
    boolean prefersPortraitLayout(boolean deviceBias) {
        return getHeight() >= getWidth();
    }

    @Override
    public void dispatchCommand(Command cmd, ActionEvent ev) {
        cmd.actionPerformed(ev);
        if (!ev.isConsumed()) {
            commandListeners.fireActionEvent(ev);
        }
    }

    // ---- animation ---------------------------------------------------------------

    /// {@inheritDoc}
    @Override
    public AnimationManager getAnimationManager() {
        return animMananger;
    }

    /// {@inheritDoc}
    @Override
    public void registerAnimated(Animation cmp) {
        if (!animatableComponents.contains(cmp)) {
            animatableComponents.add(cmp);
            repaint();
        }
    }

    /// {@inheritDoc}
    @Override
    public void deregisterAnimated(Animation cmp) {
        animatableComponents.remove(cmp);
    }

    /// {@inheritDoc}
    @Override
    void registerAnimatedInternal(Animation cmp) {
        // The component's own flag has to move with the list, exactly as Form does it:
        // deregisterAnimatedInternal returns early when the flag is clear, so leaving
        // it unset makes the removal a no-op and the component stays registered for
        // good. A fading scrollbar is enough to do it, and hasAnimations() then never
        // goes false again -- the event dispatch thread stops being able to sleep.
        if (cmp instanceof Component) {
            Component c = (Component) cmp;
            if (c.internalRegisteredAnimated) {
                return;
            }
            c.internalRegisteredAnimated = true;
        }
        if (!internalAnimatableComponents.contains(cmp)) {
            internalAnimatableComponents.add(cmp);
            repaint();
        }
    }

    /// {@inheritDoc}
    @Override
    void deregisterAnimatedInternal(Animation cmp) {
        if (cmp instanceof Component) {
            Component c = (Component) cmp;
            if (!c.internalRegisteredAnimated) {
                return;
            }
            c.internalRegisteredAnimated = false;
        }
        internalAnimatableComponents.remove(cmp);
    }

    /// {@inheritDoc}
    @Override
    public boolean grabAnimationLock() {
        // A real lock, as Form keeps: whether an animation happens to be running is
        // not the same question as whether this caller now owns the right to start
        // one. Returning isAnimating() inverted the contract -- callers acquired the
        // "lock" precisely when something else was already animating, and failed to
        // acquire it when the window was idle.
        if (animationLock) {
            return false;
        }
        animationLock = true;
        return true;
    }

    /// {@inheritDoc}
    @Override
    public void releaseAnimationLock() {
        // Simply drops the lock. The previous version handed null to
        // flushAnimation, which either invoked it immediately (an NPE on the spot
        // when nothing was animating) or queued it for updateAnimations to invoke
        // later (an NPE on the event dispatch thread when the queue drained).
        animationLock = false;
    }

    boolean hasAnimations() {
        return !animatableComponents.isEmpty()
                || !internalAnimatableComponents.isEmpty()
                || animMananger.isAnimating();
    }

    void repaintAnimations() {
        if (Display.getInstance().isEdt()) {
            loopAnimations(animatableComponents, null);
            // Excluding what the public list already animated, exactly as Form does.
            // A component can sit in both -- an explicitly animated scrollable whose
            // fading scrollbar is also running -- and animating it twice per frame
            // advances its motion at double speed and repeats any side effect.
            loopAnimations(internalAnimatableComponents, animatableComponents);
            animMananger.updateAnimations();
        }
    }

    private void loopAnimations(ArrayList<Animation> v, ArrayList<Animation> notIn) {
        // iterate by index and re-read the size: animate() may deregister itself
        for (int iter = 0; iter < v.size(); iter++) { // NOPMD ForLoopCanBeForeach
            Animation an = v.get(iter);
            if (an != null && (notIn == null || !notIn.contains(an)) && an.animate()) {
                if (an instanceof Component) {
                    Rectangle rect = ((Component) an).getDirtyRegion();
                    if (rect != null) {
                        Dimension d = rect.getSize();
                        ((Component) an).repaint(rect.getX(), rect.getY(), d.getWidth(), d.getHeight());
                    } else {
                        ((Component) an).repaint();
                    }
                } else {
                    repaintAnimation(an);
                }
            }
        }
    }

    private void repaintAnimation(Animation a) {
        if (paintSurface != null) {
            paintSurface.repaint(a);
        }
    }

    // ---- revalidate queue ------------------------------------------------------------

    /// {@inheritDoc}
    @Override
    void revalidateLater(Container cnt) {
        synchronized (pendingRevalidateQueue) {
            for (Container c : pendingRevalidateQueue) {
                if (c == cnt || c.contains(cnt)) { //NOPMD CompareObjectsWithEquals
                    return;
                }
            }
            pendingRevalidateQueue.add(cnt);
        }
        repaint();
    }

    /// {@inheritDoc}
    @Override
    void removeFromRevalidateQueue(Container cnt) {
        synchronized (pendingRevalidateQueue) {
            pendingRevalidateQueue.remove(cnt);
        }
    }

    /// {@inheritDoc}
    @Override
    void flushRevalidateQueue() {
        synchronized (pendingRevalidateQueue) {
            if (pendingRevalidateQueue.isEmpty()) {
                return;
            }
            revalidateQueue.addAll(pendingRevalidateQueue);
            pendingRevalidateQueue.clear();
        }
        int len = revalidateQueue.size();
        for (int i = 0; i < len; i++) {
            revalidateQueue.get(i).revalidateWithAnimationSafetyInternal(false);
        }
        revalidateQueue.clear();
    }

    /// {@inheritDoc}
    @Override
    boolean isRevalidateFromRoot() {
        // The same property Form honours. Hardcoding true ignored an application that
        // had turned it off, so a window revalidated from the root while its forms
        // did not.
        return revalidateFromRoot;
    }

    // ---- focus -----------------------------------------------------------------------

    /// {@inheritDoc}
    @Override
    public Component getFocused() {
        return focused;
    }

    /// {@inheritDoc}
    @Override
    public void setFocused(Component focused) {
        if (this.focused == focused) { //NOPMD CompareObjectsWithEquals
            return;
        }
        Component oldFocus = this.focused;
        this.focused = focused;
        boolean triggerRevalidate = false;
        if (oldFocus != null) {
            triggerRevalidate = changeFocusState(oldFocus, false);
            // No repaint when a revalidate is coming: the window repaints it.
            if (!triggerRevalidate && oldFocus.getParent() != null) {
                oldFocus.repaint();
            }
        }
        // A listener may change focus again from inside the notification, which must
        // not be undone here.
        if (focused != null && this.focused == focused) { //NOPMD CompareObjectsWithEquals
            triggerRevalidate = changeFocusState(focused, true) || triggerRevalidate;
            if (!triggerRevalidate) {
                focused.repaint();
            }
        }
        if (triggerRevalidate) {
            revalidateLater();
        }
    }

    /// Runs the full focus lifecycle for a component, the same way `Form` does.
    ///
    /// Toggling the focus flag and repainting is not enough: the notifications are
    /// what components build their behaviour on. `TextArea.focusGainedInternal()`
    /// enables its input handling there, so without this an arrow key traversed away
    /// from a text field in a window instead of moving the caret inside it.
    ///
    /// Returns true when the selected and unselected styles differ enough to change
    /// the preferred size, so the caller revalidates instead of repainting.
    private boolean changeFocusState(Component cmp, boolean gained) {
        boolean trigger = false;
        Style selected = cmp.getSelectedStyle();
        Style unselected = cmp.getUnselectedStyle();
        // Different selected styling is a good hint the preferred size moves with it.
        if (!selected.getFont().equals(unselected.getFont())
                || selected.getPaddingTop() != unselected.getPaddingTop()
                || selected.getPaddingBottom() != unselected.getPaddingBottom()
                || selected.getPaddingRight(isRTL()) != unselected.getPaddingRight(isRTL())
                || selected.getPaddingLeft(isRTL()) != unselected.getPaddingLeft(isRTL())
                || selected.getMarginTop() != unselected.getMarginTop()
                || selected.getMarginBottom() != unselected.getMarginBottom()
                || selected.getMarginRight(isRTL()) != unselected.getMarginRight(isRTL())
                || selected.getMarginLeft(isRTL()) != unselected.getMarginLeft(isRTL())) {
            trigger = true;
        }
        int prefW = 0;
        int prefH = 0;
        if (trigger) {
            Dimension d = cmp.getPreferredSize();
            prefW = d.getWidth();
            prefH = d.getHeight();
        }

        if (gained) {
            cmp.setFocus(true);
            cmp.fireFocusGained();
        } else {
            cmp.setFocus(false);
            cmp.fireFocusLost();
        }

        // The styles can differ without the preferred size actually moving, so only
        // revalidate when it really did. Form had this test inverted and is fixed to
        // match; getting it wrong drops the revalidate in exactly the case that needs
        // one.
        if (trigger) {
            cmp.setShouldCalcPreferredSize(true);
            Dimension d = cmp.getPreferredSize();
            if (prefW == d.getWidth() && prefH == d.getHeight()) {
                cmp.setShouldCalcPreferredSize(false);
                trigger = false;
            }
        }

        return trigger;
    }

    /// {@inheritDoc}
    @Override
    void setFocusedInternal(Component focused) {
        if (this.focused != null) {
            this.focused.setFocus(false);
        }
        this.focused = focused;
        if (focused != null) {
            focused.setFocus(true);
        }
    }

    /// {@inheritDoc}
    @Override
    void requestFocus(Component cmp) {
        if (cmp.isFocusable() && contains(cmp)) {
            scrollComponentToVisible(cmp);
            setFocused(cmp);
        }
    }

    /// {@inheritDoc}
    @Override
    public boolean isCyclicFocus() {
        return cyclicFocus;
    }

    /// {@inheritDoc}
    @Override
    public void setCyclicFocus(boolean cyclicFocus) {
        this.cyclicFocus = cyclicFocus;
    }

    /// {@inheritDoc}
    @Override
    public boolean isSingleFocusMode() {
        // Computed as Form computes it, rather than hardcoded. Single focus mode
        // changes key handling -- with one focusable there is nothing to traverse to,
        // so the arrow keys belong to the component -- and returning a constant made
        // a one-control window behave differently from the identical Form.
        return countFocusables(getActualPane()) + countFocusables(windowLayeredPane) < 2;
    }

    /// Focusable components in a subtree, used by `#isSingleFocusMode()`.
    private static int countFocusables(Container root) {
        if (root == null) {
            return 0;
        }
        int count = 0;
        int len = root.getComponentCount();
        for (int iter = 0; iter < len; iter++) {
            Component c = root.getComponentAt(iter);
            if (c instanceof Container) {
                count += countFocusables((Container) c);
            }
            if (c.isFocusable()) {
                count++;
            }
            if (count > 1) {
                // Only the "fewer than two" answer matters; stop early.
                return count;
            }
        }
        return count;
    }

    /// {@inheritDoc}
    @Override
    public Form.TabIterator getTabIterator(Component start) {
        return Form.buildTabIterator(this, start);
    }

    /// Horizontal tab, as a port delivers it. Same value `Form` uses; see its note.
    private static final int KEY_TAB = 9;

    /// Escape, likewise.
    private static final int KEY_ESCAPE = 27;

    /// Tab traversal and Escape inside a window, the same two conventions `Form` gained.
    ///
    /// A window needs its own copy rather than inheriting one because it is not a `Form` -- it
    /// extends `Container` -- and because it owns a keyboard scope that a form does not. Both
    /// keys are therefore resolved after `focusWithinKeyScope()`, so an overlay that has claimed
    /// the keyboard keeps it.
    ///
    /// Escape closes the window when its close operation allows, which is what the platform's own
    /// close control does. A window whose close operation is DO_NOTHING_ON_CLOSE ignores it, for
    /// the same reason it ignores the close button.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the code being dispatched
    ///
    /// #### Returns
    ///
    /// true when the window handled the key and dispatch should stop
    private boolean desktopKeyPressed(int keyCode) {
        if (!Display.getInstance().isDesktop()) {
            return false;
        }
        if (keyCode == KEY_TAB) {
            boolean backwards = Display.getInstance().isShiftKeyDown();
            Component at = getFocused();
            if (at != null && at.isEnabled() && at.consumesTab(backwards)) {
                return false;
            }
            return moveFocusByTab(backwards);
        }
        if (keyCode == KEY_ESCAPE) {
            if (getKeyInputScope() != null) {
                // Something inside this window owns the keyboard -- a Dialog put there by
                // showInHostLayer, typically. Escape is then the dialog's to answer, and the
                // window must not act on it: the window-level answer is closeRequested(), which
                // on the default DISPOSE_ON_CLOSE tears down the whole window rather than
                // cancelling the dialog on top of it. The dialog's own scoped back listener
                // never even sees the release, because its host is already gone.
                //
                // Declining here rather than dispatching to the scope, so the key travels the
                // ordinary path and the scope handles it exactly as it would any other back key.
                return false;
            }
            return escapePressed();
        }
        return false;
    }

    /// Moves focus one step along this window's desktop traversal order, wrapping at either end.
    ///
    /// #### Parameters
    ///
    /// - `backwards`: true for Shift-Tab
    boolean moveFocusByTab(boolean backwards) {
        Component from = getFocused();
        Form.TabIterator order = Form.buildDesktopTabIterator(this, from);
        Component next = backwards ? order.getPrevious() : order.getNext();
        if (next == null) {
            java.util.List<Component> all = order.getComponents();
            if (all.isEmpty()) {
                return false;
            }
            next = backwards ? all.get(all.size() - 1) : all.get(0);
        }
        if (next == from) { //NOPMD CompareObjectsWithEquals
            return false;
        }
        setFocused(next);
        next.scrollRectToVisible(0, 0, next.getWidth(), next.getHeight(), next);
        return true;
    }

    /// Escape asks the window to close, which is what its own close control asks. Honours the
    /// close operation, so a window that refuses the close button refuses this too.
    boolean escapePressed() {
        if (getCloseOperation() == DO_NOTHING_ON_CLOSE) {
            return false;
        }
        closeRequested();
        return true;
    }


    /// {@inheritDoc}
    @Override
    public void scrollComponentToVisible(Component c) {
        Container parent = c.getParent();
        while (parent != null) {
            if (parent.isScrollable()) {
                parent.scrollComponentToVisible(c);
                return;
            }
            parent = parent.getParent();
        }
    }

    /// {@inheritDoc}
    @Override
    public void addKeyListener(int keyCode, ActionListener listener) {
        if (keyListeners == null) {
            keyListeners = new HashMap<Integer, ArrayList<ActionListener>>();
        }
        Integer code = Integer.valueOf(keyCode);
        ArrayList<ActionListener> l = keyListeners.get(code);
        if (l == null) {
            l = new ArrayList<ActionListener>();
            keyListeners.put(code, l);
        }
        if (!l.contains(listener)) {
            l.add(listener);
        }
    }

    /// {@inheritDoc}
    @Override
    public void removeKeyListener(int keyCode, ActionListener listener) {
        if (keyListeners == null) {
            return;
        }
        ArrayList<ActionListener> l = keyListeners.get(Integer.valueOf(keyCode));
        if (l != null) {
            l.remove(listener);
        }
    }

    // ---- editing --------------------------------------------------------------------

    /// {@inheritDoc}
    @Override
    public boolean isEditing() {
        Component c = findCurrentlyEditingComponent();
        return c != null && c.isEditing();
    }

    /// {@inheritDoc}
    @Override
    public void stopEditing(Runnable onFinish) {
        Component c = findCurrentlyEditingComponent();
        if (c != null) {
            c.stopEditing(onFinish);
        } else if (onFinish != null) {
            onFinish.run();
        }
    }

    /// {@inheritDoc}
    @Override
    public Component findCurrentlyEditingComponent() {
        return findCurrentlyEditingComponent(this);
    }

    private static Component findCurrentlyEditingComponent(Container root) {
        int len = root.getComponentCount();
        for (int iter = 0; iter < len; iter++) {
            Component c = root.getComponentAt(iter);
            if (c.isEditing()) {
                return c;
            }
            if (c instanceof Container) {
                Component inner = findCurrentlyEditingComponent((Container) c);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    /// {@inheritDoc}
    @Override
    public VirtualInputDevice getCurrentInputDevice() {
        return currentInputDevice;
    }

    /// {@inheritDoc}
    @Override
    public void setCurrentInputDevice(VirtualInputDevice device) throws Exception {
        if (currentInputDevice != null) {
            currentInputDevice.close();
        }
        currentInputDevice = device;
    }

    // ---- theme and metrics -----------------------------------------------------------

    /// {@inheritDoc}
    @Override
    public UIManager getUIManager() {
        return uiManager != null ? uiManager : UIManager.getInstance();
    }

    /// {@inheritDoc}
    @Override
    public void setUIManager(UIManager uiManager) {
        this.uiManager = uiManager;
        refreshTheme(false);
    }

    /// {@inheritDoc}
    ///
    /// Note the window does not paint this itself, unlike `Form`. Its layered pane
    /// repaints the whole window underneath whatever sits in the pane
    /// (`#getFormLayeredPane(java.lang.Class, boolean)`), so a tint applied in
    /// `#paint(Graphics)` would be composited once for the window and once more for
    /// that backdrop, and read visibly darker than the same tint on a form. What
    /// covers the window paints the tint instead, exactly once.
    @Override
    public int getTintColor() {
        if (!tintColorSet) {
            tintColorSet = true;
            tintColor = getUIManager().getLookAndFeel().getDefaultFormTintColor();
        }
        return tintColor;
    }

    /// {@inheritDoc}
    ///
    /// A window caches the tint it took from the look and feel, so a theme change has
    /// to drop it or every later overlay keeps painting the old theme's scrim.
    @Override
    public void refreshTheme(boolean merge) {
        refreshTintFromLaf();
        super.refreshTheme(merge);
    }

    /// Drops the cached tint so the next read picks the new theme's up.
    ///
    /// Unconditional, exactly as `Form#initLaf(UIManager)` is: a form reloads its tint
    /// from the look and feel on every theme change and keeps nothing an application
    /// set, so a window that tried to preserve one behaved differently from the class
    /// it is a sibling of. Preserving it also cannot be done honestly -- the overlays
    /// that borrow the tint (a ComboBox popup, a floating action button's submenu)
    /// save it, set zero and put it back through this same setter, and nothing in the
    /// value tells that restoration apart from a deliberate choice.
    private void refreshTintFromLaf() {
        tintColorSet = false;
    }

    /// {@inheritDoc}
    @Override
    public void setTintColor(int tintColor) {
        this.tintColor = tintColor;
        this.tintColorSet = true;
        repaint();
    }

    /// {@inheritDoc}
    ///
    /// A desktop window has no notch or rounded corner to avoid, so the safe area is
    /// the whole window.
    @Override
    public Rectangle getSafeArea() {
        return new Rectangle(0, 0, getWidth(), getHeight());
    }

    /// {@inheritDoc}
    ///
    /// Always zero: a desktop window has no virtual keyboard overlaying it.
    @Override
    public int getInvisibleAreaUnderVKB() {
        return 0;
    }

    /// {@inheritDoc}
    @Override
    public int getDragRegionStatus(int x, int y) {
        // A decorated window is dragged by its native title bar, and an undecorated one
        // draws whatever chrome it wants inside its own content -- so nothing here is
        // a drag handle by default. This used to answer "draggable" whenever a toolbar
        // was installed, which was the mobile title bar standing in for a title bar the
        // platform already provides.
        return Component.DRAG_REGION_NOT_DRAGGABLE;
    }

    /// {@inheritDoc}
    @Override
    public boolean isEnableCursors() {
        return enableCursors;
    }

    /// {@inheritDoc}
    @Override
    public void setEnableCursors(boolean e) {
        enableCursors = e;
    }

    /// {@inheritDoc}
    @Override
    public TextSelection getTextSelection() {
        return textSelection;
    }

    // ---- native window attributes -------------------------------------------------------

    /// Sets whether the user may resize this window.
    ///
    /// #### Parameters
    ///
    /// - `resizable`: true to allow resizing
    public void setResizable(final boolean resizable) {
        this.resizable = resizable;
        onPeer(new Runnable() {
            @Override
            public void run() {
                manager().setResizable(nativePeer, resizable);
            }
        });
    }

    /// Runs an operation against this window's native peer on the event dispatch
    /// thread, checking the peer is still there when it gets there.
    ///
    /// Every attribute setter needs this. The ports resolve a peer to a slot in a
    /// native table on whatever thread calls them, and a slot is reused once its
    /// window is disposed -- so a setter called from a background thread can land on
    /// whichever window took the slot, or race the teardown freeing it. The field each
    /// setter keeps is assigned on the calling thread, so its getter stays consistent
    /// with what the caller asked for; only the platform call is deferred.
    ///
    /// #### Parameters
    ///
    /// - `op`: the platform call, which may assume a non-null peer
    private void onPeer(final Runnable op) {
        if (nativePeer == null) {
            return;
        }
        if (Display.getInstance().isEdt()) {
            op.run();
            return;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                if (nativePeer != null) {
                    op.run();
                }
            }
        });
    }

    /// Runs `op` on the EDT -- immediately when the caller is already there, queued
    /// otherwise.
    ///
    /// Unlike `#onPeer(Runnable)` this runs whether or not a peer exists yet, because
    /// the command list is meaningful before `#show()`: commands added early are
    /// published when the peer is created.
    ///
    /// The mutation is marshalled along with the publication, not just the
    /// `WindowManager` call, and that is the whole point. Marshalling only the
    /// publication would let two background threads each snapshot the list under a
    /// lock and then reach the EDT in the opposite order, leaving the port holding an
    /// older snapshot than the list it was taken from. Mutating on the EDT and
    /// publishing in the same pass makes the native menu always agree with the list.
    private void onEdt(Runnable op) {
        if (Display.getInstance().isEdt()) {
            op.run();
            return;
        }
        Display.getInstance().callSerially(op);
    }

    /// Runs `op` on the event dispatch thread and waits for it, for the reads that have
    /// to answer the caller rather than being queued: `#getWindowBounds()` and
    /// `#capture()` both go through the `WindowManager`, whose contract is that it is
    /// called on that thread only.
    ///
    /// Runs inline when the caller is already there, and also when there is no
    /// framework running to marshal onto -- with no event dispatch thread there is
    /// nothing to race, and waiting would simply never return.
    private void onEdtAndWait(Runnable op) {
        Display d = Display.getInstance();
        if (!Display.isInitialized() || d.isEdt()) {
            op.run();
            return;
        }
        d.callSeriallyAndWait(op);
    }

    /// Indicates whether the user may resize this window.
    ///
    /// #### Returns
    ///
    /// true if the window is resizable
    public boolean isResizable() {
        return resizable;
    }

    /// Sets whether the platform draws a title bar and border for this window.
    ///
    /// An undecorated window draws no chrome of its own either, and
    /// `#getDragRegionStatus(int, int)` refuses to drag it, so the application has to
    /// supply both. A `Toolbar` is not the way to do that: it is installed through
    /// `Form#setToolbar(Toolbar)` and is bound to a form throughout, so it cannot be
    /// put on a window.
    ///
    /// #### Parameters
    ///
    /// - `decorated`: true for native decorations
    public void setDecorated(final boolean decorated) {
        if (decorated != this.decorated) {
            // the chrome is a different size now; the next content-size request measures it
            lastChromeW = -1;
            lastChromeH = -1;
        }
        this.decorated = decorated;
        onPeer(new Runnable() {
            @Override
            public void run() {
                manager().setDecorated(nativePeer, decorated);
            }
        });
    }

    /// Indicates whether the platform draws this window's chrome.
    ///
    /// #### Returns
    ///
    /// true if the window is natively decorated
    public boolean isDecorated() {
        return decorated;
    }

    /// Keeps this window above the application's other windows.
    ///
    /// #### Parameters
    ///
    /// - `alwaysOnTop`: true to float the window
    public void setAlwaysOnTop(final boolean alwaysOnTop) {
        this.alwaysOnTop = alwaysOnTop;
        if (nativePeer != null) {
            // The field is set above on the calling thread so a getter stays
            // consistent, but the SPI call is marshalled: the ports resolve the peer to
            // a slot on whatever thread calls them, which races an EDT disposal.
            if (Display.getInstance().isEdt()) {
                manager().setAlwaysOnTop(nativePeer, alwaysOnTop);
            } else {
                Display.getInstance().callSerially(new Runnable() {
                    @Override
                    public void run() {
                        if (nativePeer != null) {
                            manager().setAlwaysOnTop(nativePeer, alwaysOnTop);
                        }
                    }
                });
            }
        }
    }

    /// Indicates whether this window floats above the others.
    ///
    /// #### Returns
    ///
    /// true if the window is always on top
    public boolean isAlwaysOnTop() {
        return alwaysOnTop;
    }

    /// Makes this window cover its whole display, above everything else, as a slide show
    /// or a video player does: on the Mac the menu bar and the Dock are hidden while it is
    /// on, and restored when it is turned off or the window is disposed. Unlike
    /// `Display.requestFullScreen()` this neither animates into a separate Space nor
    /// touches the application's other windows, so a second window (a presenter view on
    /// another display) stays where it is.
    ///
    /// A platform with no such mode leaves the window as it is.
    ///
    /// #### Parameters
    ///
    /// - `fullScreen`: true to cover the display
    public void setFullScreen(final boolean fullScreen) {
        this.fullScreen = fullScreen;
        if (nativePeer != null) {
            if (Display.getInstance().isEdt()) {
                manager().setFullScreen(nativePeer, fullScreen);
            } else {
                Display.getInstance().callSerially(new Runnable() {
                    @Override
                    public void run() {
                        if (nativePeer != null) {
                            manager().setFullScreen(nativePeer, fullScreen);
                        }
                    }
                });
            }
        }
    }

    /// Indicates whether this window asked to cover its display.
    ///
    /// #### Returns
    ///
    /// true after `setFullScreen(true)`
    public boolean isFullScreen() {
        return fullScreen;
    }

    /// Marks this window as a palette or tool window, which the platform typically
    /// keeps out of the task bar.
    ///
    /// #### Parameters
    ///
    /// - `utility`: true for a utility window
    public void setUtilityWindow(final boolean utility) {
        this.utilityWindow = utility;
        onPeer(new Runnable() {
            @Override
            public void run() {
                manager().setUtilityWindow(nativePeer, utility);
            }
        });
    }

    /// Indicates whether this is a utility window.
    ///
    /// #### Returns
    ///
    /// true for a utility window
    public boolean isUtilityWindow() {
        return utilityWindow;
    }

    /// Sets the icon the platform shows for this window.
    ///
    /// #### Parameters
    ///
    /// - `icon`: the icon to display
    public void setWindowIcon(final Image icon) {
        this.windowIcon = icon;
        onPeer(new Runnable() {
            @Override
            public void run() {
                manager().setIcon(nativePeer, icon);
            }
        });
    }

    /// Returns the icon the platform shows for this window.
    ///
    /// #### Returns
    ///
    /// the window icon, or null when none was set
    public Image getWindowIcon() {
        return windowIcon;
    }

    // ---- geometry -------------------------------------------------------------------

    /// Returns this window's bounds in desktop coordinates, including any native
    /// chrome.
    ///
    /// This is a different coordinate space from `Component#getWidth()` and
    /// `Component#getHeight()`, which report the Codename One content size.
    ///
    /// #### Returns
    ///
    /// the native window bounds
    public Rectangle getWindowBounds() {
        final Rectangle[] out = new Rectangle[1];
        onEdtAndWait(new Runnable() {
            @Override
            public void run() {
                out[0] = windowBoundsImpl();
            }
        });
        return out[0];
    }

    /// The bounds read itself, always on the event dispatch thread.
    ///
    /// The peer is re-read here rather than by the caller because it is only stable on
    /// this thread. On the Linux and Windows ports a peer identifies a slot in a fixed
    /// native window table, and those slots are reused: an event dispatch thread
    /// disposal followed by another window's creation can hand the same peer to a
    /// different window, so a background reader holding the old value would have been
    /// answered about the replacement.
    private Rectangle windowBoundsImpl() {
        if (nativePeer == null) {
            return new Rectangle(pendingX, pendingY, pendingWidth, pendingHeight);
        }
        int[] out = manager().getBounds(nativePeer, new int[4]);
        return new Rectangle(out[0], out[1], out[2], out[3]);
    }

    /// Sizes this window so its Codename One drawable area is the given size, rather
    /// than its native frame.
    ///
    /// `#setWindowSize(int, int)` asks the platform for a frame of that size. On a
    /// decorated window the title bar and borders sit outside the surface Codename One
    /// paints into, so the drawable comes back smaller -- and content sized to fit is
    /// clipped along the bottom by exactly the height of the title bar. This asks for
    /// the drawable size instead and lets the window work out its own chrome.
    ///
    /// The correction is applied once, after the native window exists, and only when
    /// the platform actually disagrees. A port whose chrome varies with the size it is
    /// given cannot make this oscillate.
    ///
    /// #### Parameters
    ///
    /// - `width`: the drawable width in pixels
    ///
    /// - `height`: the drawable height in pixels
    public void setWindowContentSize(final int width, final int height) {
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    setWindowContentSize(width, height);
                }
            });
            return;
        }
        if (nativePeer == null) {
            // There is nothing to measure the chrome against yet, so the request is
            // held and applied again once the peer exists. Treating it as an ordinary
            // frame size here was the whole defect: the drawable came out short by the
            // title bar, which is the opposite of what this method promises, and only a
            // caller who knew to ask a second time after showing got what it asked for.
            pendingContentWidth = width;
            pendingContentHeight = height;
            applyingContentSize = true;
            try {
                setWindowSize(width, height);
            } finally {
                applyingContentSize = false;
            }
            return;
        }

        // Both numbers come from the port, which is the only thing that knows how much
        // of a frame is chrome. Asking the component for its width instead compares two
        // different moments: a window's component size is whatever the last size-changed
        // callback delivered, so it lags the frame the platform reports and the
        // difference between them is not the chrome at all.
        WindowManager wm = manager();
        int[] chrome = measureChrome(wm, new int[2]);
        double units = wm.getDesktopUnitsPerPixel(nativePeer);
        if (contentSizeInFlight && lastChromeW >= 0) {
            // The frame was resized by an earlier call and the platform has not yet
            // reported the drawable that goes with it, so frame minus drawable is the
            // size change, not the chrome. A dialog sized twice in a row grew by
            // exactly that difference (290x305 on a 1380x1098 request). The chrome
            // does not change with the size, so the last real measurement stands.
            chrome[0] = lastChromeW;
            chrome[1] = lastChromeH;
        } else {
            lastChromeW = chrome[0];
            lastChromeH = chrome[1];
        }
        int chromeW = chrome[0];
        int chromeH = chrome[1];
        int drawW = (int) Math.round(width * units);
        int drawH = (int) Math.round(height * units);
        // Only a request that changes the drawable is answered by a size-changed callback,
        // and only that callback ends the flight: asking for the size the window already
        // has left the flag set for good, and every later request reused a stale chrome.
        // A platform that clamps or refuses the frame (a minimum size, a maximized window)
        // also sends no callback, and the flag then stays set. Comparing the frame the
        // platform reports with the one asked for cannot tell that apart: a native port
        // applies the frame on its main thread and reports the old one until then, which is
        // the case the flag exists for. What a stuck flag costs is the reuse of a measured
        // chrome, which only changes with the decoration -- and that resets it.
        contentSizeInFlight = contentSizeInFlight || drawW != getWidth() || drawH != getHeight();
        applyingContentSize = true;
        try {
            setWindowSize(drawW + chromeW, drawH + chromeH);
        } finally {
            applyingContentSize = false;
        }
        if (isDecorated() && chromeW == 0 && chromeH == 0) {
            // A peer exists but its geometry is not real yet. Mac Catalyst grants the
            // window scene asynchronously and, until it arrives, answers both the frame
            // and the drawable with the size that was asked for -- so the chrome
            // measures zero and a decorated window would be left with its title bar
            // eating the content. The request is kept and applied again from the first
            // genuine size change.
            pendingContentWidth = width;
            pendingContentHeight = height;
        } else {
            pendingContentWidth = -1;
            pendingContentHeight = -1;
        }
    }

    /// How many units of the coordinate space this window's bounds use one device pixel
    /// occupies, on the display it is currently on.
    ///
    /// Bounds, monitor bounds and work areas are all in desktop coordinates, while sizes
    /// Codename One lays out -- a preferred size, a content size -- are device pixels.
    /// The two are the same on a platform addressed in pixels and differ by the backing
    /// scale on one that is not, so anything comparing a layout size against a screen
    /// dimension has to convert first. `#getScale()` is not that number: it reports the
    /// display's backing scale, which is two on a retina display whether or not the
    /// platform's own coordinates already count pixels.
    ///
    /// #### Returns
    ///
    /// desktop units per device pixel, one when the two spaces are the same
    double getDesktopUnitsPerPixel() {
        if (nativePeer == null) {
            return 1.0;
        }
        return manager().getDesktopUnitsPerPixel(nativePeer);
    }

    /// The usable area of this window's display, in the device pixels a layout uses.
    ///
    /// `Monitor#getWorkArea()` is in desktop coordinates, which count pixels only where
    /// the platform's own coordinates do. Compared raw against a preferred size, the
    /// usable width on a display at twice the scale reads as half what it is -- so a
    /// dialog capped at nine tenths of it was really held to about 45%.
    ///
    /// #### Returns
    ///
    /// the work area of the display this window is on, in device pixels
    public Rectangle getWorkAreaInPixels() {
        Rectangle work = getMonitor().getWorkArea();
        double units = getDesktopUnitsPerPixel();
        if (units <= 0 || units == 1.0) {
            return work;
        }
        // The origin too, or the rectangle is half in one space and half in the other:
        // a caller testing containment or an edge against it would be comparing a pixel
        // size to a desktop-unit position.
        return new Rectangle(
                (int) Math.round(work.getX() / units),
                (int) Math.round(work.getY() / units),
                (int) Math.round(work.getWidth() / units),
                (int) Math.round(work.getHeight() / units));
    }

    /// How much of this window's frame is chrome rather than drawable, in the desktop
    /// coordinates the frame itself is measured in.
    ///
    /// The two measurements come from different spaces on a port whose windowing system
    /// places windows in logical units: `WindowManager#getWidth` reports device pixels
    /// and `WindowManager#getBounds` desktop units. Shared by the two callers so they
    /// cannot answer the question differently, which is exactly what happened when the
    /// deferred correction kept a copy of the arithmetic.
    ///
    /// #### Parameters
    ///
    /// - `wm`: this window's manager
    ///
    /// - `out`: a two element array receiving the width and height of the chrome
    ///
    /// #### Returns
    ///
    /// the array that was passed in
    private int[] measureChrome(WindowManager wm, int[] out) {
        int[] frame = wm.getBounds(nativePeer, new int[4]);
        double units = wm.getDesktopUnitsPerPixel(nativePeer);
        out[0] = Math.max(0, frame[2] - (int) Math.round(wm.getWidth(nativePeer) * units));
        out[1] = Math.max(0, frame[3] - (int) Math.round(wm.getHeight(nativePeer) * units));
        return out;
    }

    /// Applies a content size that could not be measured when it was asked for.
    ///
    /// Called from the size-changed callback, which is the first moment a platform
    /// that grants its window asynchronously reports geometry worth measuring.
    private void reapplyPendingContentSize() {
        if (pendingContentWidth < 0 || pendingContentHeight < 0 || nativePeer == null
                || reapplyingContentSize) {
            return;
        }
        // Off the size callback rather than inside it. Correcting the size resizes the
        // window, which reports another size change, and doing that while the port is
        // still delivering the first one re-enters this path with half-applied
        // geometry.
        reapplyingContentSize = true;
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                reapplyingContentSize = false;
                if (pendingContentWidth < 0 || pendingContentHeight < 0
                        || nativePeer == null) {
                    return;
                }
                WindowManager wm = manager();
                // Measured the same way as the request itself. Subtracted raw, a frame
                // in desktop units minus a drawable in device pixels is negative on a
                // display whose two spaces differ, so the chrome clamped to zero and a
                // decorated window read as "not measurable yet" for good -- the request
                // below never applied and the window stayed the size it was asked for
                // before its geometry existed.
                int[] chrome = measureChrome(wm, new int[2]);
                int chromeW = chrome[0];
                int chromeH = chrome[1];
                if (isDecorated() && chromeW == 0 && chromeH == 0) {
                    // The geometry is still the size that was asked for rather than
                    // anything measured, so the request stays pending. Waiting is the
                    // whole point: treating this as "already correct" is what cleared
                    // the request before the scene had ever reported a real frame.
                    return;
                }
                if (wm.getWidth(nativePeer) == pendingContentWidth
                        && wm.getHeight(nativePeer) == pendingContentHeight) {
                    // Measurable, and already the size that was asked for.
                    pendingContentWidth = -1;
                    pendingContentHeight = -1;
                    return;
                }
                setWindowContentSize(pendingContentWidth, pendingContentHeight);
            }
        });
    }

    /// True once an overlay took the pointer away mid-gesture, until a new press.
    private boolean gestureCancelled;

    /// True while a deferred content-size correction is queued.
    private boolean reapplyingContentSize;

    /// A content size asked for before the peer existed, or -1.
    private int pendingContentWidth = -1;

    /// The height half of `#pendingContentWidth`.
    private int pendingContentHeight = -1;

    /// Moves and resizes this window.
    ///
    /// #### Parameters
    ///
    /// - `r`: the new bounds in desktop coordinates
    /// Drops a content-size request that a later frame-size call has superseded.
    ///
    /// The two express different intents for the same window, and the last caller wins.
    /// Leaving the earlier content request pending meant show() applied it over a size
    /// the caller had asked for afterwards.
    private void supersedePendingContentSize() {
        if (applyingContentSize) {
            // This window's own correction, not a caller changing its mind.
            return;
        }
        pendingContentWidth = -1;
        pendingContentHeight = -1;
    }

    /// True while `#setWindowContentSize(int, int)` is setting the frame itself.
    private boolean applyingContentSize;

    /// True from a content-size request until the platform reports the new drawable.
    private boolean contentSizeInFlight;

    /// The chrome measured when no content-size request was in flight; -1 until then.
    private int lastChromeW = -1;

    /// The height counterpart of `lastChromeW`.
    private int lastChromeH = -1;

    public void setWindowBounds(Rectangle r) {
        // Read now rather than when a queued call runs. The rectangle belongs to the
        // caller, which is free to mutate or reuse it the moment this returns, so
        // holding on to it moved the window to whatever it happened to contain later
        // instead of what was asked for here.
        setWindowBoundsSuperseding(r.getX(), r.getY(), r.getWidth(), r.getHeight());
    }

    /// Bounds asked for by a caller, which supersede a pending content size.
    ///
    /// Marshalled here rather than only in the private form below, so that the
    /// supersession keeps its place in the queue. A background caller that asks for a
    /// content size and then for bounds queued the first and ran the second's
    /// supersession immediately -- clearing a request that had not been installed yet,
    /// and leaving the one that arrived afterwards to win.
    ///
    /// #### Parameters
    ///
    /// - `x`: the new x position in desktop coordinates
    ///
    /// - `y`: the new y position in desktop coordinates
    ///
    /// - `w`: the new width
    ///
    /// - `h`: the new height
    private void setWindowBoundsSuperseding(final int x, final int y, final int w, final int h) {
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    setWindowBoundsSuperseding(x, y, w, h);
                }
            });
            return;
        }
        // Here rather than in the shared private form below, which is also how a move
        // is carried out: setWindowLocation and the centering helpers pass the size
        // they already have, and a location is not a change of mind about the size.
        // Superseding there cancelled the pending correction for anything that moved
        // after asking for a content size -- including the centring a native dialog
        // does immediately afterwards, which defeated the deferred sizing entirely.
        supersedePendingContentSize();
        setWindowBounds(x, y, w, h);
    }

    private void setWindowBounds(final int x, final int y, final int w, final int h) {
        // Marshalled exactly as show(), hide() and dispose() are, and as the developer
        // guide promises for moving a window. Without it a background caller mutated
        // the pending geometry and the cached monitor while the event dispatch thread
        // was reading them, and drove the window manager concurrently with the
        // platform callbacks that report the result.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    setWindowBounds(x, y, w, h);
                }
            });
            return;
        }
        pendingX = x;
        pendingY = y;
        pendingPositionSet = true;
        pendingWidth = w;
        pendingHeight = h;
        // A move can land the window on a different display, so the cached monitor no
        // longer answers for it. Without this the cache stood until the port's
        // monitor-change callback arrived, and that callback is queued back to the
        // event dispatch thread: a centerOnDesktop(), getScale() or getDensity() in
        // the same turn still read the old display, and centring right after a move
        // to another monitor put the window back on the one it came from.
        currentMonitor = null;
        if (nativePeer != null) {
            manager().setBounds(nativePeer, x, y, w, h);
        }
    }

    /// Resizes this window, leaving its position alone.
    ///
    /// #### Parameters
    ///
    /// - `width`: the new width
    ///
    /// - `height`: the new height
    public void setWindowSize(final int width, final int height) {
        // As setWindowBounds: the no-peer branch below writes the pending size, which
        // the event dispatch thread reads when the window is shown.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    setWindowSize(width, height);
                }
            });
            return;
        }
        // A frame size the application asked for supersedes a content size it asked for
        // earlier: the two express different intents for the same window and the last
        // caller wins. After the marshalling above, so a background caller's two
        // requests are applied in the order it made them rather than one of them
        // jumping the queue.
        supersedePendingContentSize();
        if (nativePeer == null) {
            // Only the size. Routing through setWindowBounds before the window exists
            // would hand the port the placeholder (0,0) as though the application had
            // chosen it, and every port then skips the window manager's own
            // placement -- which is the opposite of what this method promises.
            pendingWidth = width;
            pendingHeight = height;
            return;
        }
        Rectangle current = getWindowBounds();
        setWindowBounds(current.getX(), current.getY(), width, height);
    }

    /// Moves this window, leaving its size alone.
    ///
    /// #### Parameters
    ///
    /// - `x`: the new x position in desktop coordinates
    ///
    /// - `y`: the new y position in desktop coordinates
    public void setWindowLocation(final int x, final int y) {
        // The read has to happen on the event dispatch thread with the write, not
        // before it. setWindowBounds marshals itself, but reading the bounds out here
        // first meant a background caller that resized and then moved queued the move
        // carrying the *old* size -- so the event dispatch thread applied the resize
        // and then silently undid it.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    setWindowLocation(x, y);
                }
            });
            return;
        }
        Rectangle current = getWindowBounds();
        setWindowBounds(x, y, current.getWidth(), current.getHeight());
    }

    /// Sets the smallest size the user may resize this window to.
    ///
    /// #### Parameters
    ///
    /// - `d`: the minimum size
    public void setMinimumWindowSize(final Dimension d) {
        minimumWindowSize = d;
        onPeer(new Runnable() {
            @Override
            public void run() {
                manager().setMinimumSize(nativePeer,
                        d == null ? 0 : d.getWidth(), d == null ? 0 : d.getHeight());
            }
        });
    }

    /// Returns the smallest size the user may resize this window to.
    ///
    /// #### Returns
    ///
    /// the minimum size, or null when none was set
    public Dimension getMinimumWindowSize() {
        return minimumWindowSize;
    }

    /// Centres this window on the work area of the monitor it sits on, so it does not
    /// land under the task bar or dock.
    public void centerOnDesktop() {
        // The whole calculation runs on the event dispatch thread, not just the move at
        // the end. setWindowLocation marshals itself, but the reads above it did not, so
        // a background caller that resized and then centred computed the centre from the
        // size the window had *before* the queued resize -- and the event dispatch thread
        // then applied the resize followed by a location centred for the old size. The
        // same trap setWindowLocation itself documents.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    centerOnDesktop();
                }
            });
            return;
        }
        Rectangle work = getMonitor().getWorkArea();
        Rectangle b = getWindowBounds();
        setWindowLocation(work.getX() + (work.getWidth() - b.getWidth()) / 2,
                work.getY() + (work.getHeight() - b.getHeight()) / 2);
    }

    /// Centres this window over another top level.
    ///
    /// #### Parameters
    ///
    /// - `other`: the top level to centre over
    public void centerOn(final TopLevelContainer other) {
        // Marshalled as a whole for the same reason as centerOnDesktop: this reads both
        // windows' bounds and only then moves, so computing off the event dispatch
        // thread centres against geometry a queued resize is about to invalidate.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    centerOn(other);
                }
            });
            return;
        }
        Rectangle o = null;
        if (other instanceof Window) {
            o = ((Window) other).getWindowBounds();
        } else if (other != null) {
            // A Form lives in the application's main native window, so centre over
            // that. Falling through to centerOnDesktop() centred on the monitor's work
            // area instead, which is a different place whenever the main window has
            // been moved, maximized or simply does not fill the screen -- and this
            // method's contract is to centre over the top level it was given.
            o = mainWindowBounds();
        }
        if (o == null) {
            centerOnDesktop();
            return;
        }
        Rectangle b = getWindowBounds();
        setWindowLocation(o.getX() + (o.getWidth() - b.getWidth()) / 2,
                o.getY() + (o.getHeight() - b.getHeight()) / 2);
    }

    /// The application's main native window in desktop coordinates, or null when the
    /// port cannot report it.
    private Rectangle mainWindowBounds() {
        WindowManager wm = Display.impl == null ? null : Display.impl.getWindowManager();
        if (wm == null) {
            return null;
        }
        int[] b = wm.getMainWindowBounds(new int[4]);
        if (b == null || b[2] <= 0 || b[3] <= 0) {
            return null;
        }
        return new Rectangle(b[0], b[1], b[2], b[3]);
    }

    /// Minimizes this window.
    public void minimize() {
        // Marshalled like show(), hide() and dispose(). The window manager SPI is
        // defined on the event dispatch thread, and the ports take it literally: the
        // Windows one resolves the peer to a slot index on the calling thread and hands
        // that index to the native layer, so a call from a background thread can read a
        // slot an EDT disposal is tearing down. The developer guide also promises this
        // is marshalled for the caller.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    minimize();
                }
            });
            return;
        }
        if (nativePeer != null) {
            manager().minimize(nativePeer);
        }
    }

    /// Restores this window from a minimized state.
    ///
    /// A window the application hid is not minimized and is not brought back by this.
    /// `#hide()` leaves the peer alive with the hierarchy invisible, so handing that
    /// peer to the platform's restore puts the native window back on screen while the
    /// framework still counts it as hidden -- and nothing ever repaints it, because the
    /// paint loop skips a window that is not showing. The result is a blank or stale
    /// window that `#isWindowShowing()` denies is there. Bringing a hidden window back
    /// is `#show()`'s job, which restores the whole lifecycle rather than just the
    /// native state.
    public void restore() {
        // Marshalled as a whole, not just the native call. showOwnerChain() below may
        // queue the owner's show(), and a background caller would then hand the child to
        // the platform's restore first -- putting it back on screen ahead of its owner,
        // or letting the window system suppress it while the framework counts it back.
        // It also kept a WindowManager call off the event dispatch thread, which is the
        // only context the SPI is defined in.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    restore();
                }
            });
            return;
        }
        // Deliberately not "iconified only": between minimize() and the platform
        // reporting it, a window is still nativeVisible, and an application that
        // minimizes and immediately restores has to get its window back.
        if (!nativeVisible && !iconified) {
            return;
        }
        // Same reason show() does it: bringing a window back while its owner is away
        // puts it on screen without the owner, or lets the window system suppress it
        // while the framework counts it back. The owner chain comes first.
        showOwnerChain();
        if (nativePeer != null) {
            manager().restore(nativePeer);
        }
    }

    /// The platform refused to create this window's native surface, so it will never
    /// appear.
    ///
    /// Deliberately not routed through `#hideNotify()`, which is the minimize path:
    /// that keeps the modal registration on purpose, because a minimized window is
    /// still open. A modal window that never appeared would then go on blocking input
    /// to every other window while `#showModal()` waited for a window nobody can see.
    /// This releases modality the way an explicit `#hide()` does.
    ///
    /// The window stays registered rather than being disposed, so the application's
    /// object survives and a later `#show()` can ask the platform again.
    void activationFailed() {
        if (!nativeVisible && !iconified) {
            return;
        }
        nativeVisible = false;
        iconified = false;
        cancelPendingInput();
        releaseModal();
        setVisible(false);
        clearPaintSurface();
        fireWindowEvent(WindowEvent.Type.Hidden);
    }

    /// Brings any owner above this window back before this one goes on screen.
    ///
    /// An owned window cannot be on screen without its owner, and an owner the
    /// application hid has to come back through its own lifecycle: a port can map the
    /// native window, but only `#show()` makes the component hierarchy visible again
    /// and reacquires the modality that `#hide()` released, so restoring it natively
    /// alone would leave an unpainted, non-interactive window that no longer blocks
    /// input.
    ///
    /// A minimized owner is included: only one port restored one of those itself, so
    /// everywhere else the child was mapped against an owner still minimized --
    /// appearing without it, or suppressed by the window system while the framework
    /// counted it visible and took its modal blocker, which strands an application
    /// modal with all input blocked.
    ///
    /// `show()` recurses into this, so a whole hidden chain comes back furthest owner
    /// first. The owner chain cannot cycle -- `#setOwnerWindow(TopLevelContainer)`
    /// rejects that when the relation is established.
    private void showOwnerChain() {
        if (ownerWindow instanceof Window) {
            Window owner = (Window) ownerWindow;
            if (!owner.isWindowShowing()) {
                owner.show();
            }
        }
    }

    /// Toggles this window between maximized and its previous size.
    public void toggleMaximize() {
        // Marshalled like show(), hide() and dispose(). The window manager SPI is
        // defined on the event dispatch thread, and the ports take it literally: the
        // Windows one resolves the peer to a slot index on the calling thread and hands
        // that index to the native layer, so a call from a background thread can read a
        // slot an EDT disposal is tearing down. The developer guide also promises this
        // is marshalled for the caller.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    toggleMaximize();
                }
            });
            return;
        }
        if (nativePeer != null) {
            manager().toggleMaximize(nativePeer);
        }
    }

    /// Raises this window and gives it keyboard focus.
    public void requestWindowFocus() {
        // Marshalled like show(), hide() and dispose(). The window manager SPI is
        // defined on the event dispatch thread, and the ports take it literally: the
        // Windows one resolves the peer to a slot index on the calling thread and hands
        // that index to the native layer, so a call from a background thread can read a
        // slot an EDT disposal is tearing down. The developer guide also promises this
        // is marshalled for the caller.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    requestWindowFocus();
                }
            });
            return;
        }
        if (nativePeer != null) {
            manager().requestFocus(nativePeer);
        }
    }

    /// Indicates whether this window currently holds keyboard focus.
    ///
    /// #### Returns
    ///
    /// true if this window is focused
    public boolean isWindowFocused() {
        return Desktop.getInstance().getFocusedWindow() == this; //NOPMD CompareObjectsWithEquals
    }

    // ---- monitor and density --------------------------------------------------------

    /// Returns the monitor this window currently sits on.
    ///
    /// #### Returns
    ///
    /// the monitor showing this window
    public Monitor getMonitor() {
        if (nativePeer == null) {
            // No peer to ask yet. Answer from the location the application requested
            // rather than caching the primary monitor: centerOnDesktop() would
            // otherwise recentre a pre-positioned window back onto the primary
            // display, and the cached fallback would leave scale and density stale
            // once the window did appear.
            if (pendingPositionSet) {
                return Desktop.getInstance().getMonitorAt(pendingX, pendingY);
            }
            return Desktop.getInstance().getPrimaryMonitor();
        }
        if (currentMonitor == null) {
            currentMonitor = Desktop.getInstance().getMonitorFor(this);
        }
        return currentMonitor;
    }

    /// Returns the density of the monitor this window sits on, which on a mixed
    /// resolution desktop is not necessarily the density `Display` reports.
    ///
    /// #### Returns
    ///
    /// the density constant for this window's monitor
    public int getDensity() {
        return getMonitor().getDensity();
    }

    /// Returns the backing scale of the monitor this window sits on.
    ///
    /// #### Returns
    ///
    /// the scale factor for this window's monitor
    public double getScale() {
        return getMonitor().getScale();
    }

    /// Asks the port to rebuild this window's native surface after the platform
    /// destroyed it unasked. See `com.codename1.impl.WindowManager#reopen(Object)`.
    boolean reopenNativeSurface() {
        if (nativePeer == null || disposing) {
            return false;
        }
        if (!manager().reopen(nativePeer)) {
            return false;
        }
        // The surface is being rebuilt, so nothing painted so far survives.
        clearPaintSurface();
        paintedOnce = false;
        repaint();
        return true;
    }

    /// Invoked by the framework when the platform reports that the user moved this
    /// window. Nothing needs re-laying out -- only the position changed -- so this
    /// just reports it.
    void moved() {
        rememberNativeBounds();
        // Dropped before the event, not after it. getMonitor() answers from a lazy
        // cache, and a move is exactly what invalidates it -- so a Moved listener
        // asking getMonitor(), getScale() or getDensity() was told which monitor the
        // window had been on before it moved. The cache is otherwise refreshed only by
        // the monitor-changed notification, which the ports queue *after* this one, and
        // nothing tells the application to ask again in between.
        //
        // Dropped rather than recomputed, so a move nobody asks about costs nothing.
        currentMonitor = null;
        fireWindowEvent(WindowEvent.Type.Moved);
    }

    /// Copies the peer's current geometry into the fields `#getWindowBounds()` falls
    /// back on once the peer is gone.
    ///
    /// Without this the fallback answered with whatever the application last
    /// *requested*, so a window the user had dragged or resized reported its original
    /// position and size in the terminal `Hidden` and `Disposed` events -- and a
    /// listener persisting geometry across runs restored the wrong rectangle.
    private void rememberNativeBounds() {
        if (nativePeer == null) {
            return;
        }
        int[] out = manager().getBounds(nativePeer, new int[4]);
        if (out[2] > 0 && out[3] > 0) {
            pendingX = out[0];
            pendingY = out[1];
            pendingPositionSet = true;
            pendingWidth = out[2];
            pendingHeight = out[3];
        }
    }

    /// Invoked by the framework when the platform reports that this window has moved
    /// to a monitor with different characteristics. Re-reads the scale and lays the
    /// hierarchy out again, since preferred sizes computed at the old scale are stale.
    void monitorChanged() {
        currentMonitor = Desktop.getInstance().getMonitorFor(this);
        // Re-read the drawable size rather than laying out at the one we already had.
        // A move between monitors of different backing scale changes how many device
        // pixels the same window is worth without any logical resize accompanying it,
        // so the port reports a new size while this window still believes the old one:
        // the hierarchy went on laying out and painting at the previous scale into a
        // buffer sized for the new one, which clips the content or leaves part of it
        // blank.
        if (nativePeer != null) {
            WindowManager wm = manager();
            int nativeWidth = wm.getWidth(nativePeer);
            int nativeHeight = wm.getHeight(nativePeer);
            if (nativeWidth > 0 && nativeHeight > 0
                    && (nativeWidth != getWidth() || nativeHeight != getHeight())) {
                sizeChangedInternal(nativeWidth, nativeHeight);
                repaint();
                return;
            }
        }
        setShouldCalcPreferredSize(true);
        revalidateWithAnimationSafety();
        repaint();
    }

    // ---- lifecycle ---------------------------------------------------------------------

    /// Shows this window, creating the native window the first time it is called.
    @Override
    public void show() {
        requireLive();
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    show();
                }
            });
            return;
        }
        if (nativePeer != null && nativeVisible) {
            // Already on screen. Everything below is a transition -- taking the modal
            // blocker, mapping the peer, firing Shown -- and repeating it for a window
            // that never left fires a second Shown at listeners doing initialization or
            // persistence, which is one showing as far as the user is concerned.
            //
            // showModal() calls this before its wait, so a window shown this way and
            // then made modal still parks its caller: the wait is the caller's, not
            // something this method does.
            return;
        }
        WindowManager wm = manager();
        showOwnerChain();
        if (nativePeer == null) {
            if (ownerWindow instanceof Window && ((Window) ownerWindow).nativePeer == null) {
                // Showing a window whose owner has not been shown yet would create the
                // child against the wrong native owner, permanently: every port fixes
                // the relation at creation. Create the owner's native window first.
                ((Window) ownerWindow).show();
            }
            Object parentPeer = ownerPeer();
            // A null peer means two different things -- no owner at all, or an owner
            // that is the application's main form -- and a port has to tell them
            // apart: one is a top level window, the other is a child of the main one.
            boolean ownedByMainWindow = parentPeer == null && ownerWindow != null;
            Object peer = wm.createWindow(windowId, pendingTitle, pendingX, pendingY,
                    pendingWidth, pendingHeight, decorated, resizable, parentPeer,
                    pendingPositionSet, ownedByMainWindow);
            if (peer == null) {
                // Every port has a bounded native window table. Continuing here would
                // register a window that paints through null graphics forever, which
                // surfaces far away from the call that asked for one window too many.
                throw new IllegalStateException(
                        "the platform could not create a native window for " + getTitle());
            }
            nativePeer = peer;
            paintSurface = Display.impl.createPaintSurface(nativePeer);
            windowGraphics = Desktop.getInstance().createWindowGraphics(this);
            if (windowIcon != null) {
                wm.setIcon(nativePeer, windowIcon);
            }
            if (documentModified) {
                wm.setDocumentModified(nativePeer, true, pendingTitle);
            }
            if (alwaysOnTop) {
                wm.setAlwaysOnTop(nativePeer, true);
            }
            if (fullScreen) {
                wm.setFullScreen(nativePeer, true);
            }
            if (utilityWindow) {
                wm.setUtilityWindow(nativePeer, true);
            }
            if (minimumWindowSize != null) {
                wm.setMinimumSize(nativePeer, minimumWindowSize.getWidth(),
                        minimumWindowSize.getHeight());
            }
            if (pendingContentWidth >= 0 && pendingContentHeight >= 0) {
                // Asked for before there was a peer to measure the chrome against.
                setWindowContentSize(pendingContentWidth, pendingContentHeight);
            }
        }
        Desktop.getInstance().registerWindow(this);
        // Commands added before the peer existed have not reached the port yet.
        publishCommands();
        setVisible(true);
        // A port that creates its native window asynchronously reports zero until it
        // exists. Keep the requested size until a real one is delivered, rather than
        // collapsing the window to nothing and laying out against that.
        int nativeWidth = wm.getWidth(nativePeer);
        int nativeHeight = wm.getHeight(nativePeer);
        if (nativeWidth > 0 && nativeHeight > 0) {
            sizeChangedInternal(nativeWidth, nativeHeight);
        }
        // Same hierarchy initialization Display.setCurrent() performs for a Form.
        // Without it every component added before show() stays uninitialized, so
        // initComponent() never runs, the look and feel is never bound and native
        // peers are never attached. It has to happen before layout, since a peer
        // reports a preferred size only once it exists.
        if (!isInitialized()) {
            initComponentImpl();
        }
        revalidateWithAnimationSafety();
        initFocused();
        // Whether this is bringing a hidden window back, which decides whether what it
        // painted before still stands for what it shows now.
        // No accessibility invalidation here, deliberately, even though this path sets
        // the flag itself and so skips the one in showNotify(). It does not need one:
        // revalidateWithAnimationSafety() and initFocused() above both invalidate this
        // root, so a tree evicted while the window was hidden comes back anyway --
        // measured, by putting a call here and watching the tree return with it taken
        // out again. One would buy nothing and cost a walk of the whole hierarchy on
        // every re-show. showNotify() does need its own: a window coming back from
        // minimization is neither re-laid out nor re-focused.
        boolean wasHidden = !nativeVisible;
        nativeVisible = true;
        if (wasHidden) {
            // Its surface was dropped when it went away, and its components were free
            // to change while nothing was painting it. The repaint below fills it in
            // again, but until that runs the raster is the one from before the hide --
            // so anything waiting on hasPaintedOnce() has to wait for the new content
            // rather than capture the old. The resize and surface-reopen paths reset
            // this for the same reason.
            paintedOnce = false;
        }
        // A window being shown is by definition no longer minimized. Only hide() and
        // showNotify() cleared this before, so restoring an iconified window through
        // show() left it marked iconified while it was on screen.
        boolean wasIconified = iconified;
        iconified = false;
        acquireModal();
        // Only meaningful when this window is *not* modal, which is why acquireModal()
        // above cannot cover it: a window shown while someone else's application modal
        // is up registers no blocker of its own, so no port ever hears about the new
        // peer. Ports enable a native window by default, leaving its title bar live --
        // focusable, movable, closable -- underneath a modal that is supposed to be
        // blocking it. Recomputed here, before the peer is mapped, so the window is
        // never briefly interactive.
        Desktop.getInstance().syncNativeModalBlocking();
        wm.show(nativePeer);
        if (wasIconified) {
            // Mapping a window does not clear its iconic state: AWT's setVisible(true)
            // and Win32's SW_SHOW both leave it minimized, and only the dedicated
            // restore path (Frame.NORMAL, SW_RESTORE) brings it back. Without this the
            // framework counted the window restored -- and, when it was an owner,
            // mapped the child and took its modal blocker -- while the platform still
            // had the window in the dock or taskbar.
            wm.restore(nativePeer);
        }
        // Published as soon as the platform has the window mapped and before any
        // application callback runs, mirroring hide(), which fires Hidden once the
        // native hide has happened. A show listener is free to hide() or dispose() the
        // window it has just been told about, and firing Shown after that ran let
        // listeners observe the impossible pair "Hidden, Shown" for a window that is
        // not on screen -- so lifecycle-driven cleanup would tear down and then be told
        // to set up again. This way the reversal is reported in the order it happened.
        fireWindowEvent(WindowEvent.Type.Shown);
        showListeners.fireActionEvent(new ActionEvent(this));
        // Which means a listener may have hidden or disposed it by now. A hidden window
        // must not be repainted or have the event dispatch thread woken for it: hide()
        // drops the paint surface precisely so nothing queues onto it, and re-arming
        // that keeps the thread awake over a window the user cannot see.
        if (isWindowShowing() && !isWindowDisposed()) {
            repaint();
            Display.getInstance().wakeEdt();
        }
    }

    /// Shows this window and blocks the calling code until it stops being on screen --
    /// whether that is `#dispose()` or `#hide()`.
    ///
    /// Hiding ends the wait as surely as disposing does, and that is deliberate: the
    /// window is closed as far as the user is concerned, and parking the caller on a
    /// window nobody can see or reach would hang it. `#HIDE_ON_CLOSE` reaches this
    /// path, so a modal window with that close operation returns here still live and
    /// reusable. Code that runs cleanup after this returns should therefore ask
    /// `#isWindowDisposed()` rather than assume it -- the window may be waiting to be
    /// shown again. Minimizing does not end the wait; a minimized window is still up.
    ///
    /// This uses the same mechanism as a modal `Dialog`: the caller is parked while
    /// the event dispatch thread keeps running, so every other window carries on
    /// painting and animating. Input to the windows this one blocks is dropped by the
    /// framework, so modality behaves the same way on every platform whether or not
    /// the platform implements its own.
    public void showModal() {
        if (modalityType == MODALITY_NONE) {
            modalityType = MODALITY_APPLICATION;
        }
        // show() registers the blocker, since a window shown any other way with a
        // modality type set has to block too.
        //
        // From a background thread show() only queues its work and returns, so the
        // wait below would find the window not visible yet, decide the modal was
        // already over and return before it ever appeared. Wait for the show to
        // actually happen first.
        if (Display.getInstance().isEdt()) {
            showAndBlock();
        } else {
            Display.getInstance().callSeriallyAndWait(new Runnable() {
                @Override
                public void run() {
                    showAndBlock();
                }
            });
        }
        try {
            Display.getInstance().invokeAndBlock(new Runnable() {
                @Override
                public void run() {
                    // Hidden counts as over, not only disposed: HIDE_ON_CLOSE means the
                    // user closed the window without destroying it, and parking the
                    // caller for a window nobody can see again is a hang.
                    while (!isModalFinished()) {
                        synchronized (Display.lock) {
                            if (isModalFinished()) {
                                break;
                            }
                            try {
                                Display.lock.wait(40);
                            } catch (InterruptedException err) {
                                Thread.currentThread().interrupt();
                                break;
                            }
                        }
                    }
                }
            });
        } finally {
            // Only when the wait ended because the window did. The loop above also
            // breaks on an interrupt, and the window is still on screen then -- so
            // releasing here left a modal window visible with input flowing to the
            // windows behind it, which is the one thing a modal must not do.
            //
            // Nothing leaks by keeping it: the blocker belongs to the window, and
            // hide(), dispose(), activationFailed() and setModalityType() all release
            // it when the window is really finished with.
            Runnable cleanup = new Runnable() {
                @Override
                public void run() {
                    // Recheck on the EDT: a reusable window may have been shown
                    // again before this queued cleanup reaches it.
                    if (isModalFinished()) {
                        releaseModal();
                    }
                }
            };
            if (Display.getInstance().isEdt()) {
                cleanup.run();
            } else {
                // hide()/dispose() can wake this waiter before releasing the
                // blocker. Never race their modal registry or native calls.
                Display.getInstance().callSerially(cleanup);
            }
        }
    }

    /// Shows this window and makes sure its modal blocker is in place, on the event
    /// dispatch thread.
    ///
    /// `show()` is a no-op for a window that is already on screen, and taking the
    /// blocker is one of the things it would otherwise have done -- so a `showModal()`
    /// on a window shown earlier parked its caller against a window that was in
    /// nobody's modal stack and that no port had been told to block behind. The
    /// application waited while the user carried on using the windows underneath.
    ///
    /// Idempotent when `show()` did run: `acquireModal()` returns immediately once the
    /// blocker is registered.
    ///
    /// Both steps happen in the same hop so no input can be dispatched between the
    /// window appearing and the block taking effect.
    private void showAndBlock() {
        // Disposed while this hop was queued. showModal() from a background thread
        // schedules this onto the event dispatch thread, so anything on that thread --
        // a timeout, a command, an owner going away -- can dispose the window before it
        // runs. Showing it then throws out of a dispatch nobody is in a position to
        // catch, and there is nothing left to show or to block behind.
        if (isWindowDisposed()) {
            return;
        }
        show();
        acquireModal();
        // The windows this one blocks have to be told as well, which acquireModal()
        // only does for this window's own peer.
        Desktop.getInstance().syncNativeModalBlocking();
    }

    /// True once a modal window has stopped being modal, either because it was
    /// disposed or because it was hidden.
    ///
    /// Minimizing is deliberately not either of those. It also clears `nativeVisible`,
    /// but the window is still open and still modal, and treating it as finished would
    /// end the wait and drop the blocker -- so restoring the window would leave a modal
    /// window on screen with input flowing to the windows behind it.
    private boolean isModalFinished() {
        return isWindowDisposed() || (!nativeVisible && !iconified);
    }

    /// Takes this window's modal blocker, both the framework one and the native flag.
    ///
    /// A window shown with a modality type set blocks exactly as one shown through
    /// `#showModal()` does; the only difference between them is that showModal() also
    /// parks the caller. Acquiring here rather than only there is what makes the
    /// framework's input blocking agree with the platform's own modal state.
    ///
    /// The two always move together and exactly once, because a port may implement
    /// the native flag by disabling another window -- Win32 does -- and an unbalanced
    /// pair leaves that window disabled for good.
    private void acquireModal() {
        if (modalRegistered || modalityType == MODALITY_NONE || nativePeer == null) {
            return;
        }
        modalRegistered = true;
        Desktop.getInstance().pushModalWindow(this);
        manager().setModal(nativePeer, true,
                modalityType == MODALITY_APPLICATION, ownerPeer());
    }

    /// The native peer of the window this one blocks, or null when it blocks the
    /// application's main window. A port implements modality by disabling that
    /// window, so it has to be told which one.
    private Object ownerPeer() {
        return ownerWindow == null ? null : ownerWindow.asContainer().topLevelNativePeer();
    }

    /// Drops this window's modal blocker, both the framework one and the native flag.
    /// Called from `#showModal()` and from `#dispose()`, so a modal window released
    /// either way stops blocking -- a native modal on Windows disables the owner's
    /// HWND, and leaving that in place makes the application unusable.
    private void releaseModal() {
        if (!modalRegistered) {
            return;
        }
        modalRegistered = false;
        Desktop.getInstance().popModalWindow(this);
        if (nativePeer != null) {
            manager().setModal(nativePeer, false,
                    modalityType == MODALITY_APPLICATION, ownerPeer());
        }
    }

    /// Sets how this window blocks input to the others.
    ///
    /// #### Parameters
    ///
    /// - `type`: one of `#MODALITY_NONE`, `#MODALITY_WINDOW` or `#MODALITY_APPLICATION`
    public void setModalityType(final int type) {
        // On the event dispatch thread, whole. The steps below release and take
        // blockers, which mutate Desktop's modal stack and call the port -- and unlike
        // the plain attribute setters the field itself is part of that protocol, read
        // by the release to decide which scope to undo. Assigning it on the calling
        // thread and deferring only the platform calls would hand the release the new
        // scope, which is the bug the comment below describes. So a background caller
        // sees getModalityType() change after the hop rather than immediately.
        if (!Display.getInstance().isEdt()) {
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    setModalityType(type);
                }
            });
            return;
        }
        // Released under the *old* scope before the type changes, because that is the
        // scope the port was told about. Releasing afterwards would hand the port the
        // new one and undo the wrong block -- on Windows, switching an application
        // modal to window modal would re-enable an owner rather than decrement the
        // main window's disable count, leaving the main window disabled for good.
        releaseModal();
        modalityType = type;
        // iconified counts as live here, exactly as it does in isModalFinished() and
        // in hideNotify(): a minimized window is still open and still modal. Testing
        // nativeVisible alone released the old blocker and never took the new one, and
        // showNotify() does not reacquire on restore -- so a modality change made
        // while minimized left the window visibly non-modal while getModalityType()
        // still reported the mode that was asked for.
        if (type != MODALITY_NONE && (nativeVisible || iconified)) {
            acquireModal();
        }
    }

    /// Returns how this window blocks input to the others.
    ///
    /// #### Returns
    ///
    /// the modality type
    public int getModalityType() {
        return modalityType;
    }

    /// Hides this window without destroying it, so it can be shown again.
    public void hide() {
        if (!Display.getInstance().isEdt()) {
            // Marshalled exactly as show() and dispose() are: changing visibility,
            // mutating the modal and paint registries and firing listeners from a
            // background thread would race the event dispatch thread while it is
            // painting this window or dispatching input to it.
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    hide();
                }
            });
            return;
        }
        // iconified counts as still shown here: the platform took the window off
        // screen, but the application asking to hide it still has to release the
        // native window, drop the modal blocker and unpark showModal().
        if (nativePeer != null && (nativeVisible || iconified)) {
            // Published under the monitor showModal's waiter is parked on, and notified,
            // exactly as dispose() publishes `disposed`. Hiding ends the modal wait just
            // as disposing does -- isModalFinished() reads both of these -- but they were
            // written plainly, so nothing established that the waiting thread would ever
            // observe the change. It also had to wait out the 40ms poll to notice.
            synchronized (Display.lock) {
                nativeVisible = false;
                iconified = false;
                Display.lock.notifyAll();
            }
            // A key handler can hide its own window, and the window stays registered
            // while hidden -- so a repeat or long press armed by the press that got
            // us here would go on firing into a component tree the user cannot see,
            // and keep the event dispatch thread awake. The key-up may never arrive
            // either, once the native window has lost focus.
            cancelPendingInput();
            // A window the user can no longer reach must not go on blocking the ones
            // behind it. Without this a modal hidden through HIDE_ON_CLOSE stays at the
            // top of the modal stack -- and where the platform implements modality
            // natively, keeps the owner's native input disabled too.
            releaseModal();
            // A hidden window is not painted, so anything its components queue would
            // sit on its surface forever -- and hasPendingPaints() seeing that queue
            // keeps the event dispatch thread awake spinning on work it will never
            // drain. Marking the hierarchy invisible stops components enqueuing, and
            // clearing the surface drops whatever was queued before this call.
            setVisible(false);
            clearPaintSurface();
            manager().hide(nativePeer);
            fireWindowEvent(WindowEvent.Type.Hidden);
        }
    }

    /// Indicates whether this window is currently mapped on screen.
    ///
    /// #### Returns
    ///
    /// true if the window is showing
    public boolean isWindowShowing() {
        return nativeVisible && !disposing;
    }

    /// Destroys this window and releases the native window behind it. Calling this
    /// more than once is harmless.
    public void dispose() {
        if (disposing) {
            return;
        }
        if (!Display.getInstance().isEdt()) {
            // Marshalled exactly as show() is. Tearing the hierarchy down, firing the
            // window events and mutating the desktop and paint registries from a
            // background thread would race the event dispatch thread while it is
            // painting this very window or dispatching input to it.
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    dispose();
                }
            });
            return;
        }
        disposing = true;
        // Whether this dispose is the thing actually taking the window off screen.
        // hide() and activationFailed() each report Hidden themselves and leave the
        // window invisible, and a window may never have been shown at all -- so the
        // terminal Hidden below would either repeat a transition that already happened
        // or announce one that never did. Listeners persist geometry and run teardown
        // off that event, so a spurious one is not free.
        boolean wasOnScreen = nativeVisible || iconified;
        nativeVisible = false;
        // An owned window cannot outlive its owner: the platform would leave it open
        // with no owner behind it, and it would keep painting. Snapshot first -- each
        // dispose deregisters, which mutates the registry being walked.
        for (Window each : ownedWindows()) {
            each.dispose();
        }
        // So a long-lived owner does not accumulate children it has already outlived.
        if (ownerWindow instanceof Window) {
            ((Window) ownerWindow).forgetOwned(this);
        }
        releaseModal();
        // The accessibility tree cached for this window outlives it otherwise, keeping
        // the whole disposed hierarchy reachable.
        AccessibilityManager.getInstance().releaseRoot(this);
        Desktop.getInstance().deregisterWindow(this);
        Display.getInstance().windowDisposed(this);
        deinitializeImpl();
        if (currentInputDevice != null) {
            try {
                currentInputDevice.close();
            } catch (Exception err) {
                Log.e(err);
            }
            currentInputDevice = null;
        }
        // Same cleanup the hide and minimize paths owe: a window disposed mid-gesture
        // leaves a hidden drag component and a latched pressed component behind, and
        // windowDisposed below only forgets the framework's records.
        cancelPendingInput();
        // Before the native window is destroyed, not merely before the Java reference
        // is cleared: the terminal Hidden and Disposed events below report bounds, and
        // every port tears the slot down inside dispose() -- Win32 destroys it
        // synchronously through SendMessage, Linux waits for its destroy, Catalyst
        // memsets the slot -- so a read afterwards answers with zeros and leaves the
        // stale requested rectangle in place.
        if (nativePeer != null && fullScreen) {
            // the hidden menu bar and Dock come back with the window that hid them, and the
            // bounds remembered are the window's own and not the display's
            manager().setFullScreen(nativePeer, false);
        }
        rememberNativeBounds();
        if (nativePeer != null) {
            WindowManager wm = manager();
            wm.hide(nativePeer);
            wm.dispose(nativePeer);
        }
        // dropping the surface also drops anything queued on it, so a disposed
        // window cannot pin its component tree
        if (paintSurface != null) {
            paintSurface.dispose();
            paintSurface = null;
        }
        nativePeer = null;
        windowGraphics = null;
        // A window that is going away must not leave a component believing the pointer is
        // still over it -- the flag outlives the window and the component would paint
        // hovered the next time it is shown. Same reason Form clears it in deinitialize.
        hoverTracker.pointerOver(null, -1, -1);
        // showModal parks on Display.lock and wakes on this flag, so publish it under
        // the very monitor the waiter is blocked on
        synchronized (Display.lock) {
            disposed = true;
            Display.lock.notifyAll();
        }
        // Deliberately NOT closeListeners: those are the vetoable close *request*, and
        // a native close with DISPOSE_ON_CLOSE has already fired them once. Firing
        // them again would run a listener's save or cleanup work twice for one user
        // close, and a listener consuming the second event could not veto anything
        // because the window is already gone.
        if (wasOnScreen) {
            fireWindowEvent(WindowEvent.Type.Hidden);
        }
        fireWindowEvent(WindowEvent.Type.Disposed);
    }

    /// Indicates whether this window has been disposed.
    ///
    /// #### Returns
    ///
    /// true once `#dispose()` has run
    public boolean isWindowDisposed() {
        synchronized (Display.lock) {
            return disposed;
        }
    }

    /// Indicates whether this window has completed at least one paint cycle, and so
    /// whether its content -- rather than an empty surface -- is what a capture would
    /// return.
    ///
    /// A window's raster exists from the moment it is shown, so capturing before the
    /// first paint yields a blank frame of the right size rather than a failure. Test
    /// and tooling code that wants the content should wait on this.
    ///
    /// #### Returns
    ///
    /// true once the window has painted
    public boolean hasPaintedOnce() {
        return paintedOnce;
    }

    /// Invoked by the framework once a paint cycle for this window has completed.
    void markPainted() {
        paintedOnce = true;
    }

    /// Written by the paint loop and read by whatever is waiting for content, both on
    /// the event dispatch thread, so no cross thread publication is involved.
    private boolean paintedOnce;

    /// Captures this window's current contents.
    ///
    /// The ordinary `Display#screenshot(com.codename1.util.SuccessCallback)` can only
    /// see the application's main surface, so a window has to be captured through the
    /// window manager instead. This is what the windowed screenshot tests use.
    ///
    /// #### Returns
    ///
    /// an image of the window, or null when the port cannot capture one
    public Image capture() {
        final Image[] out = new Image[1];
        onEdtAndWait(new Runnable() {
            @Override
            public void run() {
                out[0] = captureImpl();
            }
        });
        return out[0];
    }

    /// The capture itself, always on the event dispatch thread.
    ///
    /// Marshalled for the same peer-reuse reason as `#windowBoundsImpl()`, and for one
    /// more of its own: the fallback below paints the component hierarchy, and painting
    /// a live tree from another thread races the frame the event dispatch thread is
    /// drawing.
    private Image captureImpl() {
        if (disposing || nativePeer == null) {
            return null;
        }
        Object nativeImage = manager().capture(nativePeer);
        if (nativeImage != null) {
            return Image.createImage(nativeImage);
        }
        // A port that cannot read its own window back still owes a capture, so render
        // the hierarchy again at the window's current size. This is the same content
        // the window is showing rather than a readback of the pixels on screen, so a
        // port that can read back should -- that is the version that would also catch
        // the window and its raster disagreeing.
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return null;
        }
        Image img = Image.createImage(w, h);
        paintComponent(img.getGraphics(), true);
        return img;
    }

    /// Sets what happens when the user closes this window through the platform's own
    /// close control.
    ///
    /// #### Parameters
    ///
    /// - `op`: one of `#DISPOSE_ON_CLOSE`, `#HIDE_ON_CLOSE` or `#DO_NOTHING_ON_CLOSE`
    public void setCloseOperation(int op) {
        closeOperation = op;
    }

    /// Returns what happens when the user closes this window.
    ///
    /// #### Returns
    ///
    /// the close operation
    public int getCloseOperation() {
        return closeOperation;
    }

    /// Invoked by the framework when the user activates the platform's close control.
    void closeRequested() {
        ActionEvent evt = new ActionEvent(this);
        closeListeners.fireActionEvent(evt);
        if (evt.isConsumed()) {
            return;
        }
        switch (closeOperation) {
            case HIDE_ON_CLOSE:
                hide();
                break;
            case DO_NOTHING_ON_CLOSE:
                break;
            default:
                dispose();
                break;
        }
    }

    /// Sets the top level that owns this window. An owned window stays above its
    /// owner and is disposed with it.
    ///
    /// The name avoids `setOwner`, which `Component` already uses for an unrelated
    /// hit testing mechanism.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the owning top level
    public void setOwnerWindow(TopLevelContainer owner) {
        if (nativePeer != null) {
            // The native ownership relation is established when the window is created
            // -- the owner HWND on Windows, the transient parent on GTK, the owner
            // passed to the JDialog on Java SE -- and none of those can be re-pointed
            // afterwards. Silently keeping the old one while this field claimed
            // otherwise would also strand a modal blocker on the previous owner, since
            // that is the window the port was told to disable.
            throw new IllegalStateException(
                    "the owner has to be set before the window is shown");
        }
        // A cycle here is not caught anywhere downstream: show() creates an unshown
        // owner's native window first, so a window that owns itself -- directly or
        // round a longer chain -- recurses through show() until the stack runs out,
        // before either peer exists. A StackOverflowError names none of the windows
        // involved, so reject the relation at the point it is described.
        TopLevelContainer probe = owner;
        while (probe instanceof Window) {
            if (probe == this) { //NOPMD CompareObjectsWithEquals
                throw new IllegalArgumentException(
                        "a window cannot own itself, directly or through its owner chain");
            }
            probe = ((Window) probe).ownerWindow;
        }
        if (this.ownerWindow instanceof Window) {
            ((Window) this.ownerWindow).forgetOwned(this);
        }
        this.ownerWindow = owner;
        if (owner instanceof Window) {
            ((Window) owner).rememberOwned(this);
        }
    }

    private void rememberOwned(Window child) {
        synchronized (ownedWindows) {
            if (!ownedWindows.contains(child)) {
                ownedWindows.add(child);
            }
        }
    }

    private void forgetOwned(Window child) {
        synchronized (ownedWindows) {
            ownedWindows.remove(child);
        }
    }

    /// The windows this one owns, shown or not, as a snapshot.
    ///
    /// A snapshot because disposing each child re-enters `#forgetOwned(Window)` on this
    /// window and would otherwise mutate the list being walked.
    private Window[] ownedWindows() {
        synchronized (ownedWindows) {
            return ownedWindows.toArray(new Window[ownedWindows.size()]);
        }
    }

    /// Returns the top level that owns this window.
    ///
    /// #### Returns
    ///
    /// the owner, or null when the window is unowned
    public TopLevelContainer getOwnerWindow() {
        return ownerWindow;
    }

    // ---- listeners -----------------------------------------------------------------

    /// {@inheritDoc}
    @Override
    public void addShowListener(ActionListener l) {
        showListeners.addListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void removeShowListener(ActionListener l) {
        showListeners.removeListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void addSizeChangedListener(ActionListener l) {
        sizeChangedListeners.addListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void removeSizeChangedListener(ActionListener l) {
        sizeChangedListeners.removeListener(l);
    }

    /// Adds a listener notified when the user tries to close this window. Consuming
    /// the event vetoes the close.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener to add
    public void addCloseListener(ActionListener l) {
        closeListeners.addListener(l);
    }

    /// Removes a previously added close listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener to remove
    public void removeCloseListener(ActionListener l) {
        closeListeners.removeListener(l);
    }

    /// Adds a listener notified when this window is shown, hidden, moved or resized.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener to add
    public void addWindowListener(ActionListener l) {
        windowListeners.addListener(l);
    }

    /// Removes a previously added window listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener to remove
    public void removeWindowListener(ActionListener l) {
        windowListeners.removeListener(l);
    }

    private void fireWindowEvent(WindowEvent.Type type) {
        WindowEvent evt = new WindowEvent(this, type, getWindowBounds());
        windowListeners.fireActionEvent(evt);
        Desktop.getInstance().fireWindowEvent(evt);
    }

    // ---- painting and layout ------------------------------------------------------------

    /// {@inheritDoc}
    ///
    /// Routes the repaint into this window's own dirty queue rather than the main
    /// surface's, which is what keeps two windows from repainting each other.
    @Override
    void repaint(Component cmp) {
        if (getParent() != null) {
            super.repaint(cmp);
            return;
        }
        // An elevated component's shadow is drawn by its surface's elevated pane, not
        // by the component, and the shadow is larger than the component. Queueing the
        // component alone left the old shadow pixels on screen until something else
        // happened to repaint the surface. Form.repaint(Component) redirects the same
        // way; this is the window's copy of it.
        if (cmp.hasElevation()) {
            Container surface = cmp.findSurface();
            if (surface != null) {
                surface.repaint(cmp.getAbsoluteX() + cmp.calculateShadowOffsetX(24),
                        cmp.getAbsoluteY() + cmp.calculateShadowOffsetY(24),
                        cmp.calculateShadowWidth(24), cmp.calculateShadowHeight(24));
                return;
            }
        }
        // nativeVisible as well as isVisible(): a minimized window keeps its
        // hierarchy visible on purpose, so a model update or explicit repaint would
        // otherwise queue paint work that can never drain -- paintOpenWindows skips
        // a window that is not showing while hasPendingPaints() still counts its
        // queue, which spins the event dispatch thread until the window is restored.
        // Nothing is lost: showNotify repaints in full on restore.
        if (isVisible() && nativeVisible && paintSurface != null) {
            paintSurface.repaint(cmp);
        }
    }

    /// {@inheritDoc}
    @Override
    public void paint(Graphics g) {
        // internalPaintImpl has already painted the background by the time it invokes
        // this, so painting it again ran a custom background painter twice per frame
        // and composited a translucent one on top of itself. Form carries the same
        // guard for the same reason.
        if (!inInternalPaint) {
            paintComponentBackground(g);
        }
        super.paint(g);
    }

    @Override
    void internalPaintImpl(Graphics g, boolean paintIntersects) {
        inInternalPaint = true;
        super.internalPaintImpl(g, paintIntersects);
        inInternalPaint = false;
    }

    /// {@inheritDoc}
    @Override
    void paintGlassImpl(Graphics g) {
        if (getParent() != null) {
            super.paintGlassImpl(g);
            return;
        }
        if (glassPane != null) {
            int tx = g.getTranslateX();
            int ty = g.getTranslateY();
            g.translate(-tx, -ty);
            glassPane.paint(g, getBounds());
            g.translate(tx, ty);
        }
    }

    /// {@inheritDoc}
    @Override
    public int getSideGap() {
        if (getParent() == null) {
            return 0;
        }
        return super.getSideGap();
    }

    /// {@inheritDoc}
    @Override
    void sizeChangedInternal(int w, int h) {
        // Deliberately no clamp against the minimum size here. That minimum is native
        // geometry, including the platform's chrome, while these are the content
        // dimensions -- so comparing them mixes two coordinate spaces, and on a
        // decorated window it laid the hierarchy out larger than the canvas it is
        // drawn into, clipping controls and putting hit testing out of step with what
        // is on screen. The constraint belongs to the platform, which applies it to
        // the frame it owns; every desktop port implements it.
        int oldWidth = getWidth();
        int oldHeight = getHeight();
        setSize(new Dimension(w, h));
        contentSizeInFlight = false;
        reapplyPendingContentSize();
        setShouldCalcPreferredSize(true);
        if (windowLayeredPane != null) {
            windowLayeredPane.setWidth(w);
            windowLayeredPane.setHeight(h);
            // Its layout is disabled, so its layers do not follow it by themselves.
            java.util.List<Component> layers = windowLayeredPane.getChildrenAsList(true);
            int layerCount = layers.size();
            for (int iter = 0; iter < layerCount; iter++) {
                Component layer = layers.get(iter);
                layer.setWidth(w);
                layer.setHeight(h);
            }
        }
        doLayout();
        if (oldWidth != w || oldHeight != h) {
            // Anything already queued was computed against the old geometry, and a
            // port that reallocates its buffer on resize would paint those stale
            // rectangles into a fresh one -- leaving the rest of the new, larger
            // surface unpainted. Drop them and repaint the whole window instead.
            clearPaintSurface();
            // The frames painted so far were painted at the old size, so anything
            // waiting on hasPaintedOnce() has to wait again rather than capture a
            // surface that is half old content and half unpainted.
            paintedOnce = false;
            // As in moved(): keep the fallback geometry current so a window resized by
            // the user still reports its real size once the peer is gone.
            rememberNativeBounds();
            sizeChangedListeners.fireActionEvent(new ActionEvent(this, w, h));
            fireWindowEvent(WindowEvent.Type.Resized);
        }
        repaint();
    }

    /// {@inheritDoc}
    ///
    /// Matches `Form`: once the content pane has been wrapped in a layered pane the
    /// wrapper is the pane, since the content is no longer a direct child. The whole
    /// window overlay is deliberately not returned here -- see
    /// `#getActualPane(int, int)`.
    @Override
    Container getActualPane() {
        if (layeredPane != null) {
            return layeredPane.getParent();
        }
        return contentPane;
    }

    /// The pane a pointer at the given point should be dispatched into.
    ///
    /// The whole window overlay covers the window, so making it the hit testing root
    /// whenever it exists would swallow every click -- including over empty parts of
    /// it -- and leave the content and the title unresponsive for as long as anything
    /// had ever installed a layer. `Form` solves this by consulting the overlay only
    /// where it has something interactive, and this does the same.
    private Container getActualPane(int x, int y) {
        if (windowLayeredPane != null && windowLayeredPane.getResponderAt(x, y) != null) {
            return windowLayeredPane;
        }
        return getActualPane();
    }

    // ---- pointer dispatch ---------------------------------------------------------

    /// {@inheritDoc}
    ///
    /// A `Container` has no hit testing of its own -- `Form` does that work itself --
    /// so a `Window` has to as well, or a press would never reach the component under
    /// it. This is the same walk `Form` performs, without the menu bar special case a
    /// window has no equivalent of.
    @Override
    public void pointerPressed(int x, int y) {
        // The gesture starts here, before any callback below can run, because those
        // callbacks are free to put an overlay up too -- a context menu handler and a
        // stylus listener both are. Starting it further down meant the flag they raised
        // by taking the pointer was cleared again a moment later, and the press carried
        // on into UI that had not existed when the pen or finger went down.
        initialPressX = x;
        initialPressY = y;
        currentPointerPress = new Object();
        // A real press starts a real gesture again.
        gestureCancelled = false;
        dragged = null;
        // A secondary (right / stylus barrel) press is a context menu request first,
        // exactly as on a Form. Without this a right click in a window never reached
        // the component's context menu listener, and an unconsumed right press could
        // then activate the component as an ordinary click.
        if (Display.getInstance().getPointerButton() == PointerEvent.BUTTON_SECONDARY) {
            Component ctxCmp = resolveComponentAt(x, y);
            if (ctxCmp != null && ctxCmp.fireContextMenu(x, y)) {
                return;
            }
        }
        // Surfaced at the top level so addStylusListener fires regardless of which
        // component is under the pen, exactly as Form does it.
        if (Display.getInstance().isStylusPointer()) {
            Component stylusCmp = resolveComponentAt(x, y);
            if (stylusCmp != null) {
                stylusCmp.fireStylusEvent(ActionEvent.Type.PointerPressed, x, y);
            }
        }
        // Listeners registered on the window itself can consume the event. They run
        // *after* the context menu and stylus dispatches above, which is Form's
        // order: a consuming pressed listener must not be able to suppress a right
        // click's context menu or a pen's stylus event.
        // Without this block at all, addPointerPressedListener on a Window never
        // fired -- and material pull to refresh broke with it, since Component
        // installs its refresh listeners on the top level.
        // Recorded before the listeners run, which is Form's order and matters for the
        // same reason the framework records its own press before dispatching: a pressed
        // listener can enter a nested event loop -- showModal() does -- and the matching
        // physical release is then processed inside it. With the handle created
        // afterwards that nested release found no gesture to clear, and this method then
        // installed a fresh press whose release had already happened, leaving the
        // component latched until some later gesture freed it.
        if (firePointerEvent(POINTER_SCOPE_PRESSED, pointerPressedListeners,
                new ActionEvent(this, ActionEvent.Type.PointerPressed, x, y))) {
            return;
        }
        // Before the cancelled-gesture return below, not after it. A press dismisses any
        // tooltip so it cannot linger over a drag image or be stranded when the gesture
        // rebuilds the UI, as on a Form -- and a press that puts an overlay up is exactly
        // when a pending hover timer would otherwise go on to build a tooltip for a
        // component the overlay now covers.
        if (TooltipManager.getInstance() != null) {
            TooltipManager.getInstance().clearTooltip();
        }
        if (gestureCancelled) {
            // A listener put an overlay up without consuming the press -- showing a
            // dialog from a press is routine, and a blocking progress dialog goes up
            // while the finger is still down. pushPointerInputScope ended the gesture
            // for exactly that reason, and carrying on to hit testing would undo it:
            // the walk below resolves the overlay that was not there when the finger
            // went down and makes it the release target, so the lift activates or
            // dismisses UI this press never touched.
            return;
        }
        Component cmp = resolveComponentAt(x, y);
        // Gated exactly as Form.pointerPressed gates it. Many components -- Button
        // among them -- override pointerPressed without checking isEnabled
        // themselves, relying on the top level never to call them, so dispatching
        // unconditionally left a disabled button entering its pressed state and
        // firing its action on release. Leaving pressedCmp null for a disabled
        // component also keeps the drag and release paths off it, since both start
        // from pressedCmp.
        if (cmp != null && isCurrentlyScrolling(cmp)) {
            // A press landing on a container that is still gliding stops the scroll and
            // hands the gesture to the user, which is what Form.resumeDragAfterScrolling
            // does (issue #2352). Stopping the motion and returning was only half of it:
            // pressedCmp stayed null, so every drag packet in the same physical gesture
            // had no target and the user could not take the scroll over without lifting
            // and pressing again.
            cancelScrolling(cmp);
            cmp.initDragAndDrop(x, y);
            // The component the scroll is handed to, so the rest of this physical
            // gesture has a target. Form gets there differently -- its drag path
            // re-resolves the component under the pointer when it has no pressed one --
            // but this window's drag path dispatches through pressedCmp, and giving it
            // the same fallback changed routing for every gesture, not just this one.
            pressedCmp = cmp;
            pointerPressedAgainDuringDrag = true;
            // Re-entered through this window rather than Display.pointerDragged(), which
            // Form uses: that one is the main surface's path and would deliver the drag
            // to the current Form instead of here.
            Desktop.getInstance().windowPointerDragged(getWindowId(),
                    new int[] { x }, new int[] { y });
            return;
        }
        if (cmp != null && cmp.isEnabled()) {
            pressedCmp = cmp;
            // Drag and drop has to be primed on the press, as Form does in every one
            // of its dispatch branches: Component.pointerDragged checks
            // dragAndDropInitialized and silently does nothing without it, so a
            // draggable component simply could not be dragged inside a window.
            cmp.initDragAndDrop(x, y);
            if (!cmp.isDragAndDropInitialized()) {
                Container draggableCnt = cmp.getParent();
                while (draggableCnt != null && !draggableCnt.isDraggable()) {
                    draggableCnt = draggableCnt.getParent();
                }
                if (draggableCnt != null && draggableCnt.isDraggable()
                        && !(draggableCnt instanceof TopLevelContainer)) {
                    draggableCnt.initDragAndDrop(x, y);
                }
            }
            LeadUtil.pointerPressed(cmp, x, y);
            // Not while a wheel gesture is being synthesized: dragWheelStep disables
            // only the deepest hit component, so a focusable lead parent resolved
            // here would still take focus and merely scrolling over a lead-based
            // control would steal the keyboard. Form and LeadUtil both guard on this.
            if (cmp.isFocusable() && !Display.impl.isScrollWheeling()) {
                setFocused(cmp);
            }
            tactileTouchVibe(x, y, cmp);
        } else {
            pressedCmp = null;
        }
    }

    /// {@inheritDoc}
    @Override
    public void pointerDragged(int x, int y) {
        // Not once the gesture has been taken away. This resolves the component under
        // the pointer afresh, so after an overlay took the pointer it hit tested into
        // that overlay and handed it the rest of a gesture whose press it never saw --
        // a stylus press that puts a dialog up would have gone on stroking into the
        // dialog. Only the continuation is suppressed; the bookkeeping below still runs,
        // so the flags this gesture set are cleared as they always were.
        if (Display.getInstance().isStylusPointer() && !gestureCancelled) {
            Component stylusCmp = resolveComponentAt(x, y);
            if (stylusCmp != null) {
                stylusCmp.fireStylusEvent(ActionEvent.Type.PointerDrag, x, y);
            }
        }
        // A press that landed on a native drag source becomes an operating system drag
        // here, exactly as it does on a Form, once it has moved far enough to be a drag
        // rather than a click. The platform owns the gesture from that point.
        if (NativeDragAndDrop.pointerDragged(x, y)) {
            return;
        }
        // Read and cleared here, exactly as Form does: the flag describes the drag that
        // took a momentum scroll over, and leaving it set would tell every later drag in
        // the session that it too continued out of a glide.
        boolean pressedDuringDrag = pointerPressedAgainDuringDrag;
        pointerPressedAgainDuringDrag = false;
        ActionEvent dragEvent = new ActionEvent(this, ActionEvent.Type.PointerDrag, x, y);
        dragEvent.setPointerPressedDuringDrag(pressedDuringDrag);
        if (firePointerEvent(POINTER_SCOPE_DRAGGED, pointerDraggedListeners, dragEvent)) {
            return;
        }
        if (gestureCancelled) {
            // The same rule as the other three dispatch points: a drag listener is free
            // to put an overlay up, and the gesture ends when that overlay takes the
            // pointer. The targets are already cleared, so this only stops autoRelease
            // acting for a gesture nobody owns any more.
            return;
        }
        autoRelease(x, y);
        Component target = dragged != null ? dragged : pressedCmp;
        if (target != null) {
            LeadUtil.pointerDragged(target, x, y);
        }
    }

    /// {@inheritDoc}
    ///
    /// The multi pointer form, which is how a pinch reaches the component under the
    /// fingers. Without it `Component`'s version runs instead: it tests the pinch on
    /// the window itself and then collapses the event to a single coordinate, so the
    /// pressed child gets an ordinary one-finger drag and never its `pinch` callbacks.
    @Override
    public void pointerDragged(int[] x, int[] y) {
        // The same hook the scalar overload runs, and the one an ordinary one-finger drag
        // actually reaches: Display wraps a single pointer into one-element arrays and
        // dispatches them here, and this overload is a separate implementation rather than a
        // call to the scalar one. With the hook only there a gesture never began a native drag
        // on any port that starts one itself.
        //
        // One pointer only: a second finger makes this a pinch or a two-finger scroll, which
        // is not a drag to hand to the operating system -- and it spends the press that
        // staged one, because the gesture has become something else. Merely skipping the
        // hook left it staged for the next one-finger movement to start.
        if (x.length > 1) {
            NativeDragAndDrop.gestureCancelled();
        } else if (NativeDragAndDrop.pointerDragged(x[0], y[0])) {
            return;
        }
        // The same listener block the scalar overload runs. Adding it there only
        // meant a gesture stopped notifying window listeners the moment it became
        // multi touch, which is where pull to refresh loses its updates.
        ActionEvent multiDragEvent =
                new ActionEvent(this, ActionEvent.Type.PointerDrag, x[0], y[0]);
        // Reported but not cleared here, which is what Form's multi-pointer path
        // does -- the scalar path above owns the reset.
        multiDragEvent.setPointerPressedDuringDrag(pointerPressedAgainDuringDrag);
        if (firePointerEvent(POINTER_SCOPE_DRAGGED, pointerDraggedListeners, multiDragEvent)) {
            return;
        }
        autoRelease(x[0], y[0]);
        Component target = dragged != null ? dragged : pressedCmp;
        if (target != null) {
            LeadUtil.pointerDragged(target, x, y);
        }
    }


    /// {@inheritDoc}
    @Override
    public void pointerReleased(int x, int y) {
        final boolean hoverOnRelease = HoverTracker.canHoverOnRelease();
        // Not once the gesture has been taken away. This resolves the component under
        // the pointer afresh, so after an overlay took the pointer it hit tested into
        // that overlay and handed it the rest of a gesture whose press it never saw --
        // a stylus press that puts a dialog up would have gone on stroking into the
        // dialog. Only the continuation is suppressed; the bookkeeping below still runs,
        // so the flags this gesture set are cleared as they always were.
        // A press that never became a drag releases the operation the press staged, so a
        // later gesture somewhere else cannot start the drag this one declined to.
        //
        // Before the stylus callback, for the same reason the teardown below carries a
        // token: that callback is application code and may enter a nested event loop in
        // which a fresh press stages an operation of its own. Clearing afterwards threw
        // *that* gesture's staging away, and the drag it was about to become never
        // started.
        NativeDragAndDrop.pointerReleased(getCurrentPointerPress(), x, y);
        if (Display.getInstance().isStylusPointer() && !gestureCancelled) {
            Component stylusCmp = resolveComponentAt(x, y);
            if (stylusCmp != null) {
                stylusCmp.fireStylusEvent(ActionEvent.Type.PointerReleased, x, y);
            }
        }
        // The token identifying *this* gesture. A release handler may enter
        // invokeAndBlock, whose nested event loop can dispatch a fresh press in this
        // same window before the handler returns; tearing down unconditionally then
        // erases the replacement gesture's target rather than this one's.
        final Object releasing = currentPointerPress;
        // Captured before the listeners run, not after. A listener can enter
        // invokeAndBlock, whose nested loop dispatches a fresh press in this window
        // and replaces these fields; resolving the target afterwards released the
        // *replacement* gesture's component, activating it with no native release of
        // its own.
        final Component releasingDragged = dragged;
        final Component releasingPressed = pressedCmp;
        {
            ActionEvent e = new ActionEvent(this, ActionEvent.Type.PointerReleased, x, y);
            if (firePointerEvent(POINTER_SCOPE_RELEASED, pointerReleasedListeners, e)) {
                // A drag that was actually activated still has to be finished, or the
                // component stays hidden and the drop never runs -- Form does the
                // same on its consumed path.
                if (releasingDragged != null && releasingDragged.isDragAndDropInitialized()) {
                    LeadUtil.dragFinished(releasingDragged, x, y);
                }
                // Still cleared: the gesture is over regardless of who handled it,
                // and leaving these set would strand the next press.
                endGesture(releasing);
                refreshHoverAfterRelease(x, y, hoverOnRelease);
                return;
            }
        }
        if (gestureCancelled) {
            // A release listener put an overlay up without consuming the event. The
            // gesture it belonged to ended as that overlay took the pointer, so the
            // component captured before the listeners ran must not be given the release
            // -- it would act on a lift the overlay has already claimed.
            if (releasingDragged != null && releasingDragged.isDragAndDropInitialized()) {
                LeadUtil.dragFinished(releasingDragged, x, y);
            }
            endGesture(releasing);
            refreshHoverAfterRelease(x, y, hoverOnRelease);
            return;
        }
        Component target = releasingDragged != null ? releasingDragged : releasingPressed;
        if (target != null) {
            if (releasingDragged != null && releasingDragged.isDragAndDropInitialized()) {
                // An activated drag ends with dragFinished, not pointerReleased.
                // Component hides the component when the drag activates and only
                // dragFinishedImpl restores it, clears the top level's dragged
                // component and runs the drop callbacks -- so releasing through the
                // ordinary path left the component invisible and the drop unfinished.
                LeadUtil.dragFinished(releasingDragged, x, y);
            } else {
                LeadUtil.pointerReleased(target, x, y);
            }
        }
        endGesture(releasing);
        refreshHoverAfterRelease(x, y, hoverOnRelease);
    }

    /// Catches hover up at the end of a gesture, the way Form.pointerReleased does.
    ///
    /// Hover is not tracked while a drag is in progress, and a pointer that stops moving
    /// after the release produces no further motion event, so the component hovered when the
    /// drag began would stay lit and the one under the pointer now would never light up.
    /// Resolved rather than dispatched, so a release raises no tooltip of its own.
    ///
    /// Called from each of this method's three exits rather than once at the bottom: two of
    /// them return early, and a single call after the last endGesture is reached by neither
    /// -- which is exactly how the same catch-up in Form started out as dead code.
    private void refreshHoverAfterRelease(int x, int y, boolean hoverOnRelease) {
        // A release callback can hide a reusable window; cancellation has already
        // cleared its hover, and catch-up must not restore it on the hidden surface.
        if (!hoverOnRelease || !isTopLevelShowing()) {
            return;
        }
        Component after = hoverTargetAt(x, y);
        hoverTracker.pointerOver(after == null ? null : LeadUtil.leadParentImpl(after), x, y);
    }

    /// Clears the pressed state for the gesture identified by `token`, and only that
    /// gesture. A newer press installed during nested dispatch carries a different
    /// token and is left alone.
    private void endGesture(Object token) {
        if (currentPointerPress != token) { //NOPMD CompareObjectsWithEquals
            return;
        }
        pressedCmp = null;
        dragged = null;
        currentPointerPress = null;
    }

    /// Cancels a press once the pointer leaves the pressed component's release
    /// radius, the same way `Form` does it.
    ///
    /// Without this a button pressed in a window, dragged outside it and released
    /// still fired its action: the window kept forwarding to the pressed component
    /// and nothing ever cancelled the press. The list this consumes was here from
    /// the start but nothing filled it, because `Button` registered through
    /// `Component#getComponentForm()`, which is null inside a window.
    private void autoRelease(int x, int y) {
        if (componentsAwaitingRelease != null && componentsAwaitingRelease.size() == 1) {
            // special case allowing drag within a button
            Component atXY = LeadUtil.leadParentImpl(getComponentAt(x, y));
            Component pendingC = componentsAwaitingRelease.get(0);
            if (pendingC != null) {
                pendingC = LeadUtil.leadParentImpl(pendingC);
            }
            Component pendingCLead = LeadUtil.leadComponentImpl(pendingC);
            if (atXY != pendingC) { //NOPMD CompareObjectsWithEquals
                if (pendingCLead instanceof ReleasableComponent) {
                    ReleasableComponent rc = (ReleasableComponent) pendingCLead;
                    int relRadius = rc.getReleaseRadius();
                    if (relRadius > 0) {
                        Rectangle r = new Rectangle(
                                pendingC.getAbsoluteX() - relRadius,
                                pendingC.getAbsoluteY() - relRadius,
                                pendingC.getWidth() + relRadius * 2,
                                pendingC.getHeight() + relRadius * 2
                        );
                        if (!r.contains(x, y)) {
                            componentsAwaitingRelease = null;
                            LeadUtil.dragInitiated(pendingC);
                        }
                        return;
                    }
                    componentsAwaitingRelease = null;
                    LeadUtil.dragInitiated(pendingC);
                }
            } else if (pendingCLead instanceof ReleasableComponent
                    && ((ReleasableComponent) pendingCLead).isAutoRelease()) {
                componentsAwaitingRelease = null;
                LeadUtil.dragInitiated(pendingC);
            }
        }
    }

    /// {@inheritDoc}
    ///
    /// The keyboard counterpart of `#longPointerPress(int, int)`, and broken the same
    /// way: `Display` dispatches a long key press to the top level, `Component`'s
    /// implementation is empty, so holding a key inside a window reached nothing.
    /// Found by checking what else shares that dispatch site rather than waiting for
    /// it to be reported.
    @Override
    protected void longKeyPress(int keyCode) {
        // The scope this key went down in, exactly as the repeat and release paths ask.
        // The timer that brings us here is armed by the press and fires later, so a
        // handler that opened or dismissed an overlay in between has changed which
        // control is focused: without this the long press lands on whatever the change
        // exposed, a control that never saw the key go down.
        Integer held = Integer.valueOf(keyCode);
        if (keyPressScopes != null && keyPressScopes.containsKey(held)
                && keyPressScopes.get(held) != keyInputScope) { //NOPMD CompareObjectsWithEquals
            return;
        }
        if (focused != null && focused.getTopLevelContainer() == this) { //NOPMD CompareObjectsWithEquals
            focused.longKeyPress(keyCode);
        }
    }

    /// {@inheritDoc}
    ///
    /// `Component`'s implementation only fires listeners attached to this window, so
    /// without this a long press on a button inside a window reached nothing --
    /// neither the component nor its context menu.
    @Override
    public void longPointerPress(int x, int y) {
        if (gestureCancelled) {
            // The press this would have completed was taken away by an overlay, so
            // there is nothing here to hold down.
            return;
        }
        // Listeners registered on the window itself run first and can consume the
        // gesture, the same order Form uses. Forwarding to the child without this
        // silently dropped every addLongPressListener attached to the window.
        if (firePointerEvent(POINTER_SCOPE_LONG_PRESS, longPressListeners,
                new ActionEvent(this, ActionEvent.Type.LongPointerPress, x, y))) {
            return;
        }
        if (gestureCancelled) {
            // A long press listener put an overlay up without consuming the event, and
            // the hold it would have completed went with the pointer. Carrying on would
            // hand the context menu or the long press to the overlay that has just
            // appeared under the finger.
            return;
        }
        // A long press is the touch equivalent of a right click, so it is a context
        // menu request next, exactly as on a Form.
        Component ctxCmp = resolveComponentAt(x, y);
        if (ctxCmp != null && ctxCmp.fireContextMenu(x, y)) {
            return;
        }
        Component target = pressedCmp != null ? pressedCmp : focused;
        if (target != null && target.contains(x, y)
                && target.getTopLevelContainer() == this) { //NOPMD CompareObjectsWithEquals
            LeadUtil.longPointerPress(target, x, y);
        }
    }

    /// This window's key-repeat and long-press timers. Fields, for the same reason the
    /// gesture state is: a window that goes away takes them with it, and nothing has to
    /// remember to hand a slot back.
    private boolean keyRepeatArmed;
    private boolean keyLongPressArmed;
    private int keyRepeatValue;
    private long keyRepeatNext;
    private long keyLongPressStart;
    private boolean longPointerArmed;
    private int longPointerX;
    private int longPointerY;
    private long longPointerStart;

    /// The container in this window that accepted the current press, so its release
    /// reaches the same place. A field rather than an entry in a table keyed by window,
    /// for the same reason as everything else here.
    private Container pointerPressTarget;

    void rememberPointerPress(Container target) {
        pointerPressTarget = target;
    }

    /// Returns the pending press target and clears it, so a release consumes it.
    Container takePointerPressTarget() {
        Container out = pointerPressTarget;
        pointerPressTarget = null;
        return out;
    }

    boolean hasPointerPressTarget() {
        return pointerPressTarget != null;
    }

    /// Arms key repeat and long key press for a press this window accepted.
    void chargeKeyRepeat(int keyCode, boolean armed, long now, long firstRepeatAt) {
        keyRepeatArmed = armed;
        keyLongPressArmed = armed;
        keyRepeatValue = keyCode;
        keyLongPressStart = now;
        keyRepeatNext = firstRepeatAt;
    }

    /// Cancels repeat for one key code, used when that key's release arrived
    /// somewhere else.
    void cancelKeyRepeatForCode(int keyCode) {
        if (keyRepeatValue == keyCode) {
            cancelKeyRepeat();
        }
    }

    /// Drops the repeat a press armed, keeping its long-press timer.
    void disarmKeyRepeatOnly() {
        keyRepeatArmed = false;
    }

    void cancelKeyRepeat() {
        keyRepeatArmed = false;
        keyLongPressArmed = false;
    }

    boolean hasKeyRepeatArmed() {
        return keyRepeatArmed || keyLongPressArmed;
    }

    /// True while both are still pending, which is what tells the event loop it may
    /// not go to sleep yet.
    boolean hasKeyRepeatAndLongPressArmed() {
        return keyRepeatArmed && keyLongPressArmed;
    }

    /// Arms the long pointer press for a press this window accepted.
    void chargeLongPointerPress(int x, int y) {
        longPointerArmed = true;
        longPointerX = x;
        longPointerY = y;
        longPointerStart = System.currentTimeMillis();
    }

    void cancelLongPointerPress() {
        longPointerArmed = false;
    }

    boolean hasLongPointerArmed() {
        return longPointerArmed;
    }

    /// Fires whichever of this window's timers are due. Called once per paint pass
    /// from the event loop, with the loop's clock so every surface agrees on the time.
    void serviceInputTimers(long now, int longPressInterval) {
        if (!nativeVisible || disposing) {
            return;
        }
        // A window the user cannot reach must not go on receiving the repeats and long
        // presses a still-held key armed before it was blocked. The routing helper this
        // replaced made the same check, and dropping it here would have delivered input
        // to a window sitting behind a modal.
        if (Desktop.getInstance().isWindowInputBlocked(getWindowId())) {
            return;
        }
        if (keyRepeatArmed && keyRepeatNext <= now) {
            keyRepeated(keyRepeatValue);
            int keyRepeatNextIntervalTime = 10;
            keyRepeatNext = now + keyRepeatNextIntervalTime;
        }
        if (keyLongPressArmed && longPressInterval <= now - keyLongPressStart) {
            keyLongPressArmed = false;
            longKeyPress(keyRepeatValue);
        }
        if (longPointerArmed && longPressInterval <= now - longPointerStart) {
            longPointerArmed = false;
            longPointerPress(longPointerX, longPointerY);
        }
    }

    /// The recent pointer path in this window, created on first use because a window
    /// that never sees a drag has no reason to hold the ring.
    PointerDragHistory dragHistory() {
        if (dragHistory == null) {
            dragHistory = Display.getInstance().newDragHistory();
        }
        return dragHistory;
    }

    /// Records a position in the current gesture.
    void recordDrag(int x, int y, int timestamp) {
        dragHistory().record(x, y, timestamp);
    }

    /// Forgets the previous gesture so a new press does not fling with its speed.
    void resetDragHistory() {
        if (dragHistory != null) {
            dragHistory.reset();
        }
    }

    /// Whether a drag happened during the gesture currently in this window.
    boolean hasDragOccured() {
        return dragOccured;
    }

    void setDragOccured(boolean value) {
        dragOccured = value;
    }

    /// The fling speed of the gesture in this window. Named apart from
    /// Component.getDragSpeed(boolean), which this class inherits and which means the
    /// speed of the component's own drag.
    float windowDragSpeed(boolean yAxis) {
        return dragHistory().speed(Display.impl, yAxis);
    }

    /// Records a press that has not been released or dragged, with the point it went
    /// down at, for the pureTouch selection test.
    void setSelectionPressed(boolean value, int x, int y) {
        selectionPressed = value;
        if (value) {
            selectionPressedX = x;
            selectionPressedY = y;
        }
    }

    /// Whether this window holds a press that should still show selection on the
    /// given component. The component is tested against this window's own press
    /// coordinates -- window coordinates are window relative, so another window's
    /// pointer position is not merely the wrong point but a point in a different
    /// space.
    @Override
    boolean showsSelectionFor(Component c) {
        return selectionPressed && c.contains(selectionPressedX, selectionPressedY);
    }

    /// Whether this window holds a press at all, which is what the component-less
    /// selection query asks.
    boolean hasSelectionPressed() {
        return selectionPressed;
    }

    /// Stops any glide still running in the pressed component's ancestors, so the
    /// press can take the scroll over. The counterpart of `isCurrentlyScrolling`,
    /// ported from `Form.cancelScrolling`.
    private void cancelScrolling(Component cmp) {
        Container parent = cmp.getParent();
        while (parent != null) {
            if (parent.draggedMotionX != null || parent.draggedMotionY != null) {
                parent.draggedMotionX = null;
                parent.draggedMotionY = null;
            }
            parent = parent.getParent();
        }
    }

    /// Set when a press landed on a still-gliding container and took the scroll over.
    /// Reported to drag listeners the way `Form` reports it, so a listener can tell a
    /// fresh drag from one that continued out of a momentum scroll.
    private boolean pointerPressedAgainDuringDrag;

    /// Whether any ancestor of the pressed component is still gliding from a
    /// previous drag. Ported from `Form`, which swallows the press in that case so a
    /// tap stops the scroll instead of starting an interaction.
    private boolean isCurrentlyScrolling(Component cmp) {
        Container parent = cmp.getParent();
        while (parent != null) {
            if (parent.draggedMotionX != null || parent.draggedMotionY != null) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    /// Haptic feedback for a press on a component that asks for it, as `Form` does.
    private void tactileTouchVibe(int x, int y, Component cmp) {
        if (tactileTouchDuration < 0) {
            // Resolved on first use rather than in a constructor: the look and feel a
            // window should follow is the one in effect when it is interacted with.
            tactileTouchDuration = getUIManager().getLookAndFeel().getTactileTouchDuration();
        }
        if (tactileTouchDuration > 0 && cmp.isTactileTouch(x, y)) {
            Display.getInstance().vibrate(tactileTouchDuration);
        }
    }

    /// Ends every gesture in flight because the window has left the user's reach.
    ///
    /// Called from every path that does that -- `#hide()`, a native minimize through
    /// `#hideNotify()`, `#dispose()`, and losing focus to another application --
    /// rather than from whichever one was last reported. Losing focus counts: the
    /// key-up goes to whoever has focus now, so a held key would otherwise repeat
    /// here forever. A window that goes away mid-gesture leaves three kinds of state
    /// behind, and all three have to be undone together:
    ///
    /// an activated drag and drop, whose component `Component` has already hidden and
    /// which only `dragFinishedImpl` restores; a pressed component, latched in its
    /// pressed state with no release coming; and the framework's own recorded targets
    /// and timers, which otherwise keep firing into a tree nobody can see.
    void cancelPendingInput() {
        // Hide/minimize shares this path with disposal, including HIDE_ON_CLOSE.
        hoverTracker.pointerOver(null, -1, -1);
        TooltipManager tooltip = TooltipManager.getInstance();
        if (tooltip != null) {
            // Hidden/reusable windows retain their tree; cancel its tooltip now,
            // without dismissing an anchor in another window sharing the manager.
            tooltip.clearTooltipFor(this);
        }
        // Held keys never arrive as releases once the window has gone, so their
        // recorded scopes would sit here until some later press happened to reuse the
        // same key code.
        keyPressScopes = null;
        if (dragged != null && dragged.isDragAndDropInitialized()) {
            // Finished outside the window so no drop target is found: the user never
            // completed the drag, the window simply went away. This still restores
            // the component's visibility and clears the drag flags.
            LeadUtil.dragFinished(dragged, -1, -1);
        }
        // dragInitiated is the existing "ended without completing" primitive -- it
        // resets the pressed state without firing the action.
        if (pressedCmp != null) {
            LeadUtil.dragInitiated(pressedCmp);
        }
        if (focused != null && focused != pressedCmp) { //NOPMD CompareObjectsWithEquals
            LeadUtil.dragInitiated(focused);
        }
        pressedCmp = null;
        dragged = null;
        currentPointerPress = null;
        // And what a press on this window staged for the operating system. This is the path a
        // window being hidden, minimized or disposed takes, and it delivers no release -- so
        // without it the gesture stayed staged on a window nobody can see, for the next press
        // that never reaches initDragAndDrop, or the platform's own recognizer, to start a
        // drag carrying its payload. cancelPointerGesture has always done this for the other
        // kind of cancellation; this is the one for a window going away.
        NativeDragAndDrop.topLevelInputCancelled(this);
        Display.getInstance().windowInputCancelled(this);
    }

    Component hoverTargetAt(int x, int y) {
        // Keep this check specific to hover: captured drag/release dispatch can still
        // target a pressed component outside the window. A leave must not hover its root.
        Container actual = getActualPane(x, y);
        return actual != null && actual.contains(x, y) ? resolveComponentAt(x, y) : null;
    }

    private Component resolveComponentAt(int x, int y) {
        Component cmp = getActualPane(x, y).getComponentAt(x, y);
        while (cmp != null && cmp.isIgnorePointerEvents()) {
            cmp = cmp.getParent();
        }
        if (cmp == null) {
            return null;
        }
        return LeadUtil.leadParentImpl(cmp);
    }

    /// {@inheritDoc}
    @Override
    Object getCurrentPointerPress() {
        return currentPointerPress;
    }

    /// {@inheritDoc}
    @Override
    int getInitialPressX() {
        return initialPressX;
    }

    /// {@inheritDoc}
    @Override
    int getInitialPressY() {
        return initialPressY;
    }

    /// {@inheritDoc}
    @Override
    Component getDraggedComponent() {
        return dragged;
    }

    /// {@inheritDoc}
    @Override
    void setDraggedComponent(Component dragged) {
        this.dragged = LeadUtil.leadParentImpl(dragged);
    }

    private void initFocused() {
        if (focused == null) {
            // The blocking overlay first when there is one, then the content. Unlike
            // Form.initFocused this used to search the content pane only, so a window
            // with a modal dialog over it would hand focus straight back to a control
            // underneath the dialog.
            Component first = keyInputScope != null
                    ? keyInputScope.findFirstFocusable() : null;
            if (first == null && keyInputScope == null) {
                first = getActualPane().findFirstFocusable();
            }
            if (first != null) {
                setFocused(first);
            }
        }
    }

    /// The container that owns the keyboard while it is set, or null when the whole
    /// window does.
    ///
    /// A hosted modal dialog covers the window and swallows presses through its scrim,
    /// but keys are dispatched to whatever the window last focused -- which is a
    /// control underneath it. A dialog with nothing focusable of its own, which is
    /// exactly what InfiniteProgress builds, therefore left the button or text field
    /// behind it fully operable from the keyboard.
    private Container keyInputScope;

    /// Every container currently claiming the keyboard, innermost last.
    ///
    /// A stack rather than a saved value per claimant, because overlays do not
    /// necessarily close in the order they opened: a timed dialog can expire while a
    /// newer one is still up. With each claimant remembering "what was in force when I
    /// arrived", that older dialog would put its own answer back over the newer one's,
    /// and the newer one would later restore a scope pointing at a hierarchy that had
    /// already been detached -- leaving keys going into dead components. Removing an
    /// entry from anywhere in a stack has none of those problems.
    private ArrayList<Container> keyInputScopes;

    /// What had focus before the first of those claimants arrived, so it can be given
    /// focus back once the last of them leaves. Held here rather than by each claimant
    /// for the same reason as the stack itself: a claimant records whatever the one
    /// below it had focused, which by the time it leaves is usually a component that
    /// has already been detached.
    private Component preKeyInputScopeFocus;

    /// The container currently owning the keyboard, or null.
    Container getKeyInputScope() {
        return keyInputScope;
    }

    /// Claims the keyboard for a container.
    ///
    /// #### Parameters
    ///
    /// - `scope`: the container that owns keys until it releases them
    void pushKeyInputScope(Container scope) {
        if (scope == null) {
            return;
        }
        if (keyInputScopes == null) {
            keyInputScopes = new ArrayList<Container>();
            preKeyInputScopeFocus = getFocused();
        }
        keyInputScopes.add(scope);
        applyKeyInputScope();
    }

    /// Releases a claim, wherever it sits in the stack.
    ///
    /// #### Parameters
    ///
    /// - `scope`: the container releasing the keyboard
    void removeKeyInputScope(Container scope) {
        if (keyInputScopes == null || scope == null) {
            return;
        }
        keyInputScopes.remove(scope);
        Component restoreFocusTo = null;
        if (keyInputScopes.isEmpty()) {
            keyInputScopes = null;
            restoreFocusTo = preKeyInputScopeFocus;
            preKeyInputScopeFocus = null;
        }
        applyKeyInputScope();
        // Only once nothing is left holding the keyboard, and only if what held focus
        // then is still part of this window -- a claimant can take its own content away
        // with it, and focusing a detached component silently eats every later key.
        if (restoreFocusTo != null && contains(restoreFocusTo)) {
            setFocused(restoreFocusTo);
        }
    }

    /// Every container currently claiming the pointer, innermost last. A stack for the
    /// same reason the keyboard one is.
    private ArrayList<Container> pointerInputScopes;

    /// Listeners exempt from that claim: the ones a hosted overlay handed to this
    /// window when it was embedded. They belong to the overlay, so they are the only
    /// pointer listeners that should still run while an overlay owns the pointer.
    ///
    /// Each entry carries the event it was registered for and the overlay it came
    /// from. Both matter: without the event kind a press would run the overlay's
    /// release and drag listeners as well, and without the owner a dialog underneath
    /// the active one would still be hearing presses meant for the one on top.
    private ArrayList<PointerExemption> pointerScopeExempt;

    /// A pointer listener belonging to an embedded overlay rather than to the window.
    private static final class PointerExemption {
        private final int kind;
        private final Container scope;
        private final ActionListener listener;

        PointerExemption(int kind, Container scope, ActionListener listener) {
            this.kind = kind;
            this.scope = scope;
            this.listener = listener;
        }
    }

    /// Pointer-pressed listeners, for `#addPointerScopeExempt(int, Container,
    /// ActionListener)`.
    static final int POINTER_SCOPE_PRESSED = 0;

    /// Pointer-dragged listeners.
    static final int POINTER_SCOPE_DRAGGED = 1;

    /// Pointer-released listeners.
    static final int POINTER_SCOPE_RELEASED = 2;

    /// Long-press listeners.
    static final int POINTER_SCOPE_LONG_PRESS = 3;

    /// Claims the pointer for a container.
    ///
    /// #### Parameters
    ///
    /// - `scope`: the container that owns presses until it releases them
    void pushPointerInputScope(Container scope) {
        if (scope == null) {
            return;
        }
        if (pointerInputScopes == null) {
            pointerInputScopes = new ArrayList<Container>();
        }
        pointerInputScopes.add(scope);
        // Whatever gesture was already in flight ends here. A dialog is routinely shown
        // from a press -- and a blocking progress dialog is shown while the finger is
        // still down -- so the component underneath is left pressed, with this window
        // still holding it as the release target. Suppressing the window's listeners
        // does not help: the release path dispatches through that saved component, so
        // lifting the finger over the new dialog would activate the control behind it.
        cancelPointerGesture();
    }

    /// Ends the gesture this window is currently tracking, without the window-level
    /// notification `#cancelPendingInput()` sends -- that one is for a window going
    /// away, this one is for input changing hands while the window stays put.
    private void cancelPointerGesture() {
        // Whatever the press staged for the operating system goes with it. This is the
        // window's own cancellation -- a press handler putting a dialog up, an overlay
        // taking the pointer -- and it delivers no release, so nothing else clears it. The
        // next motion packet reaches the native hook before the gestureCancelled test below
        // it, and would have started a drag from the component now behind the dialog.
        NativeDragAndDrop.gestureCancelled();
        if (dragged != null && dragged.isDragAndDropInitialized()) {
            // No drop target: the user never completed the drag, something took the
            // pointer away. This still restores visibility and clears the drag flags.
            LeadUtil.dragFinished(dragged, -1, -1);
        }
        if (pressedCmp != null) {
            // The existing "ended without completing" primitive: it resets the pressed
            // state without firing the action, which is the whole point here.
            LeadUtil.dragInitiated(pressedCmp);
        }
        // The awaiting-release list too. It is normally emptied by the release that
        // never comes here, and a stale entry left in it makes the next gesture's list
        // hold two -- which takes autoRelease out of its single-component branch, so
        // dragging off the newly pressed component no longer cancels it.
        clearComponentsAwaitingRelease();
        // The routed press too, or the eventual physical release is delivered to the
        // container that took a press the overlay has since taken over -- and the long
        // press that is still pending would arrive at the overlay having never been
        // pressed on it.
        pointerPressTarget = null;
        gestureCancelled = true;
        pressedCmp = null;
        dragged = null;
        currentPointerPress = null;
        pointerPressedAgainDuringDrag = false;
    }

    /// Releases a pointer claim, wherever it sits in the stack.
    ///
    /// #### Parameters
    ///
    /// - `scope`: the container releasing the pointer
    void removePointerInputScope(Container scope) {
        if (pointerInputScopes == null || scope == null) {
            return;
        }
        pointerInputScopes.remove(scope);
        if (pointerInputScopes.isEmpty()) {
            pointerInputScopes = null;
        }
    }

    /// Whether anything currently claims the pointer.
    ///
    /// #### Returns
    ///
    /// true when no overlay owns presses
    boolean isPointerInputScopeEmpty() {
        return pointerInputScopes == null;
    }

    /// Marks a listener as belonging to an embedded overlay rather than to this window.
    ///
    /// #### Parameters
    ///
    /// - `kind`: which pointer event it was registered for, a `#POINTER_SCOPE_PRESSED`
    ///   constant
    ///
    /// - `scope`: the overlay it belongs to
    ///
    /// - `l`: the listener
    void addPointerScopeExempt(int kind, Container scope, ActionListener l) {
        if (l == null) {
            return;
        }
        if (pointerScopeExempt == null) {
            pointerScopeExempt = new ArrayList<PointerExemption>();
        }
        pointerScopeExempt.add(new PointerExemption(kind, scope, l));
    }

    /// Drops a listener from the exempt set.
    ///
    /// #### Parameters
    ///
    /// - `kind`: which pointer event it was registered for
    ///
    /// - `scope`: the overlay it belongs to
    ///
    /// - `l`: the listener
    void removePointerScopeExempt(int kind, Container scope, ActionListener l) {
        if (pointerScopeExempt == null || l == null) {
            return;
        }
        int count = pointerScopeExempt.size();
        for (int iter = 0; iter < count; iter++) {
            PointerExemption e = pointerScopeExempt.get(iter);
            // All three, the owner included. Two overlays can share a listener instance
            // for the same event, and matching on the pair alone let the one on top
            // delete the entry belonging to the one underneath -- which then had its
            // own listener suppressed for good, once it owned the pointer again.
            if (e.kind == kind && e.scope == scope //NOPMD CompareObjectsWithEquals
                    && e.listener == l) { //NOPMD CompareObjectsWithEquals
                pointerScopeExempt.remove(iter);
                break;
            }
        }
        if (pointerScopeExempt.isEmpty()) {
            pointerScopeExempt = null;
        }
    }

    /// Fires a pointer event to this window's own listeners, honouring any overlay's
    /// claim on the pointer.
    ///
    /// A modal dialog used to replace the surface underneath it, so the surface's
    /// listeners simply never ran. Hosted in a layer the window stays current, and
    /// without this its listeners still fired for presses on the dialog -- one that
    /// consumed the event took the press away from the dialog entirely. Only the
    /// listeners the overlay itself handed over run while it owns the pointer.
    ///
    /// #### Parameters
    ///
    /// - `dispatcher`: this window's listeners for the event, may be null
    ///
    /// - `e`: the event
    ///
    /// #### Returns
    ///
    /// true if the event was consumed
    private boolean firePointerEvent(int kind, EventDispatcher dispatcher, ActionEvent e) {
        if (gestureCancelled) {
            // Before the no-scope branch below, not after it. An overlay that takes the
            // pointer mid-gesture can be gone by the time the drag or the release
            // arrives -- a tooltip, a menu that dismissed itself -- and removing the
            // last scope leaves no scope at all while this gesture is still cancelled.
            // Checked afterwards, the remainder of a gesture nobody is meant to see went
            // to the window's ordinary listeners, so whatever sat behind the overlay
            // acted on a drag or a release whose press it never got. The next press
            // clears the flag, which is where a new gesture is allowed to start.
            return false;
        }
        if (pointerInputScopes == null) {
            if (dispatcher != null && dispatcher.hasListeners()) {
                dispatcher.fireActionEvent(e);
            }
            return e.isConsumed();
        }
        if (pointerScopeExempt != null && dispatcher != null && dispatcher.hasListeners()) {
            // Only this event's listeners, and only the topmost overlay's: the list
            // holds every kind for every overlay that ever handed listeners over, so
            // firing it whole would run release and drag listeners on a press and would
            // reach dialogs stacked underneath the one that owns the pointer.
            Container top = pointerInputScopes.get(pointerInputScopes.size() - 1);
            // A copy: a listener is free to add or remove listeners as it runs.
            ArrayList<PointerExemption> exempt =
                    new ArrayList<PointerExemption>(pointerScopeExempt);
            int count = exempt.size();
            for (int iter = 0; iter < count; iter++) {
                PointerExemption entry = exempt.get(iter);
                if (entry.kind != kind || entry.scope != top) { //NOPMD CompareObjectsWithEquals
                    continue;
                }
                entry.listener.actionPerformed(e);
                if (e.isConsumed()) {
                    break;
                }
            }
        }
        return e.isConsumed();
    }

    /// Whether a listener registered on this window may hear the key being dispatched.
    ///
    /// While an overlay owns the keyboard, only listeners belonging to an input scope
    /// may run: everything else was registered by, or on behalf of, the surface the
    /// overlay is covering. Without this an access key registered by a component in the
    /// content -- an HTML document registers one per accesskey attribute -- still
    /// activated its link or checkbox from underneath a modal dialog.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener about to be given the key
    ///
    /// #### Returns
    ///
    /// true when it may run
    private boolean mayDispatchKeyTo(ActionListener l) {
        return keyInputScope == null || l instanceof ScopedKeyListener;
    }

    /// Whether anything at all currently claims the keyboard.
    ///
    /// #### Returns
    ///
    /// true when no overlay owns keys
    boolean isKeyInputScopeEmpty() {
        return keyInputScopes == null;
    }

    private void applyKeyInputScope() {
        Container scope = keyInputScopes == null ? null
                : keyInputScopes.get(keyInputScopes.size() - 1);
        this.keyInputScope = scope;
        // A dialog installs its scope before show() creates the native peer.
        // Starting an editor here would bind its input session to the main
        // window, since this window has no native surface yet. show() initializes
        // focus once the peer and component hierarchy are ready.
        if (nativePeer != null && scope != null && (focused == null || !scope.contains(focused))) {
            focused = null;
            initFocused();
        }
    }

    /// Whether a key may be dispatched at all.
    ///
    /// #### Returns
    ///
    /// false when a blocking overlay is up and nothing in it can take the key, in
    /// which case the key is dropped rather than reaching what is behind it
    private boolean focusWithinKeyScope() {
        if (keyInputScope == null) {
            return true;
        }
        if (focused != null && keyInputScope.contains(focused)) {
            return true;
        }
        Component first = keyInputScope.findFirstFocusable();
        if (first != null) {
            setFocused(first);
            return true;
        }
        focused = null;
        return false;
    }

    /// {@inheritDoc}
    ///
    /// `Component`'s implementation is empty, so without this a window would receive
    /// hover events and drop them: no tooltips, and no hover state on the components
    /// under the pointer.
    @Override
    public void pointerHover(int[] x, int[] y) {
        if (dragged != null) {
            LeadUtil.pointerHover(dragged, x, y);
            return;
        }
        Component cmp = hoverTargetAt(x[0], y[0]);
        if (cmp != null) {
            cmp = LeadUtil.leadParentImpl(cmp);
        }
        // Publish the new state before callbacks, which can hide the window or
        // remove the target. Null clears the old state on pointer leave.
        hoverTracker.pointerOver(cmp, x[0], y[0]);
        try {
            if (cmp != null) {
                LeadUtil.pointerHover(cmp, x, y);
            }
        } finally {
            hoverTracker.clearDetached(this);
        }
        // The tooltip timer starts here or it never starts at all: this is the only
        // hover dispatch a window has. The manager resolves the surface through
        // getTopLevelContainer() and hosts the tooltip on it, so a tooltip raised from
        // a window appears on that window. Leaving the window must also cancel a pending
        // timer or dismiss a visible tooltip, even though there is no component to query.
        TooltipManager tm = TooltipManager.getInstance();
        if (tm != null) {
            String tip = hoverTracker.isOver(cmp) ? cmp.getTooltip() : null;
            if (tip != null && tip.length() > 0) {
                tm.prepareTooltip(tip, cmp);
            } else {
                tm.clearTooltip();
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public void pointerHoverReleased(int[] x, int[] y) {
        Component cmp = resolveComponentAt(x[0], y[0]);
        if (cmp != null) {
            LeadUtil.pointerHoverReleased(cmp, x, y);
        }
    }

    /// {@inheritDoc}
    @Override
    public void pointerHoverPressed(int[] x, int[] y) {
        Component cmp = resolveComponentAt(x[0], y[0]);
        if (cmp != null) {
            LeadUtil.pointerHoverPressed(cmp, x, y);
        }
    }

    // ---- native visibility ----------------------------------------------------------

    /// {@inheritDoc}
    ///
    /// The platform telling us the window is no longer on screen -- minimized, or
    /// hidden by the window manager. `Container`'s implementation is inert, which
    /// would leave the window counted as visible: it would keep being painted, its
    /// animations would keep the event dispatch thread awake, and a minimized window
    /// that animates would spin the thread forever.
    @Override
    void hideNotify() {
        super.hideNotify();
        if (nativeVisible) {
            nativeVisible = false;
            // Native minimization arrives here rather than through hide(), and the
            // window stays registered either way, so the same cleanup is owed: a held
            // key would otherwise keep repeating into the hidden tree, and the
            // platform may never deliver the release once focus is gone.
            cancelPendingInput();
            // Recorded separately from an explicit hide(): a minimized window is still
            // open, and still modal if it was, so this must not read as "the modal is
            // over" -- see isModalFinished().
            iconified = true;
            // Nothing paints a window that is not on screen, so anything queued on its
            // surface would sit there keeping hasPendingPaints() true.
            clearPaintSurface();
            fireWindowEvent(WindowEvent.Type.Minimized);
        }
    }

    /// {@inheritDoc}
    ///
    /// The platform telling us the window is on screen again. Painting resumes from
    /// here, so the window is repainted in full rather than waiting for something to
    /// dirty it.
    @Override
    void showNotify() {
        super.showNotify();
        if (!nativeVisible && !disposing && nativePeer != null) {
            nativeVisible = true;
            iconified = false;
            fireWindowEvent(WindowEvent.Type.Restored);
            // Minimizing clears nativeVisible, so this window read as not showing while
            // it was down and the snapshot cache was free to evict it to stay under its
            // cap. Nothing else would have rebuilt it: the tree did not change while the
            // window was minimized, so no mutation was ever recorded, and an off-EDT
            // reader is answered with an empty tree on a cache miss -- a screen reader
            // would have found the restored window empty until something unrelated
            // happened to it. Cheap when it was never evicted: the rebuild is one pass
            // over a window that was just put back on screen and repainted in full.
            AccessibilityManager.getInstance().invalidate(this,
                    AccessibilityManager.CHANGE_STRUCTURE);
            repaint();
            Display.getInstance().wakeEdt();
        }
    }

    /// {@inheritDoc}
    @Override
    public <C extends Component> void addComponentAwaitingRelease(C c) {
        if (componentsAwaitingRelease == null) {
            componentsAwaitingRelease = new ArrayList<Component>();
        }
        componentsAwaitingRelease.add(c);
    }

    /// {@inheritDoc}
    @Override
    public <C extends Component> void removeComponentAwaitingRelease(C c) {
        if (componentsAwaitingRelease != null) {
            componentsAwaitingRelease.remove(c);
        }
    }

    /// {@inheritDoc}
    @Override
    public void clearComponentsAwaitingRelease() {
        if (componentsAwaitingRelease != null) {
            componentsAwaitingRelease.clear();
        }
    }

    // ---- key dispatch --------------------------------------------------------------

    /// {@inheritDoc}
    ///
    /// A window dispatches keys itself, exactly as `Form` does. Inheriting
    /// `Container`'s handler instead only forwards to a lead component, so the focused
    /// component would never see a key, arrow traversal would not work and nothing
    /// registered through `#addKeyListener(int, ActionListener)` would ever fire.
    ///
    /// This is the same shape as `Form#keyPressed(int)` minus the menu bar, which a
    /// window does not have: commands reach the desktop menu instead.
    @Override
    public void keyPressed(int keyCode) {
        // Whoever owns the keyboard as the key goes down owns its release, whatever has
        // happened in between. A focused control is free to close the overlay it is in
        // from keyPressed -- a button that acts on the press does exactly that -- and
        // by the time the release arrives the overlay underneath has been uncovered and
        // focused. Sampling the scope at release time finds that one and hands it a
        // release whose press it never saw.
        if (!keyRepeatSynthetic) {
            if (keyPressScopes == null) {
                keyPressScopes = new HashMap<Integer, Container>();
            }
        // Null is a value here, not an absence -- it means the window itself owned the
        // key -- so membership is what says a press is outstanding.
            keyPressScopes.put(Integer.valueOf(keyCode), keyInputScope);
        }
        if (!focusWithinKeyScope()) {
            return;
        }
        if (desktopKeyPressed(keyCode)) {
            return;
        }
        int game = Display.getInstance().getGameAction(keyCode);
        if (focused != null) {
            // Everything below is asked of the component that took the press, not of
            // whatever holds the focus once it returns. The handler is free to move the
            // focus, and a control that closes its dialog on the key down goes further
            // and leaves the field null -- releasing the overlay's claim on the keyboard
            // drops the focus with it. Reading the field again then answers for a
            // component that never saw this key, or dereferences nothing at all.
            Component pressTarget = focused;
            if (pressTarget.isEnabled()) {
                pressTarget.keyPressed(keyCode);
            }
            if (pressTarget.handlesInput()) {
                return;
            }
            if (pressTarget.getTopLevelContainer() == this) { //NOPMD CompareObjectsWithEquals
                updateWindowFocus(game);
            } else {
                // Includes the torn-down case: initFocused honours the key scope, so
                // this settles on the overlay that has just been uncovered.
                focused = null;
                initFocused();
            }
        } else {
            initFocused();
            if (focused == null) {
                getContentPane().moveScrollTowards(game, null);
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public void keyReleased(int keyCode) {
        // The scope gates who the key is delivered to, not whether the window hears it
        // at all: fireKeyEvent is how a hosted dialog receives the back key, so
        // returning early here made a dialog with nothing focusable swallow its own
        // way out.
        // The scope that took the press, when this release belongs to one. Reading it
        // here -- even before the focused component is given the key -- is not enough
        // on its own, because the press handler may already have closed the overlay
        // that owned it.
        Container scopeAtRelease = keyInputScope;
        Integer held = Integer.valueOf(keyCode);
        if (keyPressScopes != null && keyPressScopes.containsKey(held)) {
            // A repeat is a pair synthesized for a key that is still physically down,
            // so it must leave the record alone: consuming it here meant the hardware
            // release still to come found nothing and was handed to whatever was on top
            // by then -- a dialog that timed out under a held arrow key had its release
            // delivered to the surface it uncovered.
            Container pressScope = keyRepeatSynthetic
                    ? keyPressScopes.get(held) : keyPressScopes.remove(held);
            if (!keyRepeatSynthetic && keyPressScopes.isEmpty()) {
                keyPressScopes = null;
            }
            if (pressScope != keyInputScope) { //NOPMD CompareObjectsWithEquals
                // The overlay that took the press has gone, or another has taken the
                // keyboard since. Either way this release is not addressed to whoever
                // holds it now, and delivering it would act twice on one keystroke.
                return;
            }
            scopeAtRelease = pressScope;
        }
        if (focusWithinKeyScope() && focused != null
                && focused.getTopLevelContainer() == this //NOPMD CompareObjectsWithEquals
                && focused.isEnabled()) {
            focused.keyReleased(keyCode);
        }
        dispatchDefaultCommand(keyCode, scopeAtRelease);
        // Against the scope that took the press, for the same reason. The wrappers
        // check who owns the keyboard as they run, and by now the top dialog may have
        // closed itself -- so the one it uncovered would answer a release whose press
        // it never saw.
        keyDispatchScope = scopeAtRelease;
        keyDispatchActive = true;
        try {
            fireKeyEvent(keyCode);
            // Both maps, which is what Form.keyReleased does. Dispatching only the raw
            // code left every game key shortcut on a hosted dialog silently dead.
            fireGameKeyEvent(keyCode);
        } finally {
            keyDispatchActive = false;
            keyDispatchScope = null;
        }
    }

    /// Runs the default command of the overlay holding the keyboard, if a fire key was
    /// released.
    ///
    /// `Form.keyReleased` does this for the surface it owns, and a hosted dialog lost
    /// it: this window forwards a release to the focused component and to the key
    /// listeners and nothing else, so Enter stopped invoking the dialog's default
    /// action -- including the ordinary case where that action is not the focused
    /// control.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the key that was released
    ///
    /// - `scope`: the overlay that owned the keyboard when the key arrived
    private void dispatchDefaultCommand(int keyCode, Container scope) {
        if (Display.getInstance().getGameAction(keyCode) != Display.GAME_FIRE) {
            return;
        }
        // Still the owner, and still the one that owned it when the key arrived. A
        // dialog that has already gone does not get a second bite, and the one it
        // uncovered does not inherit this release.
        if (!(scope instanceof Dialog) || scope != keyInputScope) { //NOPMD CompareObjectsWithEquals
            return;
        }
        Dialog dlg = (Dialog) scope;
        Command defaultCmd = dlg.getDefaultCommand();
        if (defaultCmd != null) {
            defaultCmd.actionPerformed(new ActionEvent(defaultCmd, keyCode));
            // The same call Form.keyReleased makes, which builds the event itself --
            // the no-recurse variant dereferences the one it is handed.
            dlg.actionCommandImpl(defaultCmd);
        }
    }

    /// {@inheritDoc}
    @Override
    public void keyRepeated(int keyCode) {
        // A repeat belongs to the press that started it, on the same terms as the
        // release. If the overlay holding that press has gone -- a timeout under a held
        // key does exactly that -- the repeats still arriving are not addressed to
        // whatever it uncovered. This has to be caught here rather than at the release:
        // Component.keyRepeated runs its own press and release handlers directly, so a
        // repeat forwarded to the newly focused component activates or navigates it
        // without ever passing the scoped guard.
        Integer repeating = Integer.valueOf(keyCode);
        if (keyPressScopes != null && keyPressScopes.containsKey(repeating)
                && keyPressScopes.get(repeating) != keyInputScope) { //NOPMD CompareObjectsWithEquals
            return;
        }
        // Held across the callback below, because both can move while it runs.
        Component target = focused;
        Container scope = keyInputScope;
        if (target == null) {
            synthesizeRepeat(keyCode);
            return;
        }
        if (target.isEnabled()) {
            target.keyRepeated(keyCode);
        }
        // A handler is entitled to end the showing this repeat belongs to -- closing
        // its own dialog from keyRepeated does exactly that -- and doing so retargets
        // the focus and takes the input scope with it. What is left below belongs to
        // the press that started the repeat: read from the field again it would either
        // dereference a focus that is now null, or ask whatever the closed overlay
        // uncovered whether it wants an arrow key, and synthesize one into a surface
        // that never saw the press.
        if (focused != target //NOPMD CompareObjectsWithEquals
                || keyInputScope != scope) { //NOPMD CompareObjectsWithEquals
            return;
        }
        int game = Display.getInstance().getGameAction(keyCode);
        if (!target.handlesInput()
                && (game == Display.GAME_DOWN || game == Display.GAME_UP
                    || game == Display.GAME_LEFT || game == Display.GAME_RIGHT)) {
            synthesizeRepeat(keyCode);
        }
    }

    /// Runs one repeat as the press/release pair `Form` uses, without letting it look
    /// like a keystroke of its own.
    ///
    /// The key is still physically down: its ownership belongs to the press that
    /// started it and has to outlast every repeat, or the hardware release is orphaned.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the key being repeated
    private void synthesizeRepeat(int keyCode) {
        keyRepeatSynthetic = true;
        try {
            keyPressed(keyCode);
            keyReleased(keyCode);
        } finally {
            keyRepeatSynthetic = false;
        }
    }

    /// Whether the press/release pair being dispatched was synthesized for a repeat of
    /// a key that is still down, rather than being a keystroke in its own right.
    private boolean keyRepeatSynthetic;

    /// The overlay that owned the keyboard when each currently-held key went down.
    ///
    /// One entry per key rather than a single slot, because keys overlap: hold A, press
    /// B on a control that closes the dialog, release B, release A. With one slot B's
    /// release consumed it, and A's release was then handed to whatever B had uncovered
    /// even though that surface never saw A go down.
    private HashMap<Integer, Container> keyPressScopes;

    /// A key listener that belongs to an input scope and polices that for itself.
    ///
    /// Everything else registered on a window belongs to whatever the overlay is
    /// covering. On a `Form` that surface stops hearing keys the moment a dialog is
    /// shown, because the dialog becomes the current form; a window has to say so.
    interface ScopedKeyListener extends ActionListener {
    }

    /// Whether a key is being dispatched right now. Distinct from a null scope, which
    /// is a real answer meaning the window itself owned the key rather than any overlay.
    private boolean keyDispatchActive;

    /// The overlay that owned the keyboard when the release being dispatched arrived,
    /// or null outside a dispatch.
    private Container keyDispatchScope;

    /// Whether the overlay a published key listener belongs to is the one this dispatch
    /// is for.
    ///
    /// #### Parameters
    ///
    /// - `owner`: the overlay that published the listener
    ///
    /// #### Returns
    ///
    /// true if the listener should run
    boolean isKeyDispatchOwner(Container owner) {
        if (keyDispatchActive) {
            // Null is a real answer while a key is being dispatched: the window itself
            // owned it, so no hosted dialog did, and none may claim it now. Falling
            // back to the live scope here let a dialog opened by an earlier handler in
            // this same release answer for it -- the listeners are dispatched from two
            // separate snapshots, so one taken after the dialog went up contains it --
            // and an Enter that opened a dialog whose Enter listener closes it shut the
            // dialog again before it was ever seen.
            return keyDispatchScope == owner; //NOPMD CompareObjectsWithEquals
        }
        // Outside a dispatch there is no key to attribute, so the question is only
        // whether anything currently holds the keyboard away from this owner.
        return keyInputScope == null || keyInputScope == owner; //NOPMD CompareObjectsWithEquals
    }

    /// Game key listeners, by game action.
    ///
    /// Package private rather than public API: a window has never offered game key
    /// listeners of its own and this does not add them. It exists so that a dialog
    /// hosted here keeps the game key shortcuts it was built with, which a form gives
    /// it and a window would otherwise silently drop.
    private HashMap<Integer, ArrayList<ActionListener>> gameKeyListeners;

    /// Registers a game key listener on this window.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the game action
    ///
    /// - `listener`: the listener
    void addGameKeyListener(int keyCode, ActionListener listener) {
        if (gameKeyListeners == null) {
            gameKeyListeners = new HashMap<Integer, ArrayList<ActionListener>>();
        }
        Integer code = Integer.valueOf(keyCode);
        ArrayList<ActionListener> l = gameKeyListeners.get(code);
        if (l == null) {
            l = new ArrayList<ActionListener>();
            gameKeyListeners.put(code, l);
        }
        if (!l.contains(listener)) {
            l.add(listener);
        }
    }

    /// Removes a game key listener from this window.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the game action
    ///
    /// - `listener`: the listener
    void removeGameKeyListener(int keyCode, ActionListener listener) {
        if (gameKeyListeners == null) {
            return;
        }
        ArrayList<ActionListener> l = gameKeyListeners.get(Integer.valueOf(keyCode));
        if (l != null) {
            l.remove(listener);
        }
    }

    private void fireGameKeyEvent(int keyCode) {
        if (gameKeyListeners == null) {
            return;
        }
        ArrayList<ActionListener> listeners = gameKeyListeners.get(
                Integer.valueOf(Display.getInstance().getGameAction(keyCode)));
        if (listeners == null) {
            return;
        }
        ActionEvent evt = new ActionEvent(this, keyCode);
        // Over a copy, for the same reason the raw key dispatch below uses one.
        ActionListener[] snapshot = listeners.toArray(new ActionListener[listeners.size()]);
        for (int iter = 0; iter < snapshot.length; iter++) { // NOPMD ForLoopCanBeForeach
            if (!mayDispatchKeyTo(snapshot[iter])) {
                continue;
            }
            snapshot[iter].actionPerformed(evt);
            // As the raw key dispatch below does, and as Form.fireKeyEvent does. A
            // dialog with two shortcuts on one action ran both for a single release.
            if (evt.isConsumed()) {
                return;
            }
        }
    }

    private void fireKeyEvent(int keyCode) {
        if (keyListeners == null) {
            return;
        }
        ArrayList<ActionListener> listeners = keyListeners.get(Integer.valueOf(keyCode));
        if (listeners == null) {
            return;
        }
        ActionEvent evt = new ActionEvent(this, keyCode);
        // Over a copy: a listener is entitled to deregister itself or another while it
        // handles the key -- closing a dialog does exactly that -- and walking the live
        // list against a length captured before the loop then reads past its end.
        ActionListener[] snapshot = listeners.toArray(new ActionListener[listeners.size()]);
        for (int iter = 0; iter < snapshot.length; iter++) { // NOPMD ForLoopCanBeForeach
            if (!mayDispatchKeyTo(snapshot[iter])) {
                continue;
            }
            snapshot[iter].actionPerformed(evt);
            if (evt.isConsumed()) {
                return;
            }
        }
    }

    /// The component below the focus owner, honouring an explicit
    /// `Component#getNextFocusDown()` before scanning by position, exactly as a `Form`
    /// does.
    ///
    /// An explicit focus link, when the keyboard is allowed to go where it points.
    ///
    /// A component names its own neighbour through `Component#setNextFocusDown(Component)`
    /// and the rest, and that link is honoured before anything is scanned by position.
    /// Constraining only the geometric scan therefore left a way out of an overlay
    /// holding the keyboard: a control inside a hosted dialog whose link named something
    /// in the window behind it moved focus there on the first arrow press, scrolled it
    /// into view, and every repeat until the key came up went to a component the dialog
    /// covers.
    ///
    /// #### Parameters
    ///
    /// - `link`: the component the focus owner names, or null
    ///
    /// #### Returns
    ///
    /// that component, or null when it lies outside the scope holding the keyboard
    private Component reachableFocusLink(Component link) {
        if (link == null) {
            return null;
        }
        if (keyInputScope != null && !keyInputScope.contains(link)) {
            return null;
        }
        return link;
    }

    /// `Container`'s versions of these four answer null, which is right for an
    /// ordinary container and wrong for a top level: every arrow key in a window
    /// resolved through them and moved focus nowhere, so a window could not be
    /// navigated from the keyboard at all.
    @Override
    Component findNextFocusDown() {
        if (focused != null) {
            Component link = reachableFocusLink(focused.getNextFocusDown());
            if (link != null) {
                return link;
            }
            return findNextFocusVertical(true);
        }
        return null;
    }

    /// The counterpart to `#findNextFocusDown()`.
    @Override
    Component findNextFocusUp() {
        if (focused != null) {
            Component link = reachableFocusLink(focused.getNextFocusUp());
            if (link != null) {
                return link;
            }
            return findNextFocusVertical(false);
        }
        return null;
    }

    /// The component right of the focus owner, honouring an explicit
    /// `Component#getNextFocusRight()` before scanning by position.
    @Override
    Component findNextFocusRight() {
        if (focused != null) {
            Component link = reachableFocusLink(focused.getNextFocusRight());
            if (link != null) {
                return link;
            }
            return findNextFocusHorizontal(true);
        }
        return null;
    }

    /// The counterpart to `#findNextFocusRight()`.
    @Override
    Component findNextFocusLeft() {
        if (focused != null) {
            Component link = reachableFocusLink(focused.getNextFocusLeft());
            if (link != null) {
                return link;
            }
            return findNextFocusHorizontal(false);
        }
        return null;
    }

    /// Scans this window for the next focusable component above or below the focus
    /// owner, through the shared traversal `Form` uses.
    ///
    /// The layered pane is searched first when there is one, so a component in an
    /// overlay takes focus before one underneath it, and `isCyclicFocus()` wraps to
    /// the far end when nothing lies in the direction asked for.
    ///
    /// #### Parameters
    ///
    /// - `down`: true for the next component below, false for above
    ///
    /// #### Returns
    ///
    /// the next focusable component, or null
    private Component findNextFocusVertical(boolean down) {
        Component c;
        if (keyInputScope != null) {
            // Only inside the overlay holding the keyboard. Searching on into the layers
            // and the content behind it moved focus to a component the overlay covers,
            // and every key after that was refused for being outside the scope -- so an
            // arrow press left navigation stranded behind a modal dialog.
            c = TopLevelSupport.findNextFocusVertical(focused, null, keyInputScope, down);
            if (c != null) {
                return c;
            }
            if (isCyclicFocus()) {
                c = TopLevelSupport.findNextFocusVertical(focused, null, keyInputScope, !down);
                if (c != null) {
                    Component current =
                            TopLevelSupport.findNextFocusVertical(c, null, keyInputScope, !down);
                    while (current != null) {
                        c = current;
                        current = TopLevelSupport.findNextFocusVertical(
                                c, null, keyInputScope, !down);
                    }
                    return c;
                }
            }
            return null;
        }
        // The whole-window overlay first, which is what Form does with its own
        // formLayeredPane. A form-mode InteractionDialog, a side menu and anything else
        // installed through getFormLayeredPane() lives here, NOT in the content-area
        // layeredPane below -- and it is a sibling of the content pane, so getActualPane()
        // cannot reach it either. Searching only the other two moved focus to a component
        // behind the overlay, or failed to reach a second control inside it.
        if (windowLayeredPane != null) {
            c = TopLevelSupport.findNextFocusVertical(focused, null, windowLayeredPane, down);
            if (c != null) {
                return c;
            }
        }
        if (layeredPane != null) {
            c = TopLevelSupport.findNextFocusVertical(focused, null, layeredPane, down);
            if (c != null) {
                return c;
            }
        }
        Container actual = getActualPane();
        c = TopLevelSupport.findNextFocusVertical(focused, null, actual, down);
        if (c != null) {
            return c;
        }
        if (isCyclicFocus()) {
            c = TopLevelSupport.findNextFocusVertical(focused, null, actual, !down);
            if (c != null) {
                Component current = TopLevelSupport.findNextFocusVertical(c, null, actual, !down);
                while (current != null) {
                    c = current;
                    current = TopLevelSupport.findNextFocusVertical(c, null, actual, !down);
                }
                return c;
            }
        }
        return null;
    }

    /// The horizontal counterpart to `#findNextFocusVertical(boolean)`.
    ///
    /// #### Parameters
    ///
    /// - `right`: true for the next component to the right, false for the left
    ///
    /// #### Returns
    ///
    /// the next focusable component, or null
    private Component findNextFocusHorizontal(boolean right) {
        Component c;
        if (keyInputScope != null) {
            // Inside the overlay holding the keyboard only, for the reason given in the
            // vertical case above.
            c = TopLevelSupport.findNextFocusHorizontal(focused, null, keyInputScope, right);
            if (c != null) {
                return c;
            }
            if (isCyclicFocus()) {
                c = TopLevelSupport.findNextFocusHorizontal(
                        focused, null, keyInputScope, !right);
                if (c != null) {
                    Component current = TopLevelSupport.findNextFocusHorizontal(
                            c, null, keyInputScope, !right);
                    while (current != null) {
                        c = current;
                        current = TopLevelSupport.findNextFocusHorizontal(
                                c, null, keyInputScope, !right);
                    }
                    return c;
                }
            }
            return null;
        }
        // The whole-window overlay first, which is what Form does with its own
        // formLayeredPane. A form-mode InteractionDialog, a side menu and anything else
        // installed through getFormLayeredPane() lives here, NOT in the content-area
        // layeredPane below -- and it is a sibling of the content pane, so getActualPane()
        // cannot reach it either. Searching only the other two moved focus to a component
        // behind the overlay, or failed to reach a second control inside it.
        if (windowLayeredPane != null) {
            c = TopLevelSupport.findNextFocusHorizontal(focused, null, windowLayeredPane, right);
            if (c != null) {
                return c;
            }
        }
        if (layeredPane != null) {
            c = TopLevelSupport.findNextFocusHorizontal(focused, null, layeredPane, right);
            if (c != null) {
                return c;
            }
        }
        Container actual = getActualPane();
        c = TopLevelSupport.findNextFocusHorizontal(focused, null, actual, right);
        if (c != null) {
            return c;
        }
        if (isCyclicFocus()) {
            c = TopLevelSupport.findNextFocusHorizontal(focused, null, actual, !right);
            if (c != null) {
                Component current = TopLevelSupport.findNextFocusHorizontal(c, null, actual, !right);
                while (current != null) {
                    c = current;
                    current = TopLevelSupport.findNextFocusHorizontal(c, null, actual, !right);
                }
                return c;
            }
        }
        return null;
    }

    /// Moves focus in the direction of an arrow key, mirroring `Form`'s traversal.
    private void updateWindowFocus(int gameAction) {
        Component next = null;
        switch (gameAction) {
            case Display.GAME_DOWN:
                next = findNextFocusDown();
                break;
            case Display.GAME_UP:
                next = findNextFocusUp();
                break;
            case Display.GAME_RIGHT:
                next = findNextFocusRight();
                break;
            case Display.GAME_LEFT:
                next = findNextFocusLeft();
                break;
            default:
                return;
        }
        if (next != null) {
            setFocused(next);
            scrollComponentToVisible(next);
        }
    }

    // ---- content delegation ------------------------------------------------------------

    /// {@inheritDoc}
    ///
    /// Adds to the content pane, mirroring `Form`, so `window.add(cmp)` means
    /// `window.getContentPane().add(cmp)`. Container's add() is final and routes
    /// through here, so overriding addComponent covers both.
    @Override
    public void addComponent(Component cmp) {
        contentPane.addComponent(cmp);
    }

    /// {@inheritDoc}
    @Override
    public void addComponent(Object constraints, Component cmp) {
        contentPane.addComponent(constraints, cmp);
    }

    /// {@inheritDoc}
    ///
    /// The indexed overloads need delegating too. They are separate methods rather
    /// than paths through the two above, so without these an indexed add put the
    /// component in the window root beside the title area and the content pane --
    /// where the root's own BorderLayout would place it, and where
    /// `#getContentPane()` cannot see it.
    @Override
    public void addComponent(int index, Component cmp) {
        contentPane.addComponent(index, cmp);
    }

    /// {@inheritDoc}
    @Override
    public void addComponent(int index, Object constraints, Component cmp) {
        contentPane.addComponent(index, constraints, cmp);
    }

    /// {@inheritDoc}
    @Override
    public void removeComponent(Component cmp) {
        contentPane.removeComponent(cmp);
    }

    /// {@inheritDoc}
    @Override
    public void removeAll() {
        contentPane.removeAll();
    }

    // The animation and replace family, delegated for the same reason add() is: the
    // application's components live in the content pane, so animating or searching the
    // window root would animate the title area along with them and look for children
    // that are not there. Form delegates every one of these.

    /// {@inheritDoc}
    @Override
    public int getComponentIndex(Component cmp) {
        return contentPane.getComponentIndex(cmp);
    }

    /// Replaces this window's content, animating the change.
    ///
    /// The window analogue of showing another `Form` with a transition, and the reason
    /// a `Form` transition into or out of a window is not a thing: a transition paints
    /// the two screens into one `Graphics` covering one surface, and two operating
    /// system windows are composited by the window server, on monitors that may not
    /// even share a scale factor. There is no shared context to draw an in between
    /// frame into. Moving between screens *inside* one window is an ordinary
    /// transition, and this is it.
    ///
    /// #### Parameters
    ///
    /// - `content`: the new content
    ///
    /// - `t`: the transition to animate with, or null to swap immediately
    public void setContent(Component content, Transition t) {
        Container cp = getContentPane();
        // Null content means "empty the window", which no transition can animate to --
        // Container.replace dereferences what it is given. The other branch already
        // treats it as a clear, so supplying a transition must not change the outcome.
        if (t == null || content == null || cp.getComponentCount() != 1) {
            cp.removeAll();
            if (content != null) {
                // A BorderLayout content pane -- which is what a window built with one
                // has -- refuses an add with no constraint.
                if (cp.getLayout() instanceof BorderLayout) {
                    cp.addComponent(BorderLayout.CENTER, content);
                } else {
                    cp.addComponent(content);
                }
            }
            cp.revalidateWithAnimationSafety();
            return;
        }
        cp.replace(cp.getComponentAt(0), content, t);
    }

    /// {@inheritDoc}
    @Override
    public void replace(Component current, Component next, Transition t) {
        contentPane.replace(current, next, t);
    }

    /// {@inheritDoc}
    @Override
    public void replaceAndWait(Component current, Component next, Transition t) {
        contentPane.replaceAndWait(current, next, t);
    }

    /// {@inheritDoc}
    @Override
    public void animateLayout(int duration) {
        contentPane.animateLayout(duration);
    }

    /// {@inheritDoc}
    @Override
    public void animateLayoutAndWait(int duration) {
        contentPane.animateLayoutAndWait(duration);
    }

    /// {@inheritDoc}
    @Override
    public void animateLayoutFade(int duration, int startingOpacity) {
        contentPane.animateLayoutFade(duration, startingOpacity);
    }

    /// {@inheritDoc}
    @Override
    public void animateLayoutFadeAndWait(int duration, int startingOpacity) {
        contentPane.animateLayoutFadeAndWait(duration, startingOpacity);
    }

    /// {@inheritDoc}
    @Override
    public void animateHierarchy(int duration) {
        contentPane.animateHierarchy(duration);
    }

    /// {@inheritDoc}
    @Override
    public void animateHierarchyAndWait(int duration) {
        contentPane.animateHierarchyAndWait(duration);
    }

    /// {@inheritDoc}
    @Override
    public void animateHierarchyFade(int duration, int startingOpacity) {
        contentPane.animateHierarchyFade(duration, startingOpacity);
    }

    /// {@inheritDoc}
    @Override
    public void animateHierarchyFadeAndWait(int duration, int startingOpacity) {
        contentPane.animateHierarchyFadeAndWait(duration, startingOpacity);
    }

    /// {@inheritDoc}
    @Override
    public void animateUnlayout(int duration, int opacity, Runnable callback) {
        contentPane.animateUnlayout(duration, opacity, callback);
    }

    /// {@inheritDoc}
    @Override
    public void animateUnlayoutAndWait(int duration, int opacity) {
        contentPane.animateUnlayoutAndWait(duration, opacity);
    }

    /// {@inheritDoc}
    @Override
    public Layout getLayout() {
        return contentPane.getLayout();
    }

    /// {@inheritDoc}
    @Override
    public void setLayout(Layout layout) {
        contentPane.setLayout(layout);
    }

    /// {@inheritDoc}
    @Override
    public boolean isScrollable() {
        return contentPane.isScrollable();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollable(boolean scrollable) {
        contentPane.setScrollable(scrollable);
    }

    // The rest of the scrolling surface, delegated for the same reason isScrollable is:
    // the content pane scrolls, not the window root, which is a fixed BorderLayout
    // holding the title area and the content. Without these, window.setScrollableY(true)
    // set the flag on the root -- where nothing reads it -- while the identical call on
    // a Form reached the content pane, so code moved from a Form to a Window silently
    // stopped scrolling.

    /// {@inheritDoc}
    ///
    /// Forwarded to the content pane as well as the window root: the application's
    /// layout runs in the content pane, so setting it on the root alone left
    /// directional layouts and alignment reversed while `isRTL()` reported true.
    @Override
    public void setRTL(boolean r) {
        super.setRTL(r);
        contentPane.setRTL(r);
    }

    /// {@inheritDoc}
    @Override
    public boolean isScrollableX() {
        return contentPane.isScrollableX();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollableX(boolean scrollableX) {
        contentPane.setScrollableX(scrollableX);
    }

    /// {@inheritDoc}
    @Override
    public boolean isScrollableY() {
        return contentPane.isScrollableY();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollableY(boolean scrollableY) {
        contentPane.setScrollableY(scrollableY);
    }

    /// {@inheritDoc}
    @Override
    public boolean isScrollVisible() {
        return contentPane.isScrollVisible();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollVisible(boolean scrollVisible) {
        contentPane.setScrollVisible(scrollVisible);
    }

    /// {@inheritDoc}
    @Override
    public boolean isSmoothScrolling() {
        return contentPane.isSmoothScrolling();
    }

    /// {@inheritDoc}
    @Override
    public void setSmoothScrolling(boolean smoothScrolling) {
        // Null-checked as Form does: Component's constructor reaches this before the
        // content pane exists.
        if (contentPane != null) {
            contentPane.setSmoothScrolling(smoothScrolling);
        }
    }

    /// {@inheritDoc}
    @Override
    public int getScrollAnimationSpeed() {
        return contentPane.getScrollAnimationSpeed();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollAnimationSpeed(int animationSpeed) {
        contentPane.setScrollAnimationSpeed(animationSpeed);
    }

    /// {@inheritDoc}
    @Override
    public boolean isAlwaysTensile() {
        return contentPane.isAlwaysTensile();
    }

    /// {@inheritDoc}
    @Override
    public void setAlwaysTensile(boolean alwaysTensile) {
        contentPane.setAlwaysTensile(alwaysTensile);
    }
}
