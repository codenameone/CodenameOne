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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Button;
import com.codename1.ui.Command;
import com.codename1.ui.Container;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;

import java.util.Hashtable;

import static org.junit.jupiter.api.Assertions.*;

class DialogTest extends UITestBase {

    @FormTest
    void turningOffPointerDismissalKeepsAModalTheApplicationSet() {
        com.codename1.components.InteractionDialog d = new com.codename1.components.InteractionDialog("t");
        d.getSemantics().setModal(true);
        d.setDisposeWhenPointerOutOfBounds(true);
        d.setDisposeWhenPointerOutOfBounds(false);
        assertTrue(d.getSemantics().isModal(), "the application made it modal, not the flag");

        com.codename1.components.InteractionDialog e = new com.codename1.components.InteractionDialog("u");
        e.setDisposeWhenPointerOutOfBounds(true);
        assertTrue(e.getSemantics().isModal(), "a dialog a tap outside dismisses is modal to a screen reader");
        e.setDisposeWhenPointerOutOfBounds(false);
        assertFalse(e.getSemantics().isModal(), "and stops being so with the flag");
    }

    @FormTest
    void centeredTitleSupportsThemeDefaultAndRuntimeToggle() {
        Hashtable<String, Object> theme = new Hashtable<String, Object>();
        theme.put("@dialogTitleCenterBool", "true");
        theme.put("@dlgCenteredTitleUIID", "DialogCenteredTitle");
        theme.put("@dlgCommandGridBool", "true");
        theme.put("Dialog.padding", "5,5,5,5");
        theme.put("Dialog.padUnit", new byte[]{
                Style.UNIT_TYPE_PIXELS, Style.UNIT_TYPE_PIXELS,
                Style.UNIT_TYPE_PIXELS, Style.UNIT_TYPE_PIXELS});
        theme.put("DialogCommandArea.padding", "5,5,5,5");
        theme.put("DialogCommandArea.padUnit", new byte[]{
                Style.UNIT_TYPE_PIXELS, Style.UNIT_TYPE_PIXELS,
                Style.UNIT_TYPE_PIXELS, Style.UNIT_TYPE_PIXELS});
        UIManager.getInstance().setThemeProps(theme);

        Dialog dialog = new Dialog("Centered", new BorderLayout());
        Label replacementTitle = new Label("Replacement");
        dialog.setTitleComponent(replacementTitle);
        dialog.placeButtonCommands(new Command[]{new Command("OK")});

        assertTrue(Dialog.isDefaultTitleCentered());
        assertTrue(dialog.isTitleCentered());

        Container root = dialog.getDialogComponent();
        Container titleArea = replacementTitle.getParent();
        Container titleBody = titleArea.getParent();
        BorderLayout rootLayout = (BorderLayout) root.getLayout();
        BorderLayout titleAreaLayout = (BorderLayout) titleArea.getLayout();
        BorderLayout titleBodyLayout = (BorderLayout) titleBody.getLayout();

        assertEquals(BorderLayout.CENTER, rootLayout.getComponentConstraint(titleBody));
        assertEquals("DialogCenteredTitle", titleArea.getUIID());
        assertEquals(BorderLayout.CENTER, titleBodyLayout.getComponentConstraint(titleArea));
        assertEquals(BorderLayout.SOUTH, titleBodyLayout.getComponentConstraint(dialog.getContentPane()));
        assertEquals(BorderLayout.CENTER_BEHAVIOR_CENTER_ABSOLUTE, titleAreaLayout.getCenterBehavior());
        Container commandArea = (Container) rootLayout.getSouth();
        assertNotNull(commandArea, "command area must retain the outer SOUTH slot");
        assertEquals(0, root.getStyle().getHorizontalPadding(),
                "native command grids must reach the dialog card edges");
        assertEquals(0, commandArea.getStyle().getHorizontalPadding());
        assertEquals(0, commandArea.getStyle().getPaddingBottom());

        dialog.setTitleCentered(false);

        assertFalse(dialog.isTitleCentered());
        assertSame(root, replacementTitle.getParent());
        assertEquals(BorderLayout.NORTH, rootLayout.getComponentConstraint(replacementTitle));
        assertSame(root, dialog.getContentPane().getParent());
        assertEquals(BorderLayout.CENTER, rootLayout.getComponentConstraint(dialog.getContentPane()));
        assertNotNull(rootLayout.getSouth(), "runtime toggle must preserve the command area");

        Dialog.setDefaultTitleCentered(false);
        assertFalse(new Dialog("Traditional").isTitleCentered());
        Dialog.setDefaultTitleCentered(true);
        assertTrue(new Dialog("Runtime default").isTitleCentered());
    }

