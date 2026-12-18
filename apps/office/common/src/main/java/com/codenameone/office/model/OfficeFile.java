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
package com.codenameone.office.model;

import com.codename1.impl.office.ZipParts;
import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.util.StringUtil;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;

/// An Office file: one root part (a document, a workbook, a deck or a drawing) and any
/// number of embedded parts it refers to by id, kept together in one `.cn1office` zip.
///
/// Each part is stored in its kind's own native format (`cn1doc`, `xlsx`, `cn1slides`,
/// the art native format), so a part can be lifted out and opened by itself.
public final class OfficeFile implements VersionStore {
    /// The manifest entry: one line per part, `id kind`, the root first.
    static final String MANIFEST = "manifest.txt";
    static final String THUMBNAIL = "thumbnail.png";
    static final String ROOT = "root";

    private final Map<String, Part> parts = new LinkedHashMap<String, Part>();
    static final String COLLAB_LOG = "collab.log";
    /// The entry holding a `CollabDocument` snapshot the log continues from. An Office
    /// server writes it when it folds a live document's edits into the stored file
    /// (`CollabFold` in the backend), and a save from a session that started from such
    /// a snapshot keeps it, since that session's log lacks what the snapshot covers.
    static final String COLLAB_SNAPSHOT = "collab.snapshot";
    private String title;
    private String markup;
    private boolean confirmIdentity;
    private String bib;
    private String collabLog;
    private String collabSnapshot;
    private byte[] thumbnail;
    static final String MACROS = "macros/";
    private final Map<String, String> macros = new java.util.TreeMap<String, String>();
    private final Map<String, String> macroSignatures = new java.util.TreeMap<String, String>();
    static final String SIGNATURE = ".sig";
    private String idSuffix = "";
    private int nextId = 1;
    private String password;
    private final List<Version> versions = new ArrayList<Version>();
    // replica id -> the person behind it, so a version or a change can name a person
    private final Map<String, String> replicaNames = new java.util.TreeMap<String, String>();
    // signed approval records (SignedApproval#serialize), carried in the manifest so they
    // travel with the file and verify offline
    private final List<String> approvals = new ArrayList<String>();
    // while reading: the manifest number of each entry of versions, which a damaged or
    // skipped entry makes differ from its position
    private final List<Integer> versionIndex = new ArrayList<Integer>();
    static final String VERSIONS = "versions/";

    /// A part: its kind and its bytes in the kind's native format.
    public static final class Part {
        private final String id;
        private final PartKind kind;
        private byte[] data;

        Part(String id, PartKind kind, byte[] data) {
            this.id = id;
            this.kind = kind;
            this.data = data;
        }

        /// The part's id; the root's is `root`.
        ///
        /// #### Returns
        ///
        /// the id
        public String getId() {
            return id;
        }

        /// What the part is.
        ///
        /// #### Returns
        ///
        /// the kind
        public PartKind getKind() {
            return kind;
        }

        /// The part's content in its native format.
        ///
        /// #### Returns
        ///
        /// the bytes; callers must not change them
        public byte[] getData() {
            return data; //NOPMD MethodReturnsInternalArray - parts are large, copying each read is waste
        }

        void setData(byte[] data) {
            this.data = data;
        }
    }

    /// A new file whose root is an empty part of `kind`.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the root's kind
    ///
    /// - `title`: the title shown in the file list
    public OfficeFile(PartKind kind, String title) {
        this.title = title;
        parts.put(ROOT, new Part(ROOT, kind, kind.empty()));
    }

    private OfficeFile() {
    }

    /// The password the file is saved under, or null when it is saved in the clear.
    ///
    /// #### Returns
    ///
    /// the password or null
    public String getPassword() {
        return password;
    }

    /// Sets the password `toBytes` seals the file with; null or empty removes it.
    ///
    /// #### Parameters
    ///
    /// - `value`: the password
    public void setPassword(String value) {
        password = value == null || value.length() == 0 ? null : value;
    }

