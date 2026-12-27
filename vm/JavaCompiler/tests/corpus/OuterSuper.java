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
/** Outer.super.m(), and the protected m() Outer inherits, from anonymous and local classes: through a synthetic accessor. */
public class OuterSuper {
    static class Base {
        String who(int n, long l) { return "base " + n + " " + l; }
        double twice(double d) { return d * 2; }
    }
    static class Derived extends Base {
        String who(int n, long l) { return "derived " + n; }
        double twice(double d) { return -1; }
        String viaInner() {
            Runnable r = new Runnable() {
                public void run() {
                    System.out.println(Derived.super.who(3, 4L) + " / " + Derived.super.twice(1.5));
                }
            };
            r.run();
            class Local {
                String go() { return Derived.super.who(7, 8L); }
            }
            return new Local().go() + " | " + who(1, 1L);
        }
    }
    static class Items extends java.util.ArrayList<String> {
        protected void removeRange(int from, int to) {
            super.removeRange(from, to);
            System.out.println("removed " + (to - from));
        }
    }
    static class Plain extends java.util.ArrayList<String> {
        void cut(final java.util.ArrayList<String> out) {
            new Runnable() {
                public void run() {
                    removeRange(0, 2);
                    Runnable again = () -> removeRange(0, 1);
                    again.run();
                    Plain.super.removeRange(0, 1);
                    out.addAll(Plain.this);
                }
            }.run();
        }
    }
    static class Loud extends Plain {
        protected void removeRange(int from, int to) {
            System.out.println("loud " + from + " " + to);
            super.removeRange(from, to);
        }
    }
    public static void main(String[] args) {
        for (Plain p : new Plain[] {new Plain(), new Loud()}) {
            p.addAll(java.util.Arrays.asList("a", "b", "c", "d", "e"));
            java.util.ArrayList<String> out = new java.util.ArrayList<String>();
            p.cut(out);
            System.out.println(out);
        }
        Items items = new Items();
        items.add("x");
        items.removeRange(0, 1);
        System.out.println(new Derived().viaInner());
    }
}
