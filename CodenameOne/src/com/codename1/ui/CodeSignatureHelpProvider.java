/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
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
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */
package com.codename1.ui;

import com.codename1.util.SuccessCallback;

/// Supplies signature help to a `CodeEditor`: while the caret is inside the parentheses of a
/// call, the editor shows the signature the provider gives above the line, and asks again as
/// arguments are typed.
public interface CodeSignatureHelpProvider {
    /// Asks for the signature of the call the caret is in. Implementations must eventually invoke
    /// `result.onSucess(text)`, possibly asynchronously; null or an empty string hides the help.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor asking
    ///
    /// - `code`: the full editor text
    ///
    /// - `offset`: the caret offset
    ///
    /// - `argumentIndex`: the 0-based index of the argument the caret is in
    ///
    /// - `result`: receives the signature
    void getSignatureHelp(CodeEditor editor, String code, int offset, int argumentIndex,
                          SuccessCallback<String> result);
}
