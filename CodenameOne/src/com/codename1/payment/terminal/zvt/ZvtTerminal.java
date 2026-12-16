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
import com.codename1.io.link.TcpLink;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalReconciliation;
import com.codename1.payment.terminal.TerminalRefundRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.payment.terminal.zvt.ZvtCodec.Apdu;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/// A card terminal that speaks ZVT, the till protocol of the German-speaking
/// markets, over a serial cable, USB or the local network.
///
/// ```java
/// ZvtTerminal terminal = new ZvtTerminal(new TcpLink("192.168.1.80", 20007), 0);
/// terminal.collect(new TerminalPaymentRequest(1250, "EUR")).ready(result -> {
///     if (result.isApproved()) {
///         System.out.println("Keep " + result.getTransactionId() + " to reverse it");
///     }
/// });
/// ```
///
/// The terminal handles the card and the bank; the app sends an amount and
/// gets the outcome. Over TCP the APDUs go as they are (20007 is the usual
/// port); over a serial line or USB they are framed with DLE/STX and a CRC,
/// and each frame is acknowledged. [#setSerialFraming(boolean)] chooses,
/// and defaults to framing on every link but a [TcpLink].
///
/// Supported: sale, pre-authorisation and its booking (capture), reversal,
/// unlinked refund and the end-of-day. ZVT has no refund of a given payment;
/// reverse it the same day, or refund an amount. With
/// [#setReceiptsToApp(boolean)] the terminal sends its receipts to the app
/// instead of printing them, and the app must then print them.
///
/// The transaction ID is the terminal's receipt number, with what booking a
/// pre-authorisation needs; keep it as an opaque string.
public class ZvtTerminal extends PaymentTerminal {
    private static final int RESULT_ABORTED = 0x6c;
    private static final int[] OK = {0x80, 0x00, 0x00};

    private final ByteLink link;
    private final int password;
    private boolean serialFraming;
    private boolean receiptsToApp;
    private int cardTimeout = 180000;
    private boolean registered;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicBoolean abortRequested = new AtomicBoolean();

    /// #### Parameters
    ///
    /// - `link`: the connection to the terminal; it is opened when needed
    ///
    /// - `password`: the terminal's six digit till password, often 0 or
    ///   123456
    public ZvtTerminal(ByteLink link, int password) {
        this.link = link;
        this.password = password;
        this.serialFraming = !(link instanceof TcpLink);
    }

    /// Whether APDUs go in DLE/STX frames with a CRC and acknowledgement, as
    /// on a serial line, or as they are, as over TCP.
    ///
    /// #### Parameters
    ///
    /// - `serialFraming`: true to frame
    public void setSerialFraming(boolean serialFraming) {
        this.serialFraming = serialFraming;
    }

    /// Asks the terminal to send its receipts to the app, in
    /// [TerminalResult#getReceipt()], rather than print them. The app is
    /// then responsible for printing; a cardholder is entitled to one.
    ///
    /// #### Parameters
    ///
    /// - `receiptsToApp`: true to receive the receipts
    public void setReceiptsToApp(boolean receiptsToApp) {
        if (this.receiptsToApp != receiptsToApp) {
            this.receiptsToApp = receiptsToApp;
            registered = false;
        }
    }

    /// The longest the terminal may stay silent during an operation before
    /// the outcome is reported unknown. Defaults to three minutes; a
    /// terminal sends intermediate status while it waits for the card.
    ///
    /// #### Parameters
    ///
    /// - `cardTimeout`: the limit in milliseconds
    public void setCardTimeout(int cardTimeout) {
        this.cardTimeout = cardTimeout;
    }

    @Override
    public boolean supports(TerminalOperation operation) {
        switch (operation) {
            case SALE:
            case PRE_AUTHORIZATION:
            case CAPTURE:
            case REVERSAL:
            case UNLINKED_REFUND:
            case RECONCILIATION:
                return true;
            case RECEIPT_DATA:
                return receiptsToApp;
            default:
                return false;
        }
    }

