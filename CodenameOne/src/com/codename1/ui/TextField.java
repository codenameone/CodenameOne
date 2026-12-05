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

import com.codename1.ui.animations.AnimationTime;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.plaf.UIManager;

import java.util.Hashtable;
import java.util.Vector;

/// A specialized version of `com.codename1.ui.TextArea` with some minor deviations from the original
/// specifically:
///
/// - Blinking cursor is rendered on `TextField` only
///
/// - `com.codename1.ui.events.DataChangeListener` is only available in `TextField`.
/// This is crucial for character by character input event tracking
///
/// - `com.codename1.ui.TextField#setDoneListener(com.codename1.ui.events.ActionListener)` is only available in `TextField`
///
/// - Different UIID's ("`TextField`" vs. "`TextArea`")
///
/// The demo code below shows simple input using text fields:
///
/// ```java
/// TableLayout tl;
/// int spanButton = 2;
/// if(Display.getInstance().isTablet()) {
///     tl = new TableLayout(7, 2);
/// } else {
///     tl = new TableLayout(14, 1);
///     spanButton = 1;
/// }
/// tl.setGrowHorizontally(true);
/// hi.setLayout(tl);
///
/// TextField firstName = new TextField("", "First Name", 20, TextArea.ANY);
/// TextField surname = new TextField("", "Surname", 20, TextArea.ANY);
/// TextField email = new TextField("", "E-Mail", 20, TextArea.EMAILADDR);
/// TextField url = new TextField("", "URL", 20, TextArea.URL);
/// TextField phone = new TextField("", "Phone", 20, TextArea.PHONENUMBER);
///
/// TextField num1 = new TextField("", "1234", 4, TextArea.NUMERIC);
/// TextField num2 = new TextField("", "1234", 4, TextArea.NUMERIC);
/// TextField num3 = new TextField("", "1234", 4, TextArea.NUMERIC);
/// TextField num4 = new TextField("", "1234", 4, TextArea.NUMERIC);
///
/// Button submit = new Button("Submit");
/// TableLayout.Constraint cn = tl.createConstraint();
/// cn.setHorizontalSpan(spanButton);
/// cn.setHorizontalAlign(Component.RIGHT);
/// hi.add("First Name").add(firstName).
///         add("Surname").add(surname).
///         add("E-Mail").add(email).
///         add("URL").add(url).
///         add("Phone").add(phone).
///         add("Credit Card").
///                 add(GridLayout.encloseIn(4, num1, num2, num3, num4)).
///         add(cn, submit);
/// ```
///
/// The following code demonstrates a more advanced search widget where the data is narrowed as we type
/// directly into the title area search. Notice that the `TextField` and its hint are styled to look like the title.
///
/// ```java
/// Toolbar.setGlobalToolbar(true);
/// Form hi = new Form("Toolbar", BoxLayout.y());
/// Style s = UIManager.getInstance().getComponentStyle("Title");
///
/// TextField searchField = new TextField("", "Toolbar Search");
/// searchField.getHintLabel().setUIID("Title");
/// searchField.setUIID("Title");
/// searchField.getAllStyles().setAlignment(Component.LEFT);
/// hi.getToolbar().setTitleComponent(searchField);
///
/// FontImage searchIcon = FontImage.createMaterial(FontImage.MATERIAL_SEARCH, s);
/// hi.getToolbar().addCommandToRightBar("", searchIcon, e -> searchField.startEditingAsync());
///
/// hi.addAll(
///         new Label("A Game of Thrones"),
///         new Label("A Clash Of Kings"),
///         new Label("A Storm Of Swords"),
///         new Label("A Feast For Crows"),
///         new Label("A Dance With Dragons"));
///
/// searchField.addDataChangedListener((type, index) -> {
///     String text = searchField.getText().toLowerCase();
///     for (Component cmp : hi.getContentPane()) {
///         String value = ((Label) cmp).getText().toLowerCase();
///         boolean show = text.length() == 0 || value.indexOf(text) > -1;
///         cmp.setHidden(!show);
///         cmp.setVisible(show);
///     }
///     hi.getContentPane().animateLayout(250);
/// });
/// ```
public class TextField extends TextArea {
    private static final char[] DEFAULT_SYMBOL_TABLE = new char[]{
            '.', ',', '?', '!', '$', '@', '\'', '-',
            '_', ')', '(', ':', ';', '&', '/', '~',
            '\\', '%', '*', '#', '+', '>', '=', '<',
            '"'
    };
    private static final String[] DEFAULT_KEY_CODES = {
            // 0
            " 0",
            // 1
            ".,?!'\"1-()@/:_",
            // 2
            "ABC2",
            // 3
            "DEF3",
            // 4
            "GHI4",
            // 5
            "JKL5",
            // 6
            "MNO6",
            // 7
            "PQRS7",
            // 8
            "TUV8",
            // 9
            "WXYZ9",
    };
    private static final Vector firstUppercaseInputMode = new Vector();
    private static boolean replaceMenuDefault = true;
    private static String clearText = "Clear";
    private static String t9Text = "T9";
    private static Hashtable inputModes;
    private static String[] defaultInputModeOrder = {"Abc", "ABC", "abc", "123"};
    private static boolean qwertyAutoDetect = true;
    private static boolean qwertyDevice;
    /// Key to change the input mode on the device
    private static int defaultChangeInputModeKey = '#';
    /// The default key for poping open the symbol dialog
    private static int defaultSymbolDialogKey = '*';
    private static boolean useNativeTextInput = true;
    private static char[] symbolTable = DEFAULT_SYMBOL_TABLE;
    private final Command DELETE_COMMAND = new CommandHandler(clearText, 1);
    private final Command T9_COMMAND = new CommandHandler(t9Text, 2);
    private long cursorBlinkTime = AnimationTime.now();
    private boolean drawCursor = true;
    private int cursorY = 0;
    private int cursorX = -1;
    private boolean pressedAndNotReleased;
    private long pressTime;
    private boolean useSoftkeys = true;
    private long releaseTime;
    private String previousText;
    private int commitTimeout = 1000;
    private boolean pendingCommit;
    private int pressCount = 0;
    private int lastKeyCode;
    private int pressedKeyCode;
    private boolean longClick;
    private Command originalClearCommand;
    private String inputMode = defaultInputModeOrder[0];
    private String[] inputModeOrder = defaultInputModeOrder;
    private int blinkOnTime = 800;
    private int blinkOffTime = 200;
    private boolean qwertyInitialized;
    private boolean qwerty = qwertyDevice;
    private boolean replaceMenu = replaceMenuDefault;
    private Command[] originalCommands;
    private boolean overwriteMode;
    private boolean enableInputScroll = true;
    private int keyFwd = Display.GAME_RIGHT;
    private int keyBack = Display.GAME_LEFT;
    /// Indicates whether the left/right keys will trigger editing, this is true by default.
    /// Left and right key edit trigger might be disabled for cases such as text field
    /// positioned horizontally one next to the other.
    private boolean leftAndRightEditingTrigger = true;
    private Command selectCommand;

    /// Default constructor
    public TextField() {
        super(1, 20);
        setUIIDFinal("TextField");
        setSingleLineTextArea(true);
    }

    /// Construct a text field with space reserved for columns
    ///
    /// #### Parameters
    ///
    /// - `columns`: - the number of columns
    public TextField(int columns) {
        super(1, columns);
        setUIIDFinal("TextField");
        setSingleLineTextArea(true);
    }

