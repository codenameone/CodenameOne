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

    /// The credential fields of the form: a username and the password beside it. Either may be
    /// null. On a form with both a current and a new password the new one is returned, since
    /// that is the password to save.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    ///
    /// #### Returns
    ///
    /// a two element array, username first
    public static TextArea[] credentials(Form form) {
        TextArea user = null;
        TextArea pass = null;
        for (TextArea ta : of(form)) {
            String p = AutofillHint.purpose(ta.getAutofillHint());
            if (user == null && AutofillHint.USERNAME.equals(p)) {
                user = ta;
            } else if (AutofillHint.NEW_PASSWORD.equals(p)) {
                // A change-password form has both; the new one is what gets saved, so it wins
                // over a current-password field wherever either appears.
                if (pass == null || !AutofillHint.NEW_PASSWORD.equals(
                        AutofillHint.purpose(pass.getAutofillHint()))) {
                    pass = ta;
                }
            } else if (pass == null && AutofillHint.CURRENT_PASSWORD.equals(p)) {
                pass = ta;
            }
        }
        if (user == null) {
            // An email or phone field is the account name of a form with no username field.
            for (TextArea ta : of(form)) {
                String p = AutofillHint.purpose(ta.getAutofillHint());
                if (AutofillHint.EMAIL.equals(p) || AutofillHint.PHONE.equals(p)) {
                    user = ta;
                    break;
                }
            }
        }
        return new TextArea[]{user, pass};
    }
}
