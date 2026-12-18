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

import java.util.ArrayList;
import java.util.List;

/// The operations transpiled code calls: operators with CPython's dispatch
/// rules, attribute access, calls, iteration helpers, and the builtin types
/// and exceptions.
///
/// Everything here is static and the transpiler emits direct calls, so the
/// common cases (`int + int`, `list[i]`) are a type test and an inlined
/// virtual call away from the arithmetic.
public final class Py {
    public static final Object[] NO_ARGS = new Object[0];
    public static final String[] NO_KW = new String[0];

    // ---- types -----------------------------------------------------------
    // Order matters: `object` and `type` first, every other type derives.

    public static final PyType OBJECT_TYPE = new PyType("object", new PyType[0], null);
    public static final PyType TYPE_TYPE = builtinType("type", null);
    public static final PyType NONE_TYPE = builtinType("NoneType", null);
    public static final PyType INT_TYPE = builtinType("int", null);
    public static final PyType BOOL_TYPE = new PyType("bool", new PyType[] {INT_TYPE}, null);
    public static final PyType FLOAT_TYPE = builtinType("float", null);
    public static final PyType COMPLEX_TYPE = builtinType("complex", null);
    public static final PyType STR_TYPE = builtinType("str", null);
    public static final PyType BYTES_TYPE = builtinType("bytes", null);
    public static final PyType BYTEARRAY_TYPE = builtinType("bytearray", null);
    public static final PyType MEMORYVIEW_TYPE = builtinType("memoryview", null);
    public static final PyType WEAKREF_TYPE = builtinType("ReferenceType", null);
    public static final PyType LIST_TYPE = builtinType("list", null);
    public static final PyType TUPLE_TYPE = builtinType("tuple", null);
    public static final PyType DICT_TYPE = builtinType("dict", null);
    public static final PyType SET_TYPE = builtinType("set", null);
    public static final PyType FROZENSET_TYPE = builtinType("frozenset", null);
    public static final PyType RANGE_TYPE = builtinType("range", null);
    public static final PyType SLICE_TYPE = builtinType("slice", null);
    public static final PyType FUNCTION_TYPE = builtinType("function", null);
    public static final PyType BUILTIN_TYPE = builtinType("builtin_function_or_method", null);
    public static final PyType METHOD_TYPE = builtinType("method", null);
    public static final PyType PROPERTY_TYPE = builtinType("property", null);
    public static final PyType CLASSMETHOD_TYPE = builtinType("classmethod", null);
    public static final PyType STATICMETHOD_TYPE = builtinType("staticmethod", null);
    public static final PyType ITERATOR_TYPE = builtinType("iterator", null);
    public static final PyType GENERATOR_TYPE = builtinType("generator", null);
    public static final PyType COROUTINE_TYPE = builtinType("coroutine", null);
    public static final PyType ASYNC_GENERATOR_TYPE = builtinType("async_generator", null);
    public static final PyType MODULE_TYPE = builtinType("module", null);
    public static final PyType NOT_IMPLEMENTED_TYPE = builtinType("NotImplementedType", null);
    public static final PyType ELLIPSIS_TYPE = builtinType("ellipsis", null);

    // ---- singletons ------------------------------------------------------

    public static final Object NONE = new PyNone("None", null);
    /// The type of an exception's `__traceback__`; its instances carry no frames.
    public static final PyType TRACEBACK_TYPE = builtinType("traceback", null);
    public static final Object NOT_IMPLEMENTED = new PyNone("NotImplemented", NOT_IMPLEMENTED_TYPE);
    public static final Object ELLIPSIS = new PyNone("Ellipsis", ELLIPSIS_TYPE);
    public static final PyBool TRUE = new PyBool(true);
    public static final PyBool FALSE = new PyBool(false);
    public static final String EMPTY_STR = "";
    static final String[] ASCII = new String[128];

    // ---- exceptions ------------------------------------------------------

    /// Every builtin exception type, in declaration order, for the builtins table.
    static final List<PyType> EXCEPTION_TYPES = new ArrayList<PyType>();
    public static final PyType BASE_EXCEPTION = exceptionType("BaseException", OBJECT_TYPE);
    public static final PyType SYSTEM_EXIT = exceptionType("SystemExit", BASE_EXCEPTION);
    public static final PyType KEYBOARD_INTERRUPT = exceptionType("KeyboardInterrupt", BASE_EXCEPTION);
    public static final PyType GENERATOR_EXIT = exceptionType("GeneratorExit", BASE_EXCEPTION);
    public static final PyType EXCEPTION = exceptionType("Exception", BASE_EXCEPTION);
    public static final PyType BASE_EXCEPTION_GROUP = exceptionType("BaseExceptionGroup", BASE_EXCEPTION);
    public static final PyType EXCEPTION_GROUP = exceptionGroupType();
    public static final PyType STOP_ITERATION = exceptionType("StopIteration", EXCEPTION);
    public static final PyType ARITHMETIC_ERROR = exceptionType("ArithmeticError", EXCEPTION);
    public static final PyType ZERO_DIVISION_ERROR = exceptionType("ZeroDivisionError", ARITHMETIC_ERROR);
    public static final PyType OVERFLOW_ERROR = exceptionType("OverflowError", ARITHMETIC_ERROR);
    public static final PyType ASSERTION_ERROR = exceptionType("AssertionError", EXCEPTION);
    public static final PyType ATTRIBUTE_ERROR = exceptionType("AttributeError", EXCEPTION);
    public static final PyType LOOKUP_ERROR = exceptionType("LookupError", EXCEPTION);
    public static final PyType INDEX_ERROR = exceptionType("IndexError", LOOKUP_ERROR);
    public static final PyType KEY_ERROR = exceptionType("KeyError", LOOKUP_ERROR);
    public static final PyType NAME_ERROR = exceptionType("NameError", EXCEPTION);
    public static final PyType UNBOUND_LOCAL_ERROR = exceptionType("UnboundLocalError", NAME_ERROR);
    public static final PyType RUNTIME_ERROR = exceptionType("RuntimeError", EXCEPTION);
    public static final PyType NOT_IMPLEMENTED_ERROR = exceptionType("NotImplementedError", RUNTIME_ERROR);
    public static final PyType RECURSION_ERROR = exceptionType("RecursionError", RUNTIME_ERROR);
    public static final PyType TYPE_ERROR = exceptionType("TypeError", EXCEPTION);
    public static final PyType VALUE_ERROR = exceptionType("ValueError", EXCEPTION);
    public static final PyType UNICODE_ERROR = exceptionType("UnicodeError", VALUE_ERROR);
    public static final PyType IMPORT_ERROR = exceptionType("ImportError", EXCEPTION);
    public static final PyType MODULE_NOT_FOUND_ERROR = exceptionType("ModuleNotFoundError", IMPORT_ERROR);
    public static final PyType OS_ERROR = exceptionType("OSError", EXCEPTION);
    public static final PyType FILE_NOT_FOUND_ERROR = exceptionType("FileNotFoundError", OS_ERROR);
    public static final PyType MEMORY_ERROR = exceptionType("MemoryError", EXCEPTION);
    public static final PyType UNICODE_ENCODE_ERROR = exceptionType("UnicodeEncodeError", UNICODE_ERROR);
    public static final PyType UNICODE_DECODE_ERROR = exceptionType("UnicodeDecodeError", UNICODE_ERROR);
    public static final PyType UNICODE_TRANSLATE_ERROR = exceptionType("UnicodeTranslateError", UNICODE_ERROR);
    public static final PyType FLOATING_POINT_ERROR = exceptionType("FloatingPointError", ARITHMETIC_ERROR);
    public static final PyType STOP_ASYNC_ITERATION = exceptionType("StopAsyncIteration", EXCEPTION);
    public static final PyType EOF_ERROR = exceptionType("EOFError", EXCEPTION);
    public static final PyType BUFFER_ERROR = exceptionType("BufferError", EXCEPTION);
    public static final PyType REFERENCE_ERROR = exceptionType("ReferenceError", EXCEPTION);
    public static final PyType SYSTEM_ERROR = exceptionType("SystemError", EXCEPTION);
    public static final PyType SYNTAX_ERROR = exceptionType("SyntaxError", EXCEPTION);
    public static final PyType INDENTATION_ERROR = exceptionType("IndentationError", SYNTAX_ERROR);
    public static final PyType TAB_ERROR = exceptionType("TabError", INDENTATION_ERROR);
    public static final PyType PYTHON_FINALIZATION_ERROR = exceptionType("PythonFinalizationError", RUNTIME_ERROR);
    public static final PyType FILE_EXISTS_ERROR = exceptionType("FileExistsError", OS_ERROR);
    public static final PyType PERMISSION_ERROR = exceptionType("PermissionError", OS_ERROR);
    public static final PyType IS_A_DIRECTORY_ERROR = exceptionType("IsADirectoryError", OS_ERROR);
    public static final PyType NOT_A_DIRECTORY_ERROR = exceptionType("NotADirectoryError", OS_ERROR);
    public static final PyType TIMEOUT_ERROR = exceptionType("TimeoutError", OS_ERROR);
    public static final PyType INTERRUPTED_ERROR = exceptionType("InterruptedError", OS_ERROR);
    public static final PyType BLOCKING_IO_ERROR = exceptionType("BlockingIOError", OS_ERROR);
    public static final PyType CHILD_PROCESS_ERROR = exceptionType("ChildProcessError", OS_ERROR);
    public static final PyType PROCESS_LOOKUP_ERROR = exceptionType("ProcessLookupError", OS_ERROR);
    public static final PyType CONNECTION_ERROR = exceptionType("ConnectionError", OS_ERROR);
    public static final PyType BROKEN_PIPE_ERROR = exceptionType("BrokenPipeError", CONNECTION_ERROR);
    public static final PyType CONNECTION_ABORTED_ERROR = exceptionType("ConnectionAbortedError", CONNECTION_ERROR);
    public static final PyType CONNECTION_REFUSED_ERROR = exceptionType("ConnectionRefusedError", CONNECTION_ERROR);
    public static final PyType CONNECTION_RESET_ERROR = exceptionType("ConnectionResetError", CONNECTION_ERROR);
    public static final PyType WARNING = exceptionType("Warning", EXCEPTION);
    public static final PyType USER_WARNING = exceptionType("UserWarning", WARNING);
    public static final PyType DEPRECATION_WARNING = exceptionType("DeprecationWarning", WARNING);
    public static final PyType PENDING_DEPRECATION_WARNING = exceptionType("PendingDeprecationWarning", WARNING);
    public static final PyType SYNTAX_WARNING = exceptionType("SyntaxWarning", WARNING);
    public static final PyType RUNTIME_WARNING = exceptionType("RuntimeWarning", WARNING);
    public static final PyType FUTURE_WARNING = exceptionType("FutureWarning", WARNING);
    public static final PyType IMPORT_WARNING = exceptionType("ImportWarning", WARNING);
    public static final PyType UNICODE_WARNING = exceptionType("UnicodeWarning", WARNING);
    public static final PyType BYTES_WARNING = exceptionType("BytesWarning", WARNING);
    public static final PyType RESOURCE_WARNING = exceptionType("ResourceWarning", WARNING);
    public static final PyType ENCODING_WARNING = exceptionType("EncodingWarning", WARNING);

    private static PyType builtinType(String name, PyType.Factory f) {
        return new PyType(name, new PyType[] {OBJECT_TYPE}, f);
    }

    private static PyType exceptionGroupType() {
        PyType t = new PyType("ExceptionGroup", new PyType[] {BASE_EXCEPTION_GROUP, EXCEPTION}, null);
        EXCEPTION_TYPES.add(t);
        return t;
    }

    private static PyType exceptionType(String name, PyType base) {
        PyType t = new PyType(name, new PyType[] {base}, null);
        EXCEPTION_TYPES.add(t);
        return t;
    }

    static {
        for (int i = 0; i < ASCII.length; i++) {
            ASCII[i] = new String(new char[] {(char) i}, 0, 1); // Latin-1 storage; see Typed.ch
        }
        Builtins.install();
    }

    private Py() {
    }

    // ---- value representation -------------------------------------------
    //
    // A Python value is a Java Object. An int that fits in a long is a
    // java.lang.Long and a float is a java.lang.Double; every other value
    // (bool, big ints, str, containers, instances) is a PyObject. ParparVM
    // keeps a Long within [-2^60, 2^60) and many Doubles as tagged immediates
    // that never reach the heap, so int and float arithmetic does not
    // allocate there. PyInt and PyFloat remain the implementations of int and
    // float behaviour: obj() hands a Long or Double to them as a short-lived
    // view on the paths that are not worth a fast path of their own.

