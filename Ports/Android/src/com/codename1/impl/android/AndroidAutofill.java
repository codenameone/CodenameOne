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
package com.codename1.impl.android;

import android.graphics.Rect;
import android.text.InputType;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewStructure;
import android.view.autofill.AutofillManager;
import android.view.autofill.AutofillValue;

import com.codename1.impl.AutofillFields;
import com.codename1.ui.AutofillHint;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/// The bridge between Codename One's autofill hints and the Android autofill framework.
///
/// Codename One draws every field of a form onto one rendering surface, and an autofill service
/// can only pair a username with its password when it sees both fields at once. So the surface
/// describes the hinted fields of the current form as a virtual view structure: one virtual child
/// per field, carrying its hints, bounds, value and input type. A field being edited is announced
/// as that child being entered, whichever native view actually holds the keyboard.
///
/// The structure is a snapshot taken on the EDT, where the components live, and read on Android's
/// UI thread, where the framework asks for it. The snapshot is immutable and handed across in an
/// `AtomicReference`, so the UI thread never reads a component.
final class AndroidAutofill {
    private AndroidAutofill() {
    }

    /// Client property holding a field's virtual autofill id, so the id stays the same for the
    /// field across snapshots for as long as the field exists. Read and written on the EDT only.
    private static final String ID_PROPERTY = "cn1$androidAutofillId";

    /// The next virtual id handed out; EDT only. Starts above zero because the framework reserves
    /// no value, but zero reads as "unset" in a debugger.
    private static int nextId = 1;

    private static final AtomicReference<Node[]> SNAPSHOT = new AtomicReference<Node[]>(new Node[0]);

    /// One hinted field as the autofill framework sees it. Immutable.
    static final class Node {
        final int id;
        final String[] hints;
        final Rect bounds;
        final String text;
        final boolean password;
        final boolean multiline;
        final TextArea field;

        Node(int id, String[] hints, Rect bounds, String text, boolean password, boolean multiline, TextArea field) {
            this.id = id;
            this.hints = hints;
            this.bounds = bounds;
            this.text = text;
            this.password = password;
            this.multiline = multiline;
            this.field = field;
        }
    }

