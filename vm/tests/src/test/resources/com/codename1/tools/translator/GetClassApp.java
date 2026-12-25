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
import java.util.HashMap;

/**
 * Reproduces the shape of the class-code table in issue #5482, where the reporter saw
 * {@code getClass()} apparently return null: an interface-typed reference is asked for
 * its class, and that Class object is used as a HashMap key while the program allocates
 * heavily. Class objects are not ordinary heap objects in ParparVM -- they are static
 * structs whose vtable is wired up separately -- so identity, hashing and string
 * conversion of a Class all deserve pinning.
 *
 * <p>Every line is a property that holds on any conforming JVM, so the harness can diff
 * this output against a real JVM run without depending on how ParparVM spells class
 * names.</p>
 */
public class GetClassApp {
    interface Bulkable {
    }

    static class Entry implements Bulkable {
    }

    static class Other implements Bulkable {
    }

    // Lazy initialization exercises the generated static-final setters after
    // ordinary objects exist. Class literals must never remove a heap entry.
    static class LiteralHolder {
        static final Class ENTRY = Entry.class;
        static final Class META = Class.class;
        static final Object ARRAY = int[].class;
    }

    private static final StringBuilder OUT = new StringBuilder();

    private static void say(String label, Object value) {
        OUT.append("CASE|").append(label).append('|').append(value).append('\n');
    }

    static class NeverAsked implements Bulkable {
    }

    /** What a program sees of a class object it holds as a plain Object. */
    private static void typeOfClassObject(String label, Object o) {
        say(label + ".instanceof", Boolean.valueOf(o instanceof Class));
        say(label + ".notString", Boolean.valueOf(o instanceof String));
        say(label + ".isInstance", Boolean.valueOf(Class.class.isInstance(o)));
        say(label + ".getClass", Boolean.valueOf(o.getClass() == Class.class));
        say(label + ".equals", Boolean.valueOf(o.equals(o)));
        say(label + ".hash", Boolean.valueOf(o.hashCode() == o.hashCode()));
        String text = String.valueOf(o);
        say(label + ".toString", Boolean.valueOf(text.equals(((Class) o).toString())));
        say(label + ".kind", text.substring(0, text.indexOf(' ')));
        String cast;
        try {
            Class c = (Class) o;
            cast = String.valueOf(c == o);
        } catch (ClassCastException ex) {
            cast = "refused";
        }
        say(label + ".cast", cast);
        String stored;
        try {
            Object[] all = new Class[1];
            all[0] = o;
            stored = String.valueOf(all[0] == o);
        } catch (ArrayStoreException ex) {
            stored = "refused";
        }
        say(label + ".stored", stored);
    }