    /// The PyObject behaviour of any value.
    public static PyObject obj(Object o) {
        if (o instanceof PyObject) {
            return (PyObject) o;
        }
        if (o instanceof Long) {
            return PyInt.view(((Long) o).longValue());
        }
        if (o instanceof Double) {
            return new PyFloat(((Double) o).doubleValue());
        }
        if (o instanceof String) {
            return new PyStr((String) o);
        }
        if (o == null) {
            throw new NullPointerException("null Python value");
        }
        return new PyJavaObject(o);
    }

    /// `attr`, found on a class, as read through `self`: a function binds,
    /// and a value the runtime holds as a plain Java object (an int, a float,
    /// a str) is returned as it is, never as the transient view [#obj] makes.
    public static Object bindAttr(Object attr, Object self) {
        if (attr instanceof PyProperty) {
            return ((PyProperty) attr).get(self);
        }
        return attr instanceof PyObject ? ((PyObject) attr).bind(self) : attr;
    }

    /// True for a Python int, bool included.
    public static boolean isInt(Object o) {
        return o instanceof Long || o instanceof PyInt;
    }

    public static PyType typeOf(Object o) {
        // Asked first and answered here: isinstance, method lookup and every
        // builtin's receiver check come through this, and going by way of
        // obj() was a second call, frame and guard per ask.
        if (o instanceof PyInstance) {
            return ((PyInstance) o).cls;
        }
        if (o instanceof PyObject) {
            return ((PyObject) o).type();
        }
        if (o instanceof Long) {
            return INT_TYPE;
        }
        if (o instanceof Double) {
            return FLOAT_TYPE;
        }
        if (o instanceof String) {
            return STR_TYPE;
        }
        return obj(o).type();
    }

    public static long asLong(Object o) {
        if (o instanceof Long) {
            return ((Long) o).longValue();
        }
        return obj(o).asLong();
    }

    public static double asDouble(Object o) {
        if (o instanceof Double) {
            return ((Double) o).doubleValue();
        }
        if (o instanceof Long) {
            return ((Long) o).longValue();
        }
        return obj(o).asDouble();
    }

    public static String toStr(Object o) {
        if (o instanceof Long) {
            return Long.toString(((Long) o).longValue());
        }
        if (o instanceof String) {
            return (String) o;
        }
        return obj(o).str();
    }

    public static String toRepr(Object o) {
        if (o instanceof Long) {
            return Long.toString(((Long) o).longValue());
        }
        if (o instanceof String) {
            return PyStr.repr((String) o);
        }
        return obj(o).repr();
    }

    public static long hashOf(Object o) {
        if (o instanceof Long) {
            return Hashing.ofLong(((Long) o).longValue());
        }
        if (o instanceof String) {
            return o.hashCode();
        }
        if (o instanceof Double) {
            // The boxed value is the float object: a NaN hashes by it.
            return Hashing.ofDouble(((Double) o).doubleValue(), o);
        }
        return obj(o).hash();
    }

    /// CPython's error for `T.__new__(x)` when `x` is not a type.
    static PyException notATypeObject(String owner, Object[] args) {
        if (args.length == 0) {
            return typeError(owner + ".__new__(): not enough arguments");
        }
        return typeError(owner + ".__new__(X): X is not a type object (" + typeOf(args[0]).name + ")");
    }

    /// The hash of a dict key (`role` "a dict key") or a set element: an
    /// unhashable one is named as such, as CPython does.
    static long keyHash(Object o, String role) {
        if (o instanceof Long) {
            return Hashing.ofLong(((Long) o).longValue());
        }
        if (o instanceof String) {
            return o.hashCode();
        }
        if (o instanceof Double) {
            return Hashing.ofDouble(((Double) o).doubleValue(), o);
        }
        return keyHashSlow(o, role);
    }

    /// `keyHash` for anything else, apart: a ParparVM `try` costs a
    /// `setjmp` on every entry, the fast cases above included.
    private static long keyHashSlow(Object o, String role) {
        try {
            return obj(o).hash();
        } catch (PyException e) {
            String m = e.matches(TYPE_ERROR) ? toStr(e.value) : "";
            if (m.startsWith("unhashable type: ")) {
                throw typeError("cannot use '" + typeOf(o).name + "' as " + role + " (" + m + ")"); //NOPMD PreserveStackTrace - CPython's error has no cause
            }
            throw e;
        }
    }

    /// `f(o)` where `f` is what the name `len` holds: the builtin's work
    /// without a call when it is the builtin.
    public static Object len(Object f, Object o) {
        if (f == Builtins.LEN) { //NOPMD CompareObjectsWithEquals - identity is meant
            return PyInt.of(len(o));
        }
        return call(f, o);
    }

    /// `ord(o)` where the name may still be rebound: the builtin's answer
    /// with no dispatch through its function object when `f` is the builtin.
    public static Object ord(Object f, Object o) {
        if (f == Builtins.ORD) { //NOPMD CompareObjectsWithEquals - identity is meant
            return Builtins.ord(o);
        }
        return call(f, o);
    }

    /// `isinstance(o, t)` where the name may still be rebound: the builtin's
    /// answer without its argument array when `f` is the builtin.
    public static Object isinstance(Object f, Object o, Object t) {
        if (f == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return bool(isinstance(o, t));
        }
        return call(f, o, t);
    }

    /// `isinstance(o, (a, b))` with the tuple written out: the builtin checks
    /// each type in turn without the tuple being built; anything else that
    /// is bound to the name gets the tuple.
    public static Object isinstanceAny(Object f, Object o, Object a, Object b) {
        if (f == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return bool(isinstance(o, a) || isinstance(o, b));
        }
        return call(f, o, tuple(a, b));
    }

    public static Object isinstanceAny(Object f, Object o, Object a, Object b, Object c) {
        if (f == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return bool(isinstance(o, a) || isinstance(o, b) || isinstance(o, c));
        }
        return call(f, o, tuple(a, b, c));
    }

    public static Object isinstanceAny(Object f, Object o, Object a, Object b, Object c, Object d) {
        if (f == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return bool(isinstance(o, a) || isinstance(o, b) || isinstance(o, c) || isinstance(o, d));
        }
        return call(f, o, tuple(a, b, c, d));
    }

    public static Object isinstanceAny(Object fn, Object o, Object a, Object b, Object c, Object d, Object e) {
        if (fn == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return bool(isinstance(o, a) || isinstance(o, b) || isinstance(o, c) || isinstance(o, d) || isinstance(o, e));
        }
        return call(fn, o, tuple(a, b, c, d, e));
    }

    public static Object isinstanceAny(Object fn, Object o, Object a, Object b, Object c, Object d, Object e, Object f) {
        if (fn == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return bool(isinstance(o, a) || isinstance(o, b) || isinstance(o, c) || isinstance(o, d) || isinstance(o, e) || isinstance(o, f));
        }
        return call(fn, o, tuple(a, b, c, d, e, f));
    }

    public static Object isinstanceAny(Object fn, Object o, Object a, Object b, Object c, Object d, Object e, Object f, Object g) {
        if (fn == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return bool(isinstance(o, a) || isinstance(o, b) || isinstance(o, c) || isinstance(o, d) || isinstance(o, e) || isinstance(o, f) || isinstance(o, g));
        }
        return call(fn, o, tuple(a, b, c, d, e, f, g));
    }

    public static Object isinstanceAny(Object fn, Object o, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h) {
        if (fn == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            return bool(isinstance(o, a) || isinstance(o, b) || isinstance(o, c) || isinstance(o, d) || isinstance(o, e) || isinstance(o, f) || isinstance(o, g) || isinstance(o, h));
        }
        return call(fn, o, tuple(a, b, c, d, e, f, g, h));
    }

    /// `x in (a, b, ...)` with the tuple written out: each item is compared
    /// in turn, identity first as a tuple's `__contains__` does, and no tuple
    /// is built.
    public static boolean inOf(Object x, Object a, Object b) {
        return a == x || eqBool(a, x) || b == x || eqBool(b, x); //NOPMD CompareObjectsWithEquals - identity first, as a tuple compares
    }

    public static boolean inOf(Object x, Object a, Object b, Object c) {
        return a == x || eqBool(a, x) || b == x || eqBool(b, x) || c == x || eqBool(c, x); //NOPMD CompareObjectsWithEquals - identity first, as a tuple compares
    }

    public static boolean inOf(Object x, Object a, Object b, Object c, Object d) {
        return a == x || eqBool(a, x) || b == x || eqBool(b, x) || c == x || eqBool(c, x) || d == x || eqBool(d, x); //NOPMD CompareObjectsWithEquals - identity first, as a tuple compares
    }

    public static boolean inOf(Object x, Object a, Object b, Object c, Object d, Object e) {
        return a == x || eqBool(a, x) || b == x || eqBool(b, x) || c == x || eqBool(c, x) || d == x || eqBool(d, x) || e == x || eqBool(e, x); //NOPMD CompareObjectsWithEquals - identity first, as a tuple compares
    }

    public static boolean inOf(Object x, Object a, Object b, Object c, Object d, Object e, Object f) {
        return a == x || eqBool(a, x) || b == x || eqBool(b, x) || c == x || eqBool(c, x) || d == x || eqBool(d, x) || e == x || eqBool(e, x) || f == x || eqBool(f, x); //NOPMD CompareObjectsWithEquals - identity first, as a tuple compares
    }

    public static boolean inOf(Object x, Object a, Object b, Object c, Object d, Object e, Object f, Object g) {
        return a == x || eqBool(a, x) || b == x || eqBool(b, x) || c == x || eqBool(c, x) || d == x || eqBool(d, x) || e == x || eqBool(e, x) || f == x || eqBool(f, x) || g == x || eqBool(g, x); //NOPMD CompareObjectsWithEquals - identity first, as a tuple compares
    }

    public static boolean inOf(Object x, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h) {
        return a == x || eqBool(a, x) || b == x || eqBool(b, x) || c == x || eqBool(c, x) || d == x || eqBool(d, x) || e == x || eqBool(e, x) || f == x || eqBool(f, x) || g == x || eqBool(g, x) || h == x || eqBool(h, x); //NOPMD CompareObjectsWithEquals - identity first, as a tuple compares
    }

    /// `dict(o)`, as [#isinstance(Object, Object, Object)]: a copy of a dict
    /// made straight from it.
    public static Object dict1(Object f, Object o) {
        if (f == DICT_TYPE && o instanceof PyDict) { //NOPMD CompareObjectsWithEquals - identity is meant
            PyDict d = new PyDict();
            d.update(o);
            return d;
        }
        return call(f, o);
    }

    public static int len(Object o) {
        if (o instanceof PyObject) {
            return ((PyObject) o).len();
        }
        if (o instanceof String) {
            return PyStr.codePoints((String) o);
        }
        return obj(o).len();
    }

    // ---- boxing ----------------------------------------------------------

    public static PyBool bool(boolean b) {
        return b ? TRUE : FALSE;
    }

    public static Object of(long v) {
        return Long.valueOf(v);
    }

    public static Object of(double v) {
        return Double.valueOf(v);
    }

    public static Object ofFloat(double v) {
        return Double.valueOf(v);
    }

    /// True for a Python float.
    public static boolean isFloat(Object o) {
        return o instanceof Double || o instanceof PyFloat;
    }

    /// The PyInt behaviour of an int (callers have checked [#isInt(Object)]).
    public static PyInt intView(Object o) {
        if (o instanceof PyInt) {
            return (PyInt) o;
        }
        return PyInt.view(((Long) o).longValue());
    }

    /// A Python str: the Java string itself.
    public static String str(String s) {
        return s;
    }

    /// The one-character string `c`, shared for ASCII as CPython shares it.
    public static String chr(char c) {
        return c < 128 ? ASCII[c] : String.valueOf(c);
    }

    /// Converts a Java value to its Python counterpart: the reverse of
    /// [PyObject#toJava()]. Unknown Java objects are wrapped as [PyJavaObject].
    public static Object wrap(Object o) {
        if (o == null) {
            return NONE;
        }
        if (o instanceof PyObject) {
            return (PyObject) o;
        }
        if (o instanceof String) {
            return str((String) o);
        }
        if (o instanceof Boolean) {
            return bool(((Boolean) o).booleanValue());
        }
        if (o instanceof Long || o instanceof Double) {
            return o;
        }
        if (o instanceof Integer || o instanceof Short || o instanceof Byte) {
            return PyInt.of(((Number) o).longValue());
        }
        if (o instanceof Float) {
            return Py.ofFloat(((Float) o).doubleValue());
        }
        if (o instanceof com.codename1.util.BigInteger) {
            return PyInt.of((com.codename1.util.BigInteger) o);
        }
        if (o instanceof Character) {
            return str(String.valueOf(((Character) o).charValue()));
        }
        return new PyJavaObject(o);
    }

    // ---- errors ----------------------------------------------------------

