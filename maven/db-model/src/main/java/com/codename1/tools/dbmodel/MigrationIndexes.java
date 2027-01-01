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
package com.codename1.tools.dbmodel;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The columns that lead an index somewhere in a project's migration scripts, of any
/// engine, read by pattern rather than by running them. Most projects declare their
/// indexes in migrations rather than with `@Index`, so a rule that judged the mapping
/// alone would report a query as unindexed when the migration that serves it is right
/// there. This reads three shapes: `CREATE [UNIQUE] INDEX name ON table (col, ...)`,
/// `ALTER TABLE table ADD ... (col, ...)` for an index, a unique or a primary key, and
/// the `KEY`/`INDEX`/`UNIQUE`/`PRIMARY KEY` clauses and column constraints inside
/// `CREATE TABLE table (...)`. A shape it does not know is simply not counted, which can
/// only make a finding appear, never hide one that a real index does not serve.
final class MigrationIndexes {
    private static final String ID = "[`\"\\[]?(\\w+)[`\"\\]]?";
    private static final String QUALIFIED = "(?:[`\"\\[]?\\w+[`\"\\]]?\\.)?" + ID;
    private static final Pattern CREATE_INDEX = Pattern.compile("\\bCREATE\\s+(?:UNIQUE\\s+)?(?:(?:NON)?CLUSTERED\\s+)?"
            + "INDEX\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?" + QUALIFIED + "\\s+ON\\s+" + QUALIFIED + "\\s*\\(\\s*" + ID,
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ALTER_ADD = Pattern.compile("\\bALTER\\s+TABLE\\s+(?:IF\\s+EXISTS\\s+)?" + QUALIFIED
            + "\\s+ADD\\s+(?:CONSTRAINT\\s+\\S+\\s+)?(?:UNIQUE|PRIMARY\\s+KEY|INDEX|KEY)\\b[^(;]*\\(\\s*" + ID,
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CREATE_TABLE = Pattern.compile("\\bCREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?"
            + QUALIFIED + "\\s*\\(", Pattern.CASE_INSENSITIVE);
    /// A table-level index clause; `FOREIGN KEY` is excluded, as only some engines index one.
    private static final Pattern CLAUSE = Pattern.compile("(?<!FOREIGN\\s)\\b(?:UNIQUE(?:\\s+(?:KEY|INDEX))?|PRIMARY\\s+KEY"
            + "|KEY|INDEX)\\b(?:\\s+" + ID + ")?\\s*\\(\\s*" + ID, Pattern.CASE_INSENSITIVE);
    /// A column definition carrying its own key: `email TEXT NOT NULL UNIQUE`.
    private static final Pattern COLUMN_KEY = Pattern.compile("^\\s*" + ID + "\\s+[^,]*?\\b(?:UNIQUE|PRIMARY\\s+KEY)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern NOT_CODE = Pattern.compile("(?s)/\\*.*?\\*/|(?:--|#)[^\\n]*|'(?:[^'\\\\]|\\\\.)*+'"
            + "|(\"\\w+\")|\"[^\"\\n]*\"");

    private final Map<String, Set<String>> leading = new HashMap<String, Set<String>>();

    void read(String sql) {
        String text = bare(sql);
        Matcher m = CREATE_INDEX.matcher(text);
        while (m.find()) {
            add(m.group(2), m.group(3));
        }
        m = ALTER_ADD.matcher(text);
        while (m.find()) {
            add(m.group(1), m.group(2));
        }
        m = CREATE_TABLE.matcher(text);
        while (m.find()) {
            int open = m.end() - 1;
            int close = closing(text, open);
            if (close < 0) {
                continue;
            }
            String table = m.group(1);
            for (String part : topLevelParts(text.substring(open + 1, close))) {
                Matcher c = CLAUSE.matcher(part);
                if (c.find() && c.start() == firstWord(part)) {
                    add(table, c.group(2));
                    continue;
                }
                Matcher k = COLUMN_KEY.matcher(part);
                if (k.find() && !isKeyword(k.group(1))) {
                    add(table, k.group(1));
                }
            }
        }
    }

    /// Whether some migration starts an index (or a unique or primary key) on the column.
    boolean leads(String table, String column) {
        Set<String> cols = leading.get(Schema.fold(table));
        return cols != null && cols.contains(Schema.fold(column));
    }

    private void add(String table, String column) {
        String t = Schema.fold(table);
        Set<String> cols = leading.get(t);
        if (cols == null) {
            cols = new HashSet<String>();
            leading.put(t, cols);
        }
        cols.add(Schema.fold(column));
    }

    private static boolean isKeyword(String word) {
        String w = Schema.fold(word);
        return "constraint".equals(w) || "primary".equals(w) || "unique".equals(w) || "key".equals(w)
                || "index".equals(w) || "foreign".equals(w) || "check".equals(w);
    }

    private static int firstWord(String part) {
        int i = 0;
        while (i < part.length() && Character.isWhitespace(part.charAt(i))) {
            i++;
        }
        // "CONSTRAINT name UNIQUE (...)" names the constraint first.
        if (part.regionMatches(true, i, "CONSTRAINT", 0, 10)) {
            i += 10;
            while (i < part.length() && Character.isWhitespace(part.charAt(i))) {
                i++;
            }
            while (i < part.length() && !Character.isWhitespace(part.charAt(i))) {
                i++;
            }
            while (i < part.length() && Character.isWhitespace(part.charAt(i))) {
                i++;
            }
        }
        return i;
    }

    private static int closing(String text, int open) {
        int depth = 0;
        // cn1-rule: BracketsByHand - bare took comments and texts out of the statements before
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static java.util.List<String> topLevelParts(String body) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        int depth = 0;
        int start = 0;
        // cn1-rule: BracketsByHand - bare took comments and texts out of the statements before
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == ',' && depth == 0) {
                out.add(body.substring(start, i));
                start = i + 1;
            }
        }
        out.add(body.substring(start));
        return out;
    }

    /// The statements without comments and without what stands in quotes, either of which may hold a parenthesis.
    /// A name in double quotes stays.
    private static String bare(String sql) {
        Matcher m = NOT_CODE.matcher(sql);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(out, m.group(1) != null ? "$1" : " ");
        }
        return m.appendTail(out).toString();
    }
}
