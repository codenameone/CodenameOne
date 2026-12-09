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

/// A [BlobFolder] whose service reports what changed since the last look, so a poll
/// costs one small request instead of a listing of every file: Drive's `changes.list`
/// from a `startPageToken`, Graph's `/delta`.
public interface IncrementalFolder extends BlobFolder {
    /// Brings a view of the folder up to date. The first call fills it from a full
    /// listing and remembers where the service's change feed stands; every later call
    /// applies only what was added, replaced, renamed or removed since then.
    ///
    /// #### Parameters
    ///
    /// - `view`: the folder's files by name, kept by the caller between calls
    ///
    /// #### Throws
    ///
    /// - `IOException`: the service could not be reached; the view is left as it was
    ///   and the next call asks again from the same point
    void update(Map<String, Blob> view) throws IOException;
}