    @FormTest
    void refreshThemeKeepsTheTitleInTheDialog() {
        Dialog dialog = new Dialog("Kept", new BorderLayout());
        dialog.setTitleCentered(true);
        dialog.getContentPane().addComponent(BorderLayout.CENTER, new Label("Body"));

        Label title = dialog.getTitleComponent();
        Container centeredTitleArea = title.getParent();
        assertNotNull(centeredTitleArea, "the centered title starts inside the dialog");

        // Refreshing a form reinstalls its menu bar, which moves the form's title component
        // into the title area. A dialog's title component is its own label and it keeps that
        // area hidden, so without restoring the layout the title would vanish along with the
        // space it held.
        dialog.refreshTheme(false);

        assertSame(centeredTitleArea, title.getParent(),
                "refreshing the theme must leave the title where the dialog put it");
        assertEquals("Kept", dialog.getTitle());
        assertTrue(dialog.isTitleCentered());

        dialog.setTitleCentered(false);
        Container root = dialog.getDialogComponent();
        dialog.refreshTheme(false);

        assertSame(root, title.getParent());
        assertEquals(BorderLayout.NORTH,
                ((BorderLayout) root.getLayout()).getComponentConstraint(title));
    }

    @FormTest
    void refreshThemeKeepsFocusInsideTheDialog() {
        Dialog dialog = new Dialog("Focus", new BorderLayout());
        dialog.setTitleCentered(true);
        Button inside = new Button("Inside");
        dialog.getContentPane().addComponent(BorderLayout.CENTER, inside);
        dialog.showModeless();

        Form form = Display.getInstance().getCurrent();
        form.getAnimationManager().flush();
        inside.requestFocus();
        assertSame(inside, dialog.getFocused(), "the button starts focused");

        // Nothing is displaced, so nothing is rebuilt: removing and re-adding the content pane
        // would deinitialize it and take the form's focus with it.
        dialog.refreshTheme(false);

        assertSame(inside, dialog.getFocused(),
                "refreshing the theme must not take focus out of the dialog");
        dialog.dispose();
    }

    @FormTest
    void disposeWhenPointerOutOfBoundsClosesDialog() {
        implementation.setBuiltinSoundsEnabled(false);
        Form form = Display.getInstance().getCurrent();

        Dialog dialog = new Dialog("Outside", new BorderLayout());
        dialog.getContentPane().addComponent(BorderLayout.CENTER, new Label("Body"));
        dialog.setDisposeWhenPointerOutOfBounds(true);
        dialog.showModeless();

        form.getAnimationManager().flush();
        form.revalidate();

        int outsideX = dialog.getAbsoluteX() - 10;
        int outsideY = dialog.getAbsoluteY() - 10;
        dialog.pointerPressed(outsideX, outsideY);
        dialog.pointerReleased(outsideX, outsideY);
        form.getAnimationManager().flush();

        assertTrue(dialog.isDisposed(), "Dialog should dispose when pointer released outside bounds");
    }

    @FormTest
    void commandButtonsDispatchActions() {
        implementation.setBuiltinSoundsEnabled(false);
        Form form = Display.getInstance().getCurrent();
        boolean originalCommandsAsButtons = Dialog.isCommandsAsButtons();
        Dialog.setCommandsAsButtons(true);

        Dialog dialog = new Dialog("Commands", new BorderLayout());
        dialog.getContentPane().addComponent(BorderLayout.CENTER, new Label("Body"));

        Command ok = new Command("OK");
        Command cancel = new Command("Cancel");
        dialog.placeButtonCommands(new Command[]{ok, cancel});

        final Command[] executed = new Command[1];
        dialog.addCommandListener(evt -> executed[0] = evt.getCommand());

        dialog.showModeless();
        form.getAnimationManager().flush();
        form.revalidate();

        Button okButton = findButton(dialog, ok);
        assertNotNull(okButton, "OK button should be created for command");

        int px = okButton.getAbsoluteX() + okButton.getWidth() / 2;
        int py = okButton.getAbsoluteY() + okButton.getHeight() / 2;
        dialog.pointerPressed(px, py);
        okButton.pointerPressed(px, py);
        okButton.pointerReleased(px, py);
        dialog.pointerReleased(px, py);

        assertSame(ok, executed[0], "OK command should be dispatched when button is pressed");

        dialog.dispose();
        Dialog.setCommandsAsButtons(originalCommandsAsButtons);
    }

