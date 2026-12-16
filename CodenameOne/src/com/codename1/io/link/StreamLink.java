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
package com.codename1.io.link;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/// A link over a pair of streams that are already connected, such as a
/// Bluetooth socket's. Reads wait by polling `available()`, so the input
/// stream must report it; most socket streams do.
public class StreamLink extends ByteLink {
    private InputStream in;
    private OutputStream out;
    // close() runs on another thread than a blocked read, so the flag is an
    // atomic. A peer that closes without the stream reporting it (available()
    // stays 0) reads as a timeout; callers bound every wait.
    private final AtomicBoolean closed = new AtomicBoolean();

    /// #### Parameters
    ///
    /// - `in`: the stream from the device
    ///
    /// - `out`: the stream to the device
    public StreamLink(InputStream in, OutputStream out) {
        this.in = in;
        this.out = out;
    }

    /// For subclasses that connect in [#open()] and call
    /// [#setStreams(InputStream, OutputStream)].
    protected StreamLink() {
    }

    /// Supplies the streams once connected; for subclasses.
    ///
    /// #### Parameters
    ///
    /// - `in`: the stream from the device
    ///
    /// - `out`: the stream to the device
    protected void setStreams(InputStream in, OutputStream out) {
        this.in = in;
        this.out = out;
        closed.set(false);
    }

    @Override
    public void open() throws IOException {
        if (in == null || out == null) {
            throw new IOException("No streams");
        }
    }

    @Override
    public boolean isOpen() {
        return in != null && !closed.get();
    }

    @Override
    public void write(byte[] data, int offset, int length) throws IOException {
        checkNotEdt();
        if (!isOpen()) {
            throw new IOException("The link is closed");
        }
        out.write(data, offset, length);
        out.flush();
    }

    @Override
    public int read(byte[] buffer, int offset, int length, int timeout) throws IOException {
        checkNotEdt();
        long end = System.currentTimeMillis() + timeout;
        while (true) {
            if (!isOpen()) {
                throw new IOException("The link is closed");
            }
            int available = in.available();
            if (available > 0) {
                int n = in.read(buffer, offset, Math.min(length, available));
                if (n < 0) {
                    throw new IOException("The device closed the connection");
                }
                return n;
            }
            if (System.currentTimeMillis() >= end) {
                return 0;
            }
            pause(5);
        }
    }

    @Override
    public void close() {
        if (closed.getAndSet(true)) {
            return;
        }
        try {
            if (in != null) {
                in.close();
            }
        } catch (IOException e) {
            // closing anyway
        }
        try {
            if (out != null) {
                out.close();
            }
        } catch (IOException e) {
            // closing anyway
        }
    }
}
