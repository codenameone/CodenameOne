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
package com.codename1.impl.interp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// A pushed record's equals, hashCode and toString are invokedynamics of
/// ObjectMethods.bootstrap, which neither device can spin at run time;
/// InterpLambdaDesugar replaces each with a generated static helper. The JVM is
/// the oracle, as in InterpConformanceTest: every component kind, the NaN and
/// signed-zero rules, null components, nested records, arrays (identity) and
/// hashed collections must answer exactly as the JDK does.
///
/// Records need javac 16+, so this runs on the JDK 17 and 21 legs and is
/// skipped on 8.
class InterpRecordConformanceTest {

    private static int javaVersion() {
        String v = System.getProperty("java.specification.version", "1.8");
        return v.startsWith("1.") ? Integer.parseInt(v.substring(2)) : Integer.parseInt(v);
    }

    private static void conforms(String className, String source) throws Exception {
        assumeTrue(javaVersion() >= 16, "records need javac 16+");
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth(className, source);
        assertEquals(r[0].output, r[1].output, "stdout differs for " + className
                + "\n--- jvm ---\n" + r[0] + "\n--- interpreter ---\n" + r[1]);
        assertEquals(String.valueOf(r[0].failure), String.valueOf(r[1].failure),
                "failure differs for " + className
                        + "\n--- jvm ---\n" + r[0] + "\n--- interpreter ---\n" + r[1]);
    }

    @Test
    void everyPrimitiveComponent() throws Exception {
        conforms("RecPrims", "public class RecPrims {"
                + " record P(boolean z, byte b, short s, char c, int i, long j, float f, double d) {}"
                + " public static void main(String[] a) {"
                + "  P p = new P(true, (byte) -3, (short) 300, 'x', -7, 1L << 40, 1.5f, -2.25);"
                + "  P q = new P(true, (byte) -3, (short) 300, 'x', -7, 1L << 40, 1.5f, -2.25);"
                + "  P r = new P(false, (byte) -3, (short) 300, 'x', -7, 1L << 40, 1.5f, -2.25);"
                + "  System.out.println(p); System.out.println(p.hashCode());"
                + "  System.out.println(p.equals(q)); System.out.println(p.equals(r));"
                + "  System.out.println(r.hashCode()); System.out.println(p.equals(null));"
                + "  System.out.println(p.equals(\"P\"));"
                + " }}");
    }

    @Test
    void nanAndSignedZero() throws Exception {
        conforms("RecFloats", "public class RecFloats {"
                + " record F(float f, double d) {}"
                + " public static void main(String[] a) {"
                + "  F nan1 = new F(Float.NaN, Double.NaN);"
                + "  F nan2 = new F(Float.intBitsToFloat(0x7fc00001), Double.longBitsToDouble(0x7ff8000000000001L));"
                + "  System.out.println(nan1.equals(nan2)); System.out.println(nan1.hashCode() == nan2.hashCode());"
                + "  F pz = new F(0.0f, 0.0); F nz = new F(-0.0f, -0.0);"
                + "  System.out.println(pz.equals(nz)); System.out.println(pz.hashCode()); System.out.println(nz.hashCode());"
                + "  System.out.println(nan1); System.out.println(nz);"
                + "  System.out.println(new F(Float.POSITIVE_INFINITY, Double.MIN_VALUE));"
                + " }}");
    }

    @Test
    void referencesNullsNestingAndArrays() throws Exception {
        conforms("RecRefs", "public class RecRefs {"
                + " record Name(String first, String last) {}"
                + " record Person(Name name, Integer age, int[] scores) {}"
                + " public static void main(String[] a) {"
                + "  int[] s = {1, 2};"
                + "  Person p = new Person(new Name(\"Ada\", null), null, s);"
                + "  Person q = new Person(new Name(\"Ada\", null), null, s);"
                + "  Person r = new Person(new Name(\"Ada\", null), null, new int[] {1, 2});"
                + "  System.out.println(p.equals(q)); System.out.println(p.equals(r));"
                + "  System.out.println(p.hashCode() == q.hashCode());"
                + "  System.out.println(p.name()); System.out.println(p.name().hashCode());"
                + "  System.out.println(new Name(null, null).hashCode());"
                + "  System.out.println(new Name(null, null));"
                + " }}");
    }

    @Test
    void emptyRecordAndHashedCollections() throws Exception {
        conforms("RecColl", "import java.util.*;"
                + " public class RecColl {"
                + " record Empty() {}"
                + " record Key(String k, long v) {}"
                + " public static void main(String[] a) {"
                + "  System.out.println(new Empty()); System.out.println(new Empty().hashCode());"
                + "  System.out.println(new Empty().equals(new Empty()));"
                + "  Set<Key> set = new HashSet<Key>();"
                + "  for (int i = 0; i < 50; i++) { set.add(new Key(\"k\" + (i % 10), i % 10)); }"
                + "  System.out.println(set.size());"
                + "  System.out.println(set.contains(new Key(\"k3\", 3)));"
                + "  Map<Key, String> m = new HashMap<Key, String>();"
                + "  m.put(new Key(\"a\", 1), \"one\");"
                + "  System.out.println(m.get(new Key(\"a\", 1)));"
                + " }}");
    }

    /// Several call sites of one record method share one generated helper; a
    /// second site must not get a different (or missing) one.
    @Test
    void manyCallSitesOfOneRecord() throws Exception {
        conforms("RecSites", "public class RecSites {"
                + " record R(int a, String b) {"
                + "  boolean same(R o) { return equals(o) && o.equals(this); }"
                + "  String twice() { return toString() + \"|\" + toString(); }"
                + " }"
                + " public static void main(String[] a) {"
                + "  R x = new R(1, \"y\");"
                + "  System.out.println(x.same(new R(1, \"y\")));"
                + "  System.out.println(x.twice());"
                + "  Object o = x; System.out.println(o.hashCode() == new R(1, \"y\").hashCode());"
                + " }}");
    }

    /// A record that overrides a member keeps its own; only the implicit ones
    /// are generated.
    @Test
    void explicitMembersWin() throws Exception {
        conforms("RecOverride", "public class RecOverride {"
                + " record R(int a) {"
                + "  public String toString() { return \"custom\" + a; }"
                + " }"
                + " public static void main(String[] a) {"
                + "  R r = new R(4); System.out.println(r); System.out.println(r.equals(new R(4)));"
                + "  System.out.println(r.hashCode());"
                + " }}");
    }
}
