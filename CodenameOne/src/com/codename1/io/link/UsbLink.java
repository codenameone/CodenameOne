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

import com.codename1.io.usb.Usb;
import com.codename1.io.usb.UsbDevice;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/// A USB device's bulk endpoints: a USB receipt printer, or a USB CDC
/// device -- many payment terminals -- whose serial line settings do not
/// matter. Needs [Usb#isSupported()] (Android) and permission from the user
/// ([Usb#requestPermission(UsbDevice)]) before [#open()].
///
/// The link sends no control requests, so a USB serial chip that must be
/// told its baud rate (FTDI, CP210x, CH340) does not work through it; plug
/// those into a desktop, where the operating system drives the chip and
/// [SerialLink] opens it.
///
/// A read waits in steps of the platform's transfer timeout, five seconds on
/// Android, so a short timeout may wait longer.
public class UsbLink extends ByteLink {
    private final UsbDevice device;
    private final int inEndpoint;
    private final int outEndpoint;
    private InputStream in;
    private OutputStream out;

    /// #### Parameters
    ///
    /// - `device`: the device
    ///
    /// - `inEndpoint`: the address of its bulk IN endpoint (bit 7 set, as
    ///   `0x81`)
    ///
    /// - `outEndpoint`: the address of its bulk OUT endpoint
    public UsbLink(UsbDevice device, int inEndpoint, int outEndpoint) {
        this.device = device;
        this.inEndpoint = inEndpoint;
        this.outEndpoint = outEndpoint;
    }

    @Override
    public void open() throws IOException {
        checkNotEdt();
        if (out != null) {
            return;
        }
        if (!Usb.isSupported()) {
            throw new IOException("This platform has no USB host support");
        }
        if (!Usb.hasPermission(device)) {
            throw new IOException("No permission for " + device.getDeviceName() + "; call Usb.requestPermission");
        }
        out = Usb.openOutputStream(device, outEndpoint); //NOPMD CloseResource - held open until close()
        if (inEndpoint >= 0) {
            in = Usb.openInputStream(device, inEndpoint); //NOPMD CloseResource - held open until close()
        }
    }

    @Override
    public boolean isOpen() {
        return out != null;
    }

    @Override
    public void write(byte[] data, int offset, int length) throws IOException {
        checkNotEdt();
        OutputStream o = out; //NOPMD CloseResource - the link owns the stream
        if (o == null) {
            throw new IOException("The link is closed");
        }
        o.write(data, offset, length);
    }

    /// A printer with no IN endpoint (`inEndpoint` of -1) never answers, and
    /// a read reports nothing arrived.
    @Override
    public int read(byte[] buffer, int offset, int length, int timeout) throws IOException {
        checkNotEdt();
        if (out == null) {
            throw new IOException("The link is closed");
        }
        InputStream i = in; //NOPMD CloseResource - the link owns the stream
        if (i == null) {
            pause(timeout);
            return 0;
        }
        long end = System.currentTimeMillis() + timeout;
        do {
            // A negative count is the transfer timing out, not the end.
            int n = i.read(buffer, offset, length);
            if (n > 0) {
                return n;
            }
        } while (System.currentTimeMillis() < end && isOpen());
        return 0;
    }

    @Override
    public void close() {
        InputStream i = in; //NOPMD CloseResource - closed below
        OutputStream o = out; //NOPMD CloseResource - closed below
        in = null;
        out = null;
        try {
            if (i != null) {
                i.close();
            }
        } catch (IOException e) {
            // closing anyway
        }
        try {
            if (o != null) {
                o.close();
            }
        } catch (IOException e) {
            // closing anyway
        }
    }
}
