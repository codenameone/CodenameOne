/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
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
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */
package com.codename1.ui;

import com.codename1.components.InfiniteProgress;
import com.codename1.io.Log;
import com.codename1.ui.ComponentSelector.Filter;
import com.codename1.ui.animations.Animation;
import com.codename1.ui.animations.Motion;
import com.codename1.ui.animations.Transition;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.PointerEvent;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.FoldLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.list.ListCellRenderer;
import com.codename1.ui.plaf.LookAndFeel;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.EventDispatcher;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.ListIterator;
import java.util.Set;

/// Top level component that serves as the root for the UI, this `Container`
/// subclass works in concert with the `Toolbar` to create menus. By default a
/// forms main content area (the content pane) is scrollable on the Y axis and has a `com.codename1.ui.layouts.FlowLayout` as is the default.
///
/// Form contains a title bar area which in newer application is replaced by the `Toolbar`.
/// Calling `#add(com.codename1.ui.Component)` or all similar methods  on the `Form`
/// delegates to the contentPane so calling `form.add(cmp)` is equivalent to
/// `form.getContentPane().add(cmp)`. Normally this shouldn't matter, however in some cases such as
/// animation we need to use the content pane directly e.g. `form.getContentPane().animateLayout(200)`
/// will work whereas `form.animateLayout(200)` will fail.
public class Form extends Container implements TopLevelContainer {
    private String documentFile;
    static int activePeerCount;
    static int rippleX;
    static int rippleY;
    /// Used by the combo box to block some default Codename One behaviors
    /// How many combo popups are in the middle of being shown over *this* form.
    ///
    /// A count rather than a flag, because a popup is modal only to the surface it is
    /// on and two windows can each have one open, so the first to close must not lift
    /// the guard while the other is still going up. Per form rather than shared for the
    /// same reason: the guard is read while an unrelated form is being torn down, and a
    /// popup open in a window would otherwise stop that form releasing its input device
    /// -- a hosted popup neither replaces nor deinitializes it.
    int comboShowDepth;

    /// Whether this form is a combo popup that routes select and cancel itself.
    ///
    /// Per instance, not static. Both readers ask about *this* form's own menu bar,
    /// so one shared flag answered on behalf of every other surface too: with a popup
    /// open in one window, commands in an unrelated dialog in another were suppressed
    /// as though they were the popup's.
    boolean comboSelectCancelRouting;
    private static Motion rippleMotion;
    private static Component rippleComponent;
    private final Container contentPane;
    /// Rectangle storing the safe area on the form.
    private final Rectangle safeArea = new Rectangle();
    private final AnimationManager animMananger = new AnimationManager(this);
    /// A queue of containers that are scheduled to be revalidated before the next
    /// paint.  Use `Container#revalidateLater()` to add to this queue.  The
    /// queue the queue is flushed in `#flushRevalidateQueue()`
    private final Set<Container> pendingRevalidateQueue = new HashSet<Container>();
    /// A temporary container used in `#flushRevalidateQueue()` for the list
    /// of containers that are being revalidated.  This should not be used outside
    /// of `#flushRevalidateQueue()`
    private final ArrayList<Container> revalidateQueue = new ArrayList<Container>();
    private final Rectangle pressedCmpAbsBounds = new Rectangle();
    /// Indicates whether lists and containers should scroll only via focus and thus "jump" when
    /// moving to a larger component as was the case in older versions of Codename One.
    protected boolean focusScrolling;
    Container titleArea = new Container(new BorderLayout());
    /// Indicates that this form should be tinted when painted
    boolean tint;
    EventDispatcher showListener;
    int initialPressX;
    int initialPressY;
    /// A flag that enables/disables the behaviour that revalidate() on any container
    /// will trigger a revalidate() in its parent form.  Not sure why we do this
    /// but this flag turns off this behaviour.  Hopefully we can default this
    /// to "Off" eventually.
    ///
    /// Used in `Container#revalidate()`.
    boolean revalidateFromRoot = "true".equals(CN.getProperty("Form.revalidateFromRoot", "true"));

    /// The `modernDefaults` build hint, which new projects have.
    private final boolean modernDefaults = "true".equals(CN.getProperty("modernDefaults", "false"));

    /// The form that was showing when this one was shown, with the `modernDefaults` build hint.
    private Form cameFrom;

    /// {@inheritDoc}
    @Override
    boolean isRevalidateFromRoot() {
        return revalidateFromRoot;
    }
    private Command sourceCommand;
    private boolean globalAnimationLock;
    private boolean documentModified;
    // Whether the application has reported a modified state at all; until it does, commands
    // that follow the state are left as the application set them.
    private boolean documentModifiedReported;
    // Counts the reports, so a command re-added after a later one still takes it.
    private int documentModifiedRevision;
    private Painter glassPane;
    private Container layeredPane;
    private Container formLayeredPane;
    private Label title = new Label("", "Title");
    private MenuBar menuBar;
    private Component dragged;
    // Last component whose interactive scrollbar showed a hover highlight, so the highlight can be
    // cleared when the pointer moves to a different scrollable (desktop interactive scrollbars only)
    private final HoverTracker hoverTracker = new HoverTracker();

    @Override
    HoverTracker getHoverTracker() {
        return hoverTracker;
    }

    private boolean enableCursors;
    private TextSelection textSelection;
    private ArrayList<Component> componentsAwaitingRelease;
    private VirtualInputDevice currentInputDevice;
    /// Contains a list of components that would like to animate their state
    private ArrayList<Animation> internalAnimatableComponents;
    /// Contains a list of components that would like to animate their state
    private ArrayList<Animation> animatableComponents;
    //private FormSwitcher formSwitcher;
    private Component focused;
    private ArrayList<Component> mediaComponents;
    private boolean bottomPaddingMode;
    /// This member allows us to define an animation that will draw the transition for
    /// entering this form. A transition is an animation that would occur when
    /// switching from one form to another.
    private Transition transitionInAnimator;
    /// This member allows us to define an animation that will draw the transition for
    /// exiting this form. A transition is an animation that would occur when
    /// switching from one form to another.
    private Transition transitionOutAnimator;
    /// a listener that is invoked when a command is clicked allowing multiple commands
    /// to be handled by a single block
    private EventDispatcher commandListener;
    /// Relevant for modal forms where the previous form should be rendered underneath
    private Form previousForm;
    /// Optional guard consulted before back/pop navigation leaves this form.
    /// Installed with `#setPopGuard(com.codename1.router.PopGuard)`.
    private com.codename1.router.PopGuard popGuard;
    /// Default color for the screen tint when a dialog or a menu is shown
    private int tintColor;

    /// The tint this form was last handed by a theme.
    ///
    /// show() runs initLaf() whenever the form has no transition animator, and
    /// initLaf() used to assign the theme's tint unconditionally. A tint set
    /// before showing -- the order every sample uses, because there is nothing
    /// to set it on beforehand -- was therefore overwritten on the way to the
    /// screen, and the dialog that followed dimmed in the wrong colour with
    /// nothing to say why.
    ///
    /// What is remembered is the theme's own answer rather than a flag saying
    /// the application chose, because the framework sets this tint too:
    /// ComboBox, the toolbar overflow, the floating action button submenu and
    /// GlassTutorial each save the current tint, force their own, and put the
    /// old one back through this same setter. A flag would mark that restore as
    /// an application's choice and a later theme change would then be ignored.
    /// Comparing against the theme's last answer reads all of it correctly: a
    /// restore puts back exactly what the theme gave, so the form is still
    /// following the theme, while a value the theme never handed out is one
    /// somebody meant.
    ///
    /// One case this cannot separate, and does not try to: an application that
    /// sets the tint to precisely the colour the theme is handing out at that
    /// moment. Such a form follows the next theme change rather than staying on
    /// the value it named. Telling that apart from the framework putting the
    /// same colour back needs to know which call site it came from, and two of
    /// the four -- FloatingActionButton and GlassTutorial -- are outside this
    /// package, so it would mean a public method about tint bookkeeping that
    /// applications have no use for. The assignment it would protect changes
    /// nothing at the moment it is made, and what it would preserve is a colour
    /// identical to the theme's own.
    ///
    /// Nor does any of this change what happens when the theme changes while an
    /// override is up and the override is then torn down: the form holds the
    /// previous theme's tint until something shows it again. That is the four
    /// call sites' own doing -- each captures a colour, and puts that captured
    /// colour back however much time has passed -- and it predates this. Measured
    /// on the unconditional assignment this replaced, from the same sequence:
    /// both leave the form on the tint that was current when the override began.
    private int themeTintColor;

    private boolean themeTintColorKnown;
    /// Listeners for key release events
    private HashMap<Integer, ArrayList<ActionListener>> keyListeners;
    private ArrayList<Command> keyboardShortcuts;
    /// Listeners for game key release events
    private HashMap<Integer, ArrayList<ActionListener>> gameKeyListeners;
    /// Indicates whether focus should cycle within the form
    private boolean cyclicFocus = true;
    private int tactileTouchDuration;
    private EventDispatcher orientationListener;
    private EventDispatcher pointerCancelledListener;
    private EventDispatcher sizeChangedListener;
    private ActionListener postureListener;
    private FoldState lastFold;
    private EventDispatcher pasteListener;
    private UIManager uiManager;
    private Component stickyDrag;
    private boolean dragStopFlag;
    private Toolbar toolbar;
    /// A text component that will receive focus and start editing immediately as the form is shown
    private TextArea editOnShow;
    private int overrideInvisibleAreaUnderVKB = -1;
    /// A flag indicating if the safe area may be dirty, and needs to be recaculated.
    ///
    /// #### See also
    ///
    /// - #getSafeArea()
    private boolean safeAreaDirty = true;
    private boolean pointerPressedAgainDuringDrag;
    private Component pressedCmp;
    private Object currentPointerPress;
    private boolean inInternalPaint;

    /// Default constructor creates a simple form
    public Form() {
        this(new FlowLayout());
    }

    /// Constructor that accepts a layout
    ///
    /// #### Parameters
    ///
    /// - `contentPaneLayout`: the layout for the content pane
    public Form(Layout contentPaneLayout) {
        super(new BorderLayout());
        setSafeAreaRoot(true);
        contentPane = new Container(contentPaneLayout);
        setUIIDFinal("Form");
        // forms/dialogs are not visible by default
        setVisible(false);
        Style formStyle = getStyle();
        Display d = Display.getInstance();
        int w = d.getDisplayWidth() - (formStyle.getHorizontalMargins());
        int h = d.getDisplayHeight() - (formStyle.getVerticalMargins());

        setWidth(w);
        setHeight(h);
        setPreferredSize(new Dimension(w, h));
        super.setAlwaysTensile(false);

        title.setEndsWith3Points(false);
        titleArea.addComponent(BorderLayout.CENTER, title);
        titleArea.setUIID("TitleArea");
        addComponentToForm(BorderLayout.NORTH, titleArea);
        addComponentToForm(BorderLayout.CENTER, contentPane);

        initAdPadding(d);

        contentPane.setUIID("ContentPane");
        // A FoldLayout pane fills its side of the hinge and scrolls by itself, see setLayout.
        contentPane.setScrollableY(!(contentPaneLayout instanceof FoldLayout));

        if (title.getText() != null && title.shouldTickerStart()) {
            title.startTicker(getUIManager().getLookAndFeel().getTickerSpeed(), true);
        }

        initTitleBarStatus();

        // hardcoded, anything else is just pointless...
        formStyle.setBgTransparency(0xFF);

        initGlobalToolbar();
    }

    /// Sets the title after invoking the constructor
    ///
    /// #### Parameters
    ///
    /// - `title`: the form title
    public Form(String title) {
        this();
        setTitle(title);
//        this.title.setText(title);
    }

    /// Sets the title after invoking the constructor
    ///
    /// #### Parameters
    ///
    /// - `title`: the form title
    ///
    /// - `contentPaneLayout`: the layout for the content pane
    public Form(String title, Layout contentPaneLayout) {
        this(contentPaneLayout);
        setTitle(title);
    }

    static Motion getRippleMotion() {
        return rippleMotion;
    }

    static void setRippleMotion(Motion m) {
        rippleMotion = m;
    }

    static int getInvisibleAreaUnderVKB(Form f) {
        if (f == null) {
            return 0;
        }
        return f.getInvisibleAreaUnderVKB();
    }

    static Component getRippleComponent() {
        return rippleComponent;
    }

    static void setRippleComponent(Component cmp) {
        rippleComponent = cmp;
    }

    private static void resetRippleComponent() {
        rippleComponent = null;
    }

    /// Enabling "layoutOnPaint" behaviour.  Setting this flag to true will cause
    /// this form and all of its containers to lay themselves out whenever they are painted.
    /// This carries a performance penalty.
    ///
    /// Historical Note: "layoutOnPaint" behaviour has been "on" since the original commit
    /// to Google code in 2012, but it isn't clear, now, why it was necessary.  It was likely
    /// to fix an edge case in certain layouts that is no longer relevant.  As of 7.0, we are
    /// disabling this behaviour by default because it carries such performance penalties, but allowing
    /// developers to opt-in to it using this method.
    ///
    /// #### Parameters
    ///
    /// - `allow`: Whether to allow layoutOnPaint behaviour in this this form and it's containers.
    ///
    @Override
    public void setAllowEnableLayoutOnPaint(boolean allow) {
        super.setAllowEnableLayoutOnPaint(allow);
    }

    /// Adds a listener to be notified when the user has initiated a paste event.  This will primarily
    /// occur only on desktop devices which allow the user to initiate a paste outside
    /// the UI of the app itself, either using a key code (Command/Ctrl V), or a menu (Edit > Paste).
    ///
    /// The event will be fired after the paste action has updated the clipboard contents, so you can
    /// access the clipboard contents via `Display#getPasteDataFromClipboard()`.
    ///
    /// #### Parameters
    ///
    /// - `l`: Listener registered to receive paste events.
    ///
    public void addPasteListener(ActionListener l) {
        if (pasteListener == null) {
            pasteListener = new EventDispatcher();
        }
        pasteListener.addListener(l);
    }

    /// Removes listener from being notified when the user has initiated a paste event.
    ///
    /// #### Parameters
    ///
    /// - `l`: Listener to unregister to receive paste events.
    ///
    /// #### See also
    ///
    /// - #addPasteListener(com.codename1.ui.events.ActionListener)
    public void removePasteListener(ActionListener l) {
        if (pasteListener == null) {
            return;
        }
        pasteListener.removeListener(l);
    }

    /// Adds a container to the revalidation queue to be revalidated before the next
    /// paint.
    ///
    /// #### Parameters
    ///
    /// - `cnt`: The container to schedule for revalidation
    @Override
    void revalidateLater(Container cnt) {
        if (!pendingRevalidateQueue.contains(cnt)) {
            // It doesn't need to be in queue more than once.
            Iterator<Container> it = pendingRevalidateQueue.iterator();

            // Iterate through the existing queue to make sure that this container
            // isn't already scheduled to be revalidated.
            while (it.hasNext()) {
                Container existing = it.next();
                if (existing.contains(cnt)) {
                    // cnt is already in a container that is scheduled for revalidation
                    // we don't need to add it.
                    return;
                } else if (cnt.contains(existing)) {
                    // cnt is the parent of this container.  Remove the existing container
                    // as it will be covered by a revalidate of cnt
                    it.remove();
                }

            }
            pendingRevalidateQueue.add(cnt);
        }
    }

    /// Removes a container from the revalidation queue.  This is called from
    /// `Container#revalidate()`.
    ///
    /// #### Parameters
    ///
    /// - `cnt`: The container to remove from the queue.
    @Override
    void removeFromRevalidateQueue(Container cnt) {
        pendingRevalidateQueue.remove(cnt);
    }

    @Override
    void flushRevalidateQueue() {

        if (!pendingRevalidateQueue.isEmpty()) {
            revalidateQueue.addAll(pendingRevalidateQueue);
            pendingRevalidateQueue.clear();
            int len = revalidateQueue.size();
            for (int i = 0; i < len; i++) {
                Container cnt = revalidateQueue.get(i);
                cnt.revalidateWithAnimationSafetyInternal(false);
            }
            revalidateQueue.clear();

        }
    }

    /// Fires a paste event to the paste listeners.  For internal use.
    ///
    /// #### Parameters
    ///
    /// - `l`: The paste event.  Includes no useful data currently.
    ///
    /// #### See also
    ///
    /// - #addPasteListener(com.codename1.ui.events.ActionListener)
    ///
    /// - #removePasteListener(com.codename1.ui.events.ActionListener)
    public void dispatchPaste(ActionEvent l) {
        if (pasteListener != null) {
            pasteListener.fireActionEvent(l);
        }
    }

    /// Gets TextSelection support for this form.
    ///
    /// #### Returns
    ///
    /// The text selection support for this form.
    ///
    @Override
    public TextSelection getTextSelection() {
        if (textSelection == null) {
            textSelection = new TextSelection(getContentPane());
        }
        return textSelection;
    }

    /// Checks if custom cursors are enabled on this form.  They are turned off by default since
    /// they incur some overhead.
    ///
    /// #### Returns
    ///
    /// True if cursors are enabled on this form.
    ///
    /// #### See also
    ///
    /// - #setEnableCursors(boolean)
    ///
    /// - Component#setCursor(int)
    @Override
    public boolean isEnableCursors() {
        return enableCursors;
    }

    /// Enable or disable custom cursors on this form.  They are turned off by default since they incur some overhead.
    ///
    /// #### Parameters
    ///
    /// - `e`: True to enable cursors.  False to disable them.
    ///
    /// #### See also
    ///
    /// - Component#setCursor(int)
    @Override
    public void setEnableCursors(boolean e) {
        this.enableCursors = e;
    }

    /// Gets the source command that was used to navigate to this form.  This can be used
    /// to pass context information to the form.
    ///
    /// #### Returns
    ///
    /// The source command.
    ///
    public Command getSourceCommand() {
        return sourceCommand;
    }

    /// Sets the source command that was used to navigate to this form.  This can be used
    /// to pass context information to the form.
    ///
    /// #### Parameters
    ///
    /// - `sourceCommand`: The source command.
    ///
    public void setSourceCommand(Command sourceCommand) {
        this.sourceCommand = sourceCommand;
    }

    /// Returns the current virtual input device in the form.
    ///
    /// #### Returns
    ///
    /// The current input device in the form.
    ///
    /// #### See also
    ///
    /// - #setCurrentInputDevice(com.codename1.ui.VirtualInputDevice)
    @Override
    public VirtualInputDevice getCurrentInputDevice() {
        return currentInputDevice;
    }

    /// Sets the current virtual input device for the form.  This will execute the `VirtualInputDevice#close()`
    /// method of the current input device, and then set device as the new current input device.
    ///
    /// Some examples of virtual input devices are the Picker widget and the virtual keyboard.
    ///
    /// #### Parameters
    ///
    /// - `device`
    ///
    /// #### Throws
    ///
    /// - `Exception`
    @Override
    public void setCurrentInputDevice(VirtualInputDevice device) throws Exception {
        if (currentInputDevice != null) {
            currentInputDevice.close();
        }
        currentInputDevice = device;
    }

    /// Allows subclasses to disable the global toolbar for a specific form by overriding this method
    protected void initGlobalToolbar() {
        if (Toolbar.isGlobalToolbar()) {
            setToolbar(new Toolbar());
        }
    }

    /// Overrides the invisible area under the virtual keyboard with a given value.  This is used by lightweight components
    /// to simulate the virtual keyboard, so that they will respect `#setFormBottomPaddingEditingMode(boolean)`.
    ///
    /// **Warning:** This setting is generally for internal use only, and should only be used if you know what you are doing.
    /// After setting this value to a non-negative value, it will override the "real" area under the VKB if the read VKB is shown.
    ///
    /// To reset this after the lightweight component is hidden, set the value to -1.
    ///
    /// #### Parameters
    ///
    /// - `invisibleAreaUnderVKB`: The area hidden by the VKB in pixels.
    ///
    public void setOverrideInvisibleAreaUnderVKB(int invisibleAreaUnderVKB) {
        overrideInvisibleAreaUnderVKB = invisibleAreaUnderVKB;
    }

    /// In some virtual keyboard implementations (notably iOS) this value is used to determine the height of
    /// the virtual keyboard
    ///
    /// #### Returns
    ///
    /// height in pixels of the virtual keyboard
    ///
    /// #### See also
    ///
    /// - #setOverrideInvisibleAreaUnderVKB(int)
    @Override
    public int getInvisibleAreaUnderVKB() {
        if (bottomPaddingMode) {
            return 0;
        }
        if (overrideInvisibleAreaUnderVKB >= 0) {
            return overrideInvisibleAreaUnderVKB;
        }
        return Display.impl.getInvisibleAreaUnderVKB();
    }

    /// Returns the animation manager instance responsible for this form, this can be used to track/queue
    /// animations
    ///
    /// #### Returns
    ///
    /// the animation manager
    @Override
    public AnimationManager getAnimationManager() {
        return animMananger;
    }

    /// Toggles the way the virtual keyboard behaves, enabling this mode shrinks the screen but makes editing
    /// possible when working with text fields that aren't in a scrollable container.
    ///
    /// #### Returns
    ///
    /// true when this mode is enabled
    public boolean isFormBottomPaddingEditingMode() {
        return bottomPaddingMode;
    }

    /// Toggles the way the virtual keyboard behaves, enabling this mode shrinks the screen but makes editing
    /// possible when working with text fields that aren't in a scrollable container.
    ///
    /// #### Parameters
    ///
    /// - `b`: true to enable false to disable
    public void setFormBottomPaddingEditingMode(boolean b) {
        if (bottomPaddingMode != b) {
            bottomPaddingMode = b;
            nativeOverlayChanged();
        }
    }

    /// This method returns a rectangle defining the "safe" area of the display, which excludes
    /// areas on the screen that are covered by notches, task bars, rounded corners, etc.
    ///
    /// This feature was primarily added to deal with the task bar on the iPhone X, which
    /// is displayed on the screen near the bottom edge, and can interfere with components
    /// that are laid out at the bottom of the screen.
    ///
    /// Most platforms will simply return a Rectangle with bounds (0, 0, displayWidth, displayHeight).  iPhone X
    /// will return a rectangle that excludes the notch, and task bar regions.
    ///
    /// #### Returns
    ///
    /// The safe area on which to draw.
    ///
    /// #### See also
    ///
    /// - CodenameOneImplementation#getDisplaySafeArea(com.codename1.ui.geom.Rectangle)
    ///
    /// - Container#setSafeArea(boolean)
    ///
    /// - Container#isSafeArea()
    @Override
    public Rectangle getSafeArea() {
        if (safeAreaDirty) {
            Display.impl.getDisplaySafeArea(safeArea);
            //safeAreaDirty = false;
        }
        return safeArea;
    }

    void initAdPadding(Display d) {
        // this is injected automatically by the implementation in case of ads
        String adPaddingBottom = d.getProperty("adPaddingBottom", null);
        if (adPaddingBottom != null && adPaddingBottom.length() > 0) {
            Container pad = new Container();
            int dim = Integer.parseInt(adPaddingBottom);
            dim = d.convertToPixels(dim, true);
            if (Display.getInstance().isTablet()) {
                dim *= 2;
            }
            pad.setPreferredSize(new Dimension(dim, dim));
            addComponentToForm(BorderLayout.SOUTH, pad);
        }
    }

    /// This method returns the value of the theme constant `paintsTitleBarBool` and it is
    /// invoked internally in the code. You can override this method to toggle the appearance of the status
    /// bar on a per-form basis
    ///
    /// #### Returns
    ///
    /// the value of the `paintsTitleBarBool` theme constant
    protected boolean shouldPaintStatusBar() {
        return getUIManager().isThemeConstant("paintsTitleBarBool", false);
    }

    /// Subclasses can override this method to control the creation of the status bar component.
    /// Notice that this method will only be invoked if the paintsTitleBarBool theme constant is true
    /// which it is on iOS by default
    ///
    /// #### Returns
    ///
    /// a Component that represents the status bar if the OS requires status bar spacing
    protected Component createStatusBar() {
        if (getUIManager().isThemeConstant("statusBarScrollsUpBool", true)) {
            Button bar = new Button();
            bar.setShowEvenIfBlank(true);
            if (getUIManager().isThemeConstant("landscapeTitleUiidBool", false)) {
                bar.setUIID("StatusBar", "StatusBarLandscape");
            } else {
                bar.setUIID("StatusBar");
            }
            bar.addActionListener(new ActionListener() {

                @Override
                public void actionPerformed(ActionEvent evt) {
                    Component c = findScrollableChild(getContentPane());
                    if (c != null) {
                        c.scrollRectToVisible(new Rectangle(0, 0, 10, 10), c);
                    }
                }
            });
            return bar;
        } else {
            Container bar = new Container();
            if (getUIManager().isThemeConstant("landscapeTitleUiidBool", false)) {
                bar.setUIID("StatusBar", "StatusBarLandscape");
            } else {
                bar.setUIID("StatusBar");
            }
            return bar;
        }
    }

    /// Here so dialogs can disable this
    void initTitleBarStatus() {
        if (shouldPaintStatusBar()) {
            // check if its already added:
            if (((BorderLayout) titleArea.getLayout()).getNorth() == null) {
                titleArea.addComponent(BorderLayout.NORTH, createStatusBar());
                titleArea.revalidateLater();
            }
        }
    }

