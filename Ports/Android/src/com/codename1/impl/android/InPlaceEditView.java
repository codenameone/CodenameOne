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
package com.codename1.impl.android;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.ResultReceiver;
import android.text.Selection;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.text.method.KeyListener;
import android.text.method.PasswordTransformationMethod;
import android.util.Log;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.codename1.io.Util;
import com.codename1.ui.Accessor;

import com.codename1.ui.Component;
import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Font;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.plaf.Style;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
//import java.util.Timer;
//import java.util.TimerTask;
//import java.util.logging.Level;
//import java.util.logging.Logger;

public class InPlaceEditView extends FrameLayout{

    private static final String TAG = "InPlaceEditView";
    public static final int REASON_UNDEFINED = 0;
    public static final int REASON_IME_ACTION = 1;
    public static final int REASON_TOUCH_OUTSIDE = 2;
    public static final int REASON_SYSTEM_KEY = 3;

    // The native Android edit-box to place over Codename One's edit-component
    private EditView mEditText = null;
    private EditView mLastEditText = null;
    // The Codename One edit-component we're editing
    // The EditText's layout parameters
    private FrameLayout.LayoutParams mEditLayoutParams;
    // Reference to the system's input method manager
    private InputMethodManager mInputManager;
    // True while editing is in progress
    private static boolean mIsEditing = false;
    private static Object editingLock = new Object();
    private static boolean waitingForSynchronousEditingCompletion = false;
    // True from the moment an edit is asked for until its native field is up. Guarded by
    // editingLock: set on the EDT, cleared on the UI thread.
    private static boolean editStarting;
    // The keys that reached the application's view while a native field was being opened,
    // or while Codename One might still open one (CodenameOneView.armKeyBarrier), in the
    // order they were typed: typed into the field once it is up. UI thread only.
    private static final ArrayList<KeyEvent> heldKeys = new ArrayList<KeyEvent>();
    // Neither list is capped. A cap dropped the key typed past it, and a burst (a barcode
    // scanner) drains only one key release per barrier, two EDT cycles each, so a slow EDT
    // could fill it. Both lists are emptied when the barrier passes or the editor opens
    // (endEditStart), so they outgrow a burst only while the EDT is stalled outright.
    // The letters of keys pressed before an edit opened and released while it opened.
    // Codename One had their presses and gets their releases, which the field it opened
    // drops (Display.editString). UI thread only.
    private static final ArrayList<Integer> rolledOverKeys = new ArrayList<Integer>();
    // The key the open edit was started with, 0 when it opened without one. UI thread only.
    private static int editOpenedByKey;
    // Maps Codename One's input-types to Android input-types
    private SparseIntArray mInputTypeMap = new SparseIntArray(10);
    // Receives results from the InputMethodManager after calling show/hide soft-keyboard methods
    private ResultReceiver mResultReceiver;
    private int mLastEndEditReason = REASON_UNDEFINED;
    private Resources mResources;
    // Only a single instance of this class can exist
    private static InPlaceEditView sInstance = null;
    private static TextArea nextTextArea = null;
    private AndroidImplementation impl;
    private static long closedTime;
    private static boolean showVKB = false;
    private static boolean isClosing = false;

    // Flag to indicate that the text editor is currently hidden - but an async edit
    // is still in progress.  This flag is only relevant in async edit mode.
    private boolean textEditorHidden = false;

    private static boolean resizeMode;

    // Used to buffer input while the native editor is being initialized
    // This is necessary because initialization may require us to
    // asynchronously run code on the EDT to obtain the current text area
    // text, and then again asynchronously on the UI thread to set the
    // text, and, in the mean time, the user may have typed some text.
    private List<TextChange> inputBuffer;
    private static Runnable afterClose;


    /**
     * Private constructor
     * To use this class, call the static 'edit' method.
     * @param impl The current running activity
     */
    private InPlaceEditView(final AndroidImplementation impl) {
        super(impl.getActivity());
        this.impl = impl;
        mResources = impl.getActivity().getResources();
        mResultReceiver = new DebugResultReceiver(getHandler());
        mInputManager = (InputMethodManager) impl.getActivity().getSystemService(Context.INPUT_METHOD_SERVICE);

        // We place this view as an overlay that takes up the entire screen
        setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        setFocusableInTouchMode(true);
        initInputTypeMap();
        setBackgroundDrawable(null);

    }

