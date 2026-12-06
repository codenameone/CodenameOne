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

import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalOperation;
import com.codename1.payment.terminal.TerminalOutcomeUnknownException;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/// A cashless reader on an MDB bus, driven by the app as the vending
/// machine controller (VMC), following MDB/ICP level 1 cashless device
/// commands.
///
/// ```java
/// MdbBus myAdapter = (block, timeout) -> new byte[0]; // your adapter board
/// MdbCashlessTerminal reader = new MdbCashlessTerminal(myAdapter);
/// reader.setItemNumber(12);
/// reader.collect(new TerminalPaymentRequest(250, "EUR")).ready(result -> {
///     if (result.isApproved()) {
///         boolean ok = true; // whether the machine dispensed item 12
///         reader.completeVend(ok);
///     }
/// });
/// ```
///
/// A sale enables the reader and waits for the customer to present a card,
/// then asks to vend the price. An approval is delivered before anything is
/// dispensed; call [#completeVend(boolean)] once the product is out, or not,
/// so the reader settles or refunds. With [#setAutoComplete(boolean)] the
/// vend is reported successful at once, for a machine that cannot fail.
/// The approval is an authorization: a vend never completed within five
/// session timeouts is reported failed, and the reader refunds it. The
/// resource [#completeVend(boolean)] returns says whether the money was kept.
///
/// Amounts convert through the reader's scale factor and decimal places
/// from its setup answer.
public class MdbCashlessTerminal extends PaymentTerminal {
    private static final int ADDR = 0x10;
    private static final int RESET = ADDR;
    private static final int SETUP = ADDR | 1;
    private static final int POLL = ADDR | 2;
    private static final int VEND = ADDR | 3;
    private static final int READER = ADDR | 4;

    private final MdbBus bus;
    private int itemNumber = 0xffff;
    private boolean autoComplete;
    private int sessionTimeout = 60000;
    private int scale = 1;
    private int decimals = 2;
    private boolean setUp;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicBoolean cancelRequested = new AtomicBoolean();
    /// 0 none, 1 dispensed, 2 failed.
    private final AtomicInteger vendOutcome = new AtomicInteger();
    private final AtomicReference<AsyncResource<Boolean>> settlement =
            new AtomicReference<AsyncResource<Boolean>>(new AsyncResource<Boolean>());

    /// #### Parameters
    ///
    /// - `bus`: the adapter to the MDB bus
    public MdbCashlessTerminal(MdbBus bus) {
        this.bus = bus;
    }

    /// The item number reported with each vend; 0xFFFF (the default) means
    /// unspecified.
    ///
    /// #### Parameters
    ///
    /// - `itemNumber`: the product's number
    public void setItemNumber(int itemNumber) {
        this.itemNumber = itemNumber;
    }

    /// Reports every approved vend as dispensed at once.
    ///
    /// #### Parameters
    ///
    /// - `autoComplete`: true to skip [#completeVend(boolean)]
    public void setAutoComplete(boolean autoComplete) {
        this.autoComplete = autoComplete;
    }

    /// How long a sale waits for a card and for the reader's answer.
    /// Defaults to a minute.
    ///
    /// #### Parameters
    ///
    /// - `sessionTimeout`: the limit in milliseconds
    public void setSessionTimeout(int sessionTimeout) {
        this.sessionTimeout = sessionTimeout;
    }

    @Override
    public boolean supports(TerminalOperation operation) {
        return operation == TerminalOperation.SALE;
    }

    @Override
    public AsyncResource<TerminalResult> collect(TerminalPaymentRequest request) {
        TerminalOperation missing = missingCapability(request);
        if (missing != null) {
            return unsupported(missing);
        }
        AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        if (!busy.compareAndSet(false, true)) {
            out.error(new IllegalStateException("The reader is busy"));
            return out;
        }
        cancelRequested.set(false);
        vendOutcome.set(0);
        settlement.set(new AsyncResource<Boolean>());
        start(new Sale(request, out));
        return out;
    }

