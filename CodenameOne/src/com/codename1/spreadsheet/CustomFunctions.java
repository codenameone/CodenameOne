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
package com.codename1.spreadsheet;

/// Functions an application adds to formulas, such as ones a user wrote in a script.
/// The evaluator asks for a name only when it is not one of the built-in functions, so
/// a custom function can never change what `SUM` means.
///
/// Arguments arrive evaluated: a single cell as its value (`Double`, `String`,
/// `Boolean`, `CellError`, or null for an empty cell), a range as an `Object[][]` of
/// such values. The array ends at the last row and column of the sheet that hold
/// anything, so `A:A` is as long as the data and not a million rows. The result must be one of those value types, or an `Object[][]`.
public interface CustomFunctions {
    /// Whether `name` is a function here.
    ///
    /// #### Parameters
    ///
    /// - `name`: the function name, upper case as the parser leaves it
    ///
    /// #### Returns
    ///
    /// true to have `call` evaluate it
    boolean has(String name);

    /// Evaluates the function.
    ///
    /// #### Parameters
    ///
    /// - `name`: the upper case name
    /// - `args`: the evaluated arguments
    ///
    /// #### Returns
    ///
    /// the result; a `CellError` to fail
    Object call(String name, Object[] args);
}
