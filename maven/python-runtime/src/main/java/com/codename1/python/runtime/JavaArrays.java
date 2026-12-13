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

/// Python's sequence operations on a Java array a Java method returned
/// (`img.getRGB()[10]`, `len(buf)`, `buf[i] = c`). The array itself is
/// read and written, not a copy, so a buffer filled from Python is what Java
/// then reads. No reflection: every array type is named.
final class JavaArrays {
    private JavaArrays() {
    }

    /// The length of `a`, or -1 when it is not an array.
    static int length(Object a) {
        if (a instanceof int[]) {
            return ((int[]) a).length;
        }
        if (a instanceof byte[]) {
            return ((byte[]) a).length;
        }
        if (a instanceof Object[]) {
            return ((Object[]) a).length;
        }
        if (a instanceof double[]) {
            return ((double[]) a).length;
        }
        if (a instanceof float[]) {
            return ((float[]) a).length;
        }
        if (a instanceof long[]) {
            return ((long[]) a).length;
        }
        if (a instanceof short[]) {
            return ((short[]) a).length;
        }
        if (a instanceof char[]) {
            return ((char[]) a).length;
        }
        if (a instanceof boolean[]) {
            return ((boolean[]) a).length;
        }
        return -1;
    }

    /// Index `key` of an array of length `n`, negative ones from the end.
    static int index(Object key, int n) {
        if (!Py.isInt(key)) {
            throw Py.typeError("array indices must be integers");
        }
        long i = Py.asLong(key);
        if (i < 0) {
            i += n;
        }
        if (i < 0 || i >= n) {
            throw Py.error(Py.INDEX_ERROR, "array index out of range");
        }
        return (int) i;
    }

    static Object get(Object a, int i) {
        if (a instanceof int[]) {
            return PyInt.of(((int[]) a)[i]);
        }
        if (a instanceof byte[]) {
            return PyInt.of(((byte[]) a)[i]);
        }
        if (a instanceof Object[]) {
            return JavaBridge.toPy(((Object[]) a)[i]);
        }
        if (a instanceof double[]) {
            return Py.ofFloat(((double[]) a)[i]);
        }
        if (a instanceof float[]) {
            return Py.ofFloat(((float[]) a)[i]);
        }
        if (a instanceof long[]) {
            return PyInt.of(((long[]) a)[i]);
        }
        if (a instanceof short[]) {
            return PyInt.of(((short[]) a)[i]);
        }
        if (a instanceof char[]) {
            return String.valueOf(((char[]) a)[i]);
        }
        return Py.bool(((boolean[]) a)[i]);
    }

    static void set(Object a, int i, Object v) {
        if (a instanceof int[]) {
            ((int[]) a)[i] = (int) Py.asLong(v);
        } else if (a instanceof byte[]) {
            ((byte[]) a)[i] = (byte) Py.asLong(v);
        } else if (a instanceof Object[]) {
            ((Object[]) a)[i] = JavaBridge.toJava(v);
        } else if (a instanceof double[]) {
            ((double[]) a)[i] = Py.asDouble(v);
        } else if (a instanceof float[]) {
            ((float[]) a)[i] = (float) Py.asDouble(v);
        } else if (a instanceof long[]) {
            ((long[]) a)[i] = Py.asLong(v);
        } else if (a instanceof short[]) {
            ((short[]) a)[i] = (short) Py.asLong(v);
        } else if (a instanceof char[]) {
            if (!(v instanceof String) || ((String) v).length() != 1) {
                throw Py.typeError("a char array element is a string of length 1");
            }
            ((char[]) a)[i] = ((String) v).charAt(0);
        } else {
            ((boolean[]) a)[i] = Py.isTrue(v);
        }
    }
}
