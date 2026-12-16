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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// A scripted [PosBridge] for tests.
public class FakePosBridge implements PosBridge {
    public boolean printerAvailable = true;
    public final List<byte[]> printed = new ArrayList<>();
    public ResultCallback printCallback;
    public String action;
    public String extraKey;
    public ScanCallback scanCallback;
    public int registrations;
    public int unregistrations;
    public String launchedAction;
    public String launchedPackage;
    public Map<String, Object> launchedExtras;
    public IntentCallback intentCallback;

    @Override
    public boolean isSunmiPrinterAvailable() {
        return printerAvailable;
    }

    @Override
    public void sunmiPrintRaw(byte[] data, ResultCallback callback) {
        printed.add(data);
        printCallback = callback;
    }

    @Override
    public Object registerBroadcast(String action, String extraKey, ScanCallback callback) {
        this.action = action;
        this.extraKey = extraKey;
        this.scanCallback = callback;
        registrations++;
        return callback;
    }

    @Override
    public void unregisterBroadcast(Object handle) {
        unregistrations++;
    }

    @Override
    public void launchForResult(String action, String packageName, Map<String, Object> extras,
            IntentCallback callback) {
        launchedAction = action;
        launchedPackage = packageName;
        launchedExtras = extras;
        intentCallback = callback;
    }
}
