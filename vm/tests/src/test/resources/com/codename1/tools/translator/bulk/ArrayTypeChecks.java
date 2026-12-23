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
    }
}
