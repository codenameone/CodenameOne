/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import com.codename1.components.InteractionDialog;
import com.codename1.io.Log;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.animations.BubbleTransition;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.animations.Motion;
import com.codename1.ui.animations.Transition;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.ScrollListener;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.list.DefaultListCellRenderer;
import com.codename1.ui.plaf.LookAndFeel;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;

import java.util.ArrayList;
import java.util.Vector;

/// Toolbar replaces the default title area with a powerful abstraction that
/// allows functionality ranging from side menus (hamburger) to title animations
/// and any arbitrary component type. Toolbar allows customizing the Form title
/// with different commands on the title area, within the side menu or the
/// overflow menu.
///
/// The Toolbar allows placing components in one of 4 positions as illustrated by
/// the sample below:
///
/// ```java
/// Toolbar.setGlobalToolbar(true);
///
/// Form hi = new Form("Toolbar", new BoxLayout(BoxLayout.Y_AXIS));
/// Style s = UIManager.getInstance().getComponentStyle("TitleCommand");
/// FontImage icon = FontImage.createMaterial(FontImage.MATERIAL_WARNING, s);
/// hi.getToolbar().addCommandToLeftBar("Left", icon, (e) -> Log.p("Clicked"));
/// hi.getToolbar().addCommandToRightBar("Right", icon, (e) -> Log.p("Clicked"));
/// hi.getToolbar().addCommandToOverflowMenu("Overflow", icon, (e) -> Log.p("Clicked"));
/// hi.getToolbar().addCommandToSideMenu("Sidemenu", icon, (e) -> Log.p("Clicked"));
/// hi.show();
/// ```
///
/// `Toolbar` supports a search mode that implicitly replaces the title
/// with a search field/magnifying glass effect. The code below demonstrates
/// searching thru the contacts using this API:
///
/// ```java
/// Image duke = null;
/// try {
///     duke = Image.createImage("/duke.png");
/// } catch(IOException err) {
///     Log.e(err);
/// }
/// int fiveMM = Display.getInstance().convertToPixels(5);
/// final Image finalDuke = duke.scaledWidth(fiveMM);
/// Toolbar.setGlobalToolbar(true);
/// Form hi = new Form("Search", BoxLayout.y());
/// hi.add(new InfiniteProgress());
/// Display.getInstance().scheduleBackgroundTask(()-> {
///     // this will take a while...
///     Contact[] cnts = Display.getInstance().getAllContacts(true, true, true, true, false, false);
///     Display.getInstance().callSerially(() -> {
///         hi.removeAll();
///         for(Contact c : cnts) {
///             MultiButton m = new MultiButton();
///             m.setTextLine1(c.getDisplayName());
///             m.setTextLine2(c.getPrimaryPhoneNumber());
///             Image pic = c.getPhoto();
///             if(pic != null) {
///                 m.setIcon(fill(pic, finalDuke.getWidth(), finalDuke.getHeight()));
///             } else {
///                 m.setIcon(finalDuke);
///             }
///             hi.add(m);
///         }
///         hi.revalidate();
///     });
/// });
///
/// hi.getToolbar().addSearchCommand(e -> {
///     String text = (String)e.getSource();
///     if(text == null || text.length() == 0) {
///         // clear search
///         for(Component cmp : hi.getContentPane()) {
///             cmp.setHidden(false);
///             cmp.setVisible(true);
///         }
///         hi.getContentPane().animateLayout(150);
///     } else {
///         text = text.toLowerCase();
///         for(Component cmp : hi.getContentPane()) {
///             MultiButton mb = (MultiButton)cmp;
///             String line1 = mb.getTextLine1();
///             String line2 = mb.getTextLine2();
///             boolean show = line1 != null && line1.toLowerCase().indexOf(text) > -1 ||
///                     line2 != null && line2.toLowerCase().indexOf(text) > -1;
///             mb.setHidden(!show);
///             mb.setVisible(show);
///         }
///         hi.getContentPane().animateLayout(150);
///     }
/// }, 4);
///
/// hi.show();
/// ```
///
/// The following code also demonstrates search with a more custom UX where the
/// title area was replaced dynamically. This code predated the builtin search
/// support above. Notice that the `TextField` and its hint are styled to
/// look like the title.
///
/// ```java
/// Toolbar.setGlobalToolbar(true);
/// Style s = UIManager.getInstance().getComponentStyle("Title");
///
/// Form hi = new Form("Toolbar", BoxLayout.y());
/// TextField searchField = new TextField("", "Toolbar Search");
/// searchField.getHintLabel().setUIID("Title");
/// searchField.setUIID("Title");
/// searchField.getAllStyles().setAlignment(Component.LEFT);
/// hi.getToolbar().setTitleComponent(searchField);
///
/// FontImage searchIcon = FontImage.createMaterial(FontImage.MATERIAL_SEARCH, s);
/// hi.getToolbar().addCommandToRightBar("", searchIcon, e -> searchField.startEditingAsync());
///
/// hi.addAll(new Label("A Game of Thrones"), new Label("A Clash Of Kings"), new Label("A Storm Of Swords"));
/// searchField.addDataChangedListener((type, index) -> {
///     String text = searchField.getText().toLowerCase();
///     for (Component cmp : hi.getContentPane()) {
///         Label l = (Label) cmp;
///         boolean show = text.length() == 0 || l.getText().toLowerCase().indexOf(text) > -1;
///         cmp.setHidden(!show);
///         cmp.setVisible(show);
///     }
///     hi.getContentPane().animateLayout(250);
/// });
/// hi.show();
/// ```
///
/// This sample code show off title animations that allow a title to change (and
/// potentially shrink) as the user scrolls down the UI. The 3 frames below show
/// a step by step process in the change.
///
/// ```java
/// Toolbar.setGlobalToolbar(true);
///
/// Form hi = new Form("Toolbar", new BoxLayout(BoxLayout.Y_AXIS));
/// EncodedImage placeholder = EncodedImage.createFromImage(Image.createImage(hi.getWidth(), hi.getWidth() / 5, 0xffff0000), true);
/// URLImage background = URLImage.createToStorage(placeholder, "400px-AGameOfThrones.jpg",
///         "http://awoiaf.westeros.org/images/thumb/9/93/AGameOfThrones.jpg/400px-AGameOfThrones.jpg");
/// background.fetch();
/// Style stitle = hi.getToolbar().getTitleComponent().getUnselectedStyle();
/// stitle.setBgImage(background);
/// stitle.setBackgroundType(Style.BACKGROUND_IMAGE_SCALED_FILL);
/// stitle.setPaddingUnit(Style.UNIT_TYPE_DIPS, Style.UNIT_TYPE_DIPS, Style.UNIT_TYPE_DIPS, Style.UNIT_TYPE_DIPS);
/// stitle.setPaddingTop(15);
/// SpanButton credit = new SpanButton("This excerpt is from A Wiki Of Ice And Fire. Please check it out by clicking here!");
/// credit.addActionListener((e) -> Display.getInstance().execute("http://awoiaf.westeros.org/index.php/A_Game_of_Thrones"));
/// hi.add(new SpanLabel("A Game of Thrones is the first of seven planned novels in A Song of Ice and Fire, an epic fantasy series by American author George R. R. Martin. It was first published on 6 August 1996. The novel was nominated for the 1998 Nebula Award and the 1997 World Fantasy Award,[1] and won the 1997 Locus Award.[2] The novella Blood of the Dragon, comprising the Daenerys Targaryen chapters from the novel, won the 1997 Hugo Award for Best Novella. ")).
///         add(new Label("Plot introduction", "Heading")).
///         add(new SpanLabel("A Game of Thrones is set in the Seven Kingdoms of Westeros, a land reminiscent of Medieval Europe. In Westeros the seasons last for years, sometimes decades, at a time.\n\n" +
///             "Fifteen years prior to the novel, the Seven Kingdoms were torn apart by a civil war, known alternately as \"Robert's Rebellion\" and the \"War of the Usurper.\" Prince Rhaegar Targaryen kidnapped Lyanna Stark, arousing the ire of her family and of her betrothed, Lord Robert Baratheon (the war's titular rebel). The Mad King, Aerys II Targaryen, had Lyanna's father and eldest brother executed when they demanded her safe return. Her second brother, Eddard, joined his boyhood friend Robert Baratheon and Jon Arryn, with whom they had been fostered as children, in declaring war against the ruling Targaryen dynasty, securing the allegiances of House Tully and House Arryn through a network of dynastic marriages (Lord Eddard to Catelyn Tully and Lord Arryn to Lysa Tully). The powerful House Tyrell continued to support the King, but House Lannister and House Martell both stalled due to insults against their houses by the Targaryens. The civil war climaxed with the Battle of the Trident, when Prince Rhaegar was killed in battle by Robert Baratheon. The Lannisters finally agreed to support King Aerys, but then brutally... ")).
///         add(credit);
///
/// ComponentAnimation title = hi.getToolbar().getTitleComponent().createStyleAnimation("Title", 200);
/// hi.getAnimationManager().onTitleScrollAnimation(title);
/// hi.show();
/// ```
public class Toolbar extends Container {

    /// Enables/Disables the side menu bar swipe, defaults to true
    private static boolean enableSideMenuSwipe = true;
    private static boolean permanentSideMenu;
    /// Sets the side menu to "on-top" mode
    private static boolean onTopSideMenu = true;
    private static boolean globalToolbar;
    /// Indicates whether the toolbar should be properly centered by default
    private static boolean centeredDefault = true;
    private final ToolbarSideMenu sideMenu;
    private Component titleComponent;
    private Vector<Command> overflowCommands;
    private Button menuButton;
    private Command leftSideMenuCommand;
    private Command rightSideMenuCommand;
    private ScrollListener scrollListener;
    private ActionListener releasedListener;
    private boolean scrollOff = false;
    private boolean largeTitle;
    private Label largeTitleLabel;
    private Component collapsingHeader;
    private ParallaxHolder collapsingHolder;
    private ScrollListener topScrollListener;
    private Form topScrollForm;
    private int initialY;
    private int actualPaneInitialY;
    private int actualPaneInitialH;
    private Motion hideShowMotion;
    private boolean showing;
    private boolean layered = false;
    private boolean initialized = false;
    private InteractionDialog sidemenuDialog;
    private InteractionDialog rightSidemenuDialog;
    private boolean isPointerReleasedListenerAdded = false;
    private boolean isPointerPressedListenerAdded = false;
    private boolean isPointerDraggedListenerAdded = false;
    private boolean rightSideMenuCmdsAlignedToLeft = false;
    private Container permanentSideMenuContainer;
    private Container permanentRightSideMenuContainer;
    /// The form of a toolbar the desktop {@code native} title-bar mode keeps detached, null otherwise
    private Form desktopHiddenHost;
    /// Original side menu commands bridged to the desktop native menu bar.
    private Vector<Command> desktopHiddenSideMenuCommands;
    private Command searchCommand;
    /// Component placed on the bottom (south) portion of the permanent/on-top
    /// side menu.
    private Component sidemenuSouthComponent;
    private Component rightSidemenuSouthComponent;
    private float searchIconSize;
    // Flag for the scrollChanged listener to prevent it from being re-entered.
    private boolean entered;
    private int lastNonZeroScrollDiff;

    /// Empty Constructor
    public Toolbar() {
        setLayout(new BorderLayout());
        if (UIManager.getInstance().isThemeConstant("landscapeTitleUiidBool", false)) {
            setUIID("Toolbar", "ToolbarLandscape");
        } else {
            setUIIDFinal("Toolbar");
        }
        sideMenu = new ToolbarSideMenu();
        if (centeredDefault
                && UIManager.getInstance().getComponentStyle("Title").getAlignment() == CENTER) {
            setTitleCentered(true);
        }
    }

    /// This constructor places the Toolbar on a different layer on top of the
    /// Content Pane.
    ///
    /// #### Parameters
    ///
    /// - `layered`: if true places the Toolbar on top of the Content Pane
    public Toolbar(boolean layered) {
        this();
        this.layered = layered;
    }

    /// Indicates whether the toolbar should be properly centered by default
    ///
    /// #### Returns
    ///
    /// the centeredDefault
    public static boolean isCenteredDefault() {
        return centeredDefault;
    }

    /// Indicates whether the toolbar should be properly centered by default
    ///
    /// #### Parameters
    ///
    /// - `aCenteredDefault`: the centeredDefault to set
    public static void setCenteredDefault(boolean aCenteredDefault) {
        centeredDefault = aCenteredDefault;
    }

    /// Indicates if the side menu is in "on-top" mode
    ///
    /// #### Returns
    ///
    /// the onTopSideMenu
    public static boolean isOnTopSideMenu() {
        return onTopSideMenu;
    }

    /// Sets the side menu to "on-top" mode
    ///
    /// #### Parameters
    ///
    /// - `aOnTopSideMenu`: the onTopSideMenu to set
    public static void setOnTopSideMenu(boolean aOnTopSideMenu) {
        onTopSideMenu = aOnTopSideMenu;
    }

    /// Enables/Disables the side menu bar swipe, defaults to true
    ///
    /// #### Returns
    ///
    /// the enableSideMenuSwipe
    public static boolean isEnableSideMenuSwipe() {
        return enableSideMenuSwipe;
    }

    /// Enables/Disables the side menu bar swipe, defaults to true
    ///
    /// #### Parameters
    ///
    /// - `aEnableSideMenuSwipe`: the enableSideMenuSwipe to set
    public static void setEnableSideMenuSwipe(boolean aEnableSideMenuSwipe) {
        enableSideMenuSwipe = aEnableSideMenuSwipe;
    }

    /// Enables/disables the Toolbar for all the forms in the application. This
    /// flag can be flipped via the theme constant `globalToobarBool`.
    /// Notice that the name of this method might imply that one toolbar instance
    /// will be used for all forms which isn't the case, separate instances will
    /// be used for each form
    ///
    /// #### Returns
    ///
    /// true if the toolbar API is turned on by default
    public static boolean isGlobalToolbar() {
        return globalToolbar;
    }

    /// Enables/disables the Toolbar for all the forms in the application. This
    /// flag can be flipped via the theme constant `globalToobarBool`.
    /// Notice that the name of this method might imply that one toolbar instance
    /// will be used for all forms which isn't the case, separate instances will
    /// be used for each form
    ///
    /// #### Parameters
    ///
    /// - `gt`: true to enable the toolbar globally
    public static void setGlobalToolbar(boolean gt) {
        globalToolbar = gt;
    }

    /// Creates a static side menu that doesn't fold instead of the standard
    /// sidemenu. This is common for tablet UI's where folding the side menu
    /// doesn't make as much sense.
    ///
    /// #### Returns
    ///
    /// true if we will use a permanent sidemenu
    public static boolean isPermanentSideMenu() {
        return permanentSideMenu;
    }

    /// Creates a static side menu that doesn't fold instead of the standard
    /// sidemenu. This is common for tablet UI's where folding the side menu
    /// doesn't make as much sense.
    ///
    /// #### Parameters
    ///
    /// - `p`: true to have a permanent side menu
    public static void setPermanentSideMenu(boolean p) {
        permanentSideMenu = p;
        onTopSideMenu = false;
    }

    /// Sets the title of the Toolbar.
    ///
    /// #### Parameters
    ///
    /// - `title`: the Toolbar title
    public void setTitle(String title) {
        checkIfInitialized();
        if (largeTitleLabel != null) {
            largeTitleLabel.setText(title);
        }
        Component center = ((BorderLayout) getLayout()).getCenter();
        if (center instanceof Label) {
            ((Label) center).setText(title);
        } else {
            titleComponent = new Label(title);
            titleComponent.setUIID("Title");
            if (center != null) {
                replace(center, titleComponent, null);
            } else {
                addComponent(BorderLayout.CENTER, titleComponent);
            }
        }
    }

    /// Returns true if the title is centered via the layout
    ///
    /// #### Returns
    ///
    /// true if the title is centered
    public boolean isTitleCentered() {
        return ((BorderLayout) getLayout()).getCenterBehavior() == BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE;
    }

