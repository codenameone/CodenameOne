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
package com.codenameone.office.sync;

import com.codename1.impl.office.ClipSource;
import com.codename1.io.FileSystemStorage;
import com.codename1.security.Hash;
import com.codename1.wordprocessing.Picture;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/// The clips of a shared deck, sent beside its snapshot as content-addressed blobs instead
/// of inside it. A clip the deck streams from its file is read twice, never held: once to
/// hash it, once to store it in pieces of at most [#CHUNK] bytes under that hash. The
/// snapshot carries a reference of a few dozen bytes in the clip's place; a peer turns the
/// reference into a clip that is fetched into a cache file the first time it is played,
/// checked against the hash, and read from that file from then on.
///
/// In an encrypted session every piece and the manifest go through the session's
/// [Sealer], and blobs are named by the sealer's keyed name for the hash, so the store
/// learns neither the clips nor which clips two sessions share.
public final class ClipBlobs {
    /// The largest piece of a clip one blob holds.
    public static final int CHUNK = 4 * 1024 * 1024;

    /// The media type of a reference standing in for a clip in a snapshot.
    public static final String REFERENCE = "application/x-cn1office-clip";

    /// Where the blobs are kept: a session folder, a relay.
    public interface Store {
        /// Stores a blob, replacing one of the same name.
        ///
        /// #### Throws
        ///
        /// - `IOException`: when it cannot be stored
        void put(String name, byte[] data) throws IOException;

        /// Reads a blob.
        ///
        /// #### Returns
        ///
        /// its bytes, or an empty array when there is none of that name
        ///
        /// #### Throws
        ///
        /// - `IOException`: when it cannot be read
        byte[] get(String name) throws IOException;
    }

    /// The session's encryption, applied to every blob as to the session's other payloads.
    public interface Sealer {
        /// Encrypts a blob.
        byte[] seal(byte[] plain);

        /// Decrypts a blob.
        ///
        /// #### Returns
        ///
        /// the plain bytes, or null when it is forged or tampered with
        byte[] open(byte[] sealed);

        /// The name a clip's blobs are stored under: a keyed hash of its content hash.
        String name(String hash);
    }

    /// A store over a session folder on Google Drive or OneDrive: each blob is a file.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the session's folder
    ///
    /// #### Returns
    ///
    /// the store
    public static Store over(final com.codenameone.office.storage.BlobFolder folder) {
        return new Store() {
            @Override
            public void put(String name, byte[] data) throws IOException {
                folder.put(name, data);
            }

            @Override
            public byte[] get(String name) throws IOException {
                for (com.codenameone.office.storage.BlobFolder.Blob b : folder.list()) {
                    if (name.equals(b.getName())) {
                        return folder.read(b);
                    }
                }
                return new byte[0];
            }
        };
    }

    private final Store store;
    private final Sealer sealer;
    private int chunk = CHUNK;
    // the clips this device shared, by hash: a reference it reads back is the clip itself
    private final Map<String, Picture> local = new HashMap<String, Picture>();
    // the references turned into fetchable clips, so one clip is fetched once
    private final Map<String, Picture> remote = new HashMap<String, Picture>();
    // the cache files this session fetched, deleted when it closes
    private final java.util.List<String> fetched = new java.util.ArrayList<String>();

    /// Clips kept in a store.
    ///
    /// #### Parameters
    ///
    /// - `store`: where the blobs go
    /// - `sealer`: the session's encryption, or null for a session without one
    public ClipBlobs(Store store, Sealer sealer) {
        this.store = store;
        this.sealer = sealer;
    }

    void setChunk(int bytes) {
        chunk = bytes;
    }

    /// Whether a picture is a reference standing in for a clip.
    ///
    /// #### Parameters
    ///
    /// - `p`: a picture, or null
    ///
    /// #### Returns
    ///
    /// true for a reference
    public static boolean isReference(Picture p) {
        return p != null && !p.isStreamed() && REFERENCE.equals(p.mimeType);
    }

