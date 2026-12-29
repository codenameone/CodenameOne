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
package com.codename1.appadvisor;

/// Where the window gets its review and makes its changes.
///
/// Every answer is a JSON document; one that could not be given has a single member, `error`.
/// No call may come from the EDT: a review reads the whole application.
public interface AdvisorService {
    /// The review; `again` reads the project from the disk once more.
    String report(boolean again);

    /// The review as a Markdown checklist.
    String markdown();

    /// What [#apply] would change: `{file, removed, added}`. A null value removes the hint.
    String preview(String hint, String value);

    /// Changes a build hint in the project's settings.
    String apply(String hint, String value);

    /// Accepts a finding, with the reason a reviewer would get.
    String accept(String id, String where, String reason);

    /// A file for the editor: `{path, text, line, language, there, undo, suggested, suggestedLine}`.
    /// `finding` is a number in the report's `checks`, or -1.
    String edit(String path, int line, int finding);

    /// The text with the suggested code of a finding put in at `offset`: `{text, line}`.
    String insert(int finding, String text, int offset);

    /// The compiler's errors in a text that is not saved: `{errors: [{path, line, column, message}]}`.
    String check(String path, String text);

    /// Writes a text over a file that still has `base`, and compiles it: `{errors, needsBuild}`.
    String save(String path, String base, String text);

    /// Takes the last change of a file back; answers like [#save].
    String undo(String path);

    /// Fills the transparent pixels of the icon; answers like [#save].
    String fillIcon(String path);

    /// What can be written at `offset`: `{items: [{shown, inserted, type, detail}]}`.
    String complete(String path, String text, int offset);

    /// The project's directory.
    String root();
}