    /// Construct text field
    ///
    /// #### Parameters
    ///
    /// - `text`: the text of the field
    public TextField(String text) {
        super(text, 1, 20);
        setUIIDFinal("TextField");
        setSingleLineTextArea(true);
    }

    /// Construct text field with a hint
    ///
    /// #### Parameters
    ///
    /// - `text`: the text of the field
    ///
    /// - `hint`: the hint string
    public TextField(String text, String hint) {
        this(text);
        setHint(hint);
    }

    /// Construct text field with a hint, columns and constraint values
    ///
    /// #### Parameters
    ///
    /// - `text`: the text of the field
    ///
    /// - `hint`: the hint string
    ///
    /// - `columns`: columns value
    ///
    /// - `constraint`: the constraint value
    public TextField(String text, String hint, int columns, int constraint) {
        this(text);
        setHint(hint);
        setColumns(columns);
        setConstraint(constraint);
    }

    /// Construct text field
    ///
    /// #### Parameters
    ///
    /// - `text`: the text of the field
    ///
    /// - `columns`: - the number of columns
    public TextField(String text, int columns) {
        super(text, 1, columns);
        setUIIDFinal("TextField");
        setSingleLineTextArea(true);
    }

    /// Indicates that native text input should be used in text field when in place editing is supported by the platform
    ///
    /// #### Returns
    ///
    /// the useNativeTextInput
    ///
    /// #### Deprecated
    ///
    /// this API is no longer useful and should be avoided
    public static boolean isUseNativeTextInput() {
        return useNativeTextInput;
    }

    /// Indicates that native text input should be used in text field when in place editing is supported by the platform
    ///
    /// #### Parameters
    ///
    /// - `aUseNativeTextInput`: the useNativeTextInput to set
    ///
    /// #### Deprecated
    ///
    /// this API is no longer useful and should be avoided
    public static void setUseNativeTextInput(boolean aUseNativeTextInput) {
        boolean changed = useNativeTextInput != aUseNativeTextInput;
        useNativeTextInput = aUseNativeTextInput;
        if (changed && Display.isInitialized()) {
            Form current = Display.getInstance().getCurrent();
            if (current != null) {
                current.repaint();
            }
            Desktop.getInstance().repaintWindows();
        }
    }

    /// Set the text that should appear on the clear softkey
    ///
    /// #### Parameters
    ///
    /// - `text`: localized text for the clear softbutton
    public static void setClearText(String text) {
        clearText = text;
    }

    /// Set the text that should appear on the T9 softkey
    ///
    /// #### Parameters
    ///
    /// - `text`: text for the T9 softbutton
    public static void setT9Text(String text) {
        t9Text = text;
    }

    /// Construct text field/area depending on whether native in place editing is supported
    ///
    /// #### Parameters
    ///
    /// - `text`: the text of the field
    ///
    /// - `columns`: - the number of columns
    ///
    /// #### Returns
    ///
    /// a text field if native in place editing is unsupported and a text area if it is
    public static TextArea create(String text, int columns) {
        if (Display.impl.isNativeInputSupported()) {
            return new TextArea(text, 1, columns);
        }
        return new TextField(text, columns);
    }

    /// Default factory method
    ///
    /// #### Returns
    ///
    /// a text field if native in place editing is unsupported and a text area if it is
    public static TextArea create() {
        return create(20);
    }

    /// Construct text field/area depending on whether native in place editing is supported
    ///
    /// #### Parameters
    ///
    /// - `columns`: - the number of columns
    ///
    /// #### Returns
    ///
    /// a text field if native in place editing is unsupported and a text area if it is
    public static TextArea create(int columns) {
        return create("", columns);
    }

    /// Construct text field/area depending on whether native in place editing is supported
    ///
    /// #### Parameters
    ///
    /// - `text`: the text of the field
    ///
    /// #### Returns
    ///
    /// a text field if native in place editing is unsupported and a text area if it is
    public static TextArea create(String text) {
        return create(text, 20);
    }

    private static synchronized void initInputModes() {
        if (inputModes != null) {
            return;
        }
        firstUppercaseInputMode.addElement("Abc");
        inputModes = new Hashtable();
        Hashtable upcase = new Hashtable();
        int dlen = DEFAULT_KEY_CODES.length;
        for (int iter = 0; iter < dlen; iter++) {
            upcase.put(Integer.valueOf('0' + iter), DEFAULT_KEY_CODES[iter]);
        }

        inputModes.put("ABC", upcase);

        Hashtable lowcase = new Hashtable();
        for (int iter = 0; iter < dlen; iter++) {
            lowcase.put(Integer.valueOf('0' + iter), DEFAULT_KEY_CODES[iter].toLowerCase());
        }
        inputModes.put("abc", lowcase);

        Hashtable numbers = new Hashtable();
        for (int iter = 0; iter < 10; iter++) {
            numbers.put(Integer.valueOf('0' + iter), "" + iter);
        }
        inputModes.put("123", numbers);
    }

    /// Adds a new inputmode hashtable with the given name and set of values
    ///
    /// #### Parameters
    ///
    /// - `name`: a unique display name for the input mode e.g. ABC, 123 etc...
    ///
    /// - `values`: @param values      The key for the hashtable is an Integer keyCode and the value
    /// is a String containing the characters to toggle between for the given keycode
    ///
    /// - `firstUpcase`: @param firstUpcase indicates if this input mode in an input mode used for the special
    /// case where the first letter is an upper case letter
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    public static void addInputMode(String name, Hashtable values, boolean firstUpcase) {
        initInputModes();
        inputModes.put(name, values);
        if (firstUpcase) {
            firstUppercaseInputMode.addElement(name);
        }
    }

    /// Returns the order in which input modes are toggled by default
    ///
    /// #### Returns
    ///
    /// the default order of the input mode
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    public static String[] getDefaultInputModeOrder() {
        return defaultInputModeOrder;
    }

    /// Sets the order in which input modes are toggled by default and allows
    /// disabling/hiding an input mode
    ///
    /// #### Parameters
    ///
    /// - `order`: the order for the input modes in all future created fields
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    public static void setDefaultInputModeOrder(String[] order) {
        defaultInputModeOrder = order;
    }

    /// Returns the symbol table for the device
    ///
    /// #### Returns
    ///
    /// the symbol table of the device for the symbol table input
    public static char[] getSymbolTable() {
        return symbolTable;
    }

    /// Sets the symbol table to show when the user clicks the symbol table key
    ///
    /// #### Parameters
    ///
    /// - `table`: the symbol table of the device for the symbol table input
    public static void setSymbolTable(char[] table) {
        symbolTable = table;
    }

    /// Indicates whether the menu of the form should be replaced with the T9/Clear
    /// commands for the duration of interactivity with the text field
    ///
    /// #### Returns
    ///
    /// true if the menu should be replaced
    public static boolean isReplaceMenuDefault() {
        return replaceMenuDefault;
    }

    /// Indicates whether the menu of the form should be replaced with the T9/Clear
    /// commands for the duration of interactivity with the text field
    ///
    /// #### Parameters
    ///
    /// - `replaceMenu`: true if the menu should be replaced
    public static void setReplaceMenuDefault(boolean replaceMenu) {
        replaceMenuDefault = replaceMenu;
    }

    /// Indicates whether the text field should try to auto detect qwerty and
    /// switch the qwerty device flag implicitly
    ///
    /// #### Returns
    ///
    /// true for qwerty auto detection
    public static boolean isQwertyAutoDetect() {
        return qwertyAutoDetect;
    }