    @FormTest
    void timeoutDisposesDialogDuringAnimation() {
        implementation.setBuiltinSoundsEnabled(false);
        Form form = Display.getInstance().getCurrent();

        Dialog dialog = new Dialog("Timeout", new BorderLayout());
        dialog.getContentPane().addComponent(BorderLayout.CENTER, new Label("Body"));
        dialog.showModeless();
        form.getAnimationManager().flush();

        dialog.setTimeout(0);
        dialog.animate();

        assertTrue(dialog.isDisposed(), "Dialog should be disposed after timeout");
    }

    @FormTest
    void modalWaiterDoesNotDisposeExpiredDialogOffEdt() throws Exception {
        implementation.setBuiltinSoundsEnabled(false);
        Dialog dialog = new Dialog("Timeout thread", new BorderLayout());
        dialog.showModeless();
        try {
            dialog.setTimeout(0);
            java.util.concurrent.atomic.AtomicBoolean observedDisposed =
                    new java.util.concurrent.atomic.AtomicBoolean();
            Thread waiter = new Thread(() -> observedDisposed.set(dialog.isDisposed()));
            waiter.start();
            // Hold the EDT until the modal waiter's poll completes. Expiration must
            // not remove an animation from this thread's list on the worker thread.
            waiter.join(1000L);
            assertFalse(waiter.isAlive(), "the disposal poll must not block on the EDT");
            assertFalse(observedDisposed.get(), "the waiter must only observe disposal");
            dialog.animate();
            Thread observer = new Thread(() -> observedDisposed.set(dialog.isDisposed()));
            observer.start();
            observer.join(1000L);
            assertFalse(observer.isAlive());
            assertTrue(observedDisposed.get(), "EDT disposal must be visible to the waiter");
        } finally {
            dialog.dispose();
        }
    }

    @FormTest
    void staticConfigurationCarriesToNewDialogs() {
        boolean originalAutoAdjust = Dialog.isAutoAdjustDialogSize();
        String originalPosition = Dialog.getDefaultDialogPosition();
        boolean originalScrolling = Dialog.isDisableStaticDialogScrolling();
        boolean originalCommandsAsButtons = Dialog.isCommandsAsButtons();
        boolean originalDispose = Dialog.isDefaultDisposeWhenPointerOutOfBounds();
        float originalBlurRadius = Dialog.getDefaultBlurBackgroundRadius();
        try {
            Dialog.setAutoAdjustDialogSize(false);
            Dialog.setDefaultDialogPosition(BorderLayout.SOUTH);
            Dialog.setDisableStaticDialogScrolling(true);
            Dialog.setCommandsAsButtons(false);
            Dialog.setDefaultDisposeWhenPointerOutOfBounds(true);
            Dialog.setDefaultBlurBackgroundRadius(4.5f);

            Dialog dialog = new Dialog("Configured", new BorderLayout());
            dialog.getContentPane().addComponent(BorderLayout.CENTER, new Label("Body"));

            assertFalse(Dialog.isAutoAdjustDialogSize());
            assertTrue(Dialog.isDisableStaticDialogScrolling());
            assertFalse(Dialog.isCommandsAsButtons());
            assertTrue(Dialog.isDefaultDisposeWhenPointerOutOfBounds());
            assertEquals(BorderLayout.SOUTH, dialog.getDialogPosition());
            assertTrue(dialog.isDisposeWhenPointerOutOfBounds());
            assertEquals(4.5f, dialog.getBlurBackgroundRadius(), 0.01f);
        } finally {
            Dialog.setAutoAdjustDialogSize(originalAutoAdjust);
            Dialog.setDefaultDialogPosition(originalPosition);
            Dialog.setDisableStaticDialogScrolling(originalScrolling);
            Dialog.setCommandsAsButtons(originalCommandsAsButtons);
            Dialog.setDefaultDisposeWhenPointerOutOfBounds(originalDispose);
            Dialog.setDefaultBlurBackgroundRadius(originalBlurRadius);
        }
    }

