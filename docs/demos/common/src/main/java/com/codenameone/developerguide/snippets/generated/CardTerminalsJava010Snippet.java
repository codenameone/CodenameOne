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

import com.codename1.io.Log;
import com.codename1.io.link.SerialLink;
import com.codename1.pos.EpsonEposPrinter;
import com.codename1.pos.MtSicsScale;
import com.codename1.pos.ReceiptDocument;
import com.codename1.pos.StarCloudPrnt;

class CardTerminalsJava010Snippet {
    void sample() {
        // tag::card-terminals-java-010[]
        ReceiptDocument order = new ReceiptDocument().bold(true).line("Order 42").bold(false)
                .columns("Margherita", "11.00").qr("https://example.com/o/42").cut();

        EpsonEposPrinter epson = new EpsonEposPrinter("192.168.1.61");
        epson.print(order).except(err -> Log.p("Epson: " + err.getMessage()));

        // On your server: the Star printer polls the URL this queue answers
        StarCloudPrnt kitchen = new StarCloudPrnt();
        kitchen.print(order).ready(ok -> Log.p("Kitchen printed"));

        MtSicsScale scale = new MtSicsScale(new SerialLink("/dev/ttyUSB0", 9600));
        scale.readStable().ready(w -> Log.p(w.getGrams() + " g"));
        // end::card-terminals-java-010[]
    }
}
