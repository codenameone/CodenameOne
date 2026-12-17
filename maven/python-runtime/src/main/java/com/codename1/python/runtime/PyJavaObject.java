/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.runtime;

/// A Java object seen from Python. Its attributes are its public methods and
/// fields; `==` and `hash` are the object's own `equals` and `hashCode`, and
/// `str` its `toString`.
public final class PyJavaObject extends PyObject {
    private static final PyType TYPE = new PyType("java_object", new PyType[] {Py.OBJECT_TYPE}, null);

    /// The Java object.
    public final Object value;

    public PyJavaObject(Object value) {
        this.value = value;
    }

    @Override
    public PyType type() {
        return TYPE;
    }

    /// The Java class's name, for messages.
    public String javaClassName() {
        return value.getClass().getName();
    }

    @Override
    public Object getAttrOrNull(String name) {
        JavaBridge b = JavaBridge.get();
        Object v = b.getField(value, name);
        if (v != null) {
            return v;
        }
        if (b.hasMethod(value, name)) {
            return new PyJavaMethod(b, null, value, name);
        }
        String bare = keywordMember(name);
        if (bare != null) {
            return getAttrOrNull(bare);
        }
        return super.getAttrOrNull(name);
    }

    @Override
    public void setAttr(String name, Object v) {
        JavaBridge b = JavaBridge.get();
        if (b.setField(value, name, v)) {
            return;
        }
        String bare = keywordMember(name);
        if (bare != null && b.setField(value, bare, v)) {
            return;
        }
        super.setAttr(name, v);
    }

    /// Java members Python cannot spell: `Promise.except` is a keyword in
    /// Python, so PEP 8's trailing underscore reaches it -- `p.except_(f)`.
    /// The Java member named `name` minus the underscore, or null.
    public static String keywordMember(String name) {
        int n = name.length();
        if (n < 3 || name.charAt(n - 1) != '_' || name.charAt(n - 2) == '_') {
            return null;
        }
        String bare = name.substring(0, n - 1);
        for (String k : KEYWORDS) {
            if (k.equals(bare)) {
                return bare;
            }
        }
        return null;
    }

    /// Python keywords that are legal Java identifiers.
    private static final String[] KEYWORDS = {"and", "as", "async", "await", "def", "del", "elif",
        "except", "from", "global", "in", "is", "lambda", "nonlocal", "not", "or", "pass", "raise",
        "with", "yield"};

    @Override
    public Object toJava() {
        return value;
    }

    @Override
    public String repr() {
        return "<java object " + javaClassName() + ">";
    }

    @Override
    public String str() {
        return String.valueOf(value);
    }

    @Override
    public Object eq(Object o) {
        return o instanceof PyJavaObject ? Py.bool(value.equals(((PyJavaObject) o).value)) : null;
    }

    // A Java collection behaves as its Python counterpart: `len`, `in`,
    // iteration and indexing. Elements cross as [JavaBridge#toPy] makes them.

    @Override
    public int len() {
        int n = JavaArrays.length(value);
        if (n >= 0) {
            return n;
        }
        if (value instanceof java.util.Collection) {
            return ((java.util.Collection) value).size();
        }
        if (value instanceof java.util.Map) {
            return ((java.util.Map) value).size();
        }
        return super.len();
    }

    @Override
    public boolean contains(Object x) {
        if (value instanceof java.util.Collection) {
            return ((java.util.Collection) value).contains(JavaBridge.toJava(x));
        }
        if (value instanceof java.util.Map) {
            return ((java.util.Map) value).containsKey(JavaBridge.toJava(x));
        }
        return super.contains(x);
    }

    @Override
    public Object iter() {
        final java.util.Iterator it;
        if (value instanceof Iterable) {
            it = ((Iterable) value).iterator();
        } else if (value instanceof java.util.Map) {
            it = ((java.util.Map) value).keySet().iterator();
        } else if (value instanceof java.util.Iterator) {
            it = (java.util.Iterator) value;
        } else if (JavaArrays.length(value) >= 0) {
            return new PyJavaIter(new ArraySource(value));
        } else {
            return super.iter();
        }
        return new PyJavaIter(new IteratorSource(it));
    }

    /// Python iteration over a Java iterator.
    private static final class IteratorSource implements PyJavaIter.Source {
        private final java.util.Iterator it;

        IteratorSource(java.util.Iterator it) {
            this.it = it;
        }

        @Override
        public Object next() {
            return it.hasNext() ? JavaBridge.toPy(it.next()) : null;
        }
    }

    /// Python iteration over a Java array.
    private static final class ArraySource implements PyJavaIter.Source {
        private final Object array;
        private int next;

        ArraySource(Object array) {
            this.array = array;
        }

        @Override
        public Object next() {
            return next < JavaArrays.length(array) ? JavaArrays.get(array, next++) : null;
        }
    }

    @Override
    public void setItem(Object key, Object v) {
        int n = JavaArrays.length(value);
        if (n >= 0) {
            JavaArrays.set(value, JavaArrays.index(key, n), v);
            return;
        }
        if (value instanceof java.util.List && Py.isInt(key)) {
            java.util.List l = (java.util.List) value;
            long i = Py.asLong(key);
            if (i < 0) {
                i += l.size();
            }
            if (i < 0 || i >= l.size()) {
                throw Py.error(Py.INDEX_ERROR, "list assignment index out of range");
            }
            l.set((int) i, JavaBridge.toJava(v));
            return;
        }
        if (value instanceof java.util.Map) {
            ((java.util.Map) value).put(JavaBridge.toJava(key), JavaBridge.toJava(v));
            return;
        }
        super.setItem(key, v);
    }

    @Override
    public Object getItem(Object key) {
        int n = JavaArrays.length(value);
        if (n >= 0) {
            return JavaArrays.get(value, JavaArrays.index(key, n));
        }
        if (value instanceof java.util.List && Py.isInt(key)) {
            java.util.List l = (java.util.List) value;
            long i = Py.asLong(key);
            if (i < 0) {
                i += l.size();
            }
            if (i < 0 || i >= l.size()) {
                throw Py.error(Py.INDEX_ERROR, "list index out of range");
            }
            return JavaBridge.toPy(l.get((int) i));
        }
        if (value instanceof java.util.Map) {
            java.util.Map m = (java.util.Map) value;
            Object k = JavaBridge.toJava(key);
            if (!m.containsKey(k)) {
                throw Py.keyError(key);
            }
            return JavaBridge.toPy(m.get(k));
        }
        return super.getItem(key);
    }

    @Override
    public long hash() {
        return value.hashCode();
    }
}
