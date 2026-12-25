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
package com.codename1.teavm.ext.localforage;

import com.codename1.html5.js.JSObject;
import com.codename1.html5.js.JSProperty;
import com.codename1.html5.js.browser.Window;
import com.codename1.html5.js.typedarrays.Uint8Array;
import com.codename1.teavm.io.BlobUtil;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/// The files of `FileSystemStorage`. The page keeps them, in IndexedDB; the
/// other half of this class is `window.cn1FileStore` in `js/localforage-shim.js`.
///
/// Every call blocks its thread until the page answered. A key is a path as
/// `HTML5Implementation` wraps it.
public final class FileStore {

    interface PageWindow extends JSObject {
        @JSProperty
        PageStore getCn1FileStore();
    }

    interface PageStore extends JSObject {
        boolean hasFile(String key);

        Uint8Array readFile(String key);

        // The members that change something answer a value, because the bridge
        // does not wait for a void one and would lose its failure.
        boolean writeFile(String key, Uint8Array data, double lastModified);

        boolean markDirectory(String key);

        boolean removeFile(String key);

        boolean renameFile(String from, String to);

        String fileKeys();

        double fileLength(String key);

        double fileModified(String key);
    }

    private static FileStore instance;

    private final PageStore page;

    private FileStore() {
        page = ((PageWindow) Window.current()).getCn1FileStore();
        if (page == null) {
            throw new RuntimeException("js/localforage-shim.js did not load on the page: there is no file store");
        }
    }

    public static FileStore getInstance() {
        if (instance == null) {
            instance = new FileStore();
        }
        return instance;
    }

    public boolean exists(String key) throws IOException {
        try {
            return page.hasFile(key);
        } catch (Throwable t) {
            throw failure("look up", key, t);
        }
    }

    /// The content of a file, null when there is no such file.
    public Uint8Array read(String key) throws IOException {
        try {
            return page.readFile(key);
        } catch (Throwable t) {
            throw failure("read", key, t);
        }
    }

    /// A stream that stores the file when it is flushed and when it is closed,
    /// and throws from there when the browser did not store it.
    public OutputStream openOutputStream(String key) {
        return new FileStream(this, key);
    }

    public void markDirectory(String key) throws IOException {
        try {
            page.markDirectory(key);
        } catch (Throwable t) {
            throw failure("create", key, t);
        }
    }

    public void remove(String key) throws IOException {
        try {
            page.removeFile(key);
        } catch (Throwable t) {
            throw failure("delete", key, t);
        }
    }

    public void rename(String from, String to) throws IOException {
        try {
            page.renameFile(from, to);
        } catch (Throwable t) {
            throw failure("rename", from, t);
        }
    }

    public List<String> keys() throws IOException {
        String all;
        try {
            all = page.fileKeys();
        } catch (Throwable t) {
            throw failure("list", "files", t);
        }
        List<String> out = new ArrayList<String>();
        int start = 0;
        int end = all == null ? -1 : all.indexOf('\0');
        while (end >= 0) {
            out.add(all.substring(start, end));
            start = end + 1;
            end = all.indexOf('\0', start);
        }
        return out;
    }

    /// The number of bytes, 0 when there is no such file.
    public long length(String key) throws IOException {
        try {
            return (long) page.fileLength(key);
        } catch (Throwable t) {
            throw failure("read", key, t);
        }
    }

    /// The time of the last write, 0 when there is no such file.
    public long lastModified(String key) throws IOException {
        try {
            return (long) page.fileModified(key);
        } catch (Throwable t) {
            throw failure("read", key, t);
        }
    }

    private void write(String key, Uint8Array data) throws IOException {
        try {
            page.writeFile(key, data, System.currentTimeMillis());
        } catch (Throwable t) {
            throw failure("store", key, t);
        }
    }

    private static IOException failure(String action, String key, Throwable cause) {
        return new IOException("Failed to " + action + " " + key + ": " + cause);
    }

    private static class FileStream extends OutputStream {
        private final FileStore store;
        private final String key;
        private final byte[] single = new byte[1];
        private Uint8Array buffer = BlobUtil.byteArrayToUint8Array(new byte[8192]);
        private int count;
        // A stream closed without a write leaves an empty file.
        private boolean changed = true;
        private boolean closed;

        FileStream(FileStore store, String key) {
            this.store = store;
            this.key = key;
        }

        @Override
        public void write(int b) throws IOException {
            single[0] = (byte) b;
            write(single, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (closed) {
                throw new IOException("Stream closed");
            }
            if (off < 0 || len < 0 || len > b.length - off) {
                throw new IndexOutOfBoundsException();
            }
            buffer = BlobUtil.append(buffer, count, b, off, len);
            count += len;
            changed = true;
        }

        @Override
        public void flush() throws IOException {
            if (changed && !closed) {
                store.write(key, BlobUtil.first(buffer, count));
                changed = false;
            }
        }

        @Override
        public void close() throws IOException {
            try {
                flush();
            } finally {
                closed = true;
                buffer = null;
            }
        }
    }
}
