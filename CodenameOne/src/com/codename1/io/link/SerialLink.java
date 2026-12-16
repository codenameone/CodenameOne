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

import com.codename1.hardware.Hardware;
import com.codename1.hardware.HardwareException;
import com.codename1.hardware.SerialPort;
import java.io.IOException;

/// A serial port: an RS-232 cable, or a USB serial adapter the operating
/// system presents as one (`COM3`, `/dev/ttyUSB0`, `/dev/ttyACM0`).
///
/// Needs `Hardware.FEATURE_SERIAL`: the Windows and Linux desktop ports and
/// the simulator. On Android, reach a USB serial device through
/// [UsbLink] instead.
public class SerialLink extends ByteLink {
    private final String device;
    private final int baud;
    private final int dataBits;
    private final int parity;
    private final int stopBits;
    private SerialPort port;

    /// 8 data bits, no parity, one stop bit.
    ///
    /// #### Parameters
    ///
    /// - `device`: the port's device path or name
    ///
    /// - `baud`: the speed
    public SerialLink(String device, int baud) {
        this(device, baud, 8, SerialPort.PARITY_NONE, 1);
    }

    /// #### Parameters
    ///
    /// - `device`: the port's device path or name
    ///
    /// - `baud`: the speed
    ///
    /// - `dataBits`: 5 to 8
    ///
    /// - `parity`: one of the `SerialPort.PARITY_` constants
    ///
    /// - `stopBits`: 1 or 2
    public SerialLink(String device, int baud, int dataBits, int parity, int stopBits) {
        this.device = device;
        this.baud = baud;
        this.dataBits = dataBits;
        this.parity = parity;
        this.stopBits = stopBits;
    }

    @Override
    public void open() throws IOException {
        checkNotEdt();
        if (port != null) {
            return;
        }
        try {
            port = Hardware.getInstance().openSerial(device, baud, dataBits, parity, stopBits);
        } catch (HardwareException e) {
            throw io("Cannot open " + device + ": " + e.getMessage(), e);
        }
    }

    @Override
    public boolean isOpen() {
        return port != null;
    }

    @Override
    public void write(byte[] data, int offset, int length) throws IOException {
        checkNotEdt();
        SerialPort p = port;
        if (p == null) {
            throw new IOException("The link is closed");
        }
        try {
            p.write(data, offset, length);
        } catch (HardwareException e) {
            throw io(e.getMessage(), e);
        }
    }

    @Override
    public int read(byte[] buffer, int offset, int length, int timeout) throws IOException {
        checkNotEdt();
        SerialPort p = port;
        if (p == null) {
            throw new IOException("The link is closed");
        }
        try {
            return Math.max(0, p.read(buffer, offset, length, timeout));
        } catch (HardwareException e) {
            throw io(e.getMessage(), e);
        }
    }

    private static IOException io(String message, Throwable cause) {
        IOException out = new IOException(message);
        out.initCause(cause);
        return out;
    }

    @Override
    public void close() {
        SerialPort p = port;
        port = null;
        if (p != null) {
            p.close();
        }
    }
}
