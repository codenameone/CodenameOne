/*
 * Copyright (c) 2012, Eric Coolman, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.l10n;

import com.codename1.util.DateUtil;

import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import java.util.Vector;

/// A class for parsing and formatting dates with a given pattern, compatible
/// with the Java 6 API, as in the examples here: https://docs.oracle.com/javase/6/docs/api/java/text/SimpleDateFormat.html
///
/// To localize the formatted dates, see the discussion
/// [Format a localized date in Codename One](https://stackoverflow.com/questions/57874534/format-a-localized-date-in-codename-one).
public class SimpleDateFormat extends DateFormat {

    /// Pattern character for ERA (ie. BC, AD).
    private static final char ERA_LETTER = 'G';
    /// Pattern character for year.
    private static final char YEAR_LETTER = 'y';
    /// Pattern character for month.
    private static final char MONTH_LETTER = 'M';
    /// Pattern character for week in year.
    private static final char WEEK_IN_YEAR_LETTER = 'w';
    /// Pattern character for week in month.
    private static final char WEEK_IN_MONTH_LETTER = 'W';
    /// Pattern character for day in year.
    private static final char DAY_IN_YEAR_LETTER = 'D';
    /// Pattern character for day.
    private static final char DAY_LETTER = 'd';
    /// Pattern character for day-of-week in month.
    private static final char DOW_IN_MONTH_LETTER = 'F';
    /// Pattern character for day of week.
    private static final char DAY_OF_WEEK_LETTER = 'E';
    /// Pattern character for am/pm.
    private static final char AMPM_LETTER = 'a';
    /// Pattern character for hour (0-23).
    private static final char HOUR_LETTER = 'H';
    /// Pattern character for 1-based hour (1-24).
    private static final char HOUR_1_LETTER = 'k';
    /// Pattern character for 12-hour (0-11).
    private static final char HOUR12_LETTER = 'K';
    /// Pattern character for 1-based 12-hour (1-12).
    private static final char HOUR12_1_LETTER = 'h';
    /// Pattern character for minute.
    private static final char MINUTE_LETTER = 'm';
    /// Pattern character for second.
    private static final char SECOND_LETTER = 's';
    /// Pattern character for millisecond.
    private static final char MILLISECOND_LETTER = 'S';
    /// Pattern character for general timezone.
    private static final char TIMEZONE_LETTER = 'z';
    /// Pattern character for RFC 822-style timezone.
    private static final char TIMEZONE822_LETTER = 'Z';
    /// Pattern character for ISO 8601 timezone.
    private static final char ISO_TIMEZONE_LETTER = 'X';
    /// Pattern character for week year.
    private static final char WEEK_YEAR_LETTER = 'Y';
    /// Pattern character for day number of week.
    private static final char DAY_NUMBER_OF_WEEK_LETTER = 'u';
    /// Internally used character for literal text.
    private static final char LITERAL_LETTER = '*';
    /// Pattern character for starting/ending literal text explicitly in pattern.
    private static final char EXPLICIT_LITERAL = '\'';
    /// positive sign
    private static final char SIGN_POSITIVE = '+';
    /// negative sign
    private static final char SIGN_NEGATIVE = '-';
    /// The number of milliseconds in a minute.
    private static final int MILLIS_TO_MINUTES = 60000;
    /// Pattern characters recognized by this implementation (same as JDK 1.6).
    private static final String PATTERN_LETTERS = "adDEFGHhKkMmsSwWyzZXYu";
    /// TimeZone ID for Greenwich Mean Time
    private static final String GMT = "GMT";
    /// This is missing from the Codename One Calendar object, but required by
    /// TimeZone.getOffset()
    private static final int ERA = 0;
    /// More missing from the calendar object - being lower field values, it is
    /// likely they do exist on the devices Calendar object, if they don't,
    /// certain lesser-used letters will not work in a pattern.
    private static final int WEEK_OF_MONTH = 4;
    private static final int WEEK_OF_YEAR = 3;
    private static final int DAY_OF_WEEK_IN_MONTH = 8;
    private static final int DAY_OF_YEAR = 6;
    /// When set to `true`, month names provided by the underlying platform
    /// will be truncated to match the number of pattern characters. This guards
    /// against platforms that may return longer month names than expected for
    /// patterns such as `MMM`. The flag is `false` by default for
    /// backwards compatibility.
    private static boolean restrictMonthNameLength;
    /// Localisation sensitive symbols used for handling text components.
    private DateFormatSymbols dateFormatSymbols;
    /// The user-supplied pattern
    private String pattern;
    /// The parsed pattern
    private List<String> patternTokens;
    /// The zone fields are formatted in; null means the device's default zone.
    private TimeZone timeZone;

    /// Construct a SimpleDateFormat with no pattern.
    public SimpleDateFormat() {
        super();
        // Captured now rather than left null: java.text.SimpleDateFormat fixes the
        // default zone at construction too, via the Calendar its own constructor
        // builds. Leaving this null and re-reading TimeZone.getDefault() from
        // getTimeZone() on every call made format/parse/equals/hashCode drift if
        // the device default changed later -- including mid-format, since format()
        // itself calls getTimeZone() once per invocation.
        this.timeZone = TimeZone.getDefault();
    }

    /// Construct a SimpleDateFormat with a given pattern.
    ///
    /// #### Parameters
    ///
    /// - `pattern`
    public SimpleDateFormat(String pattern) {
        super();
        this.pattern = pattern;
        // See the no-arg constructor for why this is captured here instead of
        // left for getTimeZone() to resolve live.
        this.timeZone = TimeZone.getDefault();
    }

    /// #### Returns
    ///
    /// @return `true` if localized month names should be truncated to the
    /// requested pattern length.
    public static boolean isRestrictMonthNameLength() {
        return restrictMonthNameLength;
    }

    /// Enables or disables truncating of localized month names so that they
    /// match the number of pattern characters that triggered their lookup.
    ///
    /// #### Parameters
    ///
    /// - `restrict`: @param restrict `true` to truncate localized month names to the
    /// length requested by the pattern, `false` to keep the platform
    /// provided value as-is (default behaviour).
    public static void setRestrictMonthNameLength(boolean restrict) {
        restrictMonthNameLength = restrict;
    }

    private static String applyMonthLengthRestriction(String value, int len) {
        if (restrictMonthNameLength && value != null && value.length() > len) {
            return value.substring(0, len);
        }
        return value;
    }

    /// #### Returns
    ///
    /// the pattern
    public String toPattern() {
        return pattern;
    }

    /// Get the date format symbols for parsing/formatting textual components of
    /// dates in a localization sensitive way.
    ///
    /// #### Returns
    ///
    /// current symbols.
    public DateFormatSymbols getDateFormatSymbols() {
        if (dateFormatSymbols == null) {
            dateFormatSymbols = new DateFormatSymbols();
        }
        return dateFormatSymbols;
    }

    /// Apply new date format symbols for parsing/formatting textual components
    /// of dates in a localisation sensitive way.
    ///
    /// #### Parameters
    ///
    /// - `newSymbols`: new format symbols.
    public void setDateFormatSymbols(DateFormatSymbols newSymbols) {
        dateFormatSymbols = newSymbols;
    }

    /// Apply a new pattern.
    ///
    /// #### Parameters
    ///
    /// - `pattern`: the pattern to set
    public void applyPattern(String pattern) {
        this.pattern = pattern;
        if (patternTokens != null) {
            patternTokens.clear();
            patternTokens = null;
        }
    }

    /// G
    List<String> getPatternTokens() {
        if (this.patternTokens == null) {
            patternTokens = parseDatePattern(pattern);
        }
        return patternTokens;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SimpleDateFormat)) {
            return false;
        }
        SimpleDateFormat that = (SimpleDateFormat) o;
        return super.equals(o) &&
                (dateFormatSymbols == null ? that.dateFormatSymbols == null : dateFormatSymbols.equals(that.dateFormatSymbols)) &&
                (pattern == null ? that.pattern == null : pattern.equals(that.pattern)) &&
                (patternTokens == null ? that.patternTokens == null : patternTokens.equals(that.patternTokens)) &&
                // The zone decides the fields an instant formats to, so it is part of the value.
                // Compared as the effective zone: no zone means the device's.
                sameZone(getTimeZone(), that.getTimeZone());
    }

    /// Two zones format alike when they share the ID, the raw offset and whether they observe
    /// daylight time. A custom zone can reuse a standard ID with other rules, so the ID alone is
    /// not enough. The transition dates themselves are not compared: neither device runtime
    /// offers `TimeZone.hasSameRules`, and `hashCode` hashes the ID, which equal zones share.
    ///
    /// Nor can an application construct two zones that agree on all three and differ in their
    /// transition dates: Codename One has no public `SimpleTimeZone` (Ports/CLDC11 has none,
    /// and vm/JavaAPI's is package-private), so every zone comes from `TimeZone.getTimeZone(id)`
    /// or `getDefault()`, and one ID resolves to one set of rules.
    private static boolean sameZone(TimeZone a, TimeZone b) {
        return a.getID().equals(b.getID())
                && a.getRawOffset() == b.getRawOffset()
                && a.useDaylightTime() == b.useDaylightTime();
    }

    /// {@inheritDoc}
    @Override
    public int hashCode() {
        int result = super.hashCode();
        result = 31 * result + (pattern != null ? pattern.hashCode() : 0);
        result = 31 * result + getTimeZone().getID().hashCode();
        return result;
    }

    /*
     * (non-Javadoc)
     *
     * @see java.lang.Object#clone()
     */
    @Override
    public Object clone() {
        SimpleDateFormat sdf = new SimpleDateFormat(pattern);
        sdf.setDateFormatSymbols(dateFormatSymbols);
        // Shared, not copied: Codename One's TimeZone (Ports/CLDC11 and vm/JavaAPI) has
        // no instance mutators -- no setRawOffset or setID, only the static
        // setDefault -- so neither formatter can change the zone under the other.
        // (Object.clone() would answer null on ParparVM in any case.)
        sdf.timeZone = timeZone;
        return sdf;
    }

    /// Sets the time zone the date's fields are formatted in, as `java.text.DateFormat`
    /// does. Without one the device's default zone is used.
    ///
    /// A formatter fixed to the device zone cannot print an instant's fields in any other:
    /// a UTC time had to be moved onto a local one first, and inside a daylight-saving gap
    /// that local time does not exist, so its hour came out shifted.
    ///
    /// #### Parameters
    ///
    /// - `zone`: the zone, or null for the device's default
    public void setTimeZone(TimeZone zone) {
        // null still means "the device's default", but that default is captured
        // right now rather than re-read live on every later getTimeZone()/format()/
        // parse() call -- see the constructors for why a live read is unstable.
        this.timeZone = zone != null ? zone : TimeZone.getDefault();
    }

    /// The zone set with `setTimeZone`, or the zone captured at construction when
    /// none was set.
    ///
    /// #### Returns
    ///
    /// the zone fields are formatted in
    public TimeZone getTimeZone() {
        return timeZone;
    }

    /*
     * (non-Javadoc)
     *
     * @see java.text.DateFormat#format(java.util.Date)
     */
    @Override
    public String format(Date source) {
        return format(source, new StringBuilder());
    }

    /*
     * (non-Javadoc)
     *
     * @see java.text.DateFormat#format(java.util.Date, java.lang.StringBuffer)
     */
    @Override
    String format(Date source, StringBuffer toAppendTo) {
        StringBuilder sb = new StringBuilder();
        format(source, sb);
        toAppendTo.append(sb);
        return toAppendTo.toString();

    }

    @Override
    String format(Date source, StringBuilder toAppendTo) {
        if (pattern == null) {
            return super.format(source, toAppendTo);
        }
        // format in the configured zone, the device's by default
        Calendar calendar = Calendar.getInstance(getTimeZone());
        calendar.setTime(source);
        List<String> pattern = getPatternTokens();
        for (String token : pattern) {
            char patternChar = token.charAt(0);
            token = token.substring(1);
            int len = token.length();
            int v = -1;
            switch (patternChar) {
                case LITERAL_LETTER:
                    toAppendTo.append(token);
                    break;
                case AMPM_LETTER:
                    boolean am = calendar.get(Calendar.AM_PM) == Calendar.AM;
                    String[] ampm = getDateFormatSymbols().getAmPmStrings();
                    toAppendTo.append(am ? ampm[0] : ampm[1]);
                    break;
                case ERA_LETTER:
                    toAppendTo.append(getDateFormatSymbols().getEras()[calendar.get(ERA)]);
                    break;
                case DAY_OF_WEEK_LETTER:
                    v = calendar.get(Calendar.DAY_OF_WEEK) - 1;
                    if (len > 3) {
                        toAppendTo.append(getDateFormatSymbols().getWeekdays()[v]);
                    } else {
                        toAppendTo.append(getDateFormatSymbols().getShortWeekdays()[v]);
                    }
                    break;
                case TIMEZONE_LETTER:
                    String[] names = getTimeZoneDisplayNames(calendar.getTimeZone().getID());
                    if (names == null) {
                        toAppendTo.append(calendar.getTimeZone().getID());
                    } else {
                        DateUtil du = new DateUtil(TimeZone.getTimeZone(names[DateFormatSymbols.ZONE_ID]));
                        toAppendTo.append(names[du.inDaylightTime(source) ? DateFormatSymbols.ZONE_SHORTNAME_DST : DateFormatSymbols.ZONE_SHORTNAME]);
                    }
                    break;
                case TIMEZONE822_LETTER:
                    v = getOffsetInMinutes(calendar, calendar.getTimeZone());
                    if (v < 0) {
                        toAppendTo.append(SIGN_NEGATIVE);
                        v = -v;
                    } else {
                        toAppendTo.append(SIGN_POSITIVE);
                    }
                    toAppendTo.append(leftPad(v / 60, 2));
                    toAppendTo.append(leftPad(v % 60, 2));
                    break;
                case ISO_TIMEZONE_LETTER:
                    v = getOffsetInMinutes(calendar, calendar.getTimeZone());
                    if (v < 0) {
                        toAppendTo.append(SIGN_NEGATIVE);
                        v = -v;
                    } else {
                        toAppendTo.append(SIGN_POSITIVE);
                    }
                    toAppendTo.append(leftPad(v / 60, 2));
                    if (len >= 2) {
                        if (len == 3) {
                            toAppendTo.append(':');
                        }
                        toAppendTo.append(leftPad(v % 60, 2));
                    }
                    break;
                case YEAR_LETTER:
                case WEEK_YEAR_LETTER:
                    v = calendar.get(Calendar.YEAR);
                    if (len == 2) {
                        v %= 100;
                    }
                    toAppendTo.append(leftPad(v, len));
                    break;
                case MONTH_LETTER:
                    v = calendar.get(Calendar.MONTH) - Calendar.JANUARY;
                    if (len >= 3) {
                        // Without symbols nobody has set a bundle on them.
                        String name = dateFormatSymbols == null ? null
                                : dateFormatSymbols.getBundleMonth(v, len > 3);
                        if (name == null) {
                            L10NManager l10n = L10NManager.getInstance();
                            name = len > 3 ? l10n.getLongMonthName(source) : l10n.getShortMonthName(source);
                        }
                        toAppendTo.append(applyMonthLengthRestriction(name, len));
                    } else {
                        toAppendTo.append(leftPad(v + 1, len));
                    }
                    break;
                case DAY_LETTER:
                    v = calendar.get(Calendar.DAY_OF_MONTH);
                    toAppendTo.append(leftPad(v, len));
                    break;
                case HOUR_LETTER:
                case HOUR_1_LETTER:
                case HOUR12_LETTER:
                case HOUR12_1_LETTER:
                    v = calendar.get(Calendar.HOUR_OF_DAY);

                    if (patternChar == HOUR_1_LETTER && v == 0) {
                        v = 24;
                    }
                    if (patternChar == HOUR12_1_LETTER) {
                        v %= 12;
                        if (v == 0) {
                            v = 12;
                        }
                    } else {
                        if (patternChar == HOUR12_LETTER) {
                            v %= 12;
                        }
                    }
                    toAppendTo.append(leftPad(v, len));
                    break;
                case MINUTE_LETTER:
                    v = calendar.get(Calendar.MINUTE);
                    toAppendTo.append(leftPad(v, len));
                    break;
                case SECOND_LETTER:
                    v = calendar.get(Calendar.SECOND);
                    toAppendTo.append(leftPad(v, len));
                    break;
                case MILLISECOND_LETTER:
                    v = calendar.get(Calendar.MILLISECOND);
                    toAppendTo.append(leftPad(v, len));
                    break;
                case WEEK_IN_YEAR_LETTER:
                    v = calendar.get(WEEK_OF_YEAR);
                    toAppendTo.append(leftPad(v, len));
                    break;
                case WEEK_IN_MONTH_LETTER:
                    v = calendar.get(WEEK_OF_MONTH);
                    toAppendTo.append(leftPad(v, len));
                    break;
                case DAY_IN_YEAR_LETTER:
                    v = calendar.get(DAY_OF_YEAR);
                    toAppendTo.append(leftPad(v, len));
                    break;
                case DOW_IN_MONTH_LETTER:
                    v = calendar.get(DAY_OF_WEEK_IN_MONTH);
                    toAppendTo.append(leftPad(v, len));
                    break;
                case DAY_NUMBER_OF_WEEK_LETTER:
                    v = ((calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1;
                    toAppendTo.append(leftPad(v, len));
                    break;
                default:
                    break;
            }
        }
        return toAppendTo.toString();
    }

    private String[] getTimeZoneDisplayNames(String id) {
        for (String[] zoneStrings : getDateFormatSymbols().getZoneStrings()) {
            if (zoneStrings[DateFormatSymbols.ZONE_ID].equalsIgnoreCase(id)) {
                return zoneStrings;
            }
        }
        return null;
    }

    String leftPad(int v, int size) {
        String s = String.valueOf(v);
        for (int i = s.length(); i < size; i++) {
            s = '0' + s;
        }
        return s;
    }

    /// Parses text from a string to produce a Date.
    @Override
    public Date parse(String source) throws ParseException {
        if (pattern == null) {
            throw new ParseException("You must provide a template before calling the SimpleDateFormat.parse(...) method", 0);
        }
        int startIndex = 0;
        // parse based on GMT timezone for handling offsets
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone(GMT));
        TimeZone parsedTimeZone = null;
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        int tzMinutes = -1;
        int pmMinutes = 0;
        List<String> pattern = getPatternTokens();
        for (int i = 0; i < pattern.size(); i++) {
            String token = pattern.get(i);
            boolean adjacent = false;
            if (i < (pattern.size() - 1)) {
                adjacent = pattern.get(i + 1).charAt(0) != LITERAL_LETTER;
            }
            String s = null;
            int v = -1;
            char patternChar = token.charAt(0);
            token = token.substring(1);
            switch (patternChar) {
                case LITERAL_LETTER:
                    s = readLiteral(source, startIndex, token);
                    if (s == null || !s.equalsIgnoreCase(token)) {
                        throw new ParseException("Unparseable string " + source, startIndex);
                    }
                    break;
                case AMPM_LETTER:
                    s = readAmPmMarker(source, startIndex);
                    if (s == null || ((v = parseAmPmMarker(source, startIndex)) == -1)) { //NOPMD AssignmentInOperand
                        throwInvalid("am/pm marker", startIndex);
                    }
                    if (v == Calendar.PM) {
                        pmMinutes = 12 * 60;
                    }
                    break;
                case DAY_OF_WEEK_LETTER:
                    s = readDayOfWeek(source, startIndex);
                    if (s == null) {
                        throwInvalid("weekday", startIndex);
                    }
                    break;
                case TIMEZONE_LETTER:
                case TIMEZONE822_LETTER:
                case ISO_TIMEZONE_LETTER:
                    s = readTimeZone(source, startIndex);
                    TimeZoneResult res = new TimeZoneResult();
                    if (s == null || (v = parseTimeZone(s, startIndex, res)) == -1) { //NOPMD AssignmentInOperand

                        throwInvalid("timezone", startIndex);
                    }
                    parsedTimeZone = res.timeZone;
                    tzMinutes = ((tzMinutes == -1) ? 0 : tzMinutes) + v;
                    break;
                case YEAR_LETTER:
                case WEEK_YEAR_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(Calendar.YEAR, parseYear(s, token, startIndex));
                    break;
                case MONTH_LETTER:
                    s = readMonth(source, startIndex, token, adjacent);
                    calendar.set(Calendar.MONTH, parseMonth(s, startIndex));
                    break;
                case DAY_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(Calendar.DAY_OF_MONTH, parseNumber(s, startIndex, "day of month", 1, 31));
                    break;
                case HOUR_LETTER:
                case HOUR_1_LETTER:
                case HOUR12_LETTER:
                case HOUR12_1_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(Calendar.HOUR_OF_DAY, parseHour(s, patternChar, startIndex));
                    break;
                case MINUTE_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(Calendar.MINUTE, parseNumber(s, startIndex, "minute", 0, 59));
                    break;
                case SECOND_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(Calendar.SECOND, parseNumber(s, startIndex, "second", 0, 59));
                    break;
                case MILLISECOND_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(Calendar.MILLISECOND, parseNumber(s, startIndex, "millisecond", 0, 999));
                    break;
                case WEEK_IN_YEAR_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(WEEK_OF_YEAR, parseNumber(s, startIndex, "week of year", 1, 52));
                    break;
                case WEEK_IN_MONTH_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(WEEK_OF_MONTH, parseNumber(s, startIndex, "week of month", 0, 5));
                    break;
                case DAY_IN_YEAR_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(DAY_OF_YEAR, parseNumber(s, startIndex, "day of year", 1, 365));
                    break;
                case DOW_IN_MONTH_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    calendar.set(DAY_OF_WEEK_IN_MONTH,
                            parseNumber(s, startIndex, "day of week in month", -5, 5));
                    break;
                case DAY_NUMBER_OF_WEEK_LETTER:
                    s = readNumber(source, startIndex, token, adjacent);
                    v = parseNumber(s, startIndex, "day number of week", 1, 7);
                    // Map 1(Mon)-7(Sun) to Calendar 2(Mon)..1(Sun)
                    // Mon=1 -> 2. Tue=2 -> 3. ... Sat=6 -> 7. Sun=7 -> 1.
                    // v % 7 + 1
                    calendar.set(Calendar.DAY_OF_WEEK, (v % 7) + 1);
                    break;
                default:
                    break;
            }
            if (s != null) {
                startIndex += s.length();
            }
        }

        // Text without a zone of its own is read in the formatter's zone, the one
        // setTimeZone configured, so parse round-trips what format wrote.
        TimeZone localTimezone = getTimeZone();
        calendar.getTime(); // this seems to be necessary to calculate the time before changing the timzezone
        calendar.setTimeZone(localTimezone);
        if (pmMinutes != 0) {
            calendar.set(Calendar.MINUTE, calendar.get(Calendar.MINUTE) + pmMinutes);
        }
        long rawOffset = localTimezone.getRawOffset();
        int rawOffsetMinutes = (int) (rawOffset / MILLIS_TO_MINUTES);
        int localDSTOffset = getLocalDSTOffset(calendar);
        if (tzMinutes != -1) {
            tzMinutes = -rawOffsetMinutes - tzMinutes;
            int tzDstOffset = 0;
            if (parsedTimeZone != null) {
                Calendar tzCalendar = Calendar.getInstance(parsedTimeZone);
                tzCalendar.setTime(calendar.getTime());
                tzDstOffset = getDSTOffset(tzCalendar);
            }
            tzMinutes = tzMinutes - (localDSTOffset - tzDstOffset);
            calendar.set(Calendar.MINUTE, calendar.get(Calendar.MINUTE) - tzMinutes);
        }
        calendar.set(Calendar.MINUTE, calendar.get(Calendar.MINUTE) - rawOffsetMinutes - localDSTOffset);
        return calendar.getTime();
    }

    /// Parse a hour value. Depending on patternChar parameter, the hour can be
    /// 0-23, 1-24, 0-11, or 1-12. The returned value will always be 0 based.
    ///
    /// #### Parameters
    ///
    /// - `source`: as a string.
    ///
    /// - `offset`: @param offset the offset of original timestamp where marker started, for
    /// error reporting.
    ///
    /// #### Returns
    ///
    /// hour.
    ///
    /// #### Throws
    ///
    /// - `ParseException`: @throws ParseException if the source could not be parsed. See http
    /// ://docs.oracle.com/javase/6/docs/api/java/text/SimpleDateFormat.html
    int parseHour(String source, char patternChar, int offset) throws ParseException {
        int min = 0;
        boolean oneBased = (patternChar == HOUR_1_LETTER || patternChar == HOUR12_1_LETTER);
        int max = ((patternChar == HOUR_LETTER || patternChar == HOUR_1_LETTER) ? 23 : 11) + (oneBased ? 1 : 0);
        return parseNumber(source, offset, "hour", min, max);
    }

    /// Utility method to validate a number is within given range.
    void validateNumber(int i, int ofs, String name, int min, int max) throws ParseException {
        if (i < min || i > max) {
            throwInvalid(name, ofs);
        }
    }

    /// Utility method to keep parsing errors consistent.
    ///
    /// #### Parameters
    ///
    /// - `name`: name of the element being parsed when error occurred.
    ///
    /// - `offset`: @param offset offset within the original timestamp where named element
    /// beings.
    int throwInvalid(String name, int offset) throws ParseException {
        throw new ParseException("Invalid " + name + " value", offset);
    }

    /// Parse a numeric value, validating against given min/max constraints.
    ///
    /// #### Parameters
    ///
    /// - `source`: as a string.
    ///
    /// - `ofs`: @param ofs    the offset of original timestamp where number starts, for
    /// error reporting.
    ///
    /// #### Returns
    ///
    /// numeric value as an int
    ///
    /// #### Throws
    ///
    /// - `ParseException`: if the source could not be parsed.
    int parseNumber(String source, int ofs, String name, int min, int max) throws ParseException {
        if (source == null) {
            throwInvalid(name, ofs);
        }
        int v = -1;
        try {
            v = Integer.parseInt(source);
        } catch (NumberFormatException nfe) {
            throwInvalid(name, ofs);
        }
        if (min != max) {
            validateNumber(v, ofs, name, min, max);
        }
        return v;
    }

    /// Determine the number of minutes to adjust the date for local DST. This
    /// should provide a historically correct value, also accounting for changes
    /// in GMT offset. See TimeZone javadoc for more details.
    ///
    /// #### Parameters
    ///
    /// - `source`
    int getLocalDSTOffset(Calendar source) {
        TimeZone localTimezone = getTimeZone();
        int rawOffset = localTimezone.getRawOffset() / MILLIS_TO_MINUTES;
        return getOffsetInMinutes(source, localTimezone) - rawOffset;
    }

    int getDSTOffset(Calendar source) {
        TimeZone timeZone = source.getTimeZone();
        int rawOffset = timeZone.getRawOffset() / MILLIS_TO_MINUTES;
        return getOffsetInMinutes(source, timeZone) - rawOffset;
    }

    /// Get the offset from GMT for a given timezone.
    ///
    /// #### Parameters
    ///
    /// - `source`
    ///
    /// - `timezone`
    int getOffsetInMinutes(Calendar source, TimeZone timezone) {
        return timezone.getOffset(source.get(ERA), source.get(Calendar.YEAR), source.get(Calendar.MONTH),
                source.get(Calendar.DAY_OF_MONTH), source.get(Calendar.DAY_OF_WEEK), source.get(Calendar.MILLISECOND))
                / MILLIS_TO_MINUTES;
    }

    /// Read a substring from source.
    ///
    /// #### Parameters
    ///
    /// - `ofs`: start index of substring
    ///
    /// - `end`: end index of substring
    ///
    /// #### Throws
    ///
    /// - `ParseException`: if substring is out of bounds.
    String readSubstring(String source, int ofs, int end) {
        if (source == null || ofs > source.length() || end > source.length()) {
            return null;
        }
        return source.substring(ofs, end);
    }

    /// Read a substring from source.
    ///
    /// #### Parameters
    ///
    /// - `ofs`: start index of substring
    ///
    /// #### Throws
    ///
    /// - `ParseException`: if substring is out of bounds.
    String readSubstring(String source, int ofs) {
        return readSubstring(source, ofs, source.length());
    }

    /// Read an unparsable text string.
    ///
    /// #### Parameters
    ///
    /// - `source`: full timestamp
    ///
    /// - `ofs`: offset within timestamp where text starts
    ///
    /// #### Returns
    ///
    /// the text
    String readLiteral(String source, int ofs, String token) {
        return readSubstring(source, ofs, ofs + token.length());
    }

    /// Read the number. Does not attempt to parse.
    ///
    /// #### Parameters
    ///
    /// - `source`: full timestamp
    ///
    /// - `ofs`: offset within timestamp where number starts
    ///
    /// - `token`: the token currently being parsed
    ///
    /// - `adjacent`: @param adjacent true if the number is adjacent to next field with no
    /// literal separator.
    ///
    /// #### Returns
    ///
    /// the number as a string, or null if could not read.
    ///
    /// #### See also
    ///
    /// - #parseNumber(String, int, String, int, int)
    String readNumber(String source, int ofs, String token, boolean adjacent) {
        if (adjacent) {
            return readSubstring(source, ofs, ofs + token.length());
        }
        int len = source.length();
        for (int i = ofs; i < len; i++) {
            char ch = source.charAt(i);
            if (!isNumeric(ch)) {
                // empty string would be invalid number
                if (i == 0) {
                    return null;
                }
                return readSubstring(source, ofs, i);
            }
        }
        return readSubstring(source, ofs);
    }

    /// Parse a year value. If the year is a two digit value, if the value is
    /// within 20 years ahead of the current year, current century will be used
    /// (ie. if current year is 2013, a value of "33" will return 2033),
    /// otherwise previous century is used (ie. with current year of 2012, a
    /// value of 97 will return "1997"). See Java 6 documentation for more
    /// details of this algorithm.
    ///
    /// #### Parameters
    ///
    /// - `source`: year as a string.
    ///
    /// - `ofs`: @param ofs    the offset of original timestamp where marker started, for
    /// error reporting.
    ///
    /// #### Returns
    ///
    /// full year.
    ///
    /// #### Throws
    ///
    /// - `ParseException`: @throws ParseException if the source could not be parsed. See http
    /// ://docs.oracle.com/javase/6/docs/api/java/text/SimpleDateFormat.html
    int parseYear(String source, String token, int ofs) throws ParseException {
        int year = parseNumber(source, ofs, "year", -1, -1);
        int len = source.length();
        int tokenLen = token.length();
        int thisYear = Calendar.getInstance().get(Calendar.YEAR);
        if ((len == 2) && (tokenLen < 3)) {
            int c = (thisYear / 100) * 100;
            year += c;
            if (year > (thisYear + 20)) {
                year -= 100;
            }
            validateNumber(year, ofs, "year", 1000, thisYear + 1000);
        }
        return year;
    }

    /// Read the day of week string. Does not attempt to parse.
    ///
    /// #### Parameters
    ///
    /// - `source`: full timestamp
    ///
    /// - `ofs`: offset within timestamp where day of week starts
    ///
    /// #### Returns
    ///
    /// the day of week as a string, or null if could not read.
    String readDayOfWeek(String source, int ofs) {
        int i = findEndText(source, ofs);
        if (i == -1) {
            i = source.length();
        }
        String fragment = readSubstring(source, ofs, i);
        if (fragment == null) {
            return null;
        }
        DateFormatSymbols ds = getDateFormatSymbols();
        for (String weekday : ds.getWeekdays()) {
            if (fragment.equalsIgnoreCase(weekday)) {
                return readSubstring(source, ofs, ofs + weekday.length());
            }
        }
        for (String weekday : ds.getShortWeekdays()) {
            if (fragment.equalsIgnoreCase(weekday)) {
                return readSubstring(source, ofs, ofs + weekday.length());
            }
        }
        if (ds.isLocalized()) {
            ds.setLocalized(false);
            String s = readDayOfWeek(source, ofs);
            ds.setLocalized(true);
            return s;
        }
        return null;
    }

    /// Read the am/pm marker string. Does not attempt to parse.
    ///
    /// #### Parameters
    ///
    /// - `source`: full timestamp
    ///
    /// - `ofs`: offset within timestamp where marker starts
    ///
    /// #### Returns
    ///
    /// the marker as a string, or null if could not read.
    ///
    /// #### See also
    ///
    /// - #parseAmPmMarker(String, int)
    String readAmPmMarker(String source, int ofs) {
        int i = findEndText(source, ofs);
        if (i == -1) {
            i = source.length();
        }
        String fragment = readSubstring(source, ofs, i);
        if (fragment == null) {
            return null;
        }
        fragment = fragment.toLowerCase();
        DateFormatSymbols ds = getDateFormatSymbols();
        String[] markers = ds.getAmPmStrings();
        for (String marker : markers) {
            if (fragment.toLowerCase().startsWith(marker.toLowerCase())) {
                return readSubstring(source, ofs, ofs + marker.length());
            }
        }
        for (String marker : markers) {
            if (fragment.toLowerCase().charAt(0) == marker.toLowerCase().charAt(0)) {
                return readSubstring(source, ofs, ofs + 1);
            }
        }
        if (ds.isLocalized()) {
            ds.setLocalized(false);
            String s = readAmPmMarker(source, ofs);
            ds.setLocalized(true);
            return s;
        }
        return null;
    }

    /// Parse an AM/PM marker. The source marker can be the marker name as
    /// defined in DateFormatSymbols, or the first character of the marker name.
    ///
    /// #### Parameters
    ///
    /// - `source`: month as a string.
    ///
    /// - `ofs`: @param ofs    the offset of original timestamp where marker started, for
    /// error reporting.
    ///
    /// #### Returns
    ///
    /// Calendar.AM or Calendar.PM
    ///
    /// #### Throws
    ///
    /// - `ParseException`: if the source could not be parsed.
    ///
    /// #### See also
    ///
    /// - DateFormatSymbols
    int parseAmPmMarker(String source, int ofs) throws ParseException {
        DateFormatSymbols ds = getDateFormatSymbols();
        String[] markers = getDateFormatSymbols().getAmPmStrings();
        int mlen = markers.length;
        for (int i = 0; i < mlen; i++) {
            if (markers[i].equalsIgnoreCase(source)) {
                return i;
            }
        }
        char ch = source.charAt(ofs);
        if (ch == markers[0].charAt(0)) {
            return Calendar.AM;
        }
        if (ch == markers[1].charAt(0)) {
            return Calendar.PM;
        }
        if (ds.isLocalized()) {
            ds.setLocalized(false);
            int i = parseAmPmMarker(source, ofs);
            ds.setLocalized(true);
            return i;
        }
        return throwInvalid("am/pm marker", ofs);
    }

    /// Read the month string. Does not attempt to parse.
    ///
    /// #### Parameters
    ///
    /// - `source`: full timestamp
    ///
    /// - `ofs`: offset within timestamp where month starts
    ///
    /// #### Returns
    ///
    /// the month as a string, or null if could not read.
    ///
    /// #### See also
    ///
    /// - #parseMonth(String, int)
    String readMonth(String source, int ofs, String token, boolean adjacent) {
        if (token.length() < 3) {
            if (adjacent) {
                return readSubstring(source, ofs, ofs + token.length());
            }
            if (isNumeric(source.charAt(0))) {
                return readNumber(source, ofs, token, adjacent);
            }
        }
        // Match the symbols themselves: localized names can contain accents,
        // punctuation, spaces, or non-Latin characters. Prefer the longest
        // match when an abbreviation is a prefix of the full month name.
        DateFormatSymbols ds = getDateFormatSymbols();
        String best = null;
        String[][] names = {ds.getMonths(), ds.getShortMonths(), DateFormatSymbols.MONTHS};
        for (String[] group : names) {
            for (String month : group) {
                if (month != null && month.length() > 0
                        && (best == null || month.length() > best.length())
                        && source.regionMatches(true, ofs, month, 0, month.length())) {
                    best = month;
                }
            }
        }
        for (String month : DateFormatSymbols.MONTHS) {
            if ((best == null || best.length() < 3)
                    && source.regionMatches(true, ofs, month, 0, 3)) {
                best = month.substring(0, 3);
            }
        }
        return best == null ? null : readSubstring(source, ofs, ofs + best.length());
    }

    /// Parse a month value to an offset from Calendar.JANUARY. The source month
    /// value can be numeric (1-12), a shortform or longform month name as
    /// defined in DateFormatSymbols.
    ///
    /// #### Parameters
    ///
    /// - `month`: as a string.
    ///
    /// - `offset`: @param offset the offset of original timestamp where month started, for
    /// error reporting.
    ///
    /// #### Returns
    ///
    /// month as an offset from Calendar.JANUARY.
    ///
    /// #### Throws
    ///
    /// - `ParseException`: if the source could not be parsed.
    ///
    /// #### See also
    ///
    /// - DateFormatSymbols
    int parseMonth(String month, int offset) throws ParseException {
        if (month == null) {
            return throwInvalid("month", offset);
        }
        if (month.length() < 3 && month.length() > 0 && isNumeric(month.charAt(0))) {
            return (parseNumber(month, offset, "month", 1, 12) - 1) + Calendar.JANUARY;
        }
        DateFormatSymbols ds = getDateFormatSymbols();
        String[] months = ds.getMonths();
        int mlen = months.length;
        for (int i = 0; i < mlen; i++) {
            if (month.equalsIgnoreCase(months[i])) {
                return i + Calendar.JANUARY;
            }
        }
        months = ds.getShortMonths();
        mlen = months.length;
        for (int i = 0; i < mlen; i++) {
            if (month.equalsIgnoreCase(months[i])) {
                return i + Calendar.JANUARY;
            }
        }
        // The English names are always accepted, long or abbreviated, whatever
        // the platform's language. This used to switch the shared symbols to
        // unlocalized and retry, which the symbols' cached short names ignored.
        String[] english = DateFormatSymbols.MONTHS;
        for (int i = 0; i < english.length; i++) {
            if (month.equalsIgnoreCase(english[i]) || month.equalsIgnoreCase(english[i].substring(0, 3))) {
                return i + Calendar.JANUARY;
            }
        }
        return throwInvalid("month", offset);
    }

    /// Read the timezone string. Does not attempt to parse.
    ///
    /// #### Parameters
    ///
    /// - `source`: full timestamp
    ///
    /// - `ofs`: offset within timestamp where timezone starts
    ///
    /// #### Returns
    ///
    /// the timezone as a string or null if error reading.
    ///
    /// #### See also
    ///
    /// - #parseTimeZone(String, int)
    String readTimeZone(String source, int ofs) {
        int sp = source.indexOf(' ', ofs);
        String fragment;
        if (sp != -1) {
            fragment = readSubstring(source, ofs, sp);
        } else {
            fragment = readSubstring(source, ofs);
        }
        if (fragment == null) {
            return null;
        }
        int len = fragment.length();
        if (len == 0) {
            return null;
        }
        // handle zulu
        if (len == 1) {
            if ("z".equalsIgnoreCase(fragment)) {
                return readSubstring(source, ofs, ofs + 1);
            }
            return null;
        }
        // 8 is length of "GMT-H:MM"
        if (len >= 8 && fragment.toUpperCase().startsWith(GMT)) {
            return readSubstring(source, ofs);
        }
        int ch = fragment.charAt(0);
        if (len >= 5 && (ch == SIGN_NEGATIVE || ch == SIGN_POSITIVE)) {
            return readSubstring(source, ofs, ofs + 5);
        }
        DateFormatSymbols ds = getDateFormatSymbols();
        for (String[] timezone : ds.getZoneStrings()) {
            for (String z : timezone) {
                if (z.equalsIgnoreCase(fragment)) {
                    return readSubstring(source, ofs, ofs + z.length());
                }
            }
        }
        if (ds.isLocalized()) {
            ds.setLocalized(false);
            String s = readTimeZone(source, ofs);
            ds.setLocalized(true);
            return s;
        }
        return null;
    }

    /// Parse the timezone to an offset from GMT in minutes. The source can be
    /// RFC-822 (ie. -0400), ISO8601 (ie. GMT+08:50), or TimeZone ID (ie. PDT,
    /// America/New_York, etc). This method does not adjust for DST.
    ///
    /// #### Parameters
    ///
    /// - `source`: source timezone.
    ///
    /// - `ofs`: @param ofs    the offset of original timestamp where month started, for
    /// error reporting.
    ///
    /// #### Returns
    ///
    /// offset from GMT in minutes.
    ///
    /// #### Throws
    ///
    /// - `ParseException`: if the source could not be parsed.
    int parseTimeZone(String source, int ofs, TimeZoneResult res) throws ParseException {
        if (source == null) {
            return throwInvalid("timezone", ofs);
        }
        char tzSign = source.charAt(0);
        if (tzSign == 'z' || tzSign == 'Z') {
            return 0;
        }
        // handle RFC822 style GMT offset (-0500)
        if (tzSign == SIGN_NEGATIVE || tzSign == SIGN_POSITIVE) {
            source = readSubstring(source, 1);
            if (source == null) {
                return throwInvalid("timezone", ofs);
            }
            // set the index to point to divider between hours
            // and minutes. Hour can be one or two digits, minutes
            // is always 2 digits.
            int index = 2;
            if (source.length() == 3) {
                index--;
            }
            int tzHours = parseNumber(readSubstring(source, 0, index), ofs, "timezone", 0, 23);
            int tzMinutes = parseNumber(readSubstring(source, index), ofs, "timezone", 0, 59);
            tzMinutes += tzHours * 60;
            if (tzSign != SIGN_NEGATIVE) {
                tzMinutes = -tzMinutes;
            }
            return tzMinutes;
        }
        // handle explicit GMT offset (GMT+H:MM)
        if (source.toUpperCase().startsWith(GMT)) {
            int index = source.indexOf(':');
            if (index != -1) {
                String part1 = readSubstring(source, 3, index);
                String part2 = readSubstring(source, index + 1);
                if (part1 == null || part2 == null) {
                    throwInvalid("timezone", ofs);
                }
                source = part1 + part2;
            } else {
                source = readSubstring(source, 3);
            }
            if (source.length() == 0) {
                return 0;
            }
            return parseTimeZone(source, ofs, res);
        }
        DateFormatSymbols ds = getDateFormatSymbols();

        // Handle timezone based on ID or full name
        for (String[] timezone : ds.getZoneStrings()) {
            for (String z : timezone) {
                if (z.equalsIgnoreCase(source)) {
                    TimeZone tz = TimeZone.getTimeZone(timezone[DateFormatSymbols.ZONE_ID]);
                    res.timeZone = tz;
                    return -(tz.getRawOffset() / MILLIS_TO_MINUTES);
                }
            }
        }

        if (ds.isLocalized()) {
            ds.setLocalized(false);
            int i = 0;
            try {
                i = parseTimeZone(source, ofs, res);
            } finally {
                ds.setLocalized(true);
            }
            return i;
        }

        return throwInvalid("timezone", ofs);
    }

    /// Attempt to find the end of a field if the length is not known.
    ///
    /// #### Parameters
    ///
    /// - `source`: the full source timestamp
    ///
    /// - `ofs`: index of where current field starts.
    ///
    /// #### Returns
    ///
    /// the index of the end of field, or -1 if couldn't determine.
    int findEndText(String source, int ofs) {
        int slen = source.length();
        for (int i = ofs; i < slen; i++) {
            if (!isAlpha(source.charAt(i)) && !isNumeric(source.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    /// Test if a character is alpha (A-Z,a-z).
    boolean isAlpha(char ch) {
        return ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z'));
    }

    /// Test if a character is number (0-9).
    boolean isNumeric(char ch) {
        return (ch >= '0' && ch <= '9');
    }

    /// Parse the date pattern.
    ///
    /// The list will contain each token of the pattern. The first character of
    /// the token contains the pattern component type, or wildcard (*) for
    /// literal patterns.
    ///
    /// #### Parameters
    ///
    /// - `pattern`
    ///
    /// #### Returns
    ///
    /// parsed pattern.
    List<String> parseDatePattern(String pattern) {
        List<String> tokens = new Vector<String>();
        String tmp = null;
        int plen = pattern.length();
        for (int i = 0; i < plen; i++) {
            char ch = pattern.charAt(i);
            // Handle literal text enclosed in quotes
            if (ch == EXPLICIT_LITERAL) {
                if (tmp != null) {
                    tokens.add(tmp.charAt(0) + tmp);
                    tmp = null;
                }
                StringBuilder sb = new StringBuilder();
                int n = i + 1;
                while (n < plen) {
                    char c = pattern.charAt(n);
                    if (c == EXPLICIT_LITERAL) {
                        if (n + 1 < plen && pattern.charAt(n + 1) == EXPLICIT_LITERAL) {
                            sb.append(EXPLICIT_LITERAL);
                            n += 2;
                            continue;
                        } else {
                            break;
                        }
                    }
                    sb.append(c);
                    n++;
                }
                tokens.add(LITERAL_LETTER + sb.toString());
                i = n;
                continue;
            }
            // Any invalid non-alpha characters are treated as literal text.
            // invalid alpha characters are illegal.
            boolean isValid = PATTERN_LETTERS.indexOf(ch) != -1;
            if (!isValid) {
                if (tmp != null) {
                    tokens.add(tmp.charAt(0) + tmp);
                    tmp = null;
                }
                int n;
                for (n = i; n < plen; n++) {
                    ch = pattern.charAt(n);
                    if (PATTERN_LETTERS.indexOf(ch) != -1 || ch == EXPLICIT_LITERAL) {
                        break;
                    }
                    if (isAlpha(ch)) {
                        throw new IllegalArgumentException("Illegal pattern character: " + ch);
                    }
                }
                tokens.add(LITERAL_LETTER + pattern.substring(i, n));
                i = n - 1;
                continue;
            }
            if (tmp == null) {
                tmp = String.valueOf(ch);
                continue;
            } else if (ch == tmp.charAt(0)) {
                tmp += ch; // NOPMD StringGrowthInLoop - one run of a pattern letter
            } else {
                tokens.add(tmp.charAt(0) + tmp);
                tmp = String.valueOf(ch);
            }
        }
        if (tmp != null) {
            tokens.add(tmp.charAt(0) + tmp);
        }
        return tokens;
    }

    private static class TimeZoneResult {
        TimeZone timeZone;
    }
}
