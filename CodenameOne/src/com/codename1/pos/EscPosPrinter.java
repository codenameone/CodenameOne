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
import com.codename1.ui.Image;
import com.codename1.util.AsyncResource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/// A receipt printer that speaks ESC/POS -- Epson, Star in ESC/POS mode,
/// Bixolon, Xprinter and most thermal printers -- over the network (port
/// 9100), a serial line or USB.
///
/// Calls build a job in memory; [#print()] sends it.
///
/// ```java
/// EscPosPrinter p = new EscPosPrinter(new TcpLink("192.168.1.60", 9100));
/// p.align(EscPosPrinter.CENTER).bold(true).size(2, 2).line("CAFE")
///  .size(1, 1).bold(false).align(EscPosPrinter.LEFT)
///  .line("Latte          3.50")
///  .qr("https://example.com/r/1042")
///  .feed(3).cut().openDrawer();
/// p.print().except(err -> Dialog.show("Printer", err.getMessage(), "OK", null));
/// ```
///
/// Text goes out one byte per character in the printer's current code page
/// (code page 0, PC437, after [#reset()]); characters above 255 print as
/// `?`.
public class EscPosPrinter implements ReceiptPrinter, CashDrawer {
    /// Left alignment, for [#align(int)].
    public static final int LEFT = 0;
    /// Centered, for [#align(int)].
    public static final int CENTER = 1;
    /// Right alignment, for [#align(int)].
    public static final int RIGHT = 2;

    private final ByteLink link;
    private ByteArrayOutputStream job = new ByteArrayOutputStream();

    /// #### Parameters
    ///
    /// - `link`: the connection to the printer; opened when printing
    public EscPosPrinter(ByteLink link) {
        this.link = link;
        reset();
    }

    private EscPosPrinter raw(int... bytes) {
        for (int b : bytes) {
            job.write(b);
        }
        return this;
    }

    /// Restores the printer's defaults (ESC @).
    ///
    /// #### Returns
    ///
    /// this printer
    public final EscPosPrinter reset() {
        return raw(0x1b, 0x40);
    }

