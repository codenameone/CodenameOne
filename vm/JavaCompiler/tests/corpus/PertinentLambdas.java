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
/**
 * An explicitly typed lambda and an exact method reference are pertinent to
 * applicability (JLS 15.12.2.2): their parameter types rule out overloads that
 * arity alone leaves ambiguous. The shapes the Python transpiler emits.
 */
public class PertinentLambdas {
    interface Arr { Object run(Object[] a); }
    interface One { Object run(Object a); }
    interface Mod { void exec(String m); }
    interface Idx { void exec(int i); }
    interface Gen<T> { Object run(T t); }

    static String f(Arr a) { return "Arr " + a.run(new Object[] {"x"}); }
    static String f(One o) { return "One " + o.run("y"); }
    static String g(Mod m) { m.exec("s"); return "Mod"; }
    static String g(Idx i) { i.exec(7); return "Idx"; }
    static String h(Gen<String> g) { return "Gen " + g.run("z"); }
    static String h(Arr a) { return "Arr"; }

    static void load(int i) { System.out.println("load " + i); }
    static void named(String s) { System.out.println("named " + s); }

    public static void main(String[] args) {
        System.out.println(f((Object a) -> a));
        System.out.println(f((Object[] a) -> a.length));
        System.out.println(g(PertinentLambdas::load));
        System.out.println(g(PertinentLambdas::named));
        System.out.println(h((String s) -> s.length()));
    }
}
