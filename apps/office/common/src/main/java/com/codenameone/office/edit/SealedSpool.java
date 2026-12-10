/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codenameone.office.edit;

import com.codename1.io.FileSystemStorage;
import com.codename1.security.Aes;
import com.codename1.security.Hash;
import com.codename1.security.SecureRandom;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/// A temporary file in app-private storage that holds bytes encrypted under a key that
/// exists only in memory: a password-protected save writes the deck here, measures it and
/// encrypts it from here into the protected file, so the plain deck never reaches storage.
/// Once the spool object is gone the file is unreadable, and [#sweep()] removes what a crash
/// left behind.
public final class SealedSpool {
    private static final int SEGMENT = 4096;
    private static final String[] TEMP_PREFIXES = {"office-spool-", "office-plain-", "cn1-clip-"};
    private static int counter;

    private final String path;
    private final byte[] key = SecureRandom.bytes(32);
    private final byte[] salt = SecureRandom.bytes(16);
    private long length = -1;

    private SealedSpool(String path) {
        this.path = path;
    }

    /// A new, empty spool in the app's private temporary directory.
    ///
    /// #### Returns
    ///
    /// the spool
    public static SealedSpool create() {
        counter++;
        return new SealedSpool(tempDir() + "office-spool-" + System.currentTimeMillis() + "-" + counter + ".bin");
    }

    /// The app-private directory temporary files go in: the caches directory, or the app's
    /// home where there is none. Ends with the separator.
    ///
    /// #### Returns
    ///
    /// the directory
    public static String tempDir() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        String dir = fs.hasCachesDir() ? fs.getCachesDir() : fs.getAppHomePath();
        char sep = fs.getFileSystemSeparator();
        if (dir.length() > 0 && dir.charAt(dir.length() - 1) != sep && dir.charAt(dir.length() - 1) != '/') {
            dir += sep;
        }
        return dir;
    }

    /// Removes the temporary files a run may have left behind: spools, the clip files a
    /// slide show plays from (`cn1-clip-`), and the plain deck copies older versions kept
    /// after a password-protected save. Called when the app starts and stops.
    public static void sweep() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        sweep(fs, tempDir());
        String home = fs.getAppHomePath();
        if (!home.equals(tempDir())) {
            sweep(fs, home);
        }
    }

    private static void sweep(FileSystemStorage fs, String dir) {
        String[] names;
        try {
            names = fs.listFiles(dir);
        } catch (IOException e) {
            return;
        }
        if (names == null) {
            return;
        }
        for (String n : names) {
            for (String p : TEMP_PREFIXES) {
                if (n.startsWith(p)) {
                    try {
                        fs.delete(dir + n);
                    } catch (RuntimeException e) {
                        // a file a player still holds open goes on the next sweep
                    }
                    break;
                }
            }
        }
    }

    /// The spool's file.
    ///
    /// #### Returns
    ///
    /// the path
    public String path() {
        return path;
    }

    /// The number of bytes written, once the output stream was closed.
    ///
    /// #### Returns
    ///
    /// the byte count, or -1 before then
    public long length() {
        return length;
    }

    /// Opens the spool for writing. Closing the stream records the length.
    ///
    /// #### Returns
    ///
    /// the stream
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file cannot be created
    public OutputStream openOutput() throws IOException {
        final OutputStream out = FileSystemStorage.getInstance().openOutputStream(path);
        return new OutputStream() {
            private final byte[] buf = new byte[SEGMENT];
            private int fill;
            private int segment;
            private long total;
            private boolean closed;

            @Override
            public void write(int b) throws IOException {
                write(new byte[] {(byte) b}, 0, 1);
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                while (len > 0) {
                    int n = Math.min(len, SEGMENT - fill);
                    System.arraycopy(b, off, buf, fill, n);
                    fill += n;
                    off += n;
                    len -= n;
                    total += n;
                    if (fill == SEGMENT) {
                        flushSegment();
                    }
                }
            }

            private void flushSegment() throws IOException {
                byte[] block = buf;
                if (fill < SEGMENT) {
                    block = new byte[(fill + 15) / 16 * 16];
                    System.arraycopy(buf, 0, block, 0, fill);
                }
                byte[] e = Aes.cbcEncrypt(key, iv(segment++), block);
                out.write(e, 0, e.length);
                fill = 0;
            }

            @Override
            public void close() throws IOException {
                if (closed) {
                    return;
                }
                closed = true;
                try {
                    if (fill > 0) {
                        flushSegment();
                    }
                } finally {
                    out.close();
                }
                length = total;
            }
        };
    }

    /// Opens the spool for reading, decrypting a segment at a time.
    ///
    /// #### Returns
    ///
    /// the plain bytes, which the caller closes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the spool was not closed or cannot be read
    public InputStream openInput() throws IOException {
        if (length < 0) {
            throw new IOException("The spool is still being written");
        }
        final InputStream in = FileSystemStorage.getInstance().openInputStream(path); //NOPMD CloseResource - closed by the returned stream
        return new InputStream() {
            private byte[] seg = new byte[0];
            private int pos;
            private int segment;
            private long left = length;

            @Override
            public int read() throws IOException {
                byte[] one = new byte[1];
                return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                if (left <= 0) {
                    return -1;
                }
                if (pos >= seg.length) {
                    int n = (int) Math.min(SEGMENT, left);
                    byte[] block = new byte[(n + 15) / 16 * 16];
                    int got = 0;
                    while (got < block.length) {
                        int r = in.read(block, got, block.length - got);
                        if (r < 0) {
                            throw new IOException("The spool is truncated");
                        }
                        got += r;
                    }
                    byte[] d = Aes.cbcDecrypt(key, iv(segment++), block);
                    seg = d.length == n ? d : java.util.Arrays.copyOf(d, n);
                    pos = 0;
                }
                int n = Math.min(len, seg.length - pos);
                System.arraycopy(seg, pos, b, off, n);
                pos += n;
                left -= n;
                return n;
            }

            @Override
            public void close() throws IOException {
                in.close();
            }
        };
    }

    /// Deletes the spool's file.
    public void delete() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        if (fs.exists(path)) {
            fs.delete(path);
        }
    }

    private byte[] iv(int n) {
        Hash h = Hash.create(Hash.SHA256);
        h.update(salt);
        h.update(new byte[] {(byte) n, (byte) (n >> 8), (byte) (n >> 16), (byte) (n >> 24)});
        byte[] d = h.digest();
        return java.util.Arrays.copyOf(d, 16);
    }
}
