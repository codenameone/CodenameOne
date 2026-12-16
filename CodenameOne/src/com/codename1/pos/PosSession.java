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

import com.codename1.io.Log;
import com.codename1.payment.terminal.CardReceipt;
import com.codename1.payment.terminal.PaymentTerminal;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.ui.CN;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

/// One checkout station: a payment terminal and the peripherals around it.
/// Every device is optional and any implementation fits, so the same
/// checkout code runs a phone with Tap to Pay, a counter with a ZVT
/// terminal and an ESC/POS printer, or a smart terminal with everything
/// built in.
///
/// ```java
/// com.codename1.payment.terminal.zvt.ZvtTerminal.register();
/// TerminalSettings settings = new TerminalSettings().set("host", "192.168.1.40");
/// EscPosPrinter printer = new EscPosPrinter(new com.codename1.io.link.TcpLink("192.168.1.60", 9100));
/// PosSession pos = new PosSession(TerminalRegistry.create("zvt", settings))
///         .setPrinter(printer)
///         .setDrawer(printer);
/// ReceiptDocument sale = new ReceiptDocument().line("Latte").columns("Total", "3.50");
/// pos.pay(new TerminalPaymentRequest(350, "EUR"), sale).ready(result -> {
///     // printed already when approved
/// });
/// ```
///
/// A peripheral that fails never fails the payment: the money has moved
/// either way. Its error goes to [#setDeviceErrorHandler(SuccessCallback)].
public class PosSession {
    private final PaymentTerminal terminal;
    private ReceiptPrinter printer;
    private CashDrawer drawer;
    private BarcodeReader scanner;
    private CustomerDisplay display;
    private Scale scale;
    private SuccessCallback<Throwable> deviceErrors;
    private boolean printMerchantCopy;

    /// Creates a session.
    ///
    /// #### Parameters
    ///
    /// - `terminal`: the payment terminal, or null for a cash-only station
    public PosSession(PaymentTerminal terminal) {
        this.terminal = terminal;
    }

    /// The payment terminal.
    ///
    /// #### Returns
    ///
    /// the terminal, or null
    public PaymentTerminal getTerminal() {
        return terminal;
    }

    /// Sets the receipt printer.
    ///
    /// #### Parameters
    ///
    /// - `printer`: the printer, or null
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public PosSession setPrinter(ReceiptPrinter printer) {
        this.printer = printer;
        return this;
    }

    /// The receipt printer.
    ///
    /// #### Returns
    ///
    /// the printer, or null
    public ReceiptPrinter getPrinter() {
        return printer;
    }

    /// Sets the cash drawer, often the printer itself.
    ///
    /// #### Parameters
    ///
    /// - `drawer`: the drawer, or null
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public PosSession setDrawer(CashDrawer drawer) {
        this.drawer = drawer;
        return this;
    }

    /// Sets the barcode scanner.
    ///
    /// #### Parameters
    ///
    /// - `scanner`: the scanner, or null
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public PosSession setScanner(BarcodeReader scanner) {
        this.scanner = scanner;
        return this;
    }

    /// Sets the customer-facing display.
    ///
    /// #### Parameters
    ///
    /// - `display`: the display, or null
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public PosSession setDisplay(CustomerDisplay display) {
        this.display = display;
        return this;
    }

    /// Sets the scale.
    ///
    /// #### Parameters
    ///
    /// - `scale`: the scale, or null
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public PosSession setScale(Scale scale) {
        this.scale = scale;
        return this;
    }

    /// The scale.
    ///
    /// #### Returns
    ///
    /// the scale, or null
    public Scale getScale() {
        return scale;
    }

    /// Also prints the merchant's copy of a card receipt, for terminals
    /// that hand both to the app.
    ///
    /// #### Parameters
    ///
    /// - `print`: true to print it
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public PosSession setPrintMerchantCopy(boolean print) {
        this.printMerchantCopy = print;
        return this;
    }

