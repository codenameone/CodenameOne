/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.db.sql;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryRowsTest {
    @Test void aColumnWithoutANameIsKeptAsAMapKeepsIt() {
        for (String[] names : new String[][] {{"a", null}, {null, "a"}}) {
            QueryRows rows = new QueryRows(2);
            rows.setColumnNames(names);
            Map row = rows.row(new Object[] {"1", "2"});
            assertEquals(names[0] == null ? "2" : "1", row.get("a"));
            assertEquals(names[0] == null ? "1" : "2", row.get(null));
        }
        QueryRows rows = new QueryRows(1);
        rows.setColumnNames(new String[] {null});
        assertNull(rows.row(new Object[] {"1"}).get("a"));
    }

    @Test void projectionMetadataPreservesPublicListEquality() {
        QueryRows rows = new QueryRows(2);
        rows.add(Collections.singletonMap("duplicate_label", Long.valueOf(1)));
        List<?> ordinary = new ArrayList<Object>(rows);
        assertEquals(ordinary, rows);
        assertEquals(rows, ordinary);
        assertEquals(ordinary.hashCode(), rows.hashCode());
        rows.setColumnCount(3);
        assertEquals(3, rows.getColumnCount());
        assertEquals(ordinary, rows);
        assertEquals(rows, ordinary);
        assertEquals(ordinary.hashCode(), rows.hashCode());
    }

    /// Whatever is done to a row, it is the map a LinkedHashMap would be, and the
    /// row beside it stays what it was.
    @Test void aRowIsTheMapItReplaces() {
        QueryRows rows = new QueryRows(3);
        rows.setColumnNames(new String[] {"a", "b", "c"});
        for (int seed = 0; seed < 400; seed++) {
            Random random = new Random(seed);
            Map row = rows.row(new Object[] {"1", null, Long.valueOf(3)});
            Map beside = rows.row(new Object[] {"x", "y", "z"});
            Map plain = new LinkedHashMap();
            plain.put("a", "1");
            plain.put("b", null);
            plain.put("c", Long.valueOf(3));
            assertTrue(row instanceof Row);
            for (int step = 0; step < 30; step++) {
                String name = "" + (char) ('a' + random.nextInt(6));
                Object value = random.nextInt(4) == 0 ? null : Integer.valueOf(random.nextInt(5));
                int what = random.nextInt(6);
                if (what == 0) {
                    assertEquals(plain.put(name, value), row.put(name, value));
                } else if (what == 1) {
                    assertEquals(plain.remove(name), row.remove(name));
                } else if (what == 2 && !plain.isEmpty()) {
                    int at = random.nextInt(plain.size());
                    Iterator one = plain.entrySet().iterator();
                    Iterator other = row.entrySet().iterator();
                    for (int i = 0; i <= at; i++) {
                        assertEquals(one.next(), other.next());
                    }
                    one.remove();
                    other.remove();
                    assertThrows(IllegalStateException.class, other::remove);
                } else if (what == 3) {
                    for (Object e : plain.entrySet()) {
                        ((Map.Entry) e).setValue(value);
                    }
                    for (Object e : row.entrySet()) {
                        ((Map.Entry) e).setValue(value);
                    }
                } else if (what == 4) {
                    assertEquals(plain.containsKey(name), row.containsKey(name));
                    assertEquals(plain.get(name), row.get(name));
                    assertEquals(plain.containsValue(value), row.containsValue(value));
                } else if (random.nextInt(8) == 0) {
                    plain.clear();
                    row.clear();
                }
                assertEquals(plain, row);
                assertEquals(row, plain);
                assertEquals(plain.hashCode(), row.hashCode());
                assertEquals(plain.toString(), row.toString());
                assertEquals(new ArrayList(plain.values()), new ArrayList(row.values()));
                assertEquals("{a=x, b=y, c=z}", beside.toString());
            }
            assertNull(row.get(null));
            assertThrows(NullPointerException.class, () -> row.put(null, "1"));
        }
    }

    @Test void aRowWithOneLabelTwiceHasTheLastValue() {
        QueryRows rows = new QueryRows(3);
        rows.setColumnNames(new String[] {"a", "b", "a"});
        assertEquals("{a=3, b=2}", rows.row(new Object[] {"1", "2", "3"}).toString());
        rows.setColumnNames(new String[] {"a", "b", "c"});
        Object[] values = {"1", "2", "3"};
        assertEquals("{a=1, b=2, c=3}", rows.row(values).toString());
        assertSame(values, QueryRows.values(rows.row(values)));
        assertEquals("{0=1}", new QueryRows(1).row(new Object[] {"1"}).toString());
    }
}
