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
package com.codenameone.office.e2ee;

import com.codename1.security.SecureStorage;
import com.codename1.ui.Display;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/// Secure storage whose quiet reads do not answer until [#release()]: a macOS keychain
/// prompt nobody has answered yet.
public final class NeverAnsweringSecureStorage extends SecureStorage {
    private final CountDownLatch gate = new CountDownLatch(1);
    private final Map<String, String> entries = new HashMap<String, String>();

    /// Lets every waiting and later read through.
    public void release() {
        gate.countDown();
    }

    private void await() {
        try {
            gate.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public String get(String account) {
        await();
        synchronized (entries) {
            return entries.get(account);
        }
    }

    @Override
    public boolean set(String account, String value) {
        await();
        synchronized (entries) {
            entries.put(account, value);
        }
        return true;
    }

    @Override
    public boolean remove(String account) {
        await();
        synchronized (entries) {
            return entries.remove(account) != null;
        }
    }

    @Override
    public int entryState(String account) {
        await();
        synchronized (entries) {
            return entries.containsKey(account) ? ENTRY_PRESENT : ENTRY_ABSENT;
        }
    }

    /// Whether the EDT runs a call within five seconds.
    ///
    /// #### Returns
    ///
    /// true when the EDT is serving calls
    public static boolean edtResponsive() {
        final boolean[] ran = new boolean[1];
        Display.getInstance().callSeriallyAndWait(() -> ran[0] = true, 5000);
        return ran[0];
    }

    /// Waits up to ten seconds for `flag[0]` to become true on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `flag`: written on the EDT
    ///
    /// #### Returns
    ///
    /// the flag's last value
    public static boolean waitFor(boolean[] flag) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10000;
        final boolean[] seen = new boolean[1];
        while (System.currentTimeMillis() < deadline) {
            Display.getInstance().callSeriallyAndWait(() -> seen[0] = flag[0], 5000);
            if (seen[0]) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }
}