    /// Stores a streamed clip's blobs, once per content, and answers the reference that
    /// stands in for it in a snapshot.
    ///
    /// #### Parameters
    ///
    /// - `clip`: a clip read from its file
    ///
    /// #### Returns
    ///
    /// the reference
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the clip cannot be read or stored
    public Picture reference(Picture clip) throws IOException {
        Hash h = Hash.create("SHA-256");
        long length = 0;
        byte[] buf = new byte[65536];
        InputStream in = clip.openStream();
        try {
            for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
                h.update(buf, 0, n);
                length += n;
            }
        } finally {
            in.close();
        }
        String hash = Hash.toHex(h.digest());
        String base = blobName(hash);
        if (!local.containsKey(hash) && store.get(base + ".m").length == 0) {
            int count = 0;
            byte[] piece = new byte[(int) Math.min(chunk, Math.max(1, length))];
            InputStream again = clip.openStream();
            try {
                while (true) {
                    int n = fill(again, piece);
                    if (n <= 0) {
                        break;
                    }
                    byte[] b = n == piece.length ? piece : copy(piece, n);
                    store.put(base + "." + count, seal(b));
                    count++;
                }
            } finally {
                again.close();
            }
            // the manifest goes last: its presence says every piece is there
            store.put(base + ".m", seal(utf(length + "\n" + count)));
        }
        local.put(hash, clip);
        // the blob name rides in the reference, which travels inside the (sealed) snapshot:
        // a peer whose key epoch differs still finds the blobs
        return new Picture(clip.id, utf(hash + "\n" + length + "\n" + clip.mimeType + "\n" + base), REFERENCE,
                clip.width,
                clip.height, null);
    }

    /// Turns a reference back into a clip: the clip itself when this device shared it, or
    /// one that is fetched into a cache file when it is first played.
    ///
    /// #### Parameters
    ///
    /// - `ref`: a reference from a snapshot
    ///
    /// #### Returns
    ///
    /// the clip, or `ref` itself when it cannot be read
    public Picture resolve(Picture ref) {
        String[] f = fields(new String(ref.data(), StandardCharsets.UTF_8));
        if (f.length == 0) {
            return ref;
        }
        final String hash = f[0];
        final long length;
        try {
            length = Long.parseLong(f[1]);
        } catch (NumberFormatException e) {
            return ref;
        }
        Picture mine = local.get(hash);
        if (mine != null) {
            return mine;
        }
        Picture known = remote.get(hash);
        if (known != null) {
            return known;
        }
        final String base = f.length > 3 && f[3].startsWith("clip-") ? f[3] : blobName(hash);
        Picture p = Picture.streamed(ref.id, ClipSource.deferred(ref.id, length, () -> fetch(hash, length, base)),
                f[2], ref.width, ref.height);
        remote.put(hash, p);
        return p;
    }

    /// Brings a clip into the cache, piece by piece, checking it against its hash.
    ///
    /// #### Returns
    ///
    /// the cache file
    String fetch(String hash, long length) throws IOException {
        return fetch(hash, length, blobName(hash));
    }

    String fetch(String hash, long length, String base) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = cacheDir();
        fs.mkdir(dir);
        String target = dir + hash;
        if (fs.exists(target) && fs.getLength(target) == length) {
            return target;
        }
        byte[] m = open(store.get(base + ".m"), base + ".m");
        String[] mf = fields(new String(m, StandardCharsets.UTF_8) + "\nx");
        int count;
        try {
            if (mf.length == 0) {
                throw new NumberFormatException();
            }
            count = Integer.parseInt(mf[1]);
        } catch (NumberFormatException e) {
            throw new IOException("The clip " + hash + " has a damaged manifest", e);
        }
        String part = target + ".part";
        Hash h = Hash.create("SHA-256");
        long got = 0;
        OutputStream out = fs.openOutputStream(part);
        try {
            for (int i = 0; i < count; i++) {
                byte[] b = open(store.get(base + "." + i), base + "." + i);
                h.update(b, 0, b.length);
                out.write(b);
                got += b.length;
            }
        } finally {
            out.close();
        }
        if (got != length || !hash.equals(Hash.toHex(h.digest()))) {
            fs.delete(part);
            throw new IOException("The clip " + hash + " arrived damaged");
        }
        if (fs.exists(target)) {
            fs.delete(target);
        }
        fs.rename(part, hash);
        fetched.add(target);
        return target;
    }

    /// The app-private folder fetched clips are cached in.
    static String cacheDir() {
        return FileSystemStorage.getInstance().getAppHomePath() + "clip-cache/";
    }

    /// Deletes the clips this session fetched: a session's clips stay on the device only
    /// while it is open. Call when the session ends.
    public void close() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        for (String f : fetched) {
            if (fs.exists(f)) {
                fs.delete(f);
            }
        }
        fetched.clear();
        remote.clear();
    }

    /// Empties the clip cache, including what a session that never closed (the app was
    /// killed) left behind. Call once at startup, before any session opens.
    public static void sweepCache() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = cacheDir();
        if (!fs.exists(dir)) {
            return;
        }
        try {
            String[] all = fs.listFiles(dir);
            if (all != null) {
                for (String n : all) {
                    fs.delete(dir + n);
                }
            }
        } catch (IOException e) {
            // an unreadable cache folder is swept on the next start
        }
    }

    private String blobName(String hash) {
        return "clip-" + (sealer == null ? hash : sealer.name(hash));
    }

    private byte[] seal(byte[] b) {
        return sealer == null ? b : sealer.seal(b);
    }

    private byte[] open(byte[] b, String name) throws IOException {
        if (b.length == 0) {
            throw new IOException("The clip blob " + name + " is not there");
        }
        byte[] r = sealer == null ? b : sealer.open(b);
        if (r == null) {
            throw new IOException("The clip blob " + name + " was refused by the session's encryption");
        }
        return r;
    }

    // the newline separated fields, or none when there are fewer than three
    private static String[] fields(String s) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        int from = 0;
        for (int i = s.indexOf('\n'); i >= 0; i = s.indexOf('\n', from)) {
            out.add(s.substring(from, i));
            from = i + 1;
        }
        out.add(s.substring(from));
        return out.size() < 3 ? new String[0] : out.toArray(new String[out.size()]);
    }

    private static int fill(InputStream in, byte[] b) throws IOException {
        int n = 0;
        while (n < b.length) {
            int r = in.read(b, n, b.length - n);
            if (r < 0) {
                break;
            }
            n += r;
        }
        return n;
    }

    private static byte[] copy(byte[] b, int n) {
        byte[] c = new byte[n];
        System.arraycopy(b, 0, c, 0, n);
        return c;
    }

    private static byte[] utf(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
