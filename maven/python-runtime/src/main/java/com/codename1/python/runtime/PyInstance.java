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
import java.util.Set;


/// An instance of a class the application defines (and of the builtin
/// exception types, which are defined the same way).
///
/// Every operator is routed to the matching dunder method of the class, so a
/// class that defines `__add__` or `__getitem__` behaves under `+` and `[]`
/// exactly as in CPython.
public class PyInstance extends PyObject {
    public final PyType cls;
    /// Set once the instance holds an attribute outside its compiled fields,
    /// which might shadow a method the compiled dispatch would call.
    public boolean extra;
    /// Everything an instance holds beyond its class, its compiled fields
    /// and [#extra], out of line: null until the instance first needs any of
    /// it, which an instance of a compiled class usually never does.
    ///
    /// Five references kept in every instance were 40 of the 56 bytes an
    /// instance of a compiled class carries before its first field, on a
    /// collector whose size classes step by 8 bytes up to 128: a `Ball` of
    /// four ints went from 120 bytes to 88 when they moved here. What pays is
    /// an object with attributes outside its fields (one more load per read)
    /// and an instance of a subclass of a builtin (one more object).
    private Side side;

    /// See [#side]. `shape` and `slots`: the attribute layout and the
    /// values it describes (see `Shape`), an array shared by every instance
    /// of a class instead of a hash table per instance; null for the empty
    /// shape, and `slots` null with it. `nonStrKeys`: keys of `__dict__`
    /// that are not strings (`o.__dict__[1] = x`), which CPython keeps in the
    /// dict but no attribute can name. `dictView`: the `__dict__` view, made
    /// on first use and kept, so that `o.__dict__ is o.__dict__` as in
    /// CPython. `base`: for an instance of a subclass of a builtin type, the
    /// builtin value it extends (see `BuiltinSubclass`).
    static final class Side {
        Shape shape;
        Object[] slots;
        PyDict nonStrKeys;
        InstanceDict dictView;
        Object base;
    }

    /// The side state, made on first use; for a store.
    final Side side() {
        Side s = side;
        if (s == null) {
            s = new Side();
            side = s;
        }
        return s;
    }

    /// The shape, null for the empty one.
    final Shape shapeRaw() {
        Side s = side;
        return s == null ? null : s.shape;
    }

    /// The values the shape describes; null with the empty shape.
    final Object[] slotsRaw() {
        Side s = side;
        return s == null ? null : s.slots;
    }

    /// The keys of `__dict__` that are not strings, or null.
    final PyDict nonStrKeysRaw() {
        Side s = side;
        return s == null ? null : s.nonStrKeys;
    }

    /// The instance's one `__dict__` view, made on first use.
    final PyDict dictView() {
        Side s = side();
        InstanceDict d = s.dictView;
        if (d == null) {
            d = new InstanceDict(this);
            s.dictView = d;
        }
        return d;
    }

    /// The view if one was made: what [AttrSite] compares a read with.
    final Object dictViewOrNull() {
        Side s = side;
        return s == null ? null : s.dictView;
    }

    /// The shape, the empty one for null.
    final Shape shape() {
        Shape sh = shapeRaw();
        return sh == null ? Shape.EMPTY : sh;
    }

    /// For an instance of a subclass of a builtin type, the builtin value it
    /// extends (see `BuiltinSubclass`); null otherwise.
    public final Object baseValue() {
        Side s = side;
        return s == null ? null : s.base;
    }

    /// Sets [#baseValue].
    public final void setBase(Object v) {
        if (v != null || side != null) {
            side().base = v;
        }
    }

    public PyInstance(PyType cls) {
        this.cls = cls;
    }

    @Override
    public PyType type() {
        return cls;
    }

    /// The compiled field holding attribute `name`, or -1.
    ///
    /// A class the transpiler can see whole gets a Java subclass whose
    /// attributes are fields (`PyType.layout`): generated code reads them
    /// straight after an `instanceof`, and these hooks let every generic path
    /// see them too. An unset field is null, as an absent attribute is.
    protected int fieldIndex(String name) {
        return -1;
    }

    /// Field `i` (see [#fieldIndex]).
    protected Object getField(int i) {
        return null;
    }

    /// Every field into `d[0..fieldNames().length)`, as getField answers
    /// each; generated classes write them in one pass.
    protected void copyFields(Object[] d) {
        int n = fieldNames().length;
        for (int i = 0; i < n; i++) {
            d[i] = getField(i);
        }
    }