    @Override
    public List<Version> getVersions() {
        return new ArrayList<Version>(versions);
    }

    @Override
    public void addVersion(Version v) {
        versions.add(v);
    }

    /// Records the person behind a collaboration replica, kept in the file so versions and
    /// changes made on that replica name them later, on any device.
    ///
    /// #### Parameters
    ///
    /// - `replica`: the replica id
    ///
    /// - `name`: the person's display name; null or empty is ignored
    public void putReplicaName(String replica, String name) {
        if (replica == null || name == null || replica.length() == 0 || replica.indexOf(' ') >= 0) {
            return;
        }
        String n = name.replace('\n', ' ').trim();
        if (n.length() > 0) {
            replicaNames.put(replica, n);
        }
    }

    /// Adds a signed approval record, the single line `SignedApproval.serialize` wrote.
    ///
    /// #### Parameters
    ///
    /// - `record`: the record; one with a line break is ignored
    public void addApproval(String record) {
        if (record != null && record.length() > 0 && record.indexOf('\n') < 0 && record.indexOf('\r') < 0) {
            approvals.add(record);
        }
    }

    /// The signed approval records this file carries, oldest first.
    ///
    /// #### Returns
    ///
    /// a copy of the records
    public List<String> getApprovals() {
        return new ArrayList<String>(approvals);
    }

    /// The people behind replicas, as `putReplicaName` recorded them.
    ///
    /// #### Returns
    ///
    /// a copy of the replica-to-name map
    @Override
    public Map<String, String> getReplicaNames() {
        return new java.util.TreeMap<String, String>(replicaNames);
    }

    /// A file on its own has no session, so no replica of this device.
    ///
    /// #### Returns
    ///
    /// null
    @Override
    public String getLocalReplica() {
        return null;
    }

    /// Whether the document opens only after the person at the device proved who they
    /// are, with a fingerprint or a face.
    ///
    /// #### Returns
    ///
    /// true when it does
    public boolean isConfirmIdentity() {
        return confirmIdentity;
    }

    /// Makes the document open only after a biometric confirmation, on every device
    /// it is opened on. The setting is in the file, so it travels with it.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to ask
    public void setConfirmIdentity(boolean value) {
        confirmIdentity = value;
    }

    /// The markup format the document is restricted to.
    ///
    /// #### Returns
    ///
    /// "md", "adoc", "tex", or null for a full word-processing document
    public String getMarkup() {
        return markup;
    }

    /// Restricts the document to what a markup format can hold: "md" or "adoc", or null for
    /// a full word-processing document. Formatting the format cannot write is then refused
    /// rather than lost on save.
    ///
    /// #### Parameters
    ///
    /// - `value`: the format's file extension, or null
    public void setMarkup(String value) {
        markup = value;
    }

    /// The BibTeX database a LaTeX document was opened beside, or null.
    ///
    /// #### Returns
    ///
    /// the BibTeX source
    public String getBib() {
        return bib;
    }

    /// Records the BibTeX database a LaTeX document was opened beside.
    ///
    /// #### Parameters
    ///
    /// - `value`: the BibTeX source, or null
    public void setBib(String value) {
        bib = value;
    }

    /// The title shown for the file.
    ///
    /// #### Returns
    ///
    /// the title
    public String getTitle() {
        return title;
    }

    /// Changes the title.
    ///
    /// #### Parameters
    ///
    /// - `title`: the new title
    public void setTitle(String title) {
        this.title = title;
    }

    /// The collaboration log: every operation of the file's collaborative history,
    /// as `OpCodec.encodeAll` writes them. Null until the file becomes collaborative.
    ///
    /// #### Returns
    ///
    /// the log, or null
    public String getCollabLog() {
        return collabLog;
    }

    /// A picture of the first page, as PNG, which file lists show. It is
    /// written when the file is saved and plays no part in the content.
    ///
    /// #### Returns
    ///
    /// the PNG bytes, or null
    public byte[] getThumbnail() {
        return thumbnail == null ? null : thumbnail.clone();
    }