    /// Appends text without a line break.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter text(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            job.write(c < 256 ? c : '?');
        }
        return this;
    }

    /// Appends a line of text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter line(String text) {
        return text(text).raw(0x0a);
    }

    /// Bold on or off (ESC E).
    ///
    /// #### Parameters
    ///
    /// - `on`: true for bold
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter bold(boolean on) {
        return raw(0x1b, 0x45, on ? 1 : 0);
    }

    /// Underline on or off (ESC -).
    ///
    /// #### Parameters
    ///
    /// - `on`: true to underline
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter underline(boolean on) {
        return raw(0x1b, 0x2d, on ? 1 : 0);
    }

    /// Alignment of the following lines (ESC a).
    ///
    /// #### Parameters
    ///
    /// - `alignment`: [#LEFT], [#CENTER] or [#RIGHT]
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter align(int alignment) {
        return raw(0x1b, 0x61, alignment);
    }

    /// Character size as multiples of normal (GS !).
    ///
    /// #### Parameters
    ///
    /// - `width`: 1 to 8
    ///
    /// - `height`: 1 to 8
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter size(int width, int height) {
        int w = Math.max(1, Math.min(8, width)) - 1;
        int h = Math.max(1, Math.min(8, height)) - 1;
        return raw(0x1d, 0x21, (w << 4) | h);
    }

    /// Feeds blank lines (ESC d).
    ///
    /// #### Parameters
    ///
    /// - `lines`: how many
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter feed(int lines) {
        return raw(0x1b, 0x64, Math.max(0, Math.min(255, lines)));
    }

    /// Cuts the paper, partially where the printer supports it (GS V 1).
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter cut() {
        return raw(0x1d, 0x56, 0x01);
    }

    /// Kicks the cash drawer on the printer's drawer port (ESC p), pin 2.
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter openDrawer() {
        return openDrawer(0);
    }

    /// Kicks a cash drawer (ESC p).
    ///
    /// #### Parameters
    ///
    /// - `pin`: 0 for connector pin 2, 1 for pin 5 (a second drawer)
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter openDrawer(int pin) {
        return raw(0x1b, 0x70, pin, 25, 250);
    }

    /// A QR code (GS ( k, model 2, error correction M).
    ///
    /// #### Parameters
    ///
    /// - `data`: what it encodes, ASCII
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter qr(String data) {
        return qr(data, 6);
    }

    /// A QR code with a chosen module size.
    ///
    /// #### Parameters
    ///
    /// - `data`: what it encodes, ASCII
    ///
    /// - `moduleSize`: dots per module, 1 to 16
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter qr(String data, int moduleSize) {
        raw(0x1d, 0x28, 0x6b, 4, 0, 0x31, 0x41, 0x32, 0x00);
        raw(0x1d, 0x28, 0x6b, 3, 0, 0x31, 0x43, Math.max(1, Math.min(16, moduleSize)));
        raw(0x1d, 0x28, 0x6b, 3, 0, 0x31, 0x45, 0x31);
        int len = data.length() + 3;
        raw(0x1d, 0x28, 0x6b, len & 0xff, (len >> 8) & 0xff, 0x31, 0x50, 0x30);
        text(data);
        return raw(0x1d, 0x28, 0x6b, 3, 0, 0x31, 0x51, 0x30);
    }

    /// A raster image (GS v 0), thresholded to black and white. Scale it to
    /// the paper's width in dots first -- 384 for 58mm paper, 576 for 80mm.
    ///
    /// #### Parameters
    ///
    /// - `image`: the image
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter image(Image image) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] rgb = image.getRGB();
        int bytesPerRow = (w + 7) / 8;
        raw(0x1d, 0x76, 0x30, 0, bytesPerRow & 0xff, bytesPerRow >> 8, h & 0xff, h >> 8);
        for (int y = 0; y < h; y++) {
            for (int bx = 0; bx < bytesPerRow; bx++) {
                int b = 0;
                for (int bit = 0; bit < 8; bit++) {
                    int x = bx * 8 + bit;
                    if (x < w && dark(rgb[y * w + x])) {
                        b |= 0x80 >> bit;
                    }
                }
                job.write(b);
            }
        }
        return this;
    }

    /// The image as 1-bit rows, most significant bit first, dark pixels set.
    static byte[] monoRaster(Image image) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] rgb = image.getRGB();
        int bytesPerRow = (w + 7) / 8;
        byte[] out = new byte[bytesPerRow * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (dark(rgb[y * w + x])) {
                    out[y * bytesPerRow + x / 8] |= (byte) (0x80 >> (x % 8));
                }
            }
        }
        return out;
    }

    private static boolean dark(int argb) {
        int a = (argb >>> 24) & 0xff;
        int lum = (((argb >> 16) & 0xff) * 299 + ((argb >> 8) & 0xff) * 587 + (argb & 0xff) * 114) / 1000;
        return a > 127 && lum < 128;
    }

    /// Appends raw bytes, for commands this class does not cover.
    ///
    /// #### Parameters
    ///
    /// - `bytes`: the bytes
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter bytes(byte[] bytes) {
        job.write(bytes, 0, bytes.length);
        return this;
    }

    /// The job built so far.
    ///
    /// #### Returns
    ///
    /// the bytes [#print()] would send
    public byte[] getJob() {
        return job.toByteArray();
    }

    /// Sends the job on the calling thread, which must not be the EDT, and
    /// starts a new one.
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the printer cannot be reached
    public void send() throws IOException {
        byte[] data = job.toByteArray();
        job = new ByteArrayOutputStream();
        link.open();
        link.write(data);
    }

    /// Sends the job on a thread of its own and starts a new one.
    ///
    /// #### Returns
    ///
    /// completes on the EDT once the bytes are handed to the printer
    public AsyncResource<Boolean> print() {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        final byte[] data = job.toByteArray();
        job = new ByteArrayOutputStream();
        new Thread(new Runnable() {
            @Override
            public void run() {
                Throwable err = null;
                try {
                    link.open();
                    link.write(data);
                } catch (IOException e) {
                    link.close();
                    err = e;
                }
                final Throwable e = err;
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        if (e != null) {
                            out.error(e);
                        } else {
                            out.complete(Boolean.TRUE);
                        }
                    }
                });
            }
        }, "Printer").start();
        return out;
    }

    /// Adds a CODE128 barcode with its text printed below (GS k 73).
    ///
    /// #### Parameters
    ///
    /// - `data`: the encoded text, ASCII, up to 253 characters
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter barcode(String data) {
        String d = data == null ? "" : data;
        int n = Math.min(253, d.length());
        raw(0x1d, 0x68, 80, 0x1d, 0x77, 2, 0x1d, 0x48, 2, 0x1d, 0x6b, 73, n + 2, '{', 'B');
        for (int i = 0; i < n; i++) {
            char c = d.charAt(i);
            job.write(c < 128 ? c : '?');
        }
        return this;
    }

    /// Adds a device-neutral receipt to the job.
    ///
    /// #### Parameters
    ///
    /// - `receipt`: the receipt
    ///
    /// #### Returns
    ///
    /// this printer
    public EscPosPrinter render(ReceiptDocument receipt) {
        for (ReceiptDocument.Op op : receipt.getOps()) {
            switch (op.getType()) {
                case ReceiptDocument.Op.LINE:
                    line(op.getText());
                    break;
                case ReceiptDocument.Op.BOLD:
                    bold(op.getValue() != 0);
                    break;
                case ReceiptDocument.Op.UNDERLINE:
                    underline(op.getValue() != 0);
                    break;
                case ReceiptDocument.Op.ALIGN:
                    align(op.getValue());
                    break;
                case ReceiptDocument.Op.SIZE:
                    size(op.getValue(), op.getValue());
                    break;
                case ReceiptDocument.Op.FEED:
                    feed(op.getValue());
                    break;
                case ReceiptDocument.Op.QR:
                    qr(op.getText());
                    break;
                case ReceiptDocument.Op.BARCODE:
                    barcode(op.getText());
                    break;
                case ReceiptDocument.Op.IMAGE:
                    image(op.getImage());
                    break;
                case ReceiptDocument.Op.CUT:
                    feed(3);
                    cut();
                    break;
                default:
                    break;
            }
        }
        return this;
    }

    /// Prints a device-neutral receipt, after anything already in the job.
    ///
    /// #### Parameters
    ///
    /// - `receipt`: the receipt
    ///
    /// #### Returns
    ///
    /// completes on the EDT once the bytes are handed to the printer
    @Override
    public AsyncResource<Boolean> print(ReceiptDocument receipt) {
        render(receipt);
        return print();
    }

    /// Opens the cash drawer connected to the printer at once.
    ///
    /// #### Returns
    ///
    /// completes on the EDT once the command is handed to the printer
    @Override
    public AsyncResource<Boolean> open() {
        openDrawer();
        return print();
    }
}
