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
package com.codename1.impl.office;

import com.codename1.io.FileSystemStorage;
import com.codename1.security.Aes;
import com.codename1.security.Hmac;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/// A password protected (agile encrypted) Office Open XML file on disk, read a part at a
/// time: the decrypted package is never written anywhere, nor held whole in memory. Agile
/// encryption encrypts the package in 4096-byte segments, each with its own IV, so any range
/// of the package is read by decrypting only the segments it spans.
///
/// Opening the file checks the password and the package's HMAC (one pass over the encrypted
/// bytes, nothing decrypted); a read then fails if the file changed since. The secret key is
/// kept, the password is not.
///
/// Not an end-user API: the presentation reader and [ClipSource] use it.
public final class EncryptedPackageFile {
    private static final int SEGMENT = 4096;
    private static final int MAX_CHAIN = 1 << 26;

    private final String path;
    private final long fileLength;
    private final long fileModified;
    private final int sectorSize;
    private final int[] chain;
    private final long plainSize;
    private final OoxmlCrypto.AgileKey key;

    private EncryptedPackageFile(String path, long fileLength, long fileModified, int sectorSize, int[] chain,
            long plainSize, OoxmlCrypto.AgileKey key) {
        this.path = path;
        this.fileLength = fileLength;
        this.fileModified = fileModified;
        this.sectorSize = sectorSize;
        this.chain = chain;
        this.plainSize = plainSize;
        this.key = key;
    }

    /// Whether a file starts with the compound file signature an encrypted package has.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file
    ///
    /// #### Returns
    ///
    /// true for a compound file
    public static boolean isCompoundFile(String path) {
        try {
            if (FileSystemStorage.getInstance().getLength(path) < 512) {
                return false;
            }
            return CompoundFile.hasSignature(readAt(path, 0, 8));
        } catch (IOException e) {
            return false;
        }
    }

    /// Opens an encrypted package, checking the password and the package's integrity.
    ///
    /// #### Parameters
    ///
    /// - `path`: the file, as `FileSystemStorage` names it
    /// - `password`: its password
    ///
    /// #### Returns
    ///
    /// the package
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file is not an agile encrypted package, the password is
    ///   wrong, or it fails its integrity check
    public static EncryptedPackageFile open(String path, String password) throws IOException {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        long length = fs.getLength(path);
        long modified = fs.getLastModified(path);
        if (length < 1024) {
            throw damaged();
        }
        byte[] h = readAt(path, 0, 512);
        if (!CompoundFile.hasSignature(h)) {
            throw new IOException("The file is not an encrypted Office document");
        }
        int shift = ZipParts.u16(h, 0x1e);
        if (shift != 9 && shift != 12) {
            throw damaged();
        }
        int ssz = 1 << shift;
        int miniSize = 1 << ZipParts.u16(h, 0x20);
        long miniCutoff = ZipParts.u32(h, 0x38);
        long numFat = ZipParts.u32(h, 0x2c);
        long sectors = length / ssz;
        if (numFat <= 0 || numFat > sectors || miniSize != 64) {
            throw damaged();
        }
        int[] fatSectors = new int[(int) numFat];
        int have = 0;
        for (int i = 0; i < 109 && have < fatSectors.length; i++) {
            fatSectors[have++] = (int) ZipParts.u32(h, 0x4c + 4 * i);
        }
        long difat = ZipParts.u32(h, 0x44);
        int perDifat = ssz / 4 - 1;
        for (int guard = 0; have < fatSectors.length; guard++) {
            if (difat >= sectors || guard > sectors) {
                throw damaged();
            }
            byte[] d = readAt(path, (difat + 1) * ssz, ssz);
            for (int i = 0; i < perDifat && have < fatSectors.length; i++) {
                fatSectors[have++] = (int) ZipParts.u32(d, 4 * i);
            }
            difat = ZipParts.u32(d, 4 * perDifat);
        }
        int[] fat = readFat(path, fatSectors, ssz, sectors);
        byte[] dir = readChain(path, fat, ssz, ZipParts.u32(h, 0x30), -1);
        long infoStart = -1;
        long infoSize = 0;
        long pkgStart = -1;
        long pkgSize = 0;
        long rootStart = -1;
        long rootSize = 0;
        for (int e = 0; e + 128 <= dir.length; e += 128) {
            int type = dir[e + 66];
            String name = name(dir, e);
            long start = ZipParts.u32(dir, e + 116);
            long size = ZipParts.u32(dir, e + 120);
            if (type == 5) {
                rootStart = start;
                rootSize = size;
            } else if (type == 2 && "EncryptionInfo".equals(name)) {
                infoStart = start;
                infoSize = size;
            } else if (type == 2 && "EncryptedPackage".equals(name)) {
                pkgStart = start;
                pkgSize = size;
            }
        }
        if (infoStart < 0 || pkgStart < 0 || infoSize < 8 || infoSize > 1 << 20 || pkgSize < 8
                || pkgSize < miniCutoff) {
            throw new IOException("The file is not an encrypted Office document");
        }
        byte[] info;
        if (infoSize < miniCutoff) {
            byte[] mini = readChain(path, fat, ssz, rootStart, rootSize);
            byte[] miniFat = readChain(path, fat, ssz, ZipParts.u32(h, 0x3c), -1);
            info = new byte[(int) infoSize];
            long s = infoStart;
            for (int p = 0; p < info.length; p += 64) {
                if (s < 0 || (s + 1) * 64 > mini.length || 4 * s + 4 > miniFat.length) {
                    throw damaged();
                }
                System.arraycopy(mini, (int) (s * 64), info, p, Math.min(64, info.length - p));
                s = ZipParts.u32(miniFat, (int) (4 * s));
            }
        } else {
            info = readChain(path, fat, ssz, infoStart, infoSize);
        }
        OoxmlCrypto.AgileKey key = OoxmlCrypto.agileKey(info, password);
        // the size is the file's own claim: a stream of more sectors than the file has
        // is damage, and must not size an allocation
        if (pkgSize < 0 || (pkgSize + ssz - 1) / ssz > sectors) {
            throw damaged();
        }
        int count = (int) ((pkgSize + ssz - 1) / ssz);
        int[] chain = new int[count];
        long s = pkgStart;
        for (int i = 0; i < count; i++) {
            if (s < 0 || s >= fat.length || s >= sectors) {
                throw damaged();
            }
            chain[i] = (int) s;
            s = fat[(int) s] & 0xffffffffL;
        }
        EncryptedPackageFile f = new EncryptedPackageFile(path, length, modified, ssz, chain, 0, key);
        // the integrity check: an HMAC over the whole encrypted stream, read once
        Hmac mac = key.mac();
        Reader r = f.new Reader();
        try {
            byte[] head = new byte[8];
            r.read(0, head, 8);
            mac.update(head);
            byte[] b = new byte[65536];
            for (long at = 8; at < pkgSize;) {
                int n = (int) Math.min(b.length, pkgSize - at);
                r.read(at, b, n);
                mac.update(b, 0, n);
                at += n;
            }
            byte[] tag = mac.doFinal();
            byte[] want = key.hmacValue;
            if (want.length < tag.length || !Hmac.constantTimeEquals(tag, Arrays.copyOf(want, tag.length))) {
                throw new IOException("The document failed its integrity check: it was changed or damaged");
            }
            long plain = ZipParts.u32(head, 0) | (ZipParts.u32(head, 4) << 32);
            if (plain < 0 || plain > pkgSize - 8) {
                throw damaged();
            }
            return new EncryptedPackageFile(path, length, modified, ssz, chain, plain, key);
        } finally {
            r.close();
        }
    }