    /// Stores the first-page picture.
    ///
    /// #### Parameters
    ///
    /// - `png`: PNG bytes, or null for none
    public void setThumbnail(byte[] png) {
        thumbnail = png == null ? null : png.clone();
    }

    /// The snapshot the collaboration log continues from: the whole collaborative state
    /// as an Office server folded it, or null when the file has none. Opening the file
    /// merges it first and then the log.
    ///
    /// #### Returns
    ///
    /// the snapshot text, or null
    public String getCollabSnapshot() {
        return collabSnapshot;
    }

    /// Stores the snapshot the collaboration log continues from.
    ///
    /// #### Parameters
    ///
    /// - `snapshot`: text from `CollabDocument.snapshot()`, or null for none
    public void setCollabSnapshot(String snapshot) {
        collabSnapshot = snapshot;
    }

    /// Whether the file holds collaborative state, a log or a snapshot, which it is then
    /// opened from.
    ///
    /// #### Returns
    ///
    /// true when it does
    public boolean isCollaborative() {
        return collabLog != null || collabSnapshot != null && collabSnapshot.length() > 0;
    }

    /// Stores the collaboration log.
    ///
    /// #### Parameters
    ///
    /// - `log`: the encoded operations
    public void setCollabLog(String log) {
        collabLog = log;
    }

    /// Appends `suffix` to the ids of parts added from now on, so parts two
    /// collaborators add at once get different ids.
    ///
    /// #### Parameters
    ///
    /// - `suffix`: the suffix, or null for none
    public void setIdSuffix(String suffix) {
        idSuffix = suffix == null ? "" : suffix;
    }

    /// Adds or replaces a part under a known id, as a collaborator created it.
    ///
    /// #### Parameters
    ///
    /// - `id`: the part's id
    ///
    /// - `kind`: its kind
    ///
    /// - `data`: its content
    public void putPart(String id, PartKind kind, byte[] data) {
        Part p = parts.get(id);
        if (p != null && p.getKind() == kind) {
            p.setData(data);
        } else {
            parts.put(id, new Part(id, kind, data));
        }
    }

    /// The root part.
    ///
    /// #### Returns
    ///
    /// the root
    public Part getRoot() {
        return parts.get(ROOT);
    }

    /// A part by id.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    ///
    /// #### Returns
    ///
    /// the part, or null
    public Part getPart(String id) {
        return parts.get(id);
    }

