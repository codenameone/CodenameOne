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
package com.codename1.tools.uimodel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// What can be said about words without the font they are drawn in.
final class Wording {
    private static final String NARROW = " iljtfrI.,:;'|!()[]\"-";
    private static final String WIDE = "mwMW@%";
    /// From here on a letter is as wide as it is high.
    private static final int SQUARE = 0x1100;
    private static final Pattern NUMBER = Pattern.compile(
            "(?:(?<![\\p{L}\\d)])[+\\-\\u2212])?\\d+(?:[.,]\\d+)*(?:[kKMB]\\b)?");
    /// "12 345", and its digits apart by one of the narrower spaces.
    private static final Pattern SPACED = Pattern.compile("#(?:[ \\u00a0\\u202f]#)+");
    private static final Pattern PART = Pattern.compile("[\\p{L}\\p{M}]+|[^\\s\\p{L}\\p{M}]");
    /// What a plural adds to a word at most.
    private static final int ENDING = 3;
    /// What it adds in the languages written as English is: "2 carpet" is no form of "1 car".
    private static final Set<String> ENDINGS = new HashSet<String>(Arrays.asList("s", "es", "e", "en", "er", "n", "nen",
            "ne", "se", "i", "a", "x", "r", "ar", "or", "y", "ov", "\u00f3w", "\u016f", "ova", "ri", "uri", "ta", "\u00e4",
            "t\u00e4"));
    /// Units one number can have in place of another as it grows.
    private static final String[] UNITS = {" mm cm m km ", " ft mi ", " B KB kB MB GB TB ", " g kg ",
            " ms s sec m min h hr d w mo y ", " second minute hour day week month year "};

    private Wording() {
    }

    /// About how wide a text is in one line, in parts of its font's size.
    static double wide(String text) {
        double sum = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLowSurrogate(c)) {
                continue;
            }
            sum += c >= SQUARE ? 1 : NARROW.indexOf(c) >= 0 ? 0.3 : WIDE.indexOf(c) >= 0 ? 0.9
                    : Character.isUpperCase(c) ? 0.66 : 0.55;
        }
        return sum;
    }

    /// `text` with every number the same: "-1,234.5" and "12K" are one each.
    static String unnumbered(String text) {
        return SPACED.matcher(NUMBER.matcher(text).replaceAll("#")).replaceAll("#");
    }

    /// Whether two texts are the same but for their numbers and the form of the word after one:
    /// "3 items" and "1 item", "900 m" and "1.2 km", "5 minutes ago" and "1 hour ago".
    static boolean isWorded(String a, String b) {
        List<String> of = parts(a);
        List<String> in = parts(b);
        boolean same = of.size() == in.size();
        for (int i = 0; same && i < of.size(); i++) {
            same = of.get(i).equals(in.get(i)) || i > 0 && "#".equals(of.get(i - 1)) && "#".equals(in.get(i - 1))
                    && (isForm(of.get(i), in.get(i)) || isForm(in.get(i), of.get(i)));
        }
        return same;
    }

    /// The words of a text, and each sign that is not in one.
    private static List<String> parts(String text) {
        List<String> out = new ArrayList<String>();
        Matcher m = PART.matcher(unnumbered(ClockText.loose(text)));
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    /// Whether `a` can stand after one number where `b` stands after another.
    private static boolean isForm(String a, String b) {
        int same = 0;
        while (same < Math.min(a.length(), b.length()) && a.charAt(same) == b.charAt(same)) {
            same++;
        }
        String left = a.substring(same);
        String right = b.substring(same);
        boolean latin = right.length() > 0 && right.charAt(0) < 0x250;
        boolean ended = left.length() == 0 && (!latin || ENDINGS.contains(right));
        if (same > 1 && Character.isLetter(a.charAt(0)) && right.length() <= ENDING
                && (ended || "y".equals(left) && "ies".equals(right)
                || same > 2 && left.length() == 1 && right.length() == 1)) {
            return true;
        }
        for (String units : UNITS) {
            if (units.contains(" " + singular(a) + " ") && units.contains(" " + singular(b) + " ")) {
                return true;
            }
        }
        return false;
    }

    private static String singular(String word) {
        return word.length() > ENDING && word.endsWith("s") ? word.substring(0, word.length() - 1) : word;
    }
}
