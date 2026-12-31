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

import com.codename1.compat.java.util.Objects;
import com.codename1.io.Log;
import com.codename1.ui.animations.Animation;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.animations.Motion;
import com.codename1.ui.animations.Transition;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;

import java.util.Vector;

/// This is Menu Bar that displays it's commands on a side bar navigation similar
/// to Google+/Facbook apps navigation
///
/// #### Deprecated
///
/// @deprecated this class is still used internally but code should be migrated to use the
/// `com.codename1.ui.Toolbar`
public class SideMenuBar extends MenuBar {

    /// This string can be used in putClientProperty within command to hint about
    /// the placement of the command
    public static final String COMMAND_PLACEMENT_KEY = "placement";
    /// This string can be used in putClientProperty within command to hint about
    /// the placement of the command e.g.
    /// putClientProperty(SideMenuBar.COMMAND_PLACEMENT_KEY, SideMenuBar.COMMAND_PLACEMENT_VALUE_RIGHT);
    public static final String COMMAND_PLACEMENT_VALUE_RIGHT = "right";
    /// This string can be used in putClientProperty within command to hint about
    /// the placement of the command e.g.
    /// putClientProperty(SideMenuBar.COMMAND_PLACEMENT_KEY, SideMenuBar.COMMAND_PLACEMENT_VALUE_TOP);
    public static final String COMMAND_PLACEMENT_VALUE_TOP = "top";
    /// Allows placing a component instance into the client properties of the command so
    /// it is shown instead of the command e.g.:
    /// putClientProperty(SideMenuBar.COMMAND_SIDE_COMPONENT, myCustomComponentInstance);
    public static final String COMMAND_SIDE_COMPONENT = "SideComponent";
    /// When using a side component we might want to only have it behave as a visual tool
    /// and still execute the command when it is clicked. The default behavior is to
    /// delegate events to the component, however if this flag is used the command
    /// will act as normal while using the COMMAND_SIDE_COMPONENT only for visual effect e.g.:
    /// putClientProperty(SideMenuBar.COMMAND_ACTIONABLE, Boolean.TRUE);
    public static final String COMMAND_ACTIONABLE = "Actionable";
    int initialDragX;
    int initialDragY;
    boolean transitionRunning;
    boolean sideSwipePotential;
    private Button openButton;
    private Button rightSideButton;
    private Form parent;
    private Form menu;
    private Container rightPanel;
    private boolean dragActivated;
    private Transition in;
    private Transition out;
    private Container sidePanel;
    private int draggedX;
    private java.util.ArrayList rightCommands;
    private java.util.ArrayList leftCommands;
    private ActionListener pointerDragged;
    private ActionListener pointerPressed;
    private boolean rightSideSwipePotential;
    private boolean topSwipePotential;

    /// Returns true if a side menu is currently controlling the screen
    ///
    /// #### Returns
    ///
    /// true if a side menu is currently controlling the screen
    public static boolean isShowing() {
        Form f = Display.getInstance().getCurrent();
        return f.getClientProperty("cn1$sideMenuParent") != null;
    }

    /// Folds the current side menu if it is open, notice that the menu will
    /// close asynchronously
    public static void closeCurrentMenu() {
        Form f = Display.getInstance().getCurrent();
        SideMenuBar b = (SideMenuBar) f.getClientProperty("cn1$sideMenuParent");
        if (b != null && !b.transitionRunning) {
            b.closeMenu();
        }
    }

