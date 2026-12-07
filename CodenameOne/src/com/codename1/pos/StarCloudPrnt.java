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

import com.codename1.util.AsyncResource;
import java.io.UnsupportedEncodingException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/// The server side of Star CloudPRNT: a queue of print jobs that a Star
/// printer (mC-Print, TSP100IV and others) collects by polling a URL you
/// configure on it. The printer can be anywhere with internet access; it
/// never needs to be reachable from the app.
///
/// Wire the three CloudPRNT requests from your HTTP server to this class:
///
/// - the printer's `POST` poll: answer with [#handlePoll(String)] as JSON
/// - `GET ?token=...`: answer with [#getJobData(String)] and
///   [#getJobMediaType(String)] as the content type
/// - `DELETE ?token=...&code=...`: call [#handleConfirm(String, String)]
///
/// ```java
/// StarCloudPrnt queue = new StarCloudPrnt();
/// queue.print(new com.codename1.pos.ReceiptDocument().line("Order 42").cut())
///         .ready(ok -> System.out.println("Printed"));
/// String pollAnswer = queue.handlePoll("{\"statusCode\":\"200 OK\"}");
/// ```
///
/// A [ReceiptDocument] is served as `text/plain`, which every CloudPRNT printer
/// accepts: alignment is kept, while bold, size, QR codes and images are
/// not. Use [#printRaw(byte[], String)] to serve richer data, such as
/// StarPRNT commands or a PNG, in a media type the printer lists.
///
/// The methods can be called from any thread, including server threads.
public class StarCloudPrnt implements ReceiptPrinter {
    private static final class Job {
        final String token;
        final byte[] data;
        final String mediaType;
        final AsyncResource<Boolean> done;

        Job(String token, byte[] data, String mediaType, AsyncResource<Boolean> done) {
            this.token = token;
            this.data = data;
            this.mediaType = mediaType;
            this.done = done;
        }
    }

    private final AtomicReference<Job[]> queue = new AtomicReference<Job[]>(new Job[0]);
    private final AtomicInteger counter = new AtomicInteger();

    @Override
    public AsyncResource<Boolean> print(ReceiptDocument receipt) {
        try {
            return printRaw(renderText(receipt).getBytes("UTF-8"), "text/plain");
        } catch (UnsupportedEncodingException e) {
            AsyncResource<Boolean> r = new AsyncResource<Boolean>();
            r.error(e);
            return r;
        }
    }

    /// Queues data in a media type of your choice.
    ///
    /// #### Parameters
    ///
    /// - `data`: the print data
    /// - `mediaType`: its CloudPRNT media type, such as
    ///   `application/vnd.star.starprnt` or `image/png`
    ///
    /// #### Returns
    ///
    /// completes with true when the printer confirms it printed the job, or
    /// fails with the status code it reported
    public AsyncResource<Boolean> printRaw(byte[] data, String mediaType) {
        AsyncResource<Boolean> done = new AsyncResource<Boolean>();
        Job job = new Job("j" + counter.incrementAndGet(), data, mediaType, done);
        while (true) {
            Job[] cur = queue.get();
            Job[] next = new Job[cur.length + 1];
            System.arraycopy(cur, 0, next, 0, cur.length);
            next[cur.length] = job;
            if (queue.compareAndSet(cur, next)) {
                return done;
            }
        }
    }

    /// The number of jobs waiting for the printer.
    ///
    /// #### Returns
    ///
    /// the queue length
    public int getPendingCount() {
        return queue.get().length;
    }

    /// Answers the printer's poll.
    ///
    /// #### Parameters
    ///
    /// - `requestJson`: the poll's JSON body; read for nothing but kept for
    ///   subclasses that track printer status
    ///
    /// #### Returns
    ///
    /// the JSON response body
    public String handlePoll(String requestJson) {
        Job[] cur = queue.get();
        if (cur.length == 0) {
            return "{\"jobReady\":false}";
        }
        Job j = cur[0];
        return "{\"jobReady\":true,\"mediaTypes\":[\"" + j.mediaType + "\"],\"jobToken\":\"" + j.token
                + "\",\"deleteMethod\":\"DELETE\"}";
    }

    private Job find(String token) {
        Job[] cur = queue.get();
        if (cur.length == 0) {
            return null;
        }
        if (token == null || token.length() == 0) {
            // printers before job tokens fetch the head of the queue
            return cur[0];
        }
        for (Job j : cur) {
            if (j.token.equals(token)) {
                return j;
            }
        }
        return null;
    }

    /// The data of a job, for the printer's GET.
    ///
    /// #### Parameters
    ///
    /// - `token`: the `token` query parameter, or null when the printer
    ///   sent none
    ///
    /// #### Returns
    ///
    /// the data, or null when there is no such job (answer 404)
    public byte[] getJobData(String token) {
        Job j = find(token);
        return j == null ? null : j.data;
    }

    /// The media type of a job, for the GET's content type.
    ///
    /// #### Parameters
    ///
    /// - `token`: the `token` query parameter, or null
    ///
    /// #### Returns
    ///
    /// the media type, or null when there is no such job
    public String getJobMediaType(String token) {
        Job j = find(token);
        return j == null ? null : j.mediaType;
    }

    /// Handles the printer's confirmation, removing the job.
    ///
    /// #### Parameters
    ///
    /// - `token`: the `token` query parameter, or null
    /// - `code`: the `code` query parameter, such as "200 OK"
    public void handleConfirm(String token, String code) {
        while (true) {
            Job[] cur = queue.get();
            Job j = find(token);
            if (j == null) {
                return;
            }
            Job[] next = new Job[cur.length - 1];
            int n = 0;
            for (Job o : cur) {
                if (o != j && n < next.length) {
                    next[n++] = o;
                }
            }
            if (queue.compareAndSet(cur, next)) {
                if (code != null && code.startsWith("2")) {
                    j.done.complete(Boolean.TRUE);
                } else {
                    j.done.error(new java.io.IOException("The printer reported " + code));
                }
                return;
            }
        }
    }

    /// The plain-text form of a receipt served to the printer.
    ///
    /// #### Parameters
    ///
    /// - `receipt`: the receipt
    ///
    /// #### Returns
    ///
    /// the text, one line per receipt line
    public static String renderText(ReceiptDocument receipt) {
        StringBuilder sb = new StringBuilder();
        int align = ReceiptDocument.LEFT;
        int width = receipt.getWidth();
        for (ReceiptDocument.Op op : receipt.getOps()) {
            switch (op.getType()) {
                case ReceiptDocument.Op.ALIGN:
                    align = op.getValue();
                    break;
                case ReceiptDocument.Op.LINE:
                    pad(sb, op.getText(), align, width);
                    sb.append('\n');
                    break;
                case ReceiptDocument.Op.QR:
                case ReceiptDocument.Op.BARCODE:
                    pad(sb, op.getText(), align, width);
                    sb.append('\n');
                    break;
                case ReceiptDocument.Op.FEED:
                    for (int i = 0; i < op.getValue(); i++) {
                        sb.append('\n');
                    }
                    break;
                case ReceiptDocument.Op.CUT:
                    sb.append("\n\n\n");
                    break;
                default:
                    break;
            }
        }
        return sb.toString();
    }

    private static void pad(StringBuilder sb, String text, int align, int width) {
        String t = text == null ? "" : text;
        int space = width - t.length();
        int lead = align == ReceiptDocument.CENTER ? space / 2 : align == ReceiptDocument.RIGHT ? space : 0;
        for (int i = 0; i < lead; i++) {
            sb.append(' ');
        }
        sb.append(t);
    }
}
