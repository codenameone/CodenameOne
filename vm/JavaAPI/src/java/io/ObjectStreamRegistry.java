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
package java.io;

/// What the object streams would ask reflection for. The translator replaces
/// this class (see `RuntimeLowering`) with one that knows every [Externalizable]
/// class of the application; this body is what the sources compile against.
final class ObjectStreamRegistry {
    private ObjectStreamRegistry() {
    }

    /// The `serialVersionUID` a class declares, as an array of one, or null when
    /// it declares none, is not [Externalizable], or needs what the streams do
    /// not do: an enum, or a class with `writeReplace` or `readResolve`.
    static long[] uid(Class type) {
        return null;
    }

    /// The binary name of an [Externalizable] class, `Outer$Inner`, which is
    /// what a stream holds; `Class.getName` has a dot there on this runtime.
    static String name(Class type) {
        return null;
    }

    /// The [Externalizable] class of that binary name, or null.
    static Class find(String name) {
        return null;
    }

    /// A new instance, from the public constructor without parameters, or null
    /// when the class has none.
    static Object create(Class type) {
        return null;
    }
}