    public static void main(String[] args) {
        Bulkable a = new Entry();
        Bulkable b = new Other();

        Class classOfA = a.getClass();
        Class classOfB = b.getClass();

        say("notNull", Boolean.valueOf(classOfA != null && classOfB != null));
        say("stable", Boolean.valueOf(classOfA == a.getClass()));
        say("distinct", Boolean.valueOf(classOfA != classOfB));
        say("hashStable", Boolean.valueOf(classOfA.hashCode() == a.getClass().hashCode()));
        say("equalsSelf", Boolean.valueOf(classOfA.equals(a.getClass())));

        // "class is " + cl -- the concatenation that printed "null" in the report. This
        // goes through StringBuilder.append(Object), i.e. a virtual toString dispatch on
        // a Class object.
        String concatenated = "class is " + classOfA;
        say("concatNotNull", Boolean.valueOf(concatenated != null));
        say("concatHasClass", Boolean.valueOf(!"class is null".equals(concatenated)
                && concatenated.length() > "class is ".length()));
        say("nameNotEmpty", Boolean.valueOf(classOfA.getName() != null
                && classOfA.getName().length() > 0));
        say("namesDiffer", Boolean.valueOf(!classOfA.getName().equals(classOfB.getName())));

        HashMap classCode = new HashMap();
        classCode.put(classOfA, Byte.valueOf((byte) 1));
        classCode.put(classOfB, Byte.valueOf((byte) 2));
        say("mapLookupA", classCode.get(a.getClass()));
        say("mapLookupB", classCode.get(b.getClass()));
        say("mapSize", Integer.valueOf(classCode.size()));
        say("staticClass", Boolean.valueOf(LiteralHolder.ENTRY == classOfA));
        say("staticMetaClass", Boolean.valueOf(LiteralHolder.META == Class.class));
        say("staticArrayClass", Boolean.valueOf(LiteralHolder.ARRAY == int[].class));
        // Keep generated reference-array descriptors in the native fixture too.
        say("classArray1", Boolean.valueOf(Class[].class.isArray()));
        say("classArray2", Boolean.valueOf(Class[][].class.isArray()));
        say("classArray3", Boolean.valueOf(Class[][][].class.isArray()));
        say("entryArray1", Boolean.valueOf(Entry[].class.isArray()));
        say("entryArray2", Boolean.valueOf(Entry[][].class.isArray()));
        say("entryArray3", Boolean.valueOf(Entry[][][].class.isArray()));

        // A class object is a java.lang.Class before and after somebody asked an
        // instance for it, and so is the class of an array and of Class itself.
        typeOfClassObject("asked", classOfA);
        typeOfClassObject("neverAsked", NeverAsked.class);
        NeverAsked now = new NeverAsked();
        say("sameWhenAsked", Boolean.valueOf(now.getClass() == NeverAsked.class));
        typeOfClassObject("askedLater", NeverAsked.class);
        typeOfClassObject("meta", Class.class);
        typeOfClassObject("metaAsked", classOfA.getClass());
        typeOfClassObject("primitiveArray", int[].class);
        typeOfClassObject("primitiveArrayAsked", new int[1].getClass());
        typeOfClassObject("objectArray", Entry[].class);
        typeOfClassObject("objectArrayAsked", new Entry[1].getClass());
        typeOfClassObject("string", "text".getClass());
        typeOfClassObject("boxed", Integer.valueOf(7).getClass());
        typeOfClassObject("interface", Bulkable.class);

        // An array of primitives is an array, not a primitive.
        Object ints = new int[1];
        say("intsDimensionsDiffer", Boolean.valueOf(!int[].class.getName().equals(int[][].class.getName())
                && !int[][].class.getName().equals(int[][][].class.getName())));
        say("intsPrimitive", Boolean.valueOf(int[].class.isPrimitive()));
        // Nor is there a constructor to call, or a loader of its own.
        String made;
        try {
            made = "made " + int[].class.newInstance();
        } catch (InstantiationException expected) {
            made = "refused";
        } catch (IllegalAccessException other) {
            made = "" + other;
        }
        say("intsMade", made);
        say("intsLoader", Boolean.valueOf(int[].class.getClassLoader() == null && int[][].class.getClassLoader() == null));
        say("objectsLoader", Boolean.valueOf(Entry[].class.getClassLoader() != null));
        say("intsInstance", Boolean.valueOf(int[].class.isInstance(ints)));
        say("intsNotLongs", Boolean.valueOf(long[].class.isInstance(ints)));
        say("intsNotDeep", Boolean.valueOf(int[][].class.isInstance(ints)));
        say("intsAssignable", Boolean.valueOf(int[].class.isAssignableFrom(ints.getClass())));
        say("objectFromInts", Boolean.valueOf(Object.class.isAssignableFrom(int[].class)));
        say("intsFromLongs", Boolean.valueOf(int[].class.isAssignableFrom(long[].class)));

        // The reporter's failure only showed up while a dictionary load was allocating
        // hard, so re-check every invariant under churn instead of once at startup.
        int failures = 0;
        StringBuilder scratch = new StringBuilder();
        for (int i = 0; i < 200000; i++) {
            Bulkable fresh = (i & 1) == 0 ? (Bulkable) new Entry() : (Bulkable) new Other();
            Class cls = fresh.getClass();
            if (cls == null) {
                failures++;
                continue;
            }
            if (cls != (((i & 1) == 0) ? classOfA : classOfB)) {
                failures++;
            }
            if (classCode.get(cls) == null) {
                failures++;
            }
            scratch.setLength(0);
            scratch.append("pad").append(i).append(cls);
        }
        say("churnFailures", Integer.valueOf(failures));

        System.out.println(OUT.toString());
        System.out.println("DONE");
    }
}
