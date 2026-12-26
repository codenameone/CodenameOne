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
package com.codename1.script;

/// An application object scripts can use: `office.sheet.value("A1")` reads member `sheet`
/// of the object bound to `office`, then calls its member `value`.
///
/// Members are looked up by the name the script uses, so this is how an application
/// decides exactly what scripts may reach; nothing else of the application is visible to
/// them.
public interface ScriptObject {
    /// A member: a value, a nested object or a `ScriptFunction`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the member name
    ///
    /// #### Returns
    ///
    /// the member, or null when there is none
    Object getMember(String name);

    /// Assigns a member.
    ///
    /// #### Parameters
    ///
    /// - `name`: the member name
    ///
    /// - `value`: the script value
    ///
    /// #### Returns
    ///
    /// false when the member cannot be assigned, which the script sees as an error
    boolean setMember(String name, Object value);
}