    /// Indicates whether the text field should try to auto detect qwerty and
    /// switch the qwerty device flag implicitly
    ///
    /// #### Parameters
    ///
    /// - `v`: true for qwerty auto detection
    public static void setQwertyAutoDetect(boolean v) {
        qwertyAutoDetect = v;
    }

    /// The default value for the qwerty flag so it doesn't need setting for every
    /// text field individually.
    ///
    /// #### Returns
    ///
    /// true for qwerty devices
    public static boolean isQwertyDevice() {
        return qwertyDevice;
    }

    /// The default value for the qwerty flag so it doesn't need setting for every
    /// text field individually.
    ///
    /// #### Parameters
    ///
    /// - `v`: true for qwerty device
    public static void setQwertyDevice(boolean v) {
        qwertyDevice = v;
    }

    /// Key to change the input mode on the device
    ///
    /// #### Returns
    ///
    /// key to change the input mode
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    public static int getDefaultChangeInputModeKey() {
        return defaultChangeInputModeKey;
    }

    /// Key to change the input mode on the device
    ///
    /// #### Parameters
    ///
    /// - `k`: key to change the input mode
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    public static void setDefaultChangeInputModeKey(int k) {
        defaultChangeInputModeKey = k;
    }

    /// The default key for poping open the symbol dialog
    ///
    /// #### Returns
    ///
    /// the default key
    public static int getDefaultSymbolDialogKey() {
        return defaultSymbolDialogKey;
    }

    /// The default key for poping open the symbol dialog
    ///
    /// #### Parameters
    ///
    /// - `d`: new key value
    public static void setDefaultSymbolDialogKey(int d) {
        defaultSymbolDialogKey = d;
    }

    /// {@inheritDoc}
    @Override
    public boolean isEnableInputScroll() {
        return enableInputScroll;
    }

    /// Indicates whether text field input should scroll to the right side when no
    /// more room for the input is present.
    ///
    /// #### Parameters
    ///
    /// - `enableInputScroll`: true to enable scrolling to the side
    public void setEnableInputScroll(boolean enableInputScroll) {
        this.enableInputScroll = enableInputScroll;
    }

    /// Performs a backspace operation
    public void deleteChar() {

        String text = getText();

        if (text.length() > 0) {
            int cursorCharPosition = getCursorPosition();
            if (cursorCharPosition > 0) {
                int tmpCursorCharPosition = cursorCharPosition - 1;

                if (!overwriteMode) {
                    if (tmpCursorCharPosition == text.length()) {
                        text = text.substring(0, text.length() - 1);
                    } else {
                        text = text.substring(0, tmpCursorCharPosition) +
                                text.substring(tmpCursorCharPosition + 1);
                    }
                    super.setText(text);
                    commitChange();
                    fireDataChanged(DataChangedListener.REMOVED, tmpCursorCharPosition);
                }

                if (cursorCharPosition == 1) {
                    cursorX = 0;
                    cursorCharPosition = 0;
                } else {
                    setCursorPosition(tmpCursorCharPosition);
                }

            }
        }
    }

    /// Commit the changes made to the text field as a complete edit operation. This
    /// is used in a numeric keypad to allow the user to repeatedly press a number
    /// to change values.
    protected void commitChange() {
        pendingCommit = false;
        previousText = null;
        pressCount = 0;
    }

    /// {@inheritDoc}
    @Override
    public boolean isPendingCommit() {
        return pendingCommit;
    }

    /// The amount of time in milliseconds it will take for a change to get committed into
    /// the field.
    ///
    /// #### Returns
    ///
    /// the time for a commit timeout
    public int getCommitTimeout() {
        return commitTimeout;
    }

    /// The amount of time in milliseconds it will take for a change to get committed into
    /// the field.
    ///
    /// #### Parameters
    ///
    /// - `commitTimeout`: @param commitTimeout indicates the amount of time that should elapse for a commit
    /// to automatically occur
    public void setCommitTimeout(int commitTimeout) {
        this.commitTimeout = commitTimeout;
    }

    /// {@inheritDoc}
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    @Override
    public String getInputMode() {
        return inputMode;
    }

    /// Sets the current selected input mode matching one of the existing input
    /// modes
    ///
    /// #### Parameters
    ///
    /// - `inputMode`: @param inputMode the display name of the input mode by default the following modes
    /// are supported: Abc, ABC, abc, 123
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    public void setInputMode(String inputMode) {
        this.inputMode = inputMode;
        repaint();
    }

    /// Indicates whether the key changes the current input mode
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the code
    ///
    /// #### Returns
    ///
    /// true for the hash (#) key code
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    protected boolean isChangeInputMode(int keyCode) {
        return keyCode == defaultChangeInputModeKey;
    }

    @Override
    boolean showLightweightVKB() {
        return true;
    }

    /// {@inheritDoc}
    @Override
    public String[] getInputModeOrder() {
        return inputModeOrder;
    }

    /// Sets the order in which input modes are toggled and allows disabling/hiding
    /// an input mode
    ///
    /// #### Parameters
    ///
    /// - `order`: the order for the input modes in this field
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    public void setInputModeOrder(String[] order) {
        inputModeOrder = order;
        inputMode = order[0];
    }

    /// Used for the case of first sentence character should be upper case
    private String pickLowerOrUpper(String inputMode) {
        // check the character before the cursor..
        int pos = getCursorPosition() - 1;

        // we have input which has moved the cursor position further
        if (pendingCommit) {
            pos--;
        }
        String text = getText();
        if (pos >= text.length()) {
            pos = text.length() - 1;
        }
        while (pos > -1) {
            if (text.charAt(pos) == '.') {
                return inputMode.toUpperCase();
            }
            if (text.charAt(pos) != ' ') {
                return inputMode.toLowerCase();
            }
            pos--;
        }
        return inputMode.toUpperCase();
    }

    /// Returns the input mode for the ong click mode
    ///
    /// #### Returns
    ///
    /// returns 123 by default
    protected String getLongClickInputMode() {
        return "123";
    }

    /// Returns the character matching the given key code after the given amount
    /// of user presses
    ///
    /// #### Parameters
    ///
    /// - `pressCount`: number of times this keycode was pressed
    ///
    /// - `keyCode`: the actual keycode input by the user
    ///
    /// - `longClick`: does this click constitute a long click
    ///
    /// #### Returns
    ///
    /// @return the char mapping to this key or 0 if no appropriate char was found
    /// (navigation, input mode change etc...).
    protected char getCharPerKeyCode(int pressCount, int keyCode, boolean longClick) {
        initInputModes();
        String input = inputMode;

        // if this is a first letter uppercase input mode then we need to pick either
        // the upper case mode or the lower case mode...
        if (longClick) {
            input = getLongClickInputMode();
        } else {
            if (firstUppercaseInputMode.contains(input)) {
                input = pickLowerOrUpper(input);
            }
        }

        Hashtable mode = (Hashtable) inputModes.get(input);
        if (mode != null) {
            String s = (String) mode.get(Integer.valueOf(keyCode));
            if (s != null) {
                pressCount = pressCount % s.length();
                return s.charAt(pressCount);
            }
        }
        return 0;
    }

    /// Blocks the text area from opening the native text box editing on touchscreen click
    @Override
    void onClick() {
        if (useNativeTextInput && Display.getInstance().isNativeInputSupported()) {
            super.onClick();
        }
    }