    /// Receives errors from the peripherals; by default they are logged.
    ///
    /// #### Parameters
    ///
    /// - `handler`: called on the EDT with each error
    ///
    /// #### Returns
    ///
    /// this, for chaining
    public PosSession setDeviceErrorHandler(SuccessCallback<Throwable> handler) {
        this.deviceErrors = handler;
        return this;
    }

    /// Starts the scanner.
    ///
    /// #### Parameters
    ///
    /// - `onScan`: receives each code on the EDT
    public void startScanning(SuccessCallback<String> onScan) {
        if (scanner != null) {
            scanner.start(onScan);
        }
    }

    /// Stops the scanner.
    public void stopScanning() {
        if (scanner != null) {
            scanner.stop();
        }
    }

    /// Shows two lines on the customer display, off the EDT.
    ///
    /// #### Parameters
    ///
    /// - `top`: the first line
    /// - `bottom`: the second line
    public void show(final String top, final String bottom) {
        final CustomerDisplay d = display;
        if (d == null) {
            return;
        }
        new Thread(new Show(d, top, bottom), "PosDisplay").start();
    }

    /// Takes a card payment. The display shows the amount; once approved,
    /// the sale receipt prints with the card details below it.
    ///
    /// #### Parameters
    ///
    /// - `request`: the payment
    /// - `sale`: the receipt's items and totals, or null to print only the
    ///   card part
    ///
    /// #### Returns
    ///
    /// the terminal's result, delivered whether or not printing worked
    public AsyncResource<TerminalResult> pay(TerminalPaymentRequest request, final ReceiptDocument sale) {
        if (terminal == null) {
            throw new IllegalStateException("This session has no payment terminal");
        }
        show("Total", formatAmount(request.getAmount(), request.getCurrency()));
        final AsyncResource<TerminalResult> out = new AsyncResource<TerminalResult>();
        terminal.collect(request).ready(new SuccessCallback<TerminalResult>() {
            @Override
            public void onSucess(TerminalResult result) {
                if (result.isApproved()) {
                    show("Thank you", formatAmount(result.getApprovedAmount(), result.getCurrency()));
                    printCardReceipt(sale, result);
                } else {
                    show(String.valueOf(result.getStatus()), "");
                }
                out.complete(result);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                out.error(err);
            }
        });
        return out;
    }