    /// Locates the scrollable-Y descendant that is actually visible to the
    /// user inside the Form viewport. Used by the status-bar tap -> scroll-to-top
    /// path on iOS.
    ///
    /// Strategy: collect every visible scrollable-Y descendant whose absolute
    /// bounds intersect the Form viewport, pick the one with the largest
    /// visible (intersected) area, and tiebreak in favor of a scroller that
    /// is currently scrolled (`getScrollY() > 0`). A naive depth-first walk
    /// would return the first scrollable in tree order, which picks the
    /// hidden first tab inside a `Tabs` instead of the on-screen one.
    Component findScrollableChild(Container c) {
        if (c == null) {
            return null;
        }
        Form f = c.getComponentForm();
        int vx;
        int vy;
        int vw;
        int vh;
        if (f != null) {
            vx = f.getAbsoluteX();
            vy = f.getAbsoluteY();
            vw = f.getWidth();
            vh = f.getHeight();
        } else {
            vx = c.getAbsoluteX();
            vy = c.getAbsoluteY();
            vw = c.getWidth();
            vh = c.getHeight();
        }
        Component[] best = new Component[1];
        long[] bestArea = new long[]{-1L};
        int[] bestScrolled = new int[]{-1};
        collectVisibleScrollableY(c, vx, vy, vw, vh, best, bestArea, bestScrolled);
        return best[0];
    }