    /// Every part, the root first.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<Part> getParts() {
        return new ArrayList<Part>(parts.values());
    }

    /// Adds an embedded part.
    ///
    /// #### Parameters
    ///
    /// - `kind`: its kind
    ///
    /// - `data`: its content, or null for an empty one
    ///
    /// #### Returns
    ///
    /// the new part
    public Part addPart(PartKind kind, byte[] data) {
        String id;
        do {
            id = "p" + nextId++ + idSuffix;
        } while (parts.containsKey(id));
        Part p = new Part(id, kind, data == null ? kind.empty() : data);
        parts.put(id, p);
        return p;
    }

    /// Replaces a part's content.
    ///
    /// #### Parameters
    ///
    /// - `id`: the part
    ///
    /// - `data`: the new content
    public void setPartData(String id, byte[] data) {
        Part p = parts.get(id);
        if (p == null) {
            throw new IllegalArgumentException("No part " + id);
        }
        p.setData(data);
    }

    /// Removes an embedded part; the root cannot be removed.
    ///
    /// #### Parameters
    ///
    /// - `id`: the part
    public void removePart(String id) {
        if (!ROOT.equals(id)) {
            parts.remove(id);
        }
    }

    /// Writes the file.
    ///
    /// #### Parameters
    ///
    /// - `out`: the stream, left open
    ///
    /// #### Throws
    ///
    /// - `IOException`: when writing fails
    public void write(OutputStream out) throws IOException {
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        StringBuilder manifest = new StringBuilder();
        manifest.append("title ").append(title == null ? "" : title.replace('\n', ' ')).append('\n');
        if (markup != null) {
            manifest.append("markup ").append(markup).append('\n');
        }
        if (confirmIdentity) {
            manifest.append("confirm-identity 1\n");
        }
        for (Part p : parts.values()) {
            manifest.append(p.getId()).append(' ').append(p.getKind().getId()).append('\n');
        }
        for (String a : approvals) {
            manifest.append("approval ").append(a).append('\n');
        }
        for (Map.Entry<String, String> e : replicaNames.entrySet()) {
            manifest.append("replica ").append(e.getKey()).append(' ').append(e.getValue()).append('\n');
        }
        for (int i = 0; i < versions.size(); i++) {
            Version v = versions.get(i);
            manifest.append("version ").append(i).append(' ').append(v.time).append(' ')
                    .append(v.name.replace('\n', ' ')).append('\n');
            manifest.append("versionkind ").append(i).append(' ').append(v.kind).append('\n');
            if (v.author != null) {
                manifest.append("versionby ").append(i).append(' ').append(v.author.replace('\n', ' ')).append('\n');
            }
            if (v.clock != null) {
                manifest.append("versionclock ").append(i).append(' ').append(v.clock).append('\n');
            }
        }
        zip.putNextEntry(new ZipEntry(MANIFEST));
        zip.write(manifest.toString().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
        for (Part p : parts.values()) {
            zip.putNextEntry(new ZipEntry("parts/" + p.getId()));
            zip.write(p.getData());
            zip.closeEntry();
        }
        for (Map.Entry<String, String> m : macros.entrySet()) {
            zip.putNextEntry(new ZipEntry(MACROS + m.getKey()));
            zip.write(m.getValue().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        for (Map.Entry<String, String> m : macroSignatures.entrySet()) {
            if (macros.containsKey(m.getKey())) {
                zip.putNextEntry(new ZipEntry(MACROS + m.getKey() + SIGNATURE));
                zip.write(m.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        for (int i = 0; i < versions.size(); i++) {
            zip.putNextEntry(new ZipEntry(VERSIONS + i));
            zip.write(versions.get(i).data);
            zip.closeEntry();
        }
        if (thumbnail != null) {
            zip.putNextEntry(new ZipEntry(THUMBNAIL));
            zip.write(thumbnail);
            zip.closeEntry();
        }
        if (collabSnapshot != null && collabSnapshot.length() > 0) {
            zip.putNextEntry(new ZipEntry(COLLAB_SNAPSHOT));
            zip.write(collabSnapshot.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        if (collabLog != null) {
            zip.putNextEntry(new ZipEntry(COLLAB_LOG));
            zip.write(collabLog.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        zip.finish();
    }

    /// The file's macros by name. A name ends in `.js` or `.py`, which picks the
    /// language; scripts travel inside the file, so whoever opens it gets them.
    ///
    /// #### Returns
    ///
    /// a copy, sorted by name
    public Map<String, String> getMacros() {
        return new java.util.TreeMap<String, String>(macros);
    }

    /// Adds or replaces a macro.
    ///
    /// #### Parameters
    ///
    /// - `name`: a name such as `totals.py`: letters, digits, `_` and `-`, then `.js` or `.py`
    /// - `source`: the script, or null to remove it
    public void putMacro(String name, String source) {
        if (!isMacroName(name)) {
            throw new IllegalArgumentException("Bad macro name " + name);
        }
        if (source == null) {
            macros.remove(name);
        } else {
            macros.put(name, source);
        }
    }

    /// The detached signature of a macro (`macros/<name>.sig`), or null.
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro name
    ///
    /// #### Returns
    ///
    /// the Base64 signature, or null when the macro is unsigned
    public String getMacroSignature(String name) {
        return macroSignatures.get(name);
    }

    /// Stores or, with null, removes a macro's detached signature.
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro name
    /// - `signature`: the Base64 signature, or null
    public void putMacroSignature(String name, String signature) {
        if (signature == null) {
            macroSignatures.remove(name);
        } else {
            macroSignatures.put(name, signature);
        }
    }

    /// Whether `name` is a valid macro name.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// true when it is
    public static boolean isMacroName(String name) {
        int ext = name == null ? 0 : name.endsWith(".java") ? 5 : name.endsWith(".js") || name.endsWith(".py") ? 3 : 0;
        if (ext == 0 || name.length() <= ext) {
            return false;
        }
        for (int i = 0; i < name.length() - ext; i++) {
            char c = name.charAt(i);
            boolean ok = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /// The file as bytes.
    ///
    /// #### Returns
    ///
    /// the zip
    ///
    /// #### Throws
    ///
    /// - `IOException`: when serialising fails
    public byte[] toBytes() throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        write(bo);
        return password == null ? bo.toByteArray() : FileCrypto.encrypt(bo.toByteArray(), password);
    }

    /// Reads a file written by `write`.
    ///
    /// #### Parameters
    ///
    /// - `in`: the stream
    ///
    /// #### Returns
    ///
    /// the file
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it is not an Office file
    public static OfficeFile read(InputStream in) throws IOException {
        Map<String, byte[]> entries = ZipParts.read(in, "Office file");
        byte[] m = entries.get(MANIFEST);
        if (m == null) {
            throw new IOException("Not an Office file: no manifest");
        }
        OfficeFile f = new OfficeFile();
        List<String> lines = StringUtil.tokenize(new String(m, StandardCharsets.UTF_8), '\n');
        List<String> meta = new ArrayList<String>();
        for (String line : lines) {
            if (line.startsWith("title ")) {
                f.title = line.substring(6);
                continue;
            }
            if (line.startsWith("version ")) {
                readVersion(f, line.substring(8), entries);
                continue;
            }
            if (line.startsWith("versionkind ") || line.startsWith("versionby ")
                    || line.startsWith("versionclock ")) {
                meta.add(line);
                continue;
            }
            if (line.startsWith("approval ")) {
                f.addApproval(line.substring(9));
                continue;
            }
            if (line.startsWith("replica ")) {
                int sp = line.indexOf(' ', 8);
                if (sp > 8) {
                    f.putReplicaName(line.substring(8, sp), line.substring(sp + 1));
                }
                continue;
            }
            if (line.startsWith("confirm-identity ")) {
                f.confirmIdentity = "1".equals(line.substring(17).trim());
                continue;
            }
            if (line.startsWith("markup ")) {
                f.markup = line.substring(7).trim();
                continue;
            }
            int sp = line.indexOf(' ');
            if (sp <= 0) {
                continue;
            }
            String id = line.substring(0, sp);
            PartKind kind = PartKind.forId(line.substring(sp + 1).trim());
            byte[] data = entries.get("parts/" + id);
            if (kind == null || data == null) {
                throw new IOException("Damaged Office file: part " + id);
            }
            f.parts.put(id, new Part(id, kind, data));
            if (id.startsWith("p")) {
                try {
                    f.nextId = Math.max(f.nextId, Integer.parseInt(id.substring(1)) + 1);
                } catch (NumberFormatException ignore) {
                    // an id this version did not issue; addPart skips taken ids
                }
            }
        }
        for (String line : meta) {
            readVersionMeta(f, line);
        }
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            String n = e.getKey();
            if (n.startsWith(MACROS) && isMacroName(n.substring(MACROS.length()))) {
                f.macros.put(n.substring(MACROS.length()), new String(e.getValue(), StandardCharsets.UTF_8));
            } else if (n.startsWith(MACROS) && n.endsWith(SIGNATURE)
                    && isMacroName(n.substring(MACROS.length(), n.length() - SIGNATURE.length()))) {
                f.macroSignatures.put(n.substring(MACROS.length(), n.length() - SIGNATURE.length()),
                        new String(e.getValue(), StandardCharsets.UTF_8));
            }
        }
        f.thumbnail = entries.get(THUMBNAIL);
        byte[] log = entries.get(COLLAB_LOG);
        if (log != null) {
            f.collabLog = new String(log, StandardCharsets.UTF_8);
        }
        byte[] snap = entries.get(COLLAB_SNAPSHOT);
        if (snap != null) {
            f.collabSnapshot = new String(snap, StandardCharsets.UTF_8);
        }
        if (f.getRoot() == null) {
            throw new IOException("Damaged Office file: no root part");
        }
        return f;
    }

    /// Reads a file from bytes.
    ///
    /// #### Parameters
    ///
    /// - `data`: the zip
    ///
    /// #### Returns
    ///
    /// the file
    ///
    /// #### Throws
    ///
    /// - `IOException`: when it is not an Office file
    public static OfficeFile read(byte[] data) throws IOException {
        if (FileCrypto.isEncrypted(data)) {
            throw new IOException("This file is protected by a password.");
        }
        return read(new ByteArrayInputStream(data));
    }

    /// Reads a file that may be protected by a password; the file keeps the password, so
    /// it is saved protected again.
    ///
    /// #### Parameters
    ///
    /// - `data`: the saved bytes
    ///
    /// - `password`: the password, ignored when the file is not protected
    ///
    /// #### Returns
    ///
    /// the file
    ///
    /// #### Throws
    ///
    /// - `IOException`: `FileCrypto.WrongPasswordException` for a wrong password, or when it is not an Office file
    public static OfficeFile read(byte[] data, String password) throws IOException {
        if (!FileCrypto.isEncrypted(data)) {
            return read(data);
        }
        OfficeFile f = read(new ByteArrayInputStream(FileCrypto.decrypt(data, password)));
        f.password = password;
        return f;
    }

    private static void readVersion(OfficeFile f, String rest, Map<String, byte[]> entries) {
        int a = rest.indexOf(' ');
        int b = a < 0 ? -1 : rest.indexOf(' ', a + 1);
        if (b < 0) {
            return;
        }
        byte[] data = entries.get(VERSIONS + rest.substring(0, a));
        if (data == null) {
            return;
        }
        long time;
        try {
            time = Long.parseLong(rest.substring(a + 1, b));
        } catch (NumberFormatException ex) {
            return;
        }
        f.versions.add(new Version(rest.substring(b + 1), time, data));
        f.versionIndex.add(Integer.valueOf(a > 0 ? parseIndex(rest.substring(0, a)) : -1));
    }

    private static int parseIndex(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    // versionkind/versionby/versionclock N VALUE: what a version is beyond its name and time;
    // a file written before they existed has none and its versions read as manual ones
    private static void readVersionMeta(OfficeFile f, String line) {
        int a = line.indexOf(' ');
        int b = line.indexOf(' ', a + 1);
        if (b < 0) {
            return;
        }
        int at = f.versionIndex.indexOf(Integer.valueOf(parseIndex(line.substring(a + 1, b))));
        if (at < 0) {
            return;
        }
        String value = line.substring(b + 1);
        Version v = f.versions.get(at);
        String tag = line.substring(0, a);
        if ("versionkind".equals(tag)) {
            v = new Version(v.name, v.time, v.data, v.author, value, v.clock);
        } else if ("versionby".equals(tag)) {
            v = new Version(v.name, v.time, v.data, value, v.kind, v.clock);
        } else {
            v = new Version(v.name, v.time, v.data, v.author, v.kind, value);
        }
        f.versions.set(at, v);
    }

    @Override
    public List<com.codename1.collab.Op> getHistory() {
        if (collabLog == null || collabLog.length() == 0) {
            return new ArrayList<com.codename1.collab.Op>();
        }
        return com.codename1.collab.OpCodec.decodeAll(collabLog);
    }
}