    /// Instantiates exception type `t` with `msg` and wraps it for `throw`.
    public static PyException error(PyType t, String msg) {
        if (t.plainException()) {
            // What BaseException's __new__ and __init__ would do, without
            // two lookups, two argument copies and two calls a raise.
            PyInstance e = t.newInstance();
            e.setAttrDirect("args", new PyTuple(new Object[] {msg}));
            return new PyException(e);
        }
        return new PyException(t.call(new Object[] {str(msg)}, NO_KW));
    }

    /// A UnicodeDecodeError with its parts, as a codec raises it.
    static PyException decodeError(String encoding, byte[] object, int start, int end, String reason) {
        return new PyException(UNICODE_DECODE_ERROR.call(new Object[] {str(encoding), new PyBytes(object),
            Long.valueOf(start), Long.valueOf(end), str(reason)}, NO_KW));
    }

    /// A UnicodeEncodeError with its parts; `start`/`end` count code points.
    static PyException encodeError(String encoding, String object, int start, int end, String reason) {
        return new PyException(UNICODE_ENCODE_ERROR.call(new Object[] {str(encoding), str(object),
            Long.valueOf(start), Long.valueOf(end), str(reason)}, NO_KW));
    }

    /// What a translated library's `compile` is: it answers a code object
    /// that names its file and mode and holds nothing to run, since running
    /// one is `eval` or `exec`, which a build refuses wherever the program
    /// reaches them.
    public static final PyBuiltin UNCOMPILED = new PyBuiltin("compile", (args, kwNames) -> {
        if (args.length < 3) {
            throw typeError("compile() missing required argument 'mode'");
        }
        String mode = toStr(args[2]);
        if (!"exec".equals(mode) && !"eval".equals(mode) && !"single".equals(mode)) {
            throw valueError("compile() mode must be 'exec', 'eval' or 'single'");
        }
        PyModule code = new PyModule("code", new String[0]);
        code.setAttr("co_filename", args[1]);
        code.setAttr("co_name", str("<module>"));
        return code;
    });

    public static PyException typeError(String m) {
        return error(TYPE_ERROR, m);
    }

    public static PyException valueError(String m) {
        return error(VALUE_ERROR, m);
    }

    public static PyException indexError(String m) {
        return error(INDEX_ERROR, m);
    }

    public static PyException attributeError(String m) {
        return error(ATTRIBUTE_ERROR, m);
    }

    public static PyException zeroDivision(String m) {
        return error(ZERO_DIVISION_ERROR, m);
    }

    public static PyException overflowError(String m) {
        return error(OVERFLOW_ERROR, m);
    }

    public static PyException runtimeError(String m) {
        return error(RUNTIME_ERROR, m);
    }

    public static PyException nameError(String name) {
        return error(NAME_ERROR, "name '" + name + "' is not defined");
    }

    public static PyException unboundLocal(String name) {
        return error(UNBOUND_LOCAL_ERROR, "cannot access local variable '" + name
                + "' where it is not associated with a value");
    }

    /// A closure's read of a free variable its enclosing function has not
    /// bound (or has deleted): CPython raises NameError, not
    /// UnboundLocalError, for it.
    public static PyException unboundFree(String name) {
        return error(NAME_ERROR, "cannot access free variable '" + name
                + "' where it is not associated with a value in enclosing scope");
    }

    public static PyException keyError(Object key) {
        return new PyException(KEY_ERROR.call(new Object[] {key}, NO_KW));
    }

    /// `raise x`: `x` is an exception instance or class.
    public static PyException raise(Object x) {
        if (x instanceof PyType) {
            PyType t = (PyType) x;
            if (!t.isSubtype(BASE_EXCEPTION)) {
                return typeError("exceptions must derive from BaseException");
            }
            x = t.call(NO_ARGS, NO_KW);
        } else if (!Py.typeOf(x).isSubtype(BASE_EXCEPTION)) {
            return typeError("exceptions must derive from BaseException");
        }
        return new PyException(x);
    }

    /// `raise x from cause`.
    public static PyException raise(Object x, Object cause) {
        PyException e = raise(x);
        if (e.value instanceof PyInstance) {
            ((PyInstance) e.value).setAttrDirect("__cause__", cause instanceof PyType
                    ? Py.obj(cause).call(NO_ARGS, NO_KW) : cause);
            ((PyInstance) e.value).setAttrDirect("__suppress_context__", TRUE);
        }
        return e;
    }

    /// The exception the innermost running `except` clause handles, for
    /// `sys.exception()` and `sys.exc_info()`; `None` outside one.
    private static Object handling = NONE;

    /// Marks `e` as the exception being handled and answers the one it
    /// replaces, which [#exitHandler(Object)] restores.
    public static Object enterHandler(PyException e) {
        Object prev = handling;
        handling = e.value;
        return prev;
    }

    public static void exitHandler(Object prev) {
        handling = prev;
    }

    static Object handling() {
        return handling;
    }

    /// Converts anything a `try` caught into a Python exception, so an
    /// `except` clause sees Java failures under their Python names.
    public static PyException convert(Throwable t) {
        if (t instanceof PyException) {
            return (PyException) t;
        }
        PyException e = convertJava(t);
        e.java = t;
        return e;
    }

    private static PyException convertJava(Throwable t) {
        if (t instanceof StackOverflowError) {
            return error(RECURSION_ERROR, "maximum recursion depth exceeded");
        }
        if (t instanceof OutOfMemoryError) {
            return error(MEMORY_ERROR, "");
        }
        if (t instanceof ArithmeticException) {
            return error(ZERO_DIVISION_ERROR, String.valueOf(t.getMessage()));
        }
        if (t instanceof IndexOutOfBoundsException) {
            return error(INDEX_ERROR, String.valueOf(t.getMessage()));
        }
        if (t instanceof IllegalArgumentException) {
            return error(VALUE_ERROR, String.valueOf(t.getMessage()));
        }
        if (t instanceof java.io.IOException) {
            return error(OS_ERROR, String.valueOf(t.getMessage()));
        }
        return error(RUNTIME_ERROR, t.toString());
    }

    // ---- truth and comparison --------------------------------------------

    public static boolean isTrue(Object o) {
        if (o == TRUE) {
            return true;
        }
        if (o == FALSE || o == NONE) {
            return false;
        }
        if (o instanceof Long) {
            return ((Long) o).longValue() != 0;
        }
        if (o instanceof Double) {
            return ((Double) o).doubleValue() != 0;
        }
        if (o instanceof String) {
            return ((String) o).length() != 0;
        }
        if (o instanceof PyList) {
            return ((PyList) o).size != 0;
        }
        // An instance (a bs4 Tag in every `if node:`) asks its class once,
        // without the trip through obj().
        if (o instanceof PyInstance) {
            return ((PyInstance) o).isTrue();
        }
        return (o instanceof PyObject ? (PyObject) o : obj(o)).isTrue();
    }

    public static Object not(Object o) {
        return bool(!isTrue(o));
    }

    /// `a == lit` for a str literal: a str compares its text, anything else
    /// (a str subclass, an object with its own `__eq__`) the generic way.
    public static boolean eqStr(Object a, String lit) {
        if (a instanceof String) {
            return lit.equals(a);
        }
        return !(a instanceof Long) && a != Py.NONE && eqBool(a, lit); //NOPMD CompareObjectsWithEquals - identity is meant
    }

