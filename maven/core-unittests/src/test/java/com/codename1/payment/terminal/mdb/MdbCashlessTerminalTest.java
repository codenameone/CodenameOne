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
package com.codename1.payment.terminal.mdb;

import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.util.AsyncResource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MdbCashlessTerminalTest extends UITestBase {

    /// Answers POLL from a queue (empty = ACK); every other command ACKs,
    /// SETUP config data answers the reader's configuration.
    static final class FakeBus implements MdbBus {
        final Deque<byte[]> polls = new ArrayDeque<byte[]>();
        final List<String> sent = new ArrayList<String>();

        @Override
        public byte[] transact(byte[] block, int timeout) {
            StringBuilder sb = new StringBuilder();
            for (byte b : block) {
                sb.append(String.format("%02x", b & 0xff));
            }
            sent.add(sb.toString());
            int c = block[0] & 0xff;
            if (c == 0x11 && block[1] == 0) {
                // config: level 1, country 0978, scale 5, 2 decimals, 5s, options 0
                return new byte[] {0x01, 0x01, 0x09, 0x78, 0x05, 0x02, 0x05, 0x00};
            }
            if (c == 0x12 && !polls.isEmpty()) {
                return polls.poll();
            }
            return new byte[0];
        }
    }

    static MdbCashlessTerminal reader(FakeBus bus) {
        return new MdbCashlessTerminal(bus) {
            @Override
            protected void start(Runnable task) {
                task.run();
            }

            @Override
            protected void deliver(Runnable task) {
                task.run();
            }

            @Override
            protected void pause(int millis) {
            }
        };
    }

    @Test
    void approvedVendIsCompletedAndSessionClosed() {
        FakeBus bus = new FakeBus();
        bus.polls.add(new byte[0]);
        bus.polls.add(new byte[] {0x03, 0x00, 0x64});            // begin session, funds
        bus.polls.add(new byte[] {0x05, 0x00, 0x32});            // vend approved 50 * 5
        bus.polls.add(new byte[] {0x07});                        // end session
        MdbCashlessTerminal r = reader(bus);
        r.setItemNumber(12);
        r.setAutoComplete(true);
        AsyncResource<TerminalResult> res = r.collect(new TerminalPaymentRequest(250, "EUR"));
        assertTrue(res.isDone());
        assertTrue(res.get().isApproved());
        assertEquals(250, res.get().getApprovedAmount());
        assertTrue(bus.sent.contains("130000320000".substring(0, 2) + "000032000c"), bus.sent.toString());
        assertTrue(bus.sent.contains("1302000c"), "vend success");
        assertTrue(bus.sent.contains("1304"), "session complete");
        assertEquals("1400", bus.sent.get(bus.sent.size() - 1));
    }

    @Test
    void deniedVendIsDeclined() {
        FakeBus bus = new FakeBus();
        bus.polls.add(new byte[] {0x03, 0x00, 0x64});
        bus.polls.add(new byte[] {0x06});
        bus.polls.add(new byte[] {0x07});
        AsyncResource<TerminalResult> res = reader(bus).collect(new TerminalPaymentRequest(250, "EUR"));
        assertEquals(TerminalResult.Status.DECLINED, res.get().getStatus());
        assertFalse(bus.sent.contains("1302ffff"));
    }

    @Test
    void noCardTimesOutAsCanceled() {
        FakeBus bus = new FakeBus();
        MdbCashlessTerminal r = reader(bus);
        r.setSessionTimeout(50);
        AsyncResource<TerminalResult> res = r.collect(new TerminalPaymentRequest(250, "EUR"));
        assertEquals(TerminalResult.Status.CANCELED, res.get().getStatus());
    }
}
