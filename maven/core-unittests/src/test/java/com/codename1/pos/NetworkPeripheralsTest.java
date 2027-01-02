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

import com.codename1.io.link.MemoryLink;
import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.TerminalTransport;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NetworkPeripheralsTest extends UITestBase {

    static final class FakeTransport implements TerminalTransport {
        String url;
        String body;
        Map<String, String> headers;
        int status = 200;
        String answer = "<response success=\"true\" code=\"\" status=\"251658262\"/>";

        @Override
        public void send(String method, String url, Map<String, String> headers, String contentType,
                String body, Callback callback) {
            this.url = url;
            this.body = body;
            this.headers = headers;
            callback.onResponse(status, answer);
        }
    }

    @Test
    void epsonPostsEposPrintXml() {
        EpsonEposPrinter p = new EpsonEposPrinter("10.0.0.5");
        FakeTransport t = new FakeTransport();
        p.setTransport(t);
        final Boolean[] ok = new Boolean[1];
        p.print(new ReceiptDocument().align(ReceiptDocument.CENTER).bold(true).line("A&B").qr("q").cut()).ready(b -> ok[0] = b);
        assertEquals(Boolean.TRUE, ok[0]);
        assertEquals("http://10.0.0.5/cgi-bin/epos/service.cgi?devid=local_printer&timeout=10000", t.url);
        assertTrue(t.body.contains("<text align=\"center\"/><text em=\"true\"/><text>A&amp;B&#10;</text>"), t.body);
        assertTrue(t.body.contains("<symbol type=\"qrcode_model_2\""), t.body);
        assertTrue(t.body.contains("<cut type=\"feed\"/>"), t.body);
        assertEquals("\"\"", t.headers.get("SOAPAction"));
    }

    @Test
    void epsonReportsRefusal() {
        EpsonEposPrinter p = new EpsonEposPrinter("10.0.0.5");
        FakeTransport t = new FakeTransport();
        t.answer = "<response success=\"false\" code=\"EPTR_COVER_OPEN\"/>";
        p.setTransport(t);
        final Throwable[] err = new Throwable[1];
        p.open().except(e -> err[0] = e);
        assertTrue(err[0].getMessage().contains("EPTR_COVER_OPEN"));
        assertTrue(t.body.contains("<pulse drawer=\"drawer_1\""));
    }

    @Test
    void starQueueServesAndConfirms() {
        StarCloudPrnt q = new StarCloudPrnt();
        assertEquals("{\"jobReady\":false}", q.handlePoll("{}"));
        final Boolean[] ok = new Boolean[1];
        q.print(new ReceiptDocument().setWidth(10).align(ReceiptDocument.CENTER).line("Hi")).ready(b -> ok[0] = b);
        final Throwable[] err = new Throwable[1];
        q.printRaw(new byte[] {1}, "image/png").except(e -> err[0] = e);
        String poll = q.handlePoll("{}");
        assertTrue(poll.contains("\"jobReady\":true") && poll.contains("\"jobToken\":\"j1\""), poll);
        assertEquals("text/plain", q.getJobMediaType("j1"));
        assertEquals("    Hi\n", new String(q.getJobData("j1")));
        q.handleConfirm("j1", "200 OK");
        assertEquals(Boolean.TRUE, ok[0]);
        assertEquals(1, q.getPendingCount());
        assertEquals("image/png", q.getJobMediaType(null));
        q.handleConfirm(null, "520 Media error");
        assertNotNull(err[0]);
        assertEquals(0, q.getPendingCount());
        assertNull(q.getJobData("j1"));
    }

    static final class InlineScale extends MtSicsScale {
        InlineScale(MemoryLink l) {
            super(l);
        }

        @Override
        protected void start(Runnable work) {
            work.run();
        }

        @Override
        protected void deliver(Runnable r) {
            r.run();
        }
    }

    @Test
    void scaleParsesWeights() throws IOException {
        assertEquals(100000, MtSicsScale.parse("S S      100.00 g").getMilligrams());
        assertTrue(MtSicsScale.parse("S S      100.00 g").isStable());
        assertFalse(MtSicsScale.parse("S D   1.250 kg").isStable());
        assertEquals(1250000, MtSicsScale.parse("S D   1.250 kg").getMilligrams());
        assertThrows(IOException.class, () -> MtSicsScale.parse("S +"));
        assertThrows(IOException.class, () -> MtSicsScale.parse("S I"));
    }

    @Test
    void scaleSendsCommandAndReadsAnswer() throws IOException {
        MemoryLink[] p = MemoryLink.pair();
        p[1].open();
        p[1].write("S S     12.5 g\r\n".getBytes("ISO-8859-1"));
        final Weight[] got = new Weight[1];
        new InlineScale(p[0]).readStable().ready(w -> got[0] = w);
        assertEquals(12500, got[0].getMilligrams());
        byte[] buf = new byte[16];
        // cn1-rule: ReadsOnce - the link is a queue in memory and answers all that was written
        int n = p[1].read(buf, 0, buf.length, 200);
        assertEquals("S\r\n", new String(buf, 0, n, "ISO-8859-1"));
    }
}
