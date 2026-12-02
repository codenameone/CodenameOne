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
import com.codename1.ui.events.ActionListener;

/// A [SearchablePicker] of countries: each row shows the flag, the English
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
/// flag emoji and read as two letters elsewhere. The UIIDs are those of
/// [SearchablePicker].
public class CountryPicker extends SearchablePicker {
    // code (2 letters), dialing code (digits), English name; separated by ';'
    private static final String DATA =
        "AF93Afghanistan;AL355Albania;DZ213Algeria;AS1684American Samoa;AD376Andorra;"
        + "AO244Angola;AI1264Anguilla;AG1268Antigua and Barbuda;AR54Argentina;AM374Armenia;"
        + "AW297Aruba;AU61Australia;AT43Austria;AZ994Azerbaijan;BS1242Bahamas;BH973Bahrain;"
        + "BD880Bangladesh;BB1246Barbados;BY375Belarus;BE32Belgium;BZ501Belize;BJ229Benin;"
        + "BM1441Bermuda;BT975Bhutan;BO591Bolivia;BA387Bosnia and Herzegovina;BW267Botswana;"
        + "BR55Brazil;VG1284British Virgin Islands;BN673Brunei;BG359Bulgaria;BF226Burkina Faso;"
        + "BI257Burundi;KH855Cambodia;CM237Cameroon;CA1Canada;CV238Cape Verde;KY1345Cayman Islands;"
        + "CF236Central African Republic;TD235Chad;CL56Chile;CN86China;CO57Colombia;KM269Comoros;"
        + "CG242Congo;CD243Congo (DRC);CK682Cook Islands;CR506Costa Rica;CI225Cote d'Ivoire;"
        + "HR385Croatia;CU53Cuba;CW599Curacao;CY357Cyprus;CZ420Czechia;DK45Denmark;DJ253Djibouti;"
        + "DM1767Dominica;DO1809Dominican Republic;EC593Ecuador;EG20Egypt;SV503El Salvador;"
        + "GQ240Equatorial Guinea;ER291Eritrea;EE372Estonia;SZ268Eswatini;ET251Ethiopia;"
        + "FK500Falkland Islands;FO298Faroe Islands;FJ679Fiji;FI358Finland;FR33France;"
        + "GF594French Guiana;PF689French Polynesia;GA241Gabon;GM220Gambia;GE995Georgia;"
        + "DE49Germany;GH233Ghana;GI350Gibraltar;GR30Greece;GL299Greenland;GD1473Grenada;"
        + "GP590Guadeloupe;GU1671Guam;GT502Guatemala;GG44Guernsey;GN224Guinea;GW245Guinea-Bissau;"
        + "GY592Guyana;HT509Haiti;HN504Honduras;HK852Hong Kong;HU36Hungary;IS354Iceland;IN91India;"
        + "ID62Indonesia;IR98Iran;IQ964Iraq;IE353Ireland;IM44Isle of Man;IL972Israel;IT39Italy;"
        + "JM1876Jamaica;JP81Japan;JE44Jersey;JO962Jordan;KZ7Kazakhstan;KE254Kenya;KI686Kiribati;"
        + "XK383Kosovo;KW965Kuwait;KG996Kyrgyzstan;LA856Laos;LV371Latvia;LB961Lebanon;LS266Lesotho;"
        + "LR231Liberia;LY218Libya;LI423Liechtenstein;LT370Lithuania;LU352Luxembourg;MO853Macao;"
        + "MG261Madagascar;MW265Malawi;MY60Malaysia;MV960Maldives;ML223Mali;MT356Malta;"
        + "MH692Marshall Islands;MQ596Martinique;MR222Mauritania;MU230Mauritius;YT262Mayotte;"
        + "MX52Mexico;FM691Micronesia;MD373Moldova;MC377Monaco;MN976Mongolia;ME382Montenegro;"
        + "MS1664Montserrat;MA212Morocco;MZ258Mozambique;MM95Myanmar;NA264Namibia;NR674Nauru;"
        + "NP977Nepal;NL31Netherlands;NC687New Caledonia;NZ64New Zealand;NI505Nicaragua;NE227Niger;"
        + "NG234Nigeria;NU683Niue;KP850North Korea;MK389North Macedonia;MP1670Northern Mariana Islands;"
        + "NO47Norway;OM968Oman;PK92Pakistan;PW680Palau;PS970Palestine;PA507Panama;"
        + "PG675Papua New Guinea;PY595Paraguay;PE51Peru;PH63Philippines;PL48Poland;PT351Portugal;"
        + "PR1787Puerto Rico;QA974Qatar;RE262Reunion;RO40Romania;RU7Russia;RW250Rwanda;"
        + "KN1869Saint Kitts and Nevis;LC1758Saint Lucia;PM508Saint Pierre and Miquelon;"
        + "VC1784Saint Vincent and the Grenadines;WS685Samoa;SM378San Marino;ST239Sao Tome and Principe;"
        + "SA966Saudi Arabia;SN221Senegal;RS381Serbia;SC248Seychelles;SL232Sierra Leone;SG65Singapore;"
        + "SX1721Sint Maarten;SK421Slovakia;SI386Slovenia;SB677Solomon Islands;SO252Somalia;"
        + "ZA27South Africa;KR82South Korea;SS211South Sudan;ES34Spain;LK94Sri Lanka;SD249Sudan;"
        + "SR597Suriname;SE46Sweden;CH41Switzerland;SY963Syria;TW886Taiwan;TJ992Tajikistan;"
        + "TZ255Tanzania;TH66Thailand;TL670Timor-Leste;TG228Togo;TK690Tokelau;TO676Tonga;"
        + "TT1868Trinidad and Tobago;TN216Tunisia;TR90Turkey;TM993Turkmenistan;"
        + "TC1649Turks and Caicos Islands;TV688Tuvalu;UG256Uganda;UA380Ukraine;"
        + "AE971United Arab Emirates;GB44United Kingdom;US1United States;UY598Uruguay;"
        + "VI1340U.S. Virgin Islands;UZ998Uzbekistan;VU678Vanuatu;VA379Vatican City;VE58Venezuela;"
        + "VN84Vietnam;WF681Wallis and Futuna;EH212Western Sahara;YE967Yemen;ZM260Zambia;ZW263Zimbabwe";

