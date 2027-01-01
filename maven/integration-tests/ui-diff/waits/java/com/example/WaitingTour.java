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
package com.example;

import com.codename1.ui.CN;
import com.codename1.ui.Form;
import java.util.Iterator;

/** Beside waits.flow: a name of its, a name like its, and a step that ends the process. */
public class WaitingTour implements Iterator<String> {
    private static final String[] NAMES = {"waits.Home", "waits.Tour", "Ends"};
    private int at;

    @Override
    public boolean hasNext() {
        return at < NAMES.length;
    }

    @Override
    public String next() {
        String name = NAMES[at++];
        new Form("Tour " + at).show();
        if (at == NAMES.length) {
            // As the capture tool's watchdog does to an application that is stuck, without its two minutes.
            CN.callSerially(() -> Runtime.getRuntime().halt(3));
        }
        return name;
    }
}
