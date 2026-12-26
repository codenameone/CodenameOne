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
package com.codename1.impl.office;

import com.codename1.io.FileSystemStorage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.CRC32;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/// A media file a package keeps where it is, read only when it is played or saved: an entry
/// of a ZIP package on disk, or a file inside a package directory. A movie of a large Keynote
/// deck is hundreds of megabytes, and holding every one in memory needed a heap several
/// times the size of the deck.
///
/// The file's length and modification time are recorded when the package is opened, and
/// checked again on every read; an entry is also checked against its size and CRC as it is
/// read. A file that went away or changed fails the read with an `IOException` naming the
/// media, rather than playing or saving other bytes in its place.
///
/// Not an end-user API: the office readers create these, and `Picture` reads through them.
public final class ClipSource {
    private static final String[] MEDIA = {".mov", ".mp4", ".m4v", ".m4a", ".mp3", ".wav",
        ".aif", ".aiff", ".aifc", ".caf", ".avi", ".3gp", ".mpg", ".mpeg", ".aac", ".wma",
        ".wmv", ".ogg", ".oga", ".ogv", ".webm", ".flac", ".mkv"};

    private String file;
    private String name;
    private long offset;
    private int method;
    private long compressed;
    private long size;
    private long crc;
    private long fileLength;
    private long fileModified;
    private Fetch fetch;
    // the encrypted package the file is, read a segment at a time, or null for a plain file
    private EncryptedPackageFile encrypted;
    // an OpenDocument entry encrypted on its own: the derived key, the IV and the manifest's
    // checksum of the first KiB, or null for an entry that is not
    private byte[] odfKey;
    private byte[] odfIv;
    private byte[] odfChecksum;

    /// Brings a clip that is not on this device yet into a file, the first time it is
    /// played or saved: a clip a peer shares in a live session, downloaded to a cache file.
    public interface Fetch {
        /// Writes the whole clip to a file on this device.
        ///
        /// #### Returns
        ///
        /// the file, as `FileSystemStorage` names it
        ///
        /// #### Throws
        ///
        /// - `IOException`: when the clip cannot be fetched or does not match what was shared
        String fetch() throws IOException;
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    ClipSource(String file, String name, long offset, int method, long compressed, long size,
            long crc, long fileLength, long fileModified) {
        this.file = file;
        this.name = name;
        this.offset = offset;
        this.method = method;
        this.compressed = compressed;
        this.size = size;
        this.crc = crc;
        this.fileLength = fileLength;
        this.fileModified = fileModified;
    }

    @SuppressWarnings("PMD.ExcessiveParameterList")
    ClipSource(EncryptedPackageFile encrypted, String name, long offset, int method, long compressed, long size,
            long crc) {
        this(encrypted.path(), name, offset, method, compressed, size, crc, -1, encrypted.modified());
        this.encrypted = encrypted;
    }

    /// Whether the clip is read out of a password protected file, decrypting only its own
    /// bytes when it is opened.
    ///
    /// #### Returns
    ///
    /// true for a clip in an encrypted package
    public boolean isEncrypted() {
        return encrypted != null || odfKey != null;
    }

    // the entry is encrypted as an OpenDocument package encrypts it (OdfCrypto): the stored
    // bytes are its cipher text, CRC'd by the ZIP, and `plainSize` is what they decrypt to
    void decryptWith(byte[] key, byte[] iv, byte[] checksum, long plainSize) {
        odfKey = key;
        odfIv = iv;
        odfChecksum = checksum;
        size = plainSize;
    }

    /// Points this source at where the same clip now is, after a save replaced the file it
    /// was read from. Every picture sharing this source, in the presentation and in its undo
    /// history, then reads the clip from its new place.
    ///
    /// #### Parameters
    ///
    /// - `other`: the clip as read from the replacing file
    public void moveTo(ClipSource other) {
        file = other.file;
        name = other.name;
        offset = other.offset;
        method = other.method;
        compressed = other.compressed;
        size = other.size;
        crc = other.crc;
        fileLength = other.fileLength;
        fileModified = other.fileModified;
        encrypted = other.encrypted;
        odfKey = other.odfKey;
        odfIv = other.odfIv;
        odfChecksum = other.odfChecksum;
        fetch = other.fetch;
    }

    /// The file the clip is read from.
    ///
    /// #### Returns
    ///
    /// the path, as `FileSystemStorage` names it
    public String file() {
        return file;
    }

    /// A file of a package directory, read whole when it is played or saved.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file, as `FileSystemStorage` names it
    /// - `name`: its name inside the package, for messages
    ///
    /// #### Returns
    ///
    /// the source
    public static ClipSource file(String path, String name) {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        long len = fs.getLength(path);
        return new ClipSource(path, name, -1, 0, len, len, -1, len, fs.getLastModified(path));
    }

    /// A clip that is fetched into a file the first time it is opened, and read from that
    /// file from then on.
    ///
    /// #### Parameters
    ///
    /// - `name`: the clip's name, for messages
    /// - `length`: its size, which the fetched file must have
    /// - `fetch`: brings it to this device
    ///
    /// #### Returns
    ///
    /// the source
    public static ClipSource deferred(String name, long length, Fetch fetch) {
        if (fetch == null) {
            throw new IllegalArgumentException("A fetch is required");
        }
        ClipSource c = new ClipSource("", name, -1, 0, length, length, -1, length, 0);
        c.fetch = fetch;
        return c;
    }

    /// Whether the clip is still to be fetched.
    ///
    /// #### Returns
    ///
    /// true until the first open fetched it
    public boolean isDeferred() {
        return fetch != null;
    }

