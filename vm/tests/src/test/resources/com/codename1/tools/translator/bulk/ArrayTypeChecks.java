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

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicReference;

/// Casts and `instanceof` tests on a reference array type the program never
/// allocates. The translator emits an array class's id only for a type
/// something names, and a `CHECKCAST` or `INSTANCEOF` names one as much as
/// an allocation does: the generated C once compared against an id it never
/// declared and failed to compile.
///
/// And arrays sized in fewer dimensions than they have. `new int[6][5][]` is a
/// rank-three array with two sizes on the stack; the translator chose the
/// allocator from the sizes and made an `int[][]`, whose rows hold ints. A
/// reference stored in a row wrote past its end and the collector never marked
/// it, so ML-DSA key generation (`MlDsa65.expandA`) failed on iOS with whatever
/// exception the recycled memory happened to produce.
public final class ArrayTypeChecks {
    private ArrayTypeChecks() {
    }

    /// Never instantiated, and no array of it is ever made.
    static final class NeverAllocated {
    }

    private static Object pick(int i) {
        return i == 0 ? (Object) "text" : (Object) new Object[] {"a"};
    }

    private static Object nothing() {
        return null;
    }

    // garbage enough to make the collector run and hand freed memory back out
    private static int churn() {
        int sum = 0;
        for (int i = 0; i < 20000; i++) {
            int[] junk = new int[16 + (i & 31)];
            junk[0] = i;
            sum += junk[0] & 1;
        }
        System.gc();
        return sum;
    }

    public static void run() {
        Bulk.check("ArrayType.partlySizedRank", () -> {
            int[][][] ints = new int[3][4][];
            Object row = ints[1];
            Bulk.p("intRowIsRank2", row instanceof int[][]);
            Bulk.p("intRowIsRank1", row instanceof int[]);
            Bulk.p("intRows", ints.length + "x" + ints[2].length);
            Bulk.p("intUnsized", ints[2][3] == null);
            String[][][] strings = new String[2][3][];
            Object srow = strings[0];
            Bulk.p("stringRowIsRank2", srow instanceof String[][]);
            Bulk.p("stringRowIsRank1", srow instanceof String[]);
            strings[1][2] = new String[] {"kept"};
            Bulk.p("stringLeaf", strings[1][2][0]);
        });
        Bulk.check("ArrayType.partlySizedRankKeepsWhatItHolds", () -> {
            int[][][] a = new int[6][5][];
            for (int r = 0; r < 6; r++) {
                for (int s = 0; s < 5; s++) {
                    int[] p = new int[256];
                    p[255] = r * 10 + s;
                    a[r][s] = p;
                }
            }
            churn();
            long sum = 0;
            for (int r = 0; r < 6; r++) {
                for (int s = 0; s < 5; s++) {
                    sum = sum * 31 + a[r][s].length + a[r][s][255];
                }
            }
            Bulk.p("sum", sum);
        });
        Bulk.check("ArrayType.instanceofNeverAllocated", () -> {
            Bulk.p("string", pick(0) instanceof NeverAllocated[]);
            Bulk.p("objects", pick(1) instanceof NeverAllocated[]);
            Bulk.p("objects2d", pick(1) instanceof NeverAllocated[][]);
        });
        Bulk.check("ArrayType.castNull", () -> {
            Object none = nothing();
            NeverAllocated[] a = (NeverAllocated[]) none;
            NeverAllocated[][] b = (NeverAllocated[][]) none;
            Bulk.p("a", a == null);
            Bulk.p("b", b == null);
        });
        // javac infers Serializable[] for the varargs array, so every element has to be
        // one: the store threw ArrayStoreException for the String (issue 6524).
        Bulk.check("ArrayType.varargsOfMixedTypes", () -> {
            Bulk.p("string and int", String.valueOf(Arrays.asList("a", 1)));
            Bulk.p("boolean and char", String.valueOf(Arrays.asList(true, 'c', 2L, 1.5)));
            Bulk.p("lists", String.valueOf(Arrays.asList(new ArrayList<String>(), "b")));
            Serializable[] array = {"a", 1, 'c', true, new HashMap<String, String>(), new Date(0)};
            Bulk.p("length", array.length);
        });
        Bulk.check("ArrayType.serializableTypes", () -> {
            Object[] all = {"s", 1, 1L, 1.0, 1f, (short) 1, (byte) 1, 'c', true, new StringBuilder(),
                new StringBuffer(), new Exception("e"), String.class, Thread.State.NEW, new int[0], new String[0],
                new ArrayList<String>(), new LinkedList<String>(), new Vector<String>(),
                new ArrayDeque<String>(), new PriorityQueue<String>(), new HashMap<String, String>(),
                new LinkedHashMap<String, String>(), new TreeMap<String, String>(), new Hashtable<String, String>(),
                new IdentityHashMap<String, String>(), new HashSet<String>(), new LinkedHashSet<String>(),
                new TreeSet<String>(), new BitSet(), new Date(0), new Random(1), Locale.getDefault(),
                Calendar.getInstance(), TimeZone.getTimeZone("GMT"), new AtomicReference<String>(),
                Instant.EPOCH, LocalDate.of(2024, 1, 1), LocalTime.NOON, LocalDateTime.of(2024, 1, 1, 0, 0),
                Duration.ZERO, Period.ZERO, ZoneOffset.UTC, Instant.EPOCH.atZone(ZoneOffset.UTC),
                Instant.EPOCH.atOffset(ZoneOffset.UTC), new Object(), new Thread()};
            for (int i = 0; i < all.length; i++) {
                Bulk.p(String.valueOf(i), all[i] instanceof Serializable);
            }
            Object[] arrays = {new int[0], new long[1][1], new String[0], new Object[2][2]};
            for (int i = 0; i < arrays.length; i++) {
                Bulk.p("array " + i, (arrays[i] instanceof Cloneable) + " " + (arrays[i] instanceof Serializable)
                        + " " + (arrays[i] instanceof Cloneable[]) + " " + (arrays[i] instanceof Serializable[])
                        + " " + (arrays[i] instanceof Comparable));
            }
        });
    }
}
