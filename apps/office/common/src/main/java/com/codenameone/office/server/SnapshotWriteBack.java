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
package com.codenameone.office.server;

import com.codename1.collab.CollabDocument;
import com.codename1.collab.OpCodec;

import java.io.IOException;

/// Writes an end-to-end encrypted live document back to the server as its content.
///
/// For a document the server may read, the server itself folds the live session's
/// operations into the stored file (`Documents.fold` in the backend). An end-to-end
/// encrypted document's operations reach it only sealed, so it cannot: there the
/// owner's app writes the file back, sealed under the document key, with the
/// session's snapshot in it. That is what a member's device then finds when it loads
/// the content without the session, and what the content stays at after a key
/// rotation re-seals it.
///
/// Only the owner writes: two members writing would each overwrite the other's copy
/// with whatever their own device had. A write happens when the session's version
/// vector moved since the last one, at most every [#INTERVAL] milliseconds while the
/// session is open and once more when the owner leaves it. An owner device that is
/// behind writes a snapshot missing the newest edits until its next write; the live
/// session, which every member opens the document through, is never affected.
public final class SnapshotWriteBack {
    /// How often an open session is written back, at most: two minutes.
    public static final int INTERVAL = 120000;

    /// Saves the document as it is now.
    public interface Writer {
        /// Writes the document, sealed, as the server's content.
        ///
        /// #### Throws
        ///
        /// - `IOException`: when the save fails; the next turn tries again
        void write() throws IOException;
    }

    private final Writer writer;
    private String written;

    /// A write-back through `writer`.
    ///
    /// #### Parameters
    ///
    /// - `writer`: what saves the document
    public SnapshotWriteBack(Writer writer) {
        this.writer = writer;
    }

    /// Writes the document back when `doc` holds edits the last write did not.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the session's document, or null before the session started
    ///
    /// #### Returns
    ///
    /// true when it wrote
    public boolean writeIfChanged(CollabDocument doc) {
        if (doc == null) {
            return false;
        }
        String version = OpCodec.encodeVersion(doc.getVersion());
        if (version.equals(written)) {
            return false;
        }
        try {
            writer.write();
        } catch (IOException e) {
            // kept: the version is not recorded, so the next turn writes again
            com.codename1.io.Log.e(e);
            return false;
        }
        written = version;
        return true;
    }

    /// Records `doc`'s state as already written, as it is when the session opens from
    /// the stored content.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the session's document
    public void markWritten(CollabDocument doc) {
        written = doc == null ? null : OpCodec.encodeVersion(doc.getVersion());
    }
}
