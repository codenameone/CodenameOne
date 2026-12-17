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

/// The Java carrier of a raised Python exception. `value` is the exception
/// instance (`ValueError("x")`); `except` clauses test it with [#matches].
public final class PyException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public final transient Object value;

    /// The Java exception this one was converted from ([Py#convert]), or
    /// null for one raised in Python.
    transient Throwable java;

    /// What `except ... as e` binds after the last [#matches]: the Java
    /// exception when a Java class matched, else [#value].
    private transient Object bound;

    public PyException(Object value) {
        super();
        this.value = value;
        // Raised while an except clause runs: the exception it handles is
        // this one's __context__. A bare `raise` hands the same one back.
        Object h = Py.handling();
        if (h != Py.NONE && h != value && value instanceof PyInstance) { //NOPMD CompareObjectsWithEquals - identity is meant
            ((PyInstance) value).setAttrDirect("__context__", h);
        }
        // A raised exception has a traceback. The translated program has no
        // frame objects, so it is an empty `traceback` instance: what
        // `traceback.format_exception` reads to print the header.
        // Only the instance's own attribute is read: the class's is None,
        // and a generic lookup on every raise cost more than the raise.
        if (value instanceof PyInstance) {
            PyInstance i = (PyInstance) value;
            Object tb = i.own("__traceback__");
            if (tb == null || tb == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
                i.setAttrDirect("__traceback__", new PyInstance(Py.TRACEBACK_TYPE));
            }
        }
    }

    /// `isinstance(value, type)`, where `type` may be a tuple of types.
    public boolean matches(Object type) {
        if (type instanceof PyTuple) {
            Object[] items = ((PyTuple) type).arr();
            for (Object item : items) {
                if (matches(item)) {
                    return true;
                }
            }
            return false;
        }
        if (type instanceof PyJavaClass) {
            // `except SomeJavaException as e`: catches the Java exception a
            // call threw, and binds it, so its own methods answer.
            if (java != null) {
                PyJavaObject thrown = new PyJavaObject(java);
                if (((PyJavaClass) type).isInstance(thrown)) {
                    bound = thrown;
                    return true;
                }
            }
            return false;
        }
        if (!(type instanceof PyType)) {
            throw Py.typeError("catching classes that do not inherit from BaseException is not allowed");
        }
        bound = null;
        return Py.typeOf(value).isSubtype((PyType) type);
    }

    /// What an `except` clause that matched binds to its name.
    public Object bound() {
        return bound != null ? bound : value;
    }

    @Override
    public String getMessage() {
        String s = Py.toStr(value);
        return s.length() == 0 ? Py.typeOf(value).name : Py.typeOf(value).name + ": " + s;
    }
}
