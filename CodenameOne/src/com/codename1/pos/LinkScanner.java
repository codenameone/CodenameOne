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
package com.codename1.pos;

import com.codename1.io.link.ByteLink;
import com.codename1.ui.CN;
import com.codename1.util.SuccessCallback;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/// A barcode scanner that sends each code as a line over a serial port,
/// USB serial or TCP. (A scanner in keyboard mode needs no class: it types
/// into the focused text field.)
///
/// ```java
/// LinkScanner scanner = new LinkScanner(new SerialLink("/dev/ttyACM0", 9600));
/// scanner.start(code -> System.out.println("Scanned " + code));
/// ```
public class LinkScanner implements BarcodeScanner {
    private final ByteLink link;
    private final AtomicBoolean running = new AtomicBoolean();

    /// #### Parameters
    ///
    /// - `link`: the scanner's connection
    public LinkScanner(ByteLink link) {
        this.link = link;
    }

    /// Starts reading on a thread of its own. Each code, without its line
    /// ending, goes to `onScan` on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `onScan`: receives each code
    @Override
    public void start(final SuccessCallback<String> onScan) {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                StringBuilder code = new StringBuilder();
                byte[] buf = new byte[64];
                try {
                    link.open();
                    while (running.get()) {
                        int n = link.read(buf, 0, buf.length, 500);
                        for (int i = 0; i < n; i++) {
                            int c = buf[i] & 0xff;
                            if (c == '\r' || c == '\n') {
                                if (code.length() > 0) {
                                    deliver(onScan, code.toString());
                                    code.setLength(0);
                                }
                            } else {
                                code.append((char) c);
                            }
                        }
                    }
                } catch (IOException e) {
                    // the link failed or was closed by stop()
                } finally {
                    running.set(false);
                    link.close();
                }
            }
        }, "Scanner").start();
    }

    /// Stops reading and closes the link.
    @Override
    public void stop() {
        running.set(false);
        link.close();
    }

    private static void deliver(final SuccessCallback<String> onScan, final String code) {
        CN.callSerially(new Runnable() {
            @Override
            public void run() {
                onScan.onSucess(code);
            }
        });
    }
}