    /// Folds the current side menu if it is open, when the menu is closed it
    /// will invoke the runnable callback method
    ///
    /// #### Parameters
    ///
    /// - `callback`: will be invoked when the menu is actually closed
    public static void closeCurrentMenu(final Runnable callback) {
        if (Toolbar.isOnTopSideMenu() && (Toolbar.isGlobalToolbar() || Display.getInstance().getCommandBehavior() != Display.COMMAND_BEHAVIOR_SIDE_NAVIGATION)) {
            Display.getInstance().getCurrent().getToolbar().closeSideMenu();
            callback.run();
            return;
        }
        Form f = Display.getInstance().getCurrent();
        final SideMenuBar b = (SideMenuBar) f.getClientProperty("cn1$sideMenuParent");
        if (b != null && !b.transitionRunning) {
            b.parent.addShowListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    b.parent.removeShowListener(this);
                    callback.run();
                }
            });
            b.closeMenu();
        } else {
            callback.run();
        }
    }

    /// {@inheritDoc}
    @Override
    protected void initMenuBar(Form parent) {
        if (parent.getClientProperty("Menu") != null) {
            return;
        }
        super.initMenuBar(parent);
        this.parent = parent;
    }

    /// {@inheritDoc}
    @Override
    protected void removeAllCommands() {
        Container t = getTitleAreaContainer();
        int count = t.getComponentCount();
        Component[] cmps = new Component[count];
        for (int i = 0; i < count; i++) {
            cmps[i] = t.getComponentAt(i);
        }
        for (int iter = 0; iter < count; iter++) {
            Component current = cmps[iter];
            if (current.getClientProperty("TitleCommand") != null) {
                Button b = (Button) current;
                t.removeComponent(current);
                t.revalidate();
                if (rightCommands != null) {
                    rightCommands.remove(b.getCommand());
                }
                if (leftCommands != null) {
                    leftCommands.remove(b.getCommand());
                }
            }
        }
        super.removeAllCommands();
        initTitleBarStatus();
    }

    /// {@inheritDoc}
    @Override
    protected void unInstallMenuBar() {
        super.unInstallMenuBar();
        if (pointerDragged != null) {
            parent.removePointerDraggedListener(pointerDragged);
        }
        if (pointerPressed != null) {
            parent.removePointerPressedListener(pointerPressed);
        }
    }

    /// Creates the Side Menu open button.
    ///
    /// #### Returns
    ///
    /// a Button instance to place on the TitleArea
    protected Button createOpenButton() {
        Button ob = new Button();
        ob.setUIID("MenuButton");
        // Icon-only: without a label a screen reader announces nothing.
        ob.setAccessibilityText(UIManager.getInstance().localize("Menu", "Menu"));
        UIManager uim = parent.getUIManager();
        Image i = uim.getThemeImageConstant("sideMenuImage");
        if (i != null) {
            ob.setIcon(i);
        } else {
            float size = 4.5f;
            try {
                size = Float.parseFloat(uim.getThemeConstant("menuImageSize", "4.5"));
            } catch (Throwable t) {
                Log.e(t);
            }
            FontImage.setMaterialIcon(ob, FontImage.MATERIAL_MENU, size);
        }
        Image p = uim.getThemeImageConstant("sideMenuPressImage");
        if (p != null) {
            ob.setPressedIcon(p);
        }
        return ob;
    }

    /// {@inheritDoc}
    @Override
    protected void installMenuBar() {
        if (parent == null) {
            return;
        }
        if (parent.getClientProperty("Menu") != null) {
            return;
        }
        super.installMenuBar();
        if (parent instanceof Dialog) {
            return;
        }
        openButton = createOpenButton();
        openButton.addActionListener(new ActionListener() {

            @Override
            public void actionPerformed(ActionEvent evt) {
                openMenu(null);
            }
        });
        addOpenButton(null, true);
        UIManager uim = parent.getUIManager();
        final boolean[] hasSideMenus = new boolean[2];


        if (uim.isThemeConstant("sideMenuFoldedSwipeBool", true) && parent.getClientProperty("sideMenuFoldedSwipeListeners") == null) {
            pointerDragged = new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    if (sideSwipePotential && hasSideMenus[0]) {
                        final int x = evt.getX();
                        final int y = evt.getY();
                        if (Math.abs(y - initialDragY) > x - initialDragX) {
                            sideSwipePotential = false;
                            return;
                        }
                        evt.consume();
                        if (x - initialDragX > Display.getInstance().getDisplayWidth() / getUIManager().getThemeConstant("sideSwipeActivationInt", 15)) {
                            draggedX = x;
                            dragActivated = true;
                            parent.pointerReleased(-1, -1);
                            openMenu(null, 0, draggedX, false);
                            initialDragX = 0;
                            initialDragY = 0;
                        }
                        return;
                    }
                    if (rightSideSwipePotential && (hasSideMenus[1] || (hasSideMenus[0] && isRTL()))) {
                        final int x = evt.getX();
                        final int y = evt.getY();
                        if (x < 0 || Math.abs(y - initialDragY) > initialDragX - x) {
                            rightSideSwipePotential = false;
                            return;
                        }
                        evt.consume();
                        if (initialDragX - x > Display.getInstance().getDisplayWidth() / getUIManager().getThemeConstant("sideSwipeActivationInt", 15)) {
                            draggedX = x;
                            dragActivated = true;
                            parent.pointerReleased(-1, -1);
                            if (isRTL()) {
                                openMenu(null, 0, draggedX, false);
                            } else {
                                openMenu(COMMAND_PLACEMENT_VALUE_RIGHT, 0, draggedX, false);
                            }
                            initialDragX = 0;
                            initialDragY = 0;
                        }
                    }
                    if (topSwipePotential) {
                        final int x = evt.getX();
                        final int y = evt.getY();
                        if (Math.abs(y - initialDragY) < x - initialDragX) {
                            topSwipePotential = false;
                            return;
                        }
                        evt.consume();
                        if (initialDragY - y > Display.getInstance().getDisplayHeight() / getUIManager().getThemeConstant("sideSwipeActivationInt", 15)) {
                            draggedX = y;
                            dragActivated = true;
                            parent.pointerReleased(-1, -1);
                            openMenu(COMMAND_PLACEMENT_VALUE_TOP, 0, draggedX, false);
                            initialDragX = 0;
                            initialDragY = 0;
                        }
                    }
                }
            };
            parent.addPointerDraggedListener(pointerDragged);
            pointerPressed = new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent evt) {
                    rightSideSwipePotential = false;
                    topSwipePotential = false;
                    sideSwipePotential = false;
                    if (getCommandCount() == 0) {
                        return;
                    }
                    if (parent.getCommandCount() == 1) {
                        if (parent.getCommand(0) == parent.getBackCommand()) { //NOPMD CompareObjectsWithEquals
                            return;
                        }
                    }
                    for (int iter = 0; iter < getCommandCount(); iter++) {
                        Command c = getCommand(iter);
                        String p = (String) c.getClientProperty(COMMAND_PLACEMENT_KEY);
                        if (p == null) {
                            //has left menu
                            hasSideMenus[0] = true;
                        } else if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(p)) {
                            //has right menu
                            hasSideMenus[1] = true;
                        }
                    }
                    int displayWidth = Display.getInstance().getDisplayWidth();
                    if (rightSideButton != null || isRTL()) {
                        rightSideSwipePotential = !transitionRunning && evt.getX() > displayWidth - displayWidth / getUIManager().getThemeConstant("sideSwipeSensitiveInt", 10);
                    }
                    if (getTitleComponent() instanceof Button) {
                        topSwipePotential = !transitionRunning && evt.getY() < Display.getInstance().getDisplayHeight() / getUIManager().getThemeConstant("sideSwipeSensitiveInt", 10);
                    }
                    sideSwipePotential = !transitionRunning && evt.getX() < displayWidth / getUIManager().getThemeConstant("sideSwipeSensitiveInt", 10);
                    initialDragX = evt.getX();
                    initialDragY = evt.getY();
                    if (sideSwipePotential || rightSideSwipePotential || topSwipePotential) {
                        Component c = Display.getInstance().getCurrent().getComponentAt(initialDragX, initialDragY);
                        if (c.shouldBlockSideSwipe()) {
                            sideSwipePotential = false;
                        }
                    }
                }
            };
            parent.addPointerPressedListener(pointerPressed);
            parent.putClientProperty("sideMenuFoldedSwipeListeners", "true");
        }
    }

    /// {@inheritDoc}
    @Override
    protected int getDragRegionStatus(int x, int y) {
        if (getUIManager().isThemeConstant("sideMenuFoldedSwipeBool", true)) {
            if (parent instanceof Dialog || getCommandCount() == 0) {
                return DRAG_REGION_NOT_DRAGGABLE;
            }
            if (parent.getCommandCount() == 1) {
                if (parent.getCommand(0) == parent.getBackCommand()) { //NOPMD CompareObjectsWithEquals
                    return DRAG_REGION_NOT_DRAGGABLE;
                }
            }
            if (x - initialDragX < Display.getInstance().getDisplayWidth() / getUIManager().getThemeConstant("sideSwipeActivationInt", 15)) {
                return DRAG_REGION_LIKELY_DRAG_X;
            }
        }
        return DRAG_REGION_NOT_DRAGGABLE;
    }

    void installRightCommands() {
        if (rightCommands != null) {

            for (int i = 0; i < rightCommands.size(); i++) {
                Command rightCommand = (Command) rightCommands.get(rightCommands.size() - 1 - i);
                String uiid = (String) rightCommand.getClientProperty("uiid");
                String landscapeUiid = (String) rightCommand.getClientProperty("luiid");
                if (uiid == null) {
                    uiid = "TitleCommand";
                    if (landscapeUiid == null && UIManager.getInstance().isThemeConstant("landscapeTitleUiidBool", false)) {
                        landscapeUiid = uiid + "Landscape";
                    }
                }
                int txtPosition = Component.RIGHT;
                Integer pos = (Integer) rightCommand.getClientProperty("textPosition");
                if (pos != null) {
                    txtPosition = pos.intValue();
                }

                Layout l = getTitleAreaContainer().getLayout();
                if (l instanceof BorderLayout) {
                    final Button b = new Button(rightCommand);
                    titleCommandButtonCreated(rightCommand, b);
                    b.setUIID(uiid, landscapeUiid);
                    b.putClientProperty("TitleCommand", Boolean.TRUE);
                    b.setTextPosition(txtPosition);

                    BorderLayout bl = (BorderLayout) l;
                    final Component east = bl.getEast();
                    if (east == null) {
                        getTitleAreaContainer().addComponent(BorderLayout.EAST, b);
                    } else {
                        if (east instanceof Container) {
                            Container cnt = (Container) east;
                            //check if this command is already added
                            boolean shouldAdd = true;
                            for (int j = 0; j < cnt.getComponentCount(); j++) {
                                Component c = cnt.getComponentAt(j);
                                if (c instanceof Button) {
                                    Command cc = ((Button) c).getCommand();
                                    if (cc != null && cc.equals(b.getCommand())) {
                                        shouldAdd = false;
                                        break;
                                    }
                                }
                            }
                            if (shouldAdd) {
                                cnt.addComponent(b);
                            }
                        } else {
                            if (east instanceof Button) {
                                Command cc = ((Button) east).getCommand();
                                if (cc != null && cc.equals(b.getCommand())) {
                                    continue;
                                }
                            }

                            east.getParent().removeComponent(east);
                            Container buttons = new Container(new BoxLayout(BoxLayout.X_AXIS));
                            buttons.addComponent(east);
                            buttons.addComponent(b);
                            getTitleAreaContainer().addComponent(BorderLayout.EAST, buttons);
                        }
                    }
                }

            }

        }
        initTitleBarStatus();
    }

    void installLeftCommands() {
        if (leftCommands != null) {
            for (int i = 0; i < leftCommands.size(); i++) {
                Command leftCommand = (Command) leftCommands.get(leftCommands.size() - 1 - i);
                String uiid = (String) leftCommand.getClientProperty("uiid");
                String landscapeUiid = (String) leftCommand.getClientProperty("luiid");
                if (uiid == null) {
                    uiid = "TitleCommand";
                    if (landscapeUiid == null && UIManager.getInstance().isThemeConstant("landscapeTitleUiidBool", false)) {
                        landscapeUiid = uiid + "Landscape";
                    }
                }
                int txtPosition = Component.RIGHT;
                Integer pos = (Integer) leftCommand.getClientProperty("textPosition");
                if (pos != null) {
                    txtPosition = pos.intValue();
                }

                Layout l = getTitleAreaContainer().getLayout();
                if (l instanceof BorderLayout) {
                    Button b = new Button(leftCommand);
                    titleCommandButtonCreated(leftCommand, b);
                    b.setUIID(uiid, landscapeUiid);
                    b.putClientProperty("TitleCommand", Boolean.TRUE);
                    b.setTextPosition(txtPosition);

                    BorderLayout bl = (BorderLayout) l;
                    Component west = bl.getWest();
                    if (west == null) {
                        getTitleAreaContainer().addComponent(BorderLayout.WEST, b);
                    } else {
                        if (west instanceof Container) {
                            Container cnt = (Container) west;
                            //check if this command is already added
                            boolean shouldAdd = true;
                            for (int j = 0; j < cnt.getComponentCount(); j++) {
                                Component c = cnt.getComponentAt(j);
                                if (c instanceof Button) {
                                    Command cc = ((Button) c).getCommand();
                                    if (cc != null && cc.equals(b.getCommand())) {
                                        shouldAdd = false;
                                        break;
                                    }
                                }
                            }
                            if (shouldAdd) {
                                cnt.addComponent(b);
                            }
                        } else {
                            if (west instanceof Button) {
                                Command cc = ((Button) west).getCommand();
                                if (cc != null && cc.equals(b.getCommand())) {
                                    continue;
                                }
                            }

                            west.getParent().removeComponent(west);
                            Container buttons = new Container(new BoxLayout(BoxLayout.X_AXIS));
                            buttons.addComponent(west);
                            buttons.addComponent(b);
                            getTitleAreaContainer().addComponent(BorderLayout.WEST, buttons);
                        }
                    }
                }

            }

        }
        initTitleBarStatus();
    }


    /// {@inheritDoc}
    @Override
    public void addCommand(Command cmd) {
        if (cmd.getClientProperty("TitleCommand") != null) {
            if (cmd.getClientProperty("Left") != null) {
                if (leftCommands == null) {
                    leftCommands = new java.util.ArrayList();
                }
                leftCommands.add(0, cmd);
            } else {
                if (rightCommands == null) {
                    rightCommands = new java.util.ArrayList();
                }
                rightCommands.add(0, cmd);
            }
            addOpenButton(cmd, false);
            installRightCommands();
            installLeftCommands();
            return;
        }
        super.addCommand(cmd);
        if (parent instanceof Dialog) {
            return;
        }
        addOpenButton(cmd, false);
    }

    /// {@inheritDoc}
    @Override
    public void setBackCommand(Command backCommand) {
        super.setBackCommand(backCommand);
        if (parent instanceof Dialog) {
            return;
        }
        addOpenButton(null, false);
        installRightCommands();
        installLeftCommands();
        if (getBackCommand() != null
                && getCommandCount() > 0
                && !UIManager.getInstance().isThemeConstant("hideBackCommandBool", false)
                && !getCommands().contains(getBackCommand())) {
            getCommands().insertElementAt(getBackCommand(), 0);
        }
    }

    @Override
    public int getCommandBehavior() {
        return Display.COMMAND_BEHAVIOR_SIDE_NAVIGATION;
    }

    /// {@inheritDoc}
    @Override
    protected void addCommand(Command cmd, int index) {
        if (cmd.getClientProperty("TitleCommand") != null) {
            if (cmd.getClientProperty("Left") != null) {
                if (leftCommands == null) {
                    leftCommands = new java.util.ArrayList();
                }
                leftCommands.add(0, cmd);
            } else {
                if (rightCommands == null) {
                    rightCommands = new java.util.ArrayList();
                }
                rightCommands.add(0, cmd);
            }
            addOpenButton(cmd, false);
            installRightCommands();
            installLeftCommands();
            return;
        }
        super.addCommand(cmd, index);
        if (parent instanceof Dialog) {
            return;
        }
        addOpenButton(cmd, false);
        if (getBackCommand() != null
                && getCommandCount() > 0
                && !UIManager.getInstance().isThemeConstant("hideBackCommandBool", false)) {
            getCommands().remove(getBackCommand());
            getCommands().insertElementAt(getBackCommand(), getCommandCount());
        }
    }

    private void removeCommandComponent(Container cnt, Command cmd) {
        int count = cnt.getComponentCount();
        for (int iter = 0; iter < count; iter++) {
            Component c = cnt.getComponentAt(iter);
            if (c instanceof Container) {
                removeCommandComponent((Container) c, cmd);
                continue;
            }
            if (c instanceof Button && ((Button) c).getCommand() == cmd) { //NOPMD CompareObjectsWithEquals
                Container cc = c.getParent();
                if (cc != null) {
                    cc.removeComponent(c);
                }
                return;
            }
        }
    }

    /// {@inheritDoc}
    @Override
    protected void removeCommand(Command cmd) {
        super.removeCommand(cmd);
        if (parent instanceof Dialog) {
            return;
        }
        if (cmd.getClientProperty("TitleCommand") != null && parent != null) {
            removeCommandComponent(getTitleAreaContainer(), cmd);
        }
        if (rightCommands != null) {
            rightCommands.remove(cmd);
        }
        if (leftCommands != null) {
            leftCommands.remove(cmd);
        }
        if (getCommandCount() == 0) {
            if (getTitleComponent() != null && getTitleComponent().getParent() != null) {
                getTitleComponent().getParent().removeAll();
            }
            if (getTitleAreaContainer() != null) {
                getTitleAreaContainer().removeAll();
                getTitleAreaContainer().addComponent(BorderLayout.CENTER, getTitleComponent());
            }
        }
        installRightCommands();
        installLeftCommands();
    }

    @Override
    public void keyReleased(int keyCode) {
        if (keyCode == leftSK) {
            if (getCommandCount() == 0) {
                return;
            }
            if (parent.getCommandCount() == 1) {
                if (parent.getCommand(0) == parent.getBackCommand()) { //NOPMD CompareObjectsWithEquals
                    return;
                }
            }

            boolean[] hasSideMenus = new boolean[2];

            for (int iter = 0; iter < getCommandCount(); iter++) {
                Command c = getCommand(iter);
                String p = (String) c.getClientProperty(COMMAND_PLACEMENT_KEY);
                if (p == null) {
                    //has left menu
                    hasSideMenus[0] = true;
                } else if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(p)) {
                    //has right menu
                    hasSideMenus[1] = true;
                }
            }

            if (hasSideMenus[0]) {
                openMenu(null);
            } else if (hasSideMenus[1]) {
                openMenu(COMMAND_PLACEMENT_VALUE_RIGHT);
            }
        }
        super.keyReleased(keyCode);
    }

    /// Closes the menu if it is currently open
    public void closeMenu() {
        if (Toolbar.isOnTopSideMenu() && Display.getInstance().getCurrent().getToolbar() != null && Display.getInstance().getCommandBehavior() != Display.COMMAND_BEHAVIOR_SIDE_NAVIGATION) {
            Display.getInstance().getCurrent().getToolbar().closeSideMenu();
            return;
        }
        if (transitionRunning) {
            return;
        }
        if (Display.getInstance().getCurrent() == menu) { //NOPMD CompareObjectsWithEquals
            parent.showBack();
        }
    }

    /// Opens the menu if it is currently closed
    public void openMenu(String direction) {
        openMenu(direction, -1, getUIManager().getThemeConstant("sideMenuAnimSpeedInt", 300), true);
    }

    /// Opens the menu if it is currently closed
    void openMenu(String direction, int time, int dest, boolean transition) {
        if (Display.getInstance().getCurrent() == parent) { //NOPMD CompareObjectsWithEquals
            menu = createMenu(direction);
            //replace transtions to perform the Form shift
            out = parent.getTransitionOutAnimator();
            in = parent.getTransitionInAnimator();
            parent.setTransitionInAnimator(new SideMenuBar.MenuTransition(getUIManager().getThemeConstant("sideMenuAnimSpeedInt", 300), false, -1, direction));
            if (transition) {
                parent.setTransitionOutAnimator(new SideMenuBar.MenuTransition(dest, true, time, direction));
                menu.show();
            } else {
                parent.setTransitionOutAnimator(new SideMenuBar.MenuTransition(0, true, dest, direction));
                menu.show();
                parent.setTransitionOutAnimator(new SideMenuBar.MenuTransition(dest, true, time, direction));
            }
        }
    }

    /// Returns true if the Menu is currently open
    ///
    /// #### Returns
    ///
    /// true if menu open
    ///
    /// #### Deprecated
    ///
    /// this code references functionality that is no longer supported and currently always returns false
    public boolean isMenuOpen() {
        return Display.getInstance().getCurrent() == menu; //NOPMD CompareObjectsWithEquals
    }

    private void addOpenButton(Command cmd, boolean checkCommands) {
        // might be reached for a dialog
        if (openButton == null) {
            return;
        }
        if (parent != null && getCommandCount() > 0 && openButton.getParent() == null) {
            Container titleArea = getTitleAreaContainer();
            titleArea.removeAll();
            String placement = null;
            if (cmd != null) {
                placement = (String) cmd.getClientProperty(COMMAND_PLACEMENT_KEY);
            }
            if (checkCommands) {
                for (int iter = 0; iter < getCommandCount(); iter++) {
                    Command c = getCommand(iter);
                    String p = (String) c.getClientProperty(COMMAND_PLACEMENT_KEY);
                    if (p != null) {
                        placement = p;
                        break;
                    }
                }
            }

            if (placement == null && !parent.getUIManager().isThemeConstant("hideLeftSideMenuBool", false)) {
                if (parent.getUIManager().isThemeConstant("menuButtonTopBool", false)) {
                    titleArea.addComponent(BorderLayout.WEST, BorderLayout.north(openButton));
                } else {
                    if (parent.getUIManager().isThemeConstant("menuButtonBottomBool", false)) {
                        titleArea.addComponent(BorderLayout.WEST, BorderLayout.south(openButton));
                    } else {
                        titleArea.addComponent(BorderLayout.WEST, openButton);
                    }
                }
            }
            Component l = getTitleComponent();
            if (l.getParent() != null) {
                l.getParent().removeComponent(l);
            }
            titleArea.addComponent(BorderLayout.CENTER, l);
            installRightCommands();
            installLeftCommands();
            if (parent.getToolbar() != null) {
                if (parent.getToolbar().isTitleCentered()) {
                    ((BorderLayout) titleArea.getLayout()).setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE);
                } else {
                    ((BorderLayout) titleArea.getLayout()).setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_SCALE);
                }
            } else {
                if (parent.getUIManager().isThemeConstant("leftAlignSideMenuBool", false)) {
                    ((BorderLayout) titleArea.getLayout()).setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_SCALE);
                } else {
                    ((BorderLayout) titleArea.getLayout()).setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE);
                }
            }
            // Defensive: when this form is shown immediately after a side-menu
            // close (issue #4895), the title area can have been laid out
            // before the openButton was attached. Mark the openButton for a
            // fresh preferred-size calc and queue a relayout for the next
            // paint so the hamburger isn't rendered at width 0.
            openButton.setShouldCalcPreferredSize(true);
            titleArea.revalidateLater();
        }
        if (cmd != null) {
            String placement = (String) cmd.getClientProperty(COMMAND_PLACEMENT_KEY);
            if (placement != null) {
                validateCommandPlacement(placement);
            }
        } else {
            if (checkCommands) {
                for (int iter = 0; iter < getCommandCount(); iter++) {
                    Command c = getCommand(iter);
                    String placement = (String) c.getClientProperty(COMMAND_PLACEMENT_KEY);
                    if (placement != null) {
                        validateCommandPlacement(placement);
                    }
                }
            }
        }
        initTitleBarStatus();
    }

    private void validateCommandPlacement(String placement) {
        if (COMMAND_PLACEMENT_VALUE_TOP.equals(placement)) {
            ((BorderLayout) getTitleAreaContainer().getLayout()).setCenterBehavior(BorderLayout.CENTER_BEHAVIOR_SCALE);
            if (!(getTitleComponent() instanceof Button)) {
                Button b = new Button(parent.getTitle());
                b.setUIID("Title");
                parent.setTitleComponent(b);
                b.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        openMenu(COMMAND_PLACEMENT_VALUE_TOP);
                    }
                });
            }
            return;
        }
        if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
            if (rightSideButton != null && rightSideButton.getParent() != null) {
                return;
            }
            rightSideButton = new Button();
            rightSideButton.setUIID("MenuButtonRight");
            rightSideButton.setAccessibilityText(UIManager.getInstance().localize("Menu", "Menu"));
            UIManager uim = parent.getUIManager();
            Image i = uim.getThemeImageConstant("rightSideMenuImage");
            if (i != null) {
                rightSideButton.setIcon(i);
            } else {
                FontImage.setMaterialIcon(rightSideButton, FontImage.MATERIAL_MENU);
            }
            Image p = uim.getThemeImageConstant("rightSideMenuPressImage");
            if (p != null) {
                rightSideButton.setPressedIcon(p);
            }
            rightSideButton.addActionListener(new ActionListener() {

                @Override
                public void actionPerformed(ActionEvent evt) {
                    openMenu(COMMAND_PLACEMENT_VALUE_RIGHT);
                }
            });
            Container ta = getTitleAreaContainer();
            ta.addComponent(BorderLayout.EAST, rightSideButton);
            ta.revalidate();
        }
    }

    private void clean() {
        if (out != null) {
            parent.setTransitionOutAnimator(out);
        }
        if (in != null) {
            parent.setTransitionInAnimator(in);
        }
        out = null;
        in = null;
    }

    private void setMenuGlassPane(Form m, final String placement) {
        boolean isRTLValue = m.isRTL();
        if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
            isRTLValue = !isRTLValue;
        }
        final boolean isRTL = isRTLValue;
        final Image image = rightPanel.getStyle().getBgImage();
        UIManager uim = rightPanel.getUIManager();
        Image sh = uim.getThemeImageConstant("sideMenuShadowImage");
        if (sh == null) {
            sh = Resources.getSystemResource().getImage("sidemenu-shadow.png");
        }
        if (isRTL) {
            sh = sh.flipHorizontally(true);
        }
        final Image shadow = sh;

        if (m.getGlassPane() == null) {
            m.setGlassPane(new Painter() {
                Image img = image;

                @Override
                public void paint(Graphics g, Rectangle rect) {
                    if (img == null) {
                        // will happen for areMutableImagesFast returning false on iOS and Windows Phone
                        Component c = (Component) rightPanel.getClientProperty("$parent");

                        // not sure what is happening here
                        if (c == null) {
                            return;
                        }
                        boolean b = c.isVisible();
                        c.setVisible(true);
                        if (isRTL) {
                            int x = Math.max(draggedX, rightPanel.getWidth()) - c.getWidth();
                            g.translate(x, 0);
                            Container.sidemenuBarTranslation = x;
                            if (shadow != null) {
                                g.tileImage(shadow, x + c.getWidth() - shadow.getWidth(), 0, shadow.getWidth(), rightPanel.getHeight());
                            }
                            c.paintComponent(g, true);
                            Container.sidemenuBarTranslation = 0;
                            g.translate(-x, 0);
                        } else {
                            int x = Math.min(draggedX, rightPanel.getX());
                            g.translate(x, 0);
                            Container.sidemenuBarTranslation = x;
                            if (shadow != null) {
                                g.tileImage(shadow, x - shadow.getWidth(), 0, shadow.getWidth(), rightPanel.getHeight());
                            }
                            c.paintComponent(g, true);
                            Container.sidemenuBarTranslation = 0;
                            g.translate(-x, 0);
                        }
                        c.setVisible(b);
                    } else {
                        if (Display.getInstance().areMutableImagesFast()) {
                            if (img.getHeight() != Display.getInstance().getDisplayHeight()) {
                                img = updateRightPanelBgImage(placement, parent);
                            }
                        }
                        if (isRTL) {
                            int x = Math.max(draggedX, rightPanel.getWidth()) - img.getWidth();
                            if (shadow != null) {
                                g.tileImage(shadow, x + img.getWidth() - shadow.getWidth(), 0, shadow.getWidth(), rightPanel.getHeight());
                            }
                            g.drawImage(img, x, 0);
                        } else {
                            int x = Math.min(draggedX, rightPanel.getX());
                            if (shadow != null) {
                                g.tileImage(shadow, x - shadow.getWidth(), 0, shadow.getWidth(), rightPanel.getHeight());
                            }
                            g.drawImage(img, x, 0);
                        }
                    }
                }
            });
        }

    }

    /// Creates the side navigation component with the Commands
    ///
    /// #### Parameters
    ///
    /// - `commands`: the Command objects
    ///
    /// #### Returns
    ///
    /// the Component to display on the navigation
    protected Container createSideNavigationComponent(Vector commands) {
        return createSideNavigationComponent(commands, null);
    }

    /// Creates the side navigation component with the Commands
    ///
    /// #### Parameters
    ///
    /// - `commands`: the Command objects
    ///
    /// #### Returns
    ///
    /// the Component to display on the navigation
    protected Container createSideNavigationComponent(Vector commands, String placement) {
        return createSideNavigationPanel(commands, placement);
    }

    /// Creates an empty side navigation panel.
    protected Container constructSideNavigationComponent() {
        return constructSideNavigationPanel();
    }

    Container constructSideNavigationPanel() {
        Container menu = new SideNavigationPanel();
        menu.setUIID("SideNavigationPanel");
        Rectangle safeRect = new Rectangle();
        Display.getInstance().getDisplaySafeArea(safeRect);
        int paddingTop = menu.getStyle().getPaddingTop();
        if (paddingTop < safeRect.getY()) {
            menu.getStyle().setPaddingUnitTop(Style.UNIT_TYPE_PIXELS);
            menu.getStyle().setPaddingTop(safeRect.getY() + paddingTop);
        }
        menu.setScrollableY(true);
        menu.setScrollVisible(getUIManager().isThemeConstant("sideMenuScrollVisibleBool", false));
        return menu;
    }

    /// The side menu's panel. Its top padding makes room for the status bar, and padding is
    /// inside the panel, so entries scrolled up were drawn through it, over the clock and the
    /// battery. They are clipped below the status bar instead, as a native list is.
    static final class SideNavigationPanel extends Container {
        private final Rectangle safeArea = new Rectangle();

        SideNavigationPanel() {
            super(new BoxLayout(BoxLayout.Y_AXIS));
        }

        @Override
        public void paint(Graphics g) {
            Display.getInstance().getDisplaySafeArea(safeArea);
            // the panel's top on screen; getAbsoluteY() would take its own scroll off as well
            Container parent = getParent();
            int band = safeArea.getY() - getY() - (parent == null ? 0 : parent.getAbsoluteY());
            if (band <= 0 || getScrollY() <= 0) {
                super.paint(g);
                return;
            }
            int clipX = g.getClipX();
            int clipY = g.getClipY();
            int clipW = g.getClipWidth();
            int clipH = g.getClipHeight();
            // paint() is called translated by the scroll, so the panel's top edge is at
            // getY() + getScrollY() here
            g.clipRect(getX() + getScrollX(), getY() + getScrollY() + band, getWidth(),
                    Math.max(0, getHeight() - band));
            super.paint(g);
            g.setClip(clipX, clipY, clipW, clipH);
        }
    }

    Container constructRightSideNavigationPanel() {
        Container menu = new Container(new BoxLayout(BoxLayout.Y_AXIS));
        menu.setUIID("RightSideNavigationPanel");
        menu.setScrollableY(true);
        menu.setScrollVisible(getUIManager().isThemeConstant("rightSideMenuScrollVisibleBool", false));
        return menu;
    }

    Container createSideNavigationPanel(Vector commands, String placement) {
        Container menu = constructSideNavigationComponent();
        if (getUIManager().isThemeConstant("paintsTitleBarBool", false)) {
            Container bar = new Container();
            bar.setUIID("StatusBarSideMenu");
            addComponentToSideMenu(menu, bar);
        }
        if (!getUIManager().isThemeConstant("sideMenuTensileDragBool", true)) {
            menu.setTensileDragEnabled(false);
        }

        for (int iter = commands.size() - 1; iter > -1; iter--) {
            Command c = (Command) commands.elementAt(iter);
            if (!Objects.equals(c.getClientProperty(COMMAND_PLACEMENT_KEY), placement)) {
                continue;
            }
            Component cmp = (Component) c.getClientProperty(COMMAND_SIDE_COMPONENT);
            if (cmp != null) {
                if (cmp.getParent() != null) {
                    cmp.getParent().removeAll();
                }
                if (c.getClientProperty(COMMAND_ACTIONABLE) != null && c.getClientProperty(COMMAND_ACTIONABLE).equals(Boolean.TRUE)) {
                    Container cnt = new Container(new BorderLayout());
                    cnt.addComponent(BorderLayout.CENTER, cmp);
                    Button btn = createTouchCommandButton(c);
                    btn.setParent(cnt);
                    cnt.setLeadComponent(btn);
                    addComponentToSideMenu(menu, cnt);
                } else {
                    addComponentToSideMenu(menu, cmp);
                }
                initTitleBarStatus();
            } else {
                // special case: hide back button that doesn't have text, icon or a side component entry
                if (parent.getBackCommand() == c && (c.getCommandName() == null || c.getCommandName().length() == 0) && //NOPMD CompareObjectsWithEquals
                        c.getIcon() == null) {
                    continue;
                }
                addComponentToSideMenu(menu, createTouchCommandButton(c));
            }
        }
        boolean isRTLValue = isRTL();
        if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
            isRTLValue = !isRTLValue;
        }
        UIManager uim = menu.getUIManager();
        boolean shadowEnabled = uim.isThemeConstant("sideMenuShadowBool", true);
        Image sh = uim.getThemeImageConstant("sideMenuShadowImage");
        if (sh == null && shadowEnabled) {
            sh = Resources.getSystemResource().getImage("sidemenu-shadow.png");
        }
        if (isRTLValue && sh != null) {
            sh = sh.flipHorizontally(true);
        }
        final Image shadow = sh;

        if (shadow == null) {
            return menu;
        } else {
            Container main = new Container(new LayeredLayout());
            Label shadowLabel = new Label();
            shadowLabel.getStyle().setBackgroundType(Style.BACKGROUND_IMAGE_TILE_VERTICAL_ALIGN_CENTER);
            shadowLabel.getStyle().setBgImage(shadow);
            shadowLabel.getStyle().setPadding(0, 0, 0, 0);
            shadowLabel.getStyle().setMargin(0, 0, 0, 0);
            shadowLabel.getStyle().setBgTransparency(0);
            Container c = new Container(new BorderLayout());
            if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
                shadowLabel.setPreferredW(shadow.getWidth());
                c.addComponent(BorderLayout.WEST, shadowLabel);
                shadowLabel.getStyle().setBgImage(shadow.rotate180Degrees(true));
            } else if (!COMMAND_PLACEMENT_VALUE_TOP.equals(placement)) {
                shadowLabel.setPreferredW(shadow.getWidth());
                c.addComponent(BorderLayout.EAST, shadowLabel);
            }

            main.addComponent(menu);
            main.addComponent(c);
            return main;
        }
    }

    /// This method responsible to add a Component to the side navigation panel.
    ///
    /// #### Parameters
    ///
    /// - `menu`: @param menu the Menu Container that was created in the
    /// constructSideNavigationComponent() method
    ///
    /// - `cmp`: the Component to add to the side menu
    protected void addComponentToSideMenu(Container menu, Component cmp) {
        addComponentToSideMenuImpl(menu, cmp);
    }

    void addComponentToSideMenuImpl(Container menu, Component cmp) {
        menu.addComponent(cmp);
    }

    /// Called for each title bar button this side menu creates, whenever the title
    /// area is rebuilt; the Toolbar applies its accessibility fallbacks here.
    void titleCommandButtonCreated(Command c, Button b) {
    }

    /// {@inheritDoc}
    @Override
    protected Button createTouchCommandButton(final Command c) {

        SideMenuBar.CommandWrapper wrapper = new SideMenuBar.CommandWrapper(c);
        Button b = super.createTouchCommandButton(wrapper);
        if (c.getIcon() == null) {
            b.setIcon(null);
        }
        b.setText(c.getCommandName());
        b.setTextPosition(Label.RIGHT);
        String uiid = (String) c.getClientProperty("uiid");
        String landscapeUiid = (String) c.getClientProperty("luiid");
        if (uiid != null) {
            b.setUIID(uiid, landscapeUiid);
        } else {
            b.setUIID("SideCommand", landscapeUiid);
        }
        return b;
    }

    private Form createMenu(final String placement) {
        final Form m = new Form() {
            private boolean pressedInRightPanel;
            private boolean manualMotionLock;

            @Override
            protected boolean shouldSendPointerReleaseToOtherForm() {
                return true;
            }

            @Override
            void actionCommandImpl(Command cmd, ActionEvent ev) {
                if (cmd instanceof SideMenuBar.CommandWrapper) {
                    cmd = ((SideMenuBar.CommandWrapper) cmd).cmd;
                    ev = new ActionEvent(cmd, ActionEvent.Type.Command);
                }
                final Command c = cmd;
                final ActionEvent e = ev;

                Display.getInstance().scheduleBackgroundTask(new Runnable() {

                    @Override
                    public void run() {
                        Display.getInstance().invokeAndBlock(new Runnable() {

                            @Override
                            public void run() {
                                while (Display.getInstance().getCurrent() != parent) { //NOPMD CompareObjectsWithEquals
                                    try {
                                        Thread.sleep(40);
                                    } catch (InterruptedException ex) {
                                        Thread.currentThread().interrupt();
                                        return;
                                    }
                                }
                            }
                        });

                        Display.getInstance().callSerially(new Runnable() {

                            @Override
                            public void run() {
                                parent.actionCommandImpl(c, e);
                            }
                        });
                    }
                });

            }

            @Override
            protected void sizeChanged(int w, int h) {
                Style formStyle = getStyle();
                int width = w - (formStyle.getHorizontalMargins());

                parent.sizeChangedInternal(w, h);
                //if the size changed event came from a keyboard open/close don't
                //close the menu
                if (getWidth() != width) {
                    closeMenu();
                }
                super.sizeChanged(w, h);
            }

            @Override
            public void pointerPressed(int x, int y) {
                if (manualMotionLock) {
                    return;
                }
                super.pointerPressed(x, y);
                if (rightPanel.contains(x, y)) {
                    pressedInRightPanel = true;
                }
            }

            @Override
            public void pointerDragged(int[] x, int[] y) {
                if (manualMotionLock) {
                    return;
                }
                if (!transitionRunning && pressedInRightPanel) {
                    dragActivated = true;
                    pressedInRightPanel = false;
                }
                if (dragActivated) {
                    setMenuGlassPane(menu, placement);
                    draggedX = x[0];
                    repaint();
                    return;
                }
                super.pointerDragged(x, y);
            }

            @Override
            public void pointerReleased(int x, int y) {
                if (manualMotionLock) {
                    return;
                }
                super.pointerReleased(x, y);
                boolean isRTLValue = isRTL();
                if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
                    isRTLValue = !isRTLValue;
                }
                int displayWidth = Display.getInstance().getDisplayWidth();
                if (isRTLValue) {
                    if (!transitionRunning && dragActivated && x < (displayWidth - rightPanel.getWidth()) / 2) {
                        final Motion motion = Motion.createEaseInOutMotion(draggedX, rightPanel.getWidth(), 200);
                        motion.start();
                        registerAnimated(new Animation() {
                            @Override
                            public boolean animate() {
                                draggedX = motion.getValue();
                                if (motion.isFinished()) {
                                    dragActivated = false;
                                    Display.getInstance().getCurrent().setGlassPane(null);
                                    deregisterAnimated(this);
                                }
                                return true;
                            }

                            @Override
                            public void paint(Graphics g) {
                                repaint();
                            }
                        });
                        return;
                    }
                } else {
                    if (!transitionRunning && dragActivated && x > (displayWidth - rightPanel.getWidth()) / 2) {
                        final Motion motion = Motion.createEaseInOutMotion(draggedX, Display.getInstance().getDisplayWidth() - rightPanel.getWidth(), 200);
                        motion.start();
                        registerAnimated(new Animation() {
                            @Override
                            public boolean animate() {
                                draggedX = motion.getValue();
                                if (motion.isFinished()) {
                                    dragActivated = false;
                                    Display.getInstance().getCurrent().setGlassPane(null);
                                    deregisterAnimated(this);
                                }
                                return true;
                            }

                            @Override
                            public void paint(Graphics g) {
                                repaint();
                            }
                        });
                        return;
                    }
                }
                if (dragActivated || rightPanel.contains(x, y)) {
                    setMenuGlassPane(menu, placement);
                    draggedX = x;
                    int start = x;
                    int end = 0;
                    if (isRTLValue) {
                        end = getWidth();
                    }
                    final Motion motion = Motion.createEaseInOutMotion(start, end, getUIManager().getThemeConstant("sideMenuAnimSpeedInt", 300));
                    motion.start();
                    manualMotionLock = true;
                    sideSwipePotential = false;
                    rightSideSwipePotential = false;
                    topSwipePotential = false;
                    registerAnimated(new Animation() {

                        @Override
                        public boolean animate() {
                            draggedX = motion.getValue();
                            if (motion.isFinished()) {
                                dragActivated = false;
                            }
                            return true;
                        }

                        @Override
                        public void paint(Graphics g) {
                            repaint();
                            if (draggedX == motion.getDestinationValue() && motion.isFinished()) {
                                parent.setTransitionInAnimator(CommonTransitions.createEmpty());
                                parent.show();
                                deregisterAnimated(this);
                                Display.getInstance().callSerially(new Runnable() {

                                    @Override
                                    public void run() {
                                        clean();
                                    }
                                });
                            }

                        }
                    });
                }
            }

            @Override
            public void keyReleased(int keyCode) {
                if (keyCode == leftSK) {
                    if (transitionRunning) {
                        return;
                    }
                    closeMenu();
                    return;
                }
                super.keyReleased(keyCode);
            }

        };

        m.setScrollable(false);
        m.removeComponentFromForm(m.getTitleArea());
        m.putClientProperty("Menu", "true");
        m.setTransitionInAnimator(CommonTransitions.createEmpty());
        m.setTransitionOutAnimator(CommonTransitions.createEmpty());
        m.setBackCommand(new Command("") {

            @Override
            public void actionPerformed(ActionEvent evt) {
                if (transitionRunning) {
                    return;
                }
                closeMenu();
            }
        });
        m.setLayout(new BorderLayout());
        if (Display.getInstance().areMutableImagesFast()) {
            rightPanel = new Container(new BorderLayout());
        } else {
            rightPanel = new Container(new BorderLayout()) {
                @Override
                public void paintBackground(Graphics g) {
                }

                @Override
                public void paintBackgrounds(Graphics g) {
                }

                @Override
                public void paint(Graphics g) {
                    Component c = (Component) rightPanel.getClientProperty("$parent");

                    // not sure why its happening: https://code.google.com/p/codenameone/issues/detail?id=1072
                    if (c != null) {
                        boolean b = c.isVisible();
                        c.setVisible(true);
                        int x = getAbsoluteX();
                        g.translate(x, 0);
                        Container.sidemenuBarTranslation = x;
                        c.paintComponent(g, true);
                        Container.sidemenuBarTranslation = 0;
                        g.translate(-x, 0);
                        c.setVisible(b);
                    }
                }
            };
        }

        if (COMMAND_PLACEMENT_VALUE_TOP.equals(placement)) {
            int v = 0;
            if (Display.getInstance().isPortrait()) {
                if (Display.getInstance().isTablet()) {
                    v = getUIManager().getThemeConstant("topMenuSizeTabPortraitInt", -1);
                    if (v < 0) {
                        v = m.getHeight() * 2 / 3;
                    } else {
                        v = m.getHeight() / 100 * v;
                    }
                } else {
                    v = getUIManager().getThemeConstant("topMenuSizePortraitInt", -1);
                    if (v < 0) {
                        v = openButton.getHeight();
                    } else {
                        v = m.getHeight() / 100 * v;
                    }
                }
            } else {
                if (Display.getInstance().isTablet()) {
                    v = getUIManager().getThemeConstant("topMenuSizeTabLandscapeInt", -1);
                    if (v < 0) {
                        v = m.getHeight() * 3 / 4;
                    } else {
                        v = m.getWidth() / 100 * v;
                    }
                } else {
                    v = getUIManager().getThemeConstant("topMenuSizeLandscapeInt", -1);
                    if (v < 0) {
                        v = m.getHeight() * 4 / 10;
                    } else {
                        v = m.getHeight() / 100 * v;
                    }
                }
            }

            rightPanel.setPreferredH(v);
        } else {
            if (Display.getInstance().isPortrait()) {
                int v = 0;
                if (Display.getInstance().isTablet()) {
                    v = getUIManager().getThemeConstant("sideMenuSizeTabPortraitInt", -1);
                    if (v < 0) {
                        v = m.getWidth() * 2 / 3;
                    } else {
                        v = m.getWidth() / 100 * v;
                    }
                } else {
                    v = getUIManager().getThemeConstant("sideMenuSizePortraitInt", -1);
                    if (v < 0) {
                        if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
                            if (isRTL()) {
                                v = openButton.getWidth();
                            } else {
                                v = rightSideButton.getWidth();
                            }
                        } else {
                            v = openButton.getWidth();
                        }
                    } else {
                        v = m.getWidth() / 100 * v;
                    }
                }
                rightPanel.setPreferredW(v);
            } else {
                int v = 0;
                if (Display.getInstance().isTablet()) {
                    v = getUIManager().getThemeConstant("sideMenuSizeTabLandscapeInt", -1);
                    if (v < 0) {
                        v = m.getWidth() * 3 / 4;
                    } else {
                        v = m.getWidth() / 100 * v;
                    }
                } else {
                    v = getUIManager().getThemeConstant("sideMenuSizeLandscapeInt", -1);
                    if (v < 0) {
                        v = m.getWidth() * 4 / 10;
                    } else {
                        v = m.getWidth() / 100 * v;
                    }
                }
                rightPanel.setPreferredW(v);
            }
        }
        if (sidePanel != null) {
            sidePanel.removeAll();
            sidePanel = null;
        }
        sidePanel = createSideNavigationComponent(getCommands(), placement);
        if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
            m.addComponent(BorderLayout.WEST, rightPanel);
            m.addComponent(BorderLayout.CENTER, sidePanel);
        } else {
            if (COMMAND_PLACEMENT_VALUE_TOP.equals(placement)) {
                m.addComponent(BorderLayout.NORTH, rightPanel);
                m.addComponent(BorderLayout.CENTER, sidePanel);
                Button button = new Button(" ");
                button.setUIID("Container");
                button.setPreferredH(Display.getInstance().getDisplayHeight() / 10);
                m.addComponent(BorderLayout.SOUTH, button);
                button.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent evt) {
                        closeMenu();
                    }
                });
            } else {
                m.addComponent(BorderLayout.EAST, rightPanel);
                m.addComponent(BorderLayout.CENTER, sidePanel);
            }
        }
        m.putClientProperty("cn1$sideMenuParent", this);
        return m;
    }

    Image updateRightPanelBgImage(String placement, Component c) {
        Image img = rightPanel.getStyle().getBgImage();
        if (img != null && img.getHeight() == Display.getInstance().getDisplayHeight()) {
            return img;
        }
        boolean v = c.isVisible();
        c.setVisible(true);
        Image buffer = ImageFactory.createImage(this, Display.getInstance().getDisplayWidth(), Display.getInstance().getDisplayHeight(), 0);
        Graphics g = buffer.getGraphics();
        c.paintComponent(g);
        rightPanel.getStyle().setBgImage(buffer);
        c.setVisible(v);
        return buffer;
    }

    Command unwrapCommand(Command cmd) {
        if (cmd instanceof CommandWrapper) {
            return ((CommandWrapper) cmd).cmd;
        }
        return cmd;
    }

    Command wrapCommand(Command cmd) {
        return new CommandWrapper(cmd);
    }

    /// Returns the Parent Form of this menu
    ///
    /// #### Returns
    ///
    /// Form Object
    @Override
    public Form getParentForm() {
        return parent;
    }

    class MenuTransition extends Transition {

        private final int speed;
        private final boolean fwd;
        private final int dest;
        private final String placement;
        private Motion motion;
        private int position;
        private Image buffer;
        private Image shadow;
        private boolean isRTL;

        public MenuTransition(int speed, boolean fwd, int dest, String placement) {
            this.speed = speed;
            this.fwd = fwd;
            this.dest = dest;
            this.placement = placement;
        }

        @Override
        public void initTransition() {
            super.initTransition();
            if (COMMAND_PLACEMENT_VALUE_TOP.equals(placement)) {
                if (Display.getInstance().areMutableImagesFast()) {
                    if (fwd) {
                        buffer = updateRightPanelBgImage(placement, getSource());
                        if (dest > -1) {
                            motion = Motion.createEaseInOutMotion(0, dest, speed);
                        } else {
                            motion = Motion.createEaseInOutMotion(0, buffer.getHeight() - rightPanel.getHeight(), speed);
                        }
                    } else {
                        buffer = updateRightPanelBgImage(placement, getDestination());
                        if (dest > -1) {
                            motion = Motion.createEaseInOutMotion(dest, 0, speed);
                        } else {
                            motion = Motion.createEaseInOutMotion(buffer.getHeight() - rightPanel.getHeight(), 0, speed);
                        }
                    }
                    rightPanel.getStyle().setBackgroundType(Style.BACKGROUND_IMAGE_ALIGNED_TOP);
                } else {
                    if (fwd) {
                        motion = Motion.createEaseInOutMotion(0, Display.getInstance().getDisplayHeight() - rightPanel.getHeight(), speed);
                        rightPanel.putClientProperty("$parent", getSource());
                    } else {
                        motion = Motion.createEaseInOutMotion(Display.getInstance().getDisplayHeight() - rightPanel.getHeight(), 0, speed);
                        rightPanel.putClientProperty("$parent", getDestination());
                    }
                }
            } else {
                isRTL = (getSource().getUIManager().getLookAndFeel().isRTL());
                if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
                    isRTL = !isRTL;
                }
                if (Display.getInstance().areMutableImagesFast()) {
                    if (fwd) {
                        buffer = updateRightPanelBgImage(placement, getSource());
                        if (dest > -1) {
                            motion = Motion.createEaseInOutMotion(0, dest, speed);
                        } else {
                            motion = Motion.createEaseInOutMotion(0, buffer.getWidth() - rightPanel.getWidth(), speed);
                        }
                    } else {
                        buffer = updateRightPanelBgImage(placement, getDestination());
                        if (dest > -1) {
                            motion = Motion.createEaseInOutMotion(dest, 0, speed);
                        } else {
                            motion = Motion.createEaseInOutMotion(buffer.getWidth() - rightPanel.getWidth(), 0, speed);
                        }
                    }
                    if (isRTL) {
                        rightPanel.getStyle().setBackgroundType(Style.BACKGROUND_IMAGE_ALIGNED_TOP_RIGHT);
                    } else {
                        rightPanel.getStyle().setBackgroundType(Style.BACKGROUND_IMAGE_ALIGNED_TOP_LEFT);
                    }
                    rightPanel.getStyle().setBgImage(buffer);
                } else {
                    if (fwd) {
                        motion = Motion.createEaseInOutMotion(0, Display.getInstance().getDisplayWidth() - rightPanel.getWidth(), speed);
                        rightPanel.putClientProperty("$parent", getSource());
                    } else {
                        motion = Motion.createEaseInOutMotion(Display.getInstance().getDisplayWidth() - rightPanel.getWidth(), 0, speed);
                        rightPanel.putClientProperty("$parent", getDestination());
                    }
                }
            }
            boolean shadowEnabled = getUIManager().isThemeConstant("sideMenuShadowBool", true);

            shadow = getUIManager().getThemeImageConstant("sideMenuShadowImage");
            if (shadow == null && shadowEnabled) {
                shadow = Resources.getSystemResource().getImage("sidemenu-shadow.png");
            }
            boolean isRTLValue = isRTL();
            if (COMMAND_PLACEMENT_VALUE_RIGHT.equals(placement)) {
                isRTLValue = !isRTLValue;
            }
            if (isRTLValue) {
                if (shadow != null) {
                    shadow = shadow.flipHorizontally(true);
                }
            }

            motion.start();
        }

        @Override
        public boolean animate() {
            if (motion != null) {
                position = motion.getValue();
                transitionRunning = !motion.isFinished();
                return transitionRunning;
            }
            transitionRunning = false;
            return false;
        }

        @Override
        public void cleanup() {
            transitionRunning = false;
            clean();
        }

        @Override
        public void paint(Graphics g) {
            if (Display.getInstance().areMutableImagesFast()) {
                // workaround for Android issue where the VKB breaks on screen size change
                if (buffer == null || buffer.getHeight() != Display.getInstance().getDisplayHeight()) {
                    if (fwd) {
                        buffer = updateRightPanelBgImage(placement, getSource());
                    } else {
                        buffer = updateRightPanelBgImage(placement, getDestination());
                    }
                }
            }
            Component src = getSource();
            Component dest = getDestination();
            if (COMMAND_PLACEMENT_VALUE_TOP.equals(placement)) {
                if (Display.getInstance().areMutableImagesFast()) {
                    if (fwd) {
                        dest.paintComponent(g, true);
                        g.drawImage(buffer, 0, position);
                    } else {
                        src.paintComponent(g, true);
                        g.drawImage(buffer, 0, position);
                    }
                } else {
                    if (fwd) {
                        dest.paintComponent(g, true);
                        g.translate(0, position);
                        src.paintComponent(g, true);
                        g.translate(0, -position);
                    } else {
                        src.paintComponent(g, true);
                        g.translate(0, position);
                        dest.paintComponent(g, true);
                        g.translate(-position, 0);
                    }
                }
                return;
            }
            if (isRTL) {
                position = position * -1;
            }
            if (Display.getInstance().areMutableImagesFast()) {
                if (fwd) {
                    dest.paintComponent(g, true);
                    if (shadow != null) {
                        g.tileImage(shadow, position - shadow.getWidth(), 0, shadow.getWidth(), src.getHeight());
                    }
                    g.drawImage(buffer, position, 0);
                } else {
                    src.paintComponent(g, true);
                    if (shadow != null) {
                        g.tileImage(shadow, position - shadow.getWidth(), 0, shadow.getWidth(), src.getHeight());
                    }
                    g.drawImage(buffer, position, 0);
                }
            } else {
                if (fwd) {
                    dest.paintComponent(g, true);
                    g.translate(position, 0);
                    Container.sidemenuBarTranslation = position;
                    if (shadow != null) {
                        g.tileImage(shadow, position - shadow.getWidth(), 0, shadow.getWidth(), src.getHeight());
                    }
                    src.paintComponent(g, true);
                    Container.sidemenuBarTranslation = 0;
                    g.translate(-position, 0);
                } else {
                    src.paintComponent(g, true);
                    g.translate(position, 0);
                    Container.sidemenuBarTranslation = position;
                    if (shadow != null) {
                        g.tileImage(shadow, position - shadow.getWidth(), 0, shadow.getWidth(), src.getHeight());
                    }
                    dest.paintComponent(g, true);
                    Container.sidemenuBarTranslation = 0;
                    g.translate(-position, 0);
                }
            }
        }
    }

    class CommandWrapper extends Command {

        Command cmd;

        public CommandWrapper(Command cmd) {
            super(cmd.getCommandName(), cmd.getIcon(), cmd.getId());
            super.setIconFont(cmd.getIconFont()); //if defined, use cmd's IconFont
            super.setMaterialIcon(cmd.getMaterialIcon());
            super.setPressedIcon(cmd.getPressedIcon());
            super.setRolloverIcon(cmd.getRolloverIcon());
            super.setDisabledIcon(cmd.getDisabledIcon());
            super.setIconGapMM(cmd.getIconGapMM());
            this.cmd = cmd;
        }

        @Override
        public Object getClientProperty(String key) {
            return this.cmd.getClientProperty(key);
        }

        @Override
        public void putClientProperty(String key, Object value) {
            this.cmd.putClientProperty(key, value);
        }

        @Override
        public boolean isEnabled() {
            return cmd.isEnabled();
        }

        @Override
        public void setEnabled(boolean b) {
            cmd.setEnabled(b);
        }

        @Override
        public char getMaterialIcon() {
            return cmd.getMaterialIcon();
        }

        @Override
        public void setMaterialIcon(char materialIcon) {
            cmd.setMaterialIcon(materialIcon);
        }

        @Override
        public final boolean equals(Object o) {
            if (!(o instanceof CommandWrapper)) {
                return false;
            }

            CommandWrapper that = (CommandWrapper) o;
            return super.equals(o) &&
                    (cmd == null ? that.cmd == null : cmd.equals(that.cmd));
        }

        /// {@inheritDoc}
        @Override
        public int hashCode() {
            int result = super.hashCode();
            result = 31 * result + (cmd != null ? cmd.hashCode() : 0);
            return result;
        }

        @Override
        public void actionPerformed(final ActionEvent evt) {
            if (Toolbar.isOnTopSideMenu() && (Toolbar.isGlobalToolbar() || Display.getInstance().getCommandBehavior() != Display.COMMAND_BEHAVIOR_SIDE_NAVIGATION)) {
                // Issue #4979: fire the command *after* the side-menu
                // dispose animation has finished and the Toolbar's
                // layered-pane dim backdrop has been detached. The
                // previous code ran cmd.actionPerformed synchronously
                // right after starting the async dispose, so if the
                // command invoked a modal Dialog.show() the Dialog's
                // event pump took over the EDT before
                // detachToolbarLayeredPane could fire -- leaving the
                // dim backdrop visible after the Dialog was dismissed.
                Display.getInstance().getCurrent().getToolbar().closeSideMenu(new Runnable() {
                    @Override
                    public void run() {
                        cmd.actionPerformed(evt);
                    }
                });
                return;
            }
            if (transitionRunning) {
                return;
            }
            //if this is a navigation command clear the current Form to make the
            //transition more pleasent
            if (cmd instanceof NavigationCommand) {
                rightPanel.getStyle().setBgImage(null);
                parent.getContentPane().setVisible(false);
                Image img = updateRightPanelBgImage(null, parent);
                rightPanel.getStyle().setBgImage(img);
            }

            closeMenu();
            clean();
            parent.addShowListener(pointerDragged);
            Display.getInstance().startThread(new ShowWaiter(), "Show Waiter").start();
        }

        class ShowWaiter implements Runnable, ActionListener {
            private final Object LOCK = new Object();

            ShowWaiter() {
                parent.addShowListener(this);
            }

            @Override
            public void run() {
                if (Display.getInstance().isEdt()) {
                    ActionEvent e = new ActionEvent(cmd, ActionEvent.Type.Command);
                    if (cmd instanceof NavigationCommand) {
                        parent.getContentPane().setVisible(true);
                        final Form nextForm = ((NavigationCommand) cmd).getNextForm();
                        if (nextForm != null) {
                            final Transition out = parent.getTransitionOutAnimator();
                            final Transition in = nextForm.getTransitionInAnimator();
                            parent.setTransitionOutAnimator(CommonTransitions.createEmpty());
                            nextForm.setTransitionInAnimator(CommonTransitions.createEmpty());
                            nextForm.addShowListener(new ActionListener() {

                                @Override
                                public void actionPerformed(ActionEvent evt) {
                                    parent.setTransitionOutAnimator(out);
                                    nextForm.setTransitionInAnimator(in);
                                    nextForm.removeShowListener(this);
                                }
                            });
                        }
                    }
                    parent.dispatchCommand(cmd, e);

                    return;
                }

                synchronized (LOCK) {
                    while (Display.getInstance().getCurrent() != parent) { //NOPMD CompareObjectsWithEquals
                        try {
                            LOCK.wait(40);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }
                Display.getInstance().callSerially(this);
            }

            @Override
            public void actionPerformed(ActionEvent evt) {
                synchronized (LOCK) {
                    LOCK.notifyAll();
                }
            }

        }
    }

}
