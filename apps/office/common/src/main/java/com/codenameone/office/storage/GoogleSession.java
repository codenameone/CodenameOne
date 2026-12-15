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
package com.codenameone.office.storage;

import java.io.IOException;
import java.util.Map;

/// Google Drive on a signed-in Google web session, one operation at a time. Every call is
/// an operation of `google-drive-ops.js` (`account`, `list`, `revision`, `export`,
/// `update`, `create`; see the README beside it), carried by a `GoogleTransport`.
public interface GoogleSession {
    /// Runs one operation.
    ///
    /// #### Parameters
    ///
    /// - `op`: the operation's name
    /// - `args`: its arguments: strings, numbers, booleans, lists and maps
    ///
    /// #### Returns
    ///
    /// the operation's result
    ///
    /// #### Throws
    ///
    /// - `IOException`: `GoogleWebSession.SignedOut` when Google wants a sign-in,
    ///   `RevisionConflictException` on a conflict, `CloudException` for Google's refusal
    Map<String, Object> call(String op, Map<String, Object> args) throws IOException;
}