    @Override
    public AsyncResource<TerminalResult> collect(TerminalPaymentRequest request) {
        TerminalOperation missing = missingCapability(request);
        if (missing != null) {
            return unsupported(missing);
        }
        int cc = ZvtCodec.currencyNumber(request.getCurrency());
        if (cc < 0) {
            return failed(new IllegalArgumentException("Unsupported currency " + request.getCurrency()));
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        put(data, 0x04, ZvtCodec.bcd(request.getAmount(), 6));
        put(data, 0x49, ZvtCodec.bcd(cc, 2));
        boolean pre = request.isPreAuthorization();
        return money(new Apdu(0x06, pre ? 0x22 : 0x01, data.toByteArray()), pre, request.getReference());
    }

    /// Books a pre-authorisation (Book Total, 06 24) for `amount`.
    @Override
    public AsyncResource<TerminalResult> capture(String transactionId, long amount, String currency) {
        TxId id = TxId.parse(transactionId);
        int cc = ZvtCodec.currencyNumber(currency);
        if (id == null || cc < 0) {
            return failed(new IllegalArgumentException("Not a ZVT pre-authorisation, or unsupported currency"));
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        put(data, 0x87, ZvtCodec.bcd(id.receipt, 2));
        put(data, 0x04, ZvtCodec.bcd(amount, 6));
        put(data, 0x49, ZvtCodec.bcd(cc, 2));
        if (id.trace >= 0) {
            put(data, 0x0B, ZvtCodec.bcd(id.trace, 3));
        }
        if (id.aid != null) {
            put(data, 0x3B, id.aid);
        }
        return money(new Apdu(0x06, 0x24, data.toByteArray()), false, null);
    }

    /// Reverses a payment of the current batch (06 30), or releases a
    /// pre-authorisation (06 25).
    @Override
    public AsyncResource<TerminalResult> reverse(String transactionId) {
        TxId id = TxId.parse(transactionId);
        if (id == null) {
            return failed(new IllegalArgumentException("Not a ZVT transaction ID: " + transactionId));
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        if (!id.preAuthorization) {
            data.write(ZvtCodec.bcd(password, 3), 0, 3);
        }
        put(data, 0x87, ZvtCodec.bcd(id.receipt, 2));
        return money(new Apdu(0x06, id.preAuthorization ? 0x25 : 0x30, data.toByteArray()), false, null);
    }

    /// Refunds an amount (06 31). ZVT cannot refund a given payment, so a
    /// request naming one is refused; reverse it instead.
    @Override
    public AsyncResource<TerminalResult> refund(TerminalRefundRequest request) {
        if (!request.isUnlinked()) {
            return unsupported(TerminalOperation.REFUND);
        }
        int cc = ZvtCodec.currencyNumber(request.getCurrency());
        if (cc < 0) {
            return failed(new IllegalArgumentException("Unsupported currency " + request.getCurrency()));
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(ZvtCodec.bcd(password, 3), 0, 3);
        put(data, 0x04, ZvtCodec.bcd(request.getAmount(), 6));
        put(data, 0x49, ZvtCodec.bcd(cc, 2));
        return money(new Apdu(0x06, 0x31, data.toByteArray()), false, request.getReference());
    }

    /// Runs the end-of-day (06 50), which closes the batch and sends it to
    /// the acquirer.
    @Override
    public AsyncResource<TerminalReconciliation> reconcile() {
        final AsyncResource<TerminalReconciliation> out = new AsyncResource<TerminalReconciliation>();
        if (!busy.compareAndSet(false, true)) {
            out.error(new IllegalStateException("The terminal is busy"));
            return out;
        }
        final Apdu cmd = new Apdu(0x06, 0x50, ZvtCodec.bcd(password, 3));
        abortRequested.set(false);
        start(new EndOfDay(cmd, out));
        return out;
    }

    /// Asks the terminal to abort (06 B0). Terminals honour it while waiting
    /// for the card; once the card is read the operation usually completes.
    @Override
    public void cancel() {
        if (!busy.get()) {
            return;
        }
        // Only the operation's own thread touches the link: an abort written
        // from here could interleave with its ACKs and replies. It sends 06 B0
        // at its next wait, or skips the command when it has not sent it yet.
        abortRequested.set(true);
    }

    /// Runs `task` on a thread of its own; tests override it.
    ///
    /// #### Parameters
    ///
    /// - `task`: the blocking work
    protected void start(Runnable task) {
        new Thread(task, "ZVT").start();
    }

    /// Hands a result to the app on the EDT; tests override it.
    ///
    /// #### Parameters
    ///
    /// - `task`: the delivery
    protected void deliver(Runnable task) {
        CN.callSerially(task);
    }

    private AsyncResource<TerminalResult> money(Apdu cmd, boolean preAuthorization, String reference) {
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (!busy.compareAndSet(false, true)) {
            out.error(new IllegalStateException("The terminal is busy"));
            return out;
        }
        abortRequested.set(false);
        start(new Money(cmd, preAuthorization, reference, out));
        return out;
    }

    private static void put(ByteArrayOutputStream out, int bmp, byte[] value) {
        out.write(bmp);
        out.write(value, 0, value.length);
    }

    private void complete(final AsyncResource<TerminalResult> out, final TerminalResult result, final Throwable error) {
        busy.set(false);
        deliver(new Deliver(out, result, error));
    }

    private static final class Deliver implements Runnable {
        private final AsyncResource<TerminalResult> out;
        private final TerminalResult result;
        private final Throwable error;

        Deliver(AsyncResource<TerminalResult> out, TerminalResult result, Throwable error) {
            this.out = out;
            this.result = result;
            this.error = error;
        }

        @Override
        public void run() {
            if (error != null) {
                out.error(error);
            } else {
                out.complete(result);
            }
        }
    }

    /// What the terminal said during one command.
    private static final class Exchange {
        boolean accepted;
        int refusal = -1;
        boolean completed;
        int abortCode = -1;
        byte[][] status;
        final List<String> merchant = new ArrayList<String>();
        final List<String> customer = new ArrayList<String>();
        final List<String> pending = new ArrayList<String>();
        int receiptsClosed;
    }

    /// Opens and registers as needed, sends `cmd` and follows the terminal
    /// until it completes or aborts.
    private Exchange execute(Apdu cmd) throws IOException {
        link.open();
        if (abortRequested.getAndSet(false)) {
            return canceledBeforeSending();
        }
        if (!registered) {
            int config = 0x08;
            if (receiptsToApp) {
                config |= 0x02 | 0x04 | 0x80;
            }
            ByteArrayOutputStream reg = new ByteArrayOutputStream();
            reg.write(ZvtCodec.bcd(password, 3), 0, 3);
            reg.write(config);
            reg.write(ZvtCodec.bcd(978, 2), 0, 2);
            Exchange r = dialog(new Apdu(0x06, 0x00, reg.toByteArray()), false);
            if (!r.completed) {
                throw new IOException("The terminal refused registration"
                        + (r.abortCode >= 0 ? " (" + describe(r.abortCode) + ")" : ""));
            }
            registered = true;
        }
        if (abortRequested.getAndSet(false)) {
            return canceledBeforeSending();
        }
        return dialog(cmd, true);
    }

    private static Exchange canceledBeforeSending() {
        Exchange ex = new Exchange();
        ex.accepted = true;
        ex.abortCode = RESULT_ABORTED;
        return ex;
    }

    /// Once a money command may have reached the terminal, a missing or odd
    /// answer is an unknown outcome, never a plain error: the terminal can be
    /// charging the card while its 80 00 is late or lost.
    private TerminalOutcomeUnknownException unknown(String message, Throwable cause) {
        TerminalOutcomeUnknownException e = new TerminalOutcomeUnknownException(message, null);
        if (cause != null) {
            e.initCause(cause);
        }
        return e;
    }

    private Exchange dialog(Apdu cmd, boolean money) throws IOException {
        Exchange ex = new Exchange();
        Apdu first;
        try {
            send(cmd, true);
            first = receive(10000);
        } catch (IOException e) {
            if (money) {
                throw unknown("The terminal may have taken the command: " + e.getMessage(), e);
            }
            throw e;
        }
        if (first == null) {
            if (money) {
                throw unknown("The terminal did not confirm the command", null);
            }
            throw new IOException("The terminal did not answer");
        }
        if (first.cls == 0x84) {
            ex.refusal = first.instr;
            return ex;
        }
        if (first.cls != 0x80) {
            if (money) {
                throw unknown("Unexpected answer " + first, null);
            }
            throw new IOException("Unexpected answer " + first);
        }
        ex.accepted = true;
        try {
            return follow(ex);
        } catch (TerminalOutcomeUnknownException e) {
            throw e;
        } catch (IOException e) {
            // Accepted and then lost: the terminal may have charged the card.
            throw unknown("Lost the terminal mid-operation: " + e.getMessage(), e);
        }
    }

    private Exchange follow(Exchange ex) throws IOException {
        long deadline = System.currentTimeMillis() + cardTimeout;
        while (true) {
            if (abortRequested.getAndSet(false)) {
                // No ACK wait: the terminal may be sending an APDU (the 06 0F
                // completion) right now, and waiting would swallow it. The
                // ACK is skipped by the frame reader like any stray byte.
                send(new Apdu(0x06, 0xB0, null), false);
            }
            Apdu m = receive(500);
            if (m == null) {
                if (System.currentTimeMillis() > deadline) {
                    throw new TerminalOutcomeUnknownException("The terminal went silent mid-operation", null);
                }
                continue;
            }
            deadline = System.currentTimeMillis() + cardTimeout;
            if (m.cls == 0x80 || m.cls == 0x84) {
                // our abort's acknowledgement
                continue;
            }
            if (m.is(0x04, 0xFF)) {
                reply(OK);
            } else if (m.is(0x04, 0x0F)) {
                ex.status = ZvtCodec.bitmaps(m.data, 0);
                reply(OK);
            } else if (m.is(0x06, 0xD1)) {
                printLine(ex, m.data);
                reply(OK);
            } else if (m.is(0x06, 0xD3)) {
                printBlock(ex, m.data);
                reply(OK);
            } else if (m.is(0x06, 0x0F)) {
                reply(OK);
                ex.completed = true;
                return ex;
            } else if (m.is(0x06, 0x1E)) {
                reply(OK);
                ex.abortCode = m.data.length > 0 ? m.data[0] & 0xff : 0xff;
                return ex;
            } else {
                reply(new int[] {0x84, 0x83, 0x00});
            }
        }
    }

    private void reply(int[] bytes) throws IOException {
        byte[] b = new byte[bytes.length];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) bytes[i];
        }
        writeApdu(b, true);
    }

    private void send(Apdu a, boolean waitForAck) throws IOException {
        writeApdu(ZvtCodec.encode(a), waitForAck);
    }

    private void writeApdu(byte[] apdu, boolean waitForAck) throws IOException {
        if (!serialFraming) {
            link.write(apdu);
            return;
        }
        byte[] frame = ZvtCodec.frame(apdu);
        for (int attempt = 0; attempt < 3; attempt++) {
            link.write(frame);
            if (!waitForAck) {
                return;
            }
            int b = link.readByte(5000);
            if (b == ZvtCodec.ACK) {
                return;
            }
        }
        throw new IOException("The terminal did not acknowledge");
    }

    private Apdu receive(int timeout) throws IOException {
        if (!serialFraming) {
            return ZvtCodec.readApdu(link, timeout);
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                byte[] apdu = ZvtCodec.readFrame(link, timeout);
                if (apdu == null) {
                    return null;
                }
                link.write(new byte[] {ZvtCodec.ACK});
                return ZvtCodec.parse(apdu);
            } catch (ZvtCodec.BadFrame e) {
                link.write(new byte[] {ZvtCodec.NAK});
            }
        }
        throw new IOException("Repeated bad frames from the terminal");
    }

    private static void printLine(Exchange ex, byte[] data) {
        if (data.length == 0) {
            return;
        }
        int attr = data[0] & 0xff;
        if (attr == 0xff) {
            ex.pending.add("");
            return;
        }
        ex.pending.add(text(data, 1, data.length - 1));
        if ((attr & 0x80) != 0 && attr != 0x80) {
            closeReceipt(ex, 0);
        }
    }

    private static void printBlock(Exchange ex, byte[] data) {
        int type = 0;
        boolean last = false;
        int i = data.length > 0 && (data[0] & 0xff) == 0x06 ? 1 : 0;
        int[] tl = ZvtCodec.tlvLength(data, i);
        int end = tl == null ? data.length : Math.min(data.length, tl[0] + tl[1]);
        i = tl == null ? i : tl[0];
        List<String> lines = new ArrayList<String>();
        while (i < end) {
            int tag = data[i++] & 0xff;
            if ((tag & 0x1f) == 0x1f && i < end) {
                tag = (tag << 8) | (data[i++] & 0xff);
            }
            tl = ZvtCodec.tlvLength(data, i);
            if (tl == null) {
                break;
            }
            int vs = tl[0];
            int vl = Math.min(tl[1], end - vs);
            if (tag == 0x25) {
                // print texts: walk inside it
                end = vs + vl;
                i = vs;
                continue;
            }
            if (tag == 0x07) {
                lines.add(text(data, vs, vl));
            } else if (tag == 0x09 && vl > 0) {
                int a = data[vs] & 0xff;
                last = (a & 0x80) != 0 && a != 0x80;
            } else if (tag == 0x1F07 && vl > 0) {
                type = data[vs] & 0xff;
            }
            i = vs + vl;
        }
        ex.pending.addAll(lines);
        if (last || type != 0) {
            closeReceipt(ex, type);
        }
    }

    /// Files the collected lines: by the terminal's receipt type when it
    /// gives one, else the first receipt is the merchant's and the next the
    /// cardholder's, the order German terminals print them.
    private static void closeReceipt(Exchange ex, int type) {
        if (ex.pending.isEmpty()) {
            return;
        }
        boolean merchant = type == 1 || (type == 0 && ex.receiptsClosed == 0);
        (merchant ? ex.merchant : ex.customer).addAll(ex.pending);
        ex.pending.clear();
        ex.receiptsClosed++;
    }

    private static String text(byte[] data, int offset, int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = offset; i < offset + length; i++) {
            int c = data[i] & 0xff;
            if (c == 0) {
                break;
            }
            sb.append((char) c);
        }
        return sb.toString();
    }