    /// The state half of `copy.copy` and `copy.deepcopy` (`_cn1copy`): every
    /// attribute of this instance into `y`, a fresh instance of the same
    /// class that `copy` just made, each value passed through `deep` (with
    /// `memo`) when it is not null. CPython copies an instance by reducing
    /// it to `__dict__` and storing every key back with `setattr`; here the
    /// fields move by index through the methods the transpiler generates per
    /// class ([#copyFields], [#setField]), and the attributes held beside
    /// them in the shape move with it, so no attribute is looked up by name.
    void copyStateInto(PyInstance y, Object memo, Object deep) {
        int nf = fieldNames().length;
        if (nf > 0) {
            Object[] d = new Object[nf];
            copyFields(d);
            for (int i = 0; i < nf; i++) {
                Object v = d[i];
                if (v != null) {
                    y.setField(i, deep == null ? v : Py.call(deep, v, memo));
                }
            }
        }
        Shape sh = shapeRaw();
        int n = sh == null ? 0 : sh.size();
        if (n == 0) {
            return;
        }
        Object[] src = slotsRaw();
        if (y.shapeRaw() == null && y.getClass() == getClass() && y.cls == cls) { //NOPMD CompareObjectsWithEquals - identity is meant
            Object[] out = new Object[src.length];
            for (int i = 0; i < n; i++) {
                Object v = src[i];
                out[i] = deep == null || v == FIELD_HERE ? v : Py.call(deep, v, memo); //NOPMD CompareObjectsWithEquals - identity is meant
            }
            y.side().slots = out;
            y.side().shape = sh;
            y.extra = extra;
            return;
        }
        for (int i = 0; i < n; i++) {
            Object v = src[i];
            if (v != FIELD_HERE) { //NOPMD CompareObjectsWithEquals - identity is meant
                y.store(sh.names[i], deep == null ? v : Py.call(deep, v, memo));
            }
        }
    }

    /// Stores field `i`; null unsets it.
    protected void setField(int i, Object value) {
    }

    /// The names of the fields, in declaration order.
    protected String[] fieldNames() {
        return NO_NAMES;
    }

    private static final String[] NO_NAMES = new String[0];

    /// The slot value of a field's name in the shape: the name marks where
    /// the attribute was first set (see [#store]), its value is the field.
    static final Object FIELD_HERE = new Object();

    /// The instance attribute `name`, or null.
    Object own(String name) {
        int f = fieldIndex(name);
        if (f >= 0) {
            Object v = getField(f);
            if (v != null || !extra) {
                return v;
            }
        }
        int i = shapeRaw() == null ? -1 : shapeRaw().indexOf(name);
        Object v = i < 0 ? null : slotsRaw()[i];
        return v == FIELD_HERE ? null : v; //NOPMD CompareObjectsWithEquals - identity is meant
    }

