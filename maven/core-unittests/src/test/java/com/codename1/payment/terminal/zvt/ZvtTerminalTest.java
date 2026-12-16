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
package com.codename1.payment.terminal.zvt;

import com.codename1.io.link.ByteLink;
import com.codename1.io.link.MemoryLink;
import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalReconciliation;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.zvt.ZvtCodec.Apdu;
import com.codename1.util.AsyncResource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ZvtTerminalTest extends UITestBase {

    /// A terminal on the far end of a memory link, answering each command
    /// from the till with a scripted list of APDUs.
    static final class FakePt implements Runnable {
        final ByteLink side;
        final boolean framed;
        final List<Apdu> received = Collections.synchronizedList(new ArrayList<Apdu>());
        final List<Apdu[]> script = new ArrayList<Apdu[]>();
        volatile boolean corruptFirstFrame;

        FakePt(ByteLink side, boolean framed) {
            this.side = side;
            this.framed = framed;
        }

        FakePt then(Apdu... answers) {
            script.add(answers);
            return this;
        }

        @Override
        public void run() {
            try {
                for (Apdu[] answers : script) {
                    Apdu cmd = read();
                    if (cmd == null) {
                        return;
                    }
                    received.add(cmd);
                    for (Apdu a : answers) {
                        write(a);
                        if (a.cls == 0x80 || a.cls == 0x84) {
                            continue;
                        }
                        Apdu ack = read(); // the till's 80 00 00
                        assertNotNull(ack);
                    }
                }
            } catch (IOException e) {
                // link closed by the test
            }
        }

        Apdu read() throws IOException {
            if (!framed) {
                return ZvtCodec.readApdu(side, 3000);
            }
            byte[] b = ZvtCodec.readFrame(side, 3000);
            if (b == null) {
                return null;
            }
            side.write(new byte[] {ZvtCodec.ACK});
            return ZvtCodec.parse(b);
        }

        void write(Apdu a) throws IOException {
            byte[] apdu = ZvtCodec.encode(a);
            if (!framed) {
                side.write(apdu);
                return;
            }
            byte[] frame = ZvtCodec.frame(apdu);
            if (corruptFirstFrame) {
                corruptFirstFrame = false;
                byte[] bad = frame.clone();
                bad[bad.length - 1] ^= 0x55;
                side.write(bad);
                assertEquals(ZvtCodec.NAK, side.readByte(3000));
            }
            side.write(frame);
            assertEquals(ZvtCodec.ACK, side.readByte(3000));
        }
    }

    static Apdu ok() {
        return new Apdu(0x80, 0x00, null);
    }

    static Apdu completion() {
        return new Apdu(0x06, 0x0F, null);
    }

    static Apdu status(String hex) {
        return new Apdu(0x04, 0x0F, ZvtCodec.unhex(hex));
    }

    static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p, 0, p.length);
        }
        return out.toByteArray();
    }

    // 27 00 | 04 amount 12.50 | 49 0978 | 0B trace 000042 | 87 receipt 0017
    // | 29 TID 12345678 | 3B "123456\0\0" | 22 F0F4 PAN 4111 11EE EE11 11 | 8B F0F4 "VISA"
    static final String APPROVED = "2700" + "04000000001250" + "490978" + "0B000042" + "870017"
            + "2912345678" + "3B" + "3132333435360000" + "22F0F4411111EE" + "8BF0F4" + "56495341";

    static ZvtTerminal terminal(ByteLink link, int password) {
        return new ZvtTerminal(link, password) {
            @Override
            protected void deliver(Runnable task) {
                task.run();
            }
        };
    }

    static <T> T await(AsyncResource<T> r) {
        long end = System.currentTimeMillis() + 10000;
        while (!r.isDone() && System.currentTimeMillis() < end) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
        assertTrue(r.isDone(), "answered");
        return r.get();
    }

    static Throwable failure(AsyncResource<?> r) {
        long end = System.currentTimeMillis() + 10000;
        while (!r.isDone() && System.currentTimeMillis() < end) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
        Throwable[] seen = new Throwable[1];
        r.except(e -> seen[0] = e);
        assertNotNull(seen[0], "failed");
        return seen[0];
    }

    static Thread start(FakePt pt) {
        Thread t = new Thread(pt, "fake PT");
        t.start();
        return t;
    }

    @Test
    void codecRoundTripsAndStuffsDle() throws IOException {
        Apdu a = new Apdu(0x06, 0x01, new byte[] {0x10, 0x02, 0x10, 0x03});
        byte[] frame = ZvtCodec.frame(ZvtCodec.encode(a));
        int dles = 0;
        for (byte b : frame) {
            if (b == 0x10) {
                dles++;
            }
        }
        assertEquals(6, dles, "two framing DLEs, two doubled pairs");
        MemoryLink[] p = MemoryLink.pair();
        p[0].write(frame);
        Apdu back = ZvtCodec.parse(ZvtCodec.readFrame(p[1], 1000));
        assertTrue(back.is(0x06, 0x01));
        assertArrayEquals(a.data, back.data);
        byte[] big = new byte[300];
        Apdu longOne = ZvtCodec.parse(ZvtCodec.encode(new Apdu(0x06, 0xD3, big)));
        assertEquals(300, longOne.data.length);
        // CRC-16/KERMIT check value; ZVT runs it over the APDU and ETX
        assertEquals(0x2189, kermit("123456789".getBytes()));
        assertEquals(kermit(cat("abc".getBytes(), new byte[] {3})), ZvtCodec.crc("abc".getBytes()));
    }

    static int kermit(byte[] data) {
        int crc = 0;
        for (byte d : data) {
            crc ^= d & 0xff;
            for (int k = 0; k < 8; k++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0x8408 : crc >>> 1;
            }
        }
        return crc;
    }

    @Test
    void saleOverTcpRegistersThenReadsTheStatus() {
        MemoryLink[] p = MemoryLink.pair();
        FakePt pt = new FakePt(p[1], false)
                .then(ok(), completion())
                .then(ok(), new Apdu(0x04, 0xFF, new byte[] {0x0A}), status(APPROVED), completion());
        start(pt);
        ZvtTerminal term = terminal(p[0], 123456);
        term.setSerialFraming(false);
        TerminalResult r = await(term.collect(new TerminalPaymentRequest(1250, "EUR").setReference("o-9")));
        assertTrue(r.isApproved(), String.valueOf(r));
        assertEquals(1250, r.getApprovedAmount());
        assertEquals("EUR", r.getCurrency());
        assertEquals("o-9", r.getReference());
        assertEquals("17:42:3132333435360000", r.getTransactionId());
        assertEquals("VISA", r.getReceipt().getBrand());
        assertEquals("411111**", r.getReceipt().getMaskedPan());
        assertEquals("123456", r.getReceipt().getAuthorizationCode());
        assertEquals("12345678", r.getReceipt().getTerminalId());
        Apdu reg = pt.received.get(0);
        assertTrue(reg.is(0x06, 0x00));
        assertArrayEquals(ZvtCodec.unhex("123456" + "08" + "0978"), reg.data);
        Apdu sale = pt.received.get(1);
        assertTrue(sale.is(0x06, 0x01));
        assertArrayEquals(ZvtCodec.unhex("04000000001250" + "490978"), sale.data);
        p[0].close();
    }

    @Test
    void serialFramingRecoversFromABadCrcAndReportsAbortAsCanceled() {
        MemoryLink[] p = MemoryLink.pair();
        FakePt pt = new FakePt(p[1], true)
                .then(ok(), completion())
                .then(ok(), new Apdu(0x06, 0x1E, new byte[] {0x6C}));
        pt.corruptFirstFrame = true;
        start(pt);
        TerminalResult r = await(terminal(p[0], 0).collect(new TerminalPaymentRequest(500, "EUR")));
        assertEquals(TerminalResult.Status.CANCELED, r.getStatus());
        p[0].close();
    }

    @Test
    void receiptsToAppCollectsPrintLines() {
        MemoryLink[] p = MemoryLink.pair();
        FakePt pt = new FakePt(p[1], false)
                .then(ok(), completion())
                .then(ok(), status(APPROVED),
                        new Apdu(0x06, 0xD1, cat(new byte[] {0x00}, "MERCHANT COPY".getBytes())),
                        new Apdu(0x06, 0xD1, cat(new byte[] {(byte) 0x81}, "end".getBytes())),
                        new Apdu(0x06, 0xD1, cat(new byte[] {0x00}, "CUSTOMER COPY".getBytes())),
                        completion());
        start(pt);
        ZvtTerminal term = terminal(p[0], 0);
        term.setSerialFraming(false);
        term.setReceiptsToApp(true);
        TerminalResult r = await(term.collect(new TerminalPaymentRequest(1250, "EUR")));
        assertTrue(r.isApproved());
        assertArrayEquals(new String[] {"MERCHANT COPY", "end"}, r.getReceipt().getMerchantReceipt());
        assertArrayEquals(new String[] {"CUSTOMER COPY"}, r.getReceipt().getCustomerReceipt());
        assertEquals(0x08 | 0x02 | 0x04 | 0x80, pt.received.get(0).data[3] & 0xff);
        p[0].close();
    }

    @Test
    void refusedCommandIsDeclined() {
        MemoryLink[] p = MemoryLink.pair();
        start(new FakePt(p[1], false).then(ok(), completion()).then(new Apdu(0x84, 0x83, null)));
        ZvtTerminal term = terminal(p[0], 0);
        term.setSerialFraming(false);
        TerminalResult r = await(term.collect(new TerminalPaymentRequest(100, "EUR")));
        assertEquals(TerminalResult.Status.DECLINED, r.getStatus());
        p[0].close();
    }

    @Test
    void silenceAfterAcceptanceIsAnUnknownOutcome() {
        MemoryLink[] p = MemoryLink.pair();
        start(new FakePt(p[1], false).then(ok(), completion()).then(ok()));
        ZvtTerminal term = terminal(p[0], 0);
        term.setSerialFraming(false);
        term.setCardTimeout(300);
        assertTrue(failure(term.collect(new TerminalPaymentRequest(100, "EUR")))
                instanceof TerminalOutcomeUnknownException);
    }

    @Test
    void reversalAndPreAuthorisationFollowUps() {
        MemoryLink[] p = MemoryLink.pair();
        FakePt pt = new FakePt(p[1], false)
                .then(ok(), completion())
                .then(ok(), status("2700870017"), completion())
                .then(ok(), status("2700870018"), completion())
                .then(ok(), status("2700870019"), completion());
        start(pt);
        ZvtTerminal term = terminal(p[0], 123456);
        term.setSerialFraming(false);
        assertTrue(await(term.reverse("17::")).isApproved());
        assertTrue(pt.received.get(1).is(0x06, 0x30));
        assertArrayEquals(ZvtCodec.unhex("123456" + "870017"), pt.received.get(1).data);

        assertTrue(await(term.capture("21:42:3132333435360000:P", 900, "EUR")).isApproved());
        assertTrue(pt.received.get(2).is(0x06, 0x24));
        assertArrayEquals(ZvtCodec.unhex("870021" + "04000000000900" + "490978" + "0B000042"
                + "3B3132333435360000"), pt.received.get(2).data);

        assertTrue(await(term.reverse("21:42:00:P")).isApproved());
        assertTrue(pt.received.get(3).is(0x06, 0x25));
        p[0].close();
    }

    @Test
    void endOfDayReportsTheTotal() {
        MemoryLink[] p = MemoryLink.pair();
        start(new FakePt(p[1], false).then(ok(), completion())
                .then(ok(), status("2700" + "04000000123456" + "490978"), completion()));
        ZvtTerminal term = terminal(p[0], 0);
        term.setSerialFraming(false);
        TerminalReconciliation rec = await(term.reconcile());
        assertTrue(rec.isSuccess());
        assertEquals(123456, rec.getTotalAmount());
        assertEquals("EUR", rec.getCurrency());
        p[0].close();
    }

    @Test
    void linkedRefundIsUnsupportedAndUnlinkedRefundSendsPassword() {
        MemoryLink[] p = MemoryLink.pair();
        FakePt pt = new FakePt(p[1], false).then(ok(), completion()).then(ok(), status("2700"), completion());
        start(pt);
        ZvtTerminal term = terminal(p[0], 1);
        term.setSerialFraming(false);
        assertTrue(failure(term.refund(new TerminalRefundRequest(100, "EUR").setOriginalTransactionId("17::")))
                instanceof UnsupportedOperationException);
        assertTrue(await(term.refund(new TerminalRefundRequest(100, "EUR"))).isApproved());
        assertArrayEquals(ZvtCodec.unhex("000001" + "04000000000100" + "490978"), pt.received.get(1).data);
        p[0].close();
    }
}