    static String describe(int code) {
        switch (code) {
            case 0x64: return "card not readable";
            case 0x65: return "card data not present";
            case 0x6a: return "card rejected";
            case RESULT_ABORTED: return "aborted by timeout or the abort key";
            case 0x9a: return "ZVT protocol error";
            case 0xc5: return "payment method not supported";
            case 0xc6: return "currency not applicable";
            case 0xcd: return "cashback not possible";
            default: return "ZVT error 0x" + ZvtCodec.hex(code);
        }
    }

    private TerminalResult result(Exchange ex, boolean preAuthorization, String reference) {
        byte[][] s = ex.status;
        // 06 1E's code wins over an earlier status; a completion (06 0F)
        // without a status, from a terminal that sends none, is a success.
        int code;
        if (ex.abortCode >= 0) {
            code = ex.abortCode == 0 ? 0xff : ex.abortCode;
        } else if (s != null && s[0x27] != null && s[0x27].length > 0) {
            code = s[0x27][0] & 0xff;
        } else {
            code = ex.completed ? 0 : -1;
        }
        if (!ex.accepted) {
            return new TerminalResult.Builder(TerminalResult.Status.DECLINED)
                    .message("The terminal refused the command (84 " + ZvtCodec.hex(ex.refusal) + ")")
                    .reference(reference).build();
        }
        TerminalResult.Status st;
        if (code == 0 && ex.completed) {
            st = TerminalResult.Status.APPROVED;
        } else if (code == RESULT_ABORTED) {
            st = TerminalResult.Status.CANCELED;
        } else {
            st = TerminalResult.Status.DECLINED;
        }
        closeReceipt(ex, 0);
        TerminalResult.Builder b = new TerminalResult.Builder(st)
                .message(st == TerminalResult.Status.APPROVED ? null : describe(code < 0 ? 0xff : code))
                .reference(reference);
        if (s != null) {
            String cur = s[0x49] == null ? null : ZvtCodec.currencyCode((int) ZvtCodec.number(s[0x49], 0, 2));
            if (s[0x04] != null) {
                b.amount(ZvtCodec.number(s[0x04], 0, 6), cur);
            }
            if (s[0x87] != null) {
                TxId id = new TxId();
                id.receipt = (int) ZvtCodec.number(s[0x87], 0, 2);
                id.trace = s[0x0B] == null ? -1 : (int) ZvtCodec.number(s[0x0B], 0, 3);
                id.aid = s[0x3B];
                id.preAuthorization = preAuthorization;
                b.transactionId(id.toString());
            }
            CardReceipt r = new CardReceipt();
            if (s[0x8B] != null) {
                r.setBrand(text(s[0x8B], 0, s[0x8B].length));
            }
            if (s[0x22] != null) {
                r.setMaskedPan(ZvtCodec.digits(s[0x22], 0, s[0x22].length));
            }
            if (s[0x3B] != null) {
                r.setAuthorizationCode(text(s[0x3B], 0, s[0x3B].length).trim());
            }
            if (s[0x29] != null) {
                r.setTerminalId(ZvtCodec.digits(s[0x29], 0, 4));
            }
            if (s[0x2A] != null) {
                r.setMerchantId(text(s[0x2A], 0, s[0x2A].length).trim());
            }
            if (!ex.merchant.isEmpty()) {
                r.setMerchantReceipt(ex.merchant.toArray(new String[ex.merchant.size()]));
            }
            if (!ex.customer.isEmpty()) {
                r.setCustomerReceipt(ex.customer.toArray(new String[ex.customer.size()]));
            }
            b.receipt(r);
        }
        return b.build();
    }

