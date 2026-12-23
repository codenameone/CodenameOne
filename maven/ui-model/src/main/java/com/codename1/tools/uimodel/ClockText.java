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
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Finds the dates and times in a text that only say when the text was captured.
///
/// A base is captured once and compared for days, so a label with today's date differs from it
/// though nobody changed anything, and two captures of the current side made in the same minute
/// agree on it. What each side shows is held against the moment it was captured instead.
final class ClockText {
    private static final String MONTH = "(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)"
            + "(?:uary|ruary|ch|il|e|y|ust|t|tember|ober|ember)?\\b\\.?";
    private static final String DAY = "(\\d{1,2})(?:st|nd|rd|th)?";
    /// JDK 20 and later put a narrow no-break space before "AM".
    private static final Pattern TIME = Pattern.compile("(?:\\b|(?<=\\dT))(\\d{1,2}):(\\d{2})(?::\\d{2})?"
            + "(?:[ \\u00a0\\u202f]?([ap])\\.?m\\b\\.?)?", Pattern.CASE_INSENSITIVE);
    /// Three numbers, year first or last, or two of them with a dash or a slash, or as in "21.12.".
    private static final Pattern NUMBERS = Pattern.compile(
                "\\b(\\d{1,4})([-/.])(\\d{1,2})\\2(\\d{1,4})(?:\\b|(?=T[\\d{]))"
            + "|\\b(\\d{1,2})[-/](\\d{1,2})\\b|\\b(\\d{1,2})\\.(\\d{1,2})\\.(?!\\d)");
    private static final Pattern NAMED = Pattern.compile("\\b(?:" + DAY + "(?:\\.? | of |[-/]))?" + MONTH
            + "(?:[- /]" + DAY + "\\b(?!:))?(?:(?:,? |[-/])(\\d{4})\\b)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern WEEKDAY = Pattern.compile(
            "\\b(sun|mon|tue|wed|thu|fri|sat)(?:day|sday|nesday|rsday|urday|s|rs)?\\b", Pattern.CASE_INSENSITIVE);
    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov",
            "dec"};
    private static final String[] DAYS = {"sun", "mon", "tue", "wed", "thu", "fri", "sat"};
    private static final Pattern TOKEN = Pattern.compile("\\d+|\\p{L}+");
    /// What `mask` puts for a date or a time, and what it puts there for a number: a letter for what
    /// it is, twice for two digits and after a 0 for "05". They are d(ay), m(onth), y(ear), n for a
    /// number whose place says what it is, x for a day that is the month's number too, as in "12/12",
    /// and z for one that is the year's.
    private static final Pattern MASKED = Pattern.compile("\\{(?:date|time|weekday) [^}]*\\}");
    private static final Pattern NUMBER = Pattern.compile("0?[dmynxz]|dd|mm|yy|nn|xx|zz");
    /// "Mmm" for "Dec", "Mmmm" for "December"; nobody can tell for "May".
    private static final Pattern NAME = Pattern.compile("Mmmm?|May", Pattern.CASE_INSENSITIVE);
    private static final String DATE = "\1";
    private static final Pattern DATED = Pattern.compile(DATE + "([^" + DATE + "]*)" + DATE);
    /// Of each of the three hashes of a text in a print.
    private static final int PRINT = 6;
    /// A screen is drawn a moment before its model is written, and a clock may not tick at once.
    private static final int MINUTES = 3;

    private ClockText() {
    }

    /// `text` with every date and time that is the one of `millis` replaced by a word for it and
    /// by how it is written: "14:05" and "2:05 PM" are the same moment, and not the same design.
    /// Others stay: "10:42" captured at noon is an appointment.
    static String mask(String text, long millis) {
        if (millis <= 0 || text.length() == 0) {
            return text;
        }
        List<Calendar> moments = new ArrayList<Calendar>();
        for (TimeZone zone : new TimeZone[]{TimeZone.getTimeZone("UTC"), TimeZone.getDefault()}) {
            for (int back = 0; back < MINUTES; back++) {
                Calendar c = Calendar.getInstance(zone, Locale.ROOT);
                c.setTimeInMillis(millis - back * 60000L);
                moments.add(c);
            }
        }
        String out = replace(TIME, text, moments, "time");
        out = replace(NUMBERS, out, moments, "date");
        out = replace(NAMED, out, moments, "date");
        return replace(WEEKDAY, out, moments, "weekday");
    }

    /// Whether two masked texts are the same, as far as two days can tell: "12/12" says nothing about
    /// which is the month, "May" is short and long at once, and "21" is no reason to write "05".
    static boolean isSame(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        List<String> of = masks(a);
        List<String> in = masks(b);
        boolean same = of.size() == in.size()
                && MASKED.matcher(a).replaceAll("{}").equals(MASKED.matcher(b).replaceAll("{}"));
        for (int i = 0; same && i < of.size(); i++) {
            String[] t = of.get(i).split("\\b");
            String[] u = in.get(i).split("\\b");
            same = t.length == u.length;
            for (int k = 0; same && k < t.length; k++) {
                same = t[k].equals(u[k]) || isAlike(t[k], u[k]);
            }
        }
        return same;
    }

    private static List<String> masks(String text) {
        List<String> out = new ArrayList<String>();
        Matcher m = MASKED.matcher(text);
        while (m.find()) {
            out.add(m.group());
        }
        return out;
    }

    private static boolean isAlike(String t, String u) {
        if (!plain(t).equals(plain(u))) {
            return false;
        }
        if (!NUMBER.matcher(t).matches()) {
            return "may".equalsIgnoreCase(t) || "may".equalsIgnoreCase(u);
        }
        char a = t.charAt(t.length() - 1);
        char b = u.charAt(u.length() - 1);
        return (a == b || isEither(a, b) || isEither(b, a))
                && !(t.length() == 1 && u.charAt(0) == '0' || u.length() == 1 && t.charAt(0) == '0');
    }

    private static boolean isEither(char a, char b) {
        return a == 'x' && (b == 'd' || b == 'm') || a == 'z' && (b == 'd' || b == 'y');
    }

    /// A masked text without what `isSame` cannot tell on some days.
    static String loose(String masked) {
        return each(masked, true);
    }

    /// A masked text without whether "5" or "05" is written, which half of the days do not say.
    static String even(String masked) {
        return each(masked, false);
    }

    private static String each(String masked, boolean loosely) {
        if (masked.indexOf('{') < 0) {
            return masked;
        }
        Matcher m = MASKED.matcher(masked);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            StringBuilder one = new StringBuilder();
            for (String t : m.group().split("\\b")) {
                one.append(loosely ? plain(t) : NUMBER.matcher(t).matches() ? t.substring(t.length() - 1) : t);
            }
            m.appendReplacement(out, Matcher.quoteReplacement(one.toString()));
        }
        return m.appendTail(out).toString();
    }

    /// Whether there is anything in `text` that is a date or a time on some day.
    static boolean isDateLike(String text) {
        return !maskAll(text).equals(text);
    }

    /// A text for a print, which says of one like a date what `isPrinted` needs.
    ///
    /// @param masked `text` as masked for the moment it was captured
    static String dated(String text, String masked) {
        return isDateLike(text) || !masked.equals(text) ? DATE + Hash.of(text, PRINT) + Hash.of(even(masked), PRINT)
                + Hash.of(loose(masked), PRINT) + (isUnsure(masked) ? "~" : "") + DATE : text;
    }

    /// What `dated` put into a text, one after the other.
    static List<String> dates(String text) {
        List<String> out = new ArrayList<String>();
        Matcher m = DATED.matcher(text);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    static String withoutDates(String text) {
        return DATED.matcher(text).replaceAll("{}");
    }

    /// Whether two of `dates` are the same text, or the day's date or time on either day, written
    /// the same way as far as the two can tell.
    static boolean isPrinted(String a, String b) {
        int two = 2 * PRINT;
        return a.length() >= two + PRINT && b.length() >= two + PRINT
                && (a.substring(0, PRINT).equals(b.substring(0, PRINT))
                || a.substring(PRINT, two).equals(b.substring(PRINT, two))
                || (a.endsWith("~") || b.endsWith("~"))
                && a.substring(two, two + PRINT).equals(b.substring(two, two + PRINT)));
    }

    /// Whether another day could say more about how a date in a masked text is written.
    static boolean isUnsure(String masked) {
        for (String mask : masks(masked)) {
            for (String t : mask.split("\\b")) {
                if ("may".equalsIgnoreCase(t) || NUMBER.matcher(t).matches() && (t.endsWith("x") || t.endsWith("z"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String plain(String t) {
        return NUMBER.matcher(t).matches() ? "n" : !NAME.matcher(t).matches() ? t
                : t.equals(t.toLowerCase(Locale.ROOT)) ? "mmm" : t.equals(t.toUpperCase(Locale.ROOT)) ? "MMM" : "Mmm";
    }

    /// `text` with everything that can be a date or a time replaced, whichever it is. A label is
    /// told apart by this, or one that says "Mon" would be another component every Monday.
    static String maskAll(String text) {
        String out = replace(TIME, text, null, "time");
        out = replace(NUMBERS, out, null, "date");
        out = replace(NAMED, out, null, "date");
        return replace(WEEKDAY, out, null, "weekday");
    }

    /// @param moments what counts as now, or null to replace all there is
    private static String replace(Pattern p, String text, List<Calendar> moments, String word) {
        Matcher m = p.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            Calendar now = null;
            for (int i = 0; now == null && moments != null && i < moments.size(); i++) {
                now = is(p, m, moments.get(i)) ? moments.get(i) : null;
            }
            m.appendReplacement(out, Matcher.quoteReplacement(moments == null ? "{" + word + "}"
                    : now == null ? m.group() : "{" + word + " " + form(p, m, now) + "}"));
        }
        return m.appendTail(out).toString();
    }

    /// How the date or the time found by `found` is written, which is the same on any other day:
    /// "Dec 21st" is "Mmm nn'th".
    private static String form(Pattern p, Matcher found, Calendar now) {
        String text = found.group();
        boolean three = p.equals(NUMBERS) && found.group(1) != null;
        boolean first = three && isYearFirst(found, now);
        boolean last = three && isYearLast(found, now);
        StringBuilder out = new StringBuilder();
        Matcher m = TOKEN.matcher(text);
        int at = 0;
        while (m.find()) {
            String t = m.group();
            // Nobody sees which of its spaces it is.
            out.append(text.substring(at, m.start()).replace('\u202f', ' ').replace('\u00a0', ' '));
            boolean year = first && at == 0 || last && m.end() == text.length();
            at = m.end();
            if (!Character.isDigit(t.charAt(0))) {
                // A word right after a number, "5th" or "10AM", is told from it by a sign between.
                out.append(m.start() > 0 && Character.isDigit(text.charAt(m.start() - 1)) ? "'" : "")
                        .append(name(p, t));
            } else if (t.length() > 2) {
                out.append("yyyy");
            } else if (year) {
                out.append(first && last ? "zz" : "yy");
            } else {
                char c = p.equals(NUMBERS) ? dayOrMonth(number(t), now) : 'n';
                out.append(t.length() == 1 ? "" : t.charAt(0) == '0' ? "0" : String.valueOf(c)).append(c);
            }
        }
        return out.append(text, at, text.length()).toString();
    }

    private static char dayOrMonth(int n, Calendar now) {
        boolean month = n == now.get(Calendar.MONTH) + 1;
        return n != now.get(Calendar.DAY_OF_MONTH) ? 'm' : month ? 'x' : 'd';
    }

    private static String name(Pattern p, String word) {
        String small = word.toLowerCase(Locale.ROOT);
        String as;
        if (p.equals(TIME)) {
            as = small.replace('p', 'a');
        } else if (p.equals(WEEKDAY)) {
            as = small.endsWith("day") ? "Weekday" : "Day";
        } else if (small.length() == 2) {
            as = "of".equals(small) ? small : "th";
        } else {
            as = "may".equals(small) ? "May" : small.length() == 3 || "sept".equals(small) ? "Mmm" : "Mmmm";
        }
        return word.equals(small) ? as.toLowerCase(Locale.ROOT)
                : word.equals(word.toUpperCase(Locale.ROOT)) ? as.toUpperCase(Locale.ROOT) : as;
    }

    private static boolean is(Pattern p, Matcher m, Calendar c) {
        if (p.equals(TIME)) {
            int hour = number(m.group(1));
            int now = c.get(Calendar.HOUR_OF_DAY);
            if (m.group(3) != null && "p".equalsIgnoreCase(m.group(3)) != now >= 12) {
                return false;
            }
            return number(m.group(2)) == c.get(Calendar.MINUTE) && (hour == now || hour % 12 == now % 12 && hour <= 12);
        }
        if (p.equals(WEEKDAY)) {
            return DAYS[c.get(Calendar.DAY_OF_WEEK) - 1].equalsIgnoreCase(m.group(1));
        }
        int day = c.get(Calendar.DAY_OF_MONTH);
        int month = c.get(Calendar.MONTH) + 1;
        if (p.equals(NAMED)) {
            String d = m.group(1) == null ? m.group(3) : m.group(1);
            boolean year = m.group(1) == null || m.group(3) == null || isYear(number(m.group(3)), c);
            return MONTHS[month - 1].equalsIgnoreCase(m.group(2)) && (d != null || m.group(4) != null)
                    && (d == null || number(d) == day) && year
                    && (m.group(4) == null || number(m.group(4)) == c.get(Calendar.YEAR));
        }
        if (m.group(1) == null) {
            int a = m.group(5) == null ? 7 : 5;
            return isDayAndMonth(number(m.group(a)), number(m.group(a + 1)), day, month);
        }
        return isYearFirst(m, c) || isYearLast(m, c);
    }

    private static boolean isYearFirst(Matcher m, Calendar c) {
        return isYear(number(m.group(1)), c) && isDayAndMonth(number(m.group(3)), number(m.group(4)),
                c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1);
    }

    private static boolean isYearLast(Matcher m, Calendar c) {
        return isYear(number(m.group(4)), c) && isDayAndMonth(number(m.group(1)), number(m.group(3)),
                c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1);
    }

    private static boolean isDayAndMonth(int a, int b, int day, int month) {
        return a == day && b == month || a == month && b == day;
    }

    private static boolean isYear(int n, Calendar c) {
        return n == c.get(Calendar.YEAR) || n == c.get(Calendar.YEAR) % 100;
    }

    private static int number(String s) {
        return Integer.parseInt(s);
    }
}