    private void increaseCursor() {
        cursorX++;
        String txt = getCurrentTextLine();
        if (cursorX > txt.length() || cursorY >= getLines()) {
            if (isSingleLineTextArea()) {
                cursorX = 0;
                return;
            }
            cursorY++;
            if (cursorY > getLines()) {
                cursorY = 0;
                if (!isCursorPositionCycle()) {
                    cursorY = getLines();
                    cursorX = txt.length();
                }
            } else {
                cursorX = 0;
            }
        }
        updateScroll();
    }

    private void decreaseCursor() {
        cursorX--;
        if (cursorX < 0 || cursorY >= getLines()) {
            if (isSingleLineTextArea()) {
                cursorX = getCurrentTextLine().length();
                return;
            }
            cursorY--;
            if (cursorY < 0) {
                cursorY = getLines() - 1;
                if (!isCursorPositionCycle()) {
                    cursorY = 0;
                    cursorX = 0;
                }
            } else {
                cursorX = getTextAt(cursorY).length();
            }
        }
        updateScroll();
    }

    private void increaseCursorLine() {
        cursorY++;
        if (cursorY >= getLines()) {
            if (isCursorPositionCycle()) {
                cursorY = 0;
            } else {
                cursorY--;
            }
        }
        String line = getTextAt(cursorY);
        if (cursorX > line.length()) {
            cursorX = line.length();
        }
        updateScroll();
    }

    private void decreaseCursorLine() {
        cursorY--;
        if (cursorY < 0) {
            if (isCursorPositionCycle()) {
                cursorY = getLines() - 1;
            } else {
                cursorY++;
            }
        }
        String line = getTextAt(cursorY);
        if (cursorX > line.length()) {
            cursorX = line.length();
        }
        updateScroll();
    }

    private void updateScroll() {
        if (!isSingleLineTextArea() && isScrollableY()) {
            Font textFont = getStyle().getFont();
            int rowsGap = getRowsGap();
            int lineHeight = textFont.getHeight() + rowsGap;
            Rectangle rect = new Rectangle(getScrollX(), getCursorY() * lineHeight, getWidth(), lineHeight);
            scrollRectToVisible(rect, this);
        }
    }

    private InputMask inputMask;
    private DataChangedListener inputMaskListener;
    // the max size before a mask set its own, restored when the mask is removed
    private int maxSizeBeforeMask = -1;
    private boolean applyingMask;
    // caret insertChars is about to set, -1 outside insertChars
    private int insertCaret = -1;
    // caret a mask chose during insertChars, -1 when none reformatted the text
    private int maskedInsertCaret = -1;