    /// Whether an entry is a sound or movie, which a package reader leaves in the file.
    ///
    /// #### Parameters
    ///
    /// - `entry`: the entry name
    ///
    /// #### Returns
    ///
    /// true for a media file
    public static boolean isMedia(String entry) {
        String n = ZipParts.asciiLower(entry);
        for (String m : MEDIA) {
            if (n.endsWith(m)) {
                return true;
            }
        }
        return false;
    }

    /// The name of the media inside its package.
    ///
    /// #### Returns
    ///
    /// the name
    public String name() {
        return name;
    }

    /// The size of the media.
    ///
    /// #### Returns
    ///
    /// the byte count
    public long length() {
        return size;
    }

    private IOException changed() {
        return new IOException("The media " + name + " cannot be read: " + file
                + " was moved or changed after the presentation was opened");
    }

    /// Opens the media. The stream fails with an `IOException` if the file changed since the
    /// package was opened, or if the bytes do not match their recorded size and CRC.
    ///
    /// #### Returns
    ///
    /// the media's bytes, which the caller closes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file is gone, changed, or cannot be read
    public InputStream open() throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (fetch != null) {
            ClipSource got = file(fetch.fetch(), name);
            if (got.size != size) {
                throw new IOException("The media " + name + " arrived as " + got.size + " bytes, not " + size);
            }
            moveTo(got);
            fetch = null;
        }
        if (encrypted != null ? !encrypted.unchanged() : !fs.exists(file) || fs.getLength(file) != fileLength
                || fs.getLastModified(file) != fileModified) {
            throw changed();
        }
        InputStream in = encrypted != null ? encrypted.openAt(Math.max(0, offset)) : fs.openInputStream(file); // NOPMD CloseResource - returned to the caller, who closes it
        boolean ok = false;
        try {
            InputStream data; // NOPMD CloseResource - returned to the caller, who closes it
            if (offset >= 0) {
                if (encrypted == null) {
                    skipFully(in, offset);
                }
                byte[] h = new byte[30];
                readFully(in, h);
                if (ZipParts.u32(h, 0) != 0x04034b50L) {
                    throw changed();
                }
                skipFully(in, ZipParts.u16(h, 26) + ZipParts.u16(h, 28));
                if (odfKey != null) {
                    // the cipher text is held to the ZIP's CRC, the decrypted start to the
                    // manifest's checksum, and what it inflates to to the manifest's size
                    InputStream raw = new Checked(in, compressed, crc, this); // NOPMD CloseResource - returned to the caller, who closes it
                    InputStream plain = new OdfCbcStreams.Decrypting(raw, odfKey, odfIv, odfChecksum); // NOPMD CloseResource - returned to the caller, who closes it
                    data = new Checked(new InflaterInputStream(plain, new Inflater(true)), size, -1, this);
                    ok = true;
                    return data;
                }
                InputStream raw = new Checked(in, compressed, -1, this); // NOPMD CloseResource - returned to the caller, who closes it
                data = method == 8 ? new InflaterInputStream(raw, new Inflater(true)) : raw;
            } else {
                data = in;
            }
            InputStream out = new Checked(data, size, crc, this);
            ok = true;
            return out;
        } finally {
            if (!ok) {
                in.close();
            }
        }
    }

    /// Copies the media to a stream.
    ///
    /// #### Parameters
    ///
    /// - `out`: the destination, which is not closed
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the media cannot be read or the stream fails
    public void copyTo(OutputStream out) throws IOException {
        InputStream in = open();
        try {
            byte[] b = new byte[65536];
            for (int n = in.read(b); n > 0; n = in.read(b)) {
                out.write(b, 0, n);
            }
        } finally {
            in.close();
        }
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        while (n > 0) {
            long s = in.skip(n);
            if (s <= 0) {
                if (in.read() < 0) {
                    throw new IOException("Unexpected end of file");
                }
                s = 1;
            }
            n -= s;
        }
    }

    static void readFully(InputStream in, byte[] b) throws IOException {
        int p = 0;
        while (p < b.length) {
            int n = in.read(b, p, b.length - p);
            if (n < 0) {
                throw new IOException("Unexpected end of file");
            }
            p += n;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ClipSource)) {
            return false;
        }
        ClipSource c = (ClipSource) o;
        return file.equals(c.file) && name.equals(c.name) && offset == c.offset && size == c.size
                && crc == c.crc && fileModified == c.fileModified;
    }

    @Override
    public int hashCode() {
        return (file.hashCode() * 31 + name.hashCode()) * 31 + (int) (offset ^ size);
    }

    // a stream that ends after `limit` bytes and fails when fewer arrive or the CRC differs
    private static final class Checked extends InputStream {
        private final InputStream in;
        private final long limit;
        private final long expected;
        private final ClipSource owner;
        private final CRC32 sum = new CRC32();
        private long count;
        private boolean done;

        Checked(InputStream in, long limit, long expected, ClipSource owner) {
            this.in = in;
            this.limit = limit;
            this.expected = expected;
            this.owner = owner;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            if (count >= limit) {
                finish();
                return -1;
            }
            int n = in.read(b, off, (int) Math.min(len, limit - count));
            if (n < 0) {
                throw owner.changed();
            }
            count += n;
            if (expected >= 0) {
                sum.update(b, off, n);
            }
            if (count >= limit) {
                finish();
            }
            return n;
        }

        private void finish() throws IOException {
            if (!done) {
                done = true;
                if (expected >= 0 && sum.getValue() != expected) {
                    throw owner.changed();
                }
            }
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