    /// Maps a W3C autocomplete token (an `AutofillHint` value) to the Android autofill hints that
    /// describe it.
    ///
    /// The strings are spelled out rather than referenced, because the port compiles against an
    /// android.jar older than most of the constants. They are the values of
    /// `androidx.autofill.HintConstants` (androidx.autofill 1.1.0) and `View.AUTOFILL_HINT_*`; the
    /// string is the contract, since it is what an autofill service matches on. Where androidx
    /// has a precise hint and the platform only a coarse one, both are given, precise first, so a
    /// service that knows only the platform's still recognises the field.
    ///
    /// #### Parameters
    ///
    /// - `hint`: the Codename One hint, possibly carrying the `webauthn` token
    ///
    /// #### Returns
    ///
    /// the Android hints, or null when Android has no hint for the purpose
    static String[] androidHints(String hint) {
        String p = AutofillHint.purpose(hint);
        if (p == null) {
            return null;
        }
        if (AutofillHint.USERNAME.equals(p)) {
            return new String[]{"username"};
        }
        if (AutofillHint.CURRENT_PASSWORD.equals(p)) {
            return new String[]{"password"};
        }
        if (AutofillHint.NEW_PASSWORD.equals(p)) {
            return new String[]{"newPassword"};
        }
        if (AutofillHint.ONE_TIME_CODE.equals(p)) {
            return new String[]{"smsOTPCode"};
        }
        if (AutofillHint.EMAIL.equals(p)) {
            return new String[]{"emailAddress"};
        }
        if (AutofillHint.PHONE.equals(p)) {
            return new String[]{"phoneNumber", "phone"};
        }
        if (AutofillHint.NAME.equals(p)) {
            return new String[]{"personName", "name"};
        }
        if (AutofillHint.GIVEN_NAME.equals(p)) {
            return new String[]{"personGivenName"};
        }
        if (AutofillHint.MIDDLE_NAME.equals(p)) {
            return new String[]{"personMiddleName"};
        }
        if (AutofillHint.FAMILY_NAME.equals(p)) {
            return new String[]{"personFamilyName"};
        }
        if (AutofillHint.STREET_ADDRESS.equals(p) || AutofillHint.ADDRESS_LINE1.equals(p)) {
            return new String[]{"streetAddress", "postalAddress"};
        }
        if (AutofillHint.ADDRESS_LINE2.equals(p)) {
            return new String[]{"extendedAddress"};
        }
        if (AutofillHint.CITY.equals(p)) {
            return new String[]{"addressLocality"};
        }
        if (AutofillHint.REGION.equals(p)) {
            return new String[]{"addressRegion"};
        }
        if (AutofillHint.POSTAL_CODE.equals(p)) {
            return new String[]{"postalCode"};
        }
        if (AutofillHint.COUNTRY.equals(p) || "country".equals(p)) {
            return new String[]{"addressCountry"};
        }
        if (AutofillHint.CREDIT_CARD_NUMBER.equals(p)) {
            return new String[]{"creditCardNumber"};
        }
        if (AutofillHint.CREDIT_CARD_EXPIRY.equals(p)) {
            return new String[]{"creditCardExpirationDate"};
        }
        if (AutofillHint.CREDIT_CARD_EXPIRY_MONTH.equals(p)) {
            return new String[]{"creditCardExpirationMonth"};
        }
        if (AutofillHint.CREDIT_CARD_EXPIRY_YEAR.equals(p)) {
            return new String[]{"creditCardExpirationYear"};
        }
        if (AutofillHint.CREDIT_CARD_SECURITY_CODE.equals(p)) {
            return new String[]{"creditCardSecurityCode"};
        }
        if (AutofillHint.BIRTHDAY.equals(p)) {
            return new String[]{"birthDateFull"};
        }
        // cc-name, organization and url have no Android hint; neither HintConstants nor View
        // declares one, and an invented string would be matched by no service.
        return null;
    }

    /// True when the hint asks autofill to leave the field alone.
    static boolean isOff(String hint) {
        return AutofillHint.OFF.equals(AutofillHint.purpose(hint));
    }

