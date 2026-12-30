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

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/// One row of an answer as a map of its columns, in their order.
///
/// The names belong to the answer and are the same array in every row, so a row is
/// its values and nothing else. A hash map each, with an entry for every value, was
/// a quarter of all the memory a server allocated for a page of a hundred rows. A
/// row has few columns and is asked for by the constants the names came from, so
/// looking through them finds a column sooner than hashing its name.
///
/// It can be changed like the map it replaces, and changes nobody else's names.
@com.codename1.impl.SharedWithBackend
final class Row extends AbstractMap<String, Object> {
    private String[] names;
    private Object[] values;

    /// Takes both arrays as they are. No name may be there twice.
    Row(String[] names, Object[] values) {
        this.names = names;
        this.values = values;
    }

    /// The values themselves, in the order of the columns.
    Object[] own() {
        return values;
    }

    private int at(Object name) {
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(name)) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int size() {
        return names.length;
    }

    @Override
    public boolean containsKey(Object name) {
        return at(name) >= 0;
    }

    @Override
    public Object get(Object name) {
        int i = at(name);
        return i < 0 ? null : values[i];
    }

    @Override
    public Object put(String name, Object value) {
        if (name == null) {
            throw new NullPointerException("A column has a name");
        }
        int i = at(name);
        if (i >= 0) {
            Object was = values[i];
            values[i] = value;
            return was;
        }
        resize(names.length, names.length + 1);
        names[names.length - 1] = name;
        values[values.length - 1] = value;
        return null;
    }

    @Override
    public Object remove(Object name) {
        int i = at(name);
        if (i < 0) {
            return null;
        }
        Object was = values[i];
        removeAt(i);
        return was;
    }

    private void removeAt(int i) {
        String[] otherNames = names;
        Object[] otherValues = values;
        resize(i, names.length - 1);
        System.arraycopy(otherNames, i + 1, names, i, names.length - i);
        System.arraycopy(otherValues, i + 1, values, i, values.length - i);
    }

    /// New arrays of another length, with the first `kept` columns in them: the names
    /// are those of every other row as well.
    private void resize(int kept, int length) {
        String[] newNames = new String[length];
        Object[] newValues = new Object[length];
        System.arraycopy(names, 0, newNames, 0, kept);
        System.arraycopy(values, 0, newValues, 0, kept);
        names = newNames;
        values = newValues;
    }

    @Override
    public Set<Map.Entry<String, Object>> entrySet() {
        return new Columns();
    }

    private final class Columns extends AbstractSet<Map.Entry<String, Object>> {
        @Override
        public int size() {
            return Row.this.size();
        }

        @Override
        public Iterator<Map.Entry<String, Object>> iterator() {
            return new Walk();
        }
    }

    private final class Walk implements Iterator<Map.Entry<String, Object>> {
        private int next;
        private boolean removable;

        @Override
        public boolean hasNext() {
            return next < size();
        }

        @Override
        public Map.Entry<String, Object> next() {
            if (next >= size()) {
                throw new NoSuchElementException();
            }
            removable = true;
            next++;
            return new Column(names[next - 1], values[next - 1]);
        }

        @Override
        public void remove() {
            if (!removable) {
                throw new IllegalStateException();
            }
            removable = false;
            next--;
            removeAt(next);
        }
    }

    private final class Column implements Map.Entry<String, Object> {
        private final String name;
        private Object value;

        Column(String name, Object value) {
            this.name = name;
            this.value = value;
        }

        @Override
        public String getKey() {
            return name;
        }

        @Override
        public Object getValue() {
            return value;
        }

        @Override
        public Object setValue(Object other) {
            Object was = value;
            value = other;
            put(name, other);
            return was;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Map.Entry)) {
                return false;
            }
            Map.Entry e = (Map.Entry) o;
            return name.equals(e.getKey()) && (value == null ? e.getValue() == null : value.equals(e.getValue()));
        }

        @Override
        public int hashCode() {
            return name.hashCode() ^ (value == null ? 0 : value.hashCode());
        }

        @Override
        public String toString() {
            return name + "=" + value;
        }
    }
}
