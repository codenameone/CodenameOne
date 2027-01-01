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

package com.codename1.impl.javase;

import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.Command;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

/**
 * Helper method for textfield onscreen keyboard (editStringAt)
 */
public class TextEditUtil {

    /**
     * The currently edited TextArea
     */
    public static Component curEditedComponent;

    /**
     * Sets currently edited textarea.
     *
     * @param current the textarea
     */
    public static void setCurrentEditComponent(Component current) {
        curEditedComponent = current;
    }

    /**
     * @return if the currently edited textarea is the last component on the
     * form
     */
    public static boolean isLastEditComponent() {
        return getNextEditComponent() == null;
    }

    /**
     * Opens onscreenkeyboard for the next textfield. The method works in EDT if
     * needed.
     */
    public static void editNextTextArea() {
        Runnable task = new Runnable() {

            public void run() {
                if (!tabTaken(false)) {
                    moveFocus(getNextEditComponent());
                }
            }
        };
        Display.getInstance().callSerially(task);
    }
    
    /**
     * Opens onscreenkeyboard for the next textfield. The method works in EDT if
     * needed.
     */
    public static void editPrevTextArea() {
        Runnable task = new Runnable() {

            public void run() {
                if (!tabTaken(true)) {
                    moveFocus(getPrevEditComponent());
                }
            }
        };
        Display.getInstance().callSerially(task);
    }

    /**
     * Tab in a field whose owner has its own next place, such as the editor of a grid's cell:
     * the edit ends, which gives the component its text, and the owner moves on.
     */
    private static boolean tabTaken(final boolean backwards) {
        final Component current = curEditedComponent;
        Object owner = current == null ? null : current.getClientProperty("cn1$tab");
        if (!(owner instanceof ActionListener)) {
            return false;
        }
        final ActionListener listener = (ActionListener) owner;
        Display.getInstance().stopEditing(current, new Runnable() {
            public void run() {
                listener.actionPerformed(new ActionEvent(current, backwards ? -1 : 1));
            }
        });
        return true;
    }

    /**
     * Moves keyboard focus to {@code next}. Editing continues there only when it
     * is a text component; anything else -- a button, a check box -- ends the
     * current edit first, or the native editor keeps the keyboard and Tab can
     * never leave the last field of a form or dialog.
     */
    private static void moveFocus(final Component next) {
        final Component current = curEditedComponent;
        if (next == null || !next.isFocusable()) {
            if (next == null && current != null) {
                Display.getInstance().stopEditing(current);
            }
            return;
        }
        if (next instanceof TextArea && ((TextArea) next).isEditable()) {
            next.requestFocus();
            next.startEditingAsync();
            return;
        }
        // startEditingAsync does nothing on a plain component, and opens one that edits in a
        // popup, such as a Picker, as Tab always has.
        if (current == null) {
            next.requestFocus();
            next.startEditingAsync();
            return;
        }
        Display.getInstance().stopEditing(current, new Runnable() {
            public void run() {
                next.requestFocus();
                next.startEditingAsync();
            }
        });
    }

    /**
     * Ends the current edit and fires the default command of its form or dialog,
     * the way Cmd-Enter (Ctrl-Enter elsewhere) submits a dialog on the desktop.
     */
    public static void submitDefaultCommand() {
        Display.getInstance().callSerially(new Runnable() {
            public void run() {
                final Component current = curEditedComponent;
                if (current == null) {
                    return;
                }
                final Form f = current.getComponentForm();
                if (f == null || f.getDefaultCommand() == null) {
                    return;
                }
                Display.getInstance().stopEditing(current, new Runnable() {
                    public void run() {
                        Command c = f.getDefaultCommand();
                        if (c != null) {
                            f.dispatchCommand(c, new ActionEvent(c));
                        }
                    }
                });
            }
        });
    }

    /**
     *
     * @return the next editable TextArea after the currently edited component.
     */
    private static Component getNextEditComponent() {
        
        if (curEditedComponent != null) {
            Form parent = curEditedComponent.getComponentForm();
            if (parent != null) {
                return parent.getNextComponent(curEditedComponent);
            }
            
        }
        return null;
    }
    
    /**
     *
     * @return the next editable TextArea after the currently edited component.
     */
    private static Component getPrevEditComponent() {
        
        if (curEditedComponent != null) {
            Form parent = curEditedComponent.getComponentForm();
            if (parent != null) {
                return parent.getPreviousComponent(curEditedComponent);
            }
            
        }
        return null;
    }

}

/**
 * Helper container for mutabale boolean.
 */
class BooleanContainer {

    private boolean on;

    /**
     * Creates a instance which is turned off.
     */
    public BooleanContainer() {
        on = false;
    }

    /**
     * Turns the boolean on.
     */
    public void setOn() {
        this.on = true;
    }

    /**
     *
     * @return if the variable is true
     */
    public boolean isOn() {
        return on;
    }

}
