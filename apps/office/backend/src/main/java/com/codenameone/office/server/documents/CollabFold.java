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
package com.codenameone.office.server.documents;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/// Writes a live document's collaborative state into its stored Office file.
///
/// The server cannot render a part (that needs the app's editors), but it does not
/// have to: an Office file carries its collaborative state beside its parts
/// (`collab.snapshot` and `collab.log`), and the app opens a file that has one from
/// that state, not from the parts. So a stored file whose `collab.snapshot` is the
/// server's snapshot opens with every edit the log ever held, whoever downloads it --
/// a public link, an export, an LTI submission, a device opening it offline.
///
/// Only a plain Office file (a zip with a manifest) is rewritten. A file sealed with
/// a password, an end-to-end encrypted document's ciphertext, or content in any other
/// format is left exactly as it is.
final class CollabFold {
    /// The entry the snapshot is kept in; the app's `OfficeFile.COLLAB_SNAPSHOT`.
    static final String SNAPSHOT_ENTRY = "collab.snapshot";
    private static final String MANIFEST = "manifest.txt";

    private CollabFold() {
    }

    /// The stored content with `snapshot` as its collaborative state.
    ///
    /// #### Parameters
    ///
    /// - `base64`: the stored content
    /// - `snapshot`: the server's snapshot of the document
    ///
    /// #### Returns
    ///
    /// the new content in Base64, or null when there is nothing to write: the content
    /// is not a plain Office file, or already holds this snapshot
    static String withSnapshot(String base64, String snapshot) throws IOException {
        if (base64 == null || base64.isEmpty() || snapshot == null || snapshot.isEmpty()) {
            return null;
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException notBase64) {
            return null;
        }
        if (raw.length < 4 || raw[0] != 'P' || raw[1] != 'K' || raw[2] != 3 || raw[3] != 4) {
            return null;
        }
        Map<String, byte[]> entries = read(raw);
        if (entries == null || !entries.containsKey(MANIFEST)) {
            return null;
        }
        byte[] wanted = snapshot.getBytes(StandardCharsets.UTF_8);
        byte[] had = entries.get(SNAPSHOT_ENTRY);
        if (java.util.Arrays.equals(had, wanted)) { // null-safe: a missing entry differs
            return null;
        }
        // collab.log stays: the app merges the snapshot and then the log, and drops
        // every operation the snapshot's version vector already covers
        entries.put(SNAPSHOT_ENTRY, wanted);
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length + wanted.length);
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /// The snapshot a stored Office file carries, or null.
    ///
    /// #### Parameters
    ///
    /// - `base64`: the stored content
    ///
    /// #### Returns
    ///
    /// the text of its `collab.snapshot` entry
    static String snapshotOf(String base64) throws IOException {
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException notBase64) {
            return null;
        }
        Map<String, byte[]> entries = read(raw);
        byte[] s = entries == null ? null : entries.get(SNAPSHOT_ENTRY);
        return s == null ? null : new String(s, StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> read(byte[] raw) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(raw))) {
            byte[] buf = new byte[8192];
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                for (int n = zip.read(buf); n > 0; n = zip.read(buf)) {
                    body.write(buf, 0, n);
                }
                entries.put(e.getName(), body.toByteArray());
            }
        } catch (java.util.zip.ZipException damaged) {
            return null;
        }
        return entries;
    }
}