    /// The end-of-day receipt lines, or null; copied by hand so no cast sits
    /// under the caller's catch (ParparVM does not check casts).
    private static String[] report(Exchange ex) {
        int n = ex.merchant.size() + ex.customer.size();
        if (n == 0) {
            return null;
        }
        String[] out = new String[n];
        int i = 0;
        for (String s : ex.merchant) {
            out[i++] = s;
        }
        for (String s : ex.customer) {
            out[i++] = s;
        }
        return out;
    }

    private void dropLink() {
        registered = false;
        link.close();
    }

    /// The pieces of a ZVT payment the follow-up commands need, as one
    /// string: `receipt:trace:aid[:P]`.
    static final class TxId {
        int receipt;
        int trace = -1;
        byte[] aid;
        boolean preAuthorization;

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append(receipt).append(':');
            if (trace >= 0) {
                sb.append(trace);
            }
            sb.append(':');
            if (aid != null) {
                sb.append(ZvtCodec.hex(aid));
            }
            if (preAuthorization) {
                sb.append(":P");
            }
            return sb.toString();
        }

        static TxId parse(String s) {
            if (s == null) {
                return null;
            }
            String[] parts = split(s);
            try {
                TxId id = new TxId();
                id.receipt = Integer.parseInt(parts[0]);
                if (parts.length > 1 && parts[1].length() > 0) {
                    id.trace = Integer.parseInt(parts[1]);
                }
                if (parts.length > 2 && parts[2].length() > 0) {
                    id.aid = ZvtCodec.unhex(parts[2]);
                }
                id.preAuthorization = parts.length > 3 && "P".equals(parts[3]);
                return id;
            } catch (NumberFormatException e) {
                return null;
            }
        }