    @FormTest
    void staticShowStringOverloadUsesLegacyDialogModeByDefault() throws Exception {
        implementation.setBuiltinSoundsEnabled(false);
        final boolean[] showResult = new boolean[1];
        final Throwable[] error = new Throwable[1];
        final Dialog[] currentDialog = new Dialog[1];
        boolean originalMode = Dialog.isDefaultInteractionDialogMode();
        Dialog.setDefaultInteractionDialogMode(false);
        Thread showThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    showResult[0] = Dialog.show("Interaction", "Body", "OK", "Cancel");
                } catch (Throwable t) {
                    error[0] = t;
                }
            }
        });
        try {
            showThread.start();
            Display.getInstance().invokeAndBlock(new Runnable() {
                @Override
                public void run() {
                    long deadline = System.currentTimeMillis() + 1500L;
                    while (System.currentTimeMillis() < deadline && currentDialog[0] == null) {
                        Display.getInstance().callSeriallyAndWait(new Runnable() {
                            @Override
                            public void run() {
                                Form shown = Display.getInstance().getCurrent();
                                if (shown instanceof Dialog) {
                                    currentDialog[0] = (Dialog) shown;
                                    currentDialog[0].dispose();
                                }
                            }
                        });
                        if (currentDialog[0] == null) {
                            try {
                                Thread.sleep(20L);
                            } catch (InterruptedException ignored) {
                            }
                        }
                    }
                }
            });
            showThread.join(1500L);

            assertNotNull(currentDialog[0], "Static show(String, String, String, String) must display a Dialog form");
            assertFalse(showThread.isAlive(), "Static dialog show thread should exit once dialog is disposed");
            assertNull(error[0], "Static dialog show should not throw");
            assertFalse(showResult[0], "Disposing without choosing command should return false");
        } finally {
            Dialog.setDefaultInteractionDialogMode(originalMode);
        }
    }

    @FormTest
    void staticShowSupportsInteractionDialogMode() {
        implementation.setBuiltinSoundsEnabled(false);
        boolean originalMode = Dialog.isDefaultInteractionDialogMode();
        try {
            Dialog.setDefaultInteractionDialogMode(true);
            Command result = Dialog.show("Interaction", "Body", new Command[0], Dialog.TYPE_INFO, null, 10);
            assertNull(result, "Timeout without commands should return null");
        } finally {
            Dialog.setDefaultInteractionDialogMode(originalMode);
        }
    }

    @FormTest
    void staticShowWithCommandsAsButtonsKeepsLegacyBorderLayout() {
        implementation.setBuiltinSoundsEnabled(false);
        boolean originalMode = Dialog.isDefaultInteractionDialogMode();
        boolean originalCommandsAsButtons = Dialog.isCommandsAsButtons();
        try {
            Dialog.setDefaultInteractionDialogMode(false);
            Dialog.setCommandsAsButtons(true);
            Command ok = new Command("OK");
            assertDoesNotThrow(new org.junit.jupiter.api.function.Executable() {
                @Override
                public void execute() {
                    Dialog.show("Legacy Buttons", "Body", new Command[]{ok}, Dialog.TYPE_INFO, null, 10);
                }
            }, "Static show() with command buttons should not fail due to FlowLayout constraints");
        } finally {
            Dialog.setCommandsAsButtons(originalCommandsAsButtons);
            Dialog.setDefaultInteractionDialogMode(originalMode);
        }
    }

    @FormTest
    void popupDialogCanBeDisposedFromBackground() throws Exception {
        implementation.setBuiltinSoundsEnabled(false);
        Dialog dialog = new Dialog("Popup", new BorderLayout());
        Label body = new Label("Popup Body");
        dialog.getContentPane().addComponent(BorderLayout.CENTER, body);
        dialog.setDisposeWhenPointerOutOfBounds(true);

        Thread disposer = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException ignored) {
                }
                dialog.dispose();
            }
        });
        disposer.start();

        dialog.showPopupDialog(body);
        disposer.join(1000L);

        assertTrue(dialog.isDisposed(), "Popup dialog should dispose when closed from another thread");
    }

    private Button findButton(Container root, Command target) {
        for (int i = 0; i < root.getComponentCount(); i++) {
            Component cmp = root.getComponentAt(i);
            if (cmp instanceof Button) {
                Button button = (Button) cmp;
                if (button.getCommand() == target) {
                    return button;
                }
            }
            if (cmp instanceof Container) {
                Button found = findButton((Container) cmp, target);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @FormTest
    void aTimedOutDialogIsOnlyDisposedOnTheEdt() throws Exception {
        final Dialog dlg = new Dialog("Timed");
        dlg.setTimeout(1);
        Thread.sleep(5);   // the deadline is now in the past
        // invokeAndBlock's waiting thread polls isDisposed() while a modal show blocks.
        // It must not act on the deadline there: disposing and deregistering the
        // dialog's animation from that thread raced the EDT walking the same list.
        final boolean[] offEdt = new boolean[1];
        Thread poller = new Thread(new Runnable() {
            @Override
            public void run() {
                offEdt[0] = dlg.isDisposed();
            }
        });
        poller.start();
        poller.join();
        assertFalse(offEdt[0], "the waiting thread leaves the deadline to the EDT");
        assertTrue(dlg.isDisposed(), "on the EDT the passed deadline disposes the dialog");
    }

    @FormTest
    void aThemeCanKeepItsOwnDialogButtonsOnADesktop() {
        Hashtable<String, Object> theme = new Hashtable<String, Object>();
        theme.put("@dlgButtonCommandUIID", "DialogButton");
        theme.put("@dlgCommandGridBool", "true");
        theme.put("@dlgDesktopButtonsBool", "false");
        UIManager.getInstance().setThemeProps(theme);
        implementation.setDesktop(true);
        try {
            Dialog dialog = new Dialog("Save?", new BorderLayout());
            Command save = new Command("Save");
            Command discard = new Command("Discard");
            dialog.placeButtonCommands(new Command[]{discard, save});
            dialog.setDefaultCommand(save);
            assertTrue(findButton(dialog, save).getParent().getLayout()
                    instanceof com.codename1.ui.layouts.GridLayout, "the theme's command grid is kept");
            assertEquals("DialogButton", findButton(dialog, save).getUIID(), "and no button is accented");

            // the default is the desktop row
            theme.put("@dlgDesktopButtonsBool", "true");
            UIManager.getInstance().setThemeProps(theme);
            Dialog desktop = new Dialog("Save?", new BorderLayout());
            desktop.placeButtonCommands(new Command[]{discard, save});
            assertTrue(findButton(desktop, save).getParent().getLayout()
                    instanceof com.codename1.ui.layouts.FlowLayout);
        } finally {
            implementation.setDesktop(false);
        }
    }

    @FormTest
    void onADesktopOnlyTheCurrentDefaultCommandsButtonIsAccented() {
        Hashtable<String, Object> theme = new Hashtable<String, Object>();
        theme.put("RaisedButton.fgColor", "ffffff");
        theme.put("@dlgButtonCommandUIID", "DialogButton");
        theme.put("@dlgCommandButtonSizeInt", "400");
        UIManager.getInstance().setThemeProps(theme);
        implementation.setDesktop(true);
        try {
            Dialog dialog = new Dialog("Save?", new BorderLayout());
            Command save = new Command("Save");
            Command discard = new Command("Discard");
            dialog.placeButtonCommands(new Command[]{discard, save});
            dialog.setDefaultCommand(save);
            assertEquals("RaisedButton", findButton(dialog, save).getUIID());
            assertEquals("DialogButton", findButton(dialog, discard).getUIID());

            // the default moves: the old one must stop reading as the default
            dialog.setDefaultCommand(discard);
            assertEquals("RaisedButton", findButton(dialog, discard).getUIID());
            assertEquals("DialogButton", findButton(dialog, save).getUIID(),
                    "the button accented before goes back to the theme's dialog button");
            // and the re-measure keeps the floor the theme sets for a dialog button
            assertTrue(findButton(dialog, save).getPreferredW() >= 400,
                    "width " + findButton(dialog, save).getPreferredW());
        } finally {
            implementation.setDesktop(false);
        }
    }

    @FormTest
    void aButtonNoLongerTheDefaultIsMeasuredInItsOwnStyleAgain() {
        Hashtable<String, Object> theme = new Hashtable<String, Object>();
        theme.put("DialogDefaultButton.padding", "0,0,0,0");
        theme.put("DialogButton.padding", "0,0,60,60");
        theme.put("DialogDefaultButton.sel#padding", "0,0,0,0");
        theme.put("DialogButton.sel#padding", "0,0,60,60");
        theme.put("@dlgButtonCommandUIID", "DialogButton");
        UIManager.getInstance().setThemeProps(theme);
        implementation.setDesktop(true);
        try {
            Dialog dialog = new Dialog("Save?", new BorderLayout());
            Command save = new Command("Save");
            dialog.placeButtonCommands(new Command[]{save});
            int own = findButton(dialog, save).getPreferredW();
            dialog.setDefaultCommand(save);
            assertTrue(findButton(dialog, save).getPreferredW() < own);
            dialog.setDefaultCommand(null);
            assertEquals("DialogButton", findButton(dialog, save).getUIID());
            assertEquals(own, findButton(dialog, save).getPreferredW());
        } finally {
            implementation.setDesktop(false);
        }
    }
}