    public static boolean eqBool(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() == ((Long) b).longValue();
        }
        if (a == b) { //NOPMD CompareObjectsWithEquals - identity is meant
            return !(Py.isFloat(a)) || !Double.isNaN(Py.asDouble(a));
        }
        if (a instanceof String) {
            return b instanceof String && a.equals(b);
        }
        if (a == NONE || b == NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            // Not identical (above), so equal only through a user `__eq__`: no builtin
            // value equals None.
            Object o = a == NONE ? b : a; //NOPMD CompareObjectsWithEquals - identity is meant
            if (!(o instanceof PyInstance) || !((PyInstance) o).cls.hasCustomEq()) {
                return false;
            }
        }
        return isTrue(eq(a, b));
    }

    public static Object eq(Object a, Object b) {
        if (a instanceof String && b instanceof String) {
            return bool(a.equals(b));
        }
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return bool(x == y);
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                if (x == (x << 11 >> 11)) {
                    return bool(x == y);
                }
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return bool(x == y);
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y == (y << 11 >> 11)) {
                    return bool(x == y);
                }
            }
        }
        Object r = Py.obj(a).eq(b);
        if (r == null) {
            r = Py.obj(b).eq(a);
        }
        return r != null ? r : bool(a == b); //NOPMD CompareObjectsWithEquals - identity is meant
    }

    public static Object ne(Object a, Object b) {
        if (a instanceof PyInstance) {
            Object m = Py.typeOf(a).lookup("__ne__");
            if (m != null) {
                Object r = (m instanceof PyObject ? (PyObject) m : Py.obj(m)).call2(a, b);
                if (r != NOT_IMPLEMENTED) {
                    return r;
                }
            }
        }
        return not(eq(a, b));
    }

    public static Object lt(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return bool(x < y);
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                if (x == (x << 11 >> 11)) {
                    return bool(x < y);
                }
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return bool(x < y);
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y == (y << 11 >> 11)) {
                    return bool(x < y);
                }
            }
        }
        if (a instanceof String && b instanceof String) {
            // Two str compare by code point without wrapping either one.
            return bool(PyStr.compare((String) a, (String) b) < 0);
        }
        Object r = Py.obj(a).lt(b);
        if (r == null) {
            r = Py.obj(b).gt(a);
        }
        if (r == null) {
            throw cmpError("<", a, b);
        }
        return r;
    }

    public static Object le(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return bool(x <= y);
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                if (x == (x << 11 >> 11)) {
                    return bool(x <= y);
                }
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return bool(x <= y);
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y == (y << 11 >> 11)) {
                    return bool(x <= y);
                }
            }
        }
        if (a instanceof String && b instanceof String) {
            return bool(PyStr.compare((String) a, (String) b) <= 0);
        }
        Object r = Py.obj(a).le(b);
        if (r == null) {
            r = Py.obj(b).ge(a);
        }
        if (r == null) {
            throw cmpError("<=", a, b);
        }
        return r;
    }

    public static Object gt(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return bool(x > y);
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                if (x == (x << 11 >> 11)) {
                    return bool(x > y);
                }
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return bool(x > y);
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y == (y << 11 >> 11)) {
                    return bool(x > y);
                }
            }
        }
        if (a instanceof String && b instanceof String) {
            return bool(PyStr.compare((String) a, (String) b) > 0);
        }
        Object r = Py.obj(a).gt(b);
        if (r == null) {
            r = Py.obj(b).lt(a);
        }
        if (r == null) {
            throw cmpError(">", a, b);
        }
        return r;
    }

    public static Object ge(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return bool(x >= y);
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                if (x == (x << 11 >> 11)) {
                    return bool(x >= y);
                }
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return bool(x >= y);
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y == (y << 11 >> 11)) {
                    return bool(x >= y);
                }
            }
        }
        if (a instanceof String && b instanceof String) {
            return bool(PyStr.compare((String) a, (String) b) >= 0);
        }
        Object r = Py.obj(a).ge(b);
        if (r == null) {
            r = Py.obj(b).le(a);
        }
        if (r == null) {
            throw cmpError(">=", a, b);
        }
        return r;
    }

    public static boolean ltBool(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() < ((Long) b).longValue();
        }
        if (a instanceof Double && b instanceof Double) {
            return ((Double) a).doubleValue() < ((Double) b).doubleValue();
        }
        if (a instanceof String && b instanceof String) {
            return PyStr.compare((String) a, (String) b) < 0;
        }
        if (a instanceof PyTuple && b instanceof PyTuple) {
            // Two tuples (a heap's or a sort key's entries) compare
            // element-wise here, without the boxed-bool round trip through
            // PyTuple.lt. No Java subclass overrides the comparison (a struct
            // sequence compares as a tuple, as in CPython), and a Python
            // subclass is a PyInstance, which takes the long way below.
            Object[] x = ((PyTuple) a).arr();
            Object[] y = ((PyTuple) b).arr();
            return seqCompare(x, x.length, y, y.length) < 0;
        }
        return isTrue(lt(a, b));
    }

    public static boolean neBool(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() != ((Long) b).longValue();
        }
        if (a instanceof String && b instanceof String) {
            return !a.equals(b);
        }
        return isTrue(ne(a, b));
    }

    public static boolean leBool(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() <= ((Long) b).longValue();
        }
        if (a instanceof Double && b instanceof Double) {
            return ((Double) a).doubleValue() <= ((Double) b).doubleValue();
        }
        if (a instanceof String && b instanceof String) {
            return PyStr.compare((String) a, (String) b) <= 0;
        }
        return isTrue(le(a, b));
    }

    public static boolean gtBool(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() > ((Long) b).longValue();
        }
        if (a instanceof Double && b instanceof Double) {
            return ((Double) a).doubleValue() > ((Double) b).doubleValue();
        }
        if (a instanceof String && b instanceof String) {
            return PyStr.compare((String) a, (String) b) > 0;
        }
        return isTrue(gt(a, b));
    }

    public static boolean geBool(Object a, Object b) {
        if (a instanceof Long && b instanceof Long) {
            return ((Long) a).longValue() >= ((Long) b).longValue();
        }
        if (a instanceof Double && b instanceof Double) {
            return ((Double) a).doubleValue() >= ((Double) b).doubleValue();
        }
        if (a instanceof String && b instanceof String) {
            return PyStr.compare((String) a, (String) b) >= 0;
        }
        return isTrue(ge(a, b));
    }

    private static PyException cmpError(String op, Object a, Object b) {
        return typeError("'" + op + "' not supported between instances of '" + Py.typeOf(a).name
                + "' and '" + Py.typeOf(b).name + "'");
    }

    public static Object is(Object a, Object b) {
        return bool(identical(a, b));
    }

    public static Object isNot(Object a, Object b) {
        return bool(!identical(a, b));
    }

    /// `is`. Small ints and one-character strings are interned as in CPython;
    /// beyond that two equal numbers are `is`-identical only if they are the
    /// same object, also as in CPython.
    ///
    /// A Java object reaches Python in a [PyJavaObject] made where it
    /// crossed, so the same Form returned twice is two wrappers; identity is
    /// the identity of what they wrap, or `CN.getCurrentForm() is f` would
    /// never hold.
    public static boolean identical(Object a, Object b) {
        if (a == b) { //NOPMD CompareObjectsWithEquals - identity is meant
            return true;
        }
        if (a instanceof PyJavaObject) {
            a = ((PyJavaObject) a).value;
        }
        if (b instanceof PyJavaObject) {
            b = ((PyJavaObject) b).value;
        }
        return a == b; //NOPMD CompareObjectsWithEquals - identity is meant
    }

    public static Object in(Object x, Object container) {
        return bool(contains(container, x));
    }

    /// `x in container` in a test: membership always answers a bool, so the
    /// boxed result [#in] would make is never needed there.
    public static boolean inBool(Object x, Object container) {
        return contains(container, x);
    }

    public static Object notIn(Object x, Object container) {
        return bool(!contains(container, x));
    }

    /// `x in container`; a str in a str is answered without the PyStr view
    /// Py.obj would allocate for the container.
    private static boolean contains(Object container, Object x) {
        if (container instanceof String && x instanceof String) {
            return ((String) container).indexOf((String) x) >= 0;
        }
        return Py.obj(container).contains(x);
    }

    // ---- arithmetic ------------------------------------------------------

    private static PyException opError(String op, Object a, Object b) {
        return typeError("unsupported operand type(s) for " + op + ": '" + Py.typeOf(a).name
                + "' and '" + Py.typeOf(b).name + "'");
    }

    /// Whether `b`'s reflected method must be tried first: CPython does so
    /// when `b`'s type is a proper subclass of `a`'s.
    private static boolean rightFirst(Object a, Object b) {
        PyType ta = Py.typeOf(a);
        PyType tb = Py.typeOf(b);
        return ta != tb && tb.isSubtype(ta) && b instanceof PyInstance; //NOPMD CompareObjectsWithEquals - identity is meant
    }

    /// `d[k] = d.get(k, dflt) + inc`, probing an exact dict once. Only a
    /// plain dict takes the one-probe path: it writes the value array
    /// directly, which would bypass a view such as an instance's `__dict__`
    /// (whose stores must reach the instance) -- those go through get and
    /// setitem.
    public static void dictCount(Object d, Object k, Object dflt, Object inc) {
        if (d instanceof PyDict && d.getClass() == PyDict.class && ((PyDict) d).type() == DICT_TYPE) {
            ((PyDict) d).count(k, dflt, inc);
            return;
        }
        Object v = add(callMethod(d, "get", k, dflt), inc);
        setitem(d, k, v);
    }

    public static Object add(Object a, Object b) {
        if (a instanceof String && b instanceof String) {
            return ((String) a).concat((String) b);
        }
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                long r = x + y;
                if (((x ^ r) & (y ^ r)) >= 0) {
                    return Long.valueOf(r);
                }
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return Double.valueOf(x + y);
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return Double.valueOf(x + y);
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return Double.valueOf(x + y);
            }
        }
        if (Py.isInt(a) && Py.isInt(b)) {
            PyInt x = Py.intView(a);
            PyInt y = Py.intView(b);
            if (x.big == null && y.big == null) {
                long r = x.value + y.value;
                if (((x.value ^ r) & (y.value ^ r)) >= 0) {
                    return PyInt.of(r);
                }
            }
        }
        if (rightFirst(a, b)) {
            Object r = Py.obj(b).radd(a);
            if (r != null) {
                return r;
            }
        }
        Object r = Py.obj(a).add(b);
        if (r == null) {
            r = Py.obj(b).radd(a);
            if (r == null) {
                if (a instanceof String && b instanceof PyInstance && ((PyInstance) b).baseValue() instanceof String) {
                    // a str subclass without __radd__ concatenates as the str it carries
                    return ((String) a).concat((String) ((PyInstance) b).baseValue());
                }
                if (a instanceof String && !(b instanceof String)) {
                    throw typeError("can only concatenate str (not \"" + Py.typeOf(b).name + "\") to str");
                }
                if (a instanceof PyList && !(b instanceof PyList)) {
                    throw typeError("can only concatenate list (not \"" + Py.typeOf(b).name + "\") to list");
                }
                throw opError("+", a, b);
            }
        }
        return r;
    }

    public static Object sub(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                long r = x - y;
                if (((x ^ y) & (x ^ r)) >= 0) {
                    return Long.valueOf(r);
                }
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return Double.valueOf(x - y);
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return Double.valueOf(x - y);
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return Double.valueOf(x - y);
            }
        }
        if (Py.isInt(a) && Py.isInt(b)) {
            PyInt x = Py.intView(a);
            PyInt y = Py.intView(b);
            if (x.big == null && y.big == null) {
                long r = x.value - y.value;
                if (((x.value ^ y.value) & (x.value ^ r)) >= 0) {
                    return PyInt.of(r);
                }
            }
        }
        Object r = rightFirst(a, b) ? Py.obj(b).rsub(a) : null;
        if (r == null) {
            r = Py.obj(a).sub(b);
        }
        if (r == null) {
            r = Py.obj(b).rsub(a);
        }
        if (r == null) {
            throw opError("-", a, b);
        }
        return r;
    }

    /// `[x] * n`, made without the one-element list: the generated code
    /// calls this for a list display of one element times anything. An
    /// int or float element keeps the specialised storage `PyList.mul`
    /// picks, so it goes the long way, as does anything but a small count.
    public static Object repeat1(Object x, Object n) {
        return repeatList(x, n);
    }

    /// [#repeat1] typed as the list it always makes, for a site the
    /// inference proved is a list: no `Typed.asList` test after the call.
    /// `[None] * n` (Storage's tree nodes) skips the type tests of the
    /// general path.
    public static PyList repeatList(Object x, Object n) {
        if (x == NONE && n instanceof Long) { //NOPMD CompareObjectsWithEquals - identity is meant
            long c = ((Long) n).longValue();
            if (c >= 0 && c <= 16) {
                Object[] r = new Object[(int) c];
                // Bounded by r.length, not by c: the translator proves that loop
                // in range and inlines the store, where any other bound calls
                // the checked setter for every slot (a fifth of Storage's time).
                // Not a clone of a prefilled row: clone's bulk barrier takes the
                // collector's handshake, and Storage ran three times slower.
                for (int j = 0; j < r.length; j++) {
                    r[j] = x;
                }
                return new PyList(r);
            }
        }
        if (x instanceof PyBool && n instanceof Long) {
            // `[True] * n`: a byte per item, filled with no write barrier.
            long c = ((Long) n).longValue();
            if (c > 0x7fffffffL) {
                throw error(MEMORY_ERROR, "");
            }
            return PyList.repeatBool(x == TRUE, (int) Math.max(0, c)); //NOPMD CompareObjectsWithEquals - identity is meant
        }
        if (n instanceof Long && !(x instanceof Long) && !(x instanceof Double)) {
            long c = ((Long) n).longValue();
            if (c >= 0 && c <= 0x7fffffffL) {
                Object[] r = new Object[(int) c];
                if (c <= 16) {
                    // A short list (Storage's `[None] * 4`) is filled in
                    // place: on ParparVM each System.arraycopy is a call
                    // with a class-initialization check, more than the copy.
                    for (int j = 0; j < r.length; j++) {
                        r[j] = x;
                    }
                } else {
                    r[0] = x;
                    PyList.repeat(r, r, 1, (int) c);
                }
                return new PyList(r);
            }
        }
        return Typed.asList(mul(PyList.of(new Object[] {x}), n));
    }

    public static Object mul(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (x == (int) x && y == (int) y) {
                    return Long.valueOf(x * y);
                }
                // Wider operands: the product is exact when dividing it back
                // gives the operand (MIN_VALUE * -1 is the one case that lies).
                long r = x * y;
                if (y != 0 && r / y == x && !(x == Long.MIN_VALUE && y == -1) && !(y == Long.MIN_VALUE && x == -1)) {
                    return Long.valueOf(r);
                }
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return Double.valueOf(x * y);
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                return Double.valueOf(x * y);
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return Double.valueOf(x * y);
            }
        }
        Object r = rightFirst(a, b) ? Py.obj(b).rmul(a) : null;
        if (r == null) {
            r = Py.obj(a).mul(b);
        }
        if (r == null) {
            r = Py.obj(b).rmul(a);
        }
        if (r == null) {
            // A sequence with a non-int: CPython reports the repeat's error.
            if (isSequence(a) || isSequence(b)) {
                throw typeError("can't multiply sequence by non-int of type '"
                        + Py.typeOf(isSequence(a) ? b : a).name + "'");
            }
            throw opError("*", a, b);
        }
        return r;
    }

    public static Object truediv(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y != 0 && x == (x << 11 >> 11) && y == (y << 11 >> 11)) {
                    return Double.valueOf((double) x / (double) y);
                }
            } else if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                if (y != 0) {
                    return Double.valueOf(x / y);
                }
            }
        } else if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                if (y != 0) {
                    return Double.valueOf(x / y);
                }
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y != 0) {
                    return Double.valueOf(x / y);
                }
            }
        }
        Object r = Py.obj(a).truediv(b);
        if (r == null) {
            r = Py.obj(b).rtruediv(a);
        }
        if (r == null) {
            throw opError("/", a, b);
        }
        return r;
    }

    public static Object floordiv(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y != 0 && !(x == Long.MIN_VALUE && y == -1)) {
                    long q = x / y;
                    if ((x % y != 0) && ((x ^ y) < 0)) {
                        q--;
                    }
                    return Long.valueOf(q);
                }
            }
        }
        Object r = Py.obj(a).floordiv(b);
        if (r == null) {
            r = Py.obj(b).rfloordiv(a);
        }
        if (r == null) {
            throw opError("//", a, b);
        }
        return r;
    }

    public static Object mod(Object a, Object b) {
        if (a instanceof String) {
            return Formatting.percent((String) a, b);
        }
        if (a instanceof PyBytes) {
            return Formatting.percentBytes(((PyBytes) a).value, b);
        }
        if (a instanceof PyByteArray) {
            PyByteArray ba = (PyByteArray) a;
            return new PyByteArray(Formatting.percentBytes(ba.bytes(), b).value);
        }
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y != 0 && y != -1) {
                    long m = x % y;
                    if (m != 0 && ((m ^ y) < 0)) {
                        m += y;
                    }
                    return Long.valueOf(m);
                }
            }
        }
        Object r = Py.obj(a).mod(b);
        if (r == null) {
            r = Py.obj(b).rmod(a);
        }
        if (r == null) {
            throw opError("%", a, b);
        }
        return r;
    }

    /// `x ** y` for two floats the transpiler typed as `double`, before the generated code
    /// checks the result for the cases Python raises on. Generated code calls this rather
    /// than `java.lang.Math.pow`, which CLDC does not declare and the compliance check
    /// therefore rejects in application classes; the runtime may name it, as `pow` below
    /// does, because ParparVM implements it natively (libm). `MathUtil.pow`, the portable
    /// alternative, is a pure-Java series and made `nbody` four times slower.
    public static double powd(double x, double y) {
        return Math.pow(x, y);
    }

    public static Object pow(Object a, Object b) {
        if (a instanceof Double) {
            double x = ((Double) a).doubleValue();
            if (b instanceof Double) {
                double y = ((Double) b).doubleValue();
                if (x > 0 || y == Math.floor(y)) {
                    double r = Math.pow(x, y);
                    if (!Double.isInfinite(r) && !Double.isNaN(r)) {
                        return Double.valueOf(r);
                    }
                }
            } else if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (x != 0 || y >= 0) {
                    double r = Math.pow(x, y);
                    if (!Double.isInfinite(r) && !Double.isNaN(r)) {
                        return Double.valueOf(r);
                    }
                }
            }
        }
        Object r = Py.obj(a).pow(b);
        if (r == null) {
            r = Py.obj(b).rpow(a);
        }
        if (r == null) {
            throw opError("** or pow()", a, b);
        }
        return r;
    }

    public static Object lshift(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y >= 0 && y < 63 && (x << y >> y) == x) {
                    return Long.valueOf(x << y);
                }
            }
        }
        Object r = Py.obj(a).lshift(b);
        if (r == null) {
            throw opError("<<", a, b);
        }
        return r;
    }

    public static Object rshift(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                if (y >= 0) {
                    return Long.valueOf(y > 63 ? (x < 0 ? -1 : 0) : x >> y);
                }
            }
        }
        Object r = Py.obj(a).rshift(b);
        if (r == null) {
            throw opError(">>", a, b);
        }
        return r;
    }

    public static Object and(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return Long.valueOf(x & y);
            }
        }
        Object r = Py.obj(a).and(b);
        if (r == null) {
            r = Py.obj(b).rand(a);
        }
        if (r == null) {
            throw opError("&", a, b);
        }
        return r;
    }

    public static Object or(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return Long.valueOf(x | y);
            }
        }
        Object r = Py.obj(a).or(b);
        if (r == null) {
            r = Py.obj(b).ror(a);
        }
        if (r == null) {
            throw opError("|", a, b);
        }
        return r;
    }

    public static Object xor(Object a, Object b) {
        if (a instanceof Long) {
            long x = ((Long) a).longValue();
            if (b instanceof Long) {
                long y = ((Long) b).longValue();
                return Long.valueOf(x ^ y);
            }
        }
        Object r = Py.obj(a).xor(b);
        if (r == null) {
            r = Py.obj(b).rxor(a);
        }
        if (r == null) {
            throw opError("^", a, b);
        }
        return r;
    }

    /// `a += b`: the in-place method when the type has one, else `a + b`.
    /// Answers `r`; `a` was evaluated first. A lambda the transpiler expands in
    /// place stores its arguments this way, ahead of its body.
    public static Object seq(Object a, Object r) {
        return r;
    }

    public static Object iadd(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).iadd(b) : null;
        return r != null ? r : add(a, b);
    }

    public static Object isub(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__isub__", b) : null;
        return r != null ? r : sub(a, b);
    }

    public static Object imul(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__imul__", b) : null;
        return r != null ? r : mul(a, b);
    }

    public static Object itruediv(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__itruediv__", b) : null;
        return r != null ? r : truediv(a, b);
    }

    public static Object ifloordiv(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__ifloordiv__", b) : null;
        return r != null ? r : floordiv(a, b);
    }

    public static Object imod(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__imod__", b) : null;
        return r != null ? r : mod(a, b);
    }

    public static Object ipow(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__ipow__", b) : null;
        return r != null ? r : pow(a, b);
    }

    public static Object ilshift(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__ilshift__", b) : null;
        return r != null ? r : lshift(a, b);
    }

    public static Object irshift(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__irshift__", b) : null;
        return r != null ? r : rshift(a, b);
    }

    public static Object iand(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__iand__", b) : null;
        return r != null ? r : and(a, b);
    }

    public static Object ior(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__ior__", b) : null;
        return r != null ? r : or(a, b);
    }

    public static Object ixor(Object a, Object b) {
        Object r = a instanceof PyObject ? ((PyObject) a).inplace("__ixor__", b) : null;
        return r != null ? r : xor(a, b);
    }

    public static Object neg(Object a) {
        if (a instanceof Long && ((Long) a).longValue() != Long.MIN_VALUE) {
            return Long.valueOf(-((Long) a).longValue());
        }
        if (a instanceof Double) {
            return Double.valueOf(-((Double) a).doubleValue());
        }
        return Py.obj(a).neg();
    }

    public static Object pos(Object a) {
        return Py.obj(a).pos();
    }

    public static Object invert(Object a) {
        return Py.obj(a).invert();
    }

    /// Bitwise results of two bools stay bool, as in CPython.
    static Object wrapIntResult(PyInt a, PyInt b, long v) {
        if (a instanceof PyBool && b instanceof PyBool) {
            return bool(v != 0);
        }
        return PyInt.of(v);
    }

    // ---- attributes, items, calls ----------------------------------------

    public static Object getattr(Object o, String name) {
        return Py.obj(o).getAttr(name);
    }

    public static void setattr(Object o, String name, Object v) {
        Py.obj(o).setAttr(name, v);
    }

    // ---- lookups that miss without raising -----------------------------------
    //
    // `try: x += obj.attr / d[key]` with one `except AttributeError` /
    // `except KeyError` is lowered by the parser into a probe, a branch and the
    // original try (see Parser.missProbe): the probe answers MISS instead of
    // raising, so the common miss builds no exception and unwinds nothing.

    /// A probe found nothing and ran no code while looking: re-reading is
    /// pure, so [#unmissed] may evaluate the original expression again.
    public static final Object MISS = new Object();

    /// A probe that caught the error it stands for, raised by code that ran
    /// (a `__getitem__`, a property): that exception is rethrown rather than
    /// evaluating the code a second time.
    static final class Miss {
        final PyException error;

        Miss(PyException error) {
            this.error = error;
        }
    }

    /// `d[key]` for the probe: [#MISS] when an exact dict lacks the key, a
    /// [Miss] for a KeyError raised anywhere else.
    public static Object getitemOrMiss(Object o, Object key) {
        if (o instanceof PyDict && o.getClass() == PyDict.class) {
            Object v = ((PyDict) o).getOrNull(key);
            return v == null ? MISS : v;
        }
        try {
            return getitem(o, key);
        } catch (PyException e) {
            if (e.matches(KEY_ERROR)) {
                return new Miss(e);
            }
            throw e;
        }
    }

    /// Whether the probe missed AND the handler names the builtin it was
    /// lowered for. A module that rebinds `KeyError` takes the original try,
    /// where [#unmissed] raises the real error for its handler to match.
    public static boolean isMiss(Object m, Object handlerType, Object builtin) {
        return (m == MISS || m instanceof Miss) && handlerType == builtin; //NOPMD CompareObjectsWithEquals - identity is meant
    }

    /// The probed value, or the error it stands for: a [Miss] rethrows its
    /// exception; [#MISS] answers null and the caller re-reads.
    public static Object unmissed(Object m) {
        if (m instanceof Miss) {
            throw ((Miss) m).error;
        }
        return m == MISS ? null : m; //NOPMD CompareObjectsWithEquals - identity is meant
    }

    /// `getattr(obj, name, default)` over a probe.
    public static Object orDefault(Object m, Object dflt) {
        return m == MISS || m instanceof Miss ? dflt : m; //NOPMD CompareObjectsWithEquals - identity is meant
    }

    /// `o["k"]` for a str literal key: an exact dict is probed directly by
    /// the str's cached hash, without the sequence checks of [#getitem] or
    /// its virtual `getItem`. A miss, a dict subclass and anything else take
    /// the general path, so `__missing__` and `__getitem__` still apply.
    public static Object getitemS(Object o, String key) {
        if (o instanceof PyDict) {
            PyDict d = (PyDict) o;
            if (d.type() == DICT_TYPE) { //NOPMD CompareObjectsWithEquals - identity is meant
                Object v = d.getStrHashed(key, key.hashCode());
                if (v != null) {
                    return v;
                }
            }
        }
        return getitem(o, key);
    }

    public static Object getitem(Object o, Object key) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            if (key instanceof Long) {
                long i = ((Long) key).longValue();
                if (i >= 0 && i < l.size) {
                    int[] li = l.ints;
                    if (li != null) {
                        return Long.valueOf(li[(int) i]);
                    }
                    if (l.floats == null && l.bools == null) {
                        return l.items[(int) i];
                    }
                }
            }
            return l.getItem(key);
        }
        if (o instanceof String && key instanceof Long) {
            // s[i] without the PyStr view Py.obj makes (an allocation per
            // character a tokenizer reads).
            String str = (String) o;
            long i = ((Long) key).longValue();
            int len = str.length();
            if (i >= 0 && i < len && PyStr.surrogates(str) == 0) {
                return Typed.ch(str.charAt((int) i));
            }
        }
        return Py.obj(o).getItem(key);
    }

    // `f(...)` as a raw double when `f` can answer one without running its
    // body (PyFunction.PureD1..4); NaN means "make the ordinary call".

    /// callD for int arguments held unboxed.
    public static double callDL(Object f, long a) {
        return f instanceof PyFunction ? ((PyFunction) f).callL1(a) : Double.NaN;
    }

    public static double callDL(Object f, long a, long b) {
        return f instanceof PyFunction ? ((PyFunction) f).callL2(a, b) : Double.NaN;
    }

    public static double callD(Object f, Object a) {
        return f instanceof PyFunction ? ((PyFunction) f).callD1(a) : Double.NaN;
    }

    public static double callD(Object f, Object a, Object b) {
        return f instanceof PyFunction ? ((PyFunction) f).callD2(a, b) : Double.NaN;
    }

    public static double callD(Object f, Object a, Object b, Object c) {
        return f instanceof PyFunction ? ((PyFunction) f).callD3(a, b, c) : Double.NaN;
    }

    public static double callD(Object f, Object a, Object b, Object c, Object d) {
        return f instanceof PyFunction ? ((PyFunction) f).callD4(a, b, c, d) : Double.NaN;
    }

    private static boolean isSequence(Object o) {
        return o instanceof String || o instanceof PyList || o instanceof PyTuple || o instanceof PyBytes
                || o instanceof PyByteArray;
    }

    /// `o[i]` for an index known when the code was generated.
    public static Object getitem(Object o, long i) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            if (i >= 0 && i < l.size) {
                return l.get((int) i);
            }
        } else if (o instanceof PyTuple) {
            PyTuple t = (PyTuple) o;
            if (i >= 0 && i < t.size()) {
                return t.get((int) i);
            }
        }
        return Py.obj(o).getItem(Long.valueOf(i));
    }

    static String[] argv = {""};

    /// What `sys.argv` holds: the program name, then the arguments a
    /// launcher passes. Must be called before `sys` is first imported.
    public static void setArgv(String program, String[] args) {
        String[] a = new String[args.length + 1];
        a[0] = program;
        System.arraycopy(args, 0, a, 1, args.length);
        argv = a;
    }

    /// `o[a:b:c]`, with NONE for a missing part.
    public static Object getslice(Object o, Object a, Object b, Object c) {
        if (o instanceof String && c == NONE && (a instanceof Long || a == NONE) //NOPMD CompareObjectsWithEquals - identity is meant
                && (b instanceof Long || b == NONE)) { //NOPMD CompareObjectsWithEquals - identity is meant
            // s[a:b] of int bounds on a string without surrogate pairs, where a
            // code point is a char: clamped as CPython clamps, and no PySlice.
            String s = (String) o;
            int n = s.length();
            if (PyStr.surrogates(s) == 0) {
                int lo = a == NONE ? 0 : clampSlice(((Long) a).longValue(), n); //NOPMD CompareObjectsWithEquals - identity is meant
                int hi = b == NONE ? n : clampSlice(((Long) b).longValue(), n); //NOPMD CompareObjectsWithEquals - identity is meant
                return hi <= lo ? "" : lo == 0 && hi == n ? s : s.substring(lo, hi);
            }
        }
        if (o instanceof PyList) {
            return ((PyList) o).getSlice(a, b, c);
        }
        if (o instanceof PyBytes && c == NONE //NOPMD CompareObjectsWithEquals - identity is meant
                && (a instanceof Long || a == NONE) && (b instanceof Long || b == NONE)) { //NOPMD CompareObjectsWithEquals - identity is meant
            // b[a:b] of int bounds: one block copy, without a PySlice or its index array.
            byte[] v = ((PyBytes) o).value;
            int n = v.length;
            int lo = a == NONE ? 0 : clampSlice(((Long) a).longValue(), n); //NOPMD CompareObjectsWithEquals - identity is meant
            int hi = b == NONE ? n : clampSlice(((Long) b).longValue(), n); //NOPMD CompareObjectsWithEquals - identity is meant
            if (lo == 0 && hi == n) {
                return o; // bytes are immutable: CPython hands back the same object
            }
            return PyBytes.range(v, lo, hi);
        }
        return Py.obj(o).getItem(new PySlice(a, b, c));
    }

    /// The transpiler's lowering of `"lit %s" % (a,)`; see `Formatting.pct`.
    /// One `%s`, `%d` or `%i` conversion of `v`, for the transpiler's
    /// concatenation of a literal format whose values are mostly typed.
    public static String pconv(char c, Object v) {
        return Formatting.conv1(c, v);
    }

    public static String pct(String[] lits, String convs, Object a) {
        return Formatting.pct(lits, convs, a);
    }

    public static String pct(String[] lits, String convs, Object a, Object b) {
        return Formatting.pct(lits, convs, a, b);
    }

    public static String pct(String[] lits, String convs, Object a, Object b, Object c) {
        return Formatting.pct(lits, convs, a, b, c);
    }

    public static String pct(String[] lits, String convs, Object a, Object b, Object c, Object d) {
        return Formatting.pct(lits, convs, a, b, c, d);
    }

    static int clampSlice(long v, int n) {
        if (v < 0) {
            v += n;
            return v < 0 ? 0 : (int) v;
        }
        return v > n ? n : (int) v;
    }

    /// `o[a:b:c]` for a local whose previous list `old` nothing else can
    /// see any more: a list slice is copied into `old` rather than a new
    /// list. Anything else is an ordinary [#getslice(Object, Object, Object, Object)].
    public static Object recycleSlice(Object old, Object o, Object a, Object b, Object c) {
        if (o instanceof PyList) {
            if (old instanceof PyList && ((PyList) old).owned && old != o) { //NOPMD CompareObjectsWithEquals - identity is meant
                return ((PyList) o).sliceInto((PyList) old, a, b, c);
            }
            PyList r = ((PyList) o).getSlice(a, b, c);
            r.owned = true;
            return r;
        }
        return getslice(o, a, b, c);
    }

    /// `[]` for a local whose previous list `old` nothing else can see any
    /// more: that list is emptied and handed back, keeping its array.
    public static PyList recycleList(Object old) {
        if (old instanceof PyList && ((PyList) old).owned) {
            PyList l = (PyList) old;
            l.reset();
            return l;
        }
        PyList l = new PyList();
        l.owned = true;
        return l;
    }

    /// The iterator of `for w in s.split():`. A str is split lazily
    /// (TypeMethods.Words); anything else has its `split` called as written.
    public static PyObject splitWords(Object s) {
        if (s instanceof String) {
            return new TypeMethods.Words((String) s);
        }
        return iter(callMethod(s, "split"));
    }

    /// The iterator of `for x in s.split(sep):`, lazy for a str split on a
    /// non-empty str; anything else has its `split` called as written.
    public static PyObject splitOn(Object s, Object sep) {
        if (s instanceof String && sep instanceof String && ((String) sep).length() > 0) {
            return new TypeMethods.Pieces((String) s, (String) sep);
        }
        return iter(callMethod(s, "split", sep));
    }

    /// The position `i` names in a list or tuple of `n` items, or -1 when
    /// `i` is not an int in range.
    private static int floatIndex(Object i, int n) {
        if (!(i instanceof Long)) {
            return -1;
        }
        long k = ((Long) i).longValue();
        if (k < 0) {
            k += n;
        }
        return k < 0 || k >= n ? -1 : (int) k;
    }

    /// Whether `o[i]` is a float of a list or tuple, readable through
    /// [#floatAt(Object, Object)]. Never runs user code, so a generated
    /// float region can test through it and still give up without side
    /// effects.
    public static boolean isFloatAt(Object o, Object i) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            int k = floatIndex(i, l.size);
            return k >= 0 && l.isFloatAt(k);
        }
        if (o instanceof PyTuple) {
            Object[] items = ((PyTuple) o).arr();
            int k = floatIndex(i, items.length);
            return k >= 0 && items[k] instanceof Double;
        }
        return false;
    }

    /// `o[i]` unboxed, once [#isFloatAt(Object, Object)] said it is a float.
    public static double floatAt(Object o, Object i) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            return l.floatAt(floatIndex(i, l.size));
        }
        Object[] items = ((PyTuple) o).arr();
        return ((Double) items[floatIndex(i, items.length)]).doubleValue();
    }

    /// `o[i]` unboxed when it is a float of a list or tuple, else NaN: the
    /// generated region then leaves for the general path, which also
    /// handles an item that really is NaN. One call where isFloatAt and
    /// floatAt took two.
    public static double floatItem(Object o, Object i) {
        if (!(i instanceof Long)) {
            return Double.NaN;
        }
        return floatItem(o, ((Long) i).longValue());
    }

    /// floatItem for an index the region holds unboxed. The common case, an
    /// unboxed list read in range, is all this method does, so that the C
    /// compiler can inline it into the region; everything else is
    /// floatItemSlow.
    private static final double[] NO_FLOATS = new double[0];

    /// The unboxed items of a list that holds only floats, which a loop
    /// that cannot grow or retype the list reads directly; an empty array
    /// for anything else.
    public static double[] floatArray(Object o) {
        double[] f = o instanceof PyList ? ((PyList) o).floats : null;
        return f != null ? f : NO_FLOATS;
    }

    /// How many items [#floatArray] holds: the list's length, or 0 when the
    /// list is not all floats, so every index then misses and the reader
    /// takes its general path.
    public static int floatCount(Object o) {
        return o instanceof PyList && ((PyList) o).floats != null ? ((PyList) o).size : 0;
    }

    public static double floatItem(Object o, long k) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            double[] f = l.floats;
            if (f != null && k >= 0 && k < l.size) {
                return f[(int) k];
            }
        }
        return floatItemSlow(o, k);
    }

    private static double floatItemSlow(Object o, long k) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            int n = l.size;
            if (k < 0) {
                k += n;
            }
            if (k < 0 || k >= n) {
                return Double.NaN;
            }
            double[] f = l.floats;
            if (f != null) {
                return f[(int) k];
            }
            if (l.ints != null || l.bools != null) {
                return Double.NaN;
            }
            Object v = l.items[(int) k];
            return v instanceof Double ? ((Double) v).doubleValue() : Double.NaN;
        }
        if (o instanceof PyTuple) {
            PyTuple t = (PyTuple) o;
            if (k < 0) {
                k += t.size();
            }
            if (k < 0 || k >= t.size()) {
                return Double.NaN;
            }
            Object v = t.get((int) k);
            return v instanceof Double ? ((Double) v).doubleValue() : Double.NaN;
        }
        return Double.NaN;
    }

    /// setFloat for an index the region holds unboxed.
    public static void setFloat(Object o, long k, double v) {
        // Only the unboxed in-range store here, so it inlines into the region.
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            double[] f = l.floats;
            if (f != null && k >= 0 && k < l.size) {
                f[(int) k] = v;
                return;
            }
        }
        setFloatSlow(o, k, v);
    }

    private static void setFloatSlow(Object o, long k, double v) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            long i = k < 0 ? k + l.size : k;
            if (i >= 0 && i < l.size) {
                l.setFloat((int) i, v);
                return;
            }
        }
        setitem(o, Long.valueOf(k), Double.valueOf(v));
    }

    /// `o[i] = v` for a float a region computed: an unboxed list stores it
    /// unboxed, anything else as `setitem` would.
    public static void setFloat(Object o, Object i, double v) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            int k = floatIndex(i, l.size);
            if (k >= 0) {
                l.setFloat(k, v);
                return;
            }
        }
        setitem(o, i, Double.valueOf(v));
    }

    /// Whether `f(start, stop, step)` is the builtin `range` over ints a
    /// generated loop can count itself. The bounds stay well inside a long,
    /// so stepping past the end can never wrap around.
    public static boolean isIntRange(Object f, Object start, Object stop, Object step) {
        if (f != RANGE_TYPE || !(start instanceof Long) || !(stop instanceof Long) || !(step instanceof Long)) {
            return false;
        }
        long a = ((Long) start).longValue();
        long b = ((Long) stop).longValue();
        long c = ((Long) step).longValue();
        long lim = 1L << 61;
        return c != 0 && a > -lim && a < lim && b > -lim && b < lim && c > -lim && c < lim;
    }

    /// `o[a:b:c] = v[d:e:f]`, the source first as Python evaluates it. Two
    /// lists copy directly, without the intermediate list.
    public static void setsliceFrom(Object v, Object d, Object e, Object f, Object o, Object a, Object b, Object c) {
        if (v instanceof PyList && o instanceof PyList) {
            ((PyList) o).setSliceFrom(a, b, c, (PyList) v, d, e, f);
            return;
        }
        Object src = getslice(v, d, e, f);
        setslice(o, a, b, c, src);
    }

    /// `o[a:b:c] = v`, with NONE for a missing part.
    public static void setslice(Object o, Object a, Object b, Object c, Object v) {
        if (o instanceof PyList) {
            ((PyList) o).setSlice(a, b, c, v);
            return;
        }
        Py.obj(o).setItem(new PySlice(a, b, c), v);
    }

    public static void setitem(Object o, Object key, Object v) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            if (key instanceof Long) {
                long i = ((Long) key).longValue();
                if (i >= 0 && i < l.size) {
                    int[] li = l.ints;
                    if (li != null) {
                        if (v instanceof Long && PyList.fits(((Long) v).longValue())) {
                            li[(int) i] = (int) ((Long) v).longValue();
                            return;
                        }
                    } else if (l.floats == null && l.bools == null) {
                        l.items[(int) i] = v;
                        return;
                    }
                }
            }
            l.setItem(key, v);
            return;
        }
        Py.obj(o).setItem(key, v);
    }

    /// One-argument call; `len(x)` skips the argument array and the builtin.
    public static Object call(Object f, Object a) {
        if (f instanceof PyFunction) {
            // A Python function straight into its body: no view, no
            // virtual call1.
            PyFunction pf = (PyFunction) f;
            if (pf.arity == 1) {
                PyFunction.Body1 b = (PyFunction.Body1) pf.entry;
                return b.run(a);
            }
        }
        if (f == Builtins.LEN) { //NOPMD CompareObjectsWithEquals - identity is meant
            return Long.valueOf(len(a));
        }
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call1(a);
    }

    public static Object call(Object f) {
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call0();
    }

    public static Object call(Object f, Object a, Object b) {
        if (f instanceof PyFunction) {
            PyFunction pf = (PyFunction) f;
            if (pf.arity == 2) {
                PyFunction.Body2 g = (PyFunction.Body2) pf.entry;
                return g.run(a, b);
            }
        }
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call2(a, b);
    }

    public static Object call(Object f, Object a, Object b, Object c) {
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call3(a, b, c);
    }

    public static Object call(Object f, Object a, Object b, Object c, Object d) {
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call4(a, b, c, d);
    }

    public static Object call(Object f, Object a, Object b, Object c, Object d, Object e) {
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call5(a, b, c, d, e);
    }

    public static Object call(Object f, Object a, Object b, Object c, Object d, Object e, Object g) {
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call6(a, b, c, d, e, g);
    }

    public static Object call(Object fn, Object x0, Object x1, Object x2, Object x3, Object x4, Object x5, Object x6) {
        return Py.obj(fn).call7(x0, x1, x2, x3, x4, x5, x6);
    }

    public static Object call(Object fn, Object x0, Object x1, Object x2, Object x3, Object x4, Object x5, Object x6, Object x7) {
        return Py.obj(fn).call8(x0, x1, x2, x3, x4, x5, x6, x7);
    }

    public static Object call(Object fn, Object x0, Object x1, Object x2, Object x3, Object x4, Object x5, Object x6, Object x7, Object x8) {
        return Py.obj(fn).call9(x0, x1, x2, x3, x4, x5, x6, x7, x8);
    }

    public static Object call(Object fn, Object x0, Object x1, Object x2, Object x3, Object x4, Object x5, Object x6, Object x7, Object x8, Object x9) {
        return Py.obj(fn).call10(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9);
    }

    public static Object call(Object fn, Object x0, Object x1, Object x2, Object x3, Object x4, Object x5, Object x6, Object x7, Object x8, Object x9, Object x10) {
        return Py.obj(fn).call11(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9, x10);
    }

    public static Object call(Object fn, Object x0, Object x1, Object x2, Object x3, Object x4, Object x5, Object x6, Object x7, Object x8, Object x9, Object x10, Object x11) {
        return Py.obj(fn).call12(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9, x10, x11);
    }

    public static Object call(Object fn, Object x0, Object x1, Object x2, Object x3, Object x4, Object x5, Object x6, Object x7, Object x8, Object x9, Object x10, Object x11, Object x12) {
        return Py.obj(fn).call13(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9, x10, x11, x12);
    }

    public static Object call(Object fn, Object x0, Object x1, Object x2, Object x3, Object x4, Object x5, Object x6, Object x7, Object x8, Object x9, Object x10, Object x11, Object x12, Object x13) {
        return Py.obj(fn).call14(x0, x1, x2, x3, x4, x5, x6, x7, x8, x9, x10, x11, x12, x13);
    }

    public static Object call(Object f, Object... args) {
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call(args, NO_KW);
    }

    /// [#callKw] of a fixed arity: no argument array at the call site.
    public static Object callKwF(Object fn, String[] kwNames, Object a) {
        return Py.obj(fn).callKwF(kwNames, a);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b) {
        return Py.obj(fn).callKwF(kwNames, a, b);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c) {
        return Py.obj(fn).callKwF(kwNames, a, b, c);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f, g);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f, g, h);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f, g, h, i);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f, g, h, i, j);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f, g, h, i, j, k);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f, g, h, i, j, k, l);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l, Object m) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f, g, h, i, j, k, l, m);
    }

    public static Object callKwF(Object fn, String[] kwNames, Object a, Object b, Object c, Object d, Object e, Object f, Object g, Object h, Object i, Object j, Object k, Object l, Object m, Object n) {
        return Py.obj(fn).callKwF(kwNames, a, b, c, d, e, f, g, h, i, j, k, l, m, n);
    }

    public static Object callKw(Object f, Object[] args, String[] kwNames) {
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call(args, kwNames);
    }

    /// `obj.name(args)`, without materialising the bound method when `name`
    /// is a plain function on the class.
    public static Object callMethod(Object o, String name, Object... args) {
        if (o instanceof PyInstance) {
            PyInstance inst = (PyInstance) o;
            if (inst.own(name) == null) {
                Object m = inst.cls.lookup(name);
                if (m instanceof PyFunction) {
                    return ((PyFunction) m).call(prepend(o, args), NO_KW);
                }
            }
        } else if (!(o instanceof PyType) && !(o instanceof PyModule) && !(o instanceof PySuper)) {
            // A super proxy reports object as its type; its attributes come
            // from the MRO after the class it was made for, never from there.
            Object m = Py.typeOf(o).lookup(name);
            if (m instanceof PyBuiltin) {
                return ((PyBuiltin) m).call(prepend(o, args), NO_KW);
            }
        }
        return Py.obj(Py.obj(o).getAttr(name)).call(args, NO_KW);
    }

    /// A call whose arguments contain `*seq` or `**map` unpacking. `parts`
    /// lists each argument; `kinds` says 0 = plain, 1 = star, 2 = double star,
    /// 3 = keyword (name in `names` at the same index).
    public static Object callSpread(Object f, Object[] parts, int[] kinds, String[] names) {
        // `f(*args, **kwargs)` forwarding a tuple and an empty dict, the
        // usual shape of a wrapper (pdfplumber's render_char over super()):
        // the arguments go straight into a fixed-arity call, with nothing
        // gathered into lists or arrays on the way.
        int npos = spreadCount(parts, kinds);
        if (npos >= 0 && npos <= 14) {
            PyObject fo = Py.obj(f);
            switch (npos) {
                case 0:
                    return fo.call0();
                case 1:
                    return fo.call1(spreadAt(parts, kinds, 0));
                case 2:
                    return fo.call2(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1));
                case 3:
                    return fo.call3(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2));
                case 4:
                    return fo.call4(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3));
                case 5:
                    return fo.call5(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4));
                case 6:
                    return fo.call6(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5));
                case 7:
                    return fo.call7(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5), spreadAt(parts, kinds, 6));
                case 8:
                    return fo.call8(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5), spreadAt(parts, kinds, 6), spreadAt(parts, kinds, 7));
                case 9:
                    return fo.call9(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5), spreadAt(parts, kinds, 6), spreadAt(parts, kinds, 7), spreadAt(parts, kinds, 8));
                case 10:
                    return fo.call10(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5), spreadAt(parts, kinds, 6), spreadAt(parts, kinds, 7), spreadAt(parts, kinds, 8), spreadAt(parts, kinds, 9));
                case 11:
                    return fo.call11(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5), spreadAt(parts, kinds, 6), spreadAt(parts, kinds, 7), spreadAt(parts, kinds, 8), spreadAt(parts, kinds, 9), spreadAt(parts, kinds, 10));
                case 12:
                    return fo.call12(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5), spreadAt(parts, kinds, 6), spreadAt(parts, kinds, 7), spreadAt(parts, kinds, 8), spreadAt(parts, kinds, 9), spreadAt(parts, kinds, 10), spreadAt(parts, kinds, 11));
                case 13:
                    return fo.call13(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5), spreadAt(parts, kinds, 6), spreadAt(parts, kinds, 7), spreadAt(parts, kinds, 8), spreadAt(parts, kinds, 9), spreadAt(parts, kinds, 10), spreadAt(parts, kinds, 11), spreadAt(parts, kinds, 12));
                case 14:
                    return fo.call14(spreadAt(parts, kinds, 0), spreadAt(parts, kinds, 1), spreadAt(parts, kinds, 2), spreadAt(parts, kinds, 3), spreadAt(parts, kinds, 4), spreadAt(parts, kinds, 5), spreadAt(parts, kinds, 6), spreadAt(parts, kinds, 7), spreadAt(parts, kinds, 8), spreadAt(parts, kinds, 9), spreadAt(parts, kinds, 10), spreadAt(parts, kinds, 11), spreadAt(parts, kinds, 12), spreadAt(parts, kinds, 13));
                default:
                    break;
            }
        }
        return callSpreadGeneral(f, parts, kinds, names);
    }

    /// The positional count of a call whose parts are plain values, tuples
    /// and lists spread with `*`, and empty plain dicts spread with `**`;
    /// -1 for any other call.
    private static int spreadCount(Object[] parts, int[] kinds) {
        int n = 0;
        for (int i = 0; i < parts.length; i++) {
            Object p = parts[i];
            switch (kinds[i]) {
                case 0:
                    n++;
                    break;
                case 1:
                    if (p instanceof PyTuple) {
                        n += ((PyTuple) p).size();
                    } else if (p != null && p.getClass() == PyList.class) {
                        n += ((PyList) p).size;
                    } else {
                        return -1;
                    }
                    break;
                case 2:
                    if (p == null || p.getClass() != PyDict.class || ((PyDict) p).size != 0) {
                        return -1;
                    }
                    break;
                default:
                    return -1;
            }
        }
        return n;
    }

    /// Positional argument `j` of a call [#spreadCount] accepted.
    private static Object spreadAt(Object[] parts, int[] kinds, int j) {
        for (int i = 0; i < parts.length; i++) {
            Object p = parts[i];
            if (kinds[i] == 0) {
                if (j == 0) {
                    return p;
                }
                j--;
            } else if (kinds[i] == 1) {
                int n = p instanceof PyTuple ? ((PyTuple) p).size() : ((PyList) p).size;
                if (j < n) {
                    return p instanceof PyTuple ? ((PyTuple) p).get(j) : ((PyList) p).get(j);
                }
                j -= n;
            }
        }
        throw new IllegalStateException();
    }

    private static Object callSpreadGeneral(Object f, Object[] parts, int[] kinds, String[] names) {
        List<Object> pos = new ArrayList<Object>();
        List<String> kwn = new ArrayList<String>();
        List<Object> kwv = new ArrayList<Object>();
        for (int i = 0; i < parts.length; i++) {
            switch (kinds[i]) {
                case 0:
                    pos.add(parts[i]);
                    break;
                case 1: {
                    Object it = Py.iter(parts[i]);
                    for (Object v = Py.next(it); v != null; v = Py.next(it)) {
                        pos.add(v);
                    }
                    break;
                }
                case 2: {
                    Object m = parts[i];
                    Object[] keys = m instanceof PyDict ? ((PyDict) m).keyArray()
                            : toArray(Py.obj(Py.obj(m).getAttr("keys")).call(NO_ARGS, NO_KW));
                    for (Object key : keys) {
                        if (!(key instanceof String)) {
                            throw typeError("keywords must be strings");
                        }
                        String kn = ((String) key);
                        if (kwn.contains(kn)) {
                            throw typeError("got multiple values for keyword argument '" + kn + "'");
                        }
                        kwn.add(kn);
                        kwv.add(Py.obj(m).getItem(key));
                    }
                    break;
                }
                default:
                    kwn.add(names[i]);
                    kwv.add(parts[i]);
                    break;
            }
        }
        Object[] args = new Object[pos.size() + kwv.size()];
        for (int i = 0; i < pos.size(); i++) {
            args[i] = pos.get(i);
        }
        for (int i = 0; i < kwv.size(); i++) {
            args[pos.size() + i] = kwv.get(i);
        }
        return (f instanceof PyObject ? (PyObject) f : Py.obj(f)).call(args, kwn.toArray(new String[kwn.size()]));
    }

    public static Object[] prepend(Object first, Object[] rest) {
        Object[] r = new Object[rest.length + 1];
        r[0] = first;
        System.arraycopy(rest, 0, r, 1, rest.length);
        return r;
    }

    /// An integer index; `__index__` for other types.
    public static long index(Object o) {
        if (o instanceof Long) {
            return ((Long) o).longValue();
        }
        if (Py.isInt(o)) {
            return Py.asLong(o);
        }
        if (o instanceof PyInstance) {
            return Py.asLong(o);
        }
        throw typeError("indices must be integers or slices, not " + Py.typeOf(o).name);
    }

    /// The index in `seq[key]`. An int no `long` holds is past either end of
    /// any sequence, and is an IndexError as every other such index is.
    public static long subscript(Object key) {
        if (key instanceof Long) {
            return ((Long) key).longValue();
        }
        if (key instanceof PyInt && ((PyInt) key).big != null) {
            throw indexError("cannot fit 'int' into an index-sized integer");
        }
        return index(key);
    }

    /// No names: the parameter table of a function that takes none.
    public static final String[] NO_NAMES = new String[0];

    /// The names in `joined`, one a line: how generated code writes a table
    /// of names down as one constant.
    public static String[] names(String joined) {
        int n = 1;
        for (int i = 0; i < joined.length(); i++) {
            if (joined.charAt(i) == '\n') {
                n++;
            }
        }
        String[] out = new String[n];
        int at = 0;
        for (int i = 0; i < n; i++) {
            int end = joined.indexOf('\n', at);
            if (end < 0) {
                end = joined.length();
            }
            // Interned, as the literals they stand for were: names are
            // compared by identity before they are compared by value.
            out[i] = joined.substring(at, end).intern();
            at = end + 1;
        }
        return out;
    }

    // ---- iteration -------------------------------------------------------

    public static PyObject iter(Object o) {
        Object r = obj(o).iter();
        if (r instanceof PyObject) {
            return (PyObject) r;
        }
        throw typeError("iter() returned non-iterator of type '" + typeOf(r).name + "'");
    }

    /// `next(it)`, where `f` is what the name `next` holds where it is
    /// called: the builtin goes straight to the iterator.
    public static Object nextB(Object f, Object it) {
        if (f == Builtins.NEXT && it instanceof PyObject) { //NOPMD CompareObjectsWithEquals - identity is meant
            Object v = ((PyObject) it).next();
            if (v == null) {
                throw Builtins.exhausted(it);
            }
            return v;
        }
        return call(f, it);
    }

    /// `next(it, default)`.
    public static Object nextB(Object f, Object it, Object dflt) {
        if (f == Builtins.NEXT && it instanceof PyObject) { //NOPMD CompareObjectsWithEquals - identity is meant
            Object v = ((PyObject) it).next();
            return v != null ? v : dflt;
        }
        return call(f, it, dflt);
    }

    /// The next item of iterator `it`, or null when it is exhausted.
    public static Object next(Object it) {
        return ((PyObject) it).next();
    }

    /// Materialises any iterable.
    public static Object[] toArray(Object o) {
        if (o instanceof PyTuple) {
            return ((PyTuple) o).arr();
        }
        if (o instanceof PyList) {
            return ((PyList) o).toArray();
        }
        PyList l = new PyList();
        l.extend(o);
        return l.toArray();
    }

    /// `a, b = value`: exactly `n` items or `ValueError`.
    /// [#unpack] for generated code, answering an empty array when `o` is
    /// a fixed-size tuple of exactly `n` items (n is at least one): the
    /// caller then reads them from the tuple, and no array is made for it.
    public static Object[] unpackT(Object o, int n) {
        if (o instanceof PyTuple && ((PyTuple) o).elems == null && ((PyTuple) o).size() == n) {
            return NO_ARGS;
        }
        return unpack(o, n);
    }

    /// [#unpackNames] answering an empty array as [#unpackT] does.
    public static Object[] unpackNamesT(Object o, int n) {
        if (o instanceof PyTuple && ((PyTuple) o).elems == null && ((PyTuple) o).size() == n) {
            return NO_ARGS;
        }
        return unpackNames(o, n);
    }

    public static Object[] unpack(Object o, int n) {
        if (o instanceof PyTuple) {
            Object[] items = ((PyTuple) o).arr();
            if (items.length == n) {
                return items;
            }
            throw unpackError(items.length, n);
        }
        Object it = Py.iter(o);
        Object[] r = new Object[n];
        for (int i = 0; i < n; i++) {
            Object v = Py.next(it);
            if (v == null) {
                throw valueError("not enough values to unpack (expected " + n + ", got " + i + ")");
            }
            r[i] = v;
        }
        if (Py.next(it) != null) {
            throw valueError("too many values to unpack (expected " + n + ")");
        }
        return r;
    }

    /// [#unpack(Object, int)] for a target made of plain names: storing to
    /// those cannot change a list being unpacked, so its own array is read
    /// in place instead of being copied. The caller only reads the result.
    public static Object[] unpackNames(Object o, int n) {
        if (o instanceof PyList) {
            PyList l = (PyList) o;
            if (l.size == n) {
                return l.floats != null || l.ints != null || l.bools != null ? l.toArray() : l.items;
            }
            throw unpackError(l.size, n);
        }
        if (o instanceof PyTuple) {
            // A tuple never changes, and the generated code only reads the
            // array it gets back, at once: its own items need no copy.
            Object[] items = ((PyTuple) o).arr();
            if (items.length == n) {
                return items;
            }
        }
        if (o instanceof ItemWalk && n == 2) {
            // Read at once, like a tuple's items (see ItemWalk).
            return ((ItemWalk) o).current;
        }
        return unpack(o, n);
    }

    /// `a, *b, c = value`: `before` items, a list, then `after` items.
    public static Object[] unpackStar(Object o, int before, int after) {
        Object[] all = toArray(o);
        if (all.length < before + after) {
            throw valueError("not enough values to unpack (expected at least " + (before + after)
                    + ", got " + all.length + ")");
        }
        Object[] r = new Object[before + 1 + after];
        System.arraycopy(all, 0, r, 0, before);
        Object[] mid = new Object[all.length - before - after];
        System.arraycopy(all, before, mid, 0, mid.length);
        r[before] = new PyList(mid);
        System.arraycopy(all, all.length - after, r, before + 1, after);
        return r;
    }

    private static PyException unpackError(int got, int n) {
        if (got < n) {
            return valueError("not enough values to unpack (expected " + n + ", got " + got + ")");
        }
        return valueError("too many values to unpack (expected " + n + ")");
    }

    // ---- literals --------------------------------------------------------

    /// `[]`, without the empty varargs array.
    public static PyList list() {
        return new PyList();
    }

    public static PyList list(Object... items) {
        return PyList.of(items);
    }

    public static PyTuple tuple(Object... items) {
        return PyTuple.of(items);
    }

    // `(a, b)` to `(a, ..., f)`: one object each, its items in fields. A
    // tuple of one keeps the varargs form, whose single Object[] argument
    // would otherwise bind here.

    public static PyTuple tuple(Object a, Object b) {
        return new PyTuple.T2(a, b);
    }

    public static PyTuple tuple(Object a, Object b, Object c) {
        return new PyTuple.T3(a, b, c);
    }

    public static PyTuple tuple(Object a, Object b, Object c, Object d) {
        return new PyTuple.T4(a, b, c, d);
    }

    public static PyTuple tuple(Object a, Object b, Object c, Object d, Object e) {
        return new PyTuple.T5(a, b, c, d, e);
    }

    public static PyTuple tuple(Object a, Object b, Object c, Object d, Object e, Object f) {
        return new PyTuple.T6(a, b, c, d, e, f);
    }

    /// `{}`, without the empty varargs array or a sized table.
    public static PyDict dict() {
        return new PyDict();
    }

    /// `{k0: v0, k1: v1, ...}` from alternating keys and values.
    public static PyDict dict(Object... kv) {
        PyDict d = new PyDict(kv.length / 2);
        for (int i = 0; i < kv.length; i += 2) {
            d.setItem(kv[i], kv[i + 1]);
        }
        return d;
    }

    public static PySet set(Object... items) {
        PySet s = new PySet();
        for (Object item : items) {
            s.addItem(item);
        }
        return s;
    }

    public static PySlice slice(Object a, Object b, Object c) {
        return new PySlice(a, b, c);
    }

    // ---- strings ---------------------------------------------------------

    public static String strOf(Object o) {
        return Py.toStr(o);
    }

    /// The string a `__str__`/`__repr__` override returned, type checked.
    static String strValue(Object r, String method) {
        if (!(r instanceof String)) {
            throw typeError(method + " returned non-string (type " + Py.typeOf(r).name + ")");
        }
        return ((String) r);
    }

    /// `format(value, spec)`, the engine of f-strings.
    public static Object format(Object v, String spec) {
        return str(Formatting.format(v, spec));
    }

    /// One formatted piece of an f-string, as the Java string the generated
    /// builder appends: a str under the empty spec is itself (str.__format__
    /// with no spec is the identity, and an exact str cannot override it).
    public static String fmt(Object v, String spec) {
        if (v instanceof String && spec.length() == 0) {
            return (String) v;
        }
        return Formatting.format(v, spec);
    }

    /// Joins the pieces of an f-string.
    public static String concat(Object... parts) {
        StringBuilder sb = new StringBuilder();
        for (Object e : parts) {
            Object part = e;
            sb.append(part instanceof String ? ((String) part) : strOf(part));
        }
        return sb.toString();
    }

    static String joinRepr(String open, Object[] items, int n, String close) {
        StringBuilder sb = new StringBuilder(open);
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(Py.toRepr(items[i]));
        }
        return sb.append(close).toString();
    }

    private static final List<Object> REPR_STACK = new ArrayList<Object>();

    /// Recursion guard for containers that contain themselves.
    static boolean enterRepr(Object o) {
        for (int i = 0; i < REPR_STACK.size(); i++) { //NOPMD ForLoopCanBeForeach - indexed: a for-each allocates an iterator
            if (REPR_STACK.get(i) == o) { //NOPMD CompareObjectsWithEquals - identity is meant
                return true;
            }
        }
        REPR_STACK.add(o);
        return false;
    }

    static void exitRepr(Object o) {
        REPR_STACK.remove(REPR_STACK.size() - 1);
    }

    static boolean seqEquals(Object[] a, int na, Object[] b, int nb) {
        if (na != nb) {
            return false;
        }
        for (int i = 0; i < na; i++) {
            if (a[i] != b[i] && !eqBool(a[i], b[i])) { //NOPMD CompareObjectsWithEquals - identity is meant
                return false;
            }
        }
        return true;
    }

    static int seqCompare(Object[] a, int na, Object[] b, int nb) {
        int n = Math.min(na, nb);
        for (int i = 0; i < n; i++) {
            if (a[i] != b[i] && !eqBool(a[i], b[i])) { //NOPMD CompareObjectsWithEquals - identity is meant
                return ltBool(a[i], b[i]) ? -1 : 1;
            }
        }
        return na - nb;
    }

    // ---- type tests ------------------------------------------------------

    /// A mapping argument as the dict holding it.
    public static PyDict toDict(Object o) {
        if (o instanceof PyDict) {
            return (PyDict) o;
        }
        if (o instanceof PyInstance && ((PyInstance) o).baseValue() instanceof PyDict) {
            return (PyDict) ((PyInstance) o).baseValue();
        }
        PyDict d = new PyDict();
        d.update(o);
        return d;
    }

    /// What `type(name, bases, ns)` made, given the `__module__` of the
    /// calling module when `ns` did not name one.
    public static Object typeModule(Object made, PyModule caller) {
        if (made instanceof PyType && !((PyType) made).dict.containsKey("__module__")) {
            Object n = caller.getAttrOrNull("__name__");
            if (n != null) {
                ((PyType) made).dict.put("__module__", n);
            }
        }
        return made;
    }

    /// What a functional class factory (namedtuple, Enum('C', ...),
    /// make_dataclass) made, moved to the calling module: the library names
    /// its own module, or `__main__`, where CPython reads the caller's frame.
    public static Object callerModule(Object made, PyModule caller) {
        if (made instanceof PyType) {
            PyType t = (PyType) made;
            Object m = t.getAttrOrNull("__module__");
            if (m instanceof String && FACTORY_MODULES.contains(m)) {
                Object n = caller.getAttrOrNull("__name__");
                if (n instanceof String && !n.equals(m)) {
                    t.setAttr("__module__", n);
                }
            }
        }
        return made;
    }

    private static final java.util.Set<String> FACTORY_MODULES = new java.util.HashSet<String>(java.util.Arrays.asList(
            "__main__", "collections", "typing", "enum", "dataclasses"));

    /// `isinstance(o, t)` as a condition in typed code: the builtin's answer
    /// as a Java boolean, with no bool to box and test.
    public static boolean isinstanceB(Object f, Object o, Object t) {
        if (f == Builtins.ISINSTANCE) { //NOPMD CompareObjectsWithEquals - identity is meant
            if (o instanceof PyInstance && ((PyInstance) o).cls == t) { //NOPMD CompareObjectsWithEquals - identity is meant
                return true;
            }
            return isinstance(o, t);
        }
        return isTrue(call(f, o, t));
    }

    public static boolean isinstance(Object o, Object t) {
        if (t instanceof PyType) {
            // The common case first: a class, not a tuple or a union.
            return ((PyType) t).instanceCheck(o);
        }
        if (t instanceof PyTuple) {
            Object[] items = ((PyTuple) t).arr();
            for (Object item : items) {
                if (isinstance(o, item)) {
                    return true;
                }
            }
            return false;
        }
        if (t instanceof PyJavaClass) {
            return ((PyJavaClass) t).isInstance(o);
        }
        if (t instanceof PyUnion) {
            return ((PyUnion) t).instanceCheck(o);
        }
        if (!(t instanceof PyType)) {
            // Any object whose type defines __instancecheck__ may stand on
            // the right (typing.Mapping and the other generic aliases).
            Object check = typeOf(t).lookup("__instancecheck__");
            if (check == null) {
                throw typeError("isinstance() arg 2 must be a type, a tuple of types, or a union");
            }
            return isTrue(call(check, t, o));
        }
        return ((PyType) t).instanceCheck(o);
    }

    /// The items of a display with `*x` unpacking: `star[i]` marks the parts
    /// to iterate rather than take whole.
    public static Object[] spread(Object[] parts, boolean[] star) {
        PyList out = new PyList(parts.length);
        for (int i = 0; i < parts.length; i++) {
            if (star[i]) {
                Object it = iter(parts[i]);
                for (Object v = Py.next(it); v != null; v = Py.next(it)) {
                    out.append(v);
                }
            } else {
                out.append(parts[i]);
            }
        }
        return out.toArray();
    }

    /// A dict display with `**m` entries: `kv` holds key/value pairs, and a
    /// `null` key marks a mapping to merge in at that position.
    public static PyDict dictSpread(Object... kv) {
        PyDict d = new PyDict();
        for (int i = 0; i < kv.length; i += 2) {
            if (kv[i] == null) {
                Object m = kv[i + 1];
                Object keys = iter(callMethod(m, "keys"));
                for (Object k = Py.next(keys); k != null; k = Py.next(keys)) {
                    d.setItem(k, getitem(m, k));
                }
            } else {
                d.setItem(kv[i], kv[i + 1]);
            }
        }
        return d;
    }

    /// `from m import *` into `target`: `__all__` when defined, else every
    /// name that does not start with an underscore.
    public static void importStar(PyModule target, PyModule m) {
        Object all = m.getAttrOrNull("__all__");
        if (all != null) {
            Object it = iter(all);
            for (Object n = Py.next(it); n != null; n = Py.next(it)) {
                String name = strOf(n);
                target.setAttr(name, importFrom(m, name));
            }
            return;
        }
        String[] names = m.exportedNames();
        for (String e : names) {
            if (!e.startsWith("_")) {
                Object v = m.getAttrOrNull(e);
                if (v != null) {
                    target.setAttr(e, v);
                }
            }
        }
    }

    // ---- modules ---------------------------------------------------------

    /// `import name`.
    /// How many calls so far built an argument array because the callee had
    /// no fixed-arity path for their shape; see `ArgArrays.fallback`.
    public static long argArrayFallbacks() {
        return ArgArrays.fallbacks;
    }

    public static PyModule importModule(String name) {
        return PyModule.load(name);
    }

    /// `from module import name`.
    public static Object importFrom(PyModule m, String name) {
        Object v = m.getAttrOrNull(name);
        if (v == null) {
            PyModule sub = PyModule.find(m.name + "." + name);
            if (sub != null) {
                return sub;
            }
            throw error(IMPORT_ERROR, "cannot import name '" + name + "' from '" + m.name + "'");
        }
        return v;
    }
}
