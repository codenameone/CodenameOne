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

import com.codename1.bluetooth.Bluetooth;
import com.codename1.bluetooth.BluetoothUuid;
import com.codename1.bluetooth.classic.RfcommConnection;
import com.codename1.util.AsyncResource;
import com.codename1.util.AsyncResult;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

/// A Bluetooth Classic serial (SPP) connection, over
/// [com.codename1.bluetooth.classic.BluetoothClassic]: the usual way to reach
/// a portable receipt printer or a Bluetooth barcode scanner in serial mode.
///
/// Pair the device first, in the system settings or with
/// `BluetoothClassic.createBond`, and keep its address. Needs a port with
/// Bluetooth Classic, which today means Android.
///
/// ```java
/// EscPosPrinter printer = new EscPosPrinter(new BluetoothLink("00:11:22:33:44:55"));
/// ```
public class BluetoothLink extends StreamLink {
    private final String address;
    private final BluetoothUuid service;
    private boolean secure = true;
    private int connectTimeout = 15000;
    private RfcommConnection connection;

    /// A link to the serial port profile of a paired device.
    ///
    /// #### Parameters
    ///
    /// - `address`: the device's Bluetooth address
    public BluetoothLink(String address) {
        this(address, BluetoothUuid.SPP);
    }

    /// A link to a specific RFCOMM service of a paired device.
    ///
    /// #### Parameters
    ///
    /// - `address`: the device's Bluetooth address
    ///
    /// - `service`: the service UUID
    public BluetoothLink(String address, BluetoothUuid service) {
        this.address = address;
        this.service = service;
    }

    /// Whether to ask for an authenticated, encrypted link. Defaults to true;
    /// some cheap printers only accept an insecure one.
    ///
    /// #### Parameters
    ///
    /// - `secure`: false for an insecure RFCOMM link
    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    /// How long [#open()] waits for the connection. Defaults to fifteen
    /// seconds, since a Bluetooth connect includes a service lookup.
    ///
    /// #### Parameters
    ///
    /// - `connectTimeout`: the limit in milliseconds
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    @Override
    public void open() throws IOException {
        checkNotEdt();
        if (isOpen()) {
            return;
        }
        Bluetooth bt = Bluetooth.getInstance();
        if (!bt.isSupported()) {
            throw new IOException("This platform has no Bluetooth");
        }
        AtomicReference<Object> result = new AtomicReference<Object>();
        AsyncResource<RfcommConnection> pending = bt.getClassic().connect(address, service, secure);
        pending.onResult(new Answer(result));
        long end = System.currentTimeMillis() + connectTimeout;
        while (result.get() == null && System.currentTimeMillis() < end) {
            pause(10);
        }
        Object r = result.getAndSet(Answer.LATE);
        if (r instanceof RfcommConnection) {
            connection = (RfcommConnection) r;
            setStreams(connection.getInputStream(), connection.getOutputStream());
            return;
        }
        if (r instanceof Throwable) {
            throw new IOException("Cannot reach " + address + ": " + ((Throwable) r).getMessage());
        }
        throw new IOException("Timed out connecting to " + address);
    }

    @Override
    public void close() {
        super.close();
        RfcommConnection c = connection;
        connection = null;
        if (c != null) {
            try {
                c.close();
            } catch (IOException e) {
                // closing anyway
            }
        }
    }

    /// Hands the connect result to the waiting thread, and closes a
    /// connection that arrives after [#open()] gave up.
    private static final class Answer implements AsyncResult<RfcommConnection> {
        static final Object LATE = new Object();
        private final AtomicReference<Object> result;

        Answer(AtomicReference<Object> result) {
            this.result = result;
        }

        @Override
        public void onReady(RfcommConnection value, Throwable error) {
            Object answer = error != null ? error : value;
            if (answer == null) {
                answer = new IOException("No connection");
            }
            if (!result.compareAndSet(null, answer) && value != null) {
                try {
                    value.close();
                } catch (IOException e) {
                    // late connection, discarded
                }
            }
        }
    }
}