    /// The file.
    ///
    /// #### Returns
    ///
    /// the path, as `FileSystemStorage` names it
    public String path() {
        return path;
    }

    /// The size of the decrypted package.
    ///
    /// #### Returns
    ///
    /// the byte count
    public long length() {
        return plainSize;
    }

    /// When the file was last changed, as it was when it was opened.
    ///
    /// #### Returns
    ///
    /// the modification time
    public long modified() {
        return fileModified;
    }

    /// Whether the file is still the one that was opened.
    ///
    /// #### Returns
    ///
    /// false once it was moved, replaced or changed
    public boolean unchanged() {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        return fs.exists(path) && fs.getLength(path) == fileLength && fs.getLastModified(path) == fileModified;
    }

    /// Opens the decrypted package at a position. Only the segments read are decrypted.
    ///
    /// #### Parameters
    ///
    /// - `position`: the offset into the decrypted package
    ///
    /// #### Returns
    ///
    /// the package's bytes from there to its end, which the caller closes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the file changed or cannot be read
    public InputStream openAt(long position) throws IOException {
        if (!unchanged()) {
            throw new IOException(path + " was moved or changed after it was opened");
        }
        if (position < 0 || position > plainSize) {
            throw new IOException("Position " + position + " is outside the package");
        }
        return new Plain(position);
    }

    private static IOException damaged() {
        return new IOException("The encrypted document is damaged");
    }

