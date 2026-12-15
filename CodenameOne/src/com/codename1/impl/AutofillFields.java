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
package com.codename1.impl;

import com.codename1.ui.AutofillHint;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;

import java.util.ArrayList;
import java.util.List;

/// The fields of a form that a password manager or autofill service may see, for the ports.
///
/// A port keeps one native text view at a time, standing in for whichever Codename One field is
/// being edited, so a platform that looks for a username beside a password would never find the
/// pair. This lists every field of the form that has a hint, in layout order, so a port can show
/// the platform the whole form -- as a virtual structure on Android, as companion fields on iOS --
/// and fill a value back into the right field.
///
/// Internal to the ports; applications use `TextArea#setAutofillHint(String)` and
/// `com.codename1.ui.Display#commitAutofill()`.
public final class AutofillFields {
    private AutofillFields() {
    }

    /// The visible fields of the form whose hint names something autofill can fill, in layout
    /// order. A field hinted [AutofillHint#OFF] is left out.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form, possibly null
    ///
    /// #### Returns
    ///
    /// the fields, never null
    public static List<TextArea> of(Form form) {
        List<TextArea> out = new ArrayList<TextArea>();
        if (form != null) {
            collect(form.getContentPane(), out);
        }
        return out;
    }

    private static void collect(Container c, List<TextArea> out) {
        int n = c.getComponentCount();
        for (int i = 0; i < n; i++) {
            Component cmp = c.getComponentAt(i);
            if (!cmp.isVisible()) {
                continue;
            }
            if (cmp instanceof TextArea) {
                TextArea ta = (TextArea) cmp;
                if (ta.isEditable() && ta.isEnabled() && isFillable(ta.getAutofillHint())) {
                    out.add(ta);
                }
            } else if (cmp instanceof Container) {
                collect((Container) cmp, out);
            }
        }
    }

    /// True when the hint names something autofill can fill.
    ///
    /// #### Parameters
    ///
    /// - `hint`: a hint, possibly null
    ///
    /// #### Returns
    ///
    /// false for null and for [AutofillHint#OFF]
    public static boolean isFillable(String hint) {
        String p = AutofillHint.purpose(hint);
        return p != null && !AutofillHint.OFF.equals(p) && !"on".equals(p);
    }

    /// The sign-in pair of a form: its account-name field and its password field, either of them
    /// null when there is none. Used for the save signal, which must never hand a password
    /// manager one account's name with another account's password, so a form holding more than
    /// one account's fields answers no pair at all (see `pairOf(List)`).
    ///
    /// #### Parameters
    ///
    /// - `form`: the form, or null
    ///
    /// #### Returns
    ///
    /// a two-element array: the account-name field and the password field
    public static TextArea[] credentials(Form form) {
        return pairOf(of(form));
    }

    /// The sign-in pair `field` belongs to. Walks up from the field's container to the form and
    /// answers the pair of the smallest container whose fields make one unambiguous pair
    /// containing `field`, so on a form with a sign-in and a sign-up group each field pairs with
    /// its own group's partner. Answers two nulls when there is none.
    ///
    /// #### Parameters
    ///
    /// - `field`: the field being edited
    ///
    /// #### Returns
    ///
    /// a two-element array: the account-name field and the password field
    public static TextArea[] credentialsOf(TextArea field) {
        Form form = field == null ? null : field.getComponentForm();
        if (form != null) {
            Container stop = form.getContentPane();
            for (Container c = field.getParent(); c != null; c = c.getParent()) {
                List<TextArea> fields = new ArrayList<TextArea>();
                collect(c, fields);
                TextArea[] pair = pairOf(fields);
                if (pair[0] != null && pair[1] != null && (pair[0] == field || pair[1] == field)) { //NOPMD CompareObjectsWithEquals - identity of the edited field
                    return pair;
                }
                if (c == stop) { //NOPMD CompareObjectsWithEquals - identity: the content pane ends the walk
                    break;
                }
            }
        }
        return new TextArea[]{null, null};
    }

    /// One account's name and password among `fields`, or nulls where that is not unambiguous:
    /// more than one username field, more than one email or phone standing in for it, or more
    /// than one current-password field with no new password. Several new-password fields are one
    /// account's new password and its confirmation, and a new password wins over the current one
    /// on a change-password form.
    private static TextArea[] pairOf(List<TextArea> fields) {
        TextArea user = null;
        TextArea alias = null;
        TextArea current = null;
        TextArea fresh = null;
        int users = 0;
        int aliases = 0;
        int currents = 0;
        for (TextArea ta : fields) {
            String p = AutofillHint.purpose(ta.getAutofillHint());
            if (AutofillHint.USERNAME.equals(p)) {
                users++;
                if (user == null) {
                    user = ta;
                }
            } else if (AutofillHint.EMAIL.equals(p) || AutofillHint.PHONE.equals(p)) {
                aliases++;
                if (alias == null) {
                    alias = ta;
                }
            } else if (AutofillHint.NEW_PASSWORD.equals(p)) {
                if (fresh == null) {
                    fresh = ta;
                }
            } else if (AutofillHint.CURRENT_PASSWORD.equals(p)) {
                currents++;
                if (current == null) {
                    current = ta;
                }
            }
        }
        TextArea name = users > 1 ? null : users == 1 ? user : aliases == 1 ? alias : null;
        TextArea pass = fresh != null ? fresh : currents == 1 ? current : null;
        if (users > 1 || (users == 0 && aliases > 1) || (fresh == null && currents > 1)) {
            return new TextArea[]{null, null};
        }
        return new TextArea[]{name, pass};
    }
}