    /// Formats the text against a mask as it is typed -- a phone number, an expiry
    /// date, a postal code. `getText()` answers the formatted text;
    /// `InputMask#unmask(String)` takes the literals back out.
    ///
    /// #### Parameters
    ///
    /// - `mask`: the mask, or null to remove it and restore the maximum size
    ///   the field had before a mask was set
    public void setInputMask(InputMask mask) {
        if (inputMaskListener != null) {
            removeDataChangedListener(inputMaskListener);
            inputMaskListener = null;
        }
        if (mask == null) {
            if (inputMask != null && maxSizeBeforeMask >= 0) {
                setMaxSize(maxSizeBeforeMask);
                maxSizeBeforeMask = -1;
            }
            inputMask = null;
            return;
        }
        if (inputMask == null) {
            maxSizeBeforeMask = getMaxSize();
        }
        inputMask = mask;
        setMaxSize(mask.getLength());
        inputMaskListener = new DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                reapplyInputMask();
            }
        };
        addDataChangedListener(inputMaskListener);
        reapplyInputMask();
    }

    /// The mask set with `#setInputMask(InputMask)`.
    ///
    /// #### Returns
    ///
    /// the mask, or null
    public InputMask getInputMask() {
        return inputMask;
    }

    private void reapplyInputMask() {
        if (applyingMask || inputMask == null) {
            return;
        }
        String t = getText();
        String f = inputMask.apply(t);
        if (f.equals(t)) {
            return;
        }
        InputMask applied = inputMask;
        // while insertChars runs the caret has not moved past the typed text yet,
        // so map the caret it is about to take; otherwise map the current one
        int rawCaret = insertCaret >= 0 ? insertCaret : getCursorPosition();
        if (rawCaret < 0 || (insertCaret < 0 && !hasFocus())) {
            rawCaret = t.length();
        }
        int caret = inputMask.caretFor(t, rawCaret, f);
        applyingMask = true;
        try {
            setText(f);
            setCursorPosition(caret);
            if (insertCaret >= 0) {
                maskedInsertCaret = caret;
            }
        } finally {
            applyingMask = false;
        }
        // a data listener may swap the mask while this text is set (a card field
        // changes grouping with the brand); format again against the new one
        if (inputMask != applied) { //NOPMD CompareObjectsWithEquals
            reapplyInputMask();
        }
    }

    private void updateCursorLocation(int pos) {
        if (isSingleLineTextArea()) {
            cursorX = pos;
            return;
        }
        String text = getText();
        String currentLine = "";
        int currentLineLength = 0;
        int numOfChars = 0;
        int currentY = 0;
        while (numOfChars <= pos && currentY < getLines()) {
            currentLine = getTextAt(currentY);
            currentLineLength = currentLine.length();
            if (numOfChars + currentLineLength < text.length() &&
                    (text.charAt(numOfChars + currentLineLength) == '\n' ||
                            text.charAt(numOfChars + currentLineLength) == ' ')) {
                currentLineLength++;
            }
            numOfChars += currentLineLength;
            currentY++;
        }
        cursorY = Math.max(0, currentY - 1);
        cursorX = currentLineLength - (numOfChars - pos);
        if (cursorX == currentLineLength && currentLineLength > currentLine.length()) {
            cursorX--;
        }
    }

    private String getCurrentTextLine() {
        if (isSingleLineTextArea()) {
            return getText();
        }
        return getTextAt(getCursorY());
    }

    private void moveCursor(int game) {
        if (handlesInput()) {

            if (game == keyFwd) {
                increaseCursor();
                repaint();
            } else if (game == keyBack) {
                decreaseCursor();
                repaint();
            }

            if (!isSingleLineTextArea()) {
                if (game == Display.GAME_UP) {
                    decreaseCursorLine();
                    repaint();
                } else if (game == Display.GAME_DOWN) {
                    increaseCursorLine();
                    repaint();
                }
            }
        }

    }

    /// {@inheritDoc}
    @Override
    public int getCursorPosition() {
        String txt = getText();
        if (txt == null || txt.length() == 0) {
            updateCursorLocation(0);
            return 0;
        }
        if (cursorX == -1) {
            updateCursorLocation(getText().length());
        }
        if (isSingleLineTextArea()) {
            return getCursorX();
        }

        int pos = 0;
        int line = 0;
        while (line < cursorY && line < getLines()) {
            String l = getTextAt(line);
            pos += l.length();
            if (pos < txt.length() && (txt.charAt(pos) == '\n' ||
                    txt.charAt(pos) == ' ')) {
                pos++;
            }
            line++;
        }
        return Math.min(getText().length(), pos + cursorX);
    }

    /// Sets the position of the cursor char position
    ///
    /// #### Parameters
    ///
    /// - `pos`: the cursor position
    public void setCursorPosition(int pos) {
        if (pos < -1) {
            throw new IllegalArgumentException("Illegal cursor position: " + pos);
        }
        pos = Math.min(pos, getText().length());
        pos = Math.max(0, pos);
        updateCursorLocation(pos);
    }

    /// {@inheritDoc}
    @Override
    public int getCursorY() {
        return cursorY;
    }

    /// {@inheritDoc}
    @Override
    public int getCursorX() {
        return cursorX;
    }

    /// {@inheritDoc}
    @Override
    public void setText(String text) {
        super.setText(text);
        if (text != null) {
            int pos = getCursorPosition();
            if (pos < 0) {
                pos = text.length();
            } else {
                if (pos > text.length()) {
                    pos = text.length();
                }
            }
            setCursorPosition(pos);
        } else {
            setCursorPosition(0);
        }
    }

    /// Clears the text from the TextField
    public void clear() {
        if (isEditing()) {
            stopEditing();
            setText("");
            commitChange();
            startEditingAsync();
        } else {
            setText("");
            commitChange();
        }
    }

    /// Invoked on a long click by the user
    private void longClick(int keyCode) {
        longClick = true;
        keyReleaseOrLongClick(keyCode, true);
        moveCursor(Display.getInstance().getGameAction(keyCode));
    }

    /// Returns true if this is the clear key on the device, many devices don't contain
    /// a clear key and even in those that contain it this might be an issue
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the key code that might be the clear key
    ///
    /// #### Returns
    ///
    /// true if this is the clear key.
    protected boolean isClearKey(int keyCode) {
        return keyCode == MenuBar.clearSK || keyCode == MenuBar.backspaceSK;
    }

    /// {@inheritDoc}
    @Override
    protected void longKeyPress(int keyCode) {
        if (isClearKey(keyCode)) {
            setText("");
        }
    }

    /// {@inheritDoc}
    @Override
    public boolean isQwertyInput() {
        if (!qwertyInitialized) {
            qwertyInitialized = true;
            int type = Display.getInstance().getKeyboardType();
            if (type == Display.KEYBOARD_TYPE_UNKNOWN) {
                qwerty = qwertyDevice;
            } else {
                qwerty = type == Display.KEYBOARD_TYPE_QWERTY ||
                        type == Display.KEYBOARD_TYPE_VIRTUAL;
                if (!qwertyDevice) {
                    qwertyDevice = qwerty;
                }
            }
        }
        return qwerty;
    }

    /// True is this is a qwerty device or a device that is currently in
    /// qwerty mode.
    ///
    /// #### Parameters
    ///
    /// - `qwerty`: the value of qwerty mode
    public void setQwertyInput(boolean qwerty) {
        this.qwerty = qwerty;
    }

    /// Returns true if the given input mode should commit immediately or
    /// wait for the commit timeout
    ///
    /// #### Parameters
    ///
    /// - `mode`: the input mode
    ///
    /// #### Returns
    ///
    /// returns true for input mode 123 by default
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    protected boolean isImmediateInputMode(String mode) {
        return "123".equals(mode);
    }

    private boolean keyReleaseOrLongClick(int keyCode, boolean longClick) {
        // user pressed a different key, autocommit everything
        if (lastKeyCode != keyCode && pendingCommit) {
            commitChange();
        }
        lastKeyCode = keyCode;
        boolean isClearKey = isClearKey(keyCode);
        int pos = getCursorPosition();
        if (isQwertyInput() && !isClearKey) {
            if (keyCode > 0) {
                if (previousText == null) {
                    previousText = getText();
                }
                if (pos < 0) {
                    pos = 0;
                    setCursorPosition(pos);
                }

                insertChars("" + (char) keyCode);
                commitChange();
                fireDataChanged(DataChangedListener.ADDED, pos);
                return true;
            }
        } else {
            char c = getCharPerKeyCode(pressCount, keyCode, longClick);
            if (c != 0) {
                String text;
                if (previousText == null) {
                    previousText = getText();
                }
                if (!pendingCommit) {
                    insertChars("" + c);
                    pendingCommit = true;
                    pressCount++;
                } else {
                    if (overwriteMode) {
                        //neutralize incrementation within *insertChars*
                        decreaseCursor();
                        //overwrite the character of previous keystroke
                        insertChars("" + c);
                        pressCount++;
                    } else {
                        if (pos > 0 && pos < getMaxSize() &&
                                previousText.length() < getMaxSize() &&
                                validChar("" + c)) {
                            text = previousText.substring(0, pos - 1) + c +
                                    previousText.substring(pos - 1);
                            pendingCommit = true;
                            pressCount++;
                            super.setText(text);
                        }
                    }
                }

                if (isImmediateInputMode(inputMode)) {
                    commitChange();
                    fireDataChanged(DataChangedListener.ADDED, pos);
                } else {
                    if (pressCount == 1) {
                        fireDataChanged(DataChangedListener.ADDED, pos);
                    } else {
                        fireDataChanged(DataChangedListener.CHANGED, pos);
                    }
                }
                return true;
            }
        }

        if (isChangeInputMode(keyCode)) {
            int ilen = inputModeOrder.length;
            for (int iter = 0; iter < ilen; iter++) {
                if (inputModeOrder[iter].equals(inputMode)) {
                    iter++;
                    if (iter < inputModeOrder.length) {
                        setInputMode(inputModeOrder[iter]);
                    } else {
                        setInputMode(inputModeOrder[0]);
                    }
                    return true;
                }
            }
            return true;
        }
        if (isClearKey) {
            if (longClick) {
                // long click on the clear key should erase the field entirely
                setText("");
                commitChange();
            } else {
                deleteChar();
            }
            return true;
        }
        if (isSymbolDialogKey(keyCode)) {
            showSymbolDialog();
            return true;
        }
        return false;
    }

    /// This method is responsible for adding a character into the field and is
    /// the focal point for all input. It can be overriden to prevent a particular
    /// char from insertion or provide a different behavior for char insertion.
    /// It is the responsibility of this method to shift the cursor and invoke
    /// setText...
    ///
    /// This method accepts a string for the more elaborate cases such as multi-char
    /// input and paste.
    ///
    /// #### Parameters
    ///
    /// - `c`: character for insertion
    ///
    /// #### Deprecated
    ///
    /// input modes are a feature phone holdover; this is ignored on every supported platform
    public void insertChars(String c) {
        String currentText = getText();
        //if the contraint is numeric only, don't insert a char that isn't
        //numeric
        if (!validChar(c)) {
            return;
        }
        int pos = getCursorPosition() + 1;
        insertCaret = pos - 1 + c.length();
        maskedInsertCaret = -1;
        try {
            if (overwriteMode && pos <= currentText.length()) {
                setText(currentText.substring(0, pos - 1) + c +
                        currentText.substring(pos));
            } else {
                if (currentText.length() + c.length() > getMaxSize()) {
                    return;
                }
                setText(currentText.substring(0, pos - 1) + c +
                        currentText.substring(pos - 1));
            }
        } finally {
            insertCaret = -1;
        }
        if (maskedInsertCaret >= 0) {
            // the mask reformatted the text and already placed the caret after
            // what was typed; moving it again would skip past a literal
            setCursorPosition(maskedInsertCaret);
            maskedInsertCaret = -1;
            return;
        }
        if (c.length() > 1) {
            pos += c.length() - 1;
            //update cursor to the end.
            setCursorPosition(pos);
            return;
        }
        increaseCursor();
    }

    /// Checks if the candidate input is valid for this TextField
    ///
    /// #### Parameters
    ///
    /// - `c`: the String to insert
    ///
    /// #### Returns
    ///
    /// true if the String is valid
    public boolean validChar(String c) {
        // The base type, not the whole constraint. Every modifier -- PASSWORD, SENSITIVE,
        // NON_PREDICTIVE, USERNAME, UPPERCASE, ONE_TIME_CODE -- is a bit above the base,
        // and comparing the whole value meant a single one of them turned a numeric field
        // back into a field that took anything. Every other consumer of a constraint in
        // the framework already masks; these comparisons were simply left behind.
        int constraint = getConstraint() & 0xffff;
        if (constraint == TextArea.NUMERIC) {
            return c.charAt(0) >= '0' && c.charAt(0) <= '9';
        } else if (constraint == TextArea.PHONENUMBER) {
            return (c.charAt(0) >= '0' && c.charAt(0) <= '9') || c.charAt(0) == '+';
        } else if (constraint == TextArea.DECIMAL) {
            return (c.charAt(0) >= '0' && c.charAt(0) <= '9') || c.charAt(0) == '+' || c.charAt(0) == '-' || c.charAt(0) == '.' || c.charAt(0) == ',';
        }

        return true;
    }

    /// Invoked to show the symbol dialog, this method can be overriden by subclasses to
    /// manipulate the symbol table
    protected void showSymbolDialog() {
        Command cancel = new Command(getUIManager().localize("cancel", "Cancel"));
        Command r = Dialog.show("", createSymbolTable(), cancel);
        if (r != null && r != cancel) { //NOPMD CompareObjectsWithEquals
            insertChars(r.getCommandName());
        }
    }

    /// Creates a symbol table container used by the showSymbolDialog method.
    /// This method is designed for subclases to override and customize.
    ///
    /// #### Returns
    ///
    /// container for the symbol table.
    protected Container createSymbolTable() {
        char[] symbolArray = getSymbolTable();
        Container symbols = new Container(new GridLayout(symbolArray.length / 5, 5));
        int slen = symbolArray.length;
        for (int iter = 0; iter < slen; iter++) {
            Button button = new Button(new Command("" + symbolArray[iter]));
            button.setUIID("VKBButton");
            button.setAlignment(CENTER);
            symbols.addComponent(button);
        }
        return symbols;
    }

    /// {@inheritDoc}
    @Override
    public void keyReleased(int keyCode) {
        if (useNativeTextInput && Display.getInstance().isNativeInputSupported()) {
            super.keyReleased(keyCode);
            return;
        }
        if (!isEditable()) {
            return;
        }
        pressedAndNotReleased = false;
        releaseTime = System.currentTimeMillis();
        if (!longClick) {
            if (keyReleaseOrLongClick(keyCode, false)) {
                return;
            }
        }
        longClick = false;
        super.keyReleased(keyCode);
    }

    /// The amount of time considered as a "long click" causing the long click method
    /// to be invoked.
    ///
    /// #### Returns
    ///
    /// currently defaults to 800
    protected int getLongClickDuration() {
        return 800;
    }

    /// Returns true if the cursor should cycle to the beginning of the text when the
    /// user navigates beyond the edge of the text and visa versa.
    ///
    /// #### Returns
    ///
    /// true by default
    protected boolean isCursorPositionCycle() {
        return true;
    }

    /// Returns true if this keycode is the one mapping to the symbol dialog popup
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the keycode to check
    ///
    /// #### Returns
    ///
    /// true if this is the star symbol *
    protected boolean isSymbolDialogKey(int keyCode) {
        return keyCode == defaultSymbolDialogKey;
    }

    /// {@inheritDoc}
    @Override
    protected void deinitialize() {
        deregisterFromAnimation();
        // if the text field is removed without restoring the commands we need to restore them
        if (handlesInput()) {
            TopLevelContainer f = getTopLevelContainer();
            if (useSoftkeys) {
                removeCommands(DELETE_COMMAND, T9_COMMAND, originalClearCommand);
            } else {
                // Form only: the clear command lives on the soft button bar, which a
                // Window has no equivalent of -- commands there reach the desktop menu
                // instead. Nothing to restore when there is no such bar.
                if (f != null) {
                    f.asContainer().setClearCommandInternal(originalClearCommand);
                }
                originalClearCommand = null;
            }
            pressedAndNotReleased = false;
            setHandlesInput(false);
        }
        super.deinitialize();
    }

    /// {@inheritDoc}
    @Override
    public void setEditable(boolean b) {
        super.setEditable(b);
        if (!b && handlesInput()) {
            setHandlesInput(false);
            if (useSoftkeys) {
                removeCommands(DELETE_COMMAND, T9_COMMAND, originalClearCommand);
            } else {
                Form f = getComponentForm();
                // Null inside a Window by design. The clear command lives on a Form's
                // MenuBar, which a Window has none of, so there is nothing to restore
                // there -- but dereferencing it threw out of an ordinary click.
                if (f != null) {
                    f.setClearCommand(originalClearCommand);
                }
                originalClearCommand = null;
            }
            pressedAndNotReleased = false;
        }
    }

    /// {@inheritDoc}
    @Override
    public void keyRepeated(int keyCode) {
        if (useNativeTextInput && Display.getInstance().isNativeInputSupported()) {
            super.keyRepeated(keyCode);
            return;
        }
        // the default implementation interfears with long press
        if (isQwertyInput()) {
            super.keyRepeated(keyCode);
        }
    }

    /// {@inheritDoc}
    @Override
    public void keyPressed(int keyCode) {
        setSuppressActionEvent(false);
        if (useNativeTextInput && Display.getInstance().isNativeInputSupported()) {
            super.keyPressed(keyCode);
            return;
        }
        if (!isEditable()) {
            return;
        }
        pressedAndNotReleased = true;
        pressedKeyCode = keyCode;
        pressTime = System.currentTimeMillis();

        // try to autodetect a qwerty device
        if (qwertyAutoDetect) {
            if ((!qwerty) && ((keyCode >= 'a' && keyCode <= 'z') || (keyCode >= 'A' && keyCode <= 'Z'))) {
                qwertyDevice = true;
                qwerty = true;
            }
        }

        if ((!handlesInput()) && isEditingTrigger(keyCode)) {
            setHandlesInput(true);
            if (useSoftkeys) {
                T9_COMMAND.setDisposesDialog(false);
                DELETE_COMMAND.setDisposesDialog(false);
                originalClearCommand = installCommands(DELETE_COMMAND, T9_COMMAND);
            } else {
                Form f = getComponentForm();
                if (f != null) {
                    originalClearCommand = f.getClearCommand();
                    f.setClearCommand(DELETE_COMMAND);
                }
            }
            return;
        }

        moveCursor(Display.getInstance().getGameAction(keyCode));

        if (handlesInput() && isEditingEndTrigger(keyCode)) {
            setHandlesInput(false);
            if (useSoftkeys) {
                removeCommands(DELETE_COMMAND, T9_COMMAND, originalClearCommand);
            } else {
                Form f = getComponentForm();
                if (f != null) {
                    f.setClearCommand(originalClearCommand);
                    originalClearCommand = null;
                }
            }
            fireActionEvent();
            return;
        } else {
            if (handlesInput()) {
                return;
            }
        }
        super.keyPressed(keyCode);
    }

    /// Installs the clear and t9 commands onto the parent form, this method can
    /// be overriden to provide device specific placement for these commands
    ///
    /// #### Parameters
    ///
    /// - `clear`: the clear command
    ///
    /// - `t9`: the t9 command
    ///
    /// #### Returns
    ///
    /// @return clear command already installed in the form if applicable, none if no
    /// clear command was installed before or not applicable.
    protected Command installCommands(Command clear, Command t9) {
        Form f = getComponentForm();
        if (f != null) {
            Command original = f.getClearCommand();
            if (original instanceof CommandHandler) {
                original = originalClearCommand;
            }
            if (replaceMenu && originalCommands == null) {
                originalCommands = new Command[f.getCommandCount()];
                int olen = originalCommands.length;
                for (int iter = 0; iter < olen; iter++) {
                    originalCommands[iter] = f.getCommand(iter);
                }
                f.removeAllCommands();
                if (Display.getInstance().isThirdSoftButton()) {
                    getComponentForm().getMenuBar().addSelectCommand(getSelectCommandText());
                    selectCommand = getComponentForm().getCommand(0);
                }
            }


            f.addCommand(clear, 0);
            f.addCommand(t9, 0);
            f.setClearCommand(clear);
            f.revalidate();
            return original;
        }
        return null;
    }

    /// {@inheritDoc}
    @Override
    protected boolean isSelectableInteraction() {
        return true;
    }

    /// {@inheritDoc}
    @Override
    protected void fireClicked() {
        if (useNativeTextInput && Display.getInstance().isNativeInputSupported()) {
            super.fireClicked();
            return;
        }
        if ((!handlesInput())) {
            setHandlesInput(true);
            if (useSoftkeys) {
                T9_COMMAND.setDisposesDialog(false);
                DELETE_COMMAND.setDisposesDialog(false);
                originalClearCommand = installCommands(DELETE_COMMAND, T9_COMMAND);
            } else {
                Form f = getComponentForm();
                // See above: no MenuBar in a Window, so no clear command to take over.
                if (f != null) {
                    originalClearCommand = f.getClearCommand();
                    f.setClearCommand(DELETE_COMMAND);
                }
            }
            return;
        }
        if (handlesInput()) {
            setHandlesInput(false);
            if (useSoftkeys) {
                removeCommands(DELETE_COMMAND, T9_COMMAND, originalClearCommand);
            } else {
                Form f = getComponentForm();
                // Null inside a Window by design. The clear command lives on a Form's
                // MenuBar, which a Window has none of, so there is nothing to restore
                // there -- but dereferencing it threw out of an ordinary click.
                if (f != null) {
                    f.setClearCommand(originalClearCommand);
                }
                originalClearCommand = null;
            }
            fireActionEvent();
        }
    }

    /// Removes the clear and t9 commands from the parent form, this method can
    /// be overriden to provide device specific placement for these commands
    ///
    /// #### Parameters
    ///
    /// - `clear`: the clear command
    ///
    /// - `t9`: the t9 command
    ///
    /// - `originalClear`: the command originally assigned as the clear command (or null if no command was assigned before)
    protected void removeCommands(Command clear, Command t9, Command originalClear) {
        Form f = getComponentForm();
        if (f != null) {
            f.removeCommand(clear);
            f.removeCommand(t9);
            if (selectCommand != null) {
                f.removeCommand(selectCommand);
            }
            f.setClearCommand(originalClearCommand);
            if (replaceMenu && originalCommands != null) {
                int olen = originalCommands.length;
                for (int iter = olen - 1; iter >= 0; iter--) {
                    f.addCommand(originalCommands[iter]);
                }
                originalCommands = null;
            }
            f.revalidate();
        }
    }

    @Override
    void focusLostInternal() {
        // we don't call super to avoid the text area blocking the scrolling
        stopComponentLableTicker();

        if (handlesInput() || pressedAndNotReleased || pendingCommit) {
            setHandlesInput(false);
            Form f = getComponentForm();
            if (f != null) {
                if (useSoftkeys) {
                    removeCommands(DELETE_COMMAND, T9_COMMAND, originalClearCommand);
                } else {
                    f.setClearCommand(originalClearCommand);
                }
            }
            releaseTime = System.currentTimeMillis();
            commitChange();
            pressedAndNotReleased = false;
            longClick = false;
        }
        if (isEditing()) {
            fireActionEvent();
            setSuppressActionEvent(true);
        }
        Form f = getComponentForm();
        if (f != null) {
            // prevent the VKB folding in case we are moving from one text component to another
            if (f.getFocused() instanceof TextField) {
                return;
            }
            if (f.getFocused() instanceof TextArea && Display.getInstance().isNativeInputSupported()) {
                return;
            }
            Display.getInstance().setShowVirtualKeyboard(false);
        }

    }

    @Override
    void focusGainedInternal() {
        setSuppressActionEvent(false);
        startComponentLableTicker();
        releaseTime = System.currentTimeMillis();
        pressedAndNotReleased = false;
        longClick = false;
    }

    /// Indicates whether the given key code should be ignored or should trigger
    /// editing, by default fire or any numeric key should trigger editing implicitly.
    /// This method is only called when handles input is false.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the keycode passed to the keyPressed method
    ///
    /// #### Returns
    ///
    /// true if this key code should cause a switch to editing mode.
    protected boolean isEditingTrigger(int keyCode) {
        if (!isEditable()) {
            return false;
        }
        int gk = Display.getInstance().getGameAction(keyCode);
        if (isQwertyInput()) {
            return keyCode > 0 || (gk == Display.GAME_FIRE) || isClearKey(keyCode) || isEnterKey(keyCode)
                    || (leftAndRightEditingTrigger && ((gk == Display.GAME_LEFT) || (gk == Display.GAME_RIGHT)));
        }
        return (keyCode >= '0' && keyCode <= '9') || isClearKey(keyCode) ||
                (gk == Display.GAME_FIRE)
                || (leftAndRightEditingTrigger && ((gk == Display.GAME_LEFT) || (gk == Display.GAME_RIGHT)));
    }

    /// Indicates whether the given key code should be ignored or should trigger
    /// cause editing to end. By default the fire key, up or down will trigger
    /// the end of editing.
    ///
    /// #### Parameters
    ///
    /// - `keyCode`: the keycode passed to the keyPressed method
    ///
    /// #### Returns
    ///
    /// true if this key code should cause a switch to editing mode.
    protected boolean isEditingEndTrigger(int keyCode) {
        int k = Display.getInstance().getGameAction(keyCode);
        boolean endTrigger = false;
        if (isQwertyInput()) {
            if (isSingleLineTextArea()) {
                endTrigger = keyCode < 0 && (k == Display.GAME_FIRE || k == Display.GAME_UP || k == Display.GAME_DOWN || isEnterKey(keyCode));
            } else {
                endTrigger = keyCode < 0 && (k == Display.GAME_FIRE);
            }
        } else {
            if (isSingleLineTextArea()) {
                endTrigger = (k == Display.GAME_FIRE || k == Display.GAME_UP || k == Display.GAME_DOWN);
            } else {
                endTrigger = (k == Display.GAME_FIRE);
            }
        }
        return endTrigger;
    }

    /// {@inheritDoc}
    @Override
    public void paint(Graphics g) {

        //the native input will show the string.
        if (useNativeTextInput && Display.impl.isNativeEditorVisible(this, g)) {
            if (!Display.impl.nativeEditorPaintsHint()) {
                paintHint(g);
            }
            return;
        }

        UIManager manager = getUIManager();
        manager.getLookAndFeel().drawTextField(g, this);

        if (drawCursor && hasFocus() && isEditable()) {
            manager.getLookAndFeel().drawTextFieldCursor(g, this);
        }

        paintHint(g);
    }

    /// {@inheritDoc}
    @Override
    protected Dimension calcPreferredSize() {
        if (isSingleLineTextArea()) {
            return getUIManager().getLookAndFeel().getTextFieldPreferredSize(this);
        } else {
            return getUIManager().getLookAndFeel().getTextAreaSize(this, true);
        }
    }

    /// {@inheritDoc}
    @Override
    void initComponentImpl() {
        super.initComponentImpl();
        boolean rtl = isRTL();
        keyFwd = rtl ? Display.GAME_LEFT : Display.GAME_RIGHT;
        keyBack = rtl ? Display.GAME_RIGHT : Display.GAME_LEFT;

        registerForAnimation();
    }

    /// The amount of time in milliseconds in which the cursor is visible
    ///
    /// #### Returns
    ///
    /// time for the cursor to stay "on"
    public int getCursorBlinkTimeOn() {
        return blinkOnTime;
    }

    /// The amount of time in milliseconds in which the cursor is visible
    ///
    /// #### Parameters
    ///
    /// - `time`: for the cursor to stay "on"
    public void setCursorBlinkTimeOn(int time) {
        blinkOnTime = time;
    }

    /// The amount of time in milliseconds in which the cursor is invisible
    ///
    /// #### Returns
    ///
    /// time for the cursor to stay "off"
    public int getCursorBlinkTimeOff() {
        return blinkOffTime;
    }

    /// The amount of time in milliseconds in which the cursor is invisible
    ///
    /// #### Parameters
    ///
    /// - `time`: for the cursor to stay "off"
    public void setCursorBlinkTimeOff(int time) {
        blinkOffTime = time;
    }

    /// {@inheritDoc}
    @Override
    public boolean animate() {
        boolean ani = super.animate();

        // while native editing we don't need the cursor animations
        if (Display.getInstance().isNativeEditorVisible(this)) {
            return ani;
        }
        if (hasFocus() && isVisible()) {
            long currentTime = AnimationTime.now();
            if (drawCursor) {
                if ((currentTime - cursorBlinkTime) > blinkOnTime) {
                    cursorBlinkTime = currentTime;
                    drawCursor = false;
                    return true;
                }
            } else {
                if ((currentTime - cursorBlinkTime) > blinkOffTime) {
                    cursorBlinkTime = currentTime;
                    drawCursor = true;
                    return true;
                }
            }
            if (pressedAndNotReleased) {
                if (currentTime - pressTime >= getLongClickDuration()) {
                    pressedAndNotReleased = false;
                    longClick(pressedKeyCode);
                }
            } else {
                if (pendingCommit && currentTime - releaseTime > commitTimeout) {
                    commitChange();
                }
            }
        } else {
            drawCursor = false;
        }
        return ani;
    }

    /// {@inheritDoc}
    @Override
    public void pointerReleased(int x, int y) {
        if (useNativeTextInput && Display.getInstance().isNativeInputSupported()) {
            super.pointerReleased(x, y);
            return;
        }

        // unlike text area the text field supports shifting the cursor with the touch screen
        int lineHeight = getStyle().getFont().getHeight() + getRowsGap();
        int line = (y - getAbsoluteY()) / lineHeight;
        cursorY = line;
        cursorY = Math.min(cursorY, getLines() - 1);
        cursorY = Math.max(cursorY, 0);
        String text = getTextAt(cursorY);
        int textLength = text.length();
        int position = 0;
        Font f = getStyle().getFont();
        // Relative to the field for the caret, while super still gets the absolute point.
        int relX = x - getAbsoluteX();
        for (int iter = 0; iter < textLength; iter++) {
            int width = f.substringWidth(text, 0, iter);
            if (relX > width) {
                position = iter;
            } else {
                break;
            }
        }
        if (position == textLength - 1) {
            if (f.stringWidth(text) < relX) {
                position = textLength;
            }
        }
        cursorX = position;
        // No early return for an uneditable field: TextArea.pointerReleased already refuses to
        // edit one, and skipping it also skipped Component.pointerReleased, so the field's
        // pointer-released listeners never fired. SecureKeyboard opens from exactly that listener.
        super.pointerReleased(x, y);
    }

    /// When set to true softkeys are used to enable delete functionality
    ///
    /// #### Returns
    ///
    /// true if softkeys should be used
    public boolean isUseSoftkeys() {
        return useSoftkeys;
    }

    /// When set to true softkeys are used to enable delete functionality
    ///
    /// #### Parameters
    ///
    /// - `useSoftkeys`: true if softkeys should be used
    public void setUseSoftkeys(boolean useSoftkeys) {
        this.useSoftkeys = useSoftkeys;
    }

    /// {@inheritDoc}
    @Override
    void onEditComplete(String text) {
        super.onEditComplete(text);
        setCursorPosition(text.length());
    }

    /// Indicates whether the menu of the form should be replaced with the T9/Clear
    /// commands for the duration of interactivity with the text field
    ///
    /// #### Returns
    ///
    /// true if the menu should be replaced
    public boolean isReplaceMenu() {
        return replaceMenu;
    }

    /// Indicates whether the menu of the form should be replaced with the T9/Clear
    /// commands for the duration of interactivity with the text field
    ///
    /// #### Parameters
    ///
    /// - `replaceMenu`: true if the menu should be replaced
    public void setReplaceMenu(boolean replaceMenu) {
        this.replaceMenu = replaceMenu;
    }

    /// Indicates that this is the overwrite mode
    ///
    /// #### Returns
    ///
    /// true if input with overwrite characters
    public boolean isOverwriteMode() {
        return overwriteMode;
    }

    /// Indicates that this is the overwrite mode
    ///
    /// #### Parameters
    ///
    /// - `overwriteMode`: set to true if input with overwrite characters
    public void setOverwriteMode(boolean overwriteMode) {
        this.overwriteMode = overwriteMode;
    }

    /// Indicates whether the left/right keys will trigger editing, this is true by default.
    /// Left and right key edit trigger might be disabled for cases such as text field
    /// positioned horizontally one next to the other.
    ///
    /// #### Returns
    ///
    /// leftAndRightEditingTrigger Indicates whether the left/right keys will trigger editing
    public boolean isLeftAndRightEditingTrigger() {
        return leftAndRightEditingTrigger;
    }

    /// Indicates whether the left/right keys will trigger editing, this is true by default.
    /// Left and right key edit trigger might be disabled for cases such as text field
    /// positioned horizontally one next to the other.
    ///
    /// #### Parameters
    ///
    /// - `leftAndRightEditingTrigger`: Indicates whether the left/right keys will trigger editing
    public void setLeftAndRightEditingTrigger(boolean leftAndRightEditingTrigger) {
        this.leftAndRightEditingTrigger = leftAndRightEditingTrigger;
    }

    // setAlignment(int) used to be overridden here purely to throw
    // IllegalArgumentException for Component.CENTER. That block is gone; the
    // override is no longer needed because the parent TextArea.setAlignment
    // already routes to Style.setAlignment and the rendering pipeline handles
    // CENTER identically to LEFT/RIGHT. Removing the override also keeps PMD
    // happy (UselessOverridingMethod). See #1511.

    /// {@inheritDoc}
    @Override
    protected TextSelection.Spans calculateTextSelectionSpan(TextSelection sel) {
        return getUIManager().getLookAndFeel().calculateTextFieldSpan(sel, this);
    }

    class CommandHandler extends Command {
        CommandHandler(String title, int id) {
            super(title, id);
        }

        @Override
        public void actionPerformed(ActionEvent ev) {
            ev.consume();
            switch (getId()) {
                case 1:
                    // key press for activating clear causes keyRelease never to be
                    // called triggering a long click, this code disables the long click
                    releaseTime = System.currentTimeMillis();
                    pressedAndNotReleased = false;
                    longClick = false;
                    deleteChar();
                    break;
                case 2:
                    ev.consume();
                    editString();
                    break;
                default:
                    break;
            }
        }
    }


}
