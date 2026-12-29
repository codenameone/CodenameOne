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
package com.codename1.impl.orm.sync;

import com.codename1.impl.orm.RowChange;
import com.codename1.impl.orm.RowObserver;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.ui.CN;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Writes down what a device changed, in the transaction that changes it. The
/// generated registration of a `@Synced` entity installs it.
///
/// @hidden
public final class SyncJournal implements RowObserver {
    private static final List<Runnable> LISTENERS = new ArrayList<Runnable>();

    /// Calls `listener` on the EDT after a transaction that may have edits.
    public static void addListener(Runnable listener) {
        LISTENERS.add(listener);
    }

    public static void removeListener(Runnable listener) {
        LISTENERS.remove(listener);
    }

    @Override
    public Object beforeCommit(SessionImpl session, List<RowChange> changes) throws IOException {
        new SyncStore(session.sqlAccess(), session.models()).journal(changes);
        return null;
    }

    @Override
    public void committed(Object note) {
        // The list belongs to the EDT, and a commit may be on any thread.
        CN.callSerially(new Told());
    }

    private static final class Told implements Runnable {
        @Override
        public void run() {
            for (Runnable listener : new ArrayList<Runnable>(LISTENERS)) {
                listener.run();
            }
        }
    }
}
