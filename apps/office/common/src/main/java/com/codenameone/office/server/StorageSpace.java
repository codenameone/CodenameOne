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
package com.codenameone.office.server;

import java.util.ArrayList;
import java.util.List;

/// Where "there may be room again" is announced: the person trashed a document, tried
/// again by hand, or came back from getting more storage. Work paused by a full account
/// (a live document's channel, saves kept on this device) waits here instead of retrying
/// on a timer. EDT only, like the rest of the app.
public final class StorageSpace {
    private static final List<Runnable> WAITING = new ArrayList<Runnable>();
    private static Kept kept;

    /// What answers whether saves are still kept on this device for want of room.
    public interface Kept {
        /// Whether anything is still waiting for room.
        ///
        /// #### Returns
        ///
        /// true while a save is kept on this device
        boolean waiting();
    }

    private StorageSpace() {
    }

    /// Runs `r` the next times there may be room, until [#forget].
    ///
    /// #### Parameters
    ///
    /// - `r`: the retry
    public static void whenFreed(Runnable r) {
        if (!WAITING.contains(r)) {
            WAITING.add(r);
        }
    }

    /// Stops running `r`.
    ///
    /// #### Parameters
    ///
    /// - `r`: a retry given to [#whenFreed]
    public static void forget(Runnable r) {
        WAITING.remove(r);
    }

    /// Names what answers [#stillWaiting]: the storage in use, whose kept saves these are.
    ///
    /// #### Parameters
    ///
    /// - `k`: the answer, or null for none
    public static void keptBy(Kept k) {
        kept = k;
    }

    /// Whether saves are still kept on this device after [#freed]: the guide's "Try again"
    /// stays with the person while they are, and leaves once everything went up.
    ///
    /// #### Returns
    ///
    /// true while something is waiting for room
    public static boolean stillWaiting() {
        return kept != null && kept.waiting();
    }

    /// There may be room: every paused piece of work tries again.
    public static void freed() {
        StoragePage.resetGuide();
        Runnable[] all = WAITING.toArray(new Runnable[WAITING.size()]);
        for (Runnable r : all) {
            r.run();
        }
    }
}