    /// The field index of each of `names` in this instance's class, -1 for
    /// one it keeps elsewhere: for a caller that reads the same attributes of
    /// many instances, through [#ownAt] and [#storeAt], without matching a
    /// name each time.
    int[] fieldIndexes(String[] names) {
        int[] out = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            out[i] = fieldIndex(names[i]);
        }
        return out;
    }

    /// [#own] with the field index already known (see [#fieldIndexes]).
    Object ownAt(int f, String name) {
        if (f >= 0) {
            Object v = getField(f);
            if (v != null || !extra) {
                return v;
            }
        }
        return own(name);
    }

    /// [#store] with the field index already known (see [#fieldIndexes]).
    void storeAt(int f, String name, Object value) {
        if (f >= 0 && (!extra || getField(f) != null)) {
            setField(f, value);
            return;
        }
        store(name, value);
    }

    /// Stores `name`, adding it to the shape if the instance lacks it.
    void store(String name, Object value) {
        int f = fieldIndex(name);
        if (f >= 0) {
            // A field first set after some other attribute would list before
            // it: the shape takes its name, which keeps the order, and the
            // value stays in the field, where compiled code reads and stores
            // it. Kept in the shape instead, a subclass that sets one
            // attribute of its own before calling the compiled __init__ had
            // every compiled access to its fields go the generic way.
            // An unset field has no marker: deleting one drops it.
            if (extra && getField(f) == null) {
                append(shape().with(name), FIELD_HERE);
            }
            setField(f, value);
            return;
        }
        int i = shapeRaw() == null ? -1 : shapeRaw().indexOf(name);
        if (i >= 0) {
            slotsRaw()[i] = value;
        } else {
            Set<String> allowed = cls.slotNames();
            if (allowed != null && !allowed.contains(name)) {
                throw Py.attributeError("'" + cls.name + "' object has no attribute '" + name
                        + "' and no __dict__ for setting new attributes");
            }
            Object hook = cls.newAttrHook();
            if (hook != null && Py.isTrue(Py.obj(hook).call3(this, name, value))) {
                // The class kept the value elsewhere (pydantic's extras) or
                // raised: a model refuses a name that is not a field.
                return;
            }
            append(shape().with(name), value);
        }
    }

    /// Moves to `next`, which is this instance's shape plus one name, and
    /// stores that name's value.
    void append(Shape next, Object value) {
        int n = shape().size();
        if (slotsRaw() == null) {
            side().slots = new Object[cls.slotHint];
        } else if (n == slotsRaw().length) {
            int size = n < 4 ? 4 : n * 2;
            Object[] grown = new Object[size];
            System.arraycopy(slotsRaw(), 0, grown, 0, n);
            side().slots = grown;
            if (size > cls.slotHint) {
                cls.slotHint = size;
            }
        }
        slotsRaw()[n] = value;
        side().shape = next;
        extra = true;
    }

    /// How many of the shape's names are fields listed at that place (see
    /// [#store]).
    int fieldMarkers() {
        Object[] sl = slotsRaw();
        int n = shapeRaw() == null ? 0 : shapeRaw().size();
        int c = 0;
        for (int i = 0; i < n; i++) {
            if (sl[i] == FIELD_HERE) { //NOPMD CompareObjectsWithEquals - identity is meant
                c++;
            }
        }
        return c;
    }

    /// Which of the `n` fields have a marker in the shape, or null when none
    /// has.
    boolean[] markedFields(int n) {
        Object[] sl = slotsRaw();
        int size = shapeRaw() == null ? 0 : shapeRaw().size();
        boolean[] out = null;
        for (int i = 0; i < size; i++) {
            if (sl[i] == FIELD_HERE) { //NOPMD CompareObjectsWithEquals - identity is meant
                if (out == null) {
                    out = new boolean[n];
                }
                out[fieldIndex(shapeRaw().names[i])] = true;
            }
        }
        return out;
    }

    /// The attribute names: the set fields, then the rest in the order they
    /// were first assigned.
    String[] attributeNames() {
        String[] f = fieldNames();
        if (f.length == 0) {
            return shape().names;
        }
        List<String> out = new ArrayList<String>();
        boolean[] marked = markedFields(f.length);
        for (int i = 0; i < f.length; i++) {
            // A field whose name the shape holds lists at that place.
            if (getField(i) != null && (marked == null || !marked[i])) {
                out.add(f[i]);
            }
        }
        for (String n : shape().names) {
            out.add(n);
        }
        return out.toArray(new String[out.size()]);
    }

    /// An instance of a Python class extending a Java class is its Java peer
    /// on the Java side (see [PyPeer]); any other instance is itself.
    @Override
    public Object toJava() {
        if (cls.lookup("_cn1_base") == null) {
            return this;
        }
        Object p = getAttrOrNull("_cn1_peer");
        return p instanceof PyJavaObject ? ((PyJavaObject) p).value : this;
    }

    @Override
    public Object getAttrOrNull(String name) {
        if (cls.hasCustomGetattribute()) {
            // Every explicit read goes through a class's own __getattribute__,
            // dunder names included (`obj.__dict__`, getattr(obj, '__x__')); the
            // implicit special-method lookup of len(obj) and friends reads the
            // type and never comes here. An AttributeError it raises falls back
            // to __getattr__, as CPython's slot does.
            try {
                return Py.obj(cls.lookup("__getattribute__")).call2(this, name);
            } catch (PyException e) {
                if (!e.matches(Py.ATTRIBUTE_ERROR)) {
                    throw e;
                }
                Object ga = cls.lookup("__getattr__");
                if (ga == null) {
                    return null;
                }
                return Py.obj(ga).call2(this, name);
            }
        }
        Object v = genericAttrOrNull(name);
        if (v != null) {
            return v;
        }
        Object ga = cls.lookup("__getattr__");
        if (ga != null) {
            return Py.obj(ga).call2(this, name);
        }
        return null;
    }

    /// `object.__getattribute__(self, name)`: the lookup without the class's
    /// own `__getattribute__` or `__getattr__`; null when absent.
    Object genericAttrOrNull(String name) {
        Object clsAttr = cls.lookup(name);
        if (clsAttr instanceof PyProperty) {
            return ((PyProperty) clsAttr).get(this);
        }
        Object get = null;
        if (clsAttr instanceof PyInstance) {
            // A descriptor: one with __set__ or __delete__ (a data
            // descriptor) wins over the instance's own attribute.
            PyType dt = ((PyInstance) clsAttr).cls;
            get = dt.lookup("__get__");
            if (get != null && (dt.lookup("__set__") != null || dt.lookup("__delete__") != null)) {
                return Py.obj(get).call3(clsAttr, this, cls);
            }
        }
        Object v = own(name);
        if (v != null) {
            return v;
        }
        if (get != null) {
            return Py.obj(get).call3(clsAttr, this, cls);
        }
        if ("__dict__".equals(name)) {
            // A live view: its stores and deletes reach the instance, and it
            // refills itself from the instance before every read, so a write
            // made through the attribute shows in a view fetched earlier.
            if (cls.slotNames() != null) {
                // Every class declares __slots__ without __dict__: CPython
                // has no dict to answer either.
                throw Py.attributeError("'" + cls.name + "' object has no attribute '__dict__'");
            }
            // One view per instance, refilled from the instance before
            // every read, so a view fetched earlier sees later writes.
            return dictView();
        }
        if ("__class__".equals(name)) {
            return cls;
        }
        if (clsAttr != null) {
            return Py.bindAttr(clsAttr, this);
        }
        return null;
    }

    @Override
    public void setAttr(String name, Object value) {
        // A class's own __setattr__ runs first and decides, even for a name
        // a property or another data descriptor owns, as in CPython.
        Object sa = cls.lookup("__setattr__");
        if (sa != null && !(sa instanceof PyBuiltin)) {
            Py.obj(sa).call3(this, name, value);
            return;
        }
        setAttrObject(name, value);
    }

    /// `object.__setattr__(self, name, value)`: data descriptors, then the
    /// plain store, never an overriding `__setattr__`.
    public void setAttrObject(String name, Object value) {
        if ("__dict__".equals(name) && value instanceof PyDict && cls.slotNames() == null
                && cls.lookup("__dict__") == null) {
            // Replacing the dict (pydantic's construct does): the attributes
            // become the dict's. They are copied, not aliased, so a later
            // store into the old dict object no longer reaches the instance.
            for (String n : attributeNames()) {
                delAttrDirect(n);
            }
            PyDict d = (PyDict) value;
            for (Object k : d.keyArray()) {
                if (!(k instanceof String)) {
                    throw Py.typeError("attribute name must be string");
                }
                store((String) k, d.getItem(k));
            }
            return;
        }
        Object clsAttr = cls.lookup(name);
        if (clsAttr instanceof PyProperty) {
            ((PyProperty) clsAttr).set(this, value);
            return;
        }
        if (clsAttr instanceof PyInstance) {
            Object set = ((PyInstance) clsAttr).cls.lookup("__set__");
            if (set != null) {
                Py.obj(set).call3(clsAttr, this, value);
                return;
            }
        }
        store(name, value);
    }

    /// The plain store, bypassing descriptors and an overriding `__setattr__`.
    public void setAttrDirect(String name, Object value) {
        store(name, value);
    }

    @Override
    public void delAttr(String name) {
        Object da = cls.lookup("__delattr__");
        if (da != null && !(da instanceof PyBuiltin)) {
            Py.obj(da).call2(this, name);
            return;
        }
        Object clsAttr = cls.lookup(name);
        if (clsAttr instanceof PyInstance) {
            Object del = ((PyInstance) clsAttr).cls.lookup("__delete__");
            if (del != null) {
                Py.obj(del).call2(clsAttr, this);
                return;
            }
        }
        delAttrDirect(name);
    }

    /// Removes the instance attribute `name`, bypassing descriptors.
    void delAttrDirect(String name) {
        int f = fieldIndex(name);
        if (f >= 0) {
            if (getField(f) != null) {
                setField(f, null);
                // Set again, it is the newest attribute: see store.
                extra = true;
                if (shapeRaw() == null || shapeRaw().indexOf(name) < 0) {
                    return;
                }
                // Its place in the shape goes too.
            }
        }
        int at = shape().indexOf(name);
        if (at < 0) {
            throw Py.attributeError("'" + cls.name + "' object has no attribute '" + name + "'");
        }
        // Rebuilt from the empty shape, so the instance meets every other
        // instance that holds the same names in the same order.
        String[] names = shapeRaw().names;
        Object[] old = slotsRaw();
        side().shape = null;
        side().slots = null;
        for (int i = 0; i < names.length; i++) {
            if (i != at) {
                append(shape().with(names[i]), old[i]);
            }
        }
    }

    /// Calls dunder `name` if the class defines it, else returns `null`.
    protected final Object dunder(String name, Object arg) {
        Object m = cls.lookup(name);
        if (m == null) {
            return null;
        }
        Object r = (m instanceof PyObject ? (PyObject) m : Py.obj(m)).call2(this, arg);
        return r == Py.NOT_IMPLEMENTED ? null : r; //NOPMD CompareObjectsWithEquals - identity is meant
    }

    private Object dunder0(String name) {
        Object m = cls.lookup(name);
        return m == null ? null : (m instanceof PyObject ? (PyObject) m : Py.obj(m)).call1(this);
    }

    @Override
    public String repr() {
        Object r = dunder0("__repr__");
        if (r != null) {
            return Py.strValue(r, "__repr__");
        }
        return "<" + cls.fullName() + " object at 0x" + Integer.toHexString(System.identityHashCode(this)) + ">";
    }

    @Override
    public String str() {
        Object r = dunder0("__str__");
        if (r != null) {
            return Py.strValue(r, "__str__");
        }
        return repr();
    }

    @Override
    public boolean isTrue() {
        PyType t = cls;
        if (t.truthVersion != PyType.version) {
            t.truthMethods();
        }
        if (t.truthBase && baseValue() != null) {
            return Py.isTrue(baseValue());
        }
        if (t.truthConst != null) {
            return t.truthConst == Py.TRUE; //NOPMD CompareObjectsWithEquals - identity is meant
        }
        Object m = t.truthBool;
        if (m != null) {
            Object r = (m instanceof PyObject ? (PyObject) m : Py.obj(m)).call1(this);
            if (!(r instanceof PyBool)) {
                throw Py.typeError("__bool__ should return bool, returned " + Py.typeOf(r).name);
            }
            return r == Py.TRUE; //NOPMD CompareObjectsWithEquals - identity is meant
        }
        if (t.truthLen != null) {
            return len() != 0;
        }
        return true;
    }

    @Override
    public Object call(Object[] args, String[] kwNames) {
        Object m = cls.lookup("__call__");
        if (m == null) {
            return super.call(args, kwNames);
        }
        return (m instanceof PyObject ? (PyObject) m : Py.obj(m)).call(Py.prepend(this, args), kwNames);
    }

    // Fixed-arity calls hand `self` and the arguments on without building an
    // argument array and then a second one with `self` prepended.

    private Object callable() {
        Object m = cls.lookup("__call__");
        if (m == null) {
            throw Py.typeError("'" + type().name + "' object is not callable");
        }
        return m;
    }

    @Override
    public Object call0() {
        return Py.obj(callable()).call1(this);
    }

    @Override
    public Object call1(Object a) {
        return Py.obj(callable()).call2(this, a);
    }

    @Override
    public Object call2(Object a, Object b) {
        return Py.obj(callable()).call3(this, a, b);
    }

    @Override
    public Object call3(Object a, Object b, Object c) {
        return Py.obj(callable()).call4(this, a, b, c);
    }

    @Override
    public Object call4(Object a, Object b, Object c, Object d) {
        return Py.obj(callable()).call5(this, a, b, c, d);
    }

    @Override
    public Object add(Object o) {
        return dunder("__add__", o);
    }

    @Override
    public Object radd(Object o) {
        return dunder("__radd__", o);
    }

    @Override
    public Object iadd(Object o) {
        return dunder("__iadd__", o);
    }

    @Override
    public Object inplace(String name, Object o) {
        return dunder(name, o);
    }

    @Override
    public Object sub(Object o) {
        return dunder("__sub__", o);
    }

    @Override
    public Object rsub(Object o) {
        return dunder("__rsub__", o);
    }

    @Override
    public Object mul(Object o) {
        return dunder("__mul__", o);
    }

    @Override
    public Object rmul(Object o) {
        return dunder("__rmul__", o);
    }

    @Override
    public Object truediv(Object o) {
        return dunder("__truediv__", o);
    }

    @Override
    public Object rtruediv(Object o) {
        return dunder("__rtruediv__", o);
    }

    @Override
    public Object floordiv(Object o) {
        return dunder("__floordiv__", o);
    }

    @Override
    public Object rfloordiv(Object o) {
        return dunder("__rfloordiv__", o);
    }

    @Override
    public Object mod(Object o) {
        return dunder("__mod__", o);
    }

    @Override
    public Object rmod(Object o) {
        return dunder("__rmod__", o);
    }

    @Override
    public Object pow(Object o) {
        return dunder("__pow__", o);
    }

    @Override
    public Object rpow(Object o) {
        return dunder("__rpow__", o);
    }

    @Override
    public Object and(Object o) {
        return dunder("__and__", o);
    }

    @Override
    public Object or(Object o) {
        return dunder("__or__", o);
    }

    @Override
    public Object xor(Object o) {
        return dunder("__xor__", o);
    }

    @Override
    public Object lshift(Object o) {
        return dunder("__lshift__", o);
    }

    @Override
    public Object rshift(Object o) {
        return dunder("__rshift__", o);
    }

    @Override
    public Object neg() {
        Object r = dunder0("__neg__");
        return r != null ? r : super.neg();
    }

    @Override
    public Object pos() {
        Object r = dunder0("__pos__");
        return r != null ? r : super.pos();
    }

    @Override
    public Object invert() {
        Object r = dunder0("__invert__");
        return r != null ? r : super.invert();
    }

    @Override
    public Object eq(Object o) {
        Object r = cls.hasCustomEq() ? dunder("__eq__", o) : null;
        return r != null ? r : super.eq(o);
    }

    @Override
    public Object lt(Object o) {
        return dunder("__lt__", o);
    }

    @Override
    public Object le(Object o) {
        return dunder("__le__", o);
    }

    @Override
    public Object gt(Object o) {
        return dunder("__gt__", o);
    }

    @Override
    public Object ge(Object o) {
        return dunder("__ge__", o);
    }

    @Override
    public long hash() {
        PyType t = cls;
        if (t.truthVersion != PyType.version) {
            t.truthMethods();
        }
        if (t.hashBase && baseValue() != null) {
            return Py.hashOf(baseValue());
        }
        Object m = cls.lookup("__hash__");
        if (m == Py.NONE) { //NOPMD CompareObjectsWithEquals - identity is meant
            throw Py.typeError("unhashable type: '" + cls.name + "'");
        }
        if (m == null) {
            if (cls.lookup("__eq__") != null) {
                throw Py.typeError("unhashable type: '" + cls.name + "'");
            }
            return System.identityHashCode(this);
        }
        return Py.asLong((m instanceof PyObject ? (PyObject) m : Py.obj(m)).call1(this));
    }

    @Override
    public Object getItem(Object key) {
        if (baseValue() instanceof PyDict) {
            if (cls.hasBuiltinGetitem()) {
                Object v = ((PyDict) baseValue()).getOrNull(key);
                if (v != null) {
                    return v;
                }
                Object missing = cls.missingMethod();
                if (missing != null) {
                    return Py.obj(missing).call2(this, key);
                }
            }
        }
        Object r = dunder("__getitem__", key);
        return r != null ? r : super.getItem(key);
    }

    @Override
    public void setItem(Object key, Object value) {
        Object m = cls.lookup("__setitem__");
        if (m == null) {
            super.setItem(key, value);
            return;
        }
        (m instanceof PyObject ? (PyObject) m : Py.obj(m)).call3(this, key, value);
    }

    @Override
    public void delItem(Object key) {
        Object m = cls.lookup("__delitem__");
        if (m == null) {
            super.delItem(key);
            return;
        }
        (m instanceof PyObject ? (PyObject) m : Py.obj(m)).call2(this, key);
    }

    @Override
    public int len() {
        PyType t = cls;
        if (t.truthVersion != PyType.version) {
            t.truthMethods();
        }
        if (t.lenBase && baseValue() != null) {
            return Py.len(baseValue());
        }
        Object r = dunder0("__len__");
        if (r == null) {
            return super.len();
        }
        long n = Py.asLong(r);
        if (n < 0) {
            throw Py.valueError("__len__() should return >= 0");
        }
        return (int) n;
    }

    @Override
    public boolean contains(Object x) {
        Object m = cls.lookup("__contains__");
        if (m != null) {
            return Py.isTrue((m instanceof PyObject ? (PyObject) m : Py.obj(m)).call2(this, x));
        }
        return super.contains(x);
    }

    @Override
    public Object iter() {
        Object r = dunder0("__iter__");
        if (r != null) {
            return r;
        }
        if (cls.lookup("__getitem__") != null) {
            return new PySeqIter(this);
        }
        return super.iter();
    }

    @Override
    public Object next() {
        Object m = cls.lookup("__next__");
        if (m == null) {
            return super.next();
        }
        try {
            return (m instanceof PyObject ? (PyObject) m : Py.obj(m)).call1(this);
        } catch (PyException e) {
            if (e.matches(Py.STOP_ITERATION)) {
                return null;
            }
            throw e;
        }
    }

    @Override
    public long asLong() {
        Object r = dunder0("__index__");
        if (r == null) {
            r = dunder0("__int__");
        }
        return r != null ? Py.asLong(r) : super.asLong();
    }

    @Override
    public double asDouble() {
        Object r = dunder0("__float__");
        return r != null ? Py.asDouble(r) : super.asDouble();
    }

    /// `__dict__` of an instance: its stores and deletes reach the instance.
    private static final class InstanceDict extends PyDict {
        private final PyInstance self;

        /// Set while refilling, so the refill's own stores do not sync again.
        private boolean syncing;

        /// What the keys were last read from: the instance's shape and which
        /// of its fields were set. While both are unchanged the keys are, and
        /// sync only re-reads the values -- by index, with no name lookup.
        /// Values cannot be stamped: inline caches and generated code store
        /// into slots and fields directly.
        private Object seenShape;
        private long seenFields;
        private boolean seen;

        /// Where each entry's value lives, by entry index, while the keys are
        /// as the last refill laid them out: a field index, or `~j` for slot
        /// `j`. An iteration step reads its value from there with no name
        /// lookup; null when the layout is not known.
        private int[] src;
        private int srcLen;

        // No "dictionary keys changed during iteration" check: CPython 3.14
        // does not raise it for an instance's __dict__ either (deleting one
        // attribute and adding another while iterating runs on, as
        // object_protocol_ in the conformance tests shows); only a change of
        // size is reported, as there.

        InstanceDict(PyInstance self) {
            this.self = self;
        }

        @Override
        void sync() {
            if (syncing) {
                return;
            }
            syncing = true;
            try {
                String[] fields = self.fieldNames();
                boolean small = fields.length <= 64;
                long mask = small ? fieldMask(fields.length) : 0;
                // A net, not the mechanism: every write through this dict
                // clears `seen`, but a path that changes the instance without
                // moving its shape or set fields would otherwise go unseen.
                PyDict other0 = self.nonStrKeysRaw();
                int expected = Long.bitCount(mask) + self.shape().size() - self.fieldMarkers()
                        + (other0 == null ? 0 : other0.size);
                if (small && seen && seenShape == self.shapeRaw() && seenFields == mask //NOPMD CompareObjectsWithEquals - identity is meant
                        && size == expected && (keysOnly || refreshValues(fields, mask))) {
                    return;
                }
                seenShape = self.shapeRaw();
                seenFields = mask;
                seen = small;
                PyDict other = self.nonStrKeysRaw();
                if (size == 0 && other == null && small && fromTemplate(mask)) {
                    return;
                }
                // A dict with no entries yet (the first read of this
                // instance's __dict__) cannot hold the same keys already.
                String[] names = size == 0 ? null : self.attributeNames();
                if (names != null && sameKeys(names, other)) {
                    // The same keys in the same order: the values are
                    // brought up to date in place, so an iteration in
                    // progress over this dict is not disturbed.
                    src = null;
                    int n = 0;
                    for (int i = 0; i < used && n < names.length; i++) {
                        if (keys[i] != null) {
                            values[i] = self.own(names[n++]);
                        }
                    }
                    return;
                }
                super.clear();
                refill(fields, other == null ? 0 : other.size);
                if (other == null && small) {
                    keepTemplate(mask);
                }
                if (other != null) {
                    for (int i = 0; i < other.used; i++) {
                        if (other.keys[i] != null) {
                            super.setItem(other.keys[i], other.values[i]);
                        }
                    }
                }
            } finally {
                syncing = false;
            }
        }

        /// Re-reads the values in key order: the set fields, then the shape's
        /// slots (the order [PyInstance#attributeNames()] lists them in).
        /// Answers false, leaving the caller to rebuild, when a key is not
        /// the name expected at its place. The caller has already matched
        /// the shape, the set fields and the size, which fix the keys; the
        /// name check is a cheap safety net against a path that changes the
        /// keys without moving any of those, never the expected case.
        /// Fills the emptied dict with the set fields and then the shape's
        /// slots, the order attributeNames lists them in, by index: what
        /// `own(name)` answers for each name, without looking a name up.
        private void refill(String[] fields, int others) {
            String[] shapeNames = self.shape().names;
            Object[] sl = self.slotsRaw();
            int n = shapeNames.length;
            reserve(fields.length + n + others);
            int[] map = new int[fields.length + n];
            int w = 0;
            boolean[] marked = self.markedFields(fields.length);
            for (int i = 0; i < fields.length; i++) {
                Object v = self.getField(i);
                if (v != null && (marked == null || !marked[i])) {
                    super.setItem(fields[i], v);
                    map[w++] = i;
                }
            }
            for (int j = 0; j < n; j++) {
                Object v = sl == null || j >= sl.length ? null : sl[j];
                if (v == FIELD_HERE) { //NOPMD CompareObjectsWithEquals - identity is meant
                    // A field listed where it was first set (see store).
                    int f = self.fieldIndex(shapeNames[j]);
                    super.setItem(shapeNames[j], self.getField(f));
                    map[w++] = f;
                    continue;
                }
                super.setItem(shapeNames[j], v);
                map[w++] = ~j;
            }
            src = used == w ? map : null;
            srcLen = w;
        }

        /// Fills this empty dict from the class's template when the instance
        /// has the shape, the set fields and the field markers it was built
        /// for: the keys, hashes and index table are copied, and only the
        /// values are read. [#snap] holds the fields, from [#fieldMask].
        private boolean fromTemplate(long mask) {
            PyType c = self.cls;
            Shape sh = self.shapeRaw();
            if (c.dictTplKeys == null || c.dictTplShape != sh || c.dictTplMask != mask) { //NOPMD CompareObjectsWithEquals - identity is meant
                return false;
            }
            Object[] sl = self.slotsRaw();
            boolean[] marks = c.dictTplMarks;
            for (int j = 0; j < marks.length; j++) {
                if ((sl[j] == FIELD_HERE) != marks[j]) { //NOPMD CompareObjectsWithEquals - identity is meant
                    return false;
                }
            }
            int[] map = c.dictTplMap;
            int n = map.length;
            Object[] k = new Object[n];
            long[] h = new long[n];
            Object[] v = new Object[n];
            System.arraycopy(c.dictTplKeys, 0, k, 0, n);
            System.arraycopy(c.dictTplHashes, 0, h, 0, n);
            int[] ix = null;
            int[] tix = c.dictTplIndex;
            if (tix != null) {
                ix = new int[tix.length];
                System.arraycopy(tix, 0, ix, 0, tix.length);
            }
            Object[] d = snap;
            for (int i = 0; i < n; i++) {
                int s = map[i];
                v[i] = s >= 0 ? d[s] : sl[~s];
            }
            adopt(k, h, ix, v, n);
            src = map;
            srcLen = n;
            return true;
        }

        /// Records what [#refill] just built as the class's template, when
        /// the entries are exactly the ones its value map names.
        private void keepTemplate(long mask) {
            int[] map = src;
            if (map == null || srcLen != used || used != size) {
                return;
            }
            int n = used;
            PyType c = self.cls;
            int sn = self.shapeRaw() == null ? 0 : self.shapeRaw().size();
            boolean[] marks = new boolean[sn];
            for (int j = 0; j < sn; j++) {
                marks[j] = self.slotsRaw()[j] == FIELD_HERE; //NOPMD CompareObjectsWithEquals - identity is meant
            }
            Object[] k = new Object[n];
            long[] h = new long[n];
            int[] m = new int[n];
            System.arraycopy(keys, 0, k, 0, n);
            System.arraycopy(hashes, 0, h, 0, n);
            System.arraycopy(map, 0, m, 0, n);
            int[] ix = indexTable();
            int[] tix = null;
            if (ix != null) {
                tix = new int[ix.length];
                System.arraycopy(ix, 0, tix, 0, ix.length);
            }
            c.dictTplShape = self.shapeRaw();
            c.dictTplMask = mask;
            c.dictTplMarks = marks;
            c.dictTplKeys = k;
            c.dictTplHashes = h;
            c.dictTplIndex = tix;
            c.dictTplMap = m;
        }

        /// Which of the instance's first `n` (at most 64) fields are set.
        /// The fields as [#fieldMask] last read them, in one copyFields call.
        private Object[] snap = new Object[0];

        /// Which of the `n` fields are set, from a fresh [#snap].
        private long fieldMask(int n) {
            Object[] d = snap;
            if (d.length < n) {
                d = new Object[n];
                snap = d;
            }
            self.copyFields(d);
            long mask = 0;
            for (int i = 0; i < n; i++) {
                if (d[i] != null) {
                    mask |= 1L << i;
                }
            }
            return mask;
        }

        // Iterating an instance's __dict__ used to sync the whole dict on
        // every step, quadratic in the attributes. While the keys are as last
        // read (same shape, same set fields), a step re-reads only the value
        // it returns.
        /// Set while [#syncForWalk] runs: the keys are checked, the values
        /// are left to each step's [#valueAt].
        private boolean keysOnly;

        @Override
        void syncForWalk() {
            keysOnly = true;
            try {
                sync();
            } finally {
                keysOnly = false;
            }
        }

        @Override
        void syncStep(boolean last) {
            // The set fields are compared (every field read) only at the end
            // of the walk: per step that made iterating quadratic in the
            // attributes -- pdfplumber's dict(map(..., obj.__dict__.items()))
            // spent 6x CPython's time here. A step reads its value from the
            // instance anyway (valueAt); an attribute added or removed in the
            // middle changes the size, which the last step still reports.
            if (!seen || seenShape != self.shapeRaw() //NOPMD CompareObjectsWithEquals - identity is meant
                    || last && fieldMask(self.fieldNames().length) != seenFields) {
                sync();
            }
        }

        @Override
        boolean walkAsView() {
            return true;
        }

        @Override
        Object valueAt(int e) {
            int[] m = src;
            if (m != null && e < srcLen) {
                int s = m[e];
                Object v;
                if (s >= 0) {
                    v = self.getField(s);
                } else {
                    Object[] sl = self.slotsRaw();
                    v = sl != null && ~s < sl.length ? sl[~s] : null;
                }
                if (v != null) {
                    values[e] = v;
                }
                return values[e];
            }
            Object k = keys[e];
            if (k instanceof String) {
                Object v = self.own((String) k);
                if (v != null) {
                    values[e] = v;
                }
            }
            return values[e];
        }

        private boolean refreshValues(String[] fieldNames, long mask) {
            int[] m = src;
            Object[] sl0 = self.slotsRaw();
            if (m != null && srcLen == used) {
                // The order refill recorded; the caller has matched the shape
                // and the set fields, which fix it.
                Object[] d = snap;
                for (int i = 0; i < used; i++) {
                    int s = m[i];
                    values[i] = s >= 0 ? d[s] : sl0[~s];
                }
                return true;
            }
            int fieldCount = fieldNames.length;
            String[] shapeNames = self.shape().names;
            int f = 0;
            int slot = 0;
            Object[] sl = self.slotsRaw();
            for (int i = 0; i < used; i++) {
                if (keys[i] == null) {
                    continue;
                }
                while (f < fieldCount && (mask & (1L << f)) == 0) {
                    f++;
                }
                if (f < fieldCount) {
                    if (!fieldNames[f].equals(keys[i])) {
                        return false;
                    }
                    // Read by the fieldMask the caller has just taken.
                    values[i] = snap[f++];
                } else if (sl != null && slot < sl.length && slot < shapeNames.length) {
                    if (!shapeNames[slot].equals(keys[i]) || sl[slot] == FIELD_HERE) { //NOPMD CompareObjectsWithEquals - identity is meant
                        return false;
                    }
                    values[i] = sl[slot++];
                } else {
                    // The non-str keys, after every attribute: they change
                    // only through this dict, which keeps them current.
                    break;
                }
            }
            return true;
        }

        /// Whether the keys already are `names` and then `other`'s, in that
        /// order.
        private boolean sameKeys(String[] names, PyDict other) {
            int extra = other == null ? 0 : other.size;
            if (size != names.length + extra) {
                return false;
            }
            int n = 0;
            for (int i = 0; i < used; i++) {
                if (keys[i] == null) {
                    continue;
                }
                if (n < names.length) {
                    if (!names[n].equals(keys[i])) {
                        return false;
                    }
                } else if (!other.contains(keys[i])) {
                    return false;
                }
                n++;
            }
            return true;
        }

        private static boolean isStr(Object key) {
            return key instanceof String || Py.isinstance(key, Py.STR_TYPE);
        }

        @Override
        public void setItem(Object key, Object value) {
            sync();
            // The attribute first: a store that fails (a slot it may not
            // hold) leaves the dict as it was.
            if (isStr(key)) {
                self.store(Py.toStr(key), value);
                super.setItem(key, value);
            } else {
                super.setItem(key, value);
                // Kept apart from the attributes, so the dict lists them
                // after every attribute rather than in insertion order as
                // CPython does: a known difference, for keys no program
                // reaches through an attribute anyway.
                if (self.nonStrKeysRaw() == null) {
                    self.side().nonStrKeys = new PyDict();
                }
                self.nonStrKeysRaw().setItem(key, value);
            }
            // The write may restore a shape the stamp already holds (del
            // d['b'] then c.b = 9), so the next sync must not trust it.
            seen = false;
            src = null;
        }

        @Override
        void setLong(long k, Object value) {
            setItem(Long.valueOf(k), value);
        }

        @Override
        public void delItem(Object key) {
            sync();
            // Not super.delItem: it removes through remove(), which is overridden below and
            // would delete the attribute a second time.
            if (super.remove(key) == null) {
                throw Py.keyError(key);
            }
            forget(key);
        }

        /// Removes `key` from what the dict stands for.
        private void forget(Object key) {
            seen = false;
            src = null;
            if (isStr(key)) {
                self.delAttrDirect(Py.toStr(key));
            } else if (self.nonStrKeysRaw() != null) {
                self.nonStrKeysRaw().remove(key);
            }
        }

        // pop() and popitem() remove through here, clear() through clear(): without these
        // overrides `obj.__dict__.pop(name)` answered the value and left the attribute set.
        @Override
        public Object remove(Object key) {
            sync();
            Object v = super.remove(key);
            if (v != null) {
                forget(key);
            }
            return v;
        }

        @Override
        public void clear() {
            sync();
            Object[] snapshot = new Object[used];
            int n = 0;
            for (int i = 0; i < used; i++) {
                if (keys[i] != null) {
                    snapshot[n++] = keys[i];
                }
            }
            super.clear();
            for (int i = 0; i < n; i++) {
                forget(snapshot[i]);
            }
        }
    }

}