    private void collectVisibleScrollableY(Component cmp, int vx, int vy, int vw, int vh,
            Component[] best, long[] bestArea, int[] bestScrolled) {
        if (cmp == null || !cmp.isVisible()) {
            return;
        }
        int ax = cmp.getAbsoluteX();
        int ay = cmp.getAbsoluteY();
        int aw = cmp.getWidth();
        int ah = cmp.getHeight();
        int ix1 = Math.max(vx, ax);
        int iy1 = Math.max(vy, ay);
        int ix2 = Math.min(vx + vw, ax + aw);
        int iy2 = Math.min(vy + vh, ay + ah);
        int iw = ix2 - ix1;
        int ih = iy2 - iy1;
        if (iw <= 0 || ih <= 0) {
            return;
        }
        if (cmp.isScrollableY()) {
            long area = (long) iw * (long) ih;
            int scrolled = cmp.getScrollY() > 0 ? 1 : 0;
            if (area > bestArea[0]
                    || (area == bestArea[0] && scrolled > bestScrolled[0])) {
                bestArea[0] = area;
                bestScrolled[0] = scrolled;
                best[0] = cmp;
            }
        }
        if (cmp instanceof Container) {
            Container container = (Container) cmp;
            int count = container.getComponentCount();
            for (int i = 0; i < count; i++) {
                collectVisibleScrollableY(container.getComponentAt(i), vx, vy, vw, vh, best, bestArea, bestScrolled);
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public boolean isAlwaysTensile() {
        return getContentPane().isAlwaysTensile();
    }

    /// {@inheritDoc}
    @Override
    public void setAlwaysTensile(boolean alwaysTensile) {
        getContentPane().setAlwaysTensile(alwaysTensile);
    }

    /// Allows grabbing a flag that is used by convention to indicate that you are running an exclusive animation.
    /// This is used by some code to prevent collision between optional animation
    ///
    /// #### Returns
    ///
    /// whether the lock was acquired or not
    ///
    /// #### Deprecated
    ///
    /// this is effectively invalidated by the newer animation framework
    @Override
    public boolean grabAnimationLock() {
        if (globalAnimationLock) {
            return false;
        }
        globalAnimationLock = true;
        return true;
    }

    /// Invoke this to release the animation lock that was grabbed in grabAnimationLock
    ///
    /// #### Deprecated
    ///
    /// this is effectively invalidated by the newer animation framework
    @Override
    public void releaseAnimationLock() {
        globalAnimationLock = false;
    }

    /// Returns the component on this form that is currently being edited, or null
    /// if no component is currently being edited.
    ///
    /// #### Returns
    ///
    /// The currently edited component on this form.
    ///
    /// #### See also
    ///
    /// - Component#isEditing()
    @Override
    public Component findCurrentlyEditingComponent() {
        return ComponentSelector.select("*", this).filter(new CurrentlyEditingFilter()).asComponent();
    }

    /// Title area manipulation might break with future changes to Codename One and might
    /// damage themeing/functionality of the Codename One application in some platforms
    ///
    /// #### Returns
    ///
    /// the container containing the title
    ///
    /// #### Deprecated
    ///
    /// @deprecated this method was exposed to allow some hacks, you are advised not to use it.
    /// There are some alternatives such as command behavior (thru Display or the theme constants)
    public Container getTitleArea() {
        if (toolbar != null && toolbar.getParent() != null) {
            return toolbar;
        }
        return titleArea;
    }

    /// Returns the configured desktop title-bar mode ({@code native}, {@code custom} or
    /// {@code toolbar}).
    ///
    /// Three sources in order. The build hint wins: a project that spelled out
    /// {@code desktop.titleBar} means it, and a theme must not talk it out of that. Then the
    /// installed theme's {@code desktopTitleBarMode} constant, which is how the desktop native
    /// themes express the convention of the platform they model -- Windows and macOS keep a
    /// system title bar and ask for {@code native}, GNOME's HeaderBar is the title bar and asks
    /// for {@code custom}. Then whatever the port reports, which is {@code toolbar} everywhere
    /// that is not a desktop.
    ///
    /// The theme step is gated on {@link Display#isDesktop()} so a mobile port that somehow
    /// loaded a desktop theme still renders its ordinary chrome.
    String getDesktopTitleBarMode() {
        String configured = Display.impl.getConfiguredDesktopTitleBarMode();
        if (configured != null && configured.length() > 0) {
            return configured;
        }
        if (Display.getInstance().isDesktop()) {
            String themed = getUIManager().getThemeConstant("desktopTitleBarMode", null);
            if (themed != null && themed.length() > 0) {
                return themed;
            }
        }
        return Display.impl.getDesktopTitleBarMode();
    }

    /// Indicates that this form runs on the desktop in a title-bar mode that bridges the Toolbar's
    /// commands to a native menu bar ({@code native} or {@code custom}). Inert (false) on mobile
    /// because {@link Display#isDesktop()} is false and the theme constant is absent.
    boolean isDesktopNativeChrome() {
        if (!Display.getInstance().isDesktop()) {
            return false;
        }
        String m = getDesktopTitleBarMode();
        return "native".equals(m) || "custom".equals(m);
    }

    /// Indicates the {@code native} desktop title-bar mode, where the CN1 Toolbar is hidden entirely:
    /// the form title goes into the real OS window title bar and the commands are bridged to a native
    /// menu bar. Inert (false) on mobile.
    ///
    /// Conditional on the platform actually HAVING a native menu bar. Hiding the Toolbar takes
    /// away the side menu, which is the only place the commands are drawn, so doing it on a
    /// port whose `setNativeCommands` discards them removes every command from the
    /// application. The title still goes to the OS title bar on such a port -- that part
    /// works everywhere -- and the Toolbar stays, which is the legacy look rather than a
    /// broken one.
    boolean isDesktopHideToolbar() {
        return Display.getInstance().isDesktop()
                && "native".equals(getDesktopTitleBarMode())
                && Display.impl.isNativeCommandsSupported();
    }

    /// Indicates the {@code custom} desktop title-bar mode, where the CN1 Toolbar stays visible and
    /// acts as the window's title bar: the OS window is undecorated (no native title area), the
    /// Toolbar is the drag handle that moves the window, the window is resized by dragging its edges,
    /// and the commands appear both in the native menu bar and in the Toolbar's side menu. Inert
    /// (false) on mobile.
    boolean isDesktopToolbarTitle() {
        return Display.getInstance().isDesktop() && "custom".equals(getDesktopTitleBarMode());
    }

    @Override
    public UIManager getUIManager() {
        if (uiManager != null) {
            return uiManager;
        } else {
            return UIManager.getInstance();
        }
    }

    @Override
    public void setUIManager(UIManager uiManager) {
        this.uiManager = uiManager;
        refreshTheme(false);
    }

    /// This listener would be invoked when show is completed
    ///
    /// #### Parameters
    ///
    /// - `l`: listener
    @Override
    public void addShowListener(ActionListener l) {
        if (showListener == null) {
            showListener = new EventDispatcher();
        }
        showListener.addListener(l);
    }

    /// Removes the show listener
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    @Override
    public void removeShowListener(ActionListener l) {
        if (showListener == null) {
            return;
        }
        showListener.removeListener(l);
    }

    /// Removes all Show Listeners from this Form
    public void removeAllShowListeners() {
        if (showListener != null) {
            showListener.getListenerCollection().clear();
            showListener = null;
        }
    }

    /// This listener is invoked when device orientation changes on devices that support orientation change
    ///
    /// #### Parameters
    ///
    /// - `l`: listener
    public void addOrientationListener(ActionListener l) {
        if (orientationListener == null) {
            orientationListener = new EventDispatcher();
        }
        orientationListener.addListener(l);
    }

    /// This listener is invoked when device orientation changes on devices that support orientation change
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeOrientationListener(ActionListener l) {
        if (orientationListener == null) {
            return;
        }
        orientationListener.removeListener(l);
    }

    /// Listens for the platform abandoning a gesture in progress (see
    /// `Display#pointerCancelled(int, int)`). No pointer-released listener hears
    /// such a gesture end, so whatever a press left held -- a game's pointer, an
    /// on-screen control -- is let go of here. The event carries the last point.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addPointerCancelledListener(ActionListener l) {
        if (pointerCancelledListener == null) {
            pointerCancelledListener = new EventDispatcher();
        }
        pointerCancelledListener.addListener(l);
    }

    /// Stops listening for cancelled gestures.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removePointerCancelledListener(ActionListener l) {
        if (pointerCancelledListener == null) {
            return;
        }
        pointerCancelledListener.removeListener(l);
    }

    /// This listener is invoked when device size is changed
    ///
    /// #### Parameters
    ///
    /// - `l`: listener
    @Override
    public void addSizeChangedListener(ActionListener l) {
        if (sizeChangedListener == null) {
            sizeChangedListener = new EventDispatcher();
        }
        sizeChangedListener.addListener(l);
    }

    /// Remove SizeChangedListener
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    @Override
    public void removeSizeChangedListener(ActionListener l) {
        if (sizeChangedListener == null) {
            return;
        }
        sizeChangedListener.removeListener(l);
    }

    /// This method is only invoked when the underlying canvas for the form is hidden
    /// this method isn't called for form based events and is generally usable for
    /// suspend/resume based behavior
    @Override
    protected void hideNotify() {
        setVisible(false);
    }

    /// This method is only invoked when the underlying canvas for the form is shown
    /// this method isn't called for form based events and is generally usable for
    /// suspend/resume based behavior
    @Override
    protected void showNotify() {
        setVisible(true);
    }

    /// This method is only invoked when the underlying canvas for the form gets
    /// a size changed event.
    /// This method will trigger a relayout of the Form.
    /// This method will get the callback only if this Form is the Current Form
    ///
    /// #### Parameters
    ///
    /// - `w`: the new width of the Form
    ///
    /// - `h`: the new height of the Form
    protected void sizeChanged(int w, int h) {
    }

    /// Invoked on the EDT when the device folds, unfolds or changes posture while this form is
    /// showing, before the form lays itself out again. Override it to swap content for the new
    /// posture; the relayout that follows is decided by the layouts in the form, see
    /// `com.codename1.ui.layouts.Layout#getFoldBehavior()`.
    ///
    /// #### Parameters
    ///
    /// - `fold`: the new fold state, relative to this form
    protected void onFoldChanged(FoldState fold) {
    }

    /// Handles a fold or posture change: calls `#onFoldChanged(FoldState)`, then lays the form
    /// out again the way its layouts ask -- animated when any layout in the form answers
    /// `Layout#FOLD_ANIMATE` (and reduced motion is off), revalidated when any answers
    /// `Layout#FOLD_REVALIDATE`, and left alone when every layout ignores folds.
    void foldChangedInternal() {
        FoldState fold = FoldState.current(this);
        // Ports report every step of a fold (the simulator's hinge slider fires per tick, and
        // Android's window-layout stream repeats states); only a change of the fold itself --
        // posture, orientation, separation or hinge bounds -- moves anything.
        if (fold.equals(lastFold)) {
            return;
        }
        lastFold = fold;
        onFoldChanged(fold);
        int[] behavior = new int[2];
        collectFoldBehavior(getContentPane(), behavior);
        if (behavior[0] == Layout.FOLD_ANIMATE && !Display.getInstance().isReduceMotionEnabled()) {
            getContentPane().animateLayout(behavior[1]);
        } else if (behavior[0] != Layout.FOLD_IGNORE) {
            revalidate();
        }
    }

    /// Records in `out[0]` the strongest fold behaviour among the layouts under `c` and in
    /// `out[1]` the longest animation duration among the layouts that animate.
    private static void collectFoldBehavior(Container c, int[] out) {
        Layout l = c.getLayout();
        if (l != null) {
            int b = l.getFoldBehavior();
            if (b > out[0]) {
                out[0] = b;
            }
            if (b == Layout.FOLD_ANIMATE && l.getFoldAnimationDuration() > out[1]) {
                out[1] = l.getFoldAnimationDuration();
            }
        }
        int count = c.getComponentCount();
        for (int i = 0; i < count; i++) {
            Component child = c.getComponentAt(i);
            if (child instanceof Container) {
                collectFoldBehavior((Container) child, out);
            }
        }
    }

    /// Relays a posture change to the form it belongs to.
    private final class PostureListener implements ActionListener {
        @Override
        public void actionPerformed(ActionEvent evt) {
            if (isInitialized()) {
                foldChangedInternal();
            }
        }
    }

    /// Causes the display safe area to be recalculated the next time the form list laid out.
    ///
    /// #### See also
    ///
    /// - #getSafeArea()
    public void setSafeAreaChanged() {
        safeAreaDirty = true;
    }

    /// This method is only invoked when the underlying canvas for the form gets
    /// a size changed event.
    /// This method will trigger a relayout of the Form.
    /// This method will get the callback only if this Form is the Current Form
    ///
    /// #### Parameters
    ///
    /// - `w`: the new width of the Form
    ///
    /// - `h`: the new height of the Form
    @Override
    void sizeChangedInternal(int w, int h) {
        int oldWidth = getWidth();
        int oldHeight = getHeight();
        sizeChanged(w, h);
        Style formStyle = getStyle();
        w = w - (formStyle.getHorizontalMargins());
        h = h - (formStyle.getVerticalMargins());
        setSize(new Dimension(w, h));
        setShouldCalcPreferredSize(true);
        safeAreaDirty = true;
        doLayout();
        focused = getFocused();
        if (focused != null) {
            Component.setDisableSmoothScrolling(true);
            scrollComponentToVisible(focused);
            Component.setDisableSmoothScrolling(false);
        }

        if (oldWidth != w && oldHeight != h) {
            if (orientationListener != null) {
                orientationListener.fireActionEvent(new ActionEvent(this, ActionEvent.Type.OrientationChange));
            }
            boolean a = getContentPane().onOrientationChange();
            if (getToolbar() != null) {
                if (getToolbar().onOrientationChange() || a) {
                    forceRevalidate();
                }
            } else {
                if (a) {
                    forceRevalidate();
                }
            }
        }
        if (sizeChangedListener != null) {
            sizeChangedListener.fireActionEvent(new ActionEvent(this, ActionEvent.Type.SizeChange, w, h));
        }

        repaint();
        revalidate();
    }

    /// Indicates if the section within the X/Y area is a "drag region" where
    /// we expect people to drag and never actually "press" in which case we
    /// can instantly start dragging making perceived performance faster. This
    /// is invoked by the implementation code to optimize drag start behavior
    ///
    /// #### Parameters
    ///
    /// - `x`: x location for the touch
    ///
    /// - `y`: y location for the touch
    ///
    /// #### Returns
    ///
    /// true if the touch is in a region specifically designated as a "drag region"
    ///
    /// #### Deprecated
    ///
    /// this method was replaced by getDragRegionStatus
    @Override
    public boolean isDragRegion(int x, int y) {
        if (getMenuBar().isDragRegion(x, y)) {
            return true;
        }
        if (formLayeredPane != null && formLayeredPane.isDragRegion(x, y)) {
            return true;
        }
        Container actual = getActualPane();
        Component c = actual.getComponentAt(x, y);
        while (c != null && c.isIgnorePointerEvents()) {
            c = c.getParent();
        }
        return c != null && c.isDragRegion(x, y);
    }

    /// Indicates if the section within the X/Y area is a "drag region" where
    /// we expect people to drag or press in which case we
    /// can instantly start dragging making perceived performance faster. This
    /// is invoked by the implementation code to optimize drag start behavior
    ///
    /// #### Parameters
    ///
    /// - `x`: x location for the touch
    ///
    /// - `y`: y location for the touch
    ///
    /// #### Returns
    ///
    /// one of the DRAG_REGION_* values
    @Override
    public int getDragRegionStatus(int x, int y) {
        int menuBarDrag = getMenuBar().getDragRegionStatus(x, y);
        if (menuBarDrag != DRAG_REGION_NOT_DRAGGABLE) {
            return menuBarDrag;
        }
        int formLayeredPaneDrag = formLayeredPane != null ?
                formLayeredPane.getDragRegionStatus(x, y) :
                DRAG_REGION_NOT_DRAGGABLE;
        if (formLayeredPaneDrag != DRAG_REGION_NOT_DRAGGABLE) {
            return formLayeredPaneDrag;
        }
        Container actual = getActualPane();

        // no idea how this can happen
        if (actual != null) {
            Component c = actual.getComponentAt(x, y);
            while (c != null && c.isIgnorePointerEvents()) {
                c = c.getParent();
            }
            if (c != null) {
                return c.getDragRegionStatus(x, y);
            }
            if (isScrollable()) {
                return DRAG_REGION_LIKELY_DRAG_Y;
            }
        }
        return DRAG_REGION_NOT_DRAGGABLE;
    }

    /// This method can be overriden by a component to draw on top of itself or its children
    /// after the component or the children finished drawing in a similar way to the glass
    /// pane but more refined per component
    ///
    /// #### Parameters
    ///
    /// - `g`: the graphics context
    @Override
    void paintGlassImpl(Graphics g) {
        if (getParent() != null) {
            super.paintGlassImpl(g);
            return;
        }
        if (!tint) {
            paintGlassPaneOnly(g);
        }
        paintGlass(g);
        if (dragged != null && dragged.isDragAndDropInitialized()) {
            int[] c = g.getClip();
            g.setClip(0, 0, getWidth(), getHeight());
            dragged.drawDraggedImage(g);
            g.setClip(c);
        }
    }

    /// Allows a developer that doesn't derive from the form to draw on top of the
    /// form regardless of underlying changes or animations. This is useful for
    /// watermarks or special effects (such as tinting) it is also useful for generic
    /// drawing of validation errors etc... A glass pane is generally
    /// transparent or translucent and allows the the UI below to be seen.
    ///
    /// The example shows a glasspane running on top of a field to show a validation hint,
    /// notice that for real world usage you should probably look into `com.codename1.ui.validation.Validator`
    ///
    /// ```java
    /// Form hi = new Form("Glass Pane", new BoxLayout(BoxLayout.Y_AXIS));
    /// Style s = UIManager.getInstance().getComponentStyle("Label");
    /// s.setFgColor(0xff0000);
    /// s.setBgTransparency(0);
    /// Image warningImage = FontImage.createMaterial(FontImage.MATERIAL_WARNING, s).toImage();
    /// TextField tf1 = new TextField("My Field");
    /// tf1.getAllStyles().setMarginUnit(Style.UNIT_TYPE_DIPS);
    /// tf1.getAllStyles().setMargin(5, 5, 5, 5);
    /// hi.add(tf1);
    /// hi.setGlassPane((g, rect) -> {
    ///     int x = tf1.getAbsoluteX() + tf1.getWidth();
    ///     int y = tf1.getAbsoluteY();
    ///     x -= warningImage.getWidth() / 2;
    ///     y += (tf1.getHeight() / 2 - warningImage.getHeight() / 2);
    ///     g.drawImage(warningImage, x, y);
    /// });
    /// hi.show();
    /// ```
    ///
    /// #### Returns
    ///
    /// the instance of the glass pane for this form
    ///
    /// #### See also
    ///
    /// - com.codename1.ui.painter.PainterChain#installGlassPane(Form, com.codename1.ui.Painter)
    @Override
    public Painter getGlassPane() {
        return glassPane;
    }

    /// Allows a developer that doesn't derive from the form to draw on top of the
    /// form regardless of underlying changes or animations. This is useful for
    /// watermarks or special effects (such as tinting) it is also useful for generic
    /// drawing of validation errors etc... A glass pane is generally
    /// transparent or translucent and allows the the UI below to be seen.
    ///
    /// The example shows a glasspane running on top of a field to show a validation hint,
    /// notice that for real world usage you should probably look into `com.codename1.ui.validation.Validator`
    ///
    /// ```java
    /// Form hi = new Form("Glass Pane", new BoxLayout(BoxLayout.Y_AXIS));
    /// Style s = UIManager.getInstance().getComponentStyle("Label");
    /// s.setFgColor(0xff0000);
    /// s.setBgTransparency(0);
    /// Image warningImage = FontImage.createMaterial(FontImage.MATERIAL_WARNING, s).toImage();
    /// TextField tf1 = new TextField("My Field");
    /// tf1.getAllStyles().setMarginUnit(Style.UNIT_TYPE_DIPS);
    /// tf1.getAllStyles().setMargin(5, 5, 5, 5);
    /// hi.add(tf1);
    /// hi.setGlassPane((g, rect) -> {
    ///     int x = tf1.getAbsoluteX() + tf1.getWidth();
    ///     int y = tf1.getAbsoluteY();
    ///     x -= warningImage.getWidth() / 2;
    ///     y += (tf1.getHeight() / 2 - warningImage.getHeight() / 2);
    ///     g.drawImage(warningImage, x, y);
    /// });
    /// hi.show();
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `glassPane`: @param glassPane a new glass pane to install. It is generally recommended to
    /// use a painter chain if more than one painter is required.
    @Override
    public void setGlassPane(Painter glassPane) {
        this.glassPane = glassPane;
        repaint();
    }

    /// Allows modifying the title attributes beyond style (e.g. setting icon/alignment etc.)
    ///
    /// #### Returns
    ///
    /// the component representing the title for the form
    public Label getTitleComponent() {
        return title;
    }

    /// Allows replacing the title with a different title component, thus allowing
    /// developers to create more elaborate title objects.
    ///
    /// #### Parameters
    ///
    /// - `title`: new title component
    public void setTitleComponent(Label title) {
        titleArea.replace(this.title, title, false);
        this.title = title;
    }

    /// Allows replacing the title with a different title component, thus allowing
    /// developers to create more elaborate title objects. This version of the
    /// method allows special effects for title replacement such as transitions
    /// for title entering
    ///
    /// #### Parameters
    ///
    /// - `title`: new title component
    ///
    /// - `t`: transition for title replacement
    public void setTitleComponent(Label title, Transition t) {
        titleArea.replace(this.title, title, t);
        this.title = title;
    }

    /// Add a key listener to the given keycode for a callback when the key is released
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: code on which to send the event
    ///
    /// - `listener`: listener to invoke when the key code released.
    @Override
    public void addKeyListener(int keyCode, ActionListener listener) {
        if (keyListeners == null) {
            keyListeners = new HashMap<Integer, ArrayList<ActionListener>>();
        }
        // Only when the map actually gained it. The helper below ignores a duplicate,
        // so publishing unconditionally put two wrappers on the host for one
        // registration -- and the single removal that matches it took away one wrapper
        // and the registration, leaving the other wrapper calling a listener the
        // application had removed.
        if (addKeyListener(keyCode, listener, keyListeners)) {
            keyListenerAdded(keyCode, listener);
        }
    }

    /// A key listener was registered on this form. Inert here; a `Dialog` hosted in a
    /// window overrides it, because the window dispatches keys through its own map and
    /// would never consult this one.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the code it was registered for
    ///
    /// - `listener`: the listener
    void keyListenerAdded(int keyCode, ActionListener listener) {
    }

    /// A key listener was removed from this form. Inert here, overridden by `Dialog`.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the code it was registered for
    ///
    /// - `listener`: the listener
    void keyListenerRemoved(int keyCode, ActionListener listener) {
    }

    /// Every key listener registered on this form, by key code, or null.
    ///
    /// #### Returns
    ///
    /// the live map, not a copy
    HashMap<Integer, ArrayList<ActionListener>> keyListenerMap() {
        return keyListeners;
    }

    /// Removes a key listener from the given keycode
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: code on which the event is sent
    ///
    /// - `listener`: listener instance to remove
    @Override
    public void removeKeyListener(int keyCode, ActionListener listener) {
        if (keyListeners == null) {
            return;
        }
        removeKeyListener(keyCode, listener, keyListeners);
        keyListenerRemoved(keyCode, listener);
    }

    /// Removes a game key listener from the given game keycode
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: code on which the event is sent
    ///
    /// - `listener`: listener instance to remove
    public void removeGameKeyListener(int keyCode, ActionListener listener) {
        if (gameKeyListeners == null) {
            return;
        }
        removeKeyListener(keyCode, listener, gameKeyListeners);
        gameKeyListenerRemoved(keyCode, listener);
    }

    private boolean addKeyListener(int keyCode, ActionListener listener, HashMap<Integer, ArrayList<ActionListener>> keyListeners) {
        if (keyListeners == null) {
            keyListeners = new HashMap<Integer, ArrayList<ActionListener>>();
        }
        Integer code = Integer.valueOf(keyCode);
        ArrayList<ActionListener> vec = keyListeners.get(code);
        if (vec == null) {
            vec = new ArrayList<ActionListener>();
            vec.add(listener);
            keyListeners.put(code, vec);
            return true;
        }
        if (!vec.contains(listener)) {
            vec.add(listener);
            return true;
        }
        return false;
    }

    private void removeKeyListener(int keyCode, ActionListener listener, HashMap<Integer, ArrayList<ActionListener>> keyListeners) {
        if (keyListeners == null) {
            return;
        }
        Integer code = Integer.valueOf(keyCode);
        ArrayList<ActionListener> vec = keyListeners.get(code);
        if (vec == null) {
            return;
        }
        vec.remove(listener);
        if (vec.isEmpty()) {
            keyListeners.remove(code);
        }
    }

    /// Add a game key listener to the given gamekey for a callback when the
    /// key is released
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: code on which to send the event
    ///
    /// - `listener`: listener to invoke when the key code released.
    public void addGameKeyListener(int keyCode, ActionListener listener) {
        if (gameKeyListeners == null) {
            gameKeyListeners = new HashMap<Integer, ArrayList<ActionListener>>();
        }
        if (addKeyListener(keyCode, listener, gameKeyListeners)) {
            gameKeyListenerAdded(keyCode, listener);
        }
    }

    /// A game key listener was registered on this form. Inert here; a `Dialog` in a
    /// window overrides it, for the same reason as `#keyListenerAdded(int,
    /// ActionListener)`.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the game action it was registered for
    ///
    /// - `listener`: the listener
    void gameKeyListenerAdded(int keyCode, ActionListener listener) {
    }

    /// A game key listener was removed from this form. Inert here, overridden by
    /// `Dialog`.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the game action it was registered for
    ///
    /// - `listener`: the listener
    void gameKeyListenerRemoved(int keyCode, ActionListener listener) {
    }

    /// Every game key listener registered on this form, by game action, or null.
    ///
    /// #### Returns
    ///
    /// the live map, not a copy
    HashMap<Integer, ArrayList<ActionListener>> gameKeyListenerMap() {
        return gameKeyListeners;
    }

    /// Returns the number of buttons on the menu bar for use with getSoftButton()
    ///
    /// #### Returns
    ///
    /// the number of softbuttons
    public final int getSoftButtonCount() {
        return menuBar.getSoftButtons().length;
    }

    /// Returns the button representing the softbutton, this allows modifying softbutton
    /// attributes and behavior programmatically rather than by using the command API.
    /// Notice that this API behavior is fragile since the button mapped to a particular
    /// offset might change based on the command API
    ///
    /// #### Parameters
    ///
    /// - `offset`: the offest of the softbutton
    ///
    /// #### Returns
    ///
    /// a button that can be manipulated
    public Button getSoftButton(int offset) {
        return menuBar.getSoftButtons()[offset];
    }

    /// {@inheritDoc}
    ///
    /// The height of the soft button bar as the popup placement code has always
    /// measured it: the bar's own height plus its vertical margins, and nothing at all
    /// when there are not at least two soft buttons.
    @Override
    int softButtonAreaHeight() {
        if (getSoftButtonCount() > 1) {
            Component c = getSoftButton(0).getParent();
            return c.getHeight() + c.getStyle().getVerticalMargins();
        }
        return 0;
    }

    /// Returns the style of the menu
    ///
    /// #### Returns
    ///
    /// the style of the menu
    public Style getMenuStyle() {
        return menuBar.getMenuStyle();
    }

    /// Returns the style of the title
    ///
    /// #### Returns
    ///
    /// the style of the title
    public Style getTitleStyle() {
        return title.getStyle();
    }

    /// Sets the style of the title programmatically
    ///
    /// #### Parameters
    ///
    /// - `s`: new style
    ///
    /// #### Deprecated
    ///
    /// this method doesn't take into consideration multiple styles
    public void setTitleStyle(Style s) {
        title.setUnselectedStyle(s);
    }

    /// Allows the display to skip the menu dialog if that is the current form
    Form getPreviousForm() {
        return previousForm;
    }

    /// Directions of the displays asked for on this form that have not arrived yet, oldest
    /// first. A transition defers a form change, so two navigations to the same form can be in
    /// flight at once -- showBack() to it, then show() while the first is still animating -- and
    /// a single field would give both arrivals the direction of the later one.
    private ArrayList<Boolean> pendingReverse;

    /// The direction of the last arrival, for a form change with nothing queued behind it.
    private boolean lastShownWithReverse;

    void setShownWithReverse(boolean value) {
        if (pendingReverse == null) {
            pendingReverse = new ArrayList<Boolean>();
        }
        // Every entry is a display that is going to arrive, so none of them is dropped: a
        // handful of shows and showBacks can be in flight at once when each is waiting on a
        // transition, and clearing the queue to make room would hand the first arrival the last
        // caller's direction. A display that changes nothing -- showing the form already up --
        // returns before it records anything, so nothing accumulates here unspent.
        //
        // The bound is a leak guard rather than a policy: a hundred displays of one form waiting
        // at once is not navigation, it is something stuck.
        if (pendingReverse.size() >= 100) {
            pendingReverse.remove(0);
        }
        pendingReverse.add(Boolean.valueOf(value));
    }

    /// Puts a direction at the head of the queue, for a form change that happens before
    /// anything already waiting -- a menu folding away to reveal this form, which arrives before
    /// the show that asked for it.
    void insertShownWithReverse(boolean value) {
        if (pendingReverse == null) {
            pendingReverse = new ArrayList<Boolean>();
        }
        pendingReverse.add(0, Boolean.valueOf(value));
    }

    /// Takes the direction belonging to the form change that is arriving now.
    boolean consumeShownWithReverse() {
        if (pendingReverse == null || pendingReverse.isEmpty()) {
            return lastShownWithReverse;
        }
        lastShownWithReverse = pendingReverse.remove(0).booleanValue();
        return lastShownWithReverse;
    }

    void setPreviousForm(Form previousForm) {
        this.previousForm = previousForm;
    }

    /// {@inheritDoc}
    @Override
    protected void initLaf(UIManager uim) {
        super.initLaf(uim);
        LookAndFeel laf = uim.getLookAndFeel();
        transitionOutAnimator = laf.getDefaultFormTransitionOut();
        transitionInAnimator = laf.getDefaultFormTransitionIn();
        focusScrolling = laf.isFocusScrolling();
        // A form with a toolbar (every form of an application using the global
        // toolbar) uses the toolbar's own menu bar, a Toolbar.ToolbarSideMenu,
        // whose class is never the look and feel's. Without this guard the
        // class check below replaced it with a fresh look-and-feel menu bar
        // whenever initLaf ran -- refreshTheme(), a system dark mode change
        // (UIManager.refreshNativeThemeSettings), and show() on a theme without
        // form transitions -- and the form's back command, which lives on the
        // menu bar and is what the hardware back key runs, was lost with it.
        // FormToolbarThemeRefreshTest covers it.
        boolean toolbarOwnsMenuBar = toolbar != null && menuBar != null && menuBar == toolbar.getMenuBar(); //NOPMD CompareObjectsWithEquals - the same instance, not an equal one
        if (!toolbarOwnsMenuBar && (menuBar == null || !menuBar.getClass().equals(laf.getMenuBarClass()))) {
            try {
                menuBar = (MenuBar) laf.getMenuBarClass().newInstance();
            } catch (Exception ex) {
                Log.e(ex);
                menuBar = new MenuBar();
            }
            menuBar.initMenuBar(this);
        }

        int themeTint = laf.getDefaultFormTintColor();
        // The marker only moves when the theme's answer is actually taken. A
        // theme refresh can land while one of those temporary overrides is up
        // -- the system appearance changing under an open ComboBox is enough --
        // and advancing it there would leave the marker on a colour this form
        // never wore. The override's teardown then restores the previous theme
        // default, which no longer matches the marker, and the form would read
        // as having chosen that colour for the rest of its life.
        if (!themeTintColorKnown || tintColor == themeTintColor) {
            tintColor = themeTint;
            themeTintColor = themeTint;
            themeTintColorKnown = true;
        }
        tactileTouchDuration = laf.getTactileTouchDuration();
    }

    /// Gets the current dragged Component
    @Override
    Component getDraggedComponent() {
        return dragged;
    }

    /// Sets the current dragged Component
    @Override
    void setDraggedComponent(Component dragged) {
        this.dragged = LeadUtil.leadParentImpl(dragged);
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




    /// Default command is invoked when a user presses fire, this functionality works
    /// well in some situations but might collide with elements such as navigation
    /// and combo boxes. Use with caution.
    ///
    /// #### Returns
    ///
    /// the command to treat as default
    public Command getDefaultCommand() {
        return menuBar.getDefaultCommand();
    }

    /// Default command is invoked when a user presses fire, this functionality works
    /// well in some situations but might collide with elements such as navigation
    /// and combo boxes. Use with caution.
    ///
    /// #### Parameters
    ///
    /// - `defaultCommand`: the command to treat as default
    public void setDefaultCommand(Command defaultCommand) {
        menuBar.setDefaultCommand(defaultCommand);
    }

    /// Indicates the command that is defined as the clear command in this form.
    /// A clear command can be used both to map to a "clear" hardware button
    /// if such a button exists.
    ///
    /// #### Returns
    ///
    /// the command to treat as the clear Command
    public Command getClearCommand() {
        return menuBar.getClearCommand();
    }

    /// Indicates the command that is defined as the clear command in this form.
    /// A clear command can be used both to map to a "clear" hardware button
    /// if such a button exists.
    ///
    /// #### Parameters
    ///
    /// - `clearCommand`: the command to treat as the clear Command
    public void setClearCommand(Command clearCommand) {
        menuBar.setClearCommand(clearCommand);
    }

    /// Shorthand for `#setBackCommand(com.codename1.ui.Command)` that
    /// dynamically creates the command using `com.codename1.ui.Image, com.codename1.ui.events.ActionListener)`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name/title of the command
    ///
    /// - `icon`: the icon for the command
    ///
    /// - `ev`: the even handler
    ///
    /// #### Returns
    ///
    /// a newly created Command instance
    public Command setBackCommand(String name, Image icon, ActionListener ev) {
        Command cmd = Command.create(name, icon, ev);
        menuBar.setBackCommand(cmd);
        return cmd;
    }

    /// Indicates the command that is defined as the back command out of this form.
    /// A back command can be used both to map to a hardware button (e.g. on the Sony Ericsson devices)
    /// and by elements such as transitions etc. to change the behavior based on
    /// direction (e.g. slide to the left to enter screen and slide to the right to exit with back).
    ///
    /// #### Returns
    ///
    /// the command to treat as the back Command
    public Command getBackCommand() {
        return menuBar.getBackCommand();
    }

    /// Indicates the command that is defined as the back command out of this form.
    /// A back command can be used both to map to a hardware button (e.g. on the Sony Ericsson devices)
    /// and by elements such as transitions etc. to change the behavior based on
    /// direction (e.g. slide to the left to enter screen and slide to the right to exit with back).
    ///
    /// #### Parameters
    ///
    /// - `backCommand`: the command to treat as the back Command
    public void setBackCommand(Command backCommand) {
        menuBar.setBackCommand(backCommand);
    }

    /// Installs an optional guard that is consulted before back/pop navigation
    /// leaves this form.
    ///
    /// The guard fires for:
    /// - The back command (toolbar / menu back button).
    /// - Hardware back (Android back button, iOS edge-swipe back).
    /// - Programmatic `com.codename1.router.Router#pop` and `replace` calls.
    ///
    /// If the guard returns `false` the navigation is suppressed; the guard itself
    /// is responsible for any follow-up UI (e.g. showing a confirm dialog and then
    /// calling `Router.pop()` once the user accepts).
    ///
    /// Pass `null` to remove a previously installed guard.
    ///
    /// #### Since 7.0
    ///
    /// #### See also
    ///
    /// - `com.codename1.router.PopGuard`
    public void setPopGuard(com.codename1.router.PopGuard guard) {
        this.popGuard = guard;
    }

    /// Returns the currently installed pop guard, or null.
    ///
    /// #### Since 7.0
    public com.codename1.router.PopGuard getPopGuard() {
        return popGuard;
    }

    /// Consults the installed pop guard for the given reason. Returns `true` when
    /// no guard is installed or the guard permits the pop. Called by `Router`, by
    /// the back-command dispatcher, by platform back-key glue, and may be called
    /// by developer code that implements its own back navigation and wants to
    /// honor any pop guard installed on the form.
    ///
    /// #### Since 7.0
    public boolean checkPopGuard(com.codename1.router.PopReason reason) {
        com.codename1.router.PopGuard g = this.popGuard;
        if (g == null) {
            return true;
        }
        try {
            return g.canPop(this, reason);
        } catch (Throwable t) {
            Log.e(t);
            return true;
        }
    }

    /// This method returns the Content pane instance
    ///
    /// #### Returns
    ///
    /// a content pane instance
    @Override
    public Container getContentPane() {
        return contentPane;
    }

    /// {@inheritDoc}
    @Override
    public Container asContainer() {
        return this;
    }

    /// This method returns the layered pane of the Form, the layered pane is laid
    /// on top of the content pane and is created lazily upon calling this method the layer
    /// will be created. This is equivalent to getLayeredPane(null, false).
    ///
    /// #### Returns
    ///
    /// the LayeredPane
    @Override
    public Container getLayeredPane() {
        return getLayeredPane(null, false);
    }

    /// Returns the layered pane for the class and if one doesn't exist a new one is created dynamically and returned
    ///
    /// #### Parameters
    ///
    /// - `c`: @param c   the class with which this layered pane is associated, null for the global layered pane which
    /// is always on the bottom
    ///
    /// - `top`: if created this indicates whether the layered pane should be added on top or bottom
    ///
    /// #### Returns
    ///
    /// the layered pane instance
    @Override
    public Container getLayeredPane(Class c, boolean top) {
        return TopLevelSupport.layeredPane(getLayeredPaneImpl(), c, top);
    }

    /// Returns the layered pane for the class and if one doesn't exist a new one is created dynamically and returned
    ///
    /// #### Parameters
    ///
    /// - `c`: @param c      the class with which this layered pane is associated, null for the global layered pane which
    /// is always on the bottom
    ///
    /// - `zIndex`: if created this indicates the zIndex at which the pane is placed.  Higher z values in front of lower z values.
    ///
    /// #### Returns
    ///
    /// the layered pane instance
    @Override
    public Container getLayeredPane(Class c, int zIndex) {
        return TopLevelSupport.layeredPane(getLayeredPaneImpl(), c, zIndex);
    }

    /// Returns the layered pane for the class and if one doesn't exist a new one is created
    /// dynamically and returned. This version of the method returns a layered pane on the whole
    /// form
    ///
    /// #### Parameters
    ///
    /// - `c`: @param c   the class with which this layered pane is associated, null for the global layered pane which
    /// is always on the bottom
    ///
    /// - `top`: if created this indicates whether the layered pane should be added on top or bottom
    ///
    /// #### Returns
    ///
    /// the layered pane instance
    @Override
    public Container getFormLayeredPane(Class c, boolean top) {
        if (formLayeredPane == null) {
            formLayeredPane = new Container(new LayeredLayout()) {
                @Override
                protected void paintBackground(Graphics g) {
                    // The form underneath this overlay only has to be drawn when the
                    // overlay is painted on its own: a repaint targeting just the layered
                    // pane would otherwise composite its children over stale pixels.
                    //
                    // During the form's own paint pass the form has already drawn
                    // everything beneath us - this pane is one of its children - so
                    // drawing it again here paints the whole tree a second time into the
                    // same frame. Opaque fills survive that unchanged, which is why it
                    // stayed hidden, but every translucent pixel composites twice:
                    // antialiased glyphs and drop shadows come out visibly darker.
                    //
                    // The guard above is why this was never seen. The pane is empty until
                    // something adds itself to it, and the one thing that does -
                    // InteractionDialog, the lightweight Picker popup among others -
                    // arrives through Container's deferred insertion, which was dropped
                    // entirely until issue #5606 was fixed. A pane that never had children
                    // never ran this painter.
                    //
                    // inInternalPaint marks the form's own pass, and is the same
                    // discriminator Form.paint() already uses to avoid drawing its
                    // background twice.
                    if (getComponentCount() > 0 && !inInternalPaint) {
                        if (super.isVisible()) {
                            super.setVisible(false);
                            Form.this.paint(g);
                            super.setVisible(true);
                        }
                    }
                }

                @Override
                public void paintBackgrounds(Graphics g) {
                }
            };
            formLayeredPane.setName("FormLayeredPane");
            addComponentToForm(BorderLayout.OVERLAY, formLayeredPane);
            formLayeredPane.setWidth(getWidth());
            formLayeredPane.setHeight(getHeight());
            formLayeredPane.setShouldLayout(false);
        }
        Container flp = formLayeredPane;
        if (c == null) {
            // NOTE: We need to use getChildrenAsList(true) rather than simply iterating
            // over layeredPaneImpl because the latter won't find components while an animation
            // is in progress.... We could end up adding a whole bunch of layered panes
            // by accident
            for (Component cmp : flp.getChildrenAsList(true)) {
                if (cmp.getClientProperty("cn1$_cls") == null) {
                    return (Container) cmp;
                }
            }

            Container cnt = new Container();
            cnt.setWidth(getWidth());
            cnt.setHeight(getHeight());
            cnt.setShouldLayout(false);
            cnt.setName("FormLayer: null");
            flp.add(cnt);
            return cnt;
        }
        String n = c.getName();
        // NOTE: We need to use getChildrenAsList(true) rather than simply iterating
        // over layeredPaneImpl because the latter won't find components while an animation
        // is in progress.... We could end up adding a whole bunch of layered panes
        // by accident
        for (Component cmp : flp.getChildrenAsList(true)) {
            if (n.equals(cmp.getClientProperty("cn1$_cls"))) {
                return (Container) cmp;
            }
        }
        Container cnt = new Container();
        cnt.setWidth(getWidth());
        cnt.setHeight(getHeight());
        cnt.setShouldLayout(false);
        cnt.setName("FormLayer: " + c.getName());
        if (top) {
            flp.add(cnt);
        } else {
            flp.addComponent(0, cnt);
        }
        cnt.putClientProperty("cn1$_cls", n);
        return cnt;
    }

    /// Gets the layered pane of the container without trying to create it.  If `#getLayeredPane()`
    /// hasn't been called yet for the form, then the layered pane will be null.
    ///
    /// #### Returns
    ///
    /// The layered pane if it's been created - or null.
    @Override
    protected Container getLayeredPaneIfExists() {
        return layeredPane;
    }

    /// Gets the form layered pane of the container without trying to create it.  If `boolean)`
    /// hasn't been called yet for the form, then the layered pane will be null.
    ///
    /// #### Returns
    ///
    /// The layered pane if it's been created - or null.
    @Override
    protected Container getFormLayeredPaneIfExists() {
        return formLayeredPane;
    }

    /// This method returns the layered pane of the Form, the layered pane is laid
    /// on top of the content pane and is created lazily upon calling this method the layer
    /// will be created.
    ///
    /// #### Returns
    ///
    /// the LayeredPane
    private Container getLayeredPaneImpl() {
        if (layeredPane == null) {
            layeredPane = new Container(new LayeredLayout());
            Container parent = contentPane.wrapInLayeredPane();
            // adds the global layered pane
            layeredPane.add(new Container());
            parent.addComponent(layeredPane);
            revalidateWithAnimationSafety();
        }
        return layeredPane;
    }

    @Override
    Container getActualPane() {
        if (layeredPane != null) {
            return layeredPane.getParent();
        } else {
            return contentPane;
        }
    }

    /// Gets the actual pane, but first checks to see if the provided overlay
    /// responds to events at the provided absolute x and y coordinates.
    ///
    /// #### Parameters
    ///
    /// - `overlay`
    ///
    /// - `x`
    ///
    /// - `y`
    ///
    /// #### Returns
    ///
    /// @return If overlay responds to events at (x,y) then
    /// it returns overlay, otherwise it returns the result of `#getActualPane()`
    private Container getActualPane(Container overlay, int x, int y) {
        if (overlay != null && overlay.getResponderAt(x, y) != null) {
            return overlay;
        }
        // the first part fixes https://github.com/codenameone/CodenameOne/issues/2560
        // the second part fixes a regression caused by this when we place an overlay
        // on top of the toolbar. This happens in the Uber clone app when trying to
        // go back from the "Where To" menu
        if (menuBar != null && menuBar.contains(x, y) && !getToolbar().contains(x, y)) {
            return menuBar;
        }
        return getActualPane();
    }

    /// Removes all Components from the Content Pane
    @Override
    public void removeAll() {
        contentPane.removeAll();
    }

    /// Sets the background image to show behind the form
    ///
    /// #### Parameters
    ///
    /// - `bgImage`: the background image
    ///
    /// #### Deprecated
    ///
    /// Use the style directly
    public void setBgImage(Image bgImage) {
        getStyle().setBgImage(bgImage);
    }

    void updateIcsIconCommandBehavior() {
        int b = Display.getInstance().getCommandBehavior();
        if (b == Display.COMMAND_BEHAVIOR_ICS) {
            if (getTitleComponent().getIcon() == null) {
                Image i = Display.impl.getApplicationIconImage();
                if (i != null) {
                    int h = getTitleComponent().getStyle().getFont().getHeight();
                    i = i.scaled(h, h);
                    getTitleComponent().setIcon(i);
                }
            }
        }
    }

    /// Stops any active editing on the form.  Closes keyboard if it is opened.
    ///
    /// #### Parameters
    ///
    /// - `onFinish`: Callback to run on finish.
    @Override
    public void stopEditing(Runnable onFinish) {
        Display.getInstance().stopEditing(this, onFinish);
    }

    @Override
    public boolean isEditing() {
        return Display.getInstance().isTextEditing(this);
    }

    /// Returns the Form title text
    ///
    /// #### Returns
    ///
    /// returns the form title
    @Override
    public String getTitle() {
        if (toolbar != null) {
            Component cmp = toolbar.getTitleComponent();
            if (cmp instanceof Label) {
                return ((Label) cmp).getText();
            }
            return null;
        }
        return title.getText();
    }

    /// Sets the Form title to the given text
    ///
    /// #### Parameters
    ///
    /// - `title`: the form title
    @Override
    public void setTitle(String title) {
        if (toolbar != null) {
            toolbar.setTitle(title);
            // in desktop "native" mode the toolbar is hidden; push the title to the OS window title
            // bar instead. In "custom" mode the (visible) toolbar shows the title itself.
            if (isDesktopHideToolbar() && Display.getInstance().getCurrent() == this) { //NOPMD CompareObjectsWithEquals
                Display.getInstance().refreshNativeTitle();
            }
            return;
        }

        this.title.setText(title);

        if (!Display.getInstance().isNativeTitle()) {
            updateIcsIconCommandBehavior();
            if (isInitialized() && this.title.isTickerEnabled()) {
                int b = Display.getInstance().getCommandBehavior();
                if (b == Display.COMMAND_BEHAVIOR_BUTTON_BAR_TITLE_BACK || b == Display.COMMAND_BEHAVIOR_BUTTON_BAR_TITLE_RIGHT
                        || b == Display.COMMAND_BEHAVIOR_ICS || b == Display.COMMAND_BEHAVIOR_SIDE_NAVIGATION) {
                    titleArea.revalidateLater();
                }
                if (this.title.shouldTickerStart()) {
                    this.title.startTicker(getUIManager().getLookAndFeel().getTickerSpeed(), true);
                } else {
                    if (this.title.isTickerRunning()) {
                        this.title.stopTicker();
                    }
                }
            }
        } else {
            if (super.contains(titleArea)) {
                removeComponentFromForm(titleArea);
            }
            //if the Form is already displayed refresh the title
            if (Display.getInstance().getCurrent() == this) { //NOPMD CompareObjectsWithEquals
                Display.getInstance().refreshNativeTitle();
            }
        }
    }

    /// Adds Component to the Form's Content Pane
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the added param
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
    @Override
    public void addComponent(int index, Object constraints, Component cmp) {
        contentPane.addComponent(index, constraints, cmp);
    }

    /// Adds Component to the Form's Content Pane
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the added param
    @Override
    public void addComponent(int index, Component cmp) {
        contentPane.addComponent(index, cmp);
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

    /// Removes a component from the Form's Content Pane
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the component to be removed
    @Override
    public void removeComponent(Component cmp) {
        contentPane.removeComponent(cmp);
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
    public void animateHierarchyFadeAndWait(int duration,
                                            int startingOpacity) {
        contentPane.animateHierarchyFadeAndWait(duration, startingOpacity);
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
    public void animateUnlayout(int duration, int opacity, Runnable callback) {
        contentPane.animateUnlayout(duration, opacity, callback);
    }

    /// {@inheritDoc}
    @Override
    public void animateUnlayoutAndWait(int duration, int opacity) {
        contentPane.animateUnlayoutAndWait(duration, opacity);
    }

    final void addComponentToForm(Object constraints, Component cmp) {
        super.addComponent(constraints, cmp);
    }

    void removeComponentFromForm(Component cmp) {
        super.removeComponent(cmp);
    }

    @Override
    void addComponentToTopLevel(Object constraints, Component cmp) {
        addComponentToForm(constraints, cmp);
    }

    @Override
    void removeComponentFromTopLevel(Component cmp) {
        removeComponentFromForm(cmp);
    }

    @Override
    public boolean isTopLevelShowing() {
        return Display.getInstance().getCurrent() == this; //NOPMD CompareObjectsWithEquals
    }

    @Override
    int titleAreaHeight() {
        return getTitleArea().getHeight();
    }

    @Override
    boolean showsSelectionFor(Component c) {
        return Display.getInstance().mainSurfacePressIsOver(c);
    }

    @Override
    void commandActivatedFromList(Command cmd, ActionEvent ev) {
        actionCommandImpl(cmd);
    }

    @Override
    void commandActivatedFromComponent(Command cmd, ActionEvent ev) {
        actionCommandImplNoRecurseComponent(cmd, ev);
    }

    /// {@inheritDoc}
    ///
    /// Exactly the condition under which `#getTopLevelContainer()` answers `this`, so
    /// the walk that looks for a command host ends where the top level walk already
    /// ended for every hierarchy that exists today. An embedded form keeps handing its
    /// commands outwards, as it always has.
    @Override
    boolean isCommandHost() {
        return getParent() == null;
    }

    @Override
    void setClearCommandInternal(Command cmd) {
        setClearCommand(cmd);
    }

    /// Registering media component to this Form, that like to receive
    /// animation events
    ///
    /// #### Parameters
    ///
    /// - `mediaCmp`: the Form media component to be registered
    void registerMediaComponent(Component mediaCmp) {
        if (mediaComponents == null) {
            mediaComponents = new ArrayList<Component>();
        }
        if (!mediaComponents.contains(mediaCmp)) {
            mediaComponents.add(mediaCmp);
        }
    }

    /// Used by the implementation to prevent flickering when flushing the double buffer
    ///
    /// #### Returns
    ///
    /// true if the form has media components within it
    public final boolean hasMedia() {
        return mediaComponents != null && !mediaComponents.isEmpty();
    }

    /// Indicate that cmp would no longer like to receive animation events
    ///
    /// #### Parameters
    ///
    /// - `mediaCmp`: component that would no longer receive animation events
    void deregisterMediaComponent(Component mediaCmp) {
        mediaComponents.remove(mediaCmp);
    }

    /// The given component is interested in animating its appearance and will start
    /// receiving callbacks when it is visible in the form allowing it to animate
    /// its appearance. This method would not register a component instance more than once
    ///
    /// #### Parameters
    ///
    /// - `cmp`: component that would be animated
    @Override
    public final void registerAnimated(Animation cmp) {
        if (animatableComponents == null) {
            animatableComponents = new ArrayList<Animation>();
        }
        if (!animatableComponents.contains(cmp)) {
            animatableComponents.add(cmp);
        }
        onRegisterAnimated(cmp);
        Display.getInstance().notifyDisplay();
    }

    /// Callback that's invoked by registerAnimated to let subclasses keep
    /// track of animation registration.
    ///
    /// #### Parameters
    ///
    /// - `cmp`: component that would be animated
    protected void onRegisterAnimated(Animation cmp) {
    }

    /// Identical to the none-internal version, the difference between the internal/none-internal
    /// is that it references a different vector that is unaffected by the user actions.
    /// That is why we can dynamically register/deregister without interfering with user interaction.
    @Override
    void registerAnimatedInternal(Animation cmp) {
        if (cmp instanceof Component) {
            Component c = (Component) cmp;
            if (c.internalRegisteredAnimated) {
                return;
            }
            c.internalRegisteredAnimated = true;
        }
        if (internalAnimatableComponents == null) {
            internalAnimatableComponents = new ArrayList<Animation>();
        }
        if (!internalAnimatableComponents.contains(cmp)) {
            internalAnimatableComponents.add(cmp);
        }
        Display.getInstance().notifyDisplay();
    }

    /// Identical to the none-internal version, the difference between the internal/none-internal
    /// is that it references a different vector that is unaffected by the user actions.
    /// That is why we can dynamically register/deregister without interfering with user interaction.
    @Override
    void deregisterAnimatedInternal(Animation cmp) {
        if (internalAnimatableComponents != null) {
            if (cmp instanceof Component) {
                Component c = (Component) cmp;
                if (!c.internalRegisteredAnimated) {
                    return;
                }
                c.internalRegisteredAnimated = false;
            }
            internalAnimatableComponents.remove(cmp);
        }
    }

    /// Indicate that cmp would no longer like to receive animation events
    ///
    /// #### Parameters
    ///
    /// - `cmp`: component that would no longer receive animation events
    @Override
    public void deregisterAnimated(Animation cmp) {
        if (animatableComponents != null) {
            animatableComponents.remove(cmp);
        }
    }

    /// {@inheritDoc}
    @Override
    public boolean animate() {
        if (getParent() != null) {
            repaintAnimations();
        }
        return super.animate();
    }

    /// Makes sure all animations are repainted so they would be rendered in every
    /// frame
    void repaintAnimations() {
        if (rippleComponent != null) {
            rippleComponent.repaint();
            if (rippleMotion == null) {
                resetRippleComponent();
            }
        }
        if (animatableComponents != null) {
            loopAnimations(animatableComponents, null);
        }
        if (internalAnimatableComponents != null) {
            loopAnimations(internalAnimatableComponents, animatableComponents);
        }
        if (animMananger != null) {
            animMananger.updateAnimations();
        }
    }

    /// The form itself should
    @Override
    public int getSideGap() {
        if (getParent() == null) {
            // Top-level form shouldn't have its own sidegap.  The contentpane will.
            return 0;
        }
        return super.getSideGap();
    }

    @Override
    protected void paintScrollbars(Graphics g) {
        if (getParent() != null) {
            super.paintScrollbars(g);
        }
    }

    private void loopAnimations(ArrayList<Animation> v, ArrayList<Animation> notIn) {
        // we don't save size() in a varible since the animate method may deregister
        // the animation thus invalidating the size
        for (int iter = 0; iter < v.size(); iter++) { // NOPMD ForLoopCanBeForeach
            Animation c = v.get(iter);
            if (c == null || notIn != null && notIn.contains(c)) {
                continue;
            }
            if (c.animate()) {
                if (c instanceof Component) {
                    Rectangle rect = ((Component) c).getDirtyRegion();
                    if (rect != null) {
                        Dimension d = rect.getSize();

                        // this probably can't happen but we got a really weird partial stack trace to this
                        // method and this check doesn't hurt
                        if (d != null) {
                            ((Component) c).repaint(rect.getX(), rect.getY(), d.getWidth(), d.getHeight());
                        }
                    } else {
                        ((Component) c).repaint();
                    }
                } else {
                    Display.getInstance().repaint(c);
                }
            }
        }
    }

    /// If this method returns true the EDT won't go to sleep indefinitely
    ///
    /// #### Returns
    ///
    /// true is form has animation; otherwise false
    boolean hasAnimations() {
        return (animatableComponents != null && !animatableComponents.isEmpty())
                || (internalAnimatableComponents != null && !internalAnimatableComponents.isEmpty())
                || (animMananger != null && animMananger.isAnimating());
    }

    /// {@inheritDoc}
    @Override
    public void refreshTheme(boolean merge) {
        // when changing the theme when a title/menu bar is not visible the refresh
        // won't apply to them. We need to protect against this occurance.
        if (menuBar != null) {
            menuBar.refreshTheme(merge);
        }
        if (titleArea != null) {
            titleArea.refreshTheme(merge);
        }
        if (toolbar != null) {
            toolbar.refreshTheme(merge);
        }

        super.refreshTheme(merge);

        if (toolbar == null) {
            // when  changing the theme the menu behavior might also change
            hideMenu();
            restoreMenu();
            Command[] cmds = new Command[getCommandCount()];
            for (int iter = 0; iter < cmds.length; iter++) {
                cmds[iter] = getCommand(iter);
            }
            removeAllCommands();
            for (Command cmd : cmds) {
                addCommand(cmd, getCommandCount());
            }
            if (getBackCommand() != null) {
                setBackCommand(getBackCommand());
            }
        }

        revalidateWithAnimationSafety();
    }

    /// Exposing the background painting for the benefit of animations
    ///
    /// #### Parameters
    ///
    /// - `g`: the form graphics
    @Override
    public void paintBackground(Graphics g) {
        super.paintBackground(g);
    }

    /// This property allows us to define a an animation that will draw the transition for
    /// entering this form. A transition is an animation that would occur when
    /// switching from one form to another.
    ///
    /// #### Returns
    ///
    /// the Form in transition
    public Transition getTransitionInAnimator() {
        return transitionInAnimator;
    }

    /// This property allows us to define a an animation that will draw the transition for
    /// entering this form. A transition is an animation that would occur when
    /// switching from one form to another.
    ///
    /// #### Parameters
    ///
    /// - `transitionInAnimator`: the Form in transition
    public void setTransitionInAnimator(Transition transitionInAnimator) {
        this.transitionInAnimator = transitionInAnimator;
    }

    /// This property allows us to define a an animation that will draw the transition for
    /// exiting this form. A transition is an animation that would occur when
    /// switching from one form to another.
    ///
    /// #### Returns
    ///
    /// the Form out transition
    public Transition getTransitionOutAnimator() {
        return transitionOutAnimator;
    }

    /// This property allows us to define a an animation that will draw the transition for
    /// exiting this form. A transition is an animation that would occur when
    /// switching from one form to another.
    ///
    /// #### Parameters
    ///
    /// - `transitionOutAnimator`: the Form out transition
    public void setTransitionOutAnimator(Transition transitionOutAnimator) {
        this.transitionOutAnimator = transitionOutAnimator;
    }

    /// A listener that is invoked when a command is clicked allowing multiple commands
    /// to be handled by a single block
    ///
    /// #### Parameters
    ///
    /// - `l`: the command action listener
    @Override
    public void addCommandListener(ActionListener l) {
        if (commandListener == null) {
            commandListener = new EventDispatcher();
        }
        commandListener.addListener(l);
    }

    /// A listener that is invoked when a command is clicked allowing multiple commands
    /// to be handled by a single block
    ///
    /// #### Parameters
    ///
    /// - `l`: the command action listener
    @Override
    public void removeCommandListener(ActionListener l) {
        commandListener.removeListener(l);
    }

    /// Invoked to allow subclasses of form to handle a command from one point
    /// rather than implementing many command instances. All commands selected
    /// on the form will trigger this method implicitly.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the form commmand object
    protected void actionCommand(Command cmd) {
    }

    /// Dispatches a command via the standard form mechanism of firing a command event
    ///
    /// #### Parameters
    ///
    /// - `cmd`: The command to dispatch
    ///
    /// - `ev`: the event to dispatch
    @Override
    public void dispatchCommand(Command cmd, ActionEvent ev) {
        cmd.actionPerformed(ev);
        if (!ev.isConsumed()) {
            actionCommandImpl(cmd, ev);
        }
    }

    /// Invoked to allow subclasses of form to handle a command from one point
    /// rather than implementing many command instances
    void actionCommandImpl(Command cmd) {
        actionCommandImpl(cmd, new ActionEvent(cmd, ActionEvent.Type.Command));
    }

    /// Invoked to allow subclasses of form to handle a command from one point
    /// rather than implementing many command instances
    void actionCommandImpl(Command cmd, ActionEvent ev) {
        if (cmd == null) {
            return;
        }

        // PopGuard hook: if the dispatched command is this form's back command and
        // a pop guard is installed, consult it before the back actually fires. A
        // guard that vetoes the pop also consumes the event so the back-command's
        // own action listener never runs.
        if (popGuard != null && cmd == menuBar.getBackCommand()) { //NOPMD CompareObjectsWithEquals
            if (!checkPopGuard(com.codename1.router.PopReason.BACK_COMMAND)) {
                if (ev != null) {
                    ev.consume();
                }
                return;
            }
        }

        if (comboSelectCancelRouting) {
            if (cmd == menuBar.getCancelMenuItem()) { //NOPMD CompareObjectsWithEquals
                actionCommand(cmd);
                return;
            }
            Component c = getFocused();
            if (c != null) {
                c.fireClicked();
            }
            return;
        }
        if (cmd != menuBar.getSelectCommand()) { //NOPMD CompareObjectsWithEquals
            if (commandListener != null) {
                commandListener.fireActionEvent(ev);
                if (ev.isConsumed()) {
                    return;
                }
            }
            actionCommand(cmd);
        } else {
            Component c = getFocused();
            if (c != null) {
                c.fireClicked();
            }
        }
    }

    /// Invoked to allow subclasses of form to handle a command from one point
    /// rather than implementing many command instances
    void actionCommandImplNoRecurseComponent(Command cmd, ActionEvent ev) {
        if (cmd == null) {
            return;
        }

        if (comboSelectCancelRouting) {
            if (cmd == menuBar.getCancelMenuItem()) { //NOPMD CompareObjectsWithEquals
                actionCommand(cmd);
                return;
            }
            return;
        }
        if (cmd != menuBar.getSelectCommand()) { //NOPMD CompareObjectsWithEquals
            if (commandListener != null) {
                commandListener.fireActionEvent(ev);
                if (ev.isConsumed()) {
                    return;
                }
            }
            actionCommand(cmd);
        }
    }

    void initFocused() {
        if (focused == null) {
            Component focusable = formLayeredPane != null ?
                    formLayeredPane.findFirstFocusable() :
                    null;
            if (focusable == null) {
                focusable = getActualPane().findFirstFocusable();
            }
            setFocused(focusable);
            if (!Display.getInstance().shouldRenderSelection()) {
                return;
            }
            layoutContainer();
        }
    }

    /// Displays the current form on the screen
    @Override
    public void show() {
        Display.impl.onShow(this);
        show(false);
    }

    /// Displays the current form on the screen, this version of the method is
    /// useful for "back" navigation since it reverses the direction of the transition.
    ///
    /// Call it on the form to go back to. With the `modernDefaults` build hint, which new projects
    /// have, a call on the form that is showing already goes back to the one it was opened from;
    /// without the hint, or when there is no such form, that call only shows the same form again.
    public void showBack() {
        Form target = this;
        if (modernDefaults && cameFrom != null && getParent() == null
                && Display.getInstance().getCurrentUpcoming() == this) { //NOPMD CompareObjectsWithEquals
            target = cameFrom;
        }
        target.show(true);
    }

    /// Remembers which form this one is opened from, for `#showBack()`.
    ///
    /// #### Parameters
    ///
    /// - `from`: the form that is showing, or null
    void openedFrom(Form from) {
        if (!modernDefaults || from == null || this instanceof Dialog) {
            return;
        }
        Form f = from;
        while (f instanceof Dialog) {
            f = f.getPreviousForm();
        }
        // A form that is on the way back already was returned to with show(), and keeps its own origin.
        int depth = 0;
        for (Form p = f; p != null; p = p.cameFrom) {
            if (p == this) { //NOPMD CompareObjectsWithEquals
                return;
            }
            depth++;
            if (depth >= 50) {
                // An application that only ever opens new forms must not keep all of them alive.
                p.cameFrom = null;
            }
        }
        cameFrom = f;
    }

    /// Displays the current form on the screen
    private void show(boolean reverse) {
        if (transitionOutAnimator == null && transitionInAnimator == null) {
            initLaf(getUIManager());
        }
        initFocused();
        onShow();
        tint = false;
        if (getParent() == null) {
            com.codename1.ui.Display.getInstance().setCurrent(this, reverse);
        } else {
            revalidateWithAnimationSafety();
        }
    }

    /// {@inheritDoc}
    @Override
    void deinitializeImpl() {
        if (comboShowDepth == 0) {
            // Some input devices are compound widgets that contain
            // comboboxes.  If those comboboxes are selected, then
            // it shows the combobox popup (which is a Dialog) which will
            // denitialize the form.  We don't want this to trigger the
            // input device change (which may close the input device).
            // Specifically this is to fix an issue with the Calendar picker
            // https://groups.google.com/d/msgid/codenameone-discussions/b8e198a4-3dd1-4feb-81a1-456188e81d92%40googlegroups.com?utm_medium=email&utm_source=footer
            try {
                setCurrentInputDevice(null);
            } catch (Exception ex) {
                Log.e(ex);
            }
        }
        if (getParent() != null) {
            // The top level, not the form. getComponentForm() is null by design inside
            // a Window, so an embedded form there was never deregistered -- the mirror
            // of the registration below, which never happened either.
            TopLevelContainer host = TopLevelSupport.of(getParent());
            if (host != null) {
                host.deregisterAnimated(this);
            }
        }
        reclaimTransferredListeners();
        // And whatever a press on this form staged for the operating system. A press handler
        // that shows another form -- which is what a great many of them do -- leaves the
        // gesture behind on a form the user can no longer see, and nothing else clears it:
        // the release goes to the new form, and on a platform whose own recognizer starts the
        // session the drag begins later still. It would then have carried the hidden form's
        // payload, and reported its outcome to a component that is no longer anywhere.
        if (postureListener != null) {
            Display.getInstance().removePostureListener(postureListener);
        }
        NativeDragAndDrop.topLevelInputCancelled(this);
        super.deinitializeImpl();
        animMananger.flush();
        componentsAwaitingRelease = null;
        pressedCmp = null;
        dragged = null;
        // A form that is going away must not leave a component believing the pointer is still
        // over it: the flag would survive into the next time the form is shown, and the
        // component would paint hovered with the pointer somewhere else entirely.
        hoverTracker.pointerOver(null, -1, -1);
    }

    /// The four kinds of pointer listener an embedded form hands to its host.
    private static final int POINTER_PRESSED = 0;
    private static final int POINTER_DRAGGED = 1;
    private static final int POINTER_RELEASED = 2;
    private static final int LONG_PRESS = 3;

    /// The host an embedded form gave its pointer listeners to, or null.
    private TopLevelContainer transferredListenerHost;
    private ArrayList<TransferredListener> transferredPointerPressed;
    private ArrayList<TransferredListener> transferredPointerDragged;
    private ArrayList<TransferredListener> transferredPointerReleased;
    private ArrayList<TransferredListener> transferredLongPress;

    /// One listener this form handed to a host, and the wrapper standing in for it
    /// there.
    ///
    /// The host is given a fresh wrapper rather than the listener itself, because
    /// EventDispatcher ignores a listener it already holds: handing over one the host
    /// or another dialog already had would add nothing, and taking it off again would
    /// remove somebody else's registration. A wrapper is unique to this form and this
    /// registration, so adding and removing it can never touch anyone else's -- which
    /// a flag saying "the transfer is what put it there" could not express once more
    /// than one owner was possible.
    private static final class TransferredListener implements ActionListener {
        private final ActionListener listener;
        private final Form owner;

        TransferredListener(Form owner, ActionListener listener) {
            this.owner = owner;
            this.listener = listener;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            // Re-sourced to the form the listener was registered on. The host builds
            // these events with itself as the source, and a listener that was handed
            // over still belongs to this form: forwarding the host's event unchanged
            // handed it a Window where it had always been given the dialog, so a
            // listener comparing the source, or casting it to Form, saw something else
            // entirely -- and only on the hosted path.
            ActionEvent forwarded =
                    new ActionEvent(owner, evt.getEventType(), evt.getX(), evt.getY());
            forwarded.setPointerPressedDuringDrag(evt.isPointerPressedDuringDrag());
            listener.actionPerformed(forwarded);
            // Consumption belongs to the gesture, not to the copy, so it has to travel
            // back: the host decides what to do next by asking its own event.
            if (forwarded.isConsumed()) {
                evt.consume();
            }
        }
    }

    /// Moves a dispatcher's listeners onto the host and returns what was moved.
    ///
    /// #### Parameters
    ///
    /// - `dispatcher`: the dispatcher to drain, may be null
    ///
    /// - `host`: the top level to add them to
    ///
    /// - `kind`: which of the four pointer listener kinds these are
    ///
    /// #### Returns
    ///
    /// the listeners handed over, or null when there were none
    private ArrayList<TransferredListener> transferListeners(EventDispatcher dispatcher,
            TopLevelContainer host, int kind) {
        if (dispatcher == null) {
            return null;
        }
        ArrayList<TransferredListener> moved = new ArrayList<TransferredListener>();
        for (ActionListener l : (Collection<ActionListener>) dispatcher.getListenerCollection()) {
            TransferredListener entry = new TransferredListener(this, l);
            addTransferred(host, kind, entry);
            moved.add(entry);
        }
        return moved.isEmpty() ? null : moved;
    }

    /// Maps this class's listener kind onto the one the window's exemption registry
    /// uses, so the two never drift apart silently.
    ///
    /// #### Parameters
    ///
    /// - `kind`: a `#POINTER_PRESSED` constant
    ///
    /// #### Returns
    ///
    /// the matching `Window#POINTER_SCOPE_PRESSED` constant
    private static int pointerScopeKind(int kind) {
        switch (kind) {
            case POINTER_PRESSED:
                return Window.POINTER_SCOPE_PRESSED;
            case POINTER_DRAGGED:
                return Window.POINTER_SCOPE_DRAGGED;
            case POINTER_RELEASED:
                return Window.POINTER_SCOPE_RELEASED;
            default:
                return Window.POINTER_SCOPE_LONG_PRESS;
        }
    }

    private void addTransferred(TopLevelContainer host, int kind, TransferredListener l) {
        // Marked as this form's rather than the host's, so that a hosted overlay
        // claiming the pointer suppresses the host's own listeners without also
        // suppressing the ones the application registered on the overlay itself.
        // Recorded with the event and the owner, so a press cannot run this form's
        // release listeners and a stacked dialog cannot run the ones below it.
        if (host instanceof Window) {
            ((Window) host).addPointerScopeExempt(pointerScopeKind(kind), this, l);
        }
        switch (kind) {
            case POINTER_PRESSED:
                host.asContainer().addPointerPressedListener(l);
                break;
            case POINTER_DRAGGED:
                host.asContainer().addPointerDraggedListener(l);
                break;
            case POINTER_RELEASED:
                host.asContainer().addPointerReleasedListener(l);
                break;
            default:
                host.asContainer().addLongPressListener(l);
                break;
        }
    }

    private void removeTransferred(TopLevelContainer host, int kind,
            TransferredListener l) {
        if (host instanceof Window) {
            ((Window) host).removePointerScopeExempt(pointerScopeKind(kind), this, l);
        }
        switch (kind) {
            case POINTER_PRESSED:
                host.asContainer().removePointerPressedListener(l);
                break;
            case POINTER_DRAGGED:
                host.asContainer().removePointerDraggedListener(l);
                break;
            case POINTER_RELEASED:
                host.asContainer().removePointerReleasedListener(l);
                break;
            default:
                host.asContainer().removeLongPressListener(l);
                break;
        }
    }

    /// Takes back every pointer listener this form handed to a host when it was
    /// embedded, so nothing on the host still points into a hierarchy that has left.
    private void reclaimTransferredListeners() {
        TopLevelContainer host = transferredListenerHost;
        if (host == null) {
            return;
        }
        transferredListenerHost = null;
        reclaim(host, transferredPointerPressed, POINTER_PRESSED);
        transferredPointerPressed = null;
        reclaim(host, transferredPointerDragged, POINTER_DRAGGED);
        transferredPointerDragged = null;
        reclaim(host, transferredPointerReleased, POINTER_RELEASED);
        transferredPointerReleased = null;
        reclaim(host, transferredLongPress, LONG_PRESS);
        transferredLongPress = null;
    }

    private void reclaim(TopLevelContainer host, ArrayList<TransferredListener> moved,
            int kind) {
        if (moved == null) {
            return;
        }
        for (int iter = 0; iter < moved.size(); iter++) { // NOPMD ForLoopCanBeForeach
            TransferredListener entry = moved.get(iter);
            ActionListener l = entry.listener;
            removeTransferred(host, kind, entry);
            // Back into this form's own dispatcher, which was cleared when they were
            // handed over. Only taking them off the host would lose them outright, so a
            // dialog shown a second time would have none of the listeners it was built
            // with.
            addOwn(kind, l);
        }
    }

    /// {@inheritDoc}
    ///
    /// While this form's listeners live on a host -- which is the case for the whole
    /// time it is embedded, or hosted in a window -- additions and removals have to go
    /// there too. The host's pointer dispatch is what drives the hierarchy, so a
    /// listener added later (from `onShow()`, say) would sit in a dispatcher nothing
    /// consults, and removing a transferred one would leave it firing on the host.
    @Override
    public void addPointerPressedListener(ActionListener l) {
        if (routeToHost(POINTER_PRESSED, l, true)) {
            return;
        }
        super.addPointerPressedListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void removePointerPressedListener(ActionListener l) {
        if (routeToHost(POINTER_PRESSED, l, false)) {
            return;
        }
        super.removePointerPressedListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void addPointerDraggedListener(ActionListener l) {
        if (routeToHost(POINTER_DRAGGED, l, true)) {
            return;
        }
        super.addPointerDraggedListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void removePointerDraggedListener(ActionListener l) {
        if (routeToHost(POINTER_DRAGGED, l, false)) {
            return;
        }
        super.removePointerDraggedListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void addPointerReleasedListener(ActionListener l) {
        if (routeToHost(POINTER_RELEASED, l, true)) {
            return;
        }
        super.addPointerReleasedListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void removePointerReleasedListener(ActionListener l) {
        if (routeToHost(POINTER_RELEASED, l, false)) {
            return;
        }
        super.removePointerReleasedListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void addLongPressListener(ActionListener l) {
        if (routeToHost(LONG_PRESS, l, true)) {
            return;
        }
        super.addLongPressListener(l);
    }

    /// {@inheritDoc}
    @Override
    public void removeLongPressListener(ActionListener l) {
        if (routeToHost(LONG_PRESS, l, false)) {
            return;
        }
        super.removeLongPressListener(l);
    }

    /// Sends a listener change to the host this form transferred its listeners to.
    ///
    /// #### Parameters
    ///
    /// - `kind`: which of the four pointer listener kinds this is
    ///
    /// - `l`: the listener
    ///
    /// - `adding`: true to add, false to remove
    ///
    /// #### Returns
    ///
    /// true when the host took it, false when this form is not embedded and should
    /// keep the listener itself
    private boolean routeToHost(int kind, ActionListener l, boolean adding) {
        TopLevelContainer host = transferredListenerHost;
        if (host == null) {
            return false;
        }
        ArrayList<TransferredListener> tracked = trackedFor(kind);
        if (adding) {
            // Registered twice is registered once, as it is on any dispatcher. The
            // host's own collection ignores the duplicate, but the exemption list is
            // walked directly while an overlay owns the pointer, so a second entry
            // meant one press called the listener twice.
            if (tracked != null) {
                for (TransferredListener existing : tracked) {
                    if (sameListener(existing.listener, l)) {
                        return true;
                    }
                }
            }
            TransferredListener entry = new TransferredListener(this, l);
            addTransferred(host, kind, entry);
            if (tracked == null) {
                tracked = new ArrayList<TransferredListener>();
                setTrackedFor(kind, tracked);
            }
            tracked.add(entry);
        } else {
            // Only a registration this form made. Removing a listener it never
            // registered has always been a no-op, and the wrapper it would have to find
            // does not exist in that case.
            if (tracked != null) {
                for (int iter = 0; iter < tracked.size(); iter++) {
                    TransferredListener entry = tracked.get(iter);
                    if (sameListener(entry.listener, l)) {
                        removeTransferred(host, kind, entry);
                        tracked.remove(iter);
                        break;
                    }
                }
            }
        }
        return true;
    }

    /// Whether a wrapper handed to a host stands for the listener a caller has named.
    ///
    /// By equality, because that is how a listener is matched everywhere else:
    /// EventDispatcher adds through a list's contains and removes through its remove,
    /// and removeKeyListener does the same -- all of which compare with equals. A
    /// caller passing a distinct but equal listener is therefore naming the one already
    /// registered, and comparing by identity here read it as a different listener: a
    /// second wrapper for one registration, so the host called it twice for one event,
    /// and a removal that could not find the wrapper it had to take off.
    ///
    /// #### Parameters
    ///
    /// - `registered`: the listener a wrapper was made for
    ///
    /// - `candidate`: the listener the caller has named
    ///
    /// #### Returns
    ///
    /// true when the wrapper stands for that listener
    static boolean sameListener(ActionListener registered, ActionListener candidate) {
        if (candidate == null) {
            return registered == null;
        }
        return candidate.equals(registered);
    }

    private ArrayList<TransferredListener> trackedFor(int kind) {
        switch (kind) {
            case POINTER_PRESSED:
                return transferredPointerPressed;
            case POINTER_DRAGGED:
                return transferredPointerDragged;
            case POINTER_RELEASED:
                return transferredPointerReleased;
            default:
                return transferredLongPress;
        }
    }

    private void setTrackedFor(int kind, ArrayList<TransferredListener> v) {
        switch (kind) {
            case POINTER_PRESSED:
                transferredPointerPressed = v;
                break;
            case POINTER_DRAGGED:
                transferredPointerDragged = v;
                break;
            case POINTER_RELEASED:
                transferredPointerReleased = v;
                break;
            default:
                transferredLongPress = v;
                break;
        }
    }

    private void addOwn(int kind, ActionListener l) {
        switch (kind) {
            case POINTER_PRESSED:
                addPointerPressedListener(l);
                break;
            case POINTER_DRAGGED:
                addPointerDraggedListener(l);
                break;
            case POINTER_RELEASED:
                addPointerReleasedListener(l);
                break;
            default:
                addLongPressListener(l);
                break;
        }
    }

    /// Names the file this form shows, for a desktop window that can say so. On macOS
    /// the window's title then carries the file's icon, and a Command-click on the title
    /// lists the folders the file is in, as in every Mac document window. Platforms
    /// without such a window keep the value and ignore it. Pair it with
    /// `#setDocumentModified(boolean)` for the unsaved-changes indicator.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file's absolute path or `file:` URL, or null for a form that shows
    ///   no saved file (an unsaved document, a list of files)
    public void setDocumentFile(String path) {
        documentFile = path;
        Display.impl.documentFileChanged(this);
    }

    /// The file this form shows, see `#setDocumentFile(String)`.
    ///
    /// #### Returns
    ///
    /// the path or `file:` URL, or null
    public String getDocumentFile() {
        return documentFile;
    }

    /// Marks the document this form shows as having unsaved changes, the way the platform
    /// shows it in the window's title bar: the dot in the close button on macOS, a leading `*`
    /// in the title on Windows and Linux. `#getTitle()` keeps answering the title as set, and
    /// platforms without a desktop window ignore the indicator. Commands that follow the
    /// modified state (the `Command#DESKTOP_ROLE_SAVE` role by default) are enabled while it is
    /// set and disabled once it is cleared, see `Command#setDesktopEnabledWhenModified(boolean)`.
    ///
    /// #### Parameters
    ///
    /// - `modified`: true while the document has unsaved changes
    public void setDocumentModified(boolean modified) {
        documentModified = modified;
        documentModifiedReported = true;
        documentModifiedRevision++;
        java.util.Vector published = nativeMenuCommands();
        if (published == null) {
            published = toolbar != null ? toolbar.getAllNativeMenuCommands() : menuBar.getCommands();
        }
        Command.followDocumentModified(published, modified, this, documentModifiedRevision);
        Display.impl.documentModifiedChanged(this);
    }

    /// True while the form's document has unsaved changes, see `#setDocumentModified(boolean)`.
    ///
    /// #### Returns
    ///
    /// the modified state
    public boolean isDocumentModified() {
        return documentModified;
    }

    /// The commands this form puts on the platform's native menu, or null when it puts none
    /// there. Only a form that owns the surface publishes: an embedded one -- a Dialog hosted in
    /// a window's layered pane, a form inside an EmbeddedContainer -- would otherwise overwrite
    /// the real surface's native menu bar with its own.
    ///
    /// With native desktop chrome the (hidden) toolbar's commands are bridged to the native
    /// menu bar. That is checked BEFORE the native command behaviour: the desktop native themes
    /// declare commandBehavior Native, and with a Toolbar the commands live on the Toolbar
    /// rather than on this form's MenuBar -- publishing the MenuBar's list there handed the
    /// native menu bar nothing, so it came up empty while the Toolbar that held the commands
    /// was hidden. getAllNativeMenuCommands() includes the Toolbar's MenuBar, so nothing the
    /// other branch would publish is lost.
    java.util.Vector nativeMenuCommands() {
        if (getParent() != null) {
            return null;
        }
        java.util.Vector v = null;
        if (isDesktopNativeChrome() && toolbar != null) {
            v = toolbar.getAllNativeMenuCommands();
        } else if (Display.getInstance().isNativeCommands()) {
            v = menuBar.getCommands();
        }
        if (v != null) {
            Command.settleRadioGroups(v);
            applyDocumentModified(v);
        }
        return v;
    }

    /// Whether this form still publishes `c` in its native menu or command surface.
    boolean publishesDocumentCommand(Command c) {
        java.util.Vector v = toolbar != null ? toolbar.getAllNativeMenuCommands() : menuBar.getCommands();
        return Command.containsIdentical(v, c);
    }

    /// Applies the reported modified state to commands as they are published, so a Save
    /// command added after `#setDocumentModified(boolean)` still follows it.
    void applyDocumentModified(java.util.List commands) {
        if (documentModifiedReported) {
            Command.applyDocumentModifiedOnPublish(commands, documentModified, this, documentModifiedRevision);
        }
    }

    /// {@inheritDoc}
    @Override
    void initComponentImpl() {
        super.initComponentImpl();
        dragged = null;
        if (getParent() == null) {
            // Only a form that owns the surface follows the device fold; an embedded one is
            // laid out by the form that hosts it.
            if (postureListener == null) {
                postureListener = new PostureListener();
            }
            lastFold = FoldState.current(this);
            Display.getInstance().addPostureListener(postureListener);
        }
        // Only a form that owns the surface publishes its commands to the platform.
        // An embedded one -- a Dialog hosted in a window's layered pane, a form inside
        // an EmbeddedContainer -- would otherwise overwrite the real surface's native
        // menu bar with its own.
        if (getParent() == null) {
            java.util.Vector published = nativeMenuCommands();
            if (published != null) {
                Display.impl.setNativeCommands(published);
            }
        }
        if (getParent() != null) {
            // The top level, not the form. Inside a Window getComponentForm() is null,
            // so an embedded form registered its animations with nobody: Form.animate()
            // was never ticked, and every animateLayout() on it or its children either
            // did nothing or waited forever. The listeners below were dropped the same
            // way, and they are Container level calls, so the top level takes them.
            TopLevelContainer f = TopLevelSupport.of(getParent());
            if (f != null) {
                f.registerAnimated(this);
                // Recorded as they are handed over, because the dispatchers they came
                // from are cleared here and deinitialization would otherwise have no
                // way to say which of the host's listeners belonged to this form. Left
                // on the host they keep firing into a hierarchy that has been removed,
                // and keep it reachable.
                transferredListenerHost = f;
                transferredPointerPressed = transferListeners(
                        pointerPressedListeners, f, POINTER_PRESSED);
                pointerPressedListeners = null;
                transferredPointerDragged = transferListeners(
                        pointerDraggedListeners, f, POINTER_DRAGGED);
                pointerDraggedListeners = null;
                transferredPointerReleased = transferListeners(
                        pointerReleasedListeners, f, POINTER_RELEASED);
                pointerReleasedListeners = null;
                transferredLongPress = transferListeners(
                        longPressListeners, f, LONG_PRESS);
                longPressListeners = null;
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public boolean isSmoothScrolling() {
        return contentPane.isSmoothScrolling();
    }

    /// {@inheritDoc}
    @Override
    public void setSmoothScrolling(boolean smoothScrolling) {
        // invoked by the constructor for component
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

    /// Allows subclasses to bind functionality that occurs when
    /// a specific form or dialog appears on the screen
    protected void onShow() {
    }

    /// Allows subclasses to bind functionality that occurs when
    /// a specific form or dialog is "really" showing hence when
    /// the transition is totally complete (unlike onShow which is called
    /// on intent). The necessity for this is for special cases like
    /// media that might cause artifacts if played during a transition.
    protected void onShowCompleted() {
    }

    void onShowCompletedImpl() {
        setLightweightMode(false);
        onShowCompleted();
        if (showListener != null) {
            showListener.fireActionEvent(new ActionEvent(this, ActionEvent.Type.Show));
        }
        if (editOnShow != null) {
            editOnShow.startEditingAsync();
        }
    }

    /// This method shows the form as a modal alert allowing us to produce a behavior
    /// of an alert/dialog box. This method will block the calling thread even if the
    /// calling thread is the EDT. Notice that this method will not release the block
    /// until dispose is called even if show() from another form is called!
    ///
    /// Modal dialogs Allow the forms "content" to "hang in mid air" this is especially useful for
    /// dialogs where you would want the underlying form to "peek" from behind the
    /// form.
    ///
    /// #### Parameters
    ///
    /// - `top`: space in pixels between the top of the screen and the form
    ///
    /// - `bottom`: space in pixels between the bottom of the screen and the form
    ///
    /// - `left`: space in pixels between the left of the screen and the form
    ///
    /// - `right`: space in pixels between the right of the screen and the form
    ///
    /// - `includeTitle`: @param includeTitle whether the title should hang in the top of the screen or
    /// be glued onto the content pane
    ///
    /// - `modal`: indictes if this is a modal or modeless dialog true for modal dialogs
    /// Places the dialog box by writing the given insets into the title and content
    /// pane margins.
    ///
    /// Extracted from `#showModal(int, int, int, int, boolean, boolean, boolean)`
    /// unchanged so a dialog shown on a `com.codename1.ui.Window` can be positioned by
    /// the identical arithmetic instead of a second copy of it.
    ///
    /// #### Parameters
    ///
    /// - `top`: space in pixels above the dialog
    ///
    /// - `bottom`: space in pixels below the dialog
    ///
    /// - `left`: space in pixels left of the dialog
    ///
    /// - `right`: space in pixels right of the dialog
    ///
    /// - `includeTitle`: whether the title hangs at the top or is glued to the content
    void applyDialogMargins(int top, int bottom, int left, int right, boolean includeTitle) {
        if (!title.isVisible()) {
            includeTitle = false;
        }
        Style titleStyle = title.getStyle();
        titleStyle.removeListeners();

        Style contentStyle = contentPane.getUnselectedStyle();
        contentStyle.removeListeners();

        if (includeTitle) {
            titleStyle.setMargin(Component.TOP, top, false);
            titleStyle.setMargin(Component.BOTTOM, 0, false);
            titleStyle.setMargin(Component.LEFT, left, false);
            titleStyle.setMargin(Component.RIGHT, right, false);

            contentStyle.setMargin(Component.TOP, 0, false);
            contentStyle.setMargin(Component.BOTTOM, bottom, false);
            contentStyle.setMargin(Component.LEFT, left, false);
            contentStyle.setMargin(Component.RIGHT, right, false);
        } else {
            titleStyle.setMargin(Component.TOP, 0, false);
            titleStyle.setMargin(Component.BOTTOM, 0, false);
            titleStyle.setMargin(Component.LEFT, 0, false);
            titleStyle.setMargin(Component.RIGHT, 0, false);

            contentStyle.setMargin(Component.TOP, top, false);
            contentStyle.setMargin(Component.BOTTOM, bottom, false);
            contentStyle.setMargin(Component.LEFT, left, false);
            contentStyle.setMargin(Component.RIGHT, right, false);
        }
        titleStyle.setMarginUnit(null);
        contentStyle.setMarginUnit(null);
    }

    void showModal(int top, int bottom, int left, int right, boolean includeTitle, boolean modal, boolean reverse) {
        Display.getInstance().flushEdt();
        if (previousForm == null) {
            previousForm = Display.getInstance().getCurrent();
            // special case for application opening with a dialog before any form is shown
            if (previousForm == null) {
                previousForm = new Form();
                previousForm.show();
            } else {
                if (previousForm instanceof Dialog) {
                    Dialog previousDialog = (Dialog) previousForm;
                    if (previousDialog.isDisposed()) {
                        previousForm = Display.getInstance().getCurrentUpcoming();
                    }
                }
            }
        }

        previousForm.tint = true;
        Painter p = getStyle().getBgPainter();
        if (top > 0 || bottom > 0 || left > 0 || right > 0) {
            applyDialogMargins(top, bottom, left, right, includeTitle);
            initDialogBgPainter(p, previousForm);
            revalidate();
        } else {
            // If the keyboard was opened the top/bottom/left/right calculations
            // may be zeroes right now, but this will change when the keyboard
            // finishes closing, so we still need to add a BgPainter.
            // Fixes issue described at https://github.com/codenameone/CodenameOne/issues/1751#issuecomment-394707781
            initDialogBgPainter(p, previousForm);
        }

        initFocused();
        if (getTransitionOutAnimator() == null && getTransitionInAnimator() == null) {
            initLaf(getUIManager());
        }

        initComponentImpl();
        Display.getInstance().setCurrent(this, reverse);
        onShow();

        if (modal) {
            // called to display a dialog and wait for modality
            Display.getInstance().invokeAndBlock(new RunnableWrapper(this, p, reverse));
            // if the virtual keyboard was opend by the dialog close it
            Display.getInstance().setShowVirtualKeyboard(false);
        }
    }

    /// Allows Dialog to override background painting for blur
    ///
    /// #### Parameters
    ///
    /// - `p`: the painter
    void initDialogBgPainter(Painter p, Form previousForm) {
        if (p instanceof BGPainter && ((BGPainter) p).getPreviousForm() != null) {
            ((BGPainter) p).setPreviousForm(previousForm);
        } else {
            BGPainter b = new BGPainter(p);
            getStyle().setBgPainter(b);
            b.setPreviousForm(previousForm);
        }
    }

    /// The default version of show modal shows the dialog occupying the center portion
    /// of the screen.
    void showModal(boolean reverse) {
        showDialog(true, reverse);
    }

    /// The default version of show dialog shows the dialog occupying the center portion
    /// of the screen.
    void showDialog(boolean modal, boolean reverse) {
        int h = Display.getInstance().getDisplayHeight() - menuBar.getPreferredH() - title.getPreferredH();
        int w = Display.getInstance().getDisplayWidth();
        int topSpace = h / 100 * 20;
        int bottomSpace = h / 100 * 10;
        int sideSpace = w / 100 * 20;
        showModal(topSpace, bottomSpace, sideSpace, sideSpace, true, modal, reverse);
    }

    /// Works only for modal forms by returning to the previous form
    void dispose() {
        disposeImpl();
    }

    boolean isDisposed() {
        return false;
    }

    /// Works only for modal forms by returning to the previous form
    void disposeImpl() {
        if (previousForm != null) {
            boolean clearPrevious = Display.getInstance().getCurrent() == this; //NOPMD CompareObjectsWithEquals
            if (!clearPrevious) {
                Form f = Display.getInstance().getCurrent();
                while (f != null) {
                    if (f.previousForm == this) { //NOPMD CompareObjectsWithEquals
                        f.previousForm = previousForm;
                        previousForm = null;
                        return;
                    }
                    f = f.previousForm;
                }
            }
            previousForm.tint = false;

            if (previousForm instanceof Dialog) {
                if (!previousForm.isDisposed()) {
                    Display.getInstance().setCurrent(previousForm, false);
                }
            } else {
                Display.getInstance().setCurrent(previousForm, false);
                //previousForm.revalidate();
            }

            if (clearPrevious) {
                // enable GC to cleanup the previous form if no longer referenced
                previousForm = null;
            }
        }
    }

    boolean isMenu() {
        return false;
    }

    /// {@inheritDoc}
    @Override
    void repaint(Component cmp) {
        if (getParent() != null) {
            super.repaint(cmp);
            return;
        }


        if (cmp.hasElevation()) {
            Container surface = cmp.findSurface();
            if (surface != null) {
                surface.repaint(cmp.getAbsoluteX() + cmp.calculateShadowOffsetX(24), cmp.getAbsoluteY() + cmp.calculateShadowOffsetY(24), cmp.calculateShadowWidth(24), cmp.calculateShadowHeight(24));
                return;
            }
        }


        if (isVisible() && CN.getCurrentForm() == this) { //NOPMD CompareObjectsWithEquals
            Display.getInstance().repaint(cmp);
        }
    }

    /// {@inheritDoc}
    @Override
    public final Form getComponentForm() {
        if (getParent() != null) {
            return super.getComponentForm();
        }
        return this;
    }

    /// {@inheritDoc}
    ///
    /// A `Form` terminates the walk unless it is itself embedded in another
    /// hierarchy, exactly as `#getComponentForm()` does.
    @Override
    public TopLevelContainer getTopLevelContainer() {
        if (getParent() != null) {
            return super.getTopLevelContainer();
        }
        return this;
    }

    /// Invoked by display to hide the menu during transition
    ///
    /// #### See also
    ///
    /// - `#restoreMenu()`
    void hideMenu() {
        menuBar.unInstallMenuBar();
    }

    /// Invoked by display to restore the menu after transition
    ///
    /// #### See also
    ///
    /// - `#hideMenu()`
    void restoreMenu() {
        menuBar.installMenuBar();
    }

    @Override
    void setFocusedInternal(Component focused) {
        this.focused = focused;
    }

    /// This method changes the cmp state to be focused/unfocused and fires the
    /// focus gained/lost events.
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the Component to change the focus state
    ///
    /// - `gained`: @param gained if true this Component needs to gain focus if false
    /// it needs to lose focus
    ///
    /// #### Returns
    ///
    /// @return this method returns true if the state change needs to trigger a
    /// revalidate
    private boolean changeFocusState(Component cmp, boolean gained) {
        boolean trigger = false;
        Style selected = cmp.getSelectedStyle();
        Style unselected = cmp.getUnselectedStyle();
        //if selected style is different then unselected style there is a good
        //chance we need to trigger a revalidate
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
            fireFocusGained(cmp);
        } else {
            cmp.setFocus(false);
            cmp.fireFocusLost();
            fireFocusLost(cmp);
        }

        // The styles can differ without the preferred size actually moving, so only
        // revalidate when it really did. The test used to be inverted -- it cleared
        // the trigger when the size *changed*, which dropped the revalidate in
        // exactly the case that needs one and left neighbouring components at their
        // old positions until some unrelated layout came along.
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

    /// Returns the current focus component for this form
    ///
    /// #### Returns
    ///
    /// the current focus component for this form
    @Override
    public Component getFocused() {
        return focused;
    }

    /// Sets the focused component and fires the appropriate events to make it so
    ///
    /// #### Parameters
    ///
    /// - `focused`: the newly focused component or null for no focus
    @Override
    public void setFocused(Component focused) {
        if (this.focused == focused && focused != null) { //NOPMD CompareObjectsWithEquals
            this.focused.repaint();
            return;
        }
        Component oldFocus = this.focused;
        this.focused = focused;
        boolean triggerRevalidate = false;
        if (oldFocus != null) {
            triggerRevalidate = changeFocusState(oldFocus, false);
            //if we need to revalidate no need to repaint the Component, it will
            //be painted from the Form
            if (!triggerRevalidate && oldFocus.getParent() != null) {
                oldFocus.repaint();
            }
        }
        // a listener might trigger a focus change event essentially
        // invalidating focus so we shouldn't break that
        if (focused != null && this.focused == focused) { //NOPMD CompareObjectsWithEquals
            triggerRevalidate = changeFocusState(focused, true) || triggerRevalidate;
            //if we need to revalidate no need to repaint the Component, it will
            //be painted from the Form
            if (!triggerRevalidate) {
                focused.repaint();
            }
        }
        if (triggerRevalidate) {
            revalidateLater();
        }
    }

    /// {@inheritDoc}
    @Override
    protected void longKeyPress(int keyCode) {
        if (focused != null) {
            if (focused.getComponentForm() == this) { //NOPMD CompareObjectsWithEquals
                focused.longKeyPress(keyCode);
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public void longPointerPress(int x, int y) {
        if (longPressListeners != null && longPressListeners.hasListeners()) {
            ActionEvent ev = new ActionEvent(this, ActionEvent.Type.LongPointerPress, x, y);
            longPressListeners.fireActionEvent(ev);
            if (ev.isConsumed()) {
                return;
            }
        }
        // a long press is the touch equivalent of a right click: surface it as a context menu request
        Component ctxCmp = resolveInputComponent(x, y);
        if (ctxCmp != null && ctxCmp.fireContextMenu(x, y)) {
            return;
        }
        if (focused != null && focused.contains(x, y)) {
            if (focused.getComponentForm() == this) { //NOPMD CompareObjectsWithEquals
                LeadUtil.longPointerPress(focused, x, y);

            }
        }
    }

    /// Indicates whether this form wants to receive pointerReleased events for touch
    /// events that started in a different form
    ///
    /// #### Returns
    ///
    /// false by default
    @Override
    protected boolean shouldSendPointerReleaseToOtherForm() {
        return false;
    }

    /// Gets the next component in focus traversal order.  This will return the `Component#getNextFocusRight()`
    /// if it is set.  If not, it will return `Component#getNextFocusDown()` if it is set.  If not, it will
    /// return the next component according to the traversal order.
    ///
    /// #### Parameters
    ///
    /// - `current`: The current component.
    ///
    /// #### Returns
    ///
    /// The next component in the focus traversal order.
    public Component getNextComponent(Component current) {
        return getTabIterator(current).getNext();
    }

    /// Gets the previous component in focus traversal order.  This will return the `Component#getNextFocusLeft()`
    /// if it is set.  If not, it will return `Component#getNextFocusUp()` if it is set.  If not, it will
    /// return the previous component according to the traversal order defined by `Form#getTabIterator(com.codename1.ui.Component)`.
    ///
    /// #### Parameters
    ///
    /// - `current`: The current component.
    ///
    /// #### Returns
    ///
    /// The previous component in the traversal order.
    public Component getPreviousComponent(Component current) {
        return getTabIterator(current).getPrevious();
    }

    /// Returns an iterator that iterates over all of the components in this form, ordered
    /// by their tab index.
    ///
    /// #### Parameters
    ///
    /// - `start`: @param start The start position.  The iterator will automatically initialized such that `ListIterator#next()`
    /// will return the next component in the traversal order, and the `ListIterator#previous()` returns the previous
    /// component in traversal order.
    ///
    /// #### Returns
    ///
    /// An iterator for the traversal order of the components in this form.
    ///
    /// #### See also
    ///
    /// - #getNextComponent(com.codename1.ui.Component)
    ///
    /// - #getPreviousComponent(com.codename1.ui.Component)
    ///
    /// - Component#getPreferredTabIndex()
    ///
    /// - Component#setPreferredTabIndex(int)
    @Override
    public TabIterator getTabIterator(Component start) {
        return buildTabIterator(this, start);
    }

    /// Builds the traversal order for a top level. Shared with `Window`, which needs
    /// the identical ordering rules but is not a `Form`.
    ///
    /// #### Parameters
    ///
    /// - `root`: the top level to walk
    ///
    /// - `start`: the component to start from
    ///
    /// #### Returns
    ///
    /// the traversal iterator
    static TabIterator buildTabIterator(Container root, Component start) {
        root.updateTabIndices(0);
        java.util.List<Component> out = new ArrayList<Component>();
        out.addAll(ComponentSelector.select("*", root).filter(new TabIteratorFilter()));
        Collections.sort(out, new TabIteratorComparator());
        return new TabIterator(out, start);
    }

    /// The traversal order a desktop keyboard walks with Tab.
    ///
    /// Deliberately NOT `#buildTabIterator(Container, Component)`, whose filter is opt-in:
    /// `Component#getPreferredTabIndex()` defaults to -1 and `TextArea` is the only class in the
    /// framework that ever calls `setPreferredTabIndex(0)`, so that iterator holds text areas and
    /// nothing else. That is right for what built it -- "next field while editing", which is what
    /// `TextEditUtil` and `Picker` use it for -- and wrong for Tab, which would then walk between
    /// a form's text fields and skip every button, checkbox and slider between them.
    ///
    /// A desktop keyboard should reach whatever the pointer reaches, so the filter here is
    /// focusability itself. An explicit `preferredTabIndex` still wins: those components sort to
    /// the front in the order they were numbered, which is the whole point of setting one.
    /// Everything else keeps document order, because `Collections#sort` is stable and
    /// `ComponentSelector` walks the tree in the order the form reads.
    ///
    /// #### Parameters
    ///
    /// - `root`: the top level to walk
    ///
    /// - `start`: the component to start from
    ///
    /// #### Returns
    ///
    /// the desktop traversal iterator
    static TabIterator buildDesktopTabIterator(Container root, Component start) {
        root.updateTabIndices(0);
        java.util.List<Component> out = new ArrayList<Component>();
        out.addAll(ComponentSelector.select("*", root).filter(new DesktopTabIteratorFilter()));
        Collections.sort(out, new DesktopTabIteratorComparator());
        return new TabIterator(out, start);
    }

    /// {@inheritDoc}
    @Override
    public void keyPressed(int keyCode) {
        int game = Display.getInstance().getGameAction(keyCode);
        if (desktopKeyPressed(keyCode)) {
            return;
        }
        if (menuBar.handlesKeycode(keyCode) && !focusedHandlesInput(keyCode)) {
            menuBar.keyPressed(keyCode);
            return;
        }

        //Component focused = focusManager.getFocused();
        if (focused != null) {
            if (focused.isEnabled()) {
                focused.keyPressed(keyCode);
            }
            if (focused.handlesInput()) {
                return;
            }
            if (focused.getComponentForm() == this) { //NOPMD CompareObjectsWithEquals
                //if the arrow keys have been pressed update the focus.
                updateFocus(game);
            } else {
                initFocused();
            }
        } else {
            initFocused();
            if (focused == null) {
                getContentPane().moveScrollTowards(game, null);
            }
        }

    }

    /// Returns the layout manager of the form's content pane.
    ///
    /// #### See also
    ///
    /// - #getActualLayout() For the actual layout of the form.
    @Override
    public Layout getLayout() {
        return contentPane.getLayout();
    }

    /// {@inheritDoc}
    @Override
    public void setLayout(Layout layout) {
        if (layout instanceof BorderLayout || layout instanceof FoldLayout) {
            // A FoldLayout pane fills its side of the hinge and scrolls by itself; a scrolling
            // content pane would size the panes to their preferred height instead.
            setScrollable(false);
        }
        contentPane.setLayout(layout);
    }

    /// When set to true the physical back button will minimize the application
    ///
    /// #### Returns
    ///
    /// the minimizeOnBack
    public boolean isMinimizeOnBack() {
        return menuBar.isMinimizeOnBack();
    }

    /// When set to true the physical back button will minimize the application
    ///
    /// #### Parameters
    ///
    /// - `minimizeOnBack`: the minimizeOnBack to set
    public void setMinimizeOnBack(boolean minimizeOnBack) {
        menuBar.setMinimizeOnBack(minimizeOnBack);
    }

    /// True when the focused component turns key codes into text, so soft key mapping must not
    /// intercept keys ahead of it.
    ///
    /// A port is free to map a soft key onto any key code, and the desktop port uses the function
    /// keys: `VK_F1` is 112, which is also the character code of a lowercase `p`. Key codes and
    /// character codes share one value space here, so a text component would silently never receive
    /// that character -- one letter of the alphabet simply stopped working.
    ///
    /// `Component#handlesInput()` is too broad a test for this: lists, editable sliders and map
    /// components set it for focus traversal while still expecting the back and menu commands to
    /// reach the menu bar, so only components that declare themselves raw text editors take
    /// priority here.
    ///
    /// Only a code that could stand for a printable character can collide with a soft key mapping
    /// in the first place. A port is free to use a negative code for Back or Menu, and those cannot
    /// be typed, so handing them to the editor would cost the form its back command, pop guard and
    /// minimize-on-back behaviour for as long as the editor had focus -- and the editor would drop
    /// them anyway.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the code being dispatched
    private boolean focusedHandlesInput(int keyCode) {
        if (keyCode < FIRST_PRINTABLE_KEY_CODE || keyCode == DELETE_KEY_CODE) {
            return false;
        }
        return focused != null && focused.consumesRawTextInput() && focused.isEnabled()
                && focused.getComponentForm() == this; //NOPMD CompareObjectsWithEquals
    }

    /// Horizontal tab. Ports deliver Tab as its character code, which is what
    /// `JavaSEPort.C.getCode` returns for a key event whose `getKeyChar()` is defined -- Tab's
    /// is, so it arrives here as 9 rather than as an AWT virtual key.
    private static final int KEY_TAB = 9;

    /// Escape, likewise delivered as its character code.
    private static final int KEY_ESCAPE = 27;

    /// The two keyboard conventions every desktop toolkit has and Codename One never had.
    ///
    /// **Tab / Shift-Tab moves focus.** The traversal order itself is not new -- `TabIterator`,
    /// `getNextComponent` and `preferredTabIndex` have been here for years -- but nothing was
    /// ever wired to the key, so the only consumers were "next field while editing" paths in
    /// the ports. On a desktop a form that cannot be operated from the keyboard is not a
    /// desktop form.
    ///
    /// **Escape means cancel.** On a `Dialog` it does what the window's own close control does,
    /// which is already written as "the back command, or dispose when there isn't one". On a
    /// plain form it fires the back command and does nothing at all when there is none -- Escape
    /// must never be able to exit an application.
    ///
    /// Enter needs nothing here: ports already map it to `GAME_KEY_CODE_FIRE` and
    /// `keyReleased` already fires `getDefaultCommand()` on `GAME_FIRE`.
    ///
    /// The whole method is gated on `Display#isDesktop()`, so no mobile key dispatch and no
    /// mobile screenshot baseline moves. Returning true means the key was consumed.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the code being dispatched
    ///
    /// #### Returns
    ///
    /// true when this form handled the key and dispatch should stop
    /// Set when an Escape PRESS was consumed here, so the matching RELEASE can be swallowed.
    ///
    /// Escape is not merely a desktop convention, it is the back key: JavaSEPort's
    /// getBackKeyCode returns VK_ESCAPE and Display.init assigns that to MenuBar.backSK. So
    /// without this the one keystroke acts twice -- the press invokes the back command here,
    /// and the release satisfies menuBar.handlesKeycode(backSK) in keyReleased and invokes it
    /// again. Two screens pop for one Escape.
    ///
    /// Static, not per instance, because the release does not necessarily arrive at the form
    /// that consumed the press: a Dialog disposes on the press and the release is then
    /// delivered to its owner, which is exactly the case where a second back would fire on the
    /// wrong screen. One keystroke is in flight at a time and this is EDT-only state, so a
    /// plain static is the whole mechanism -- no locking, per this codebase's threading model.
    private static boolean escapeConsumedOnPress;

    private boolean desktopKeyPressed(int keyCode) {
        if (!Display.getInstance().isDesktop()) {
            return false;
        }
        if (runKeyboardShortcut(keyCode)) {
            return true;
        }
        if (keyCode == KEY_TAB) {
            // Known limitation, on the two ParparVM desktop ports: this is not reached while a
            // native text editor holds the keystroke. The Win32 EDIT control answers
            // DLGC_WANTALLKEYS, and the GTK handler deliberately returns FALSE so a focused
            // peer keeps its own input -- returning TRUE there unconditionally is what once
            // made typing into the native editor show nothing. So the commonest desktop case,
            // tabbing from one text field to the next, still traverses nothing on Windows and
            // Linux; tabbing between non-editing components works everywhere.
            //
            // Closing it means intercepting Tab inside each port's native editor and
            // committing before forwarding, which is surgery on the text-input path of two
            // ports that cannot be exercised from here. Left for a change that can be run on
            // both, rather than written blind against the one path with a history of
            // swallowing every keystroke.
            if (focused instanceof com.codename1.ui.table.DataGrid && focused.handlesInput()
                    && focused.getComponentForm() == this) { //NOPMD CompareObjectsWithEquals
                // a grid moves between its cells on Tab, as a desktop table does
                return false;
            }
            return moveFocusByTab(Display.getInstance().isShiftKeyDown());
        }
        if (keyCode == KEY_ESCAPE) {
            if (escapePressed()) {
                escapeConsumedOnPress = true;
                return true;
            }
            // Not consumed -- no back command to run. Fall through so the existing MenuBar
            // path keeps whatever it did before, including minimizeOnBack.
            return false;
        }
        return false;
    }

    /// Binds a command to the keyboard while this form or dialog is showing, through the
    /// accelerator set with `Command#setDesktopShortcut(char, int)`: Cmd+W on a Mac and
    /// Ctrl+W elsewhere for `setDesktopShortcut('W')`. It is how a window that has no menu
    /// bar of its own -- a Settings window, an inspector, any dialog -- answers the
    /// shortcuts a desktop user expects of it, closing on Cmd+W above all.
    ///
    /// The command runs when the key is pressed with exactly the modifiers it asks for; the
    /// keystroke then goes no further. Only desktops deliver modifiers, so elsewhere the
    /// binding does nothing. A command already on the platform's menu bar needs no binding:
    /// the menu answers its accelerator itself.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: a command with a desktop shortcut
    public void addKeyboardShortcut(Command cmd) {
        if (keyboardShortcuts == null) {
            keyboardShortcuts = new ArrayList<Command>();
        }
        if (!keyboardShortcuts.contains(cmd)) {
            keyboardShortcuts.add(cmd);
        }
        // tells a desktop port to hand this form Ctrl and Cmd combinations it would otherwise
        // keep for itself
        putClientProperty("cn1$shortcutKeys", Boolean.TRUE);
    }

    /// Removes a binding made with `#addKeyboardShortcut(Command)`.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the command to unbind
    public void removeKeyboardShortcut(Command cmd) {
        if (keyboardShortcuts != null) {
            keyboardShortcuts.remove(cmd);
        }
    }

    // runs the keyboard shortcut the key and the modifiers held name, if one is bound
    private boolean runKeyboardShortcut(int keyCode) {
        if (keyboardShortcuts == null || keyCode <= 0 || keyCode > 0xffff) {
            return false;
        }
        Display d = Display.getInstance();
        int mods = 0;
        // the primary modifier is Command on Apple platforms and Control everywhere else; on a
        // Mac, Control+W is an ordinary key (Emacs-style editing), never Close
        String platform = d.getPlatformName();
        if ("HTML5".equals(platform)) {
            // a browser: the primary modifier is the one of the computer it runs on
            platform = d.getProperty("HTML5.platformName", platform);
        }
        boolean apple = "mac".equals(platform) || "ios".equals(platform);
        if (apple ? d.isMetaKeyDown() : d.isControlKeyDown()) {
            mods |= Command.DESKTOP_SHORTCUT_MODIFIER_PRIMARY;
        } else if (apple ? d.isControlKeyDown() : d.isMetaKeyDown()) {
            // the other modifier names no shortcut on this platform
            return false;
        }
        if (d.isShiftKeyDown()) {
            mods |= Command.DESKTOP_SHORTCUT_MODIFIER_SHIFT;
        }
        if (d.isAltKeyDown()) {
            mods |= Command.DESKTOP_SHORTCUT_MODIFIER_ALT;
        }
        if (mods == 0) {
            // a bare letter is typing, never a shortcut
            return false;
        }
        int key = Character.toUpperCase((char) keyCode);
        for (Command c : keyboardShortcuts) {
            if (c.getDesktopShortcutKeyChar() == key && c.getDesktopShortcutModifiers() == mods && c.isEnabled()) {
                ActionEvent ev = new ActionEvent(c, ActionEvent.Type.KeyPress, keyCode);
                c.actionPerformed(ev);
                if (!ev.isConsumed()) {
                    actionCommandImpl(c, ev);
                }
                return true;
            }
        }
        return false;
    }

    /// True when the Escape release belongs to a press this class already acted on, in which
    /// case the caller must not let it reach the MenuBar back-key path as well.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the key being released
    ///
    /// #### Returns
    ///
    /// true when the release has been swallowed
    private boolean desktopKeyReleased(int keyCode) {
        if (keyCode == KEY_ESCAPE && escapeConsumedOnPress) {
            escapeConsumedOnPress = false;
            return true;
        }
        return false;
    }

    /// Moves focus one step along the tab order, wrapping at either end so the keyboard can
    /// never strand itself. Answers false when there is nothing else focusable, leaving the key
    /// to ordinary dispatch.
    ///
    /// #### Parameters
    ///
    /// - `backwards`: true for Shift-Tab
    boolean moveFocusByTab(boolean backwards) {
        Component from = focused;
        if (from == null || from.getComponentForm() != this) { //NOPMD CompareObjectsWithEquals
            initFocused();
            from = focused;
        }
        TabIterator order = buildDesktopTabIterator(this, from);
        Component next = backwards ? order.getPrevious() : order.getNext();
        if (next == null) {
            // Ran off the end. Wrap, so the keyboard can never strand itself at the last
            // control of a form with no way back except the pointer.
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

    /// Whether Tab has nowhere to go on to from the focus, or Shift-Tab for backwards. That is so
    /// both ways when there is no more than one component. A component that names the next one
    /// itself is at no end, wherever it stands.
    boolean isAtTabEnd(boolean backwards) {
        TabIterator order = buildDesktopTabIterator(this, focused);
        return (backwards ? order.getPrevious() : order.getNext()) == null;
    }

    /// Escape on an ordinary form: the back command when there is one, nothing otherwise.
    /// `Dialog` overrides this to close itself.
    boolean escapePressed() {
        if (closeShowingSideMenu()) {
            return true;
        }
        Command back = getBackCommand();
        if (back == null) {
            return false;
        }
        // Exactly the order the hardware back key uses in MenuBar.keyReleased, because on the
        // desktop this IS the hardware back key -- JavaSEPort.getBackKeyCode() returns
        // VK_ESCAPE. Two things follow from that and both were wrong here:
        //
        // The guard is consulted BEFORE the command runs. Asking afterwards means a veto
        // arrives once the back command has already navigated away or discarded the state it
        // was guarding. A vetoed Escape still counts as handled, so the caller suppresses the
        // matching release and the MenuBar path does not get to retry it.
        //
        // And one event is carried through the dispatch, so a command that consumes it
        // suppresses the form-level routing. Building a second event for actionCommandImpl
        // meant consumption could not be seen there.
        if (!checkPopGuard(com.codename1.router.PopReason.HARDWARE_BACK)) {
            return true;
        }
        ActionEvent ev = new ActionEvent(back, ActionEvent.Type.Command);
        back.actionPerformed(ev);
        if (!ev.isConsumed()) {
            actionCommandImpl(back, ev);
        }
        return true;
    }

    /// Back, and Escape on a desktop, close an open side menu before anything else, as Back
    /// dismisses a drawer on every platform that has one. Without this the back command behind
    /// the menu ran: the app left the screen with the menu still drawn over it, or, on a screen
    /// with no back command, Android minimized the app.
    ///
    /// #### Returns
    ///
    /// true when a side menu was open and is now closing
    boolean closeShowingSideMenu() {
        Toolbar t = getToolbar();
        if (t == null || !t.isSideMenuShowing()) {
            return false;
        }
        t.closeSideMenu();
        return true;
    }

    /// Space, the lowest code that stands for a character a text component can receive.
    private static final int FIRST_PRINTABLE_KEY_CODE = 32;

    /// Delete sits above space in the code space but is not printable.
    private static final int DELETE_KEY_CODE = 127;

    /// {@inheritDoc}
    @Override
    public void keyReleased(int keyCode) {
        int game = Display.getInstance().getGameAction(keyCode);
        if (desktopKeyReleased(keyCode)) {
            return;
        }
        if (menuBar.handlesKeycode(keyCode) && !focusedHandlesInput(keyCode)) {
            menuBar.keyReleased(keyCode);
            return;
        }

        //Component focused = focusManager.getFocused();
        if (focused != null) {
            if (focused.getComponentForm() == this) { //NOPMD CompareObjectsWithEquals
                if (focused.isEnabled()) {
                    focused.keyReleased(keyCode);
                }
            }
        }

        // prevent the default action from stealing the behavior from the popup/combo box...
        if (game == Display.GAME_FIRE) {
            Command defaultCmd = getDefaultCommand();
            if (defaultCmd != null) {
                defaultCmd.actionPerformed(new ActionEvent(defaultCmd, keyCode));
                actionCommandImpl(defaultCmd);
            }
        }
        fireKeyEvent(keyListeners, keyCode);
        fireKeyEvent(gameKeyListeners, game);
    }

    private void fireKeyEvent(HashMap<Integer, ArrayList<ActionListener>> keyListeners, int keyCode) {
        if (keyListeners != null) {
            ArrayList<ActionListener> listeners = keyListeners.get(Integer.valueOf(keyCode));
            if (listeners != null) {
                ActionEvent evt = new ActionEvent(this, keyCode);
                for (ActionListener listener : listeners) {
                    listener.actionPerformed(evt);
                    if (evt.isConsumed()) {
                        return;
                    }
                }
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public void keyRepeated(int keyCode) {
        if (focused != null) {
            if (focused.isEnabled()) {
                focused.keyRepeated(keyCode);
            }
            int game = Display.getInstance().getGameAction(keyCode);
            // this has issues in the WTK
            // Fix for issue 433: the focus might be changed by the key repeated method in a way that can turn it to null
            if (!focused.handlesInput()
                    && (game == Display.GAME_DOWN || game == Display.GAME_UP || game == Display.GAME_LEFT || game == Display.GAME_RIGHT)) {
                keyPressed(keyCode);
                keyReleased(keyCode);
            }
        } else {
            keyPressed(keyCode);
            keyReleased(keyCode);
        }
    }

    private void initRippleEffect(int x, int y, Component cmp) {
        if (cmp.isRippleEffect()) {
            Motion motion = Motion.createEaseInMotion(0, 1000, 800);
            motion.start();
            setRippleMotion(motion);
            setRippleComponent(cmp);
            rippleX = x;
            rippleY = y;
        }
    }

    private void tactileTouchVibe(int x, int y, Component cmp) {
        if (tactileTouchDuration > 0 && cmp.isTactileTouch(x, y)) {
            Display.getInstance().vibrate(tactileTouchDuration);
        }
    }

    //https://github.com/codenameone/CodenameOne/issues/2352
    private void cancelScrolling(Component cmp) {
        Container parent = cmp.getParent();
        //loop over the parents to check if there is a scrolling
        //gesture that should be stopped
        while (parent != null) {
            if (parent.draggedMotionX != null || parent.draggedMotionY != null) {
                parent.draggedMotionX = null;
                parent.draggedMotionY = null;
            }
            parent = parent.getParent();
        }
    }

    /// This method fixes [this tensile drag issue](https://github.com/codenameone/CodenameOne/issues/2352).
    /// However, this might be undesireable in some cases and so this method
    /// can be overriden to return false in some cases.
    ///
    /// #### Parameters
    ///
    /// - `x`: the x position of a pointer press operation
    ///
    /// - `y`: the y position of a pointer press operation
    ///
    /// #### Returns
    ///
    /// true if drag should be resumed and false otherwise
    protected boolean resumeDragAfterScrolling(int x, int y) {
        Component cmp = getComponentAt(x, y);
        while (cmp != null && cmp.isIgnorePointerEvents()) {
            cmp = cmp.getParent();
        }
        if (cmp != null) {
            cmp = LeadUtil.leadParentImpl(cmp);

            if (isCurrentlyScrolling(cmp)) {
                cancelScrolling(cmp);
                cmp.initDragAndDrop(x, y);
                Display.getInstance().pointerDragged(new int[]{x}, new int[]{y});
                return true;
            }
        }
        return false;
    }

    private void setPressedCmp(Component cmp) {
        cmp = LeadUtil.leadParentImpl(cmp);
        pressedCmp = cmp;
        if (cmp == null) {
            pressedCmpAbsBounds.setBounds(0, 0, 0, 0);
        } else {
            pressedCmpAbsBounds.setBounds(cmp.getAbsoluteX(), cmp.getAbsoluteY(), cmp.getWidth(), cmp.getHeight());
        }

    }

    /// Gets the handle for the current pointer press event.  A new object
    /// is generated for each pointer press.
    ///
    @Override
    Object getCurrentPointerPress() {
        return currentPointerPress;
    }


    /// Resolves the component under the given coordinates for device-input listener dispatch
    /// (context menu, stylus), mirroring the resolution used for normal pointer dispatch.
    private Component resolveInputComponent(int x, int y) {
        Container actual = getActualPane(formLayeredPane, x, y);
        if (actual == null) {
            return null;
        }
        Component cmp = actual.getComponentAt(x, y);
        while (cmp != null && cmp.isIgnorePointerEvents()) {
            cmp = cmp.getParent();
        }
        return cmp;
    }

    /// {@inheritDoc}
    @Override
    public void pointerPressed(int x, int y) {
        // Device-input dispatch happens here, at the form level, so it works uniformly for every
        // component (including ones such as Button that override pointerPressed without calling
        // super). A secondary (right / stylus barrel) button press is a context menu request; if a
        // listener consumes it the normal press is suppressed. Stylus presses are also surfaced
        // here so addStylusListener fires regardless of the target component.
        if (Display.getInstance().getPointerButton() == PointerEvent.BUTTON_SECONDARY) {
            Component ctxCmp = resolveInputComponent(x, y);
            if (ctxCmp != null && ctxCmp.fireContextMenu(x, y)) {
                return;
            }
        }
        if (Display.getInstance().isStylusPointer()) {
            Component stylusCmp = resolveInputComponent(x, y);
            if (stylusCmp != null) {
                stylusCmp.fireStylusEvent(ActionEvent.Type.PointerPressed, x, y);
            }
        }
        currentPointerPress = new Object();
        // a press (the start of a click or drag) dismisses any tooltip so it can't linger
        // over a drag image or get stranded when the gesture rebuilds the UI
        if (TooltipManager.getInstance() != null) {
            TooltipManager.getInstance().clearTooltip();
        }
        // See https://github.com/codenameone/CodenameOne/issues/2352
        if (resumeDragAfterScrolling(x, y)) {
            pointerPressedAgainDuringDrag = true;
            return;
        }


        setPressedCmp(null);
        stickyDrag = null;
        dragStopFlag = false;
        dragged = null;
        boolean isScrollWheeling = Display.impl.isScrollWheeling();
        if (pointerPressedListeners != null && pointerPressedListeners.hasListeners()) {
            ActionEvent e = new ActionEvent(this, ActionEvent.Type.PointerPressed, x, y);
            pointerPressedListeners.fireActionEvent(e);
            if (e.isConsumed()) {
                return;
            }
        }
        //check if the click is relevant to the menu bar.
        /*
        if (menuBar.contains(x, y)) {
            Component cmp = menuBar.getComponentAt(x, y);
            while (cmp != null && cmp.isIgnorePointerEvents()) {
                cmp = cmp.getParent();
            }
            if (cmp != null && cmp.isEnabled()) {
                cmp.pointerPressed(x, y);
                tactileTouchVibe(x, y, cmp);
                initRippleEffect(x, y, cmp);
            }
            return;
        }
        */
        Container actual = getActualPane(formLayeredPane, x, y);
        if (y >= actual.getY() && x >= actual.getX()) {
            Component cmp = actual.getComponentAt(x, y);
            while (cmp != null && cmp.isIgnorePointerEvents()) {
                cmp = cmp.getParent();
            }
            if (cmp != null) {


                cmp = LeadUtil.leadParentImpl(cmp);
                cmp.initDragAndDrop(x, y);
                if (!cmp.isDragAndDropInitialized()) {
                    Container draggableCnt = cmp.getParent();
                    while (draggableCnt != null && !draggableCnt.isDraggable()) {
                        draggableCnt = draggableCnt.getParent();
                    }
                    if (draggableCnt != null && draggableCnt.isDraggable() && !(draggableCnt instanceof Form)) {
                        draggableCnt.initDragAndDrop(x, y);
                    }
                }
                if (isCurrentlyScrolling(cmp)) {
                    dragStopFlag = true;
                    cmp.clearDrag();
                    return;
                }

                if (cmp.isEnabled()) {
                    if (!isScrollWheeling && cmp.isFocusable()) {
                        setFocused(cmp);
                    }
                    setPressedCmp(cmp);

                    LeadUtil.pointerPressed(cmp, x, y);
                    tactileTouchVibe(x, y, cmp);
                    initRippleEffect(x, y, cmp);
                }

            }
        } else {
            if (y < actual.getY()) {
                Component cmp = getTitleArea().getComponentAt(x, y);
                while (cmp != null && cmp.isIgnorePointerEvents()) {
                    cmp = cmp.getParent();
                }
                if (cmp != null) {

                    cmp = LeadUtil.leadParentImpl(cmp);
                    // Native drag and drop is primed here too. This branch does not call
                    // initDragAndDrop -- the lightweight drag has never worked in the title
                    // area -- so without this a Toolbar component given a native drag operation
                    // silently could not be dragged, while the same component in the content
                    // pane could.
                    NativeDragAndDrop.pressedOn(cmp, x, y);
                    setPressedCmp(cmp);
                    LeadUtil.pointerPressed(cmp, x, y);

                    tactileTouchVibe(x, y, cmp);
                    initRippleEffect(x, y, cmp);
                }
            } else {
                Component cmp = ((BorderLayout) super.getLayout()).getWest();
                if (cmp != null) {
                    cmp = ((Container) cmp).getComponentAt(x, y);
                    while (cmp != null && cmp.isIgnorePointerEvents()) {
                        cmp = cmp.getParent();
                    }
                    if (cmp != null) {
                        cmp = LeadUtil.leadParentImpl(cmp);
                        cmp.initDragAndDrop(x, y);

                        setPressedCmp(cmp);
                        LeadUtil.pointerPressed(cmp, x, y);
                        tactileTouchVibe(x, y, cmp);
                        initRippleEffect(x, y, cmp);
                    }
                }
            }
        }
        initialPressX = x;
        initialPressY = y;
    }

    private boolean isCurrentlyScrolling(Component cmp) {
        Container parent = cmp.getParent();
        //loop over the parents to check if there is a scrolling 
        //gesture that should be stopped
        while (parent != null) {
            if (parent.draggedMotionX != null || parent.draggedMotionY != null) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }


    @Override
    public <C extends Component> void addComponentAwaitingRelease(C c) {
        if (componentsAwaitingRelease == null) {
            componentsAwaitingRelease = new ArrayList<Component>();
        }
        componentsAwaitingRelease.add(c);
    }

    @Override
    public <C extends Component> void removeComponentAwaitingRelease(C c) {
        if (componentsAwaitingRelease != null) {
            componentsAwaitingRelease.remove(c);
        }
    }

    @Override
    public void clearComponentsAwaitingRelease() {
        if (componentsAwaitingRelease != null) {
            componentsAwaitingRelease.clear(); //componentsAwatingRelease = null;  //can be set to null or cleared, would be the same. clear may save some unnecessary GC operations when some releasable components are pressed multiple times
        }
    }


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
            } else if (pendingCLead instanceof ReleasableComponent && ((ReleasableComponent) pendingCLead).isAutoRelease()) {
                componentsAwaitingRelease = null;
                LeadUtil.dragInitiated(pendingC);
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public void pointerDragged(int x, int y) {
        if (Display.getInstance().isStylusPointer()) {
            Component stylusCmp = resolveInputComponent(x, y);
            if (stylusCmp != null) {
                stylusCmp.fireStylusEvent(ActionEvent.Type.PointerDrag, x, y);
            }
        }
        // disable the drag stop flag if we are dragging again
        boolean isScrollWheeling = Display.impl.isScrollWheeling();
        if (dragStopFlag) {
            // The press this gesture really was, dispatched now and at *this* position. What
            // the original press staged for the operating system goes first: it was staged
            // where the finger landed, on a payload the component may pick per position, and
            // the press about to run stages this gesture again from where it now is. Without
            // that, the staging guard -- which refuses one press the slot another press owns --
            // would keep the older one, and with it a drag origin two hundred pixels back that
            // makes this very packet look like a drag.
            NativeDragAndDrop.gestureCancelled();
            pointerPressed(x, y);
        }
        // A press that landed on a native drag source becomes an operating system drag here,
        // as soon as it has moved far enough to be a drag rather than a click. From that point
        // the platform owns the gesture, so nothing below runs for it.
        //
        // After the dragStopFlag recovery above, deliberately. A press that lands on a
        // momentum-scrolling container is stopping the glide, and the press it was is only
        // dispatched by that recovery -- so asking first handed the row to the operating system
        // on the very first motion packet, and grabbing a moving list started an outbound drag
        // instead of stopping it. Run afterwards, the recovery restages the press at this
        // position, which leaves this packet below the drag threshold; a gesture that really
        // does go on to drag still starts one on the next.
        if (NativeDragAndDrop.pointerDragged(x, y)) {
            return;
        }
        autoRelease(x, y);
        boolean localPointerPressedAgainDuringDrag = pointerPressedAgainDuringDrag;
        pointerPressedAgainDuringDrag = false;
        if (pointerDraggedListeners != null) {
            ActionEvent av = new ActionEvent(this, ActionEvent.Type.PointerDrag, x, y);
            av.setPointerPressedDuringDrag(localPointerPressedAgainDuringDrag);
            pointerDraggedListeners.fireActionEvent(av);
            if (av.isConsumed()) {
                return;
            }
        }

        setRippleMotion(null);

        if (dragged != null) {
            LeadUtil.pointerDragged(dragged, x, y);
            return;
        }

        if (pressedCmp != null && pressedCmp.isStickyDrag()) {
            stickyDrag = pressedCmp;
        }

        if (stickyDrag != null) {
            LeadUtil.pointerDragged(stickyDrag, x, y);
            repaint();
            return;
        }
        Container actual = getActualPane(formLayeredPane, x, y);
        if (x < actual.getX()) {
            // special case for sidemenu
            Component cmp = ((BorderLayout) super.getLayout()).getWest();
            if (cmp != null) {
                cmp = ((Container) cmp).getComponentAt(x, y);
                while (cmp != null && cmp.isIgnorePointerEvents()) {
                    cmp = cmp.getParent();
                }

                if (cmp != null && cmp.isEnabled()) {
                    cmp.pointerDragged(x, y);
                    cmp.repaint();
                    if (cmp == pressedCmp && cmp.isStickyDrag()) { //NOPMD CompareObjectsWithEquals
                        stickyDrag = cmp;
                    }
                }
            }
            return;
        }
        Component cmp = actual.getComponentAt(x, y);
        while (cmp != null && cmp.isIgnorePointerEvents()) {
            cmp = cmp.getParent();
        }
        if (cmp != null) {
            if (!isScrollWheeling && cmp.isFocusable() && cmp.isEnabled()) {
                setFocused(cmp);
            }
            cmp = LeadUtil.leadParentImpl(cmp);

            // Mirror the isEnabled() gate that pointerPressed and the
            // sidemenu-drag branch above already apply: a disabled component
            // must not receive drag events. See #1592.
            if (cmp.isEnabled()) {
                LeadUtil.pointerDragged(cmp, x, y);

                if (cmp == pressedCmp && cmp.isStickyDrag()) { //NOPMD CompareObjectsWithEquals
                    stickyDrag = cmp;
                }
            }
        }
    }

    @Override
    public void pointerDragged(int[] x, int[] y) {
        // disable the drag stop flag if we are dragging again
        boolean isScrollWheeling = Display.impl.isScrollWheeling();
        if (dragStopFlag) {
            // The press this gesture really was, dispatched now and at *this* position. What
            // the original press staged for the operating system goes first: it was staged
            // where the finger landed, on a payload the component may pick per position, and
            // the press about to run stages this gesture again from where it now is. Without
            // that, the staging guard -- which refuses one press the slot another press owns --
            // would keep the older one, and with it a drag origin two hundred pixels back that
            // makes this very packet look like a drag.
            NativeDragAndDrop.gestureCancelled();
            pointerPressed(x, y);
        }
        // The same hook the scalar overload runs, and the one that matters: an ordinary
        // one-finger drag reaches a Form through *this* method. CodenameOneImplementation wraps
        // its coordinates into one-element arrays and Display dispatches them here, and this
        // overload is a separate implementation rather than a call to the scalar one -- so with
        // the hook only there, a gesture never started a native drag on any port that begins
        // one itself, which is every port except the one whose operating system owns the
        // gesture. Placed after the dragStopFlag recovery for the reason the scalar overload
        // gives.
        //
        // One pointer only. A second finger makes this a pinch or a two-finger scroll, and
        // handing that to the operating system as a drag is not what the user is doing --
        // and the press that staged one is spent, because the gesture has become
        // something else. Merely skipping the hook left it staged, so lifting the second
        // finger and moving on could still start the drag the first finger had prepared.
        if (x.length > 1) {
            NativeDragAndDrop.gestureCancelled();
        } else if (NativeDragAndDrop.pointerDragged(x[0], y[0])) {
            return;
        }
        autoRelease(x[0], y[0]);
        boolean localPointerPressedAgainDuringDrag = pointerPressedAgainDuringDrag;
        if (pointerDraggedListeners != null && pointerDraggedListeners.hasListeners()) {
            ActionEvent av = new ActionEvent(this, ActionEvent.Type.PointerDrag, x[0], y[0]);
            av.setPointerPressedDuringDrag(localPointerPressedAgainDuringDrag);
            pointerDraggedListeners.fireActionEvent(av);
            if (av.isConsumed()) {
                return;
            }
        }

        setRippleMotion(null);

        if (dragged != null) {
            LeadUtil.pointerDragged(dragged, x, y);
            return;
        }
        if (pressedCmp != null && pressedCmp.isStickyDrag()) {
            stickyDrag = pressedCmp;
        }
        if (stickyDrag != null) {
            LeadUtil.pointerDragged(stickyDrag, x, y);
            repaint();
            return;
        }
        Container actual = getActualPane(formLayeredPane, x[0], y[0]);
        if (x[0] < actual.getX()) {
            // special case for sidemenu
            Component cmp = ((BorderLayout) super.getLayout()).getWest();
            if (cmp != null) {
                cmp = ((Container) cmp).getComponentAt(x[0], y[0]);
                while (cmp != null && cmp.isIgnorePointerEvents()) {
                    cmp = cmp.getParent();
                }
                if (cmp != null && cmp.isEnabled()) {
                    cmp.pointerDragged(x, y);
                    cmp.repaint();
                    if (cmp == pressedCmp && cmp.isStickyDrag()) { //NOPMD CompareObjectsWithEquals
                        stickyDrag = cmp;
                    }
                }
            }
            return;
        }
        Component cmp = actual.getComponentAt(x[0], y[0]);
        while (cmp != null && cmp.isIgnorePointerEvents()) {
            cmp = cmp.getParent();
        }
        if (cmp != null) {
            cmp = LeadUtil.leadParentImpl(cmp);


            if (!isScrollWheeling && cmp.isFocusable() && cmp.isEnabled()) {
                setFocused(cmp);
            }
            // Mirror the isEnabled() gate that pointerPressed and the
            // sidemenu-drag branch above already apply: a disabled component
            // must not receive drag events. See #1592.
            if (cmp.isEnabled()) {
                LeadUtil.pointerDragged(cmp, x, y);

                if (cmp == pressedCmp && cmp.isStickyDrag()) { //NOPMD CompareObjectsWithEquals
                    stickyDrag = cmp;
                }
            }
        }
    }


    /// {@inheritDoc}
    @Override
    public void pointerHoverReleased(int[] x, int[] y) {

        if (dragged != null) {
            LeadUtil.pointerHoverReleased(dragged, x, y);
            dragged = null;
            return;
        }

        Container actual = getActualPane(formLayeredPane, x[0], y[0]);
        Component cmp = actual.getComponentAt(x[0], y[0]);
        while (cmp != null && cmp.isIgnorePointerEvents()) {
            cmp = cmp.getParent();
        }
        if (cmp != null) {
            cmp = LeadUtil.leadParentImpl(cmp);
            LeadUtil.pointerHoverReleased(cmp, x, y);
        }
    }

    /// {@inheritDoc}
    @Override
    public void pointerHoverPressed(int[] x, int[] y) {
        boolean isScrollWheeling = Display.impl.isScrollWheeling();

        Container actual = getActualPane(formLayeredPane, x[0], y[0]);
        Component cmp = actual.getComponentAt(x[0], y[0]);
        while (cmp != null && cmp.isIgnorePointerEvents()) {
            cmp = cmp.getParent();
        }
        if (cmp != null) {
            cmp = LeadUtil.leadParentImpl(cmp);


            if (!isScrollWheeling && cmp.isFocusable() && cmp.isEnabled() && !Display.getInstance().isDesktop()) {
                setFocused(cmp);
            }
            LeadUtil.pointerHoverPressed(cmp, x, y);
        }
    }

    /// The component a hover at these coordinates resolves to: the deepest one that accepts
    /// pointer events, mapped to its lead parent. Resolution only -- nothing is dispatched --
    /// so a caller that just needs to know what is under the pointer does not also fire a
    /// component's hover callback or start a tooltip timer.
    Component hoverTargetAt(int x, int y) {
        Container actual = getActualPane(formLayeredPane, x, y);
        // getComponentAt returns the container itself for an outside point. A window
        // leave must resolve to nothing, even when the root pane has a hover style.
        if (actual == null || !actual.contains(x, y)) {
            return null;
        }
        Component cmp = actual.getComponentAt(x, y);
        while (cmp != null && cmp.isIgnorePointerEvents()) {
            cmp = cmp.getParent();
        }
        return cmp == null ? null : LeadUtil.leadParentImpl(cmp);
    }

    /// {@inheritDoc}
    @Override
    public void pointerHover(int[] x, int[] y) {
        boolean isScrollWheeling = Display.impl.isScrollWheeling();
        if (dragged != null) {
            LeadUtil.pointerHover(dragged, x, y);
            return;
        }

        Component cmp = hoverTargetAt(x[0], y[0]);
        // Callbacks must observe the entered/left states, and navigation inside a
        // callback must be able to clear them without a later update restoring them.
        // Null also clears the previous target when the pointer leaves the surface.
        hoverTracker.pointerOver(cmp, x[0], y[0]);
        try {
            if (cmp != null) {
                if (!isScrollWheeling && cmp.isFocusable() && cmp.isEnabled() && !Display.getInstance().isDesktop()) {
                    setFocused(cmp);
                }
                LeadUtil.pointerHover(cmp, x, y);
            }
        } finally {
            hoverTracker.clearDetached(this);
        }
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


    /// Returns true if there is only one focusable member in this form. This is useful
    /// so setHandlesInput would always be true for this case.
    ///
    /// #### Returns
    ///
    /// true if there is one focusable component in this form, false for 0 or more
    @Override
    public boolean isSingleFocusMode() {
        if (formLayeredPane != null) {
            return countFocusables(formLayeredPane) + countFocusables(getActualPane()) < 2;
        }
        return isSingleFocusMode(0, getActualPane()) == 1;
    }

    private int countFocusables(Container c) {
        int count = 0;
        int t = c.getComponentCount();
        for (int iter = 0; iter < t; iter++) {
            Component cmp = c.getComponentAt(iter);
            if (cmp.isFocusable()) {
                count++;
            }
            if (cmp instanceof Container) {
                count += countFocusables((Container) cmp);
            }
        }
        return count;
    }

    private int isSingleFocusMode(int b, Container c) {
        int t = c.getComponentCount();
        for (int iter = 0; iter < t; iter++) {
            Component cmp = c.getComponentAt(iter);
            if (cmp.isFocusable()) {
                if (b > 0) {
                    return 2;
                }
                b = 1;
            }
            if (cmp instanceof Container) {
                b = isSingleFocusMode(b, (Container) cmp);
                if (b > 1) {
                    return b;
                }
            }
        }
        return b;
    }


    private boolean fireReleaseListeners(int x, int y) {
        if (pointerReleasedListeners != null && pointerReleasedListeners.hasListeners()) {
            ActionEvent ev = new ActionEvent(this, ActionEvent.Type.PointerReleased, x, y);
            pointerReleasedListeners.fireActionEvent(ev);
            if (ev.isConsumed()) {
                if (dragged != null) {
                    if (dragged.isDragAndDropInitialized()) {
                        LeadUtil.dragFinished(dragged, x, y);

                    }
                    dragged = null;
                }
                return true;
            }
        }
        return false;
    }

    /// Ends a gesture the platform abandoned, without the release it never sent: see
    /// `Display#pointerCancelled(int, int)`. What the press left waiting for a release is
    /// un-pressed without firing -- `setReleased()`, the same path a drag out of a button
    /// takes -- and the component the gesture was dragging is ended through
    /// `Component#pointerCancelledImpl(int, int)`: a scroll settles and a lightweight drag is
    /// abandoned, with none of a release's callbacks.
    void pointerCancelled(int x, int y) {
        if (componentsAwaitingRelease != null) {
            for (Component c : componentsAwaitingRelease) {
                Component lead = LeadUtil.leadComponentImpl(c);
                if (lead instanceof ReleasableComponent) {
                    ((ReleasableComponent) lead).setReleased();
                }
            }
            componentsAwaitingRelease = null;
        }
        Component scrolling = dragged;
        dragged = null;
        stickyDrag = null;
        // Through the setters, as the release does: the press started a ripple animation, and
        // leaving it set kept the form animating for good.
        setRippleMotion(null);
        setPressedCmp(null);
        currentPointerPress = null;
        if (scrolling != null) {
            scrolling.pointerCancelledImpl(x, y);
        }
        // A material pull-to-refresh pulled far enough armed a release listener here and put its
        // indicator in a layered pane. The cancel withdraws both: the refresh does not run, and
        // the listener does not wait for the next release to run it -- and swallow that release.
        Object pullRelease = getClientProperty(Component.PULL_TO_REFRESH_RELEASE);
        if (pullRelease instanceof ActionListener) {
            putClientProperty(Component.PULL_TO_REFRESH_RELEASE, null);
            removePointerReleasedListener((ActionListener) pullRelease);
            Container indicator = getLayeredPane(InfiniteProgress.class, true);
            if (indicator.getComponentCount() > 0
                    && !(indicator.getComponentAt(0) instanceof InfiniteProgress)) {
                indicator.removeAll();
                indicator.revalidate();
            }
        }
        if (pointerCancelledListener != null && pointerCancelledListener.hasListeners()) {
            pointerCancelledListener.fireActionEvent(new ActionEvent(this, ActionEvent.Type.Other, x, y));
        }
        repaint();
    }

    /// {@inheritDoc}
    @Override
    public void pointerReleased(int x, int y) {
        final boolean hoverOnRelease = HoverTracker.canHoverOnRelease();
        // A press that never became a drag releases the operation the press staged, so a
        // later gesture somewhere else cannot start the drag this one declined to.
        //
        // Before the stylus callback, not after. That callback is application code and may
        // open a nested event loop -- a dialog -- inside which a whole new press is
        // dispatched and stages an operation of its own. Clearing afterwards then threw the
        // *new* gesture's staging away, and the drag it was about to become never started.
        NativeDragAndDrop.pointerReleased(getCurrentPointerPress(), x, y);
        if (Display.getInstance().isStylusPointer()) {
            Component stylusCmp = resolveInputComponent(x, y);
            if (stylusCmp != null) {
                stylusCmp.fireStylusEvent(ActionEvent.Type.PointerReleased, x, y);
            }
        }
        try {
            Component origPressedCmp = pressedCmp;
            setRippleMotion(null);
            setPressedCmp(null);
            boolean isScrollWheeling = Display.impl.isScrollWheeling();
            Container actual = getActualPane(formLayeredPane, x, y);
            if (componentsAwaitingRelease != null && componentsAwaitingRelease.size() == 1) {
                // special case allowing drag within a button
                Component atXY = actual.getComponentAt(x, y);
                if (atXY != null) {
                    atXY = LeadUtil.leadParentImpl(atXY);
                }

                Component pendingC = componentsAwaitingRelease.get(0);
                if (pendingC != null) {
                    pendingC = LeadUtil.leadParentImpl(pendingC);
                }
                if (atXY == pendingC) { //NOPMD CompareObjectsWithEquals
                    componentsAwaitingRelease = null;
                    if (dragged == pendingC) { //NOPMD CompareObjectsWithEquals
                        if (pendingC.isDragAndDropInitialized()) {
                            LeadUtil.dragFinished(pendingC, x, y);
                        } else {
                            LeadUtil.pointerReleased(pendingC, x, y);
                        }
                        dragged = null;
                    } else {
                        LeadUtil.pointerReleased(pendingC, x, y);
                        if (dragged != null) {
                            if (dragged.isDragAndDropInitialized()) {
                                LeadUtil.dragFinished(dragged, x, y);
                                dragged = null;
                            } else {
                                LeadUtil.pointerReleased(dragged, x, y);
                                dragged = null;
                            }
                        }
                    }
                    fireReleaseListeners(x, y);
                    return;
                }

                if (LeadUtil.leadComponentImpl(pendingC) instanceof ReleasableComponent) {
                    ReleasableComponent rc = (ReleasableComponent) LeadUtil.leadComponentImpl(pendingC);
                    int relRadius = rc.getReleaseRadius();
                    if (relRadius > 0 || pendingC.contains(x, y)) {
                        Rectangle r = new Rectangle(pendingC.getAbsoluteX() - relRadius, pendingC.getAbsoluteY() - relRadius, pendingC.getWidth() + relRadius * 2, pendingC.getHeight() + relRadius * 2);
                        if (r.contains(x, y)) {
                            componentsAwaitingRelease = null;
                            if (!pendingC.contains(x, y)) {
                                pointerReleased(pendingC.getAbsoluteX() + 1, pendingC.getAbsoluteY() + 1);
                                return;
                            }
                        }
                    }
                }
            }
            if (fireReleaseListeners(x, y)) {
                return;
            }
            if (dragStopFlag) {
                if (dragged != null) {
                    if (dragged.isDragAndDropInitialized()) {
                        LeadUtil.dragFinished(dragged, x, y);

                    }
                    dragged = null;
                }
                dragStopFlag = false;

                return;
            }

            if (dragged == null) {
                //if the pointer was released on the menu invoke the appropriate
                //soft button.
                if (origPressedCmp != null) {
                    // The original pressed component should receive a pointer released event even if it falls
                    // outside of the bounds because it may need to know that a drag is complete.
                    if (origPressedCmp.isEnabled()) {
                        LeadUtil.pointerReleased(origPressedCmp, x, y);
                    }
                    return;
                }
                if (menuBar.contains(x, y)) {
                    Component cmp = menuBar.getComponentAt(x, y);
                    while (cmp != null && cmp.isIgnorePointerEvents()) {
                        cmp = cmp.getParent();
                    }
                    cmp = LeadUtil.leadParentImpl(cmp);
                    if (cmp.isEnabled()) {
                        if (!isScrollWheeling && cmp.isFocusable()) {
                            setFocused(cmp);
                        }
                        LeadUtil.pointerReleased(cmp, x, y);
                    }
                    return;
                }

                if (stickyDrag != null) {
                    if (stickyDrag.isDragAndDropInitialized()) {
                        LeadUtil.dragFinished(stickyDrag, x, y);
                    } else {
                        LeadUtil.pointerReleased(stickyDrag, x, y);
                    }
                    repaint();
                } else {
                    //Container actual = getActualPane();
                    if (y >= actual.getY() && x >= actual.getX()) {
                        Component cmp = actual.getComponentAt(x, y);
                        while (cmp != null && cmp.isIgnorePointerEvents()) {
                            cmp = cmp.getParent();
                        }
                        if (cmp != null && cmp.isEnabled()) {
                            cmp = LeadUtil.leadParentImpl(cmp);

                            if (cmp.isEnabled()) {
                                if (!isScrollWheeling && cmp.isFocusable()) {
                                    setFocused(cmp);
                                }
                                LeadUtil.pointerReleased(cmp, x, y);
                            }
                        }
                    } else {
                        if (y < actual.getY()) {
                            Component cmp = getTitleArea().getComponentAt(x, y);
                            while (cmp != null && cmp.isIgnorePointerEvents()) {
                                cmp = cmp.getParent();
                            }

                            if (cmp != null) {
                                cmp = LeadUtil.leadParentImpl(cmp);

                                if (cmp.isEnabled() && !isScrollWheeling && cmp.isFocusable()) {
                                    setFocused(cmp);
                                }
                                LeadUtil.pointerReleased(cmp, x, y);
                            }
                        } else {
                            Component cmp = ((BorderLayout) super.getLayout()).getWest();
                            if (cmp != null) {
                                cmp = ((Container) cmp).getComponentAt(x, y);
                                while (cmp != null && cmp.isIgnorePointerEvents()) {
                                    cmp = cmp.getParent();
                                }
                                if (cmp != null) {

                                    cmp = LeadUtil.leadParentImpl(cmp);

                                    if (!isScrollWheeling && cmp.isEnabled() && cmp.isFocusable()) {
                                        setFocused(cmp);
                                    }
                                    LeadUtil.pointerReleased(cmp, x, y);

                                }
                            }
                        }
                    }
                }
            } else {
                if (dragged.isDragAndDropInitialized()) {
                    LeadUtil.dragFinished(dragged, x, y);
                    dragged = null;
                } else {
                    LeadUtil.pointerReleased(dragged, x, y);
                    dragged = null;
                }
            }
            stickyDrag = null;
            if (componentsAwaitingRelease != null && !Display.getInstance().isRecursivePointerRelease()) {
                for (Component c : componentsAwaitingRelease) {
                    if (LeadUtil.leadComponentImpl(c) instanceof ReleasableComponent) {
                        ReleasableComponent rc = (ReleasableComponent) LeadUtil.leadComponentImpl(c);
                        rc.setReleased();
                    }
                }
                componentsAwaitingRelease = null;
            }
        } finally {
            currentPointerPress = null;
            // Hover is deliberately NOT tracked during a drag -- pointerHover returns early
            // while dragged is set -- so the release is where it has to be caught up. If the
            // pointer then stays put no further motion event arrives (Windows sends none for
            // a stationary cursor), which left whatever was hovered when the drag began still
            // lit and whatever is under the pointer now never lit. Resolved rather than
            // dispatched, so the release does not also fire a hover callback or a tooltip.
            //
            // In the finally, beside the other piece of end-of-gesture bookkeeping, because
            // this method returns from six places inside the try above and a catch-up after
            // the block is reached by none of them.
            // A release callback may navigate and deinitialize this form. Do not
            // restore the hover that deinitialization just cleared on a hidden form.
            // During a transition, getCurrent() can still name that deinitialized source.
            if (hoverOnRelease && isInitialized() && isTopLevelShowing()) {
                hoverTracker.pointerOver(hoverTargetAt(x, y), x, y);
            }
        }
    }

    /// {@inheritDoc}
    @Override
    public boolean isScrollVisible() {
        return getContentPane().isScrollVisible();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollVisible(boolean isScrollVisible) {
        getContentPane().setScrollVisible(isScrollVisible);
    }

    /// {@inheritDoc}
    @Override
    public int getComponentIndex(Component cmp) {
        return getContentPane().getComponentIndex(cmp);
    }

    /// Adds a command to the menu bar softkeys or into the menu dialog,
    /// this version of add allows us to place a command in an arbitrary location.
    /// This allows us to force a command into the softkeys when order of command
    /// addition can't be changed.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the Form command to be added
    ///
    /// - `offset`: position in which the command is added
    ///
    /// #### Deprecated
    ///
    /// Please use `Toolbar#addCommandToLeftBar(com.codename1.ui.Command)` or similar methods
    public void addCommand(Command cmd, int offset) {
        menuBar.addCommand(cmd, offset);
    }

    /// A helper method to check the amount of commands within the form menu
    ///
    /// #### Returns
    ///
    /// the number of commands
    ///
    /// #### Deprecated
    ///
    /// Please use `Toolbar#getComponentCount()` or similar methods
    @Override
    public int getCommandCount() {
        return menuBar.getCommandCount();
    }

    /// Returns the command occupying the given index
    ///
    /// #### Parameters
    ///
    /// - `index`: offset of the command
    ///
    /// #### Returns
    ///
    /// the command at the given index
    @Override
    public Command getCommand(int index) {
        return menuBar.getCommand(index);
    }

    /// Adds a command to the menu bar softkeys.
    /// The Commands are placed in the order they are added.
    /// If the Form has 1 Command it will be placed on the right.
    /// If the Form has 2 Commands the first one that was added will be placed on
    /// the right and the second one will be placed on the left.
    /// If the Form has more then 2 Commands the first one will stay on the left
    /// and a Menu will be added with all the remain Commands.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the Form command to be added
    ///
    /// #### Deprecated
    ///
    /// Please use `Toolbar#addCommandToLeftBar(com.codename1.ui.Command)` or similar methods
    @Override
    public final void addCommand(Command cmd) {
        //menuBar.addCommand(cmd);
        addCommand(cmd, 0);
    }

    /// Removes the command from the menu bar softkeys
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the Form command to be removed
    @Override
    public void removeCommand(Command cmd) {
        menuBar.removeCommand(cmd);
    }



    /// This method returns the next focusable Component vertically
    ///
    /// NOTE:  This method does NOT make use of `Component#getNextFocusDown()` or `Component#getNextFocusUp()`.
    /// It simply finds the next focusable component on the form based solely on absolute Y coordinate.
    ///
    /// #### Parameters
    ///
    /// - `down`: @param down if true will the return the next focusable on the bottom else
    /// on the top
    ///
    /// #### Returns
    ///
    /// a focusable Component or null if not found
    public Component findNextFocusVertical(boolean down) {
        Component c = null;
        if (formLayeredPane != null) {
            c = TopLevelSupport.findNextFocusVertical(focused, null, formLayeredPane, down);
            if (c != null) {
                return c;
            }
        }
        Container actual = getActualPane();
        c = TopLevelSupport.findNextFocusVertical(focused, null, actual, down);
        if (c != null) {
            return c;
        }
        if (cyclicFocus) {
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

    /// This method returns the next focusable Component horizontally
    ///
    /// NOTE:  This method does NOT make use of `Component#getNextFocusLeft()` or `Component#getNextFocusRight()`.
    /// It simply finds the next focusable component on the form based solely on absolute X coordinate.
    ///
    /// #### Parameters
    ///
    /// - `right`: @param right if true will the return the next focusable on the right else
    /// on the left
    ///
    /// #### Returns
    ///
    /// a focusable Component or null if not found
    public Component findNextFocusHorizontal(boolean right) {
        Component c = null;
        if (formLayeredPane != null) {
            c = TopLevelSupport.findNextFocusHorizontal(focused, null, formLayeredPane, right);
            if (c != null) {
                return c;
            }
        }
        Container actual = getActualPane();
        c = TopLevelSupport.findNextFocusHorizontal(focused, null, actual, right);
        if (c != null) {
            return c;
        }
        if (cyclicFocus) {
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

    /// Finds next focusable component.  This will first check `Component#getNextFocusDown()`
    /// on the currently focused component.  Failing that it will scan the form based on Y-coord.
    @Override
    Component findNextFocusDown() {
        if (focused != null) {
            if (focused.getNextFocusDown() != null) {
                return focused.getNextFocusDown();
            }
            return findNextFocusVertical(true);
        }
        return null;
    }

    /// Finds next focusable component in upward direction.  This will first check `Component#getNextFocusUp()`
    /// on the currently focused component.  Failing that it will scan the form based on Y-coord.
    @Override
    Component findNextFocusUp() {
        if (focused != null) {
            if (focused.getNextFocusUp() != null) {
                return focused.getNextFocusUp();
            }
            return findNextFocusVertical(false);
        }
        return null;
    }

    /// Finds next focusable component in rightward direction.  This will first check `Component#getNextFocusRight()`
    /// on the currently focused component.  Failing that it will scan the form based on X-coord.
    @Override
    Component findNextFocusRight() {
        if (focused != null) {
            if (focused.getNextFocusRight() != null) {
                return focused.getNextFocusRight();
            }
            return findNextFocusHorizontal(true);
        }
        return null;
    }

    /// Finds next focusable component in leftward direction.  This will first check `Component#getNextFocusLeft()`
    /// on the currently focused component.  Failing that it will scan the form based on X-coord.
    @Override
    Component findNextFocusLeft() {
        if (focused != null) {
            if (focused.getNextFocusLeft() != null) {
                return focused.getNextFocusLeft();
            }
            return findNextFocusHorizontal(false);
        }
        return null;
    }

    /// Indicates whether focus should cycle within the form
    ///
    /// #### Returns
    ///
    /// true if focus should cycle
    @Override
    public boolean isCyclicFocus() {
        return cyclicFocus;
    }

    /// Indicates whether focus should cycle within the form
    ///
    /// #### Parameters
    ///
    /// - `cyclicFocus`: marks whether focus should cycle
    @Override
    public void setCyclicFocus(boolean cyclicFocus) {
        this.cyclicFocus = cyclicFocus;
    }

    private void updateFocus(int gameAction) {
        Component focused = getFocused();
        switch (gameAction) {
            case Display.GAME_DOWN: {
                Component down = findNextFocusDown();
                if (down != null) {
                    focused = down;
                }
                break;
            }
            case Display.GAME_UP: {
                Component up = findNextFocusUp();
                if (up != null) {
                    focused = up;
                }
                break;
            }
            case Display.GAME_RIGHT: {
                Component right = findNextFocusRight();
                if (right != null) {
                    focused = right;
                }
                break;
            }
            case Display.GAME_LEFT: {
                Component left = findNextFocusLeft();
                if (left != null) {
                    focused = left;
                }
                break;
            }
            default:
                return;
        }

        //if focused is now visible we need to give it the focus.
        if (isFocusScrolling()) {
            setFocused(focused);
            if (focused != null) {
                scrollComponentToVisible(focused);
            }
        } else {
            if (moveScrollTowards(gameAction, focused)) {
                setFocused(focused);
                scrollComponentToVisible(focused);
            }
        }

    }

    /// {@inheritDoc}
    @Override
    boolean moveScrollTowards(int direction, Component c) {
        //if the current focus item is in a scrollable Container
        //try and move it first
        Component current = getFocused();
        if (current != null) {
            Container parent;
            if (current instanceof Container) {
                parent = (Container) current;
            } else {
                parent = current.getParent();
            }
            while (parent != null) {
                if (parent == this) { //NOPMD CompareObjectsWithEquals
                    if (getContentPane().isScrollable()) {
                        getContentPane().moveScrollTowards(direction, c);
                    }

                } else {
                    if (parent.isScrollable()) {
                        return parent.moveScrollTowards(direction, c);
                    }
                }
                parent = parent.getParent();
            }
        }

        return true;
    }

    /// Initiates a quick drag event on all containers of this form that have a negative scroll position.
    /// Sometimes, after editing, or on a screen-size change, scroll positions can get caught in a
    /// negative position, and need to be reset.  This is primarily to solve https://github.com/codenameone/CodenameOne/issues/2476
    void fixNegativeScrolls() {
        Set<Component> negativeScrolls = getContentPane().findNegativeScrolls(new HashSet<Component>());
        for (Component cmp : negativeScrolls) {
            int x = cmp.getAbsoluteX() + cmp.getWidth() / 2;
            int y = cmp.getAbsoluteY() + cmp.getHeight() / 2;
            cmp.pointerPressed(x, y);
            cmp.pointerDragged(x, y);
            cmp.pointerReleased(x, y);
        }
    }

    /// Makes sure the component is visible in the scroll if this container
    /// is scrollable
    ///
    /// #### Parameters
    ///
    /// - `c`: the componant to be visible
    @Override
    public void scrollComponentToVisible(Component c) {
        initFocused();
        Container parent = c.getParent();
        while (parent != null) {
            if (parent.isScrollable()) {
                if (parent == this) { //NOPMD CompareObjectsWithEquals
                    // special case for Form
                    if (getContentPane().isScrollable()) {
                        getContentPane().scrollComponentToVisible(c);
                    }
                } else {
                    parent.scrollComponentToVisible(c);
                }
                return;
            }
            parent = parent.getParent();
        }
    }

    /// Determine the cell renderer used to render menu elements for themeing the
    /// look of the menu options
    ///
    /// #### Parameters
    ///
    /// - `menuCellRenderer`: the menu cell renderer
    public void setMenuCellRenderer(ListCellRenderer menuCellRenderer) {
        menuBar.setMenuCellRenderer(menuCellRenderer);
    }

    /// Clear menu commands from the menu bar
    @Override
    public void removeAllCommands() {
        menuBar.removeAllCommands();
    }

    /// Request focus for a form child component
    ///
    /// #### Parameters
    ///
    /// - `cmp`: the form child component
    @Override
    void requestFocus(Component cmp) {
        if (cmp.isFocusable() && contains(cmp)) {
            scrollComponentToVisible(cmp);
            setFocused(cmp);
        }
    }

    /// {@inheritDoc}
    @Override
    public void setRTL(boolean r) {
        super.setRTL(r);
        contentPane.setRTL(r);
    }

    private void paintGlassPaneOnly(Graphics g) {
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
    public void paint(Graphics g) {
        if (!inInternalPaint) {
            paintComponentBackground(g);
        }
        super.paint(g);
        if (tint) {
            // A tinted form is the one under a dialog, painted as that dialog's background
            // through this method rather than paintComponent, so its glass pane was never
            // painted while the dialog was up: whatever the pane draws over the content (an
            // editor's recolouring, a caret overlay) vanished and came back when the dialog
            // closed. It is painted here, before the tint, so the dialog dims what the form
            // really looks like; paintGlassImpl skips it while tinted so it is not drawn twice.
            paintGlassPaneOnly(g);
            g.setColor(tintColor);
            g.fillRect(0, 0, getWidth(), getHeight(), (byte) ((tintColor >> 24) & 0xff));
        }
    }

    @Override
    void internalPaintImpl(Graphics g, boolean paintIntersects) {
        // workaround for form drawing its background twice on standard paint
        inInternalPaint = true;
        super.internalPaintImpl(g, paintIntersects);
        inInternalPaint = false;
    }

    /// {@inheritDoc}
    @Override
    public boolean isScrollable() {
        return getContentPane().isScrollable();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollable(boolean scrollable) {
        getContentPane().setScrollable(scrollable);
    }

    /// {@inheritDoc}
    @Override
    public boolean isScrollableX() {
        return getContentPane().isScrollableX();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollableX(boolean scrollableX) {
        getContentPane().setScrollableX(scrollableX);
    }

    /// {@inheritDoc}
    @Override
    public boolean isScrollableY() {
        return getContentPane().isScrollableY();
    }

    /// {@inheritDoc}
    @Override
    public void setScrollableY(boolean scrollableY) {
        getContentPane().setScrollableY(scrollableY);
    }

    /// {@inheritDoc}
    @Override
    public void setVisible(boolean visible) {
        super.setVisible(visible);
        if (mediaComponents != null) {
            int size = mediaComponents.size();
            for (int i = 0; i < size; i++) {
                Component mediaCmp = mediaComponents.get(i);
                mediaCmp.setVisible(visible);
            }
        }
    }

    /// Default color for the screen tint when a dialog or a menu is shown
    ///
    /// #### Returns
    ///
    /// the tint color when a dialog or a menu is shown
    @Override
    public int getTintColor() {
        return tintColor;
    }

    /// Default color for the screen tint when a dialog or a menu is shown
    ///
    /// #### Parameters
    ///
    /// - `tintColor`: the tint color when a dialog or a menu is shown
    @Override
    public void setTintColor(int tintColor) {
        this.tintColor = tintColor;
    }

    /// Sets the menu transitions for showing/hiding the menu, can be null...
    ///
    /// #### Parameters
    ///
    /// - `transitionIn`: the transition that will play when the menu appears
    ///
    /// - `transitionOut`: the transition that will play when the menu is folded
    public void setMenuTransitions(Transition transitionIn, Transition transitionOut) {
        menuBar.setTransitions(transitionIn, transitionOut);
    }

    /// {@inheritDoc}
    @Override
    protected String paramString() {
        return super.paramString() + ", title = " + title
                + ", visible = " + isVisible();
    }

    /// Returns the associated Menu Bar object
    ///
    /// #### Returns
    ///
    /// the associated Menu Bar object
    public MenuBar getMenuBar() {
        return menuBar;
    }

    /// Sets the associated MenuBar Object.
    ///
    /// #### Parameters
    ///
    /// - `menuBar`
    public void setMenuBar(MenuBar menuBar) {
        this.menuBar = menuBar;
        menuBar.initMenuBar(this);
    }

    /// Sets the Form Toolbar
    ///
    /// #### Parameters
    ///
    /// - `toolbar`
    ///
    /// #### Deprecated
    ///
    /// use setToolbar instead (lower case b)
    public void setToolBar(Toolbar toolbar) {
        this.toolbar = toolbar;
        setMenuBar(toolbar.getMenuBar());
    }

    /// Gets the Form Toolbar if exists or null
    ///
    /// #### Returns
    ///
    /// the Toolbar instance or null if does not exists.
    public Toolbar getToolbar() {
        return toolbar;
    }

    /// Sets the Form Toolbar
    ///
    /// #### Parameters
    ///
    /// - `toolbar`
    public void setToolbar(Toolbar toolbar) {
        this.toolbar = toolbar;
        setMenuBar(toolbar.getMenuBar());
    }

    /// Indicates whether lists and containers should scroll only via focus and thus "jump" when
    /// moving to a larger component as was the case in older versions of Codename One.
    ///
    /// #### Returns
    ///
    /// the value of focusScrolling
    public boolean isFocusScrolling() {
        return focusScrolling;
    }

    /// Indicates whether lists and containers should scroll only via focus and thus "jump" when
    /// moving to a larger component as was the case in older versions of Codename One.
    ///
    /// #### Parameters
    ///
    /// - `focusScrolling`: the new value for focus scrolling
    public void setFocusScrolling(boolean focusScrolling) {
        this.focusScrolling = focusScrolling;
    }

    /// {@inheritDoc}
    @Override
    public String[] getPropertyNames() {
        return new String[]{"titleUIID", "titleAreaUIID"};
    }

    /// {@inheritDoc}
    @Override
    public Class[] getPropertyTypes() {
        return new Class[]{
                String.class,
                String.class
        };
    }

    /// {@inheritDoc}
    @Override
    public String[] getPropertyTypeNames() {
        return new String[]{"String", "String"};
    }

    /// {@inheritDoc}
    @Override
    public Object getPropertyValue(String name) {
        if ("titleUIID".equals(name)) {
            if (getTitleComponent() != null) {
                return getTitleComponent().getUIID();
            }
        }
        if ("titleAreaUIID".equals(name)) {
            if (getTitleArea() != null) {
                return getTitleArea().getUIID();
            }
        }
        return null;
    }

    /// {@inheritDoc}
    @Override
    public String setPropertyValue(String name, Object value) {
        if ("titleUIID".equals(name)) {
            if (getTitleComponent() != null) {
                getTitleComponent().setUIID((String) value);
            }
            return null;
        }
        if ("titleAreaUIID".equals(name)) {
            if (getTitleArea() != null) {
                getTitleArea().setUIID((String) value);
            }
            return null;
        }
        return super.setPropertyValue(name, value);
    }

    /// A text component that will receive focus and start editing immediately as the form is shown
    ///
    /// #### Returns
    ///
    /// the component instance
    public TextArea getEditOnShow() {
        return editOnShow;
    }

    /// A text component that will receive focus and start editing immediately as the form is shown
    ///
    /// #### Parameters
    ///
    /// - `editOnShow`: text component to edit when the form is shown
    public void setEditOnShow(TextArea editOnShow) {
        this.editOnShow = editOnShow;
    }

    /// Iterates through the components on this form in traversal order.
    ///
    /// #### See also
    ///
    /// - #getTabIterator(com.codename1.ui.Component)
    public static class TabIterator implements ListIterator<Component> {
        private final java.util.List<Component> components;
        private int currPos;
        private Component current;

        private TabIterator(java.util.List<Component> components, Component current) {
            this.components = components;
            setCurrent(current);
        }

        /// Gets the current component in this iterator.
        public Component getCurrent() {
            return current;
        }

        /// The components in traversal order, unmodifiable.
        ///
        /// Exposed so a caller that ran off either end can wrap round to the other one without
        /// rebuilding the order it just walked.
        ///
        /// #### Returns
        ///
        /// the traversal order
        public java.util.List<Component> getComponents() {
            return Collections.unmodifiableList(components);
        }

        /// Sets the current component in the iterator.  This reposition the iterator
        /// to the given component.
        ///
        /// #### Parameters
        ///
        /// - `cmp`: The component to set as the current component.
        public void setCurrent(Component cmp) {
            current = cmp;

            currPos = cmp != null ? components.indexOf(cmp) : -1;
        }

        /// Gets the next component in this iterator.  If the current component explicitly specifies
        /// a nextFocusRight or nextFocusDown component, then that component will be returned.
        /// Otherwise it will follow the tab index order.
        ///
        /// #### Returns
        ///
        /// The next component to be traversed after `#getCurrent()`
        public Component getNext() {
            Component current = getCurrent();
            if (current == null && components.isEmpty()) {
                return null;
            }

            Component next = current != null ? current.getNextFocusRight() : null;
            if (next != null && next.isFocusable() && next.isVisible() && next.isEnabled()) {
                return next;
            }
            next = current != null ? current.getNextFocusDown() : null;
            if (next != null && next.isFocusable() && next.isVisible() && next.isEnabled()) {
                return next;
            }
            if (currPos < 0 && !components.isEmpty()) {
                return components.get(0);
            }
            if (currPos < components.size() - 1) {
                return components.get(currPos + 1);
            }
            return null;
        }

        /// Gets the previous component that should be traversed when going "back" in through the
        /// form components.  If the current component has a nextFocusLeft or nextFocusUp field
        /// explicitly specified, then it will return that.  Otherwise it just follows the traversal
        /// order using the tab index.
        ///
        /// #### Returns
        ///
        /// The previous component according to traversal order.
        public Component getPrevious() {
            Component current = getCurrent();
            if (current == null && components.isEmpty()) {
                return null;
            }
            Component prev = current != null ? current.getNextFocusLeft() : null;
            if (prev != null && prev.isFocusable() && prev.isVisible() && prev.isEnabled()) {
                return prev;
            }
            prev = current != null ? current.getNextFocusUp() : null;
            if (prev != null && prev.isFocusable() && prev.isVisible() && prev.isEnabled()) {
                return prev;
            }
            if (currPos < 0 && !components.isEmpty()) {
                // Negative current position means that we pick the last
                // component on the form.
                return components.get(components.size() - 1);
            }
            if (currPos > 0 && currPos <= components.size()) {
                return components.get(currPos - 1);
            }
            return null;
        }

        /// Checks to see if there is a "next" component to traverse focus to in this iterator.
        ///
        /// #### Returns
        ///
        /// True if there is a "next" component in this iterator.
        @Override
        public boolean hasNext() {
            return getNext() != null;
        }

        /// Returns the next component in this iterator, and repositions the iterator at this component.
        ///
        /// #### Returns
        ///
        /// The "next" component in the iterator.

        @Override
        public Component next() {
            Component next = getNext();
            setCurrent(next);
            return next;
        }

        /// Checks if this iterator has a "previous" component.

        @Override
        public boolean hasPrevious() {
            return getPrevious() != null;
        }

        /// Returns the previous component in this iterator, and repositions the iterator at this component.

        @Override
        public Component previous() {
            Component prev = getPrevious();
            setCurrent(prev);
            return prev;
        }

        /// Gets the index within the iterator of the next component.

        @Override
        public int nextIndex() {
            Component next = getNext();
            if (next == null) {
                return -1;
            }
            return components.indexOf(next);
        }

        /// Gets the index within the iterator of the previous component.

        @Override
        public int previousIndex() {
            Component prev = getPrevious();
            if (prev == null) {
                return -1;
            }
            return components.indexOf(prev);
        }

        /// Removes the current component from the iterator, and repositions the iterator to the previous
        /// component, or the next component (if previous doesn't exist).

        @Override
        public void remove() {
            Component newCurr = getPrevious();
            if (newCurr == null) {
                newCurr = getNext();
            }
            if (current != null) {
                components.remove(current);
                setCurrent(newCurr);
            }

        }

        /// Replaces the current component, in the iterator, with the provided component.
        /// This will not actually replace the component in the form's hierarchy.  Just within
        /// the iterator.
        ///
        /// #### Parameters
        ///
        /// - `e`: The component to set as the current component.

        @Override
        public void set(Component e) {
            if (currPos >= 0 && currPos < components.size() - 1) {
                components.set(currPos, e);
                setCurrent(e);
            }
        }

        /// Adds a component to the end of the iterator.
        ///
        /// #### Parameters
        ///
        /// - `e`: The component to add to the iterator.

        @Override
        public void add(Component e) {
            components.add(e);
        }

    }


    private static class CurrentlyEditingFilter implements Filter {
        @Override
        public boolean filter(Component c) {
            return c.isEditing();
        }
    }

    private static class TabIteratorComparator implements Comparator<Component> {
        @Override
        public int compare(Component o1, Component o2) {
            return o1.getTabIndex() < o2.getTabIndex() ? -1 :
                    o2.getTabIndex() < o1.getTabIndex() ? 1 :
                            0;
        }
    }

    private static class TabIteratorFilter implements Filter {
        @Override
        public boolean filter(Component c) {
            return c.getTabIndex() >= 0 && c.isVisible() && c.isFocusable() && c.isEnabled() && !c.isHidden(true);
        }
    }

    /// Everything a pointer could reach, which is what a desktop keyboard must reach too.
    /// Note the absence of the `getTabIndex() >= 0` test the mobile filter opens with: that test
    /// is what makes the ordinary iterator opt-in, and opting in is exactly what nothing except
    /// `TextArea` does.
    private static class DesktopTabIteratorFilter implements Filter {
        @Override
        public boolean filter(Component c) {
            return c.isVisible() && c.isFocusable() && c.isEnabled() && !c.isHidden(true)
                    && isReachableForTraversal(c);
        }
    }

    /// True when the user could actually get to this component by tabbing to it.
    ///
    /// The flags on the component itself are not enough. `Tabs` keeps every page in the
    /// hierarchy and its TabsLayout positions the inactive ones beside the visible one, by an
    /// x or y offset, without marking anything invisible -- so every control on every hidden
    /// tab passed a check that only asked the component about itself, and Tab walked focus
    /// into a page nobody can see.
    ///
    /// The test is deliberately not "is it inside the visible viewport". An item scrolled
    /// below the fold is off screen too, and it MUST stay in the order: tabbing to it is how a
    /// desktop scrolls it into view. What separates the two is whether an ancestor can ever
    /// bring the component into view. A scrollable ancestor can; a fixed one cannot, and a
    /// component lying outside a fixed ancestor's box is clipped away for good. Tabs' page
    /// host is a plain Container, which is what makes the hidden pages unreachable and the
    /// scrolled list item reachable.
    ///
    /// #### Parameters
    ///
    /// - `c`: the candidate
    ///
    /// #### Returns
    ///
    /// true when it can be reached
    private static boolean isReachableForTraversal(Component c) {
        Component child = c;
        Container parent = c.getParent();
        while (parent != null) {
            if (!parent.isVisible()) {
                return false;
            }
            if (!parent.isScrollableX() && !parent.isScrollableY()
                    && (child.getX() + child.getWidth() <= 0
                        || child.getY() + child.getHeight() <= 0
                        || child.getX() >= parent.getWidth()
                        || child.getY() >= parent.getHeight())) {
                return false;
            }
            child = parent;
            parent = parent.getParent();
        }
        return true;
    }

    /// Orders the desktop traversal: an explicitly numbered component first, in its number's
    /// order, and everything else in document order behind it.
    ///
    /// Zero counts as unnumbered, not as first. `setPreferredTabIndex(0)` is how
    /// `Component#setTraversable(boolean)` says "join the order", never "be the first" --
    /// reading it as a position would put every `TextArea` ahead of the label above it.
    private static class DesktopTabIteratorComparator implements Comparator<Component> {
        @Override
        public int compare(Component o1, Component o2) {
            int i1 = positionOf(o1);
            int i2 = positionOf(o2);
            return i1 < i2 ? -1 : i2 < i1 ? 1 : 0;
        }

        private int positionOf(Component c) {
            int idx = c.getPreferredTabIndex();
            return idx > 0 ? idx : Integer.MAX_VALUE;
        }
    }
}
