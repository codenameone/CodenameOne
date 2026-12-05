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
package com.codenameone.developerguide.snippets.generated;

import com.codename1.io.Log;
import com.codename1.io.link.*;
import com.codename1.pos.*;

class CardTerminalsJava008Snippet {
    void addItem(String code) {
        Log.p("Scanned " + code);
    }

    void sample() {
        // tag::card-terminals-java-008[]
        EscPosPrinter printer = new EscPosPrinter(new TcpLink("192.168.1.60", 9100));
        printer.align(EscPosPrinter.CENTER).bold(true).size(2, 2).line("CAFE")
                .size(1, 1).bold(false).align(EscPosPrinter.LEFT)
                .line("Latte              3.50")
                .qr("https://example.com/r/1042")
                .feed(3).cut().openDrawer();
        printer.print().except(err -> Log.p("Printer: " + err.getMessage()));

        LinkScanner scanner = new LinkScanner(new SerialLink("/dev/ttyACM0", 9600));
        scanner.start(code -> addItem(code));
        // end::card-terminals-java-008[]
    }
}