    /// Records a cash sale: opens the drawer and prints the receipt.
    ///
    /// #### Parameters
    ///
    /// - `sale`: the receipt, or null for none
    ///
    /// #### Returns
    ///
    /// completes with true once the drawer and printer took their commands
    public AsyncResource<Boolean> cashSale(final ReceiptDocument sale) {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        if (drawer == null) {
            print(sale, out);
            return out;
        }
        drawer.open().ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean ok) {
                print(sale, out);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                report(err);
                print(sale, out);
            }
        });
        return out;
    }

    /// Opens the cash drawer.
    ///
    /// #### Returns
    ///
    /// completes with true once the command was delivered, or false with no
    /// drawer
    public AsyncResource<Boolean> openDrawer() {
        if (drawer == null) {
            AsyncResource<Boolean> none = new AsyncResource<Boolean>();
            none.complete(Boolean.FALSE);
            return none;
        }
        return drawer.open();
    }

    /// The receipt printed after an approved card payment: the sale, then
    /// the terminal's own receipt lines or, when it sent none, a summary.
    ///
    /// #### Parameters
    ///
    /// - `sale`: the sale receipt, or null
    /// - `result`: the approved result
    ///
    /// #### Returns
    ///
    /// the receipt to print
    public ReceiptDocument buildCardReceipt(ReceiptDocument sale, TerminalResult result) {
        ReceiptDocument r = new ReceiptDocument();
        if (sale != null) {
            r.setWidth(sale.getWidth());
            for (ReceiptDocument.Op op : sale.getOps()) {
                copy(r, op);
            }
        }
        r.align(ReceiptDocument.LEFT).size(1).bold(false).rule();
        CardReceipt c = result.getReceipt();
        if (c != null && c.getCustomerReceipt() != null) {
            r.lines(c.getCustomerReceipt());
        } else {
            if (c != null && c.getBrand() != null) {
                r.columns(c.getBrand(), c.getMaskedPan() == null ? "" : c.getMaskedPan());
            }
            r.columns("Approved", formatAmount(result.getApprovedAmount(), result.getCurrency()));
            if (result.getTipAmount() > 0) {
                r.columns("Tip", formatAmount(result.getTipAmount(), result.getCurrency()));
            }
            if (c != null && c.getAuthorizationCode() != null) {
                r.columns("Auth", c.getAuthorizationCode());
            }
            if (result.getTransactionId() != null) {
                r.line(result.getTransactionId());
            }
        }
        r.cut();
        if (printMerchantCopy && c != null && c.getMerchantReceipt() != null) {
            r.lines(c.getMerchantReceipt()).cut();
        }
        return r;
    }

    private static void copy(ReceiptDocument r, ReceiptDocument.Op op) {
        switch (op.getType()) {
            case ReceiptDocument.Op.LINE: r.line(op.getText()); break;
            case ReceiptDocument.Op.BOLD: r.bold(op.getValue() != 0); break;
            case ReceiptDocument.Op.UNDERLINE: r.underline(op.getValue() != 0); break;
            case ReceiptDocument.Op.ALIGN: r.align(op.getValue()); break;
            case ReceiptDocument.Op.SIZE: r.size(op.getValue()); break;
            case ReceiptDocument.Op.FEED: r.feed(op.getValue()); break;
            case ReceiptDocument.Op.QR: r.qr(op.getText()); break;
            case ReceiptDocument.Op.BARCODE: r.barcode(op.getText()); break;
            case ReceiptDocument.Op.IMAGE: r.image(op.getImage()); break;
            case ReceiptDocument.Op.CUT: r.cut(); break;
            default: break;
        }
    }

    private void printCardReceipt(ReceiptDocument sale, TerminalResult result) {
        if (printer == null) {
            return;
        }
        printer.print(buildCardReceipt(sale, result)).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                report(err);
            }
        });
    }

    private void print(ReceiptDocument sale, final AsyncResource<Boolean> out) {
        if (sale == null || printer == null) {
            out.complete(Boolean.TRUE);
            return;
        }
        printer.print(sale).ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean ok) {
                out.complete(ok);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable err) {
                report(err);
                out.complete(Boolean.FALSE);
            }
        });
    }

    void report(Throwable err) {
        if (deviceErrors != null) {
            deviceErrors.onSucess(err);
        } else {
            Log.e(err);
        }
    }

    /// Formats an amount in minor units with two decimals and the currency
    /// code, such as "12.50 EUR". Override for currencies with other
    /// decimals or a local format.
    ///
    /// #### Parameters
    ///
    /// - `amount`: minor units
    /// - `currency`: the ISO 4217 code, or null
    ///
    /// #### Returns
    ///
    /// the text
    protected String formatAmount(long amount, String currency) {
        long abs = Math.abs(amount);
        long cents = abs % 100;
        StringBuilder sb = new StringBuilder();
        if (amount < 0) {
            sb.append('-');
        }
        sb.append(abs / 100).append('.');
        if (cents < 10) {
            sb.append('0');
        }
        sb.append(cents);
        if (currency != null) {
            sb.append(' ').append(currency);
        }
        return sb.toString();
    }

    private final class Show implements Runnable {
        private final CustomerDisplay display;
        private final String top;
        private final String bottom;

        Show(CustomerDisplay display, String top, String bottom) {
            this.display = display;
            this.top = top;
            this.bottom = bottom;
        }

        @Override
        public void run() {
            try {
                display.show(top, bottom);
            } catch (final java.io.IOException e) {
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        report(e);
                    }
                });
            }
        }
    }
}
