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

/// The Java object that stands for an instance of a Python class extending a
/// Java class (`class Dot(Component)`). The transpiler generates one such
/// subclass per Java base, in the program's `JavaInterop`: Java code sees the
/// peer, Python code sees its own object, and each method the peer overrides
/// calls the Python method of that name when the Python class defines one.
///
/// [JavaBridge#toPy] hands back the Python object for a peer and
/// [PyInstance#toJava] the peer for the Python object, so the two are one
/// value on each side of the bridge.
public interface PyPeer {
    /// The Python object this peer stands for.
    Object cn1Python();

    /// The next override entered, which must be `name`, runs the Java
    /// superclass's method instead of the Python one: what `super().name()`
    /// in the Python class means.
    void cn1Super(String name);

    /// Whether the peer answers `name` itself: one of the protected methods
    /// of its Java base, which the bridge's member dispatch, written outside
    /// the base's package, cannot call.
    boolean cn1Has(String name);

    /// Calls the protected method `name` on this peer with `args`, already
    /// converted to Python values; what it returns, as a Python value.
    Object cn1Call(String name, Object[] args);
}
