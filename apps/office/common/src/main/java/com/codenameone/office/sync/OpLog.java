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
package com.codenameone.office.sync;

import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codename1.io.Storage;
import com.codename1.io.Util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/// Operations made on this device that are not yet in a saved file or acknowledged by a
/// server, kept in `Storage` so nothing typed offline is lost when the app is killed.
///
/// The whole pending list is rewritten on each append. It holds what one person typed
/// since the last save or sync, which stays small; the file itself is never rewritten
/// per operation.
public final class OpLog {
    private final String key;
    private final List<Op> ops = new ArrayList<Op>();

    /// The log for one file.
    ///
    /// #### Parameters
    ///
    /// - `key`: a storage name unique to the file
    public OpLog(String key) {
        this.key = key;
        Storage st = Storage.getInstance();
        if (st.exists(key)) {
            try (InputStream in = st.createInputStream(key)) {
                ops.addAll(OpCodec.decodeAll(new String(Util.readInputStream(in), StandardCharsets.UTF_8)));
            } catch (IOException | IllegalArgumentException e) {
                // a damaged log loses only what it held; the file is untouched
                ops.clear();
            }
        }
    }

    /// The pending operations, oldest first.
    ///
    /// #### Returns
    ///
    /// a copy of the list
    public List<Op> getOps() {
        return new ArrayList<Op>(ops);
    }

    /// Records an operation before it counts as sent.
    ///
    /// #### Parameters
    ///
    /// - `op`: the operation
    public void append(Op op) {
        ops.add(op);
        write();
    }

    /// Forgets every pending operation, once they are saved or acknowledged.
    /// Forgets the operations the server confirmed it stored.
    ///
    /// #### Parameters
    ///
    /// - `version`: per replica, the highest counter the server holds
    ///
    /// #### Returns
    ///
    /// how many operations remain unconfirmed
    public int acknowledge(java.util.Map<String, Long> version) {
        int before = ops.size();
        for (java.util.Iterator<Op> it = ops.iterator(); it.hasNext();) {
            com.codename1.collab.OpId id = it.next().getId();
            Long top = version.get(id.getReplica());
            if (top != null && id.getCounter() <= top.longValue()) {
                it.remove();
            }
        }
        if (ops.size() != before) {
            if (ops.isEmpty()) {
                Storage.getInstance().deleteStorageFile(key);
            } else {
                write();
            }
        }
        return ops.size();
    }

    /// How many operations the log holds.
    ///
    /// #### Returns
    ///
    /// the count
    public int size() {
        return ops.size();
    }

    public void clear() {
        ops.clear();
        Storage.getInstance().deleteStorageFile(key);
    }

    private void write() {
        try (OutputStream out = Storage.getInstance().createOutputStream(key)) {
            out.write(OpCodec.encodeAll(ops).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            com.codename1.io.Log.e(e);
        }
    }
}
