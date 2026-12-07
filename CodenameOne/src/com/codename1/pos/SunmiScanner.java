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

/// The scanner built into Sunmi terminals, whose scanner service broadcasts each read as
/// `com.sunmi.scanner.ACTION_DATA_CODE_RECEIVED` with the text in the `data` extra.
///
/// ```java
/// SunmiScanner scanner = new SunmiScanner();
/// scanner.start(code -> System.out.println("Scanned " + code));
/// ```
public class SunmiScanner extends BroadcastScanner {
    /// The broadcast Sunmi's scanner service sends.
    public static final String ACTION = "com.sunmi.scanner.ACTION_DATA_CODE_RECEIVED";

    /// The extra holding the scanned text.
    public static final String EXTRA = "data";

    /// Uses the platform's bridge.
    public SunmiScanner() {
        this(Display.getInstance().getPosBridge());
    }

    /// Uses the given bridge, for tests and custom ports.
    ///
    /// #### Parameters
    ///
    /// - `bridge`: the bridge, or null for none
    public SunmiScanner(PosBridge bridge) {
        super(bridge, ACTION, EXTRA);
    }
}