    private static final String[][] TABLE = parse();
    private static final String[] CODES = TABLE[0];
    private static final String[] DIALS = TABLE[1];
    private static final String[] NAMES = TABLE[2];
    /// The label of every country, in table order: the selection maps back to a
    /// code through this table, whatever options are shown.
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
        super(hint, LABELS);
    }

    private static String[][] parse() {
        int count = 1;
        for (int i = 0; i < DATA.length(); i++) {
            if (DATA.charAt(i) == ';') {
                count++;
            }
        }
        String[] c = new String[count];
        String[] d = new String[count];
        String[] n = new String[count];
        int start = 0;
        for (int k = 0; k < count; k++) {
            int end = DATA.indexOf(';', start);
            if (end < 0) {
                end = DATA.length();
            }
            int p = start + 2;
            while (DATA.charAt(p) >= '0' && DATA.charAt(p) <= '9') {
                p++;
            }
            c[k] = DATA.substring(start, start + 2);
            d[k] = DATA.substring(start + 2, p);
            n[k] = DATA.substring(p, end);
            start = end + 1;
        }
        return new String[][]{c, d, n};
    }

    private static String[] labels() {
        String[] out = new String[CODES.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = getFlag(CODES[i]) + " " + NAMES[i] + " +" + DIALS[i];
        }
        return out;
    }

    private static int indexOf(String code) {
        if (code == null) {
            return -1;
        }
        for (int i = 0; i < CODES.length; i++) {
            if (CODES[i].equalsIgnoreCase(code)) {
                return i;
            }
        }
        return -1;
    }

    /// Every country code the picker lists, in the order of the English names.
    ///
    /// #### Returns
    ///
    /// a new array of ISO 3166-1 alpha-2 CODES
    public static String[] getCountryCodes() {
        String[] copy = new String[CODES.length];
        System.arraycopy(CODES, 0, copy, 0, CODES.length);
        return copy;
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
        return i < 0 ? null : NAMES[i];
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
        return i < 0 ? null : "+" + DIALS[i];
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

    /// The picked country.
    ///
    /// #### Returns
    ///
    /// its ISO 3166-1 alpha-2 code, or null when nothing is picked
    public String getSelectedCountryCode() {
        String sel = getSelected();
        if (sel == null) {
            return null;
        }
        for (int i = 0; i < LABELS.length; i++) {
            if (LABELS[i].equals(sel)) {
                return CODES[i];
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
            String[] shown = getOptions();
            for (int k = 0; k < shown.length; k++) {
                if (LABELS[i].equals(shown[k])) {
                    label = LABELS[i];
                    break;
                }
            }
        }
        setSelected(label);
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
                    for (int i = 0; i < DIALS.length; i++) {
                        String d = DIALS[i];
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
    @Override
    public void setOptions(String... options) {
        super.setOptions(options);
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
