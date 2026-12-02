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
package com.codename1.components;

import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.events.ActionListener;

/// A searchable `Picker` (`Picker#setSearchable(boolean)`) of countries: each row shows the flag, the English
/// name and the international dialing code, and typing filters on any of them.
///
/// ```java
/// CountryPicker country = new CountryPicker();
/// country.setSelectedCountryCode("FR");
/// country.addActionListener(e -> Log.p(country.getSelectedCountryCode() + " " + country.getDialingCode()));
/// ```
///
/// Countries are identified by their ISO 3166-1 alpha-2 code. Flags are
/// Unicode regional indicator pairs, so they show where the platform font has
/// flag emoji and read as two letters elsewhere. The UIIDs are those of a
/// searchable `Picker`. The table is the one `PhoneNumberField` uses
/// (`PhoneNumberField#getAllCountries()`), and `#getSelectedCountry()` answers
/// its `PhoneNumberField.Country`.
public class CountryPicker extends Picker {
    // The country table is PhoneNumberField's: one list of ISO codes, dialing
    // codes and names for the whole framework, never a second copy here.
    private static final PhoneNumberField.Country[] COUNTRIES = PhoneNumberField.allCountries();
    private static final String[] LABELS = labels();

    /// A country picker with the hint "Country".
    public CountryPicker() {
        this("Country");
    }

    /// A country picker.
    ///
    /// #### Parameters
    ///
    /// - `hint`: the text shown while nothing is picked, and the sheet's title
    public CountryPicker(String hint) {
        String[] labels = new String[LABELS.length];
        System.arraycopy(LABELS, 0, labels, 0, labels.length);
        setStrings(labels);
        setSearchable(true);
        setHint(hint);
    }

    private static String[] labels() {
        String[] out = new String[COUNTRIES.length];
        for (int i = 0; i < out.length; i++) {
            PhoneNumberField.Country c = COUNTRIES[i];
            out[i] = getFlag(c.getIsoCode()) + " " + c.getName() + " +" + c.getDialCode();
        }
        return out;
    }

    private static int indexOf(String code) {
        if (code == null) {
            return -1;
        }
        for (int i = 0; i < COUNTRIES.length; i++) {
            if (COUNTRIES[i].getIsoCode().equalsIgnoreCase(code)) {
                return i;
            }
        }
        return -1;
    }

    /// Every country code the picker lists, in the order of the English names.
    ///
    /// #### Returns
    ///
    /// a new array of ISO 3166-1 alpha-2 codes
    public static String[] getCountryCodes() {
        String[] codes = new String[COUNTRIES.length];
        for (int i = 0; i < codes.length; i++) {
            codes[i] = COUNTRIES[i].getIsoCode();
        }
        return codes;
    }

    /// The English name of a country.
    ///
    /// #### Parameters
    ///
    /// - `code`: an ISO 3166-1 alpha-2 code, in either case
    ///
    /// #### Returns
    ///
    /// the name, or null for a code the picker does not list
    public static String getCountryName(String code) {
        int i = indexOf(code);
        return i < 0 ? null : COUNTRIES[i].getName();
    }

    /// The international dialing code of a country, such as `+44`.
    ///
    /// #### Parameters
    ///
    /// - `code`: an ISO 3166-1 alpha-2 code, in either case
    ///
    /// #### Returns
    ///
    /// the dialing code with its plus sign, or null for an unknown code
    public static String getDialingCode(String code) {
        int i = indexOf(code);
        return i < 0 ? null : "+" + COUNTRIES[i].getDialCode();
    }

    /// The flag emoji of a country: its two regional indicator symbols.
    ///
    /// #### Parameters
    ///
    /// - `code`: a two letter code
    ///
    /// #### Returns
    ///
    /// the flag as a string of two surrogate pairs, or an empty string when
    /// `code` is not two ASCII letters
    public static String getFlag(String code) {
        if (code == null || code.length() != 2) {
            return "";
        }
        StringBuilder sb = new StringBuilder(4);
        for (int i = 0; i < 2; i++) {
            char ch = code.charAt(i);
            if (ch >= 'a' && ch <= 'z') {
                ch = (char) (ch - 'a' + 'A');
            }
            if (ch < 'A' || ch > 'Z') {
                return "";
            }
            // U+1F1E6 REGIONAL INDICATOR SYMBOL LETTER A, as a surrogate pair
            sb.append((char) 0xD83C).append((char) (0xDDE6 + ch - 'A'));
        }
        return sb.toString();
    }