    /// Retakes the snapshot of the form's hinted fields. EDT only.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form whose fields the surface describes, or null for none
    static void refresh(Form form) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        List<TextArea> fields = AutofillFields.of(form);
        Node[] nodes = new Node[fields.size()];
        int count = 0;
        for (TextArea ta : fields) {
            String[] hints = androidHints(ta.getAutofillHint());
            if (hints == null) {
                continue;
            }
            Object id = ta.getClientProperty(ID_PROPERTY);
            if (!(id instanceof Integer)) {
                id = Integer.valueOf(nextId++);
                ta.putClientProperty(ID_PROPERTY, id);
            }
            int x = ta.getAbsoluteX();
            int y = ta.getAbsoluteY();
            Rect r = new Rect(x, y, x + ta.getWidth(), y + ta.getHeight());
            boolean password = (ta.getConstraint() & TextArea.PASSWORD) != 0;
            String text = ta.getText();
            nodes[count++] = new Node(((Integer) id).intValue(), hints, r, text == null ? "" : text,
                    password, !ta.isSingleLineTextArea(), ta);
        }
        if (count != nodes.length) {
            Node[] trimmed = new Node[count];
            System.arraycopy(nodes, 0, trimmed, 0, count);
            nodes = trimmed;
        }
        SNAPSHOT.set(nodes);
    }

    /// Retakes the snapshot for a form that was just shown, so the surface stops describing the
    /// previous form's fields. EDT.
    static void formShown(Form form) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        refresh(form);
        onUiThread(new Runnable() {
            public void run() {
                updateSurfaceImportance(surface());
            }
        });
    }

    /// True while the surface describes at least one field, which is what makes the surface
    /// itself worth the autofill framework's attention.
    static boolean hasFields() {
        return SNAPSHOT.get().length > 0;
    }

    /// The node for a field in the current snapshot, or null. Safe on any thread.
    static Node nodeFor(TextArea field) {
        if (field == null) {
            return null;
        }
        for (Node n : SNAPSHOT.get()) {
            if (n.field == field) {
                return n;
            }
        }
        return null;
    }

    private static Node nodeFor(int id) {
        for (Node n : SNAPSHOT.get()) {
            if (n.id == id) {
                return n;
            }
        }
        return null;
    }

    private static View surface() {
        AndroidImplementation impl = AndroidImplementation.getInstance();
        if (impl == null || impl.myView == null) {
            return null;
        }
        return impl.myView.getAndroidView();
    }

    private static AutofillManager manager(View v) {
        return (AutofillManager) v.getContext().getSystemService(AutofillManager.class);
    }

    /// Runs on Android's UI thread: immediately when already there, else posted.
    private static void onUiThread(Runnable r) {
        CodenameOneActivity a = AndroidImplementation.getActivity();
        if (a != null) {
            a.runOnUiThread(r);
        }
    }

    /// Makes the surface visible to the autofill framework while it describes fields. Without
    /// this a leaf view marked unimportant is skipped while the structure is assembled, and its
    /// virtual children with it. UI thread.
    static void updateSurfaceImportance(View v) {
        if (v == null || android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        if (hasFields() || v.getAutofillHints() != null) {
            v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
        } else {
            v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
    }

    /// Announces that a field started editing. EDT: retakes the snapshot first, so the entered
    /// child exists in the structure the service is about to ask for.
    ///
    /// #### Returns
    ///
    /// true when the surface now represents the field, so the native editor must keep out of
    /// autofill's way
    static boolean entered(TextArea field) {
        if (android.os.Build.VERSION.SDK_INT < 26 || field == null) {
            return false;
        }
        refresh(field.getComponentForm());
        final Node n = nodeFor(field);
        if (n == null) {
            return false;
        }
        onUiThread(new Runnable() {
            public void run() {
                View v = surface();
                if (v == null) {
                    return;
                }
                updateSurfaceImportance(v);
                AutofillManager afm = manager(v);
                if (afm != null) {
                    afm.notifyViewEntered(v, n.id, n.bounds);
                }
            }
        });
        return true;
    }

    /// Reports the edited value of a field the surface represents. Any thread.
    static void valueChanged(TextArea field, final String text) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        final Node n = nodeFor(field);
        if (n == null) {
            return;
        }
        onUiThread(new Runnable() {
            public void run() {
                View v = surface();
                AutofillManager afm = v == null ? null : manager(v);
                if (afm != null) {
                    afm.notifyValueChanged(v, n.id, AutofillValue.forText(text == null ? "" : text));
                }
            }
        });
    }

    /// Announces that a field stopped editing. Any thread.
    static void exited(TextArea field) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        final Node n = nodeFor(field);
        if (n == null) {
            return;
        }
        onUiThread(new Runnable() {
            public void run() {
                View v = surface();
                AutofillManager afm = v == null ? null : manager(v);
                if (afm != null) {
                    afm.notifyViewExited(v, n.id);
                }
            }
        });
    }

    /// Ends the autofill session for the form, telling the service the final values first so a
    /// password manager offers to save what was actually submitted. EDT.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form being submitted or abandoned
    ///
    /// - `commit`: true to commit (offer to save), false to cancel
    static void finish(Form form, final boolean commit) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        if (commit) {
            refresh(form);
        }
        final Node[] nodes = SNAPSHOT.get();
        // the session is over either way; the next field edited starts a fresh description
        SNAPSHOT.set(new Node[0]);
        onUiThread(new Runnable() {
            public void run() {
                View v = surface();
                AutofillManager afm = v == null ? null : manager(v);
                if (afm == null) {
                    return;
                }
                if (commit) {
                    for (Node n : nodes) {
                        afm.notifyValueChanged(v, n.id, AutofillValue.forText(n.text));
                    }
                    afm.commit();
                } else {
                    afm.cancel();
                }
            }
        });
    }

    /// Describes the snapshot as the surface's virtual children. Called by the rendering view on
    /// the UI thread when an autofill service asks for the screen's structure.
    static void provideVirtualStructure(View host, ViewStructure structure) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return;
        }
        Node[] nodes = SNAPSHOT.get();
        if (nodes.length == 0) {
            return;
        }
        String pkg = host.getContext().getPackageName();
        int first = structure.addChildCount(nodes.length);
        for (int i = 0; i < nodes.length; i++) {
            Node n = nodes[i];
            ViewStructure child = structure.newChild(first + i);
            child.setAutofillId(structure.getAutofillId(), n.id);
            child.setId(n.id, pkg, null, null);
            child.setClassName("android.widget.EditText");
            child.setAutofillHints(n.hints);
            child.setAutofillType(View.AUTOFILL_TYPE_TEXT);
            child.setAutofillValue(AutofillValue.forText(n.text));
            child.setDimens(n.bounds.left, n.bounds.top, 0, 0, n.bounds.width(), n.bounds.height());
            child.setVisibility(View.VISIBLE);
            child.setEnabled(true);
            child.setFocusable(true);
            int inputType = InputType.TYPE_CLASS_TEXT;
            if (n.password) {
                inputType |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
            } else if (n.multiline) {
                inputType |= InputType.TYPE_TEXT_FLAG_MULTI_LINE;
            }
            child.setInputType(inputType);
            // What the user typed is sensitive by default; a service must not keep it for
            // heuristics. Only the hints and ids are structural.
            child.setDataIsSensitive(true);
        }
    }

    /// Applies values an autofill service filled into the surface's virtual children. UI thread;
    /// the values are applied on the EDT, where the fields live.
    ///
    /// #### Returns
    ///
    /// true when at least one value belonged to a virtual child
    static boolean autofill(SparseArray<AutofillValue> values) {
        if (android.os.Build.VERSION.SDK_INT < 26 || values == null) {
            return false;
        }
        boolean any = false;
        for (int i = 0; i < values.size(); i++) {
            AutofillValue value = values.valueAt(i);
            Node n = nodeFor(values.keyAt(i));
            if (n == null || value == null || !value.isText()) {
                continue;
            }
            any = true;
            Display.getInstance().callSerially(new ApplyValue(n.field, n.id, value.getTextValue().toString()));
        }
        return any;
    }

    private static final class ApplyValue implements Runnable {
        private final TextArea field;
        private final int id;
        private final String text;

        ApplyValue(TextArea field, int id, String text) {
            this.field = field;
            this.id = id;
            this.text = text;
        }

        public void run() {
            // The field may have left the screen between the fill and this hop to the EDT.
            if (field.getComponentForm() == null || !field.isEditable()) {
                return;
            }
            // The fill answered the snapshot it was resolved against. The form can have changed
            // or the field opted out before this ran, so it is applied only while the current
            // snapshot still describes this field under the same id, on the form that is showing.
            Node now = nodeFor(field);
            if (now == null || now.id != id
                    || field.getComponentForm() != Display.getInstance().getCurrent()
                    || !field.isEnabled() || !field.isVisible()
                    || !AutofillFields.isFillable(field.getAutofillHint())
                    || androidHints(field.getAutofillHint()) == null) {
                return;
            }
            // TextArea.setText reaches the native editor too when this field is the one being
            // edited in place: InPlaceEditView listens for the field's data changes and copies
            // them into its EditText.
            field.setText(text);
        }
    }
}
