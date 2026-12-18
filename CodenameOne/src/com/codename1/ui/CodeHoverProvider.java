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
package com.codename1.ui;

import com.codename1.util.SuccessCallback;

/// Supplies hover documentation to a `CodeEditor`: the text shown in a popup when the mouse
/// rests on a word, or the word is long-pressed on a touch screen.
///
/// #### Example
///
/// ```java
/// CodeEditor editor = new CodeEditor();
/// Map<String, String> docs = new HashMap<>();
/// editor.setHoverProvider((ed, code, offset, result) -> {
///     result.onSucess(docs.get(code.substring(offset, Math.min(code.length(), offset + 1))));
/// });
/// ```
public interface CodeHoverProvider {
    /// Asks for the documentation at an offset. Implementations must eventually invoke
    /// `result.onSucess(text)`, possibly asynchronously; null or an empty string shows nothing.
    /// The text may span several lines.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor asking
    ///
    /// - `code`: the full editor text
    ///
    /// - `offset`: the character offset under the pointer
    ///
    /// - `result`: receives the documentation
    void getHover(CodeEditor editor, String code, int offset, SuccessCallback<String> result);
}
