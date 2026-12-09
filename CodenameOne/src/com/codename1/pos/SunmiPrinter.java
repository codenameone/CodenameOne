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

import com.codename1.pos.spi.PosBridge;
import com.codename1.ui.CN;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;
import java.io.IOException;

/// The printer built into Sunmi smart-POS terminals, reached through Sunmi's printer
/// service on the device. The receipt is rendered to ESC/POS, the same bytes
/// [EscPosPrinter] would send, and handed to the service. [#isSupported()] is false on
/// every other device and platform.
///
/// ```java
/// SunmiPrinter printer = new SunmiPrinter();
/// if (printer.isSupported()) {
///     ReceiptDocument receipt = new ReceiptDocument();
///     receipt.line("Thank you");
///     printer.print(receipt).ready(ok -> System.out.println("printed"));
/// }
/// ```
public class SunmiPrinter implements ReceiptPrinter {
    private final PosBridge bridge;

    /// Uses the platform's bridge.
    public SunmiPrinter() {
        this(Display.getInstance().getPosBridge());
    }

    /// Uses the given bridge, for tests and custom ports.
    ///
    /// #### Parameters
    ///
    /// - `bridge`: the bridge, or null for none
    public SunmiPrinter(PosBridge bridge) {
        this.bridge = bridge;
    }

    /// Answers whether this device has the Sunmi printer service.
    ///
    /// #### Returns
    ///
    /// true on a Sunmi terminal
    public boolean isSupported() {
        return bridge != null && bridge.isSunmiPrinterAvailable();
    }

    /// Prints a receipt.
    ///
    /// #### Parameters
    ///
    /// - `receipt`: the receipt
    ///
    /// #### Returns
    ///
    /// completes on the EDT once the service accepted the job, or fails with an `IOException`
    @Override
    public AsyncResource<Boolean> print(ReceiptDocument receipt) {
        return printRaw(new EscPosPrinter(null).render(receipt).getJob());
    }

    /// Sends raw ESC/POS bytes.
    ///
    /// #### Parameters
    ///
    /// - `data`: the job
    ///
    /// #### Returns
    ///
    /// completes on the EDT once the service accepted the job, or fails with an `IOException`
    public AsyncResource<Boolean> printRaw(byte[] data) {
        AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        if (!isSupported()) {
            out.error(new IOException("The Sunmi printer service is not available"));
            return out;
        }
        bridge.sunmiPrintRaw(data, new Done(out));
        return out;
    }

    private static final class Done implements PosBridge.ResultCallback {
        private final AsyncResource<Boolean> out;

        Done(AsyncResource<Boolean> out) {
            this.out = out;
        }

        @Override
        public void onResult(boolean success, String error) {
            CN.callSerially(new Deliver(out, success, error));
        }
    }

    private static final class Deliver implements Runnable {
        private final AsyncResource<Boolean> out;
        private final boolean success;
        private final String error;

        Deliver(AsyncResource<Boolean> out, boolean success, String error) {
            this.out = out;
            this.success = success;
            this.error = error;
        }

        @Override
        public void run() {
            if (success) {
                out.complete(Boolean.TRUE);
            } else {
                out.error(new IOException(error == null ? "The printer refused the job" : error));
            }
        }
    }
}