    private static String name(byte[] dir, int e) {
        int len = ZipParts.u16(dir, e + 64);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 1 < len - 2 && i < 62; i += 2) {
            sb.append((char) ((dir[e + i] & 0xff) | ((dir[e + i + 1] & 0xff) << 8)));
        }
        return sb.toString();
    }

    // the FAT, its sectors read in file order in one pass
    private static int[] readFat(String path, int[] fatSectors, int ssz, long sectors) throws IOException {
        int per = ssz / 4;
        int[] fat = new int[fatSectors.length * per];
        Integer[] order = new Integer[fatSectors.length];
        for (int i = 0; i < order.length; i++) {
            if (fatSectors[i] < 0 || fatSectors[i] >= sectors) {
                throw damaged();
            }
            order[i] = Integer.valueOf(i);
        }
        final int[] fs = fatSectors;
        Arrays.sort(order, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return fs[a.intValue()] < fs[b.intValue()] ? -1 : fs[a.intValue()] == fs[b.intValue()] ? 0 : 1;
            }
        });
        InputStream in = FileSystemStorage.getInstance().openInputStream(path);
        try {
            long at = 0;
            byte[] b = new byte[ssz];
            for (Integer o : order) {
                long want = ((long) fatSectors[o.intValue()] + 1) * ssz;
                if (want < at) {
                    throw damaged();
                }
                skip(in, want - at);
                ClipSource.readFully(in, b);
                at = want + ssz;
                int base = o.intValue() * per;
                for (int i = 0; i < per; i++) {
                    fat[base + i] = (int) ZipParts.u32(b, 4 * i);
                }
            }
        } finally {
            in.close();
        }
        return fat;
    }

    // a small stream (the directory, the mini stream) by its chain; size -1 reads the whole chain
    private static byte[] readChain(String path, int[] fat, int ssz, long start, long size) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        long s = start;
        for (int guard = 0; s >= 0 && s < fat.length && (size < 0 || out.size() < size); guard++) {
            if (guard > MAX_CHAIN || out.size() > 64 * 1024 * 1024) {
                throw damaged();
            }
            byte[] b = readAt(path, (s + 1) * ssz, ssz);
            out.write(b, 0, b.length);
            s = fat[(int) s] & 0xffffffffL;
        }
        byte[] r = out.toByteArray();
        if (size >= 0) {
            if (r.length < size) {
                throw damaged();
            }
            return Arrays.copyOf(r, (int) size);
        }
        return r;
    }

    private static byte[] readAt(String path, long offset, int length) throws IOException {
        InputStream in = FileSystemStorage.getInstance().openInputStream(path);
        try {
            skip(in, offset);
            byte[] b = new byte[length];
            ClipSource.readFully(in, b);
            return b;
        } finally {
            in.close();
        }
    }

    private static void skip(InputStream in, long n) throws IOException {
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

    // reads the encrypted stream by offset, moving forward through the file and reopening it
    // only to go back
    private final class Reader {
        private InputStream in;
        private long at;

        void read(long offset, byte[] dst, int len) throws IOException {
            int p = 0;
            while (p < len) {
                long o = offset + p;
                int index = (int) (o / sectorSize);
                if (index >= chain.length) {
                    throw damaged();
                }
                int within = (int) (o % sectorSize);
                long file = ((long) chain[index] + 1) * sectorSize + within;
                int n = Math.min(len - p, sectorSize - within);
                if (in == null || file < at) {
                    close();
                    in = FileSystemStorage.getInstance().openInputStream(path);
                    at = 0;
                }
                skip(in, file - at);
                int got = 0;
                while (got < n) {
                    int r = in.read(dst, p + got, n - got);
                    if (r < 0) {
                        throw new IOException("Unexpected end of file");
                    }
                    got += r;
                }
                at = file + n;
                p += n;
            }
        }

        void close() throws IOException {
            if (in != null) {
                InputStream i = in; //NOPMD CloseResource - closed two lines down
                in = null;
                i.close();
            }
        }
    }

    // the decrypted package from a position, a segment at a time
    private final class Plain extends InputStream {
        private final Reader reader = new Reader();
        private final byte[] enc = new byte[SEGMENT];
        private byte[] seg;
        private int segIndex = -1;
        private int pos;
        private long left;

        Plain(long position) throws IOException {
            left = plainSize - position;
            if (left > 0) {
                boolean loaded = false;
                try {
                    load((int) (position / SEGMENT));
                    loaded = true;
                } finally {
                    if (!loaded) {
                        // nobody gets this stream, so nobody else can close the file
                        reader.close();
                    }
                }
                pos = (int) (position % SEGMENT);
            }
        }

        private void load(int n) throws IOException {
            int len = (int) Math.min(SEGMENT, plainSize - (long) n * SEGMENT);
            int padded = (len + 15) / 16 * 16;
            byte[] block = padded == SEGMENT ? enc : new byte[padded];
            reader.read(8 + (long) n * SEGMENT, block, padded);
            byte[] d = Aes.cbcDecrypt(key.secret, key.segmentIv(n), block);
            seg = d.length == len ? d : Arrays.copyOf(d, len);
            segIndex = n;
            pos = 0;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            if (left <= 0) {
                return -1;
            }
            if (pos >= seg.length) {
                load(segIndex + 1);
            }
            int n = (int) Math.min(Math.min(len, seg.length - pos), left);
            System.arraycopy(seg, pos, b, off, n);
            pos += n;
            left -= n;
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            if (n <= 0 || left <= 0) {
                return 0;
            }
            long s = Math.min(n, left);
            long target = plainSize - left + s;
            left -= s;
            if (left > 0) {
                int want = (int) (target / SEGMENT);
                if (want != segIndex) {
                    load(want);
                }
                pos = (int) (target % SEGMENT);
            }
            return s;
        }

        @Override
        public void close() throws IOException {
            reader.close();
        }
    }
}