    /// The selected country as an entry of the shared country table.
    ///
    /// #### Returns
    ///
    /// the selected country, or null when none is selected
    public PhoneNumberField.Country getSelectedCountry() {
        return PhoneNumberField.findCountry(getSelectedCountryCode());
    }

    /// The picked country.
    ///
    /// #### Returns
    ///
    /// its ISO 3166-1 alpha-2 code, or null when nothing is picked
    public String getSelectedCountryCode() {
        String sel = getSelectedString();
        if (sel == null) {
            return null;
        }
        for (int i = 0; i < LABELS.length; i++) {
            if (LABELS[i].equals(sel)) {
                return COUNTRIES[i].getIsoCode();
            }
        }
        return null;
    }

    /// Picks a country without notifying listeners.
    ///
    /// #### Parameters
    ///
    /// - `code`: an ISO 3166-1 alpha-2 code, or null to clear
    public void setSelectedCountryCode(String code) {
        int i = indexOf(code);
        String label = null;
        if (i >= 0) {
            String[] shown = getStrings();
            for (int k = 0; k < shown.length; k++) {
                if (LABELS[i].equals(shown[k])) {
                    label = LABELS[i];
                    break;
                }
            }
        }
        setSelectedString(label);
    }

    /// The dialing code of the picked country, such as `+33`.
    ///
    /// #### Returns
    ///
    /// the code with its plus sign, or null when nothing is picked
    public String getDialingCode() {
        return getDialingCode(getSelectedCountryCode());
    }

    /// Fills `phone` with the picked country's dialing code and a space each
    /// time the user picks a country, so the user types only the local part.
    ///
    /// #### Parameters
    ///
    /// - `phone`: the phone number field to keep in step
    public void bindPhoneField(com.codename1.ui.TextField phone) {
        addActionListener(new PhonePrefix(this, phone));
    }

    private static final class PhonePrefix implements ActionListener {
        private final CountryPicker picker;
        private final com.codename1.ui.TextField phone;

        PhonePrefix(CountryPicker picker, com.codename1.ui.TextField phone) {
            this.picker = picker;
            this.phone = phone;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            String dial = picker.getDialingCode();
            if (dial == null) {
                return;
            }
            String text = phone.getText();
            String rest = text == null ? "" : text.trim();
            if (rest.startsWith("+")) {
                int sp = rest.indexOf(' ');
                if (sp >= 0) {
                    rest = rest.substring(sp + 1);
                } else {
                    // no space: strip only the longest known dialing code
                    int best = 0;
                    for (int i = 0; i < COUNTRIES.length; i++) {
                        String d = COUNTRIES[i].getDialCode();
                        if (d.length() > best && rest.startsWith(d, 1)) {
                            best = d.length();
                        }
                    }
                    rest = rest.substring(1 + best);
                }
            }
            phone.setText(dial + " " + rest);
        }
    }

    /// Replaces the shown countries, for instance to offer only the countries
    /// an app ships to. The selection maps back to a code by its label, so pass
    /// labels as `#getCountryLabel(String)` returns them; a label that is not a
    /// country's makes `#getSelectedCountryCode()` answer null when picked.
    ///
    /// #### Parameters
    ///
    /// - `options`: the country labels to show
    public void setOptions(String... options) {
        String[] copy = new String[options == null ? 0 : options.length];
        if (options != null) {
            System.arraycopy(options, 0, copy, 0, copy.length);
        }
        setStrings(copy);
    }

    /// The label the picker shows for a country: its flag, English name and
    /// dialing code.
    ///
    /// #### Parameters
    ///
    /// - `code`: an ISO 3166-1 alpha-2 code, in either case
    ///
    /// #### Returns
    ///
    /// the label, or null for a code the picker does not list
    public static String getCountryLabel(String code) {
        int i = indexOf(code);
        return i < 0 ? null : LABELS[i];
    }
}
