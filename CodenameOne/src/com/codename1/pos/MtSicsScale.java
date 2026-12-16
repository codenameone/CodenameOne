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
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/// A scale that speaks MT-SICS, the command set of Mettler Toledo balances
/// and many compatible scales, over a serial, USB serial or network link.
///
/// ```java
/// MtSicsScale scale = new MtSicsScale(new com.codename1.io.link.SerialLink("COM4", 9600));
/// scale.readStable().ready(w -> System.out.println(w.getGrams() + " g"));
/// ```
///
/// Commands: `S` for a stable weight, `SI` for the current one, `Z` to zero.
/// Weights in g, kg, mg, lb and oz are converted to milligrams.
public class MtSicsScale implements Scale {
    private final ByteLink link;
    private final AtomicBoolean busy = new AtomicBoolean();
    private int timeout = 5000;

    /// Creates a scale.
    ///
    /// #### Parameters
    ///
    /// - `link`: the connection; opened on first use
    public MtSicsScale(ByteLink link) {
        this.link = link;
    }

    /// Sets how long to wait for an answer, in milliseconds; a stable
    /// reading waits until the scale settles.
    ///
    /// #### Parameters
    ///
    /// - `timeout`: the timeout; 5000 by default
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    @Override
    public AsyncResource<Weight> readStable() {
        return weigh("S");
    }

    @Override
    public AsyncResource<Weight> read() {
        return weigh("SI");
    }

    @Override
    public AsyncResource<Boolean> zero() {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        run(new Command("Z") {
            @Override
            void answer(String line) throws IOException {
                if (line.startsWith("Z A")) {
                    deliver(out, Boolean.TRUE, null);
                } else {
                    deliver(out, null, new IOException("The scale did not zero: " + line));
                }
            }

            @Override
            void fail(Throwable t) {
                deliver(out, null, t);
            }
        });
        return out;
    }

    private AsyncResource<Weight> weigh(String cmd) {
        final AsyncResource<Weight> out = new AsyncResource<Weight>();
        run(new Command(cmd) {
            @Override
            void answer(String line) throws IOException {
                deliver(out, parse(line), null);
            }

            @Override
            void fail(Throwable t) {
                deliver(out, null, t);
            }
        });
        return out;
    }

    /// Parses a weight answer such as `S S      100.00 g`.
    ///
    /// #### Parameters
    ///
    /// - `line`: the answer, without the line end
    ///
    /// #### Returns
    ///
    /// the weight
    ///
    /// #### Throws
    ///
    /// - `IOException`: for an error answer: overload, underload, busy
    public static Weight parse(String line) throws IOException {
        String t = line.trim();
        if (t.length() < 3 || t.charAt(0) != 'S') {
            throw new IOException("Not a weight: " + line);
        }
        char status = t.charAt(2);
        if (status == '+') {
            throw new IOException("Scale overload");
        }
        if (status == '-') {
            throw new IOException("Scale underload");
        }
        if (status == 'I') {
            throw new IOException("The scale could not weigh now");
        }
        if (status != 'S' && status != 'D') {
            throw new IOException("Unexpected answer: " + line);
        }
        String rest = t.substring(3).trim();
        int sp = rest.lastIndexOf(' ');
        if (sp < 0) {
            throw new IOException("No unit: " + line);
        }
        String unit = rest.substring(sp + 1);
        String value = rest.substring(0, sp).trim();
        double v;
        try {
            v = Double.parseDouble(value);
        } catch (NumberFormatException e) {
            IOException bad = new IOException("Bad weight: " + line);
            bad.initCause(e);
            throw bad;
        }
        double mg;
        if ("g".equals(unit)) {
            mg = v * 1000;
        } else if ("kg".equals(unit)) {
            mg = v * 1000000;
        } else if ("mg".equals(unit)) {
            mg = v;
        } else if ("lb".equals(unit)) {
            mg = v * 453592.37;
        } else if ("oz".equals(unit)) {
            mg = v * 28349.523125;
        } else {
            throw new IOException("Unknown unit " + unit);
        }
        return new Weight(Math.round(mg), status == 'S');
    }

    private abstract class Command implements Runnable {
        private final String cmd;

        Command(String cmd) {
            this.cmd = cmd;
        }

        abstract void answer(String line) throws IOException;

        abstract void fail(Throwable t);

        @Override
        public void run() {
            try {
                link.open();
                link.write((cmd + "\r\n").getBytes("ISO-8859-1"));
                answer(readLine());
            } catch (IOException e) {
                fail(e);
            } finally {
                busy.set(false);
            }
        }
    }

    private void run(Command c) {
        if (!busy.compareAndSet(false, true)) {
            c.fail(new IllegalStateException("The scale is busy"));
            return;
        }
        start(c);
    }

    private String readLine() throws IOException {
        StringBuilder sb = new StringBuilder();
        long end = System.currentTimeMillis() + timeout;
        while (true) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) {
                throw new IOException("The scale did not answer");
            }
            int b = link.readByte((int) left);
            if (b < 0) {
                continue;
            }
            if (b == '\n') {
                return sb.toString();
            }
            if (b != '\r') {
                sb.append((char) b);
            }
        }
    }

    /// Runs a command off the EDT; tests override it to run inline.
    ///
    /// #### Parameters
    ///
    /// - `work`: the command
    protected void start(Runnable work) {
        new Thread(work, "Scale").start();
    }

    /// Delivers a result; on the EDT by default.
    ///
    /// #### Parameters
    ///
    /// - `r`: the delivery
    protected void deliver(Runnable r) {
        CN.callSerially(r);
    }

    <T> void deliver(AsyncResource<T> out, T value, Throwable err) {
        deliver(new Result<T>(out, value, err));
    }

    private static final class Result<T> implements Runnable {
        private final AsyncResource<T> out;
        private final T value;
        private final Throwable err;

        Result(AsyncResource<T> out, T value, Throwable err) {
            this.out = out;
            this.value = value;
            this.err = err;
        }

        @Override
        public void run() {
            if (err != null) {
                out.error(err);
            } else {
                out.complete(value);
            }
        }
    }
}
