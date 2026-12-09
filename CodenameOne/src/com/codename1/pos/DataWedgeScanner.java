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

import com.codename1.pos.spi.PosBridge;
import com.codename1.ui.Display;

/// A Zebra scanner driven by DataWedge. Configure the device's DataWedge profile for the
/// application with Intent output delivered as a broadcast, with the action given here
/// ([#DEFAULT_ACTION] unless you pass another); the text arrives in the
/// `com.symbol.datawedge.data_string` extra.
///
/// ```java
/// DataWedgeScanner scanner = new DataWedgeScanner();
/// scanner.start(code -> System.out.println("Scanned " + code));
/// ```
public class DataWedgeScanner extends BroadcastScanner {
    /// The intent action used when none is given.
    public static final String DEFAULT_ACTION = "com.codename1.pos.SCAN";

    /// The extra DataWedge puts the scanned text in.
    public static final String EXTRA = "com.symbol.datawedge.data_string";

    /// Listens for [#DEFAULT_ACTION] through the platform's bridge.
    public DataWedgeScanner() {
        this(DEFAULT_ACTION);
    }

    /// Listens for the action the DataWedge profile is configured with.
    ///
    /// #### Parameters
    ///
    /// - `action`: the intent action
    public DataWedgeScanner(String action) {
        this(Display.getInstance().getPosBridge(), action);
    }

    /// Uses the given bridge, for tests and custom ports.
    ///
    /// #### Parameters
    ///
    /// - `bridge`: the bridge, or null for none
    ///
    /// - `action`: the intent action
    public DataWedgeScanner(PosBridge bridge, String action) {
        super(bridge, action, EXTRA);
    }
}