    /// Tells the reader whether the approved product was dispensed. A
    /// failed vend is refunded by the reader.
    ///
    /// #### Parameters
    ///
    /// - `dispensed`: true when the customer got the product
    ///
    /// #### Returns
    ///
    /// true once the reader has kept the payment, false when it refunded it
    /// or the vend could not be reported to it (check the reader's journal)
    public AsyncResource<Boolean> completeVend(boolean dispensed) {
        AsyncResource<Boolean> s = settlement.get();
        vendOutcome.set(dispensed ? 1 : 2);
        return s;
    }

    /// Cancels a sale still waiting for a card or an approval.
    @Override
    public void cancel() {
        cancelRequested.set(true);
    }

    /// Runs `task` on a thread of its own; tests override it.
    ///
    /// #### Parameters
    ///
    /// - `task`: the blocking work
    protected void start(Runnable task) {
        new Thread(task, "MDB").start();
    }

    /// Hands a result to the app on the EDT; tests override it.
    ///
    /// #### Parameters
    ///
    /// - `task`: the delivery
    protected void deliver(Runnable task) {
        CN.callSerially(task);
    }

    /// Waits between polls; tests override it.
    ///
    /// #### Parameters
    ///
    /// - `millis`: how long
    protected void pause(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private byte[] cmd(int... bytes) throws IOException {
        byte[] b = new byte[bytes.length];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) bytes[i];
        }
        byte[] r = null;
        for (int attempt = 0; attempt < 3 && r == null; attempt++) {
            r = bus.transact(b, 200);
        }
        if (r == null) {
            throw new IOException("The cashless reader does not answer");
        }
        return r;
    }

    private void setUpReader() throws IOException {
        if (setUp) {
            return;
        }
        cmd(RESET);
        long end = System.currentTimeMillis() + 5000;
        boolean config = false;
        while (!config) {
            byte[] r = cmd(SETUP, 0x00, 0x01, 0x00, 0x00, 0x00);
            if (r.length >= 8 && r[0] == 0x01) {
                scale = Math.max(1, r[4] & 0xff);
                decimals = r[5] & 0xff;
                config = true;
            } else if (System.currentTimeMillis() > end) {
                throw new IOException("The cashless reader sent no configuration");
            } else {
                cmd(POLL);
                pause(50);
            }
        }
        cmd(SETUP, 0x01, 0xff, 0xff, 0x00, 0x00);
        setUp = true;
    }

    /// The amount in the reader's units: minor units of a two-decimal
    /// currency, rescaled to the reader's decimals and divided by its scale.
    private int toMdb(long amount) {
        long v = amount;
        for (int d = decimals; d < 2; d++) {
            if (v % 10 != 0) {
                throw new IllegalArgumentException("The reader cannot charge " + amount
                        + " with " + decimals + " decimals");
            }
            v /= 10;
        }
        for (int d = 2; d < decimals; d++) {
            v *= 10;
        }
        // The vend request carries 16 bits; a price the reader cannot
        // express exactly must fail here, never be charged truncated.
        if (v % scale != 0 || v / scale > 0xfffe || v < 0) {
            throw new IllegalArgumentException("The reader cannot charge " + amount
                    + " (scale " + scale + ", " + decimals + " decimals)");
        }
        return (int) (v / scale);
    }

    private long fromMdb(int value) {
        long v = (long) value * scale;
        for (int d = decimals; d < 2; d++) {
            v *= 10;
        }
        for (int d = 2; d < decimals; d++) {
            v /= 10;
        }
        return v;
    }

    /// Polls until the reader reports one of `wanted`, or a session end.
    private byte[] pollFor(long deadline, int... wanted) throws IOException {
        while (true) {
            byte[] r = cmd(POLL);
            if (r.length > 0) {
                int code = r[0] & 0xff;
                for (int w : wanted) {
                    if (code == w) {
                        return r;
                    }
                }
                if (code == 0x00) {
                    setUp = false;
                    throw new IOException("The cashless reader reset");
                }
            }
            if (System.currentTimeMillis() > deadline) {
                return null;
            }
            pause(100);
        }
    }

    private final class Sale implements Runnable {
        private final TerminalPaymentRequest request;
        private final AsyncResource<TerminalResult> out;

        Sale(TerminalPaymentRequest request, AsyncResource<TerminalResult> out) {
            this.request = request;
            this.out = out;
        }

        @Override
        public void run() {
            TerminalResult result = null;
            Throwable error = null;
            boolean approved = false;
            boolean vendSent = false;
            try {
                setUpReader();
                // the reader's scale is known only after setup
                int price = toMdb(request.getAmount());
                cmd(READER, 0x01);
                long deadline = System.currentTimeMillis() + sessionTimeout;
                byte[] begin = null;
                while (begin == null && !cancelRequested.get() && System.currentTimeMillis() < deadline) {
                    begin = pollFor(System.currentTimeMillis() + 500, 0x03);
                }
                if (begin == null) {
                    cmd(READER, 0x00);
                    result = new TerminalResult.Builder(TerminalResult.Status.CANCELED)
                            .message(cancelRequested.get() ? "Canceled" : "No card presented")
                            .reference(request.getReference()).build();
                } else {
                    vendSent = true;
                    cmd(VEND, 0x00, price >> 8, price & 0xff, itemNumber >> 8, itemNumber & 0xff);
                    byte[] answer = pollFor(System.currentTimeMillis() + sessionTimeout, 0x05, 0x06, 0x04);
                    if (answer == null) {
                        throw new TerminalOutcomeUnknownException("The reader did not answer the vend", null);
                    }
                    if ((answer[0] & 0xff) == 0x05) {
                        approved = true;
                        int amt = answer.length >= 3 ? ((answer[1] & 0xff) << 8) | (answer[2] & 0xff) : price;
                        result = new TerminalResult.Builder(TerminalResult.Status.APPROVED)
                                .amount(fromMdb(amt), request.getCurrency())
                                .reference(request.getReference()).build();
                    } else {
                        result = new TerminalResult.Builder(TerminalResult.Status.DECLINED)
                                .message((answer[0] & 0xff) == 0x06 ? "Vend denied" : "The reader cancelled the session")
                                .reference(request.getReference()).build();
                    }
                }
            } catch (TerminalOutcomeUnknownException e) {
                error = e;
            } catch (IOException e) {
                error = vendSent ? unknown(e) : e;
            } catch (RuntimeException e) {
                error = e;
            }
            final TerminalResult r = result;
            final Throwable e = error;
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
            finish(approved && error == null);
        }

        private TerminalOutcomeUnknownException unknown(Throwable cause) {
            // The vend request went out: the reader may have approved it and
            // may still settle, so this is never a plain failure.
            TerminalOutcomeUnknownException u = new TerminalOutcomeUnknownException(
                    "Lost the reader after the vend request: " + cause.getMessage(), null);
            u.initCause(cause);
            return u;
        }

        private void finish(boolean approved) {
            AsyncResource<Boolean> settled = settlement.get();
            boolean kept = false;
            try {
                if (approved) {
                    if (autoComplete) {
                        vendOutcome.set(1);
                    }
                    long deadline = System.currentTimeMillis() + 5L * sessionTimeout;
                    while (vendOutcome.get() == 0 && System.currentTimeMillis() < deadline) {
                        pause(50);
                    }
                    if (vendOutcome.get() == 1) {
                        cmd(VEND, 0x02, itemNumber >> 8, itemNumber & 0xff);
                        kept = true;
                    } else {
                        cmd(VEND, 0x03);
                    }
                }
                cmd(VEND, 0x04);
                pollFor(System.currentTimeMillis() + 5000, 0x07);
                cmd(READER, 0x00);
            } catch (IOException e) {
                setUp = false;
            } finally {
                busy.set(false);
                settled.complete(Boolean.valueOf(kept));
            }
        }
    }
}