        private static String[] split(String s) {
            List<String> out = new ArrayList<String>();
            int start = 0;
            int i = s.indexOf(':');
            while (i >= 0) {
                out.add(s.substring(start, i));
                start = i + 1;
                i = s.indexOf(':', start);
            }
            out.add(s.substring(start));
            return out.toArray(new String[out.size()]);
        }
    }

    private final class Money implements Runnable {
        private final Apdu cmd;
        private final boolean preAuthorization;
        private final String reference;
        private final AsyncResource<TerminalResult> out;

        Money(Apdu cmd, boolean preAuthorization, String reference, AsyncResource<TerminalResult> out) {
            this.cmd = cmd;
            this.preAuthorization = preAuthorization;
            this.reference = reference;
            this.out = out;
        }

        @Override
        public void run() {
            try {
                Exchange ex = execute(cmd);
                complete(out, result(ex, preAuthorization, reference), null);
            } catch (IOException e) {
                dropLink();
                complete(out, null, e);
            } catch (RuntimeException e) {
                dropLink();
                complete(out, null, e);
            }
        }
    }

    private final class EndOfDay implements Runnable {
        private final Apdu cmd;
        private final AsyncResource<TerminalReconciliation> out;

        EndOfDay(Apdu cmd, AsyncResource<TerminalReconciliation> out) {
            this.cmd = cmd;
            this.out = out;
        }

        @Override
        public void run() {
            TerminalReconciliation rec = null;
            Throwable err = null;
            try {
                Exchange ex = execute(cmd);
                byte[][] s = ex.status;
                long total = s != null && s[0x04] != null ? ZvtCodec.number(s[0x04], 0, 6) : -1;
                String cur = s != null && s[0x49] != null
                        ? ZvtCodec.currencyCode((int) ZvtCodec.number(s[0x49], 0, 2)) : null;
                closeReceipt(ex, 0);
                rec = new TerminalReconciliation(ex.completed, -1, total, cur,
                        ex.completed ? null : describe(ex.abortCode < 0 ? 0xff : ex.abortCode),
                        report(ex));
            } catch (IOException e) {
                dropLink();
                err = e;
            } catch (RuntimeException e) {
                dropLink();
                err = e;
            }
            busy.set(false);
            final TerminalReconciliation r = rec;
            final Throwable e = err;
            deliver(new Runnable() {
                @Override
                public void run() {
                    if (e != null) {
                        out.error(e);
                    } else {
                        out.complete(r);
                    }
                }
            });
        }
    }

    /// Registers this provider with [com.codename1.payment.terminal.TerminalRegistry] as "zvt".
    /// Its settings:
    ///
    /// - `host`: the terminal's address, for a network connection
    /// - `port`: its port, default 20007
    /// - `serial`: the serial device, such as COM3, instead of host
    /// - `baud`: the serial speed, default 9600
    /// - `password`: the till password, default 0
    /// - `receiptsToApp`: "true" to print receipts in the app
    public static void register() {
        com.codename1.payment.terminal.TerminalRegistry.register("zvt", new Factory());
    }

    private static final class Factory implements com.codename1.payment.terminal.TerminalFactory {
        @Override
        public PaymentTerminal create(com.codename1.payment.terminal.TerminalSettings s) {
            ByteLink link;
            if (s.get("serial") != null) {
                link = new com.codename1.io.link.SerialLink(s.get("serial"), s.getInt("baud", 9600));
            } else {
                link = new TcpLink(s.require("host"), s.getInt("port", 20007));
            }
            ZvtTerminal t = new ZvtTerminal(link, s.getInt("password", 0));
            t.setReceiptsToApp(s.getBoolean("receiptsToApp", false));
            return t;
        }
    }
}