    /// Makes the title align to the center accurately by doing it at the layout
    /// level which also takes into account right/left commands
    ///
    /// #### Parameters
    ///
    /// - `cent`: whether the title should be centered
    public void setTitleCentered(boolean cent) {
        if (cent) {
            ((BorderLayout) getLayout()).setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE);
        } else {
            ((BorderLayout) getLayout()).setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_SCALE);
        }
    }

    /// This is a convenience method to open the left side menu bar. It's useful
    /// for cases where we want to place the menu button in a "creative way" in
    /// which case we can bind the side menu to this
    public void openSideMenu() {
        if (isDesktopHidden()) {
            return;
        }
        if (onTopSideMenu) {
            showOnTopSidemenu(-1, false);
        } else {
            ((SideMenuBar) getMenuBar()).openMenu(null);
        }
    }

    /// Returns true if the left or right side menu is open which is useful for walk through
    /// tours etc.
    public boolean isSideMenuShowing() {
        return (sidemenuDialog != null && sidemenuDialog.isShowing()) ||
                (rightSidemenuDialog != null && rightSidemenuDialog.isShowing());
    }

    /// This is a convenience method to open the right side menu bar. It's useful
    /// for cases where we want to place the menu button in a "creative way" in
    /// which case we can bind the side menu to this
    public void openRightSideMenu() {
        if (isDesktopHidden()) {
            return;
        }
        if (onTopSideMenu) {
            showOnTopRightSidemenu(-1, false);
        }
    }

    /// Closes the current side menu
    public void closeSideMenu() {
        closeSideMenu(null);
    }

    /// Closes the current side menu and invokes `onFinish` once the
    /// side-menu dispose animation has completed and the Toolbar
    /// layered-pane dim has been detached. When no side menu is
    /// currently open `onFinish` runs synchronously.
    ///
    /// Tapping a command in the on-top side menu was previously
    /// implemented as `closeSideMenu()` followed by a synchronous
    /// `cmd.actionPerformed(evt)` on the same EDT call. If the command
    /// then showed a modal Dialog, the Dialog's event pump took over
    /// before the dispose animation had a chance to advance, the
    /// `detachToolbarLayeredPane` callback never fired, and the dim
    /// backdrop stayed visible after the Dialog was dismissed (issue
    /// #4979). `SideMenuBar.actionPerformed` now routes the
    /// command-fire through this `onFinish`, so the layered pane is
    /// guaranteed to be detached before the command runs.
    ///
    /// #### Parameters
    ///
    /// - `onFinish`: callback to invoke once the side menu is closed,
    /// or `null` to skip
    public void closeSideMenu(final Runnable onFinish) {
        boolean leftShowing = onTopSideMenu && sidemenuDialog != null && sidemenuDialog.isShowing();
        boolean rightShowing = onTopSideMenu && rightSidemenuDialog != null && rightSidemenuDialog.isShowing();
        if (!leftShowing && !rightShowing) {
            closeLeftSideMenu();
            closeRightSideMenu();
            if (onFinish != null) {
                onFinish.run();
            }
            return;
        }
        int pending = (leftShowing ? 1 : 0) + (rightShowing ? 1 : 0);
        Runnable countdown = onFinish == null ? null : new CloseSideMenuCountdown(pending, onFinish);
        if (leftShowing) {
            closeLeftSideMenu(countdown);
        }
        if (rightShowing) {
            closeRightSideMenu(countdown);
        }
    }

    /// Runnable that decrements a counter and fires its delegate when
    /// the counter reaches zero. Used by [#closeSideMenu(Runnable)][closeSideMenu]
    /// to wait for both left and right dispose animations when both
    /// side menus are open. Declared as a static nested class so the
    /// Runnable does not retain an implicit reference to the
    /// surrounding Toolbar instance.
    private static final class CloseSideMenuCountdown implements Runnable {
        private int remaining;
        private final Runnable delegate;

        CloseSideMenuCountdown(int remaining, Runnable delegate) {
            this.remaining = remaining;
            this.delegate = delegate;
        }

        @Override
        public void run() {
            remaining--;
            if (remaining == 0) {
                delegate.run();
            }
        }
    }

    /// Closes the left side menu
    public void closeLeftSideMenu() {
        closeLeftSideMenu(null);
    }

    /// Closes the left side menu and invokes `onFinish` once the
    /// dispose animation has completed and the Toolbar layered-pane
    /// dim has been detached. When no left side menu is currently
    /// open `onFinish` runs synchronously. See
    /// [#closeSideMenu(Runnable)][closeSideMenu] for rationale (issue
    /// #4979).
    ///
    /// #### Parameters
    ///
    /// - `onFinish`: callback to invoke once the menu is closed, or
    /// `null` to skip
    public void closeLeftSideMenu(final Runnable onFinish) {
        if (onTopSideMenu) {
            if (sidemenuDialog != null && sidemenuDialog.isShowing()) {
                final Container cnt = getComponentForm().getFormLayeredPane(Toolbar.class, false);
                Runnable onDisposed = new Runnable() {
                    @Override
                    public void run() {
                        detachToolbarLayeredPane(cnt);
                        if (onFinish != null) {
                            onFinish.run();
                        }
                    }
                };
                if (!isRTL()) {
                    sidemenuDialog.disposeToTheLeft(onDisposed);
                } else {
                    sidemenuDialog.disposeToTheRight(onDisposed);
                }
                return;
            }
        } else {
            SideMenuBar.closeCurrentMenu();
        }
        if (onFinish != null) {
            onFinish.run();
        }
    }

    // Closes a side menu for a screen reader, which sees nothing outside the menu to tap.
    private AccessibilityAction dismissMenu(final boolean left) {
        return new AccessibilityAction(AccessibilityAction.DISMISS, getUIManager().localize("close", "Close"),
                new AccessibilityAction.Handler() {
                    @Override
                    public boolean perform(Component component, Object argument) {
                        if (left) {
                            closeLeftSideMenu();
                        } else {
                            closeRightSideMenu();
                        }
                        return true;
                    }
                });
    }

    /// Closes the right side menu
    public void closeRightSideMenu() {
        closeRightSideMenu(null);
    }

    /// Closes the right side menu and invokes `onFinish` once the
    /// dispose animation has completed and the Toolbar layered-pane
    /// dim has been detached. When no right side menu is currently
    /// open `onFinish` runs synchronously. See
    /// [#closeSideMenu(Runnable)][closeSideMenu] for rationale (issue
    /// #4979).
    ///
    /// #### Parameters
    ///
    /// - `onFinish`: callback to invoke once the menu is closed, or
    /// `null` to skip
    public void closeRightSideMenu(final Runnable onFinish) {
        if (onTopSideMenu) {
            if (rightSidemenuDialog != null && rightSidemenuDialog.isShowing()) {
                final Container cnt = getComponentForm().getFormLayeredPane(Toolbar.class, false);
                Runnable onDisposed = new Runnable() {
                    @Override
                    public void run() {
                        detachToolbarLayeredPane(cnt);
                        if (onFinish != null) {
                            onFinish.run();
                        }
                    }
                };
                if (!isRTL()) {
                    rightSidemenuDialog.disposeToTheRight(onDisposed);
                } else {
                    rightSidemenuDialog.disposeToTheLeft(onDisposed);
                }
                return;
            }
        }
        if (onFinish != null) {
            onFinish.run();
        }
    }

    /// Detaches the Toolbar's shared FormLayeredPane once the side-menu
    /// dispose animation has finished. Called from the dispose
    /// onFinish callback so the Dialog's own peer-removal logic runs
    /// against a still-attached parent. Detaching the layered pane
    /// synchronously (which was the previous behaviour) left orphan
    /// peer DOM elements on the JavaScript port because the Dialog's
    /// animation callback ran after its parent had already been
    /// removed. Only detach when the side-menu Dialog is the only
    /// remaining child of the layered pane; otherwise another side
    /// menu (e.g. the opposite-side one) is still showing.
    private void detachToolbarLayeredPane(Container cnt) {
        if (cnt == null) {
            return;
        }
        if (sidemenuDialog != null && sidemenuDialog.isShowing()) {
            return;
        }
        if (rightSidemenuDialog != null && rightSidemenuDialog.isShowing()) {
            return;
        }
        // Capture the host form before remove() detaches cnt -- after
        // remove() cnt.getComponentForm() returns null.
        Form host = cnt.getComponentForm();
        Style s = cnt.getUnselectedStyle();
        s.setBgTransparency(0);
        cnt.remove();
        // Issue #4912: cnt.remove() does not by itself trigger a
        // form-level repaint, so the previous frame's shaded pixels
        // can linger in the simulator and JS render buffer until
        // something else forces a redraw. revalidateLater queues a
        // single relayout/repaint pass for the next paint cycle.
        if (host != null) {
            host.revalidateLater();
        }
    }

    /// Returns the Toolbar title Component.
    ///
    /// #### Returns
    ///
    /// the Toolbar title component
    public Component getTitleComponent() {
        return titleComponent;
    }

    /// Sets the Toolbar title component. This method allow placing any component
    /// in the Toolbar center instead of the regular Label. Can be used to place
    /// a TextField to perform search operations
    ///
    /// #### Parameters
    ///
    /// - `titleCmp`: Component to place in the Toolbar center.
    public void setTitleComponent(Component titleCmp) {
        checkIfInitialized();
        if (titleComponent != null) {
            titleComponent.remove();
        }
        titleComponent = titleCmp;
        addComponent(BorderLayout.CENTER, titleComponent);
    }

    /// Adds a Command to the overflow menu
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
    public Command addCommandToOverflowMenu(String name, Image icon, final ActionListener ev) {
        Command cmd = Command.create(name, icon, ev);
        addCommandToOverflowMenu(cmd);
        return cmd;
    }

    /// Sets the back command in the title bar to an arrow type and maps the back
    /// command hardware key if applicable. This is functionally identical to `setBackCommand(title, Toolbar.BackCommandPolicy.AS_ARROW, listener);`
    ///
    /// #### Parameters
    ///
    /// - `title`: command title
    ///
    /// - `listener`: action event for the back command
    ///
    /// #### Returns
    ///
    /// the created command
    public Command setBackCommand(String title, ActionListener<ActionEvent> listener) {
        Command cmd = Command.create(title, null, listener);
        setBackCommand(cmd, BackCommandPolicy.AS_ARROW);
        return cmd;
    }

    /// Sets the back command in the title bar to an arrow type and maps the back
    /// command hardware key if applicable. This is functionally identical to `setBackCommand(cmd, Toolbar.BackCommandPolicy.AS_ARROW);`
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the command
    public void setBackCommand(Command cmd) {
        setBackCommand(cmd, BackCommandPolicy.AS_ARROW);
    }

    /// Sets the back command in the title bar and in the form, back command
    /// behaves based on the given policy type
    ///
    /// #### Parameters
    ///
    /// - `title`: command title
    ///
    /// - `policy`: the behavior of the back command in the title
    ///
    /// - `listener`: action event for the back command
    ///
    /// #### Returns
    ///
    /// the created command
    public Command setBackCommand(String title, BackCommandPolicy policy, ActionListener<ActionEvent> listener) {
        Command cmd = Command.create(title, null, listener);
        setBackCommand(cmd, policy);
        return cmd;
    }

    /// Sets the back command in the title bar and in the form, back command
    /// behaves based on the given policy type
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the command
    ///
    /// - `policy`: the behavior of the back command in the title
    ///
    /// - `iconSize`: the size of the back command icon in millimeters
    public void setBackCommand(Command cmd, BackCommandPolicy policy, float iconSize) {
        if (iconSize < 0) {
            iconSize = 3;
        }
        getHostForm().setBackCommand(cmd);
        switch (policy) {
            case ALWAYS:
                if (UIManager.getInstance().isThemeConstant("landscapeTitleUiidBool", false)) {
                    cmd.putClientProperty("luiid", "BackCommandLandscape");
                }
                cmd.putClientProperty("uiid", "BackCommand");
                addCommandToLeftBar(cmd);
                break;
            case WHEN_USES_TITLE_OTHERWISE_ARROW:
                if (UIManager.getInstance().isThemeConstant("landscapeTitleUiidBool", false)) {
                    cmd.putClientProperty("luiid", "BackCommandLandscape");
                }
                cmd.putClientProperty("uiid", "BackCommand");
                if (getUIManager().isThemeConstant("backUsesTitleBool", false)) {
                    if (getUIManager().isThemeConstant("iosStyleBackArrowBool", false)) {
                        cmd.setIconGapMM(0.5f);
                        cmd.setMaterialIcon(FontImage.MATERIAL_KEYBOARD_ARROW_LEFT);
                    }
                    addCommandToLeftBar(cmd);
                    break;
                }
                // we now internally fallback to as arrow...
            case AS_ARROW:
                // the arrow replaces the command's name on screen; the name is still what a
                // screen reader announces, on this button and on every one the title area
                // builds for the command later (labelBackButton)
                String arrowName = cmd.getCommandName();
                cmd.putClientProperty(BACK_NAME, arrowName);
                cmd.setCommandName("");
                if (!isRTL()) {
                    cmd.setMaterialIcon(FontImage.MATERIAL_ARROW_BACK);
                } else {
                    cmd.setMaterialIcon(FontImage.MATERIAL_ARROW_FORWARD);
                }
                cmd.setMaterialIconSize(iconSize);
                addCommandToLeftBar(cmd);
                break;
            case AS_REGULAR_COMMAND:
                addCommandToLeftBar(cmd);
                break;
            case ONLY_WHEN_USES_TITLE:
                if (getUIManager().isThemeConstant("backUsesTitleBool", false)) {
                    if (UIManager.getInstance().isThemeConstant("landscapeTitleUiidBool", false)) {
                        cmd.putClientProperty("luiid", "BackCommandLandscape");
                    }
                    cmd.putClientProperty("uiid", "BackCommand");
                    if (getUIManager().isThemeConstant("iosStyleBackArrowBool", false)) {
                        cmd.setIconGapMM(0.5f);
                        cmd.setMaterialIcon(FontImage.MATERIAL_KEYBOARD_ARROW_LEFT);
                    }
                    addCommandToLeftBar(cmd);
                }
                break;
            case NEVER:
                break;
        }
        // The usual phone back command is an arrow with no text, which a screen
        // reader can only announce as "button". An accessibility text the app set wins.
        // The title area rebuilds its buttons (adding or removing a right bar command
        // reinstalls the back button), so ToolbarSideMenu applies this again to every
        // button it creates; this call covers the button that exists right now.
        labelBackButton(cmd, findCommandComponent(cmd));
    }

    /// Gives an icon-only back button the localizable "Back" accessibility text, unless an
    /// accessibility text is already set on it, and the name of the command its arrow
    /// stands for (usually the screen it returns to) as the hint read after it. The name
    /// alone would announce "Home" on a back arrow and lose that it goes back.
    private static void labelBackButton(Command cmd, Button back) {
        if (cmd != null && back != null && back.getAccessibilityText() == null && isEmptyText(back.getText())) {
            back.setAccessibilityText(UIManager.getInstance().localize("back", "Back"));
            Object name = cmd.getClientProperty(BACK_NAME);
            if (name instanceof String && ((String) name).length() > 0
                    && back.getSemantics().getHint() == null) {
                back.getSemantics().setHint((String) name);
            }
        }
    }

    // the name of a back command drawn as an arrow, which its command no longer shows
    private static final String BACK_NAME = "cn1$backName";

    /// Sets the back command in the title bar and in the form, back command
    /// behaves based on the given policy type
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the command
    ///
    /// - `policy`: the behavior of the back command in the title
    public void setBackCommand(Command cmd, BackCommandPolicy policy) {
        setBackCommand(cmd, policy, -1);
    }

    /// This method add a search Command on the right bar of the `Toolbar`.
    /// When the search Command is invoked the current `Toolbar` is
    /// replaced with a search `Toolbar` to perform a search on the Current
    /// Form.
    ///
    /// The callback ActionListener gets the search string and it's up to
    /// developer to do the actual filtering on the Form.
    ///
    /// It is possible to customize the default look of the search
    /// `Toolbar` with the following uiid's: `ToolbarSearch`,
    /// `TextFieldSearch` & `TextHintSearch`.
    /// ```java
    /// Image duke = null;
    /// try {
    ///     duke = Image.createImage("/duke.png");
    /// } catch(IOException err) {
    ///     Log.e(err);
    /// }
    /// int fiveMM = Display.getInstance().convertToPixels(5);
    /// final Image finalDuke = duke.scaledWidth(fiveMM);
    /// Toolbar.setGlobalToolbar(true);
    /// Form hi = new Form("Search", BoxLayout.y());
    /// hi.add(new InfiniteProgress());
    /// Display.getInstance().scheduleBackgroundTask(()-> {
    ///     // this will take a while...
    ///     Contact[] cnts = Display.getInstance().getAllContacts(true, true, true, true, false, false);
    ///     Display.getInstance().callSerially(() -> {
    ///         hi.removeAll();
    ///         for(Contact c : cnts) {
    ///             MultiButton m = new MultiButton();
    ///             m.setTextLine1(c.getDisplayName());
    ///             m.setTextLine2(c.getPrimaryPhoneNumber());
    ///             Image pic = c.getPhoto();
    ///             if(pic != null) {
    ///                 m.setIcon(fill(pic, finalDuke.getWidth(), finalDuke.getHeight()));
    ///             } else {
    ///                 m.setIcon(finalDuke);
    ///             }
    ///             hi.add(m);
    ///         }
    ///         hi.revalidate();
    ///     });
    /// });
    ///
    /// hi.getToolbar().addSearchCommand(e -> {
    ///     String text = (String)e.getSource();
    ///     if(text == null || text.length() == 0) {
    ///         // clear search
    ///         for(Component cmp : hi.getContentPane()) {
    ///             cmp.setHidden(false);
    ///             cmp.setVisible(true);
    ///         }
    ///         hi.getContentPane().animateLayout(150);
    ///     } else {
    ///         text = text.toLowerCase();
    ///         for(Component cmp : hi.getContentPane()) {
    ///             MultiButton mb = (MultiButton)cmp;
    ///             String line1 = mb.getTextLine1();
    ///             String line2 = mb.getTextLine2();
    ///             boolean show = line1 != null && line1.toLowerCase().indexOf(text) > -1 ||
    ///                     line2 != null && line2.toLowerCase().indexOf(text) > -1;
    ///             mb.setHidden(!show);
    ///             mb.setVisible(show);
    ///         }
    ///         hi.getContentPane().animateLayout(150);
    ///     }
    /// }, 4);
    ///
    /// hi.show();
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `callback`: gets the search string callbacks
    ///
    /// - `iconSize`: @param iconSize indicates the size of the icons used in the search/back
    /// in millimeters
    public void addSearchCommand(final ActionListener callback, final float iconSize) {
        searchIconSize = iconSize;
        searchCommand = new Command("") {

            @Override
            public void actionPerformed(ActionEvent evt) {
                showSearchBar(callback);
            }

        };
        searchCommand.setMaterialIcon(FontImage.MATERIAL_SEARCH);
        searchCommand.setMaterialIconSize(iconSize);
        addCommandToRightBar(searchCommand);
        labelMenuButton(findCommandComponent(searchCommand), "Search");
    }

    /// Shows the search bar manually which is useful for use cases of popping
    /// up search from code
    ///
    /// #### Parameters
    ///
    /// - `callback`: gets the search string callbacks
    public void showSearchBar(final ActionListener<ActionEvent> callback) {
        Form f = getComponentForm();
        if (f == null) {
            // Detached -- the desktop chrome hides the Toolbar in native title-bar mode -- so
            // there is no Toolbar on screen for the search bar to replace.
            return;
        }
        SearchBar s = new CallbackSearchBar(this, callback);
        setHidden(true);
        f.removeComponentFromForm(this);
        f.setToolbar(s);
        s.initSearchBar();
        if (f == Display.INSTANCE.getCurrent()) { //NOPMD CompareObjectsWithEquals
            f.animateLayout(100);
        }
    }

    /// Removes a previously installed search command
    public void removeSearchCommand() {
        if (searchCommand != null) {
            sideMenu.removeCommand(searchCommand);
            searchCommand = null;
        }
    }

    /// This method add a search Command on the right bar of the `Toolbar`.
    /// When the search Command is invoked the current `Toolbar` is
    /// replaced with a search `Toolbar` to perform a search on the Current
    /// Form.
    ///
    /// The callback ActionListener gets the search string and it's up to
    /// developer to do the actual filtering on the Form.
    ///
    /// It is possible to customize the default look of the search
    /// `Toolbar` with the following uiid's: `ToolbarSearch`,
    /// `TextFieldSearch` & `TextHintSearch`.
    /// ```java
    /// Image duke = null;
    /// try {
    ///     duke = Image.createImage("/duke.png");
    /// } catch(IOException err) {
    ///     Log.e(err);
    /// }
    /// int fiveMM = Display.getInstance().convertToPixels(5);
    /// final Image finalDuke = duke.scaledWidth(fiveMM);
    /// Toolbar.setGlobalToolbar(true);
    /// Form hi = new Form("Search", BoxLayout.y());
    /// hi.add(new InfiniteProgress());
    /// Display.getInstance().scheduleBackgroundTask(()-> {
    ///     // this will take a while...
    ///     Contact[] cnts = Display.getInstance().getAllContacts(true, true, true, true, false, false);
    ///     Display.getInstance().callSerially(() -> {
    ///         hi.removeAll();
    ///         for(Contact c : cnts) {
    ///             MultiButton m = new MultiButton();
    ///             m.setTextLine1(c.getDisplayName());
    ///             m.setTextLine2(c.getPrimaryPhoneNumber());
    ///             Image pic = c.getPhoto();
    ///             if(pic != null) {
    ///                 m.setIcon(fill(pic, finalDuke.getWidth(), finalDuke.getHeight()));
    ///             } else {
    ///                 m.setIcon(finalDuke);
    ///             }
    ///             hi.add(m);
    ///         }
    ///         hi.revalidate();
    ///     });
    /// });
    ///
    /// hi.getToolbar().addSearchCommand(e -> {
    ///     String text = (String)e.getSource();
    ///     if(text == null || text.length() == 0) {
    ///         // clear search
    ///         for(Component cmp : hi.getContentPane()) {
    ///             cmp.setHidden(false);
    ///             cmp.setVisible(true);
    ///         }
    ///         hi.getContentPane().animateLayout(150);
    ///     } else {
    ///         text = text.toLowerCase();
    ///         for(Component cmp : hi.getContentPane()) {
    ///             MultiButton mb = (MultiButton)cmp;
    ///             String line1 = mb.getTextLine1();
    ///             String line2 = mb.getTextLine2();
    ///             boolean show = line1 != null && line1.toLowerCase().indexOf(text) > -1 ||
    ///                     line2 != null && line2.toLowerCase().indexOf(text) > -1;
    ///             mb.setHidden(!show);
    ///             mb.setVisible(show);
    ///         }
    ///         hi.getContentPane().animateLayout(150);
    ///     }
    /// }, 4);
    ///
    /// hi.show();
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `callback`: gets the search string callbacks
    public void addSearchCommand(final ActionListener callback) {
        addSearchCommand(callback, -1);
    }

    /// Adds a Command to the overflow menu
    ///
    /// #### Parameters
    ///
    /// - `cmd`: a Command
    public void addCommandToOverflowMenu(Command cmd) {
        checkIfInitialized();
        if (overflowCommands == null) {
            overflowCommands = new Vector<Command>();
        }
        overflowCommands.add(cmd);
        sideMenu.installRightCommands();
        refreshDesktopHiddenNativeCommands();
    }

    /// Returns the commands within the overflow menu which can be useful for
    /// things like unit testing. Notice that you should not mutate the commands
    /// or the iteratable set in any way!
    ///
    /// #### Returns
    ///
    /// the commands in the overflow menu
    public Iterable<Command> getOverflowCommands() {
        return overflowCommands;
    }

    /// Adds a Command to the left or right side navigation menu according to the
    /// state of RTL.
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
    public Command addCommandToSideMenu(String name, Image icon, final ActionListener ev) {
        return addCommandToLeftSideMenu(name, icon, ev);
    }

    /// Adds a Command to the left side navigation menu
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
    public Command addCommandToLeftSideMenu(String name, Image icon, final ActionListener ev) {
        Command cmd = Command.create(name, icon, ev);
        addCommandToLeftSideMenu(cmd);
        return cmd;
    }

    /// Adds a Command to the right side navigation menu (it requires a permanent
    /// sidemenu or an onTop mode sidemenu, otherwise it does nothing)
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
    public Command addCommandToRightSideMenu(String name, Image icon, final ActionListener ev) {
        Command cmd = Command.create(name, icon, ev);
        addCommandToRightSideMenu(cmd);
        return cmd;
    }

    /// Adds a Component to the left or right side navigation menu, according to
    /// the state of RTL.
    ///
    /// #### Parameters
    ///
    /// - `cmp`: c Component to be added to the menu
    public void addComponentToSideMenu(Component cmp) {
        addComponentToLeftSideMenu(cmp);
    }

    /// This method is responsible to add a Component to the left or right side
    /// navigation panel according to the state of RTL.
    ///
    /// #### Parameters
    ///
    /// - `menu`: @param menu the Menu Container that was created in the
    /// constructSideNavigationComponent() method
    ///
    /// - `cmp`: the Component to add to the side menu
    protected void addComponentToSideMenu(Container menu, Component cmp) {
        sideMenu.addComponentToSideMenuImpl(menu, cmp);
    }

    /// Adds a Component to the left or right side navigation menu, according to
    /// the state of RTL. The Component is added to the navigation menu and the
    /// command gets the events once the Component is being pressed.
    ///
    /// #### Parameters
    ///
    /// - `cmp`: c Component to be added to the menu
    ///
    /// - `cmd`: a Command to handle the events
    public void addComponentToSideMenu(Component cmp, Command cmd) {
        addComponentToLeftSideMenu(cmp, cmd);
    }

    /// Adds a Command to the left side navigation menu with a material design
    /// icon reference `com.codename1.ui.FontImage`.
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
    public Command addMaterialCommandToLeftSideMenu(String name, char icon, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon);
        addCommandToLeftSideMenu(cmd);
        return cmd;
    }

    /// Adds a Command to the right side navigation menu with a material design
    /// icon reference `com.codename1.ui.FontImage` (it requires a
    /// permanent sidemenu or an onTop mode sidemenu, otherwise it does nothing).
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
    public Command addMaterialCommandToRightSideMenu(String name, char icon, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon);
        addCommandToRightSideMenu(cmd);
        return cmd;
    }

    /// Adds a Command to the left or right side navigation menu (according to
    /// the state of RTL) with a material design icon reference
    /// `com.codename1.ui.FontImage`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name/title of the command
    ///
    /// - `icon`: the icon for the command
    ///
    /// - `size`: size in millimeters for the icon
    ///
    /// - `ev`: the even handler
    ///
    /// #### Returns
    ///
    /// a newly created Command instance
    public Command addMaterialCommandToSideMenu(String name, char icon, float size, final ActionListener ev) {
        return addMaterialCommandToLeftSideMenu(name, icon, size, ev);
    }

    /// Adds a Command to the left or right side navigation menu (according to
    /// the state of RTL) with a material design icon reference
    /// `com.codename1.ui.FontImage`.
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
    public Command addMaterialCommandToSideMenu(String name, char icon, final ActionListener ev) {
        return addMaterialCommandToLeftSideMenu(name, icon, ev);
    }

    /// Adds a Command to the left side navigation menu with a material design
    /// icon reference `com.codename1.ui.FontImage`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name/title of the command
    ///
    /// - `icon`: the icon for the command
    ///
    /// - `size`: size in millimeters for the icon
    ///
    /// - `ev`: the even handler
    ///
    /// #### Returns
    ///
    /// a newly created Command instance
    public Command addMaterialCommandToLeftSideMenu(String name, char icon, float size, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon, size);
        addCommandToSideMenu(cmd);
        return cmd;
    }

    /// Adds a Command to the right side navigation menu with a material design
    /// icon reference `com.codename1.ui.FontImage` (it requires a
    /// permanent sidemenu or an onTop mode sidemenu, otherwise it does nothing).
    ///
    /// #### Parameters
    ///
    /// - `name`: the name/title of the command
    ///
    /// - `icon`: the icon for the command
    ///
    /// - `size`: size in millimeters for the icon
    ///
    /// - `ev`: the even handler
    ///
    /// #### Returns
    ///
    /// a newly created Command instance
    public Command addMaterialCommandToRightSideMenu(String name, char icon, float size, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon, size);
        addCommandToRightSideMenu(cmd);
        return cmd;
    }

    /// Adds a Command to the TitleArea on the right side with a material design
    /// icon reference `com.codename1.ui.FontImage`.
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
    public Command addMaterialCommandToRightBar(String name, char icon, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon);
        addCommandToRightBar(cmd);
        return cmd;
    }

    /// Adds a Command to the TitleArea on the right side with a material design
    /// icon reference `com.codename1.ui.FontImage`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name/title of the command
    ///
    /// - `icon`: the icon for the command
    ///
    /// - `size`: size of the icon in millimeters
    ///
    /// - `ev`: the even handler
    ///
    /// #### Returns
    ///
    /// a newly created Command instance
    public Command addMaterialCommandToRightBar(String name, char icon, float size, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon, size);
        addCommandToRightBar(cmd);
        return cmd;
    }

    private void setCommandMaterialIcon(Command cmd, char icon) {
        cmd.setMaterialIcon(icon);
    }

    private void setCommandMaterialIcon(Command cmd, char icon, float size) {
        cmd.setMaterialIcon(icon);
        cmd.setMaterialIconSize(size);
    }

    /// Adds a Command to the TitleArea on the left side with a material design
    /// icon reference `com.codename1.ui.FontImage`.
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
    public Command addMaterialCommandToLeftBar(String name, char icon, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon);
        addCommandToLeftBar(cmd);
        return cmd;
    }

    /// Adds a Command to the TitleArea on the left side with a material design
    /// icon reference `com.codename1.ui.FontImage`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name/title of the command
    ///
    /// - `icon`: the icon for the command
    ///
    /// - `size`: size in millimeters for the icon
    ///
    /// - `ev`: the even handler
    ///
    /// #### Returns
    ///
    /// a newly created Command instance
    public Command addMaterialCommandToLeftBar(String name, char icon, float size, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon, size);
        addCommandToLeftBar(cmd);
        return cmd;
    }

    /// Adds a Command to the overflow menu with a material design icon reference
    /// `com.codename1.ui.FontImage`.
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
    public Command addMaterialCommandToOverflowMenu(String name, char icon, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon);
        addCommandToOverflowMenu(cmd);
        return cmd;
    }

    /// Adds a Command to the overflow menu with a material design icon reference
    /// `com.codename1.ui.FontImage`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name/title of the command
    ///
    /// - `icon`: the icon for the command
    ///
    /// - `size`: size in millimeters for the icon
    ///
    /// - `ev`: the even handler
    ///
    /// #### Returns
    ///
    /// a newly created Command instance
    public Command addMaterialCommandToOverflowMenu(String name, char icon, float size, final ActionListener ev) {
        Command cmd = Command.create(name, null, ev);
        setCommandMaterialIcon(cmd, icon, size);
        addCommandToOverflowMenu(cmd);
        return cmd;
    }

    boolean isComponentInOnTopSidemenu(Component cmp) {
        if (cmp != null) {
            if (cmp == permanentSideMenuContainer || cmp == this || cmp == sidemenuSouthComponent) { //NOPMD CompareObjectsWithEquals
                return true;
            }
            while (cmp.getParent() != null) {
                cmp = cmp.getParent();
                if (cmp == permanentSideMenuContainer || cmp == this || cmp == sidemenuSouthComponent) { //NOPMD CompareObjectsWithEquals
                    return true;
                }
            }
        }
        return false;
    }

    boolean isComponentInOnTopRightSidemenu(Component cmp) {
        if (cmp != null) {
            if (cmp == permanentRightSideMenuContainer || cmp == this //NOPMD CompareObjectsWithEquals
                    || cmp == rightSidemenuSouthComponent) { //NOPMD CompareObjectsWithEquals
                return true;
            }
            while (cmp.getParent() != null) {
                cmp = cmp.getParent();
                if (cmp == permanentRightSideMenuContainer || cmp == this //NOPMD CompareObjectsWithEquals
                        || cmp == rightSidemenuSouthComponent) { //NOPMD CompareObjectsWithEquals
                    return true;
                }
            }
        }
        return false;
    }

    /// Adds a Command to the left or right side navigation menu according to the
    /// state of RTL.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: a Command
    public void addCommandToSideMenu(Command cmd) {
        addCommandToLeftSideMenu(cmd);
    }

    /// Adds a Command to the left side navigation menu
    ///
    /// #### Parameters
    ///
    /// - `cmd`: a Command
    public void addCommandToLeftSideMenu(Command cmd) {
        addCommandToSideMenu(cmd, true);
    }

    /// Adds a Command to the right side navigation menu (it requires a permanent
    /// sidemenu or an onTop mode sidemenu, otherwise it does nothing).
    ///
    /// #### Parameters
    ///
    /// - `cmd`: a Command
    public void addCommandToRightSideMenu(Command cmd) {
        addCommandToSideMenu(cmd, false);
    }

    private boolean isDesktopHidden() {
        return desktopHiddenHost != null && getComponentForm() == null;
    }

    private Form getHostForm() {
        Form f = getComponentForm();
        if (f != null) {
            return f;
        }
        return desktopHiddenHost;
    }

    private boolean addDesktopHiddenSideMenuCommand(Command cmd) {
        boolean hidden = isDesktopHidden();
        Form host = getHostForm();
        if (!hidden && (host == null || !host.isDesktopNativeChrome())) {
            return false;
        }
        if (cmd != null) {
            if (desktopHiddenSideMenuCommands == null) {
                desktopHiddenSideMenuCommands = new Vector<Command>();
            }
            if (!desktopHiddenSideMenuCommands.contains(cmd)) {
                desktopHiddenSideMenuCommands.add(cmd);
                refreshDesktopHiddenNativeCommands();
            }
        }
        // Custom desktop chrome still draws a toolbar. Keep the original command
        // for the native menu too: on-top side menus hold wrapped commands in a
        // detached container, so harvesting the toolbar tree cannot find them.
        return hidden;
    }

    /// `Form.initComponentImpl` publishes the commands when the form is shown, this covers later changes.
    /// Every mutation of the Toolbar's command lists calls it -- the left and right bars and the
    /// overflow as well as the side menu. Both native and custom desktop title bars publish
    /// these commands. A no-op unless this Toolbar's host form is the one on screen.
    private void refreshDesktopHiddenNativeCommands() {
        Form host = getHostForm();
        if (host != null && host.isDesktopNativeChrome() && host.isInitialized() && host.getParent() == null
                && Display.getInstance().getCurrent() == host) { //NOPMD CompareObjectsWithEquals
            Vector published = getAllNativeMenuCommands();
            // A command added after show publishes here, not through Form.nativeMenuCommands().
            Command.settleRadioGroups(published);
            host.applyDocumentModified(published);
            Display.impl.setNativeCommands(published);
        }
    }

    private void addCommandToSideMenu(Command cmd, boolean isLeft) {
        checkIfInitialized();
        if (addDesktopHiddenSideMenuCommand(cmd)) {
            return;
        }
        if (permanentSideMenu) {
            if (isLeft) {
                constructPermanentSideMenu();
            } else {
                constructPermanentRightSideMenu();
            }

            Button b = new Button(cmd);
            b.setEndsWith3Points(false);
            Integer gap = (Integer) cmd.getClientProperty("iconGap");
            if (gap != null) {
                b.setGap(gap.intValue());
            }
            if (isLeft || rightSideMenuCmdsAlignedToLeft) {
                b.setTextPosition(Label.RIGHT);
            } else {
                b.setTextPosition(Label.LEFT);
            }
            String uiid = (String) cmd.getClientProperty("uiid");
            if (uiid != null) {
                String luiid = (String) cmd.getClientProperty("luiid");
                b.setUIID(uiid, luiid);
            } else {
                if (isLeft || rightSideMenuCmdsAlignedToLeft) {
                    b.setUIID("SideCommand");
                } else {
                    b.setUIID("RightSideCommand");
                }
            }
            if (isLeft) {
                addComponentToLeftSideMenu(permanentSideMenuContainer, b);
            } else {
                addComponentToRightSideMenu(permanentRightSideMenuContainer, b);
            }
        } else {
            if (onTopSideMenu) {
                if (isLeft) {
                    constructOnTopSideMenu();
                } else {
                    constructOnTopRightSideMenu();
                }

                Button b = new Button(sideMenu.wrapCommand(cmd));
                b.setEndsWith3Points(false);
                Integer gap = (Integer) cmd.getClientProperty("iconGap");
                if (gap != null) {
                    b.setGap(gap.intValue());
                }
                if (isLeft || rightSideMenuCmdsAlignedToLeft) {
                    b.setTextPosition(Label.RIGHT);
                } else {
                    b.setTextPosition(Label.LEFT);
                }
                String uiid = (String) cmd.getClientProperty("uiid");
                if (uiid != null) {
                    String luiid = (String) cmd.getClientProperty("luiid");
                    b.setUIID(uiid, luiid);
                } else {
                    if (isLeft || rightSideMenuCmdsAlignedToLeft) {
                        b.setUIID("SideCommand");
                    } else {
                        b.setUIID("RightSideCommand");
                    }
                }
                if (isLeft) {
                    addComponentToLeftSideMenu(permanentSideMenuContainer, b);
                } else {
                    addComponentToRightSideMenu(permanentRightSideMenuContainer, b);
                }
            } else {
                if (isLeft) {
                    sideMenu.addCommand(cmd);
                    sideMenu.installMenuBar();
                } else {
                    throw new IllegalStateException("Right sidemenu bar only works in on-top mode or permanent mode");
                }
            }
        }
    }

    private void constructPermanentSideMenu() {
        if (permanentSideMenuContainer == null) {
            permanentSideMenuContainer = constructSideNavigationComponent();
            Form parent = getComponentForm();
            if (sidemenuSouthComponent != null) {
                Container c = BorderLayout.center(permanentSideMenuContainer);
                c.add(BorderLayout.SOUTH, sidemenuSouthComponent);
                parent.addComponentToForm(BorderLayout.WEST, c);
            } else {
                parent.addComponentToForm(BorderLayout.WEST, permanentSideMenuContainer);
            }
        }
    }

    private void constructPermanentRightSideMenu() {
        if (permanentRightSideMenuContainer == null) {
            permanentRightSideMenuContainer = constructRightSideNavigationComponent();
            Form parent = getComponentForm();
            if (rightSidemenuSouthComponent != null) {
                Container c = BorderLayout.center(permanentRightSideMenuContainer);
                c.add(BorderLayout.SOUTH, rightSidemenuSouthComponent);
                parent.addComponentToForm(BorderLayout.EAST, c);
            } else {
                parent.addComponentToForm(BorderLayout.EAST, permanentRightSideMenuContainer);
            }
        }
    }

    private void constructOnTopSideMenu(boolean isLeft) {

        if ((isLeft && sidemenuDialog == null) || (!isLeft && rightSidemenuDialog == null)) {
            if (isLeft) {
                permanentSideMenuContainer = constructSideNavigationComponent();
            } else {
                permanentRightSideMenuContainer = constructRightSideNavigationComponent();
            }

            final Form parent = getComponentForm();
            if (!isPointerPressedListenerAdded) {
                parent.addPointerPressedListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        if (Display.getInstance().getImplementation().isScrollWheeling()) {
                            return;
                        }
                        if (sidemenuDialog != null && !isRTL()) {
                            if (sidemenuDialog.isShowing()) {
                                if (evt.getX() > sidemenuDialog.getWidth()) {
                                    evt.consume();
                                } else {
                                    if (evt.getX() + Display.getInstance().convertToPixels(8) > sidemenuDialog.getWidth()) {
                                        parent.putClientProperty("cn1$sidemenuCharged", Boolean.TRUE);
                                    } else {
                                        parent.putClientProperty("cn1$sidemenuCharged", Boolean.FALSE);
                                    }
                                    if (!isComponentInOnTopSidemenu(parent.getComponentAt(evt.getX(), evt.getY()))) {
                                        evt.consume();
                                    }
                                }
                            } else {
                                int displayWidth = Display.getInstance().getDisplayWidth();
                                final int sensitiveSection = displayWidth / getUIManager().getThemeConstant("sideSwipeSensitiveInt", 10);
                                if (evt.getX() < sensitiveSection) {
                                    parent.putClientProperty("cn1$sidemenuCharged", Boolean.TRUE);
                                    //evt.consume();
                                } else {
                                    parent.putClientProperty("cn1$sidemenuCharged", Boolean.FALSE);
                                    permanentSideMenuContainer.pointerPressed(evt.getX(), evt.getY());
                                }
                            }
                        }
                        if (sidemenuDialog != null && isRTL()) {
                            if (sidemenuDialog.isShowing()) {
                                if (evt.getX() < Display.getInstance().getDisplayWidth() - sidemenuDialog.getWidth()) {
                                    //parent.putClientProperty("cn1$sidemenuCharged", Boolean.FALSE);
                                    //closeSideMenu();
                                    evt.consume();
                                } else {
                                    if (evt.getX() - Display.getInstance().convertToPixels(8) < Display.getInstance().getDisplayWidth() - sidemenuDialog.getWidth()) {
                                        parent.putClientProperty("cn1$sidemenuCharged", Boolean.TRUE);
                                    } else {
                                        parent.putClientProperty("cn1$sidemenuCharged", Boolean.FALSE);
                                    }
                                    if (!isComponentInOnTopSidemenu(parent.getComponentAt(evt.getX(), evt.getY()))) {
                                        evt.consume();
                                    }
                                }
                            } else {
                                int displayWidth = Display.getInstance().getDisplayWidth();
                                final int sensitiveSection = displayWidth / getUIManager().getThemeConstant("sideSwipeSensitiveInt", 10);
                                if (evt.getX() > displayWidth - sensitiveSection) {
                                    parent.putClientProperty("cn1$sidemenuCharged", Boolean.TRUE);
                                    //evt.consume();
                                } else {
                                    parent.putClientProperty("cn1$sidemenuCharged", Boolean.FALSE);
                                    permanentSideMenuContainer.pointerPressed(evt.getX(), evt.getY());
                                }
                            }
                        }
                        if (rightSidemenuDialog != null && !isRTL()) {
                            if (rightSidemenuDialog.isShowing()) {
                                if (evt.getX() < Display.getInstance().getDisplayWidth() - rightSidemenuDialog.getWidth()) {
                                    parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.FALSE);
                                    closeRightSideMenu();
                                    evt.consume();
                                } else {
                                    if (evt.getX() - Display.getInstance().convertToPixels(8) < Display.getInstance().getDisplayWidth() - rightSidemenuDialog.getWidth()) {
                                        parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.TRUE);
                                    } else {
                                        parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.FALSE);
                                    }
                                    if (!isComponentInOnTopRightSidemenu(parent.getComponentAt(evt.getX(), evt.getY()))) {
                                        evt.consume();
                                    }
                                }
                            } else {
                                int displayWidth = Display.getInstance().getDisplayWidth();
                                final int sensitiveSection = displayWidth / getUIManager().getThemeConstant("sideSwipeSensitiveInt", 10);
                                if (evt.getX() > displayWidth - sensitiveSection) {
                                    parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.TRUE);
                                    //evt.consume();
                                } else {
                                    parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.FALSE);
                                    permanentRightSideMenuContainer.pointerPressed(evt.getX(), evt.getY());
                                }
                            }
                        }
                        if (rightSidemenuDialog != null && isRTL()) {
                            if (rightSidemenuDialog.isShowing()) {
                                if (evt.getX() > rightSidemenuDialog.getWidth()) {
                                    parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.FALSE);
                                    closeRightSideMenu();
                                    evt.consume();
                                } else {
                                    if (evt.getX() + Display.getInstance().convertToPixels(8) > rightSidemenuDialog.getWidth()) {
                                        parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.TRUE);
                                    } else {
                                        parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.FALSE);
                                    }
                                    if (!isComponentInOnTopSidemenu(parent.getComponentAt(evt.getX(), evt.getY()))) {
                                        evt.consume();
                                    }
                                }
                            } else {
                                int displayWidth = Display.getInstance().getDisplayWidth();
                                final int sensitiveSection = displayWidth / getUIManager().getThemeConstant("sideSwipeSensitiveInt", 10);
                                if (evt.getX() < sensitiveSection) {
                                    parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.TRUE);
                                    evt.consume();
                                } else {
                                    parent.putClientProperty("cn1$rightSidemenuCharged", Boolean.FALSE);
                                    permanentRightSideMenuContainer.pointerPressed(evt.getX(), evt.getY());
                                }
                            }
                        }
                    }
                });
            }
            isPointerPressedListenerAdded = true;
            if (!isPointerDraggedListenerAdded) {
                parent.addPointerDraggedListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        Form f = getComponentForm();
                        if (f == null || Display.getInstance().getImplementation().isScrollWheeling() || !enableSideMenuSwipe || f.findCurrentlyEditingComponent() != null || f.isEditing()) {
                            return;
                        }
                        if (sidemenuDialog != null) {
                            Boolean b = (Boolean) parent.getClientProperty("cn1$sidemenuCharged");
                            if (b != null && b.booleanValue()) {
                                parent.putClientProperty("cn1$sidemenuActivated", Boolean.TRUE);
                                if (!isRTL()) {
                                    showOnTopSidemenu(evt.getX(), false);
                                } else {
                                    showOnTopSidemenu(Display.getInstance().getDisplayWidth() - evt.getX(), false);
                                }
                            } else {
                                if (sidemenuDialog.isShowing()) {
                                    permanentSideMenuContainer.pointerDragged(evt.getX(), evt.getY());
                                }
                            }
                        }
                        if (rightSidemenuDialog != null) {
                            Boolean b = (Boolean) parent.getClientProperty("cn1$rightSidemenuCharged");
                            if (b != null && b.booleanValue()) {
                                parent.putClientProperty("cn1$rightSidemenuActivated", Boolean.TRUE);
                                if (!isRTL()) {
                                    showOnTopRightSidemenu(Display.getInstance().getDisplayWidth() - evt.getX(), false);
                                } else {
                                    showOnTopRightSidemenu(evt.getX(), false);
                                }
                            } else {
                                if (rightSidemenuDialog.isShowing()) {
                                    permanentRightSideMenuContainer.pointerDragged(evt.getX(), evt.getY());
                                }
                            }
                        }
                    }
                });
            }
            isPointerDraggedListenerAdded = true;
            if (!isPointerReleasedListenerAdded) {
                parent.addPointerReleasedListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        parent.putClientProperty("cn1$sidemenuCharged", Boolean.FALSE);
                        if (Display.getInstance().getImplementation().isScrollWheeling()) {
                            return;
                        }
                        if (sidemenuDialog != null) {
                            if ((!isRTL() && evt.getX() > sidemenuDialog.getWidth()) || (isRTL() && evt.getX() < Display.getInstance().getDisplayWidth() - sidemenuDialog.getWidth())) {
                                if (sidemenuDialog.isShowing() && !isRTL()) {
                                    parent.putClientProperty("cn1$sidemenuCharged", Boolean.FALSE);
                                    evt.consume();
                                    closeSideMenu();
                                }
                                return;
                            }
                            Boolean b = (Boolean) parent.getClientProperty("cn1$sidemenuActivated");
                            if (b != null && b.booleanValue()) {
                                parent.putClientProperty("cn1$sidemenuActivated", null);
                                if ((evt.getX() < parent.getWidth() / 4 && !isRTL()) || (evt.getX() > Display.getInstance().getDisplayWidth() - (parent.getWidth() / 4) && isRTL())) {
                                    closeSideMenu();
                                } else {
                                    showOnTopSidemenu(-1, true);
                                }
                                // evt.consume();
                            } else {
                                if (sidemenuDialog.isShowing()) {
                                    permanentSideMenuContainer.pointerReleased(evt.getX(), evt.getY());
                                }
                            }
                        }
                        if (rightSidemenuDialog != null) {
                            Boolean b = (Boolean) parent.getClientProperty("cn1$rightSidemenuActivated");
                            if (b != null && b.booleanValue()) {
                                parent.putClientProperty("cn1$rightSidemenuActivated", null);
                                if ((evt.getX() > Display.getInstance().getDisplayWidth() - (parent.getWidth() / 4) && !isRTL()) || (evt.getX() < parent.getWidth() / 4 && isRTL())) {
                                    closeRightSideMenu();
                                } else {
                                    showOnTopRightSidemenu(-1, true);
                                }
                                // evt.consume();
                            } else {
                                if (rightSidemenuDialog.isShowing()) {
                                    permanentRightSideMenuContainer.pointerReleased(evt.getX(), evt.getY());
                                }
                            }
                        }
                    }
                });
            }
            isPointerReleasedListenerAdded = true;

            if (isLeft) {
                sidemenuDialog = new InteractionDialog(new BorderLayout());
                // Framework chrome, never an operating system window: this popup is POSITIONED by the
                // framework, and native window mode documents those margins as ignored, so in a window
                // it comes out centred and loses the placement that is its whole point. See
                // TooltipManager for the full note.
                sidemenuDialog.setNativeWindowMode(false);

                sidemenuDialog.setFormMode(true);
                // a tap outside closes it, so nothing under it can be reached: a screen reader
                // is given the menu alone, not the screen it covers
                sidemenuDialog.getSemantics().setModal(true);
                sidemenuDialog.getSemantics().addAction(dismissMenu(true));
                sidemenuDialog.setUIID("Container");
                sidemenuDialog.setDialogUIID("Container");
                sidemenuDialog.getTitleComponent().remove();
                sidemenuDialog.add(BorderLayout.CENTER, permanentSideMenuContainer);
                if (sidemenuSouthComponent != null) {
                    sidemenuDialog.add(BorderLayout.SOUTH, sidemenuSouthComponent);
                }
                float size = 4.5f;
                try {
                    size = Float.parseFloat(getUIManager().getThemeConstant("menuImageSize", "4.5"));
                } catch (Throwable t) {
                    Log.e(t);
                }

                if (!parent.getUIManager().isThemeConstant("hideLeftSideMenuBool", false)) {
                    Image i = parent.getUIManager().getThemeImageConstant("sideMenuImage");
                    if (i != null) {
                        Command cmd = addCommandToLeftBar("", i, new ActionListener() {
                            @Override
                            public void actionPerformed(ActionEvent evt) {
                                if (sidemenuDialog.isShowing()) {
                                    closeSideMenu();
                                    return;
                                }
                                showOnTopSidemenu(-1, false);
                            }
                        });
                        labelMenuButton(findCommandComponent(cmd), "Menu");
                        Image p = parent.getUIManager().getThemeImageConstant("sideMenuPressImage");
                        if (p != null) {
                            findCommandComponent(cmd).setPressedIcon(p);
                        }
                    } else {
                        leftSideMenuCommand = addMaterialCommandToLeftBar("", FontImage.MATERIAL_MENU, size, new ActionListener() {
                            @Override
                            public void actionPerformed(ActionEvent evt) {
                                if (sidemenuDialog.isShowing()) {
                                    closeSideMenu();
                                    return;
                                }
                                showOnTopSidemenu(-1, false);
                            }
                        });
                        labelMenuButton(findCommandComponent(leftSideMenuCommand), "Menu");
                    }
                }
            } else {
                rightSidemenuDialog = new InteractionDialog(new BorderLayout());
                // Framework chrome, never an operating system window: this popup is POSITIONED by the
                // framework, and native window mode documents those margins as ignored, so in a window
                // it comes out centred and loses the placement that is its whole point. See
                // TooltipManager for the full note.
                rightSidemenuDialog.setNativeWindowMode(false);

                rightSidemenuDialog.setFormMode(true);
                rightSidemenuDialog.getSemantics().setModal(true);
                rightSidemenuDialog.getSemantics().addAction(dismissMenu(false));
                rightSidemenuDialog.setUIID("Container");
                rightSidemenuDialog.setDialogUIID("Container");
                rightSidemenuDialog.getTitleComponent().remove();
                rightSidemenuDialog.add(BorderLayout.CENTER, permanentRightSideMenuContainer);
                if (rightSidemenuSouthComponent != null) {
                    rightSidemenuDialog.add(BorderLayout.SOUTH, rightSidemenuSouthComponent);
                }
                float size = 4.5f;
                try {
                    size = Float.parseFloat(getUIManager().getThemeConstant("menuImageSize", "4.5"));
                } catch (Throwable t) {
                    Log.e(t);
                }

                if (!parent.getUIManager().isThemeConstant("hideRightSideMenuBool", false)) {
                    Image i = parent.getUIManager().getThemeImageConstant("rightSideMenuImage");
                    if (i != null) {
                        Command cmd = addCommandToRightBar("", i, new ActionListener() {
                            @Override
                            public void actionPerformed(ActionEvent evt) {
                                if (rightSidemenuDialog.isShowing()) {
                                    closeRightSideMenu();
                                    return;
                                }
                                showOnTopRightSidemenu(-1, false);
                            }
                        });
                        labelMenuButton(findCommandComponent(cmd), "Menu");
                        Image p = parent.getUIManager().getThemeImageConstant("rightSideMenuPressImage");
                        if (p != null) {
                            findCommandComponent(cmd).setPressedIcon(p);
                        }
                    } else {
                        rightSideMenuCommand = addMaterialCommandToRightBar("", FontImage.MATERIAL_MENU, size, new ActionListener() {
                            @Override
                            public void actionPerformed(ActionEvent evt) {
                                if (rightSidemenuDialog.isShowing()) {
                                    closeRightSideMenu();
                                    return;
                                }
                                showOnTopRightSidemenu(-1, false);
                            }
                        });
                        labelMenuButton(findCommandComponent(rightSideMenuCommand), "Menu");
                    }
                }
            }
        }
    }

    /// Allows runtime manipulation of the side menu button, notice this will
    /// only work after the menu was created
    ///
    /// #### Returns
    ///
    /// a button or null if the menu isn't there yet
    public Button getLeftSideMenuButton() {
        return findCommandComponent(leftSideMenuCommand);
    }

    /// Allows runtime manipulation of the side menu button, notice this will
    /// only work after the menu was created
    ///
    /// #### Returns
    ///
    /// a button or null if the menu isn't there yet
    public Button getRightSideMenuButton() {
        return findCommandComponent(rightSideMenuCommand);
    }

    /// Allows runtime manipulation of the overflow button, notice this will
    /// only work after the menu was created
    ///
    /// #### Returns
    ///
    /// a button or null if the menu isn't there yet
    public Button getOverflowButton() {
        return menuButton;
    }

    private void constructOnTopSideMenu() {
        constructOnTopSideMenu(true);
    }

    private void constructOnTopRightSideMenu() {
        constructOnTopSideMenu(false);
    }

    void showOnTopSidemenu(final int draggedX, final boolean fromCurrent) {
        Form f = Display.getInstance().getCurrent();
        if (f != null) {
            Component currEditing = f.findCurrentlyEditingComponent();
            if (currEditing != null) {
                currEditing.stopEditing(new Runnable() {

                    @Override
                    public void run() {
                        showOnTopSidemenu(draggedX, fromCurrent);
                    }

                });
                return;
            } else {
                // On iOS, if async editing is enabled, it is possible
                // that the keyboard will be opened even if no component
                // is currently being edited.  In such a case, we still need
                // to close the keyboard.  This "hack" achieves that.
                // It would *probably* work to just do this in every case,
                // rather than first try to find the editing component and stop
                // its editing - but I chose to do it this way to minimize
                // changes in code path - since it already worked correctly on
                // every platform except for iOS.
                // Ref https://github.com/codenameone/CodenameOne/issues/2444
                f.stopEditing(null);
            }
        }
        AnimationManager a = getAnimationManager();
        if (a != null) {
            a.flushAnimation(new Runnable() {

                @Override
                public void run() {
                    showOnTopSidemenuImpl(draggedX, fromCurrent);
                }

            });
        }
    }

    /// Holds an on-top side menu to the theme constant `sideMenuMaxWidthMMInt`, in millimetres,
    /// when the theme sets one. The size constants are shares of the display, so on a desktop
    /// window or a large tablet a menu of a few short entries opened across most of the screen.
    private int capSideMenuWidth(int width) {
        int maxMM = getUIManager().getThemeConstant("sideMenuMaxWidthMMInt", 0);
        if (maxMM > 0) {
            int max = Display.getInstance().convertToPixels(maxMM);
            if (max > 0 && width > max) {
                return max;
            }
        }
        return width;
    }

    void showOnTopSidemenuImpl(int draggedX, boolean fromCurrent) {
        int v = 0;
        int dw = Display.getInstance().getDisplayWidth();
        if (Display.getInstance().isPortrait()) {
            if (Display.getInstance().isTablet()) {
                v = getUIManager().getThemeConstant("sideMenuSizeTabPortraitInt", -1);
                if (v < 0) {
                    v = dw * 2 / 3;
                } else {
                    v = dw * (100 - v) / 100;
                }
            } else {
                v = getUIManager().getThemeConstant("sideMenuSizePortraitInt", -1);
                if (v < 0) {
                    v = dw - Display.getInstance().convertToPixels(10);
                } else {
                    v = dw * (100 - v) / 100;
                }
            }
        } else {
            if (Display.getInstance().isTablet()) {
                v = getUIManager().getThemeConstant("sideMenuSizeTabLandscapeInt", -1);
                if (v < 0) {
                    v = dw * 3 / 4;
                } else {
                    v = dw * (100 - v) / 100;
                }
            } else {
                v = getUIManager().getThemeConstant("sideMenuSizeLandscapeInt", -1);
                if (v < 0) {
                    v = dw * 4 / 10;
                } else {
                    v = dw * (100 - v) / 100;
                }
            }
        }
        v = capSideMenuWidth(v);
        int actualV = v;
        if (draggedX > 0) {
            v = Math.min(v, draggedX);
            sidemenuDialog.setAnimateShow(false);
            sidemenuDialog.dispose();
        } else {
            sidemenuDialog.setAnimateShow(true);
        }

        // workaround for layout issue on first show
        if (sidemenuDialog.getClientProperty("cn1$firstShow") == null) {
            sidemenuDialog.setAnimateShow(false);
            sidemenuDialog.setVisible(false);
            if (!isRTL()) {
                sidemenuDialog.show(0, 0, 0, dw - v);
                sidemenuDialog.disposeToTheLeft();
            } else {
                sidemenuDialog.show(0, 0, dw - v, 0);
                sidemenuDialog.disposeToTheRight();
            }
            sidemenuDialog.setVisible(true);
            sidemenuDialog.putClientProperty("cn1$firstShow", Boolean.TRUE);
            sidemenuDialog.setAnimateShow(draggedX < 1);
        }
        sidemenuDialog.setHeight(Display.getInstance().getDisplayHeight());
        sidemenuDialog.setWidth(v);
        if (!fromCurrent) {
            if (!isRTL()) {
                sidemenuDialog.setX(-v);
            } else {
                sidemenuDialog.setX(Display.getInstance().getDisplayWidth() + v);
            }
        }
        sidemenuDialog.setRepositionAnimation(false);
        sidemenuDialog.layoutContainer();
        if (!getUIManager().isThemeConstant("sideMenuTensileDragBool", true)) {
            sidemenuDialog.getContentPane().setTensileDragEnabled(false);
        }

        float f = ((float) v) / ((float) dw) * 80.0f;
        Container cnt = getComponentForm().getFormLayeredPane(Toolbar.class, false);
        Style s = cnt.getUnselectedStyle();
        s.setBgTransparency((int) f);
        s.setBgColor(0);

        sidemenuDialog.show(0, 0, 0, dw - actualV);
        if (!isRTL()) {
            if (draggedX > 0) {
                sidemenuDialog.setX(Math.min(0, draggedX - actualV));
            }
        } else {
            if (draggedX > 0) {
                sidemenuDialog.setX(Math.max(dw - draggedX, dw - actualV));
            }
        }
    }

    void showOnTopRightSidemenu(final int draggedX, final boolean fromCurrent) {
        Form f = Display.getInstance().getCurrent();
        if (f != null) {
            Component currEditing = f.findCurrentlyEditingComponent();
            if (currEditing != null) {
                currEditing.stopEditing(new Runnable() {

                    @Override
                    public void run() {
                        showOnTopRightSidemenu(draggedX, fromCurrent);
                    }

                });
                return;
            } else {
                // On iOS, if async editing is enabled, it is possible
                // that the keyboard will be opened even if no component
                // is currently being edited.  In such a case, we still need
                // to close the keyboard.  This "hack" achieves that.
                // It would *probably* work to just do this in every case,
                // rather than first try to find the editing component and stop
                // its editing - but I chose to do it this way to minimize
                // changes in code path - since it already worked correctly on
                // every platform except for iOS.
                // Ref https://github.com/codenameone/CodenameOne/issues/2444
                f.stopEditing(null);
            }
        }
        AnimationManager a = getAnimationManager();
        if (a != null) {
            a.flushAnimation(new Runnable() {

                @Override
                public void run() {
                    showOnTopRightSidemenuImpl(draggedX, fromCurrent);
                }

            });
        }

    }

    void showOnTopRightSidemenuImpl(int draggedX, boolean fromCurrent) {
        int v = 0;
        int dw = Display.getInstance().getDisplayWidth();
        if (Display.getInstance().isPortrait()) {
            if (Display.getInstance().isTablet()) {
                v = getUIManager().getThemeConstant("sideMenuSizeTabPortraitInt", -1);
                if (v < 0) {
                    v = dw / 3;
                } else {
                    v = dw * (100 - v) / 100;
                }
            } else {
                v = getUIManager().getThemeConstant("sideMenuSizePortraitInt", -1);
                if (v < 0) {
                    v = dw - Display.getInstance().convertToPixels(10);
                } else {
                    v = dw * (100 - v) / 100;
                }
            }
        } else {
            if (Display.getInstance().isTablet()) {
                v = getUIManager().getThemeConstant("sideMenuSizeTabLandscapeInt", -1);
                if (v < 0) {
                    v = dw / 4;
                } else {
                    v = dw * (100 - v) / 100;
                }
            } else {
                v = getUIManager().getThemeConstant("sideMenuSizeLandscapeInt", -1);
                if (v < 0) {
                    v = dw * 4 / 10;
                } else {
                    v = dw * (100 - v) / 100;
                }
            }
        }
        v = capSideMenuWidth(v);
        int actualV = v;
        if (draggedX > 0) {
            v = Math.min(v, draggedX);
            rightSidemenuDialog.setAnimateShow(false);
            rightSidemenuDialog.dispose();
        } else {
            rightSidemenuDialog.setAnimateShow(true);
        }

        // workaround for layout issue on first show
        if (rightSidemenuDialog.getClientProperty("cn1$firstRightShow") == null) {
            rightSidemenuDialog.setAnimateShow(false);
            rightSidemenuDialog.setVisible(false);
            if (!isRTL()) {
                rightSidemenuDialog.show(0, 0, dw - v, 0);
                rightSidemenuDialog.disposeToTheRight();
            } else {
                rightSidemenuDialog.show(0, 0, 0, dw - v);
                rightSidemenuDialog.disposeToTheLeft();
            }
            rightSidemenuDialog.setVisible(true);
            rightSidemenuDialog.putClientProperty("cn1$firstRightShow", Boolean.TRUE);
            rightSidemenuDialog.setAnimateShow(draggedX < 1);
        }
        rightSidemenuDialog.setHeight(Display.getInstance().getDisplayHeight());
        rightSidemenuDialog.setWidth(v);
        if (!fromCurrent) {
            if (!isRTL()) {
                rightSidemenuDialog.setX(Display.getInstance().getDisplayWidth() + v);
            } else {
                rightSidemenuDialog.setX(-v);
            }
        }
        rightSidemenuDialog.setRepositionAnimation(false);
        rightSidemenuDialog.layoutContainer();
        if (!getUIManager().isThemeConstant("sideMenuTensileDragBool", true)) {
            rightSidemenuDialog.getContentPane().setTensileDragEnabled(false);
        }

        float f = ((float) v) / ((float) dw) * 80.0f;
        Container cnt = getComponentForm().getFormLayeredPane(Toolbar.class, false);
        Style s = cnt.getUnselectedStyle();
        s.setBgTransparency((int) f);
        s.setBgColor(0);

        rightSidemenuDialog.show(0, 0, dw - actualV, 0);
        if (!isRTL()) {
            if (draggedX > 0) {
                rightSidemenuDialog.setX(Math.max(dw - draggedX, dw - actualV));
            }
        } else {
            if (draggedX > 0) {
                rightSidemenuDialog.setX(Math.min(0, draggedX - actualV));
            }
        }
    }

    /// Places a component in the south portion (bottom) of the left side menu.
    /// Notice this only works with on-top side menu and the permanent side menu.
    /// Setting this value to null will remove the existing component. Only one
    /// component can be placed in the south but it can be a container that
    /// includes many components
    ///
    /// #### Parameters
    ///
    /// - `sidemenuSouthComponent`: @param sidemenuSouthComponent the new component to place in the south or
    /// null to remove the current component
    public void setComponentToSideMenuSouth(Component sidemenuSouthComponent) {
        if (this.sidemenuSouthComponent != null) {
            sidemenuSouthComponent.remove();
        }
        this.sidemenuSouthComponent = sidemenuSouthComponent;
        if (this.sidemenuSouthComponent != null) {
            if (sidemenuDialog != null) {
                sidemenuDialog.add(BorderLayout.SOUTH, sidemenuSouthComponent);
            } else {
                if (permanentSideMenu && permanentSideMenuContainer != null) {
                    Form parent = getComponentForm();
                    parent.removeComponentFromForm(permanentSideMenuContainer);
                    Container c = BorderLayout.center(permanentSideMenuContainer);
                    c.add(BorderLayout.SOUTH, sidemenuSouthComponent);
                    parent.addComponentToForm(BorderLayout.WEST, c);
                }
            }
        }
    }

    /// Places a component in the south portion (bottom) of the right side menu.
    /// Notice this only works with on-top side menu and the permanent side menu.
    /// Setting this value to null will remove the existing component. Only one
    /// component can be placed in the south but it can be a container that
    /// includes many components
    ///
    /// #### Parameters
    ///
    /// - `sidemenuSouthComponent`: @param sidemenuSouthComponent the new component to place in the south or
    /// null to remove the current component
    public void setComponentToRightSideMenuSouth(Component sidemenuSouthComponent) {
        if (this.rightSidemenuSouthComponent != null) {
            rightSidemenuSouthComponent.remove();
        }
        this.rightSidemenuSouthComponent = sidemenuSouthComponent;
        if (this.rightSidemenuSouthComponent != null) {
            if (rightSidemenuDialog != null) {
                rightSidemenuDialog.add(BorderLayout.SOUTH, sidemenuSouthComponent);
            } else {
                if (permanentSideMenu && permanentSideMenuContainer != null) {
                    Form parent = getComponentForm();
                    parent.removeComponentFromForm(permanentRightSideMenuContainer);
                    Container c = BorderLayout.center(permanentRightSideMenuContainer);
                    c.add(BorderLayout.SOUTH, sidemenuSouthComponent);
                    parent.addComponentToForm(BorderLayout.EAST, c);
                }
            }
        }
    }

    /// Adds a Component to the left side navigation menu. The Component is added
    /// to the navigation menu and the command gets the events once the Component
    /// is being pressed.
    ///
    /// #### Parameters
    ///
    /// - `cmp`: c Component to be added to the menu
    ///
    /// - `cmd`: a Command to handle the events
    public void addComponentToLeftSideMenu(Component cmp, Command cmd) {
        checkIfInitialized();
        if (addDesktopHiddenSideMenuCommand(cmd)) {
            return;
        }
        if (permanentSideMenu) {
            constructPermanentSideMenu();
            Container cnt = new Container(new BorderLayout());
            cnt.addComponent(BorderLayout.CENTER, cmp);
            Button btn = new Button(cmd);
            btn.setParent(cnt);
            cnt.setLeadComponent(btn);
            addComponentToSideMenu(permanentSideMenuContainer, cnt);
        } else {
            if (onTopSideMenu) {
                constructOnTopSideMenu();
                Container cnt = new Container(new BorderLayout());
                cnt.addComponent(BorderLayout.CENTER, cmp);
                Button btn = new Button(cmd);
                btn.setParent(cnt);
                cnt.setLeadComponent(btn);
                addComponentToSideMenu(permanentSideMenuContainer, cnt);
            } else {
                cmd.putClientProperty(SideMenuBar.COMMAND_SIDE_COMPONENT, cmp);
                cmd.putClientProperty(SideMenuBar.COMMAND_ACTIONABLE, Boolean.TRUE);
                sideMenu.addCommand(cmd);
                sideMenu.installMenuBar();
            }
        }
    }

    /// Adds a Component to the right side navigation menu (it requires a
    /// permanent sidemenu or an onTop sidemenu, otherwise it does nothing). The
    /// Component is added to the navigation menu and the command gets the events
    /// once the Component is being pressed.
    ///
    /// #### Parameters
    ///
    /// - `cmp`: c Component to be added to the menu
    ///
    /// - `cmd`: a Command to handle the events
    public void addComponentToRightSideMenu(Component cmp, Command cmd) {
        checkIfInitialized();
        if (addDesktopHiddenSideMenuCommand(cmd)) {
            return;
        }
        if (permanentSideMenu) {
            constructPermanentRightSideMenu();
            Container cnt = new Container(new BorderLayout());
            cnt.addComponent(BorderLayout.CENTER, cmp);
            Button btn = new Button(cmd);
            btn.setParent(cnt);
            cnt.setLeadComponent(btn);
            addComponentToRightSideMenu(permanentRightSideMenuContainer, cnt);
        } else {
            if (onTopSideMenu) {
                constructOnTopRightSideMenu();
                Container cnt = new Container(new BorderLayout());
                cnt.addComponent(BorderLayout.CENTER, cmp);
                Button btn = new Button(cmd);
                btn.setParent(cnt);
                cnt.setLeadComponent(btn);
                addComponentToRightSideMenu(permanentRightSideMenuContainer, cnt);
            } else {
                throw new IllegalStateException("Right sidemenu bar only works in on-top mode or permanent mode");
            }
        }
    }

    /// Adds a Component to the left side navigation menu.
    ///
    /// #### Parameters
    ///
    /// - `cmp`: c Component to be added to the menu
    public void addComponentToLeftSideMenu(Component cmp) {
        checkIfInitialized();
        if (isDesktopHidden()) {
            return;
        }
        if (permanentSideMenu) {
            constructPermanentSideMenu();
            addComponentToLeftSideMenu(permanentSideMenuContainer, cmp);
        } else {
            if (onTopSideMenu) {
                constructOnTopSideMenu();
                addComponentToLeftSideMenu(permanentSideMenuContainer, cmp);
            } else {
                Command cmd = new Command("");
                cmd.putClientProperty(SideMenuBar.COMMAND_SIDE_COMPONENT, cmp);
                cmd.putClientProperty(SideMenuBar.COMMAND_ACTIONABLE, Boolean.FALSE);
                sideMenu.addCommand(cmd);
                sideMenu.installMenuBar();
            }
        }
    }

    /// Adds a Component to the right side navigation menu (it requires a
    /// permanent sidemenu or an onTop sidemenu, otherwise it does nothing).
    ///
    /// #### Parameters
    ///
    /// - `cmp`: c Component to be added to the menu
    public void addComponentToRightSideMenu(Component cmp) {
        checkIfInitialized();
        if (isDesktopHidden()) {
            return;
        }
        if (permanentSideMenu) {
            constructPermanentRightSideMenu();
            addComponentToRightSideMenu(permanentRightSideMenuContainer, cmp);
        } else {
            if (onTopSideMenu) {
                constructOnTopRightSideMenu();
                addComponentToRightSideMenu(permanentRightSideMenuContainer, cmp);
            } else {
                throw new IllegalStateException("Right sidemenu bar only works in on-top mode or permanent mode");
            }
        }
    }

    /// Find the command component instance if such an instance exists
    ///
    /// #### Parameters
    ///
    /// - `c`: the command instance
    ///
    /// #### Returns
    ///
    /// the button instance
    public Button findCommandComponent(Command c) {
        if (permanentSideMenu || onTopSideMenu) {
            if (permanentSideMenuContainer != null) {
                Button b = findCommandComponent(c, permanentSideMenuContainer);
                if (b != null) {
                    return b;
                }
            }
            if (permanentRightSideMenuContainer != null) {
                Button b = findCommandComponent(c, permanentRightSideMenuContainer);
                if (b != null) {
                    return b;
                }
            }
        }
        Button b = sideMenu.findCommandComponent(c);
        if (b != null) {
            return b;
        }
        return findCommandComponent(c, this);
    }

    private Button findCommandComponent(Command c, Container cnt) {
        int count = cnt.getComponentCount();
        for (int iter = 0; iter < count; iter++) {
            Component current = cnt.getComponentAt(iter);
            if (current instanceof Button) {
                Button b = (Button) current;
                if (b.getCommand() == c || sideMenu.unwrapCommand(b.getCommand()) == c) { //NOPMD CompareObjectsWithEquals
                    return b;
                }
            } else {
                if (current instanceof Container) {
                    Button b = findCommandComponent(c, (Container) current);
                    if (b != null) {
                        return b;
                    }
                }
            }
        }
        return null;
    }

    /// Adds a Command to the TitleArea on the right side.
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
    public Command addCommandToRightBar(String name, Image icon, final ActionListener ev) {
        Command cmd = Command.create(name, icon, ev);
        addCommandToRightBar(cmd);
        return cmd;
    }

    /// Removes a Command from the MenuBar
    ///
    /// #### Parameters
    ///
    /// - `cmd`: Command to remove
    public void removeCommand(Command cmd) {
        if (desktopHiddenSideMenuCommands != null) {
            desktopHiddenSideMenuCommands.remove(cmd);
        }
        getMenuBar().removeCommand(cmd);
        // After the removal, not before: the published set is read back from the Toolbar, and
        // a command in the left or right bar leaves through the MenuBar above.
        refreshDesktopHiddenNativeCommands();
    }

    /// Adds a Command to the TitleArea on the right side.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: a Command
    public void addCommandToRightBar(Command cmd) {
        checkIfInitialized();
        cmd.putClientProperty("TitleCommand", Boolean.TRUE);
        cmd.putClientProperty("Left", null);
        sideMenu.addCommand(cmd, 0);
        refreshDesktopHiddenNativeCommands();
        labelIconOnlyCommand(cmd);
    }

    /// Adds a Command to the TitleArea on the left side.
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
    public Command addCommandToLeftBar(String name, Image icon, final ActionListener ev) {
        Command cmd = Command.create(name, icon, ev);
        addCommandToLeftBar(cmd);
        return cmd;
    }

    /// Adds a Command to the TitleArea on the left side.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: a Command
    public void addCommandToLeftBar(Command cmd) {
        checkIfInitialized();
        cmd.putClientProperty("TitleCommand", Boolean.TRUE);
        cmd.putClientProperty("Left", Boolean.TRUE);
        sideMenu.addCommand(cmd, 0);
        refreshDesktopHiddenNativeCommands();
        labelIconOnlyCommand(cmd);
    }

    /// Returns the commands within the right bar section which can be useful for
    /// things like unit testing. Notice that you should not mutate the commands
    /// or the iteratable set in any way!
    ///
    /// #### Returns
    ///
    /// the commands in the overflow menu
    public Iterable<Command> getRightBarCommands() {
        return getBarCommands(null);
    }

    /// Returns the commands within the left bar section which can be useful for
    /// things like unit testing. Notice that you should not mutate the commands
    /// or the iteratable set in any way!
    ///
    /// #### Returns
    ///
    /// the commands in the overflow menu
    public Iterable<Command> getLeftBarCommands() {
        return getBarCommands(Boolean.TRUE);
    }

    private Iterable<Command> getBarCommands(Object leftValue) {
        ArrayList<Command> cmds = new ArrayList<Command>();
        findAllCommands(this, cmds);
        int commandCount = cmds.size() - 1;
        while (commandCount > 0) {
            Command c = cmds.get(commandCount);
            if (c.getClientProperty("Left") != leftValue) { //NOPMD CompareObjectsWithEquals
                cmds.remove(commandCount);
            }
            commandCount--;
        }
        return cmds;
    }

    private void findAllCommands(Container cnt, ArrayList<Command> cmds) {
        for (Component c : cnt) {
            if (c instanceof Container) {
                findAllCommands((Container) c, cmds);
                continue;
            }
            if (c instanceof Button) {
                Command b = ((Button) c).getCommand();
                if (b != null) {
                    cmds.add(b);
                }
            }
        }
    }

    /// Aggregates every command exposed by this toolbar - left bar, right bar, overflow
    /// menu and side menu - into a single de-duplicated `Vector`. Used by the desktop port
    /// to build the native menu bar when the toolbar is hidden in favor of native window
    /// chrome. The returned commands must not be mutated.
    ///
    /// #### Returns
    ///
    /// a de-duplicated vector of all commands hosted by this toolbar
    public Vector getAllNativeMenuCommands() {
        Vector all = new Vector();
        addUniqueCommands(all, getLeftBarCommands());
        addUniqueCommands(all, getRightBarCommands());
        addUniqueCommands(all, getOverflowCommands());
        MenuBar mb = getMenuBar();
        if (mb != null) {
            Vector side = mb.getCommands();
            if (side != null) {
                for (int i = 0; i < side.size(); i++) {
                    Object c = side.elementAt(i);
                    if (c != null && !all.contains(c)) {
                        all.addElement(c);
                    }
                }
            }
        }
        addUniqueCommands(all, desktopHiddenSideMenuCommands);
        // The search command opens a search bar IN the Toolbar, which is exactly what native
        // chrome detaches; from a native menu it would have nothing to open. Leaving it out keeps
        // the menu to commands that work there.
        if (searchCommand != null) {
            all.removeElement(searchCommand);
        }
        return all;
    }

    private void addUniqueCommands(Vector all, Iterable<Command> src) {
        if (src == null) {
            return;
        }
        for (Command c : src) {
            if (c != null && !all.contains(c)) {
                all.addElement(c);
            }
        }
    }

    /// Whether this toolbar is the window's title bar: a desktop form in the `custom`
    /// `desktop.titleBar` mode, where the native window draws no title of its own and the
    /// toolbar sits beside the window controls (the traffic lights on a Mac). An application
    /// puts the document's name into the toolbar's title component in that case, rather than
    /// drawing a second bar under it. False on mobile and in every other mode.
    ///
    /// #### Returns
    ///
    /// true when the toolbar is the window's title bar
    public boolean isWindowTitleBar() {
        Form form = getComponentForm();
        return form != null && !(form instanceof Dialog) && form.isDesktopToolbarTitle();
    }

    private boolean applyingTitleInsets;
    private int[] laidOutTitleInsets;
    private boolean nativeTitleBarInsetsActive;

    private boolean collapsing;

    /// A toolbar that is hidden or collapsed with `setHidden` has no title to give the
    /// window. Integrated chrome without one covers the top of the form's own content.
    /// Linux and Windows give the window back its own title bar; a port that leaves
    /// its chrome in place when the regions are cleared only stops dragging by them.
    private boolean isTitleBarShown() {
        return isVisible() && !isHidden() && !collapsing && isWindowTitleBar();
    }

    private int[] titleInsets() {
        int[] insets = isTitleBarShown()
                ? Display.impl.getNativeWindowTitleBarInsets(this) : null;
        // Querying metrics can enable native chrome before paint publishes any
        // regions. Remember that activation until hide/removal clears it.
        if (insets != null) {
            nativeTitleBarInsetsActive = true;
        }
        return insets;
    }

    // Native reserved space is additive and temporary: changing the platform metrics must
    // not overwrite an application's theme, units, RTL padding or preferred-size settings.
    private final class TitlePadding {
        private final Style style = getStyle();
        private final float[] padding = new float[4];
        private final byte[] units;
        private final boolean suppressed = style.isSuppressChangeEvents();

        TitlePadding(int[] insets) {
            int[] sides = {LEFT, RIGHT, TOP, BOTTOM};
            byte[] originalUnits = style.getPaddingUnit();
            // Style's unit array uses Component side indices, not padding's
            // top/bottom/left/right argument order. Preserve null (pixels) too.
            units = originalUnits == null ? null : originalUnits.clone();
            for (int i = 0; i < 4; i++) {
                padding[i] = style.getPaddingFloatValue(false, sides[i]);
            }
            int left = style.getPaddingLeftNoRTL();
            int right = style.getPaddingRightNoRTL();
            int top = style.getPaddingTop();
            int bottom = style.getPaddingBottom();
            style.setSuppressChangeEvents(true);
            style.setPaddingUnit(Style.UNIT_TYPE_PIXELS);
            style.setPadding(TOP, top + insets[2], true);
            style.setPadding(BOTTOM, bottom + insets[3], true);
            style.setPadding(LEFT, left + insets[isRTL() ? 1 : 0], true);
            style.setPadding(RIGHT, right + insets[isRTL() ? 0 : 1], true);
            style.setSuppressChangeEvents(suppressed);
        }

        void restore() {
            int[] sides = {LEFT, RIGHT, TOP, BOTTOM};
            style.setSuppressChangeEvents(true);
            for (int i = 0; i < 4; i++) {
                style.setPadding(sides[i], padding[i], true);
            }
            style.setPaddingUnit(units);
            style.setSuppressChangeEvents(suppressed);
        }
    }

    @Override
    void doLayout() {
        int[] insets = applyingTitleInsets ? null : titleInsets();
        if (insets == null) {
            laidOutTitleInsets = null;
            super.doLayout();
            return;
        }
        applyingTitleInsets = true;
        TitlePadding padding = new TitlePadding(insets);
        try {
            super.doLayout();
            laidOutTitleInsets = insets;
        } finally {
            padding.restore();
            applyingTitleInsets = false;
        }
    }

    @Override
    protected com.codename1.ui.geom.Dimension calcPreferredSize() {
        int[] insets = applyingTitleInsets ? null : titleInsets();
        if (insets == null) {
            return super.calcPreferredSize();
        }
        applyingTitleInsets = true;
        TitlePadding padding = new TitlePadding(insets);
        try {
            com.codename1.ui.geom.Dimension size = super.calcPreferredSize();
            return new com.codename1.ui.geom.Dimension(size.getWidth(), Math.max(size.getHeight(), insets[4]));
        } finally {
            padding.restore();
            applyingTitleInsets = false;
        }
    }

    private int[] nativeTitleBarRegions;

    /// Marks a custom title component's background as eligible for window dragging.
    /// Plain Label and Container instances are eligible by default; subclasses and
    /// other components keep their pointer input unless explicitly opted in here.
    /// Focusable controls, pointer/long-press listeners and interactive descendants
    /// remain excluded. Set false to keep even a plain label's background interactive.
    /// Call on the EDT. Has no effect outside an integrated desktop title toolbar.
    ///
    /// @param component the title component to configure
    /// @param dragRegion true for a passive background that can drag the window
    public static void setTitleBarDragRegion(Component component, boolean dragRegion) {
        component.putClientProperty("Toolbar.titleBarDragRegion", dragRegion ? Boolean.TRUE : Boolean.FALSE);
        Component ancestor = component;
        while (ancestor != null && !(ancestor instanceof Toolbar)) {
            ancestor = ancestor.getParent();
        }
        // Regions are published by Toolbar.paint(), not by a child's independent repaint.
        if (ancestor != null) {
            ancestor.repaint();
        } else {
            component.repaint();
        }
    }

    private boolean isPassiveTitleBarComponent(Component component) {
        Object configured = component.getClientProperty("Toolbar.titleBarDragRegion");
        if (configured != null) {
            return Boolean.TRUE.equals(configured);
        }
        // Without reflection there is no portable way to detect overridden pointer
        // methods. Only known passive classes opt in implicitly; subclasses are safe.
        return Label.class.equals(component.getClass()) || Container.class.equals(component.getClass());
    }

    // Native hit testing must see the actual laid-out controls, including disabled
    // buttons. A disabled Save button is not an unexpected window-drag handle.
    private void collectTitleBarControls(Container parent, Vector<Component> controls) {
        for (Component child : parent) {
            if (!child.isVisible()) {
                continue;
            }
            if (!isPassiveTitleBarComponent(child) || child instanceof Button || child.isFocusable() || child.isGrabsPointerEvents()
                    || child.isDraggable() || child.isScrollable() || child.getLeadComponent() != null
                    || child.pointerPressedListeners != null && child.pointerPressedListeners.hasListeners()
                    || child.pointerReleasedListeners != null && child.pointerReleasedListeners.hasListeners()
                    || child.pointerDraggedListeners != null && child.pointerDraggedListeners.hasListeners()
                    || child.longPressListeners != null && child.longPressListeners.hasListeners()
                    || child.contextMenuListeners != null && child.contextMenuListeners.hasListeners()
                    || child.stylusListeners != null && child.stylusListeners.hasListeners()
                    || child.getContextMenuCommands() != null && child.getContextMenuCommands().length > 0) {
                controls.addElement(child);
            } else if (child instanceof Container) {
                collectTitleBarControls((Container) child, controls);
            }
        }
    }

    int[] titleBarRegions() {
        Vector<Component> controls = new Vector<Component>();
        collectTitleBarControls(this, controls);
        int[] regions = new int[(controls.size() + 1) * 4];
        regions[0] = getAbsoluteX();
        regions[1] = getAbsoluteY();
        regions[2] = getWidth();
        regions[3] = getHeight();
        for (int i = 0; i < controls.size(); i++) {
            Component c = controls.elementAt(i);
            int offset = (i + 1) * 4;
            regions[offset] = c.getAbsoluteX();
            regions[offset + 1] = c.getAbsoluteY();
            regions[offset + 2] = c.getWidth();
            regions[offset + 3] = c.getHeight();
        }
        return regions;
    }

    boolean isTitleBarDragPoint(int x, int y) {
        if (!isVisible()) {
            return false;
        }
        int[] regions = titleBarRegions();
        for (int i = 0; i < regions.length; i += 4) {
            boolean inside = x >= regions[i] && y >= regions[i + 1]
                    && x < regions[i] + regions[i + 2] && y < regions[i + 1] + regions[i + 3];
            if (i == 0 && !inside || i > 0 && inside) {
                return false;
            }
        }
        return true;
    }

    private void clearNativeTitleBarRegions() {
        if (nativeTitleBarInsetsActive || nativeTitleBarRegions != null) {
            Display.impl.setNativeWindowTitleBarRegions(this, new int[0]);
            nativeTitleBarRegions = null;
            nativeTitleBarInsetsActive = false;
        }
    }

    /// The title bar is that of the form on screen, which the form of this toolbar may not
    /// be yet. It can have turned the chrome on all the same, when it was measured: that
    /// stays for the toolbar on screen that uses it, and is undone when that one does not.
    private void giveUpTitleBar() {
        if (!isInitialized()) {
            Form current = Display.INSTANCE.getCurrent();
            Toolbar shown = current == null ? null : current.getToolbar();
            if (shown != null && shown.isTitleBarShown()) {
                return;
            }
        }
        clearNativeTitleBarRegions();
    }

    @Override
    public void setVisible(boolean visible) {
        if (!visible) {
            giveUpTitleBar();
        }
        super.setVisible(visible);
    }

    @Override
    public void setHidden(boolean b, boolean changeMargin) {
        // Collapsing measures the toolbar first, and measuring turns the chrome on.
        collapsing = b;
        try {
            super.setHidden(b, changeMargin);
        } finally {
            collapsing = false;
        }
        // A collapsed toolbar has no area left, so no paint of its own clears them.
        if (isHidden()) {
            giveUpTitleBar();
        }
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        // Hidden after it was measured and before its form was shown.
        if (!isTitleBarShown()) {
            clearNativeTitleBarRegions();
        }
    }

    @Override
    public void paint(Graphics g) {
        int[] insets = titleInsets();
        boolean changedInsets = (insets == null) != (laidOutTitleInsets == null);
        if (insets != null && laidOutTitleInsets != null) {
            for (int i = 0; i < 5; i++) {
                changedInsets |= insets[i] != laidOutTitleInsets[i];
            }
        }
        if (changedInsets) {
            setShouldCalcPreferredSize(true);
            revalidateLater();
        }
        if (isTitleBarShown()) {
            int[] regions = titleBarRegions();
            boolean changed = nativeTitleBarRegions == null || nativeTitleBarRegions.length != regions.length;
            for (int i = 0; !changed && i < regions.length; i++) {
                changed = regions[i] != nativeTitleBarRegions[i];
            }
            if (changed) {
                nativeTitleBarRegions = regions;
                Display.impl.setNativeWindowTitleBarRegions(this, regions);
            }
        } else {
            clearNativeTitleBarRegions();
        }
        super.paint(g);
    }

    @Override
    protected void deinitialize() {
        clearNativeTitleBarRegions();
        super.deinitialize();
    }

    /// Wires the visible Toolbar to act as the draggable title bar of an undecorated desktop window
    /// (the {@code custom} desktop title-bar mode). The listener is registered at the form level (so
    /// it fires reliably for every pointer drag) and starts a window move only when the press falls
    /// within the Toolbar's painted band. Inert on mobile (never invoked there).
    private void installToolbarWindowDrag(Form parent) {
        if (parent == null) {
            return;
        }
        ToolbarWindowDrag drag = new ToolbarWindowDrag(this);
        parent.addPointerPressedListener(drag);
        parent.addPointerDraggedListener(drag);
        parent.addPointerReleasedListener(drag);
    }

    /// @return true when the given form-relative Y coordinate falls within this Toolbar's painted
    /// band. Used in the desktop {@code custom} mode to start a window drag only from the title bar.
    boolean isWithinTitleBarBand(int y) {
        int top = getAbsoluteY();
        return y >= top && y <= top + getHeight();
    }

    /// Drives undecorated-window dragging from the Toolbar title region in the desktop {@code custom}
    /// title-bar mode. A single named (static) class that handles press / drag / release.
    private static final class ToolbarWindowDrag implements ActionListener {
        private final Toolbar toolbar;
        private boolean dragging;

        ToolbarWindowDrag(Toolbar toolbar) {
            this.toolbar = toolbar;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            if (!toolbar.isVisible()) {
                dragging = false;
                return;
            }
            ActionEvent.Type t = evt.getEventType();
            if (t == ActionEvent.Type.PointerPressed) {
                dragging = toolbar.isTitleBarDragPoint(evt.getX(), evt.getY());
                if (dragging) {
                    Display.impl.startNativeWindowDrag(evt.getX(), evt.getY());
                }
            } else if (t == ActionEvent.Type.PointerDrag) {
                if (dragging) {
                    Display.impl.dragNativeWindow(evt.getX(), evt.getY());
                }
            } else {
                dragging = false;
            }
        }
    }

    /// Returns the associated SideMenuBar object of this Toolbar.
    ///
    /// #### Returns
    ///
    /// the associated SideMenuBar object
    public MenuBar getMenuBar() {
        return sideMenu;
    }

    /*
     * A Overflow Menu is implemented as a dialog, this method allows you to
     * override the dialog display in order to customize the dialog menu in
     * various ways
     *
     * @param menu a dialog containing Overflow Menu options that can be
     * customized
     * @return the command selected by the user in the dialog
     */
    protected Command showOverflowMenu(Dialog menu) {
        Form parent = sideMenu.getParentForm();
        int height;
        int marginLeft;
        int marginRight = 0;
        Container dialogContentPane = menu.getDialogComponent();
        marginLeft = parent.getWidth() - (dialogContentPane.getPreferredW()
                + menu.getStyle().getHorizontalPadding());
        marginLeft = Math.max(0, marginLeft);
        if (parent.getSoftButtonCount() > 1) {
            height = parent.getHeight() - parent.getSoftButton(0).getParent().getPreferredH() - dialogContentPane.getPreferredH();
        } else {
            height = parent.getHeight() - dialogContentPane.getPreferredH();
        }
        height = Math.max(0, height);
        int th = getHeight();
        Transition transitionIn;
        Transition transitionOut;
        UIManager manager = parent.getUIManager();
        LookAndFeel lf = manager.getLookAndFeel();
        if (lf.getDefaultMenuTransitionIn() != null || lf.getDefaultMenuTransitionOut() != null) {
            transitionIn = lf.getDefaultMenuTransitionIn();
            if (transitionIn instanceof BubbleTransition) {
                ((BubbleTransition) transitionIn).setComponentName("OverflowButton");
            }
            transitionOut = lf.getDefaultMenuTransitionOut();
        } else {
            transitionIn = CommonTransitions.createEmpty();
            transitionOut = CommonTransitions.createEmpty();
        }
        menu.setTransitionInAnimator(transitionIn);
        menu.setTransitionOutAnimator(transitionOut);

        if (isRTL()) {
            marginRight = marginLeft;
            marginLeft = 0;
        }
        int tint = parent.getTintColor();
        parent.setTintColor(manager.getThemeConstant("overflowTintColorInt", 0x00FFFFFF));
        parent.tint = false;
        boolean showBelowTitle = manager.isThemeConstant("showMenuBelowTitleBool", true);
        int topPadding = 0;
        Component statusBar = ((BorderLayout) getLayout()).getNorth();
        if (statusBar != null) {
            topPadding = statusBar.getAbsoluteY() + statusBar.getHeight();
        }
        if (showBelowTitle) {
            topPadding = th;
        }

        Command r = menu.show(topPadding, Math.max(topPadding, height - topPadding), marginLeft, marginRight, true);
        parent.setTintColor(tint);
        return r;
    }

    /// Creates the list component containing the commands within the given
    /// vector used for showing the menu dialog
    ///
    /// #### Parameters
    ///
    /// - `commands`: list of command objects
    ///
    /// #### Returns
    ///
    /// List object
    protected List createOverflowCommandList(Vector commands) {
        List l = new List(commands);
        l.setRenderingPrototype(null);
        l.setListSizeCalculationSampleCount(commands.size());
        l.setUIID("CommandList");
        Component c = (Component) l.getRenderer();
        c.setUIID("Command");
        c = l.getRenderer().getListFocusComponent(l);
        c.setUIID("CommandFocus");
        l.setFixedSelection(List.FIXED_NONE_CYCLIC);
        l.setScrollVisible(false);
        ((DefaultListCellRenderer) l.getRenderer()).setShowNumbers(false);
        return l;
    }

    /// Adds a status bar space to the north of the Component, subclasses can
    /// override this default behavior.
    protected void initTitleBarStatus() {
        Form f = getComponentForm();
        if (f != null && !f.shouldPaintStatusBar()) {
            setSafeArea(true);
            return;
        }
        if (getUIManager().isThemeConstant("paintsTitleBarBool", false)) {
            // check if its already added:
            if (((BorderLayout) getLayout()).getNorth() == null) {
                Container bar = new Container();
                if (getUIManager().isThemeConstant("statusBarScrollsUpBool", true)) {
                    // Without grabsPointerEvents the bar isn't a "responder" as
                    // far as Form.getResponderAt is concerned (it's a plain
                    // Container with only a pointer-released listener), so the
                    // iOS-synthesized status-bar tap at (displayWidth/2, 0)
                    // would walk past it and hit the empty space behind. With
                    // it, the bar shows up in getResponderAt and the iOS
                    // cn1FireStatusBarTap path lands on it deterministically.
                    bar.setGrabsPointerEvents(true);
                    bar.addPointerReleasedListener(new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent evt) {
                            Form parent = getComponentForm();
                            if (parent != null) {
                                Component c = parent.findScrollableChild(parent.getContentPane());
                                if (c != null) {
                                    c.scrollRectToVisible(new Rectangle(0, 0, 10, 10), c);
                                }
                            }
                        }
                    });
                }
                if (getUIManager().isThemeConstant("landscapeTitleUiidBool", false)) {
                    bar.setUIID("StatusBar", "StatusBarLandscape");
                } else {
                    bar.setUIID("StatusBar");
                }
                reallocateVerticalPaddingAndMarginsToTop(bar);
                bar.setSafeArea(true);
                addComponent(BorderLayout.NORTH, bar);
            }
        } else {
            setSafeArea(true);
        }
    }

    /// Reallocates vertical padding and margins to be all on top, so that bottom padding/margin
    /// is zero, but the total padding/margin is the same.
    ///
    /// This is helpful for the status bar so that, when the padding is adjusted by the safeArea
    /// we don't end up with extra padding at the bottom of the component, which would increase
    /// the height of the status bar.
    ///
    /// #### Parameters
    ///
    /// - `cmp`
    private void reallocateVerticalPaddingAndMarginsToTop(Component cmp) {
        Style allStyles = cmp.getAllStyles();
        Style style = cmp.getStyle();
        int topPadding = style.getPaddingTop();
        int topMargin = style.getMarginTop();
        int bottomPadding = style.getPaddingBottom();
        int bottomMargin = style.getMarginBottom();
        allStyles.setPaddingUnitTop(Style.UNIT_TYPE_PIXELS);
        allStyles.setMarginUnitTop(Style.UNIT_TYPE_PIXELS);
        allStyles.setPaddingUnitBottom(Style.UNIT_TYPE_PIXELS);
        allStyles.setMarginUnitBottom(Style.UNIT_TYPE_PIXELS);
        allStyles.setPaddingTop(topPadding + bottomPadding);
        allStyles.setMarginTop(topMargin + bottomMargin);
        allStyles.setPaddingBottom(0);
        allStyles.setMarginBottom(0);
    }

    private void checkIfInitialized() {
        if (!initialized) {
            throw new IllegalStateException("Need to call "
                    + "Form#setToolBar(Toolbar toolbar) before calling this method");
        }
    }

    /// Sets the Toolbar to scroll off the screen upon content scroll. This
    /// feature can only work if the Form contentPane is scrollableY
    ///
    /// #### Parameters
    ///
    /// - `scrollOff`: @param scrollOff if true the Toolbar needs to scroll off the screen when
    /// the Form ContentPane is scrolled
    public void setScrollOffUponContentPane(boolean scrollOff) {
        if (initialized && !this.scrollOff && scrollOff) {
            bindScrollListener(true);
        }
        this.scrollOff = scrollOff;
    }

    /// Shows the title in large text at the top of the content, as iOS does, and moves it
    /// into the bar as the content scrolls up: the large title scrolls away with the
    /// content and the bar's own title fades in as it goes. The content pane must
    /// scroll vertically.
    ///
    /// The large title uses the UIID `TitleLarge`; an unthemed one takes the `Title`
    /// style with a larger font.
    ///
    /// The large title is inserted as the first component of the content pane, because
    /// only a component inside the scrolling container scrolls with it. The content pane
    /// must therefore scroll vertically and use a layout that takes components without a
    /// constraint, such as `BoxLayout.y()` (the default) or `FlowLayout`; with any other
    /// layout, such as `BorderLayout`, the large title is not installed. When the
    /// toolbar is already on a form whose content pane breaks these rules, this
    /// method throws `IllegalStateException`. When the content pane changes later
    /// (for example `setLayout(new BorderLayout())` before the form is shown), the
    /// install is skipped when the form is shown and the reason is logged with
    /// `Log.e`. A
    /// `removeAll()` on the content pane removes the large title too; call
    /// `setLargeTitle(false)` and `setLargeTitle(true)` to put it back.
    ///
    /// #### Parameters
    ///
    /// - `largeTitle`: true to show the large title
    public void setLargeTitle(boolean largeTitle) {
        if (this.largeTitle == largeTitle) {
            return;
        }
        if (largeTitle) {
            validateTopOfContentEagerly();
        }
        this.largeTitle = largeTitle;
        reinstallTopOfContent();
    }

    /// Whether the title is shown large at the top of the content.
    ///
    /// #### Returns
    ///
    /// true when `#setLargeTitle(boolean)` is on
    public boolean isLargeTitle() {
        return largeTitle;
    }

    /// Places a header -- typically a wide image -- at the top of the content that
    /// collapses into the bar as the content scrolls: the header scrolls at half the
    /// speed of the content (parallax) and the bar's title fades in once the header has
    /// gone. It is Flutter's `SliverAppBar` with a flexible space and Android's
    /// collapsing toolbar.
    ///
    /// The header is inserted at the top of the content pane, under the same rules as
    /// `#setLargeTitle(boolean)`: a vertically scrolling content pane with a layout that
    /// takes components without a constraint. A content pane that breaks them throws
    /// `IllegalStateException` here when the toolbar is already on a form, and is
    /// logged with `Log.e` (and the header skipped) when it is found as the form is
    /// shown.
    ///
    /// #### Parameters
    ///
    /// - `header`: the header, or null to remove it
    public void setCollapsingHeader(Component header) {
        if (collapsingHeader == header) { //NOPMD CompareObjectsWithEquals
            return;
        }
        if (header != null && collapsingHeader == null && !largeTitle) {
            validateTopOfContentEagerly();
        }
        uninstallTopOfContent();
        collapsingHeader = header;
        if (initialized) {
            installTopOfContent(true);
        }
    }

    /// The header set with `#setCollapsingHeader(Component)`.
    ///
    /// #### Returns
    ///
    /// the header, or null
    public Component getCollapsingHeader() {
        return collapsingHeader;
    }

    private void reinstallTopOfContent() {
        uninstallTopOfContent();
        if (initialized) {
            installTopOfContent(true);
        }
    }

    private void uninstallTopOfContent() {
        Form f = topScrollForm;
        if (f == null) {
            return;
        }
        Container content = f.getContentPane();
        if (topScrollListener != null) {
            content.removeScrollListener(topScrollListener);
            topScrollListener = null;
        }
        if (largeTitleLabel != null && largeTitleLabel.getParent() != null) {
            largeTitleLabel.remove();
        }
        largeTitleLabel = null;
        if (collapsingHolder != null) {
            if (collapsingHolder.getParent() != null) {
                collapsingHolder.remove();
            }
            if (collapsingHeader != null && collapsingHeader.getParent() == collapsingHolder) { //NOPMD CompareObjectsWithEquals
                collapsingHeader.remove();
            }
            collapsingHolder = null;
        }
        if (titleComponent != null) {
            titleComponent.getAllStyles().setOpacity(255);
        }
        topScrollForm = null;
        content.revalidateLater();
    }

    /// Why the content pane cannot hold the large title or collapsing header, or null
    /// when it can.
    private static String topOfContentProblem(Container content) {
        Layout contentLayout = content.getLayout();
        if (contentLayout != null && contentLayout.isConstraintTracking()) {
            return "Toolbar large title and collapsing header need a content pane "
                    + "whose layout takes components without a constraint, such as BoxLayout.y(); found "
                    + contentLayout;
        }
        // The scrollable flag, not isScrollableY(): that one also asks whether the
        // content overflows today, which an empty pane about to be filled does not.
        if (!content.scrollableY) {
            return "Toolbar large title and collapsing header need a vertically scrollable content pane";
        }
        return null;
    }

    /// Throws when the form is already known and its content pane cannot take the
    /// large title or collapsing header, so the error reaches the caller.
    private void validateTopOfContentEagerly() {
        Form f = getComponentForm();
        if (f == null) {
            return;
        }
        // Only the layout is checked here: whether the pane scrolls depends on content
        // that is usually added after this call.
        Layout contentLayout = f.getContentPane().getLayout();
        if (contentLayout != null && contentLayout.isConstraintTracking()) {
            throw new IllegalStateException(topOfContentProblem(f.getContentPane()));
        }
    }

    private void installTopOfContent(boolean strict) {
        if (topScrollForm != null || (!largeTitle && collapsingHeader == null)) {
            return;
        }
        Form f = getComponentForm();
        if (f == null) {
            return;
        }
        final Container content = f.getContentPane();
        String problem = topOfContentProblem(content);
        if (problem != null) {
            if (strict) {
                throw new IllegalStateException(problem);
            }
            // Deferred from initComponent: throwing here would surface in a later EDT
            // cycle with no link to the call that caused it, so report and skip.
            Log.e(new IllegalStateException(problem + "; the large title / collapsing "
                    + "header was not installed"));
            return;
        }
        topScrollForm = f;
        int index = 0;
        if (collapsingHeader != null) {
            collapsingHolder = new ParallaxHolder();
            collapsingHolder.addComponent(BorderLayout.CENTER, collapsingHeader);
            content.addComponent(index++, collapsingHolder);
        }
        if (largeTitle) {
            String text = f.getTitle();
            if ((text == null || text.length() == 0) && titleComponent instanceof Label) {
                text = ((Label) titleComponent).getText();
            }
            largeTitleLabel = new Label(text == null ? "" : text);
            UIManager m = getUIManager();
            if (m.isThemeStyleDefined("TitleLarge")) {
                largeTitleLabel.setUIID("TitleLarge");
            } else {
                largeTitleLabel.setUIID("Title");
                Font font = largeTitleLabel.getUnselectedStyle().getFont();
                if (font != null && font.isTTFNativeFont()) {
                    largeTitleLabel.getAllStyles().setFont(font.derive(font.getHeight() * 1.6f, Font.STYLE_BOLD));
                }
                largeTitleLabel.getAllStyles().setAlignment(isRTL() ? RIGHT : LEFT);
            }
            content.addComponent(index, largeTitleLabel);
        }
        topScrollListener = new ScrollListener() {
            @Override
            public void scrollChanged(int scrollX, int scrollY, int oldscrollX, int oldscrollY) {
                updateTopOfContent(scrollY);
            }
        };
        content.addScrollListener(topScrollListener);
        content.revalidateLater();
        updateTopOfContent(content.getScrollY());
    }

    /// Fades the bar title in as the large title or the header scrolls away, and moves
    /// the header at half the scroll speed.
    private void updateTopOfContent(int scrollY) {
        Component last = largeTitleLabel != null ? largeTitleLabel : collapsingHeader;
        if (last == null) {
            return;
        }
        int y = Math.max(0, scrollY);
        if (collapsingHolder != null) {
            // Applied when painting, so a relayout cannot wipe it, and clipped
            // to the holder, so the header never paints over the large title.
            collapsingHolder.offset = y / 2;
        }
        if (last == collapsingHeader && collapsingHolder != null) { //NOPMD CompareObjectsWithEquals
            last = collapsingHolder;
        }
        int end = last.getY() + last.getHeight();
        int start = largeTitleLabel != null ? largeTitleLabel.getY() : Math.max(0, end - getHeight() * 2);
        int alpha;
        if (y <= start) {
            alpha = 0;
        } else if (y >= end) {
            alpha = 255;
        } else {
            alpha = (y - start) * 255 / Math.max(1, end - start);
        }
        if (titleComponent != null) {
            titleComponent.getAllStyles().setOpacity(alpha, true);
        }
        if (largeTitleLabel != null) {
            largeTitleLabel.getAllStyles().setOpacity(255 - alpha, true);
            largeTitleLabel.repaint();
        }
        if (collapsingHolder != null) {
            collapsingHolder.repaint();
        }
        if (titleComponent != null) {
            titleComponent.repaint();
        }
    }

    /// Holds the collapsing header and paints it pushed down by `offset`, the
    /// parallax. The holder's own bounds clip it.
    static final class ParallaxHolder extends Container {
        int offset;

        ParallaxHolder() {
            super(new BorderLayout());
            setUIID("Container");
        }

        @Override
        public void paint(Graphics g) {
            g.translate(0, offset);
            super.paint(g);
            g.translate(0, -offset);
        }
    }

    /// Hide the Toolbar if it is currently showing
    public void hideToolbar() {
        showing = false;
        if (getComponentForm() == null || Display.INSTANCE.getCurrent() != getComponentForm()) { //NOPMD CompareObjectsWithEquals
            setVisible(false);
            setHidden(true);
            return;
        }
        if (actualPaneInitialH == 0) {
            Form f = getComponentForm();
            if (f != null) {
                initVars(f.getActualPane());
            }
        }
        hideShowMotion = Motion.createSplineMotion(getY(), -getHeight(), 300);
        getComponentForm().registerAnimated(this);
        hideShowMotion.start();
    }

    /// Show the Toolbar if it is currently not showing
    public void showToolbar() {
        showing = true;
        Form f = getComponentForm();
        if (f == null) {
            setVisible(true);
            setHidden(false);
            return;
        }
        if (!isVisible()) {
            setVisible(true);
            setHidden(false);
            f.animateLayout(200);
            return;
        }
        hideShowMotion = Motion.createSplineMotion(getY(), initialY, 300);
        f.registerAnimated(this);
        hideShowMotion.start();
    }

    @Override
    public boolean animate() {
        if (hideShowMotion != null) {
            Form f = getComponentForm();
            final Container actualPane = f.getActualPane();
            int val = hideShowMotion.getValue();
            setY(val);
            if (!layered) {
                actualPane.setY(actualPaneInitialY + val);
                actualPane.setHeight(actualPaneInitialH - val);
                actualPane.doLayout();
            }
            f.repaint();
            boolean finished = hideShowMotion.isFinished();
            if (finished) {
                f.deregisterAnimated(this);
                hideShowMotion = null;
            }
            return !finished;
        }
        return false;
    }

    private void initVars(Container actualPane) {
        initialY = getY();
        actualPaneInitialY = actualPane.getY();
        actualPaneInitialH = actualPane.getHeight();
    }

    private void bindScrollListener(boolean bind) {
        final Form f = getComponentForm();
        if (f != null) {
            final Container actualPane = f.getActualPane();
            final Container contentPane = f.getContentPane();
            if (bind) {
                initVars(actualPane);
                scrollListener = new ScrollListener() {

                    @Override
                    public void scrollChanged(int scrollX, int scrollY, int oldscrollX, int oldscrollY) {
                        if (entered || contentPane.isTensileMotionInProgress()) {
                            return;
                        }

                        // When the content pane is resized, it may trigger a scroll event --
                        // we need to make sure that *that* scroll event doesn't trigger
                        // us - or we get unexpected results.
                        entered = true;
                        try {
                            int diff = scrollY - oldscrollY;
                            if (diff != 0) {
                                lastNonZeroScrollDiff = diff;
                            }

                            int toolbarNewY = getY() - diff;
                            if (scrollY < 0 || Math.abs(toolbarNewY) < 2) {
                                return;
                            }
                            toolbarNewY = Math.max(toolbarNewY, -getHeight());
                            toolbarNewY = Math.min(toolbarNewY, initialY);
                            if (toolbarNewY != getY()) {
                                setY(toolbarNewY);
                                if (!layered) {
                                    int oldY = actualPane.getY();

                                    actualPane.setY(getHeight() + getY());
                                    boolean smooth = actualPane.isSmoothScrolling();
                                    actualPane.setSmoothScrolling(false);
                                    actualPane.setScrollY(scrollY - oldY + actualPane.getY());
                                    actualPane.setSmoothScrolling(smooth);
                                    actualPane.setHeight(f.getHeight() - getHeight() - getY());

                                    actualPane.doLayout();
                                }
                                f.repaint();
                            }
                        } finally {
                            entered = false;
                        }
                    }
                };

                contentPane.addScrollListener(scrollListener);
                releasedListener = new ActionListener() {

                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        if (getY() + getHeight() / 2 > 0) {
                            if (!showing && lastNonZeroScrollDiff < 0) {
                                showToolbar();
                            }
                        } else {
                            if (showing && lastNonZeroScrollDiff > 0) {
                                hideToolbar();
                            }
                        }
                        f.repaint();
                    }
                };
                contentPane.addPointerReleasedListener(releasedListener);
            } else {
                if (scrollListener != null) {
                    contentPane.removeScrollListener(scrollListener);
                    contentPane.removePointerReleasedListener(releasedListener);
                }

            }
        }

    }

    /// Creates the side navigation component with the Commands.
    ///
    /// #### Parameters
    ///
    /// - `commands`: the Command objects
    ///
    /// #### Returns
    ///
    /// the Component to display on the side navigation
    protected Container createSideNavigationComponent(Vector commands, String placement) {
        return sideMenu.createSideNavigationPanel(commands, placement);
    }

    /// Creates an empty left side navigation panel.
    protected Container constructSideNavigationComponent() {
        return sideMenu.constructSideNavigationPanel();
    }

    /// Creates an empty right side navigation panel.
    protected Container constructRightSideNavigationComponent() {
        return sideMenu.constructRightSideNavigationPanel();
    }

    /// This method responsible to add a Component to the left side navigation panel.
    ///
    /// #### Parameters
    ///
    /// - `menu`: @param menu the Menu Container that was created in the
    /// constructSideNavigationComponent() method
    ///
    /// - `cmp`: the Component to add to the side menu
    protected void addComponentToLeftSideMenu(Container menu, Component cmp) {
        sideMenu.addComponentToSideMenuImpl(menu, cmp);
    }

    /// This method responsible to add a Component to the right side navigation
    /// panel.
    ///
    /// #### Parameters
    ///
    /// - `menu`: @param menu the Menu Container that was created in the
    /// constructSideNavigationComponent() method
    ///
    /// - `cmp`: the Component to add to the side menu
    protected void addComponentToRightSideMenu(Container menu, Component cmp) {
        sideMenu.addComponentToSideMenuImpl(menu, cmp);
    }

    /// Returns the commands within the left side menu which can be useful for
    /// things like unit testing. Notice that you should not mutate the commands
    /// or the iteratable set in any way!
    ///
    /// #### Returns
    ///
    /// the commands in the left side menu
    public Iterable<Command> getSideMenuCommands() {
        ArrayList<Command> cmds = new ArrayList<Command>();
        if (permanentSideMenu || onTopSideMenu) {
            if (permanentSideMenuContainer != null) {
                findAllCommands(permanentSideMenuContainer, cmds);
            }
            return cmds;
        }
        Form f = getComponentForm();
        int commands = f.getCommandCount();
        for (int iter = 0; iter < commands; iter++) {
            cmds.add(f.getCommand(iter));
        }
        return cmds;
    }

    /// {@inheritDoc}
    ///
    /// A theme change (dark/light switch, a CSS live update) reaches the
    /// component tree through `Form#refreshTheme(boolean)`, which walks the
    /// form. The on-top side menu is not on that walk: it lives in an
    /// `InteractionDialog` that `InteractionDialog#dispose()` detaches from
    /// the form, so while the menu is closed -- which is whenever the user is
    /// looking at the form and flipping the theme -- nothing re-resolves its
    /// styles and it re-opens painted in the previous theme until the app is
    /// restarted (issue #5612).
    ///
    /// The menu is refreshed here whether or not it is currently attached.
    /// Attachment would only prove that a form walk *could* reach it, not that
    /// this call came from one: `refreshTheme` is public, and an app that calls
    /// it on the toolbar while the menu is open gets no form traversal at all.
    /// Refreshing an attached menu a second time costs nothing and changes
    /// nothing -- a merge preserves the style's modified flags, so it resolves
    /// to the same values -- and the toolbar's own subtree has always been
    /// refreshed twice anyway, because `Form#refreshTheme(boolean)` calls this
    /// method and then walks the form that the toolbar is a child of.
    @Override
    public void refreshTheme(boolean merge) {
        super.refreshTheme(merge);
        refreshSideMenuTheme(sidemenuDialog != null
                ? sidemenuDialog : permanentSideMenuContainer, merge);
        refreshSideMenuTheme(rightSidemenuDialog != null
                ? rightSidemenuDialog : permanentRightSideMenuContainer, merge);
    }

    /// Re-resolves the styles of one side menu container and lays it out again,
    /// so that a font or padding change is applied the next time it is shown
    /// rather than on the first interaction after that.
    ///
    /// A form may carry its own `UIManager`. `Component#getUIManager()` finds
    /// it by walking up to the form, which a closed side menu cannot do -- it
    /// has no parent, so it falls back to the global singleton and would be
    /// re-styled from the wrong theme, then reopen looking unlike the form it
    /// belongs to. Pin the toolbar's manager onto it first.
    ///
    /// The pin is then kept in step on every refresh, open or closed, because
    /// `Container#getUIManager()` prefers a pinned manager over the parent
    /// chain: once pinned, the menu no longer follows its form on its own. A
    /// later `Form#setUIManager(UIManager)` -- which refreshes as it assigns --
    /// would otherwise keep re-styling an open menu from the manager it was
    /// pinned with, while the rest of the form moved to the new one. Comparing
    /// against the resolved manager keeps this a no-op for a menu that is
    /// attached and unpinned, where the hierarchy already gives the same
    /// answer.
    ///
    /// #### Parameters
    ///
    /// - `cnt`: the side menu container, null when that menu was never built
    ///
    /// - `merge`: passed through to `Component#refreshTheme(boolean)`
    private void refreshSideMenuTheme(Container cnt, boolean merge) {
        if (cnt == null) {
            return;
        }
        UIManager uim = getUIManager();
        if (cnt.getUIManager() != uim) { //NOPMD CompareObjectsWithEquals
            cnt.setUIManager(uim);
        }
        cnt.refreshTheme(merge);
        cnt.revalidate();
    }

    /// Returns the commands within the right side menu which can be useful for
    /// things like unit testing. Notice that you should not mutate the commands
    /// or the iteratable set in any way!
    ///
    /// #### Returns
    ///
    /// the commands in the right side menu
    public Iterable<Command> getRightSideMenuCommands() {
        ArrayList<Command> cmds = new ArrayList<Command>();
        if (permanentSideMenu || onTopSideMenu) {
            if (permanentRightSideMenuContainer != null) {
                findAllCommands(permanentRightSideMenuContainer, cmds);
            }
        }
        return cmds;
    }

    /// Removes the given overflow menu command, notice that this has no effect
    /// on the menu that is currently showing (if it is currently showing) only
    /// on the upcoming iterations.
    ///
    /// #### Parameters
    ///
    /// - `cmd`: the command to remove from the overflow
    public void removeOverflowCommand(Command cmd) {
        if (overflowCommands != null) {
            overflowCommands.remove(cmd);
        }
        refreshDesktopHiddenNativeCommands();
    }

    /// Normally on a right side menu the alignment should be "mirrored" in
    /// comparision with the left side menu, also for non-RTL languages: this
    /// method allows to change this default behaviour for non-RTL languages,
    /// forcing the alignment of the Commands of the right side menu to left.
    /// Note that for RTL languages this method does nothing. This method should
    /// be called before adding commands to the right side menu.
    ///
    /// #### Parameters
    ///
    /// - `toLeft`: false is the default, true changes the alignment.
    public void setRightSideMenuCmdsAlignedToLeft(boolean toLeft) {
        if (!isRTL()) {
            rightSideMenuCmdsAlignedToLeft = toLeft;
        }
    }

    /// The behavior of the back command in the title
    public enum BackCommandPolicy {
        /// Show the back command always within the title bar on the left hand
        /// side
        ALWAYS,
        /// Show the back command always but shows it with the UIID standard UIID
        AS_REGULAR_COMMAND,
        /// Show the back command always as a back arrow image from the material
        /// design style
        AS_ARROW,
        /// Shows the back command only if the `backUsesTitleBool` theme
        /// constant is defined to true which is the case for iOS themes
        ONLY_WHEN_USES_TITLE,
        /// Shows the back command only if the `backUsesTitleBool` theme
        /// constant is defined to true on other platforms uses the left arrow
        /// material icon
        WHEN_USES_TITLE_OTHERWISE_ARROW,
        /// Never show the command in the title area and only set the back
        /// command to the toolbar
        NEVER
    }

    private static class CallbackSearchBar extends SearchBar {
        private final ActionListener<ActionEvent> callback;

        public CallbackSearchBar(Toolbar owner, ActionListener<ActionEvent> callback) {
            super(owner, owner.searchIconSize);
            this.callback = callback;
        }

        @Override
        public void onSearch(String text) {
            callback.actionPerformed(new ActionEvent(text));
        }
    }

    class ToolbarSideMenu extends SideMenuBar {

        @Override
        protected void removeCommand(Command cmd) {
            super.removeCommand(cmd);
            if (onTopSideMenu || permanentSideMenu) {
                Button b = Toolbar.this.findCommandComponent(cmd);
                if (b != null) {
                    b.remove();
                }
            }
        }

        @Override
        protected Container createSideNavigationComponent(Vector commands, String placement) {
            return Toolbar.this.createSideNavigationComponent(commands, placement);
        }

        @Override
        protected Container constructSideNavigationComponent() {
            return Toolbar.this.constructSideNavigationComponent();
        }

        @Override
        protected void addComponentToSideMenu(Container menu, Component cmp) {
            Toolbar.this.addComponentToSideMenu(menu, cmp);
        }

        @Override
        protected Container getTitleAreaContainer() {
            return Toolbar.this;
        }

        @Override
        protected Component getTitleComponent() {
            return Toolbar.this.getTitleComponent();
        }

        @Override
        protected void initMenuBar(Form parent) {
            Container ta = parent.getTitleArea();
            if (ta != null) {
                ta.setSafeArea(true);
                parent.removeComponentFromForm(ta);
            }
            super.initMenuBar(parent);
            if (parent.isDesktopHideToolbar()) {
                // desktop "native" mode: keep the Toolbar object (so the command API and command
                // harvesting work) but never attach it to the form, so no title strip is painted.
                // The title goes to the OS window and commands go to the native menu bar.
                desktopHiddenHost = parent;
                initialized = true;
                setTitle(parent.getTitle());
                parent.revalidate();
                initTitleBarStatus();
                return;
            }
            desktopHiddenHost = null;
            if (layered) {
                Container layeredPane = parent.getLayeredPane();
                Container p = layeredPane.getParent();
                Container top = new Container(new BorderLayout());
                top.addComponent(BorderLayout.NORTH, Toolbar.this);
                p.addComponent(top);

            } else {
                parent.addComponentToForm(BorderLayout.NORTH, Toolbar.this);
            }

            initialized = true;
            setTitle(parent.getTitle());
            if (parent.isDesktopToolbarTitle()) {
                // desktop "custom" mode: the visible Toolbar IS the window title bar - dragging it
                // moves the (undecorated) window. Commands also bridge to the native menu bar.
                installToolbarWindowDrag(parent);
            }
            parent.revalidate();
            initTitleBarStatus();
            Display.getInstance().callSerially(new Runnable() {

                @Override
                public void run() {
                    if (scrollOff) {
                        bindScrollListener(true);
                    }
                    if (largeTitle || collapsingHeader != null) {
                        installTopOfContent(false);
                    }
                }
            });
        }

        @Override
        public boolean contains(int x, int y) {
            return Toolbar.this.contains(x, y);
        }

        @Override
        public Component getComponentAt(int x, int y) {
            return Toolbar.this.getComponentAt(x, y);
        }

        @Override
        void installRightCommands() {
            super.installRightCommands();
            if (overflowCommands != null && !overflowCommands.isEmpty()) {
                UIManager uim = UIManager.getInstance();
                Image i = uim.getThemeImageConstant("menuImage");
                if (uim.getThemeConstant("overflowImageSize", null) != null) {
                    float size = 4.5f;
                    try {
                        size = Float.parseFloat(uim.getThemeConstant("overflowImageSize", "4.5"));
                    } catch (Throwable t) {
                        Log.e(t);
                    }
                    i = FontImage.createMaterial(FontImage.MATERIAL_MORE_VERT, UIManager.getInstance().getComponentStyle("TitleCommand"), size);
                }
                menuButton = sideMenu.createTouchCommandButton(new Command("", i) {

                    @Override
                    public void actionPerformed(ActionEvent ev) {
                        sideMenu.showMenu();
                    }
                });
                if (i == null) {
                    menuButton.setMaterialIcon(FontImage.MATERIAL_MORE_VERT);
                }
                menuButton.putClientProperty("overflow", Boolean.TRUE);
                labelMenuButton(menuButton, "More options");
                menuButton.setUIID("TitleCommand");
                menuButton.setName("OverflowButton");
                Layout l = getTitleAreaContainer().getLayout();
                if (l instanceof BorderLayout) {
                    BorderLayout bl = (BorderLayout) l;
                    Component east = bl.getEast();
                    if (east == null) {
                        getTitleAreaContainer().addComponent(BorderLayout.EAST, menuButton);
                    } else {
                        if (east instanceof Container) {
                            Container cnt = (Container) east;
                            for (int j = 0; j < cnt.getComponentCount(); j++) {
                                Component c = cnt.getComponentAt(j);
                                if (c instanceof Button) {
                                    //remove the menu button and add it last
                                    if (c.getClientProperty("overflow") != null) {
                                        cnt.removeComponent(c);
                                    }
                                }
                            }
                            cnt.addComponent(cnt.getComponentCount(), menuButton);
                        } else {
                            if (east instanceof Button) {
                                if (east.getClientProperty("overflow") != null) {
                                    return;
                                }
                            }
                            east.getParent().removeComponent(east);
                            Container buttons = new Container(new BoxLayout(BoxLayout.X_AXIS));
                            buttons.addComponent(east);
                            buttons.addComponent(menuButton);
                            getTitleAreaContainer().addComponent(BorderLayout.EAST, buttons);
                        }
                    }
                }
            }
        }

        @Override
        protected Component createCommandComponent(Vector commands) {
            return createOverflowCommandList(overflowCommands);
        }

        @Override
        protected Button createBackCommandButton() {
            Button b = new Button(getBackCommand());
            labelBackButton(getBackCommand(), b);
            return b;
        }

        @Override
        void titleCommandButtonCreated(Command c, Button b) {
            // The title area rebuilds its buttons (adding or removing a right bar
            // command reinstalls the back button), so the back fallback is applied on
            // every creation path, not only when setBackCommand ran.
            Command unwrapped = c == null ? null : unwrapCommand(c);
            Form host = getHostForm();
            if (unwrapped != null && (unwrapped == getBackCommand() // NOPMD CompareObjectsWithEquals - identity: the back command
                    || host != null && unwrapped == host.getBackCommand())) { // NOPMD CompareObjectsWithEquals - identity
                labelBackButton(unwrapped, b);
            }
        }

        @Override
        protected Command showMenuDialog(Dialog menu) {
            return showOverflowMenu(menu);
        }

        @Override
        public int getCommandBehavior() {
            return Display.COMMAND_BEHAVIOR_ICS;
        }

        @Override
        void synchronizeCommandsWithButtonsInBackbutton() {
            boolean hasSideCommands = false;
            Vector commands = getCommands();
            for (int iter = commands.size() - 1; iter > -1; iter--) {
                Command c = (Command) commands.elementAt(iter);
                if (c.getClientProperty("TitleCommand") == null) {
                    hasSideCommands = true;
                    break;
                }

            }

            boolean hideBack = UIManager.getInstance().isThemeConstant("hideBackCommandBool", false);
            boolean showBackOnTitle = UIManager.getInstance().isThemeConstant("showBackCommandOnTitleBool", false);
            //need to put the back command
            if (getBackCommand() != null) {

                if (hasSideCommands && !hideBack) {
                    getCommands().remove(getBackCommand());
                    getCommands().add(getCommands().size(), getBackCommand());

                } else {
                    if (!hideBack || showBackOnTitle) {
                        //put the back command on the title
                        Layout l = getTitleAreaContainer().getLayout();
                        if (l instanceof BorderLayout) {
                            BorderLayout bl = (BorderLayout) l;
                            Component west = bl.getWest();
                            Button back = createBackCommandButton();
                            if (!back.getUIID().startsWith("BackCommand")) {
                                back.setUIID("BackCommand");
                            }
                            hideEmptyCommand(back);
                            verifyBackCommandRTL(back);

                            if (west instanceof Container) {
                                ((Container) west).addComponent(0, back);
                            } else {
                                Container left = new Container(new BoxLayout(BoxLayout.X_AXIS));
                                left.addComponent(back);
                                if (west != null) {
                                    west.getParent().removeComponent(west);
                                    left.addComponent(west);
                                }
                                getTitleAreaContainer().addComponent(BorderLayout.WEST, left);
                            }
                        }
                    }

                }

            }

        }

        @Override
        void initTitleBarStatus() {
            Toolbar.this.initTitleBarStatus();
        }

    }

    /// A title bar command whose button shows only an icon falls back to the command
    /// name as its accessibility text, so a screen reader has something to announce.
    private void labelIconOnlyCommand(Command cmd) {
        Button b = findCommandComponent(cmd);
        if (b != null && b.getAccessibilityText() == null && isEmptyText(b.getText())
                && !isEmptyText(cmd.getCommandName())) {
            b.setAccessibilityText(cmd.getCommandName());
        }
    }

    private static boolean isEmptyText(String s) {
        return s == null || s.length() == 0;
    }

    /// The side menu and overflow buttons are icon-only, so without this a screen reader
    /// announces nothing for them. An explicit accessibility text an app set wins; the
    /// default is localizable under the same key.
    private static void labelMenuButton(Component button, String text) {
        if (button != null && button.getAccessibilityText() == null) {
            button.setAccessibilityText(UIManager.getInstance().localize(text, text));
        }
    }
}