    // An edit that ends removes its editor, and Android hands the focus to this overlay, which
    // has none of the application's key handling: a hardware keyboard then typed into nothing.
    // A selected sheet cell took no key at all once any field had been edited, until something
    // bound an editor again. While the overlay itself holds the focus, with no editor in it, its
    // keys are the application's, as they are when the application's own view holds the focus.
    // They go to that view's own key callbacks: its dispatchKeyEvent only looks for a focused
    // child while it is not focused itself, and would drop them. The focus itself is not moved:
    // that restarts the input method between a field and the next one Next goes to.
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        CodenameOneSurface surface = impl.myView;
        View view = surface == null ? null : surface.getAndroidView();
        if (isFocused() && view != null && view != this) {
            return event.dispatch(view, view.getKeyDispatcherState(), view);
        }
        return super.dispatchKeyEvent(event);
    }

    // The same keys, before the input method sees them (see
    // CodenameOneView.takeKeyBeforeInputMethod): an edit that opens while the overlay holds the
    // focus moves the input method to the editor, and a key still waiting for its answer then was
    // lost. This runs only while the overlay itself is focused; an editor in it has its own.
    @Override
    public boolean onKeyPreIme(int keyCode, KeyEvent event) {
        CodenameOneSurface surface = impl.myView;
        View view = surface == null ? null : surface.getAndroidView();
        if (isFocused() && view != null && view != this
                && CodenameOneView.takeKeyBeforeInputMethod(view, event)) {
            return true;
        }
        return super.onKeyPreIme(keyCode, event);
    }






    /**
     * Prepare an int-to-int map that maps Codename One input-types to
     * Android input types
     */
    private void initInputTypeMap() {
        mInputTypeMap.append(TextArea.ANY, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        mInputTypeMap.append(TextArea.DECIMAL, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        mInputTypeMap.append(TextArea.EMAILADDR, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        mInputTypeMap.append(TextArea.INITIAL_CAPS_SENTENCE, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        mInputTypeMap.append(TextArea.INITIAL_CAPS_WORD, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        mInputTypeMap.append(TextArea.UPPERCASE, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        mInputTypeMap.append(TextArea.NON_PREDICTIVE, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        mInputTypeMap.append(TextArea.NUMERIC, InputType.TYPE_CLASS_NUMBER);
        mInputTypeMap.append(TextArea.PASSWORD, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        mInputTypeMap.append(TextArea.PHONENUMBER, InputType.TYPE_CLASS_PHONE);
        mInputTypeMap.append(TextArea.URL, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        
    }

    private boolean hasConstraint(int inputType, int constraint) {
        return ((inputType & constraint) == constraint);
    }

    /// What the field this editor last opened told the autofill framework -- its Android hints,
    /// "off", "surface" when the rendering surface spoke for it, or null for nothing -- so that a
    /// change of purpose on a reused native field can be told to the framework and an unchanged
    /// one can be left alone.
    private String lastAutofillPurpose;

    /// Tells the platform what this field holds, which is what makes an autofill service offer
    /// a saved credential, an address or a code that arrived by message on it. A field without
    /// a hint is offered only what the service guesses, and a one-time code field would leave
    /// the application reading SMS itself -- with the permission that implies. Suggestions are
    /// turned off for a code: a code is not a word, and predictive input has no business
    /// learning one.
    ///
    /// When the rendering surface describes this field as one of its virtual autofill children
    /// (see `AndroidAutofill`), this EditText keeps out of autofill altogether: the service is
    /// talking to the surface, which shows it the whole form so a username and its password are
    /// seen together, and a second node for the same field would split the session in two.
    ///
    /// Set AND cleared, because the native field outlives the Codename One field it is editing.
    /// Tapping from one field straight into another reuses this same EditText through
    /// switchToTextArea rather than building a new one, so a hint left behind by one field
    /// would still be on the view when the next field opens, and the platform would offer the
    /// next arriving code -- or a saved password -- to whatever the user tapped into. Clearing
    /// restores what a freshly constructed EditText carries: no hints, and AUTO rather than NO --
    /// an ordinary field is autofillable, and turning that off here would stop a password
    /// manager filling fields it has recognised by itself.
    ///
    /// The input type needs no such undo: it is recomputed and assigned in full above rather
    /// than amended, so the no-suggestions flag cannot survive into the next field.
    ///
    /// #### Parameters
    ///
    /// - `edit`: the native field being opened
    ///
    /// - `textArea`: the EDT snapshot of the Codename One field it edits
    ///
    /// - `codenameOneInputType`: the Codename One constraint the field carries
    private void updateAutofillHints(AutoCompleteTextView edit, TextAreaData textArea, int codenameOneInputType) {
        String hint = textArea == null ? null : textArea.autofillHint;
        String[] hints = AndroidAutofill.androidHints(hint);
        boolean oneTimeCode = hasConstraint(codenameOneInputType, TextArea.ONE_TIME_CODE)
                || (hints != null && "smsOTPCode".equals(hints[0]));
        if (oneTimeCode) {
            edit.setInputType(edit.getInputType() | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        // Attaches (or removes) a pending conditional passkey request.
        com.codename1.io.webauthn.WebAuthnNativeImpl.editorOpened(edit, hint);
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        String purpose;
        if (textArea != null && AndroidAutofill.nodeFor(textArea.textArea) != null) {
            purpose = "surface";
            edit.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
            edit.setAutofillHints((String[]) null);
        } else if (AndroidAutofill.isOff(hint)) {
            purpose = "off";
            edit.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
            edit.setAutofillHints((String[]) null);
        } else if (hints != null) {
            purpose = java.util.Arrays.toString(hints);
            edit.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_YES);
            edit.setAutofillHints(hints);
        } else {
            purpose = null;
            edit.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_AUTO);
            edit.setAutofillHints((String[]) null);
        }
        // And tell the autofill framework, because setting the hints does not.
        //
        // The session is opened when the view is entered, which is the focus call further
        // down this method -- before this point on a new field, and not at all on a reused
        // one, since tapping from one Codename One field straight into another keeps the
        // same EditText and merely re-points it. Either way the session was opened while
        // the view described the previous field, so the field after a code field would be
        // offered the code. Leaving and re-entering re-opens it against what the view says now.
        //
        // Only when the purpose actually changed: re-entering on every field open would
        // restart sessions that are working, which is how a password manager loses track
        // of the pair it was filling.
        boolean changed = purpose == null ? lastAutofillPurpose != null : !purpose.equals(lastAutofillPurpose);
        if (changed) {
            android.view.autofill.AutofillManager afm =
                    (android.view.autofill.AutofillManager) edit.getContext()
                            .getSystemService(android.view.autofill.AutofillManager.class);
            if (afm != null) {
                afm.notifyViewExited(edit);
                afm.notifyViewEntered(edit);
            }
        }
        lastAutofillPurpose = purpose;
    }
    /// EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING (API 26). Spelled as a literal because the
    /// port compiles against an android.jar older than the constant; the bit is ignored by
    /// earlier platforms.
    static final int IME_FLAG_NO_PERSONALIZED_LEARNING = 0x1000000;

    /// Adds the "incognito" request to a password or SENSITIVE field's IME options, asking the
    /// keyboard not to learn from, store or sync what is typed. A well-behaved keyboard (Gboard,
    /// Samsung, SwiftKey) honours it; a keylogging keyboard ignores it, which is what
    /// `DeviceIntegrity.isThirdPartyKeyboardActive` and `SecureKeyboard` are for.
    private int withIncognito(int imeOptions, int codenameOneInputType) {
        if (hasConstraint(codenameOneInputType, TextArea.PASSWORD)
                || hasConstraint(codenameOneInputType, TextArea.SENSITIVE)) {
            return imeOptions | IME_FLAG_NO_PERSONALIZED_LEARNING;
        }
        return imeOptions;
    }

    private boolean isNonPredictive(int inputType) {
        return hasConstraint(inputType, TextArea.NON_PREDICTIVE) || hasConstraint(inputType, TextArea.SENSITIVE);
    }
    
    private int makeNonPredictive(int codenameOneInputType, int inputType) {
        if (isNonPredictive(codenameOneInputType)) {
            inputType = inputType | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            if (!hasConstraint(codenameOneInputType, TextArea.PASSWORD)) {
                inputType = inputType | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
            }
        }
        return inputType;
    }
    
    /**
     * Get the Android equivalent input type for a given Codename One input-type
     * @param codenameOneInputType One of the com.codename1.ui.TextArea input type constants
     * @return The Android equivalent of the given input type
     */
    private int getAndroidInputType(int codenameOneInputType) {
        return getAndroidInputType(codenameOneInputType, false);
    }
    private int getAndroidInputType(int codenameOneInputType, boolean multiline) {
        int type = mInputTypeMap.get(codenameOneInputType, -1);
        if (type == -1) {
            
            if (!multiline && hasConstraint(codenameOneInputType, TextArea.NUMERIC)) {
                type = InputType.TYPE_CLASS_NUMBER;
            } else if (!multiline && hasConstraint(codenameOneInputType, TextArea.DECIMAL)) {
                type = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED;
            } else if (!multiline && hasConstraint(codenameOneInputType, TextArea.EMAILADDR)) {
                type = makeNonPredictive(codenameOneInputType, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
                
            } else if (hasConstraint(codenameOneInputType, TextArea.INITIAL_CAPS_SENTENCE)) {
                type = makeNonPredictive(codenameOneInputType, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
                
            } else if (hasConstraint(codenameOneInputType, TextArea.INITIAL_CAPS_WORD)) {
                type = makeNonPredictive(codenameOneInputType, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);

            } else if (!multiline && hasConstraint(codenameOneInputType, TextArea.PASSWORD)) {
                type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
            } else if (!multiline && hasConstraint(codenameOneInputType, TextArea.PHONENUMBER)) {
                type = makeNonPredictive(codenameOneInputType, InputType.TYPE_CLASS_PHONE);
            } else if (!multiline && hasConstraint(codenameOneInputType, TextArea.URL)) {
                type = makeNonPredictive(codenameOneInputType, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            } else {
                type = makeNonPredictive(codenameOneInputType, InputType.TYPE_CLASS_TEXT);
            }
        }

        // If we're editing standard text, disable auto complete.
        // The name of the flag is a little misleading. From the docs:
        // the text editor is performing auto-completion of the text being entered
        // based on its own semantics, which it will present to the user as they type.
        // This generally means that the input method should not be showing candidates itself,
        // but can expect for the editor to supply its own completions/candidates from
        // InputMethodSession.displayCompletions().
        if ((type & InputType.TYPE_CLASS_TEXT) != 0 && (type & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0) {
            type |= InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE;
        }
        if (multiline) {
            type |= InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        }
        return type;
    }



    /**
     * Shows the native text editor for the async editing session that is currently in progress.
     * This is only used when in async edit mode.
     */
    static void showActiveTextEditorAgain() {
        // Read once. See isActiveTextEditorHidden for why.
        InPlaceEditView instance = sInstance;
        if (instance != null) {
            instance.showTextEditorAgain();
        }
    }


    /**
     * Allows the implementation to refresh the text field
     */
    protected final void repaintTextEditor(final boolean focus) {
        Display.getInstance().callSerially(new Runnable() {
            public void run() {
                if (mEditText != null && mEditText.mTextArea != null) {
                    mEditText.mTextArea.repaint();
                    if (focus) {
                        mEditText.mTextArea.requestFocus();
                    }
                }
            }
        });
    }


    /**
     * Shows the native text field again after it has been hidden in async edit mode.
     */
    private void showTextEditorAgain() {
        if (!mIsEditing || !isTextEditorHidden()) {
            return;
        }
        textEditorHidden = false;
        final TextArea ta = mEditText.mTextArea;

        // Set the input buffer to catch keyboard input occurring between now
        // and when we have updated the native editor's text to match the
        // current state of the textarea.
        // This is necessary in case the textarea's text has been programmatically
        // changed since the native aread was hidden.
        synchronized (this) {
            inputBuffer = new ArrayList<TextChange>();
        }

        // We are probably not on the EDT.  We need to be on the EDT to
        // safely get text from the textarea for synchronization.
        Display.getInstance().callSerially(new Runnable() {
            public void run() {

                // Double check that the state is still correct.. i.e. we are editing
                // and the editing text area hasn't changed since we issued this call.
                if (mIsEditing && mEditText != null && mEditText.mTextArea == ta) {
                    final String text = ta.getText();
                    final int cursorPos = ta.getCursorPosition();
                    // Now that we have our text from the CN1 text area, we need to be on the
                    // Android UI thread in order to set the text of the native text editor.
                    impl.getActivity().runOnUiThread(new Runnable() {
                        public void run() {

                            // Double check that the state is still correct.  I.e. we are editing
                            // and the editing text area hasn't changed since we issued this call.
                            if (mIsEditing && mEditText != null && mEditText.mTextArea == ta) {


                                // We will synchronize here mainly for the benefit of the inputBuffer
                                // so that we don't find it in an inconsistent state.
                                synchronized (InPlaceEditView.this) {

                                    // Let's record the cursor positions of the native
                                    // text editor in case we need to use them after synchronizing
                                    // with the CN1 textarea.
                                    int start = cursorPos;
                                    int end = cursorPos;

                                    /*
                                    if (!inputBuffer.isEmpty()) {
                                        // If the input buffer isn't empty, then our start
                                        // and end positions will be "wonky"
                                        start = end = inputBuffer.get(0).atPos;

                                        // If the first change was a delete, then the atPos
                                        // will point to the beginning of the deleted section
                                        // so we need to adjust the end point to be *after*
                                        // the deleted section to begin.
                                        if (inputBuffer.get(0).deleteLength > 0) {
                                            end = start = end + inputBuffer.get(0).deleteLength;
                                        }
                                    }
                                    */


                                    StringBuilder buf = new StringBuilder();
                                    buf.append(text);


                                    // Loop through any pending changes in the input buffer
                                    // (I.e. key strokes that have occurred since we initiated
                                    // this async callback hell!!)
                                    List<TextChange> tinput = inputBuffer;
                                    if(tinput != null) {
                                        for (TextChange change : tinput) {

                                            // This change is "added" text.  Try to add it
                                            // at the correct cursor position.  if not, add it at the
                                            // end.
                                            if (change.textToAppend != null) {
                                                if (end >= 0 && end <= buf.length()) {
                                                    buf.insert(end, change.textToAppend);
                                                    end += change.textToAppend.length();
                                                    start = end;
                                                } else {
                                                    buf.append(change.textToAppend);
                                                    end = buf.length();
                                                    start = end;
                                                }

                                            }

                                            // The change is "deleted" text.
                                            else if (change.deleteLength > 0) {
                                                if (end >= change.deleteLength && end <= buf.length()) {
                                                    buf.delete(end - change.deleteLength, end);
                                                    end -= change.deleteLength;
                                                    start = end;
                                                } else if (end > 0 && end < change.deleteLength) {
                                                    buf.delete(0, end);
                                                    end = 0;
                                                    start = end;
                                                }
                                            }
                                        }
                                    }

                                    // Important:  Clear the input buffer so that the TextWatcher
                                    // knows to stop filling it up.  We only need the inputBuffer
                                    // to keep input between the original showTextEditorAgain() call
                                    // and here.
                                    inputBuffer = null;
                                    mEditText.setText(buf.toString());
                                    if (start < 0 || start > mEditText.getText().length()) {
                                        start = mEditText.getText().length();
                                    }
                                    if (end < 0 || end > mEditText.getText().length()) {
                                        end = mEditText.getText().length();
                                    }

                                    // Update the caret in the edit text field so we can continue.
                                    mEditText.setSelection(start, end);

                                }
                            }
                        }
                    });
                }

            }
        });
        reLayoutEdit(true);
        repaintTextEditor(true);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        endEdit(true);
    }

    /**
     * Hides the native text editor while keeping the active async edit session going.
     * This will effectively hide the native text editor, and show the light-weight text area
     * with cursor still in the correct position.
     *
     * <p>This is just a static wrapper around {@link #hideTextEditor()}</p>
     */
    static void hideActiveTextEditor() {
        // Read once. See isActiveTextEditorHidden for why.
        InPlaceEditView instance = sInstance;
        if (instance != null) {
            instance.hideTextEditor();
        }
    }

    /**
     * Hides the native text editor while keeping the active async edit session going.
     * This will effectively hide the native text editor, and show the light-weight text area
     * with cursor still in the correct position.
     */
    private void hideTextEditor() {
        if (!mIsEditing || textEditorHidden || mEditText == null) {
            return;
        }
        textEditorHidden = true;
        final TextArea ta = mEditText.mTextArea;

        // Since this may be called off the UI thread, we need to issue async request on UI thread
        // to hide the text area.
        impl.getActivity().runOnUiThread(new Runnable() {
            public void run() {
                if (mEditText != null && mEditText.mTextArea == ta) {

                    // Note:  Setting visibility to GONE doesn't work here because the TextWatcher
                    // will stop receiving input from the keyboard, so we don't have a way to
                    // reactivate the text editor when the user starts typing again.  Using the margin
                    // to move it off screen keeps the text editor active.
                    mEditLayoutParams.setMargins(-Display.getInstance().getDisplayWidth(), 0, 0, 0);
                    InPlaceEditView.this.requestLayout();
                    final int cursorPos = mEditText.getSelectionStart();

                    // Since we are going to be displaying the CN1 text area now, we need to update
                    // the cursor.  That needs to happen on the EDT.
                    Display.getInstance().callSerially(new Runnable() {
                        public void run() {
                            if (mEditText != null && mEditText.mTextArea == ta && mIsEditing && textEditorHidden) {
                                if (ta instanceof TextField) {
                                    ((TextField)ta).setCursorPosition(cursorPos);
                                }
                            }
                        }
                    });
                }
            }
        });


        // Repaint the CN1 text area on the EDT.  This is necessary because while the native editor
        // was shown, the cn1 text area paints only its background.  Now that the editor is hidden
        // it should paint its foreground also.
        Display.getInstance().callSerially(new Runnable() {
            public void run() {
                if (mEditText != null && mEditText.mTextArea != null) {
                    mEditText.mTextArea.repaint();
                }
            }
        });

        //repaintTextEditor(true);

    }


    /**
     * Checks if the native text editor is currently hidden.  Only relevant in async edit mode.
     *
     * <p>This is just a static wrapper around {@link #isTextEditorHidden()}</p>
     * @return
     */
    static boolean isActiveTextEditorHidden() {
        // Read sInstance ONCE into a local.
        //
        // This is not a lock and not a volatile -- Codename One is single
        // threaded and the framework adds none. It is the other half of that
        // same arrangement: sInstance is owned by the ANDROID UI thread, which
        // assigns it in edit() and clears it in releaseEdit(), both inside
        // runOnUiThread. This method is called from the CN1 EDT, during layout
        // and from reLayoutEdit. Two threads, so the field can change between
        // two reads of it -- and a null check followed by a call IS two reads.
        //
        // Measured: InPlaceEditViewTest, which races reLayoutEdit against
        // stopEditing fifty times over, lands in exactly that window --
        // "Attempt to invoke direct method 'boolean
        // InPlaceEditView.isTextEditorHidden()' on a null object reference",
        // with the null check having already passed.
        //
        // Reading once cannot tear: the value is a reference, the local is
        // thread-confined, and a stale-but-non-null instance is the same thing
        // the caller would have got had it arrived a microsecond earlier.
        InPlaceEditView instance = sInstance;
        if (instance != null) {
            return instance.isTextEditorHidden();
        }
        return true;
    }

    /**
     * Checks if the native text editor is currently hidden.  Only relevant in async edit mode.
     * @return
     */
    private boolean isTextEditorHidden() {
        return textEditorHidden;
    }

    /*
    static void handleActiveTouchEventIfHidden(MotionEvent event) {
        if (sInstance != null && mIsEditing && isActiveTextEditorHidden()) {
            sInstance.onTouchEvent(event);
        }
    }
    */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!impl.isAsyncEditMode()) {
            boolean leaveVKBOpen = false;
            if (mEditText != null && mEditText.mTextArea != null && mEditText.mTextArea.getComponentForm() != null) {
                Component c = mEditText.mTextArea.getComponentForm().getResponderAt((int) event.getX(), (int) event.getY());
                if ( mEditText.mTextArea.getClientProperty("leaveVKBOpen") != null
                        || (c != null && c instanceof TextArea && ((TextArea) c).isEditable() && ((TextArea) c).isEnabled())) {
                    leaveVKBOpen = true;
                }
            }
            // When the user touches the screen outside the text-area, finish editing
            endEditing(REASON_TOUCH_OUTSIDE, leaveVKBOpen, 0);
        } else {
            final int evtX = (int) event.getX();
            final int evtY = (int) event.getY();
            Display.getInstance().callSerially(new Runnable() {
                public void run() {
                    if (mEditText != null && mEditText.mTextArea != null) {
                        TextArea tx = mEditText.mTextArea;
                        int x = tx.getAbsoluteX() + tx.getScrollX();
                        int y = tx.getAbsoluteY() + tx.getScrollY();
                        int w = tx.getWidth();
                        int h = tx.getHeight();
                        if (!(x <= evtX && y <= evtY && x + w >= evtX && y + h >= evtY)) {
                            hideTextEditor();
                        } else {
                            showTextEditorAgain();
                        }

                    }
                }
            });

        }

        // Return false so that the event will propagate to the underlying view
        // We don't want to consume this event
        return false;
    }

    /**
     * Show or hide the virtual keyboard if necessary
     * @param show Show the keyboard if true, hide it otherwise
     */
    private void showVirtualKeyboard(boolean show) {
        show = Boolean.parseBoolean(Display.getInstance().getProperty("showVkb", "" + show));
        Log.i(TAG, "showVirtualKeyboard show=" + show);
        
        boolean result = false;
        if (show) {
            // If we're in landscape, Android will not show the soft
            // keyboard unless SHOW_FORCED is requested
            Configuration config = mResources.getConfiguration();

            boolean isLandscape = (config.orientation == Configuration.ORIENTATION_LANDSCAPE);
            int showFlags = isLandscape ? InputMethodManager.SHOW_FORCED : InputMethodManager.SHOW_IMPLICIT;

            mInputManager.restartInput(mEditText);
            result = mInputManager.showSoftInput(mEditText, showFlags, mResultReceiver);
        } else {
            if(mEditText == null){
                if(showVKB){
                    mInputManager.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
                }
            }else{
                result = mInputManager.hideSoftInputFromWindow(mEditText.getWindowToken(), 0, mResultReceiver);
            }
            closedTime = System.currentTimeMillis();
        }
        showVKB = show;

        final boolean showKeyboard = showVKB;
        //final ActionListener listener = Display.getInstance().getVirtualKeyboardListener();
        //if(listener != null){
        Thread t = new Thread(new Runnable() {

            @Override
            public void run() {

                //this is ugly but there is no real API to know if the
                //keyboard is opened or closed
                try {
                    Thread.sleep(600);
                } catch (InterruptedException ex) {
                }
                Display.getInstance().fireVirtualKeyboardEvent(showKeyboard);

            }
        });
        t.setUncaughtExceptionHandler(AndroidImplementation.exceptionHandler);
        t.start();
        //}

        Log.d(TAG, "InputMethodManager returned " + Boolean.toString(result).toUpperCase());
    }

    /**
     * Returns true if the keyboard is currently on screen.
     */
    public static boolean isKeyboardShowing(){
        //There is no android API to know if the keyboard is currently showing
        //This method will return false after 2 seconds since the keyboard was
        //requested to be closed
        return showVKB || (System.currentTimeMillis() - closedTime) < 2000;
    }

    static class TextAreaData {
        final int absoluteY;
        final int absoluteX;
        final int paddingTop;
        final int paddingLeft;
        final int paddingRight;
        final int paddingBottom;
        final int scrollX;
        final int scrollY;
        final int verticalAlignment;
        final int absoluteAlignment;
        final int height;
        final int width;
        final int fontHeight;
        final TextArea textArea;
        final Component nextDown;
        final boolean isRTL;
        final boolean isSingleLineTextArea;
        final String hint;
        final boolean nativeHintBool;
        final Object nativeFont;
        final int fgColor;
        final int maxSize;

        final boolean isTextField;
        /// The field's autofill hint, read here on the EDT like the rest of this snapshot.
        final String autofillHint;
        /// What a screen reader calls the field when that is not its text or its hint -- the
        /// label beside it -- or null. The native editor over the field is what TalkBack reads
        /// while it is edited, and it announced only the text, never the field's name.
        final String accessibilityName;

        int getAbsoluteY() {
            return absoluteY;
        }

        int getAbsoluteX() {
            return absoluteX;
        }

        int getScrollX() {
            return scrollX;
        }

        int getScrollY() {
            return scrollY;
        }

        int getHeight() {
            return height;
        }

        int getWidth() {
            return width;
        }

        int getVerticalAlignment() {
            return verticalAlignment;
        }

        int getAbsoluteAlignment() {
            return absoluteAlignment;
        }

        boolean isRTL() {
            return isRTL;
        }

        boolean isSingleLineTextArea() {
            return isSingleLineTextArea;
        }

        Object getClientProperty(String key) {
            return textArea.getClientProperty(key);
        }

        void putClientProperty(String key, Object value) {
            textArea.putClientProperty(key, value);
        }

        Object getDoneListener() {
            return ((TextArea)textArea).getDoneListener();
        }

        String getHint() {
            return hint;
        }



        TextAreaData(TextArea ta) {

            absoluteX = ta.getAbsoluteX();
            absoluteY = ta.getAbsoluteY();
            scrollX = ta.getScrollX();
            scrollY = ta.getScrollY();
            Style s = ta.getStyle();
            paddingTop = s.getPaddingTop();
            paddingLeft = s.getPaddingLeft(ta.isRTL());
            paddingRight = s.getPaddingRight(ta.isRTL());
            paddingBottom = s.getPaddingBottom();
            isTextField = (ta instanceof TextField);
            verticalAlignment = ta.getVerticalAlignment();
            absoluteAlignment = ta.getAbsoluteAlignment();
            height = ta.getHeight();
            width = ta.getWidth();
            fontHeight = s.getFont().getHeight();
            textArea = ta;
            isRTL = ta.isRTL();
            nextDown = textArea.getComponentForm().getNextComponent(textArea);
            isSingleLineTextArea = textArea.isSingleLineTextArea();
            hint = ta.getHint();
            autofillHint = ta.getAutofillHint();
            String name = ta.getAccessibilityText();
            accessibilityName = name == null || name.length() == 0 || name.equals(ta.getText())
                    || name.equals(hint) ? null : name;
            nativeHintBool = textArea.getUIManager().isThemeConstant("nativeHintBool", false);
            nativeFont = s.getFont().getNativeFont();
            fgColor = s.getFgColor();
            maxSize = ta.getMaxSize();
        }

    }
    
    // Timers for manually blinking cursor on Android 4.4
    //private Timer cursorTimer;
    //private TimerTask cursorTimerTask;
    private KeyListener defaultKeyListener;
    private int defaultMaxLines=-2;
    private int defaultInputType;
    private int defaultIMEOptions;

    /**
     * Start editing the given text-area
     * This method is executed on the UI thread, so UI manipulation is safe here.
     * @param activity Current running activity
     * @param textArea The TextAreaData instance that wraps the CN1 TextArea that our internal EditText needs to overlap.  We use
     *                 a TextAreaData so that the text area properties can be accessed off the EDT safely.
     * @param codenameOneInputType One of the input type constants in com.codename1.ui.TextArea
     * @param initialText The text that appears in the Codename One text are before the call to startEditing
     * @param isEditedFieldSwitch if true, then special case for async edit mode - the native editing is already active, no need to show
     *                            native field, just change the connected field
     */
    private synchronized void startEditing(Activity activity, TextAreaData textArea, String initialText, int codenameOneInputType, final boolean isEditedFieldSwitch) {
        int txty = lastTextAreaY = textArea.getAbsoluteY() + textArea.getScrollY();
        int txtx = lastTextAreaX = textArea.getAbsoluteX() + textArea.getScrollX();
        lastTextAreaWidth = textArea.getWidth();
        lastTextAreaHeight = textArea.getHeight();
        int paddingTop = 0;
        int paddingLeft = textArea.paddingLeft;
        int paddingRight = textArea.paddingRight;
        int paddingBottom = textArea.paddingBottom;
        
        // An ugly hack to smooth over an apparent race condition where
        // the lightweight textarea is not repainted after the native text field
        // becomes visible - resulting in the hint still appearing while typing.
        // https://github.com/codenameone/CodenameOne/issues/2629
        // We just blindly repaint the textfield every 50ms for half a second
        // to make sure it gets a repaint properly.
        final TextArea fTextArea = textArea.textArea;
        new Thread(new Runnable() {
            public void run() {
                for (int i=0; i< 10; i++) {
                    com.codename1.io.Util.sleep(50);
                    com.codename1.ui.CN.callSerially(new Runnable() {
                        public void run() {
                            fTextArea.repaint();
                        }
                    });
                }
            }
        }).start();
        if (textArea.isTextField) {
            switch (textArea.getVerticalAlignment()) {
                case Component.BOTTOM:
                    paddingTop = textArea.getHeight() - textArea.paddingBottom - textArea.fontHeight;
                    break;
                case Component.CENTER:
                    paddingTop = textArea.getHeight() / 2 - textArea.fontHeight / 2;
                    break;
                default:
                    paddingTop = textArea.paddingTop;
                    break;
            }
        } else {
            paddingTop = textArea.paddingTop;
        }
        int id = activity.getResources().getIdentifier("cn1Style", "attr", activity.getApplicationInfo().packageName);
        if (!isEditedFieldSwitch) {
            mEditText = new EditView(activity, textArea.textArea, this, id);
            defaultInputType = mEditText.getInputType();
            defaultIMEOptions = mEditText.getImeOptions();
        } else {
            mEditText.switchToTextArea(textArea.textArea);
        }
    
        if(textArea.getClientProperty("blockCopyPaste") != null || Display.getInstance().getProperty("blockCopyPaste", "false").equals("true")) {
            // The code below is taken from this stackoverflow answer: http://stackoverflow.com/a/22756538/756809
            if (android.os.Build.VERSION.SDK_INT < 11) {
                mEditText.setOnCreateContextMenuListener(new OnCreateContextMenuListener() {
                    @Override
                    public void onCreateContextMenu(ContextMenu menu, View v,
                            ContextMenuInfo menuInfo) {
                        menu.clear();
                    }
                });
            } else {
                mEditText.setCustomSelectionActionModeCallback(new ActionMode.Callback() {
                    public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                        return false;
                    }

                    public void onDestroyActionMode(ActionMode mode) {
                    }

                    public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                        return false;
                    }

                    public boolean onActionItemClicked(ActionMode mode,
                            MenuItem item) {
                        return false;
                    }
                });
            }            
        } else if (isEditedFieldSwitch) {
            //reset copy-paste protection
            if (android.os.Build.VERSION.SDK_INT < 11) {
                mEditText.setOnCreateContextMenuListener(null);
            } else {
                mEditText.setCustomSelectionActionModeCallback(null);
            }
	}
        if (!isEditedFieldSwitch) {
            mEditText.addTextChangedListener(mEditText.mTextWatcher);
        }
        mEditText.setBackgroundDrawable(null);

        mEditText.setFocusableInTouchMode(true);
        mEditLayoutParams = new FrameLayout.LayoutParams(0, 0);
        // Set the appropriate gravity so that the left and top margins will be
        // taken into account
        mEditLayoutParams.gravity = Gravity.LEFT | Gravity.TOP;
        mEditLayoutParams.setMargins(txtx, txty, 0, 0);
        mEditLayoutParams.width = textArea.getWidth();
        mEditLayoutParams.height = textArea.getHeight();

        mEditText.setLayoutParams(mEditLayoutParams);

        // Honor the field's horizontal alignment (issue #5370) so a right- or
        // center-aligned field doesn't jump to the left when the native editor
        // takes over. getAbsoluteAlignment() already resolves LEFT/RIGHT for RTL,
        // so it covers the previous RTL-only behavior too.
        switch (textArea.getAbsoluteAlignment()) { // snapshot value, safe off the EDT
            case Component.RIGHT:
                mEditText.setGravity(Gravity.RIGHT | Gravity.TOP);
                break;
            case Component.CENTER:
                mEditText.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
                break;
            default:
                mEditText.setGravity(Gravity.LEFT | Gravity.TOP);
                break;
        }

        mEditText.setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom);

        Component nextDown = textArea.nextDown;
        boolean imeOptionTaken = true;
        int ime = EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        if (textArea.isSingleLineTextArea() || textArea.getDoneListener() != null) {

            if(textArea.getClientProperty("searchField") != null) {
                mEditText.setImeOptions(ime | EditorInfo.IME_ACTION_SEARCH);
            } else {
                if(textArea.getClientProperty("sendButton") != null) {
                    mEditText.setImeOptions(ime | EditorInfo.IME_ACTION_SEND);
                } else {
                    if(textArea.getClientProperty("goButton") != null) {
                        mEditText.setImeOptions(ime | EditorInfo.IME_ACTION_GO);
                    } else {
                        // "doneButton" and "nextButton" choose the action explicitly, ahead
                        // of the defaults below. Without them a Done listener forces Done even
                        // when a next field exists, because the listener only fires for Done:
                        // that default must not change, or every listener on a field that is
                        // not the last one stops firing. Done wins if both are set, and a Next
                        // with nowhere to go falls back to the defaults.
                        if (textArea.getClientProperty("doneButton") != null) {
                            mEditText.setImeOptions(ime | EditorInfo.IME_ACTION_DONE);
                        } else if (textArea.getClientProperty("nextButton") != null && nextDown != null) {
                            mEditText.setImeOptions(ime | EditorInfo.IME_ACTION_NEXT);
                        } else if(textArea.getDoneListener() != null){
                            mEditText.setImeOptions(ime | EditorInfo.IME_ACTION_DONE);
                        } else if (nextDown != null) {
                            mEditText.setImeOptions(ime | EditorInfo.IME_ACTION_NEXT);
                        } else {
                            mEditText.setImeOptions(ime | EditorInfo.IME_ACTION_DONE);
                            imeOptionTaken = false;
                        }
                    }
                }
            }
        }

        
        mEditText.setSingleLine(textArea.isSingleLineTextArea());
        mEditText.setAdapter((ArrayAdapter<String>) null);
        mEditText.setText(initialText);
        if(!textArea.isSingleLineTextArea() && textArea.textArea.isGrowByContent() && textArea.textArea.getGrowLimit() > -1){
            defaultMaxLines = mEditText.getMaxLines();
            mEditText.setMaxLines(textArea.textArea.getGrowLimit());
        }

        if(textArea.nativeHintBool && textArea.getHint() != null) {
            mEditText.setHint(textArea.getHint());
        }
        mEditText.accessibilityName = textArea.accessibilityName;
        if (!isEditedFieldSwitch) {
            addView(mEditText, mEditLayoutParams);
        }
        invalidate();
        setVisibility(VISIBLE);
        bringToFront();

        mEditText.requestFocus();

        Object nativeFont = textArea.nativeFont;
        if (nativeFont == null) {
            nativeFont = impl.getDefaultFont();
        }
        Paint p = (Paint) ((AndroidImplementation.NativeFont) nativeFont).font;
        mEditText.setTypeface(p.getTypeface());
        mEditText.setTextScaleX(p.getTextScaleX());
        mEditText.setTextSize(TypedValue.COMPLEX_UNIT_PX, p.getTextSize());

        int fgColor = textArea.fgColor;
        mEditText.setTextColor(Color.rgb(fgColor >> 16, (fgColor & 0x00ff00) >> 8, (fgColor & 0x0000ff)));
        boolean password = false;
        if((codenameOneInputType & TextArea.PASSWORD) == TextArea.PASSWORD){
            codenameOneInputType = codenameOneInputType ^ TextArea.PASSWORD;
            password = true;
        }

        if (textArea.isSingleLineTextArea()) {
            mEditText.setInputType(getAndroidInputType(codenameOneInputType));
            //if not ime was explicity requested and this is a single line textfield of type ANY add the emoji keyboard.
            if(!imeOptionTaken && codenameOneInputType == TextArea.ANY){
                mEditText.setInputType(getAndroidInputType(codenameOneInputType) | InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE);
            }
            if(Display.getInstance().getProperty("andAddComma", "false").equals("true") &&
                    (codenameOneInputType & TextArea.DECIMAL) == TextArea.DECIMAL) {
                defaultKeyListener = mEditText.getKeyListener();
                mEditText.setKeyListener(DigitsKeyListener.getInstance("0123456789.,"));
            }
        } else {
            if (textArea.getDoneListener() != null) {
                mEditText.setHorizontallyScrolling(false);
                mEditText.setMaxLines(Integer.MAX_VALUE);
                mEditText.setInputType(InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                mEditText.setMaxWidth(textArea.getWidth());
                mEditText.setMaxHeight(textArea.getHeight());
                mEditText.setHorizontalScrollBarEnabled(false);
                mEditText.getLayoutParams().width = textArea.getWidth();
                mEditText.getLayoutParams().height = textArea.getHeight();
            } else {
                mEditText.setInputType(getAndroidInputType(codenameOneInputType, true));
            }
        }
        if (password) {
            int type = mInputTypeMap.get(codenameOneInputType, InputType.TYPE_CLASS_TEXT);
            if((type & InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) == InputType.TYPE_TEXT_FLAG_CAP_SENTENCES){
                type = type ^ InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
            }
            //turn off suggestions for passwords
            mEditText.setInputType(type | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            mEditText.setTransformationMethod(new MyPasswordTransformationMethod());
        }

        updateAutofillHints(mEditText, textArea, codenameOneInputType);
        mEditText.setImeOptions(withIncognito(mEditText.getImeOptions(), codenameOneInputType));

        int maxLength = textArea.maxSize;
        InputFilter[] FilterArray = new InputFilter[1];
        FilterArray[0] = new InputFilter.LengthFilter(maxLength);
        mEditText.setFilters(FilterArray);
        mEditText.setSelection(mEditText.getText().length());
        showVirtualKeyboard(true);
        if (Boolean.FALSE.equals(textArea.getClientProperty("android.cursorVisible"))) {
            // This provides an imperfect workaround for this issue:
            // https://github.com/codenameone/CodenameOne/issues/2317
            // Blinking cursor causes text to disappear on some versions of android
            // Can't seem to find how to detect whether device is affected, so
            // just providing a client property to disable the blinking cursor
            // on a particular text field.
            mEditText.setCursorVisible(false);
        }

        // Set to true if TextField should be selected automatically on focus
        boolean selectWhole = selectAllOnStart == textArea.textArea;
        selectAllOnStart = null;
        if (selectWhole || Boolean.TRUE.equals(textArea.getClientProperty("autoSelectOnFocus"))) {
            Editable spannable = mEditText.getText();
            Selection.setSelection(spannable, 0, spannable.length());
        }
	    
        /*
        // Leaving this hack here for posterity.  It seems that this manually
        // blinking cursor causes the paste menu to disappear
        // https://github.com/codenameone/CodenameOne/issues/2147
        // Removing the hack below, fixes this issue.  And in the test device
        // I'm using the blinking of text doesn't seem to occur, so perhaps
        // it was fixed via other means.  Test device:
        // Name: Samsung Galaxy S3 (T-Mobile)
        //    OS: 4.3
        //    Manufacturer: Samsung
        //    Model: 4.3
        //    Chipset: armeabi-v7a 1512MHz
        //    Memory: 16000000000
        //    Heap: 256000000
        //    Display: 720 x 1280
        //
        // UPDATE Feb. 13, 2018:
        // This issue seems to be still present in some devices, but it isn't clear even
        // how to detect it.
        // Issue reported and reproduced here https://github.com/codenameone/CodenameOne/issues/2317
        // Issue has been observed in a Virtual Box installation with 5.1.1, but
        // cannot be reproduced in a Nexus 5 running 5.1.1.
        // 
        if (Build.VERSION.SDK_INT < 21) {
            // HACK!!!  On Android 4.4, it seems that the natural blinking cursor
            // causes text to disappear when it blinks.  Manually blinking the
            // cursor seems to work around this issue, so that's what we do here.
            // This issue is described here: http://stackoverflow.com/questions/41305052/textfields-content-disappears-during-typing?noredirect=1#comment69977316_41305052
            mEditText.setCursorVisible(false);
            final boolean[] cursorVisible = new boolean[]{false};
            if (cursorTimer != null) {
                cursorTimer.cancel();
            }
            cursorTimer = new Timer();
            cursorTimerTask = new TimerTask() {
                public void run() {
                    AndroidNativeUtil.getActivity().runOnUiThread(new Runnable() {
                        public void run() {
                            EditView v = mEditText;
                            if (v != null) {
                                cursorVisible[0] = !cursorVisible[0];
                                v.setCursorVisible(cursorVisible[0]);
                            }
                        }
                    });

                }
            };
            cursorTimer.schedule(cursorTimerTask, 100, 500);
        }
        */
        // the field under this editor leaves the screen reader's tree while it shows
        impl.accessibilityTreeChanged(AccessibilityManager.CHANGE_STRUCTURE);
    }

    /**
     * Calculate the font height in pixels according to the text area
     * @param style The Codename One text-area to get the font height from
     * @return The font height in pixels, or -1 if a font height could not be determined.
     */
    private int getFontHeight(Style style) {
        if (style == null) {
            return -1;
        }

        Font font = style.getFont();
        if (font == null) {
            return -1;
        }

        return font.getHeight();
    }

    static boolean activeEditorContains(int x, int y) {
        // Read once. See isActiveTextEditorHidden for why.
        InPlaceEditView instance = sInstance;
        return instance != null && instance.editorContains(x, y);
    }

    private boolean editorContains(int x, int y) {
        return mIsEditing && mEditText != null && mEditText.mTextArea != null && mEditText.mTextArea.contains(x, y);
    }

    private Component getNextComponent(Component curr) {
        Form f = curr.getComponentForm();
        if (f != null) {
            return f.getNextComponent(curr);
        }
        return null;
    }

    private synchronized void endEditing(int reason, boolean forceVKBOpen, int actionCode) {
        endEditing(reason, forceVKBOpen, false, actionCode);
    }

    private synchronized void endEditing(int reason, boolean forceVKBOpen, boolean forceVKBClose, int actionCode) {
	endEditing(reason, forceVKBOpen, forceVKBClose, actionCode, -1);
    }

    /**
     * Finish the in-place editing of the given text area, release the edit lock, and allow the synchronous call
     * to 'edit' to return.
     */
    private synchronized void endEditing(int reason, boolean forceVKBOpen, boolean forceVKBClose, int actionCode, int keyEvent) {
        //if (cursorTimer != null) {
        //    cursorTimer.cancel();
        //}
        if (!mIsEditing || mEditText == null) {
            return;
        }
        AndroidAutofill.exited(mEditText.mTextArea);
        // SJH: Setting visibility GONE causes a size change event to be fired even when the
        // input mode is adjustPan.  This causes problems and glitches with the layout because we
        // have to guess if a resize even is accurate or not.
        //setVisibility(GONE);
        mLastEndEditReason = reason;

        // If the IME action is set to NEXT, do not hide the virtual keyboard
        boolean isNextActionFlagSet = ((mEditText.getImeOptions() & 0xf) == EditorInfo.IME_ACTION_NEXT);



        boolean leaveKeyboardShowing = impl.isAsyncEditMode();
        if (reason == REASON_IME_ACTION && isNextActionFlagSet) {
            if (getNextComponent(mEditText.mTextArea) instanceof TextArea) {
                leaveKeyboardShowing = true;
            } else {
                leaveKeyboardShowing = false;
            }

        }
        if (forceVKBOpen) {
            leaveKeyboardShowing = true;
        }
        if (forceVKBClose) {
            leaveKeyboardShowing = false;
        }
        if (!leaveKeyboardShowing || actionCode == EditorInfo.IME_ACTION_DONE || actionCode == EditorInfo.IME_ACTION_SEARCH || actionCode == EditorInfo.IME_ACTION_SEND || actionCode == EditorInfo.IME_ACTION_GO) {
            showVirtualKeyboard(false);
        }
        int imo = mEditText.getImeOptions() & 0xf; // Get rid of flags
        // Next is deliberately absent: it moves on, it does not finish, so a field
        // whose action is Next never fires its Done listener from the keyboard.
        if (reason == REASON_IME_ACTION
                && ((TextArea) mEditText.mTextArea).getDoneListener() != null
                && (actionCode == EditorInfo.IME_ACTION_DONE || actionCode == EditorInfo.IME_ACTION_SEARCH || actionCode == EditorInfo.IME_ACTION_SEND || actionCode == EditorInfo.IME_ACTION_GO)) {
            ((TextArea) mEditText.mTextArea).fireDoneEvent(keyEvent);
        }
        
        // Call this in onComplete instead
        //mIsEditing = false;
        mLastEditText = mEditText;
        removeView(mEditText);
        Component editingComponent = mEditText.mTextArea;
        mEditText.removeTextChangedListener(mEditText.mTextWatcher);
        mEditText = null;
        // and comes back to it once the editor is gone
        impl.accessibilityTreeChanged(AccessibilityManager.CHANGE_STRUCTURE);

        if (impl.isAsyncEditMode()) {
            Runnable onComplete = (Runnable)editingComponent.getClientProperty("android.onAsyncEditingComplete");
            editingComponent.putClientProperty("android.onAsyncEditingComplete", null);
            if (onComplete != null) {
                Display.getInstance().callSerially(onComplete);
            }
        }

        waitingForSynchronousEditingCompletion = false;
    }

    /**
     * This method waits until the user leaves the EditText
     * It must not access sInstance since it might not have been created yet.
     */
    private static void waitForEditCompletion() {
        Display.getInstance().invokeAndBlock(new Runnable() {

            public void run() {
                while (waitingForSynchronousEditingCompletion){
                    try {
                        Thread.sleep(50);
                    } catch (Throwable e) {
                    }
                };
            }
        });
        Log.d(TAG, "waitForEditCompletion - Waiting for lock");
    }

    /**
     * This method will be called by our EditText control when the action
     * key (Enter/Go/Send) on the soft keyboard will be pressed.
     * @param actionCode
     * @return task to run after call to super.onEditorAction. Returns null if action was consumed (tapped Next in async mode) and super.onEditorAction do not have to be called.
     */
    Runnable onEditorAction(int actionCode) {
        actionCode = actionCode & 0xf;
        final int fActionCode = actionCode;
        boolean hasNext = false;
        Component next = null;
        if (EditorInfo.IME_ACTION_NEXT == actionCode && mEditText != null &&
                mEditText.mTextArea != null) {
            next = mEditText.mTextArea.getComponentForm().getNextComponent(mEditText.mTextArea);
            if (next != null) {
                hasNext = true;
            }
            
            if (next != null && next instanceof TextArea) {
                nextTextArea = (TextArea) next;
            }
        }
        if (hasNext && nextTextArea != null && impl.isAsyncEditMode()) {
            //in async edit mode go right to next field edit to avoid hiding and showing again the native edit text
            final TextArea theNext = nextTextArea;
            nextTextArea = null;
            mLastEditText = mEditText;
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    edit(sInstance.impl, theNext, theNext.getConstraint());
                }
            });
            return null;
        
        } else {
            final Component fNext = next;
            final boolean fHasNext = hasNext;
            return new Runnable() {

                @Override
                public void run() {
                    endEditing(REASON_IME_ACTION, false, fActionCode);
                    if (fHasNext && fNext != null) {
                        Display.getInstance().callSerially(new Runnable() {
                            public void run() {
				final Form f = fNext.getComponentForm();
                                if (f == null) {
                                    return;
                                }
                                f.addSizeChangedListener(new ActionListener() {
                                    @Override
                                    public void actionPerformed(ActionEvent evt) {
                                        f.removeSizeChangedListener(this);
                                        fNext.requestFocus();
                                        fNext.startEditingAsync();
                                    }
                                });
				if(EditorInfo.IME_ACTION_NEXT == fActionCode)
                                    fNext.requestFocus();
                            }
                        });
                    }
                    
                }
            };
        }
    }

    private static int trySetEditModeCount=0;

    private static void trySetEditMode(final boolean resize) {
        trySetEditMode(resize, 10);
    }

    private static com.codename1.ui.geom.Rectangle getVisibleRect(Component c) {
        com.codename1.ui.geom.Rectangle r = new com.codename1.ui.geom.Rectangle(c.getAbsoluteX() + c.getScrollX(), c.getAbsoluteY() + c.getScrollY(), c.getWidth(), c.getHeight());
        while ((c = c.getParent()) != null) {
            com.codename1.ui.geom.Rectangle.intersection(r.getX(), r.getY(), r.getWidth(), r.getHeight(),
                    c.getAbsoluteX() + c.getScrollX(), c.getAbsoluteY() + c.getScrollY(), c.getWidth(), c.getHeight(),
                    r);

        }
        return r;

    }

    /**
     * Wrap the setEditMode method so that it is "safe" to set to resize edit mode.
     * This will try to set to the "resize" edit mode, and will spawn a thread
     * to check 200 ms later to make sure that the text area is not covered by the
     * keyboard.  If it is covered by the keyboard, it will switch to pan edit mode.
     * This is preferable since resize edit mode works better in general so we'd like
     * to use resize whenever possible.
     *
     * This change is to minimize the number of occurrences of this bug:
     * https://github.com/codenameone/CodenameOne/issues/1827
     *
     * Some attempts were made to fix this bug directly by wrapping the textarea
     * inside a ScrollView, but it caused some issues when the user tries to make text selections
     * on the textview content - which causes Android to implicitly *change* to resize edit mode
     * without actually letting us know.  This gist shows that attempt:
     * https://gist.github.com/shannah/471033878e53c1fc297680fa85f6fd20
     *
     *
     * @param resize
     */
    private static void trySetEditMode(final boolean resize, final int retriesRemaining) {
        if (trySetEditModeCount > 100) {
            trySetEditModeCount = 0;
        }
        final int thisCount = trySetEditModeCount++;
        if (resize != resizeMode) {
            setEditMode(resize);
        }
        if (resize) {
            // We would like to set pan mode, but we must do this with some protections
            // since pan mode might cover the text area

            new Thread(new Runnable() {
                public void run() {
                    Util.sleep(100);
                    if (thisCount != trySetEditModeCount-1) {
                        return;
                    }
                    AndroidNativeUtil.getActivity().runOnUiThread(new Runnable() {
                        public void run() {
                            if (thisCount != trySetEditModeCount-1) {
                                return;
                            }
                            if (sInstance == null || sInstance.mEditText == null || sInstance.mEditText.mTextArea == null) {
                                return;
                            }
                            com.codename1.ui.Font font = sInstance.mEditText.mTextArea.getStyle().getFont();
                            float fontSize = (font == null || font.getPixelSize() == 0) ? Display.getInstance().convertToPixels(4) : font.getPixelSize();
                            com.codename1.ui.geom.Rectangle visibleRect = getVisibleRect(sInstance.mEditText.mTextArea);
                            Rect r = new Rect();
                            AndroidImplementation.getInstance().relativeLayout.getGlobalVisibleRect(r);
                            int rootViewHeight = r.height();
                            int txtY = sInstance.mEditText.mTextArea.getAbsoluteY() + sInstance.mEditText.mTextArea.getScrollY();
                            if (txtY > rootViewHeight - 20 || visibleRect.getHeight() < fontSize) {
                                // We're off the page
                                //System.out.println("SETTING TO PAN MODE_______");
                                setEditMode(false);

                            } else {
                                if (retriesRemaining > 0) {
                                    trySetEditMode(resize, retriesRemaining-1);
                                }
                            }
                        }

                    });

                }
            }).start();
        }
    }

    private static void setEditMode(final boolean resize) {
        resizeMode = resize;

        final Activity activity = sInstance.impl.getActivity();
        final Window window = activity.getWindow();

        if (resize) {
            if (Build.VERSION.SDK_INT >= 34 && isImmersive(window)) {
                // On Android 14+, adjustResize doesn't work with immersive layouts
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
                View rootView = window.getDecorView().findViewById(android.R.id.content);
                applyImeInsetPaddingReflection(rootView);
            } else {
                // Old behavior works fine
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        } else {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        }
    }

    private static boolean isImmersive(Window window) {
        return AndroidImplementation.isImmersive(window);
    }

    private static void applyImeInsetPaddingReflection(View rootView) {
        try {
            rootView.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    try {
                        Class<?> typeClass = Class.forName("android.view.WindowInsets$Type");
                        Class<?> insetsClass = Class.forName("android.view.WindowInsets");
                        int imeType = ((Integer) typeClass.getMethod("ime").invoke(null)).intValue();

                        Object imeInsets = insetsClass.getMethod("getInsets", int.class).invoke(insets, imeType);
                        Class<?> insetsRectClass = imeInsets.getClass();

                        int bottom = ((Integer) insetsRectClass.getField("bottom").get(imeInsets)).intValue();
                        boolean isVisible = ((Boolean) insetsClass.getMethod("isVisible", int.class).invoke(insets, imeType)).booleanValue();

                        v.setPadding(0, 0, 0, isVisible ? bottom : 0);
                    } catch (Throwable e) {
                        e.printStackTrace();
                    }
                    return insets;
                }
            });

            rootView.requestApplyInsets();

        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static boolean isInputResize(){
        return resizeMode;
    }

    /**
     * The field the editor shows over, or null when none shows. Called by the accessibility
     * provider on the Android UI thread, which owns the editor: while it shows, the editor
     * stands for the field in the screen reader's tree.
     */
    static Component nativelyEditedComponent() {
        // Read once. See isActiveTextEditorHidden for why.
        InPlaceEditView instance = sInstance;
        if (instance == null || !mIsEditing || instance.isTextEditorHidden()) {
            return null;
        }
        EditView edit = instance.mEditText;
        return edit == null ? null : edit.mTextArea;
    }

    /// True while an edit has been asked for and its native field is not up yet.
    static boolean isEditStarting() {
        synchronized (editingLock) {
            return editStarting;
        }
    }

    private static void endEditStart() {
        synchronized (editingLock) {
            editStarting = false;
        }
        if (!heldKeysOutliveEdit) {
            heldKeys.clear();
        }
        rolledOverKeys.clear();
    }

    /// A Codename One key code that types a character, as a field's own key handling does.
    static boolean isTypedCharacter(int code) {
        return code >= ' ' && code != 127;
    }

    /// Holds a key that reached the application's view while the native field was being
    /// opened, to be typed into that field once it is up. Any other key that reaches the
    /// view during an edit is dropped, as it always was, and so is a system key.
    static void holdKey(KeyEvent event) {
        if (!event.isSystem() && isEditStarting()) {
            deferKey(event);
        }
    }

    /// Holds a key typed while Codename One may still be opening an editor for an earlier
    /// key: it goes to that editor, or back to Codename One when none opens.
    static void deferKey(KeyEvent event) {
        heldKeys.add(new KeyEvent(event));
    }

    /// The oldest key held, removed, or null.
    static KeyEvent takeHeldKey() {
        return heldKeys.isEmpty() ? null : heldKeys.remove(0);
    }

    // One of the held keys closed the editor they were being typed into, and the ones behind it
    // are kept for Codename One. UI thread only, like heldKeys.
    private static boolean heldKeysOutliveEdit;

    /// Hands Codename One the keys that were typed behind the one that closed the editor, now
    /// that the edit is over. An edit that began meanwhile types them itself. Runs on the
    /// UI thread.
    private static void replayKeysBehindClosedEdit(View view) {
        if (!heldKeysOutliveEdit) {
            return;
        }
        heldKeysOutliveEdit = false;
        if (isEditing() || isEditStarting()) {
            return;
        }
        // A copy: a key that may open an editor makes the view hold those after it again.
        ArrayList<KeyEvent> keys = new ArrayList<KeyEvent>(heldKeys);
        heldKeys.clear();
        for (int i = 0; i < keys.size(); i++) {
            // to its key callbacks, as dispatchKeyEvent above does and for the same reason
            keys.get(i).dispatch(view, view.getKeyDispatcherState(), view);
        }
    }

    /// Drops the releases whose press is not among the held keys: the press went to the editor
    /// that closed, and an Enter released alone would open the field again.
    private static void dropReleasesOfTypedKeys() {
        ArrayList<Integer> down = new ArrayList<Integer>();
        for (int i = 0; i < heldKeys.size(); i++) {
            KeyEvent key = heldKeys.get(i);
            Integer code = Integer.valueOf(key.getKeyCode());
            if (key.getAction() == KeyEvent.ACTION_DOWN) {
                down.add(code);
            } else if (key.getAction() == KeyEvent.ACTION_UP && !down.remove(code)) {
                heldKeys.remove(i);
                i--;
            }
        }
    }

    static void holdRolledOverKey(int code) {
        rolledOverKeys.add(Integer.valueOf(code));
    }

    static void dropRolledOverKeys() {
        rolledOverKeys.clear();
    }

    /// Types the letter of a key pressed before the open edit started and released after its
    /// field was up, which Codename One got the release of and the field dropped. Only into
    /// an edit a typed key opened: one opened otherwise -- a spreadsheet cell -- took the keys
    /// typed before it was up itself.
    static void typeIntoOpenEditor(int code) {
        InPlaceEditView instance = sInstance;
        if (editOpenedByKey > 0 && instance != null && mIsEditing && instance.mEditText != null) {
            typeCharacter(instance.mEditText, (char) code);
        }
    }

    /// Types into the field just opened what was typed while it was being opened: first the
    /// character that opened it, which Codename One hands over as the edit's initiating key,
    /// then the keys held for it. A field typed into from a hardware keyboard lost all of
    /// them -- its first letter, and every letter typed before the native field took focus.
    private void typeAhead(int initiatingKeyCode) {
        editOpenedByKey = initiatingKeyCode;
        EditView edit = mEditText;
        if (edit == null) {
            return;
        }
        if (isTypedCharacter(initiatingKeyCode)) {
            typeCharacter(edit, (char) initiatingKeyCode);
            // Then the keys that rolled over it, which the field dropped. The first one with
            // the opening key's letter is that key: the release that opened the edit was
            // itself one that rolled over an earlier release that opened nothing.
            boolean opener = false;
            for (int i = 0; i < rolledOverKeys.size(); i++) {
                int code = rolledOverKeys.get(i).intValue();
                if (!opener && code == initiatingKeyCode) {
                    opener = true;
                } else {
                    typeCharacter(edit, (char) code);
                }
            }
        }
        // An Enter or Escape among them closes the editor, which then has no field to type into
        while (mEditText == edit && !heldKeys.isEmpty()) {
            edit.dispatchKeyEvent(takeHeldKey());
        }
        if (mEditText != edit) {
            dropReleasesOfTypedKeys();
            heldKeysOutliveEdit = !heldKeys.isEmpty();
        }
    }

    // Through the field's own key handling where the character has a key, as if typed on
    // the field; as text where it has none (a character of another keyboard layout).
    private static void typeCharacter(EditView edit, char c) {
        KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(new char[] {c});
        if (events != null) {
            for (int i = 0; i < events.length; i++) {
                edit.dispatchKeyEvent(events[i]);
            }
            return;
        }
        int a = edit.getSelectionStart();
        int b = edit.getSelectionEnd();
        Editable text = edit.getText();
        text.replace(Math.max(0, Math.min(a, b)), Math.max(0, Math.max(a, b)), String.valueOf(c));
    }

    /**
     * Returns true if an edit is currently in progress, false otherwise
     */
    public static boolean isEditing() {
        // Read once. See isActiveTextEditorHidden for why.
        InPlaceEditView instance = sInstance;
        return (instance == null) ? false : instance.mIsEditing;
    }

    public static int lastEditEndReason() {
        // Read once. See isActiveTextEditorHidden for why.
        InPlaceEditView instance = sInstance;
        return (instance == null) ? REASON_UNDEFINED : instance.mLastEndEditReason;
    }

    public static void endEdit() {
        endEdit(false);
    }
    // Called on Android UI thread.
    public static void endEdit(boolean forceVKBClose) {
        if (sInstance != null) {
            sInstance.endEditing(REASON_UNDEFINED, false, forceVKBClose, 0);
            // No longer need these because end editing will allow the onComplete handler to
            // be called which will trigger a releaseEdit
            //ViewParent p = sInstance.getParent();
            //if (p != null) {
            //    ((ViewGroup) p).removeView(sInstance);
            //}
            //sInstance = null;
        }
    }

    public static void stopEdit() {
        stopEdit(false);
    }

    public static void stopEdit(boolean forceVKBClose) {
        // Read once. See isActiveTextEditorHidden for why.
        InPlaceEditView instance = sInstance;
        if (instance != null) {
            instance.endEditing(REASON_UNDEFINED, false, forceVKBClose, 0);
        }
    }

    private static void releaseEdit() {
        if (sInstance != null) {
            ViewParent p = sInstance.getParent();
            if (p instanceof ViewGroup) {
                final ViewGroup parent = (ViewGroup) p;
                try {
                    parent.removeView(sInstance);
                } catch (RuntimeException err) {
                    // Detaching the EditText runs Editor.onDetachedFromWindow, which
                    // unregisters an OnDrawListener the platform may already have
                    // dropped. ViewTreeObserver.removeOnDrawListener then reaches
                    // ArrayList.remove(-1), and an ArrayIndexOutOfBoundsException comes
                    // back out of removeView -- entirely inside framework frames, with
                    // this call the only one of ours on the stack.
                    //
                    // It takes two detach paths for one editor to line up, which is why
                    // it is occasional rather than constant: the system back tears the
                    // window down while the runnable that calls this is still queued.
                    //
                    // Nothing here can repair the platform's own bookkeeping, and the
                    // view is being thrown away either way, so the only question this
                    // answers is whether the application dies with it. It must not:
                    // this runs on the Android UI thread, where an escaping exception
                    // is an uncaught exception and the process goes -- taking the app
                    // down for closing a form that had a text field on it.
                    Log.e(TAG, "removeView threw while releasing the editor: "
                            + err + " " + Log.getStackTraceString(err));

                    // The throw lands inside dispatchDetachedFromWindow(), and
                    // ViewGroup.removeViewInternal only takes the child out of its
                    // array and clears its parent pointer AFTER that call returns. So
                    // this view is still a child of parent, and the caller is about to
                    // add a second InPlaceEditView next to it. Left alone that stacks
                    // overlays, and the stale one is still hit-testable above the form.
                    //
                    // GONE first, because that part cannot fail to matter: a GONE child
                    // is not measured, not drawn and not offered touches, so the leftover
                    // stops being able to intercept anything even if it never leaves the
                    // hierarchy.
                    orphanEditView(parent, sInstance);
                }
            }
            // Cleared whether or not the detach threw -- but only after the failed
            // path above has hidden the leftover and queued its removal, so "no
            // sInstance" never means "an invisible editor is still taking input".
            // Leaving it set instead would wedge every later edit against a view that
            // is half out of the hierarchy.
            sInstance = null;
        }
    }

    /**
     * Disposes of an edit view that removeView() failed to detach.
     *
     * Hides it immediately so it cannot draw or take touches, then asks for the
     * removal again on a later turn of the looper. By then the window teardown that
     * collided with the first attempt has finished and the view's attach info is
     * cleared, so ViewGroup skips dispatchDetachedFromWindow() entirely -- which is
     * the call that threw. If it throws anyway the view stays GONE and harmless,
     * which is why the retry is best effort rather than a loop.
     */
    private static void orphanEditView(final ViewGroup parent, final InPlaceEditView orphan) {
        try {
            orphan.setVisibility(View.GONE);
        } catch (RuntimeException err) {
            Log.e(TAG, "could not hide the leftover editor: " + err);
        }
        try {
            parent.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (orphan.getParent() == parent) {
                            parent.removeView(orphan);
                        }
                    } catch (RuntimeException err) {
                        Log.e(TAG, "leftover editor could not be detached on retry: " + err);
                    }
                }
            });
        } catch (RuntimeException err) {
            Log.e(TAG, "could not queue the leftover editor removal: " + err);
        }
    }

    private static int lastTextAreaX, lastTextAreaY, lastTextAreaWidth, lastTextAreaHeight;

    /*
    public static void reLayoutEdit() {
        if (sInstance != null && sInstance.mEditText != null) {

            TextArea txt = sInstance.mEditText.mTextArea;
            if (txt != null) {
                int txty = txt.getAbsoluteY() + txt.getScrollY();
                int txtx = txt.getAbsoluteX() + txt.getScrollX();
                int w = txt.getWidth();
                int h = txt.getHeight();

                sInstance.mEditLayoutParams.setMargins(txtx, txty, 0, 0);
                sInstance.mEditLayoutParams.width = w;
                sInstance.mEditLayoutParams.height = h;
                sInstance.mEditText.requestLayout();
                sInstance.invalidate();
                sInstance.setVisibility(VISIBLE);
                sInstance.bringToFront();
            }
        }

    }*/

    public static void reLayoutEdit() {
        reLayoutEdit(false);
    }

    public static void reLayoutEdit(boolean force) {

        if (mIsEditing && !isActiveTextEditorHidden() && sInstance != null && sInstance.mEditText != null) {
            final TextArea txt = sInstance.mEditText.mTextArea;
            if (!force && lastTextAreaX == txt.getAbsoluteX() + txt.getScrollX() &&
                    lastTextAreaY == txt.getAbsoluteY() + txt.getScrollY() &&
                    lastTextAreaWidth == txt.getWidth() &&
                    lastTextAreaHeight == txt.getHeight()) {
                return;
            }
            Display.getInstance().callSerially(new Runnable() {
                public void run() {
                    if (mIsEditing && !isActiveTextEditorHidden() && sInstance != null && sInstance.mEditText != null) {

                        if (txt != null) {

                            if (sInstance.mEditText.mTextArea != txt) {
                                //has changed in between, skip or would change location back to old field
                                return;
                            }

                            final int txty = lastTextAreaY = txt.getAbsoluteY() + txt.getScrollY();
                            final int txtx = lastTextAreaX = txt.getAbsoluteX() + txt.getScrollX();
                            final int w = lastTextAreaWidth = txt.getWidth();
                            final int h = lastTextAreaHeight = txt.getHeight();


                            final InPlaceEditView instance = sInstance;
                            if (instance != null) {
                                instance.impl.getActivity().runOnUiThread(new Runnable() {
                                    public void run() {
                                    if (mIsEditing && !isActiveTextEditorHidden() && sInstance != null && sInstance.mEditText != null) {

                                        if (sInstance.mEditText.mTextArea != txt) {
                                            //has changed in between, skip or would change location back to old field
                                            return;
                                        }

                                        sInstance.mEditLayoutParams.setMargins(txtx, txty, 0, 0);
                                        sInstance.mEditLayoutParams.width = w;
                                        sInstance.mEditLayoutParams.height = h;
                                        if (!txt.isSingleLineTextArea() && txt.getDoneListener() != null) {
                                            sInstance.mEditText.getLayoutParams().width = w;
                                            sInstance.mEditText.getLayoutParams().height = h;
                                            sInstance.mEditText.setMaxWidth(w);
                                            sInstance.mEditText.setMaxHeight(h);
                                            sInstance.setHorizontalScrollBarEnabled(false);
                                            sInstance.mEditText.setHorizontallyScrolling(false);
                                        }



                                        sInstance.mEditText.requestLayout();
                                        sInstance.invalidate();
                                        if (sInstance.getVisibility() != VISIBLE) {
                                            sInstance.setVisibility(VISIBLE);
                                        }
                                        sInstance.bringToFront();
                                    }
                                }
                            });
                            }
                        }
                    }
                }
            });
        }
    }

    /**
     * The field whose editor is to open with its whole text selected, set by
     * selectAll(...) when the editor is not on that field yet and taken by the next
     * startEditing. Owned by the Android UI thread, as sInstance is.
     */
    private static TextArea selectAllOnStart;

    /**
     * Selects the whole text of the editor editing textArea, as Select All does: typing
     * replaces it. Editing starts on the UI thread, so this goes there too and lands after
     * the edit that was started before it. When the editor is still on another field -- a
     * switch waits for that one to close first -- the selection is made as this field's
     * editing starts.
     */
    static void selectAll(AndroidImplementation impl, final TextArea textArea) {
        if (impl.getActivity() == null) {
            return;
        }
        impl.getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                EditView editView = getCurrentEditView();
                if (editView != null && editView.mTextArea == textArea) {
                    selectAllOnStart = null;
                    editView.selectAll();
                } else {
                    selectAllOnStart = textArea;
                }
            }
        });
    }

    private static TextArea getCurrentTextArea() {
        InPlaceEditView ev = sInstance;
        EditView editView = ev != null ? ev.mEditText : null;
        return editView != null ? editView.mTextArea : null;
    }
    
    private static EditView getCurrentEditView() {
        InPlaceEditView ev = sInstance;
        return ev != null ? ev.mEditText : null;
    }
    
    /**
     * Entry point for using this class
     * @param impl The current running activity
     * @param component Any subclass of com.codename1.ui.TextArea
     * @param inputType One of the TextArea's input-type constants
     */
    public static void edit(final AndroidImplementation impl, final Component component, final int inputType) {
        edit(impl, component, inputType, 0);
    }

    /// Opens the native editor over `component`. `initiatingKeyCode` is the character typed
    /// on the field to open it, or 0: it is typed into the editor as its first key.
    static void edit(final AndroidImplementation impl, final Component component, final int inputType, final int initiatingKeyCode) {
        if (impl.getActivity() == null) {
            throw new IllegalArgumentException("activity is null");
        }

        if (component == null) {
            throw new IllegalArgumentException("component is null");
        }

        if (!(component instanceof TextArea)) {
            throw new IllegalArgumentException("component must be instance of TextArea");
        }



        final TextArea textArea = (TextArea) component;
        textArea.registerAsInputDevice();
        // before the native editor is set up on the UI thread: it asks whether the surface
        // speaks for this field, and the answer comes from the snapshot taken here
        AndroidAutofill.entered(textArea);
        final String initialText = textArea.getText();
        textArea.putClientProperty("InPlaceEditView.initialText", initialText);
        
        // The very first time we try to edit a string, let's determine if the
        // system default is to do async editing.  If the system default
        // is not yet set, we set it here, and it will be used as the default from now on
        //  We do this because the nativeInstance.isAsyncEditMode() value changes
        // to reflect the currently edited field so it isn't a good way to keep a
        // system default.
        String defaultAsyncEditingSetting = Display.getInstance().getProperty("android.VKBAlwaysOpen", null);
        if (defaultAsyncEditingSetting == null) {
            defaultAsyncEditingSetting = impl.isAsyncEditMode() ? "true" : "false";
            Display.getInstance().setProperty("android.VKBAlwaysOpen", defaultAsyncEditingSetting);

        }
        boolean asyncEdit = "true".equals(defaultAsyncEditingSetting) ? true : false;

        // Check if the form has any setting for asyncEditing that should override
        // the application defaults.
        final Form parentForm = component.getComponentForm();
        if (parentForm == null) {
            com.codename1.io.Log.p("Attempt to edit text area that is not on a form.  This is not supported");
            return;
        }
        if (parentForm.getClientProperty("asyncEditing") != null) {
            Object async = parentForm.getClientProperty("asyncEditing");
            if (async instanceof Boolean) {
                asyncEdit = ((Boolean)async).booleanValue();
                //Log.p("Form overriding asyncEdit due to asyncEditing client property: "+asyncEdit);
            }
        }

        if (parentForm.getClientProperty("android.asyncEditing") != null) {
            Object async = parentForm.getClientProperty("android.asyncEditing");
            if (async instanceof Boolean) {
                asyncEdit = ((Boolean)async).booleanValue();
                //Log.p("Form overriding asyncEdit due to ios.asyncEditing client property: "+asyncEdit);
            }

        }

        if (parentForm.isFormBottomPaddingEditingMode()) {
            asyncEdit = true;
        }


        // If the field itself explicitly sets async editing behaviour
        // then this will override all other settings.
        if (component.getClientProperty("asyncEditing") != null) {
            Object async = component.getClientProperty("asyncEditing");
            if (async instanceof Boolean) {
                asyncEdit = ((Boolean)async).booleanValue();
                //Log.p("Overriding asyncEdit due to field asyncEditing client property: "+asyncEdit);
            }
        }

        if (component.getClientProperty("android.asyncEditing") != null) {
            Object async = component.getClientProperty("android.asyncEditing");
            if (async instanceof Boolean) {
                asyncEdit = ((Boolean)async).booleanValue();
                //Log.p("Overriding asyncEdit due to field ios.asyncEditing client property: "+asyncEdit);
            }

        }

        final boolean resizeEditMode = "resize".equalsIgnoreCase(String.valueOf(component.getClientProperty("android.editMode")));
        final boolean panEditMode = "pan".equalsIgnoreCase(String.valueOf(component.getClientProperty("android.editMode")));
        
        
        //if true, then in async mode we are currently editing and are switching to another field
        final boolean isEditedFieldSwitch;

        // If we are already editing, we need to finish that up before we proceed to edit the next field.
        synchronized(editingLock) {
            if (mIsEditing) {

                if (impl.isAsyncEditMode()) {
                    // Using isEditedFieldSwitch was causing issues with cursors not showing up.
                    // https://github.com/codenameone/CodenameOne/issues/2353
                    // https://stackoverflow.com/questions/49004370/focus-behaviour-in-textarea-in-cn1
                    // Disabling this feature by default now, but can be re-enabled by setting
                    // Display.getInstance().setProperty("android.reuseTextEditorOnSwitch", "true");
                    // This editedFieldSwitch feature was added a while back to improve experience on older
                    // Android devices where the field switching was going too slow. 
                    // https://github.com/codenameone/CodenameOne/issues/2012
                    // This issue was resolved in this commit (https://github.com/jaanushansen/CodenameOne/commit/f3e53a80704149e4d7cde276d01c1368bcdcfe2c)
                    // which was submitted as part of a pull request.  This fix has been the source of several
                    // regressions, mostly related to properties not being propagated properly when a text field is changed
                    // However, this issue (with the cursor not showing up), doesn't appear to have a simple solution
                    // so, I'm disabling this feature for now.
                    isEditedFieldSwitch = "true".equals(Display.getInstance().getProperty("android.reuseTextEditorOnSwitch", "false"));
                    final String[] out = new String[1];
                    TextArea prevTextArea = null;
                    if(sInstance != null && sInstance.mLastEditText != null) {
                        prevTextArea = sInstance.mLastEditText.getTextArea();
                    }

                    if (prevTextArea != null) {
                        final TextArea fPrevTextArea = prevTextArea;
                        final String retVal = sInstance.mLastEditText.getText().toString();
                        Display.getInstance().callSerially(new Runnable() {
                            public void run() {
                                Display.getInstance().onEditingComplete(fPrevTextArea, retVal);
                                textArea.requestFocus();
                            }
                        });
                    }


                    InPlaceEditView.setEditedTextField(textArea);

                    nextTextArea = null;
                } else {
                    isEditedFieldSwitch = false;

                    final InPlaceEditView instance = sInstance;
                    if (instance != null && instance.mEditText != null && instance.mEditText.mTextArea == textArea) {
                        instance.showTextEditorAgain();
                        return;
                    }
                    if (!isClosing && sInstance != null && sInstance.mEditText != null) {
                        isClosing = true;

                        impl.getActivity().runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                instance.endEditing(REASON_UNDEFINED, true, 0);
                            }
                        });
                    }

                    afterClose = new Runnable() {

                        @Override
                        public void run() {
                            impl.callHideTextEditor();
                            Display.getInstance().editString(component, textArea.getMaxSize(), inputType, textArea.getText(), initiatingKeyCode);
                        }

                    };
                    return;
                }
            } else {
                isEditedFieldSwitch = false;
            }
            mIsEditing = true;
            editStarting = true;
            isClosing = false;
            afterClose = null;
        }

        impl.setAsyncEditMode(asyncEdit);

        //textArea.setPreferredSize(prefSize);
        if (!impl.isAsyncEditMode() && textArea instanceof TextField) {
            ((TextField) textArea).setEditable(false);
        }

        final boolean scrollableParent = isScrollableParent(textArea);
        // We wrap the text area so that we can safely pass data across to the
        // android UI thread.
        final TextAreaData textAreaData = new TextAreaData(textArea);

        // Posted once what runs when the edit ends is in place, below: an Enter typed ahead of the
        // field closes the editor within it.
        final Runnable start = new Runnable() {

            @Override
            public void run() {
                try {
		if (!isEditedFieldSwitch) {
                    releaseEdit();

                    if (sInstance == null) {
                        sInstance = new InPlaceEditView(impl);
                        impl.relativeLayout.addView(sInstance);
                    }

                    // Let's try something new here
                    // We'll ALWAYS try resize edit mode (since it just works better)
                    // But we'll detect whether the field is still covered by the keyboard
                    // and switch to pan mode if necessary.



		}

		        if (panEditMode) {
		            setEditMode(false);
                } else if (resizeEditMode) {
		            setEditMode(true);
                } else if( parentForm.isFormBottomPaddingEditingMode()) {
                    setEditMode(true);
                } else if (scrollableParent) {
                    setEditMode(false);
                }else{
                    trySetEditMode(true);
                }
                sInstance.startEditing(impl.getActivity(), textAreaData, initialText, inputType, isEditedFieldSwitch);
                sInstance.typeAhead(initiatingKeyCode);
                } finally {
                    endEditStart();
                }
            }
        };

        final String[] out = new String[1];

        // In case the contents of the text area are changed while editing is in progress
        // we should propagate the changes to the native text field.
        final DataChangedListener textAreaDataChanged = new DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                if (suppressDataChangedEvent) {
                    // We ignore changed events that were actually initiated by
                    // the user typing in the text field.  
                    // https://github.com/codenameone/CodenameOne/issues/3343
                    return;
                }
                TextArea currTextArea = getCurrentTextArea();
                if (currTextArea != textArea) {
                    // This is not the active text area anymore
                    textArea.removeDataChangedListener(this);
                    return;
                }
                final String newText = textArea.getText();
                EditView currEditView = getCurrentEditView();
                if (currEditView == null || currEditView.mTextArea != textArea) {
                    textArea.removeDataChangedListener(this);
                    return;
                }
                
                String existingText = currEditView.getText().toString();
                // We use the com.codename1.compat version
                // because Objects.equals was not available until API 19
                if (!com.codename1.compat.java.util.Objects.equals(newText, existingText)) {
                    impl.getActivity().runOnUiThread(new Runnable() {
                        public void run() {
                            TextArea currTextArea = getCurrentTextArea();
                            EditView currEditView = getCurrentEditView();
                            if (currTextArea != textArea || currEditView == null || currEditView.mTextArea != textArea) {
                                return;
                            }
                            String existingText = currEditView.getText().toString();
                            // We use the com.codename1.compat version
                            // because Objects.equals was not available until API 19
                            if (!com.codename1.compat.java.util.Objects.equals(newText, existingText)) {
                                // We need to suppress the Android text change events
                                // to prevent weird things from happening.  E.g. https://github.com/codenameone/CodenameOne/issues/3349
                                suppressTextChangeEvent = true;
                                currEditView.setText(newText);
                                suppressTextChangeEvent = false;
                            }
                            
                        }
                    });
                }
                
            }
        };
        textArea.addDataChangedListener(textAreaDataChanged);

        // In order to reuse the code the runs after edit completion, we will wrap it in a runnable
        // For sync edit mode, we will just run onComplete.run() at the end of this method.  For
        // Async mode we add the Runnable to the textarea as a client property, then run it
        // when editing eventually completes.
        Runnable onComplete = new Runnable() {
            public void run() {
                textArea.removeDataChangedListener(textAreaDataChanged);
                if (!impl.isAsyncEditMode() && textArea instanceof TextField) {
                    ((TextField) textArea).setEditable(true);
                }
                textArea.setPreferredSize(null);

                if(sInstance != null && sInstance.mLastEditText != null && sInstance.mLastEditText.mTextArea == textArea){
                    String retVal = sInstance.mLastEditText.getText().toString();

                    if (!impl.isAsyncEditMode()) {
                        sInstance.mLastEditText = null;
                        impl.getActivity().runOnUiThread(new Runnable() {

                            public void run() {
                                releaseEdit();
                            }
                        });
                    }
                    out[0] = retVal;
                }else{
                    out[0] = initialText;
                }

                Display.getInstance().onEditingComplete(component, out[0]);
                if (impl.isAsyncEditMode()) {
                    impl.callHideTextEditor();
                } else {


                    // the call to releaseEdit above should remove the native text editor and
                    // set sInstance to null
                    // We would like to wait for that to happen before we release our isEditing
                    // lock.
                    if (sInstance != null) {
                        Display.getInstance().invokeAndBlock(new Runnable() {
                            public void run() {
                                while (sInstance != null) {
                                    com.codename1.io.Util.sleep(5);
                                }
                            }

                        });
                    }
                }


                // Release the editing flag
                synchronized (editingLock) {
                    mIsEditing = false;
                }
                impl.getActivity().runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (impl.myView != null) {
                            replayKeysBehindClosedEdit(impl.myView.getAndroidView());
                        }
                    }
                });

                // If anyone attempted to call edit() while we were still editing,
                // the last such attempt will have been added to the afterClose handler
                // as a runnable ... this should take priority over the "nextTextArea" setting
                if (afterClose != null) {
                    Display.getInstance().callSerially(afterClose);
                } else if (nextTextArea != null) {
                    final TextArea next = nextTextArea;
                    nextTextArea = null;
                    next.requestFocus();
                    Display.getInstance().callSerially(new Runnable() {

                        public void run() {
                            Display.getInstance().editString(next,
                                    next.getMaxSize(),
                                    next.getConstraint(),
                                    next.getText());
                        }
                    });
                }

            }
        };
        final boolean async = impl.isAsyncEditMode();
        if (async) {
            component.putClientProperty("android.onAsyncEditingComplete", onComplete);
        } else {
            // Make this call synchronous
            // We set this flag so that waitForEditCompletion can block on it.
            // The flag will be released inside the endEditing method which will
            // allow the method to proceed.
            waitingForSynchronousEditingCompletion = true;
        }
        impl.getActivity().runOnUiThread(start);
        textArea.requestFocus();
        textArea.repaint();
        if (async) {
            return;
        }
        waitForEditCompletion();

        onComplete.run();
    }

    public static void setEditedTextField(final TextArea textarea) {
        Display display = Display.getInstance();
        Runnable task = new Runnable(){
            public void run() {
                AndroidImplementation.getInstance().setFocusedEditingText(textarea);
            }
        };
        if (display.isEdt()) {
            task.run();
        } else {
            display.callSeriallyAndWait(task);
        }
    }

    private static boolean isScrollableParent(Component c){
        Container p = c.getParent();
        Font f = c.getStyle().getFont();
        float pixelSize = f == null ? Display.getInstance().convertToPixels(4) : f.getPixelSize();
        while( p != null){

            if(Accessor.scrollableYFlag(p) && p.getAbsoluteY() + p.getScrollY() < Display.getInstance().getDisplayHeight() / 2 - pixelSize * 2){
                return true;
            }
            p = p.getParent();
        }
        return false;
    }

    private class DebugResultReceiver extends ResultReceiver {

        private static final String TAG = "InPlaceEditView.ResultReceiver";
        private SparseArray<String> mResultToStringMap = new SparseArray<String>();

        public DebugResultReceiver(Handler handler) {
            super(handler);
            mResultToStringMap.append(InputMethodManager.RESULT_HIDDEN, "RESULT_HIDDEN");
            mResultToStringMap.append(InputMethodManager.RESULT_SHOWN, "RESULT_SHOWN");
            mResultToStringMap.append(InputMethodManager.RESULT_UNCHANGED_HIDDEN, "RESULT_UNCHANGED_HIDDEN");
            mResultToStringMap.append(InputMethodManager.RESULT_UNCHANGED_SHOWN, "RESULT_UNCHANGED_SHOWN");
        }

        protected void onReceiveResult(int resultCode, Bundle resultData) {
            String resultStr = mResultToStringMap.get(resultCode, "Unknown");

            Log.i(TAG, "resultCode = " + resultStr);
        }
    }

    private class TextChange {
        String textToAppend;
        int atPos;
        int deleteLength;


    }

    // flag to suppress CN1 data changed events.  This is used to prevent the 
    // data changed listener from processing changes to the text that were initiated
    // by the user typing.  
    // Necessary to fix https://github.com/codenameone/CodenameOne/issues/3343
    private static boolean suppressDataChangedEvent;
    
    // flag to suppress (native android) text change events.  This is used
    // to prevent the beforeTextChanged() and afterTextChanged() methods from
    // executing on changes that we initiated programmatically. 
    // It fixes https://github.com/codenameone/CodenameOne/issues/3349
    private static boolean suppressTextChangeEvent;

    class EditView extends AutoCompleteTextView {

        private InPlaceEditView mInPlaceEditView;
        private TextArea mTextArea = null;
        /// The edited field's name for TalkBack, from its snapshot; set for every field this
        /// editor is reused for.
        String accessibilityName;

        @Override
        public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            // read after the text, as the field's own node reads it when it is not being edited;
            // that node is left out of the tree while this editor stands in for it, so its name
            // is taken from there, whatever named it
            if (Build.VERSION.SDK_INT >= 26
                    && (info.getHintText() == null || info.getHintText().length() == 0)) {
                String name = mTextArea == null ? null
                        : AndroidAccessibilityProvider.fieldName(impl.getAccessibilityTreeSnapshot(), mTextArea);
                if (name == null || name.length() == 0) {
                    name = accessibilityName;
                }
                if (name != null && name.length() > 0 && !name.equals(String.valueOf(getText()))) {
                    info.setHintText(name);
                }
            }
        }

        TextArea getTextArea() {
            return mTextArea;
        }
        private ResetableTextWatcher mTextWatcher = new ResetableTextWatcher() {

            private boolean started = false;
            private TextChange currChange;
            private int lastInsertStartPos;
            private int lastInsertBeforeCount;
            private int lastInsertAfterCount;

            /**
             * Reset status after connected textarea change.
             */
            @Override
            public void reset() {
                started = false;
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                if (suppressTextChangeEvent) {
                    // If this change was initiated programmatically in a datachanged event
                    // then we don't want to process the change here as it causes weird things to happen.
                    // E.g https://github.com/codenameone/CodenameOne/issues/3349
                    return;
                }
                // We use this hook to catch keyboard strokes in async edit mode while the
                // edit text field is hidden.
                currChange = new TextChange();
                currChange.atPos = start;
                lastInsertAfterCount = after;
                lastInsertBeforeCount = count;
                lastInsertStartPos = start;
                if (mIsEditing && impl.isAsyncEditMode() && isTextEditorHidden()) {

                    // If the text editor is hidden, and the user starts typing in the
                    // keyboard (because we're in async edit mode), then we need to
                    // trigger the native editor to display again.
                    showTextEditorAgain();
                }
            }

            @Override
            public void afterTextChanged(final Editable s) {
                if (suppressTextChangeEvent) {
                    // If this change was initiated programmatically in a datachanged event
                    // then we don't want to process the change here as it causes weird things to happen.
                    // E.g https://github.com/codenameone/CodenameOne/issues/3349
                    return;
                }
                if (isEditing() && mTextArea != null) {
                    try {
                        final String actualString = s.toString();
                        AndroidAutofill.valueChanged(mTextArea, actualString);
                        //make sure to start send events to the cn1 textfield only
                        //when the first string equals to the initial text
                        if (!started) {
                            if (mTextArea.getText().equals(actualString)) {
                                started = true;
                            }
                            return;
                        }

                        synchronized (InPlaceEditView.this) {

                            // In Async Edit mode, we may have just triggered a "showTextEditorAgain" in the
                            // beforeTextChanged event.  However this will trigger some async stuff on the
                            // EDT and the UI thread to initialize the native editor with the contents
                            // of the CN1 TextArea.  That created an inputBuffer to catch key strokes in
                            // the mean time so that they will be added correctly to the
                            // native editor when it is ready.
                            if (inputBuffer != null) {
                                if (lastInsertBeforeCount > lastInsertAfterCount) {
                                    currChange.deleteLength = lastInsertBeforeCount - lastInsertAfterCount;
                                    inputBuffer.add(currChange);
                                    currChange = null;
                                } else if (lastInsertBeforeCount < lastInsertAfterCount) {
                                    currChange.textToAppend = actualString.substring(lastInsertStartPos, actualString.length() - lastInsertAfterCount + 1);
                                    inputBuffer.add(currChange);
                                    currChange = null;
                                }
                            }
                        }

                        Display.getInstance().callSerially(new Runnable() {

                            @Override
                            public void run() {
                                if (!actualString.equals(mTextArea.getText())) {
                                    // Prevent data change event
                                    // https://github.com/codenameone/CodenameOne/issues/3343
                                    suppressDataChangedEvent = true; 
                                       
                                    mTextArea.setText(actualString);
                                    suppressDataChangedEvent = false;
                                }
                            }
                        });
                    } catch (Exception e) {
                        Log.e(TAG, e.toString() + " " + Log.getStackTraceString(e));
                    }
                }
            }
        };

        /**
         * Constructor
         * @param context
         * @param inPlaceEditView
         */
        public EditView(Context context, TextArea textArea, InPlaceEditView inPlaceEditView, int style) {
            super(context, null, style);
            mInPlaceEditView = inPlaceEditView;
            mTextArea = textArea;
            setBackgroundColor(Color.TRANSPARENT);
        }

		/**
		 * Connects to other textArea.
		 */
        public void switchToTextArea(TextArea other) {
            mTextWatcher.reset();
            if (this.mTextArea != null && this.mTextArea != other) {
                Display.getInstance().onEditingComplete(this.mTextArea, this.mTextArea.getText());
            }
            
            this.mTextArea = other;
            this.setInputType(defaultInputType);
            this.setImeOptions(defaultIMEOptions);
            if (defaultKeyListener != null) {
                setKeyListener(defaultKeyListener);
            }
            setTransformationMethod(null);
            if (defaultMaxLines != -2) {
                setMaxLines(defaultMaxLines);
            }
        }

        @Override
        public void onEditorAction(int actionCode) {
			Runnable task = mInPlaceEditView.onEditorAction(actionCode);
            if (task != null) {
            super.onEditorAction(actionCode);
                task.run();
            }
        }

        @Override
        public boolean onKeyPreIme(int keyCode, KeyEvent event) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                // This press closes the editor and is spent on that. Android 16 also hands
                // the same press to the activity's back callback, between its DOWN and its
                // UP, and the callback stands down only for a gesture the key path has
                // claimed -- unclaimed, it ran the form's back command too, so one Back
                // over a search field closed the keyboard AND left the app.
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    PredictiveBackBridge.keyEventBackStarted();
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    PredictiveBackBridge.keyEventBackFinished();
                }
                endEditing(InPlaceEditView.REASON_SYSTEM_KEY, false, true, 0);
                return true;
            }
            // An input method that is not serving this field yet takes none of its keys. The field
            // takes the focus first and the input method follows when it restarts input on it; a
            // hardware key in between was lost with Gboard (and arrived with no input method
            // enabled), so letters typed just after a field opened went missing. Until then the
            // key goes to the field's own key handling, as it does with no input method at all.
            if (!event.isSystem() && mInputManager != null && !mInputManager.isActive(this)) {
                event.dispatch(this, getKeyDispatcherState(), this);
                return true;
            }
            return super.onKeyPreIme(keyCode, event);
        }


        @Override
        public boolean onKeyDown(int keyCode, KeyEvent event) {
            // If the user presses the back button, or the menu button
            // we must terminate editing, to allow EDT to handle events
            // again
            switch(keyCode) {
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_MENU:
                    endEditing(InPlaceEditView.REASON_SYSTEM_KEY, false, true, 0);
                    break;
		case KeyEvent.KEYCODE_ENTER:
                    if (mEditText.mTextArea != null && mEditText.mTextArea.isSingleLineTextArea())
                        onEditorAction(EditorInfo.IME_ACTION_DONE);
                    break;
                case KeyEvent.KEYCODE_ESCAPE:
                    endEditing(InPlaceEditView.REASON_IME_ACTION, false, true, EditorInfo.IME_ACTION_DONE, keyCode);
                    break;
                case KeyEvent.KEYCODE_TAB:
                    onEditorAction(EditorInfo.IME_ACTION_NEXT);
                    break;
            }

            return super.onKeyDown(keyCode, event);
        }



    }

    public class MyPasswordTransformationMethod extends PasswordTransformationMethod {

        @Override
        public CharSequence getTransformation(CharSequence source, View view) {
            return new PasswordCharSequence(source);
        }

        private class PasswordCharSequence implements CharSequence {

            private CharSequence mSource;

            public PasswordCharSequence(CharSequence source) {
                mSource = source; // Store char sequence
            }

            public char charAt(int index) {
                return '\u25CF'; // This is the important part
            }

            public int length() {
                return mSource.length(); // Return default
            }

            public CharSequence subSequence(int start, int end) {
                return mSource.subSequence(start, end); // Return default
            }
        }
    };
}
interface ResetableTextWatcher extends TextWatcher {

    public void reset();

}
