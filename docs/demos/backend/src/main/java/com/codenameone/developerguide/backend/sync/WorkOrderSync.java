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
package com.codenameone.developerguide.backend.sync;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.sync.SyncRules;
import com.codename1.backend.sync.SyncWrite;
import com.codename1.orm.session.Session;
import java.util.Collection;
import java.util.Collections;

// tag::offline-sync-rules[]
@Component
public class WorkOrderSync extends SyncRules {
    /** What this user's devices hold. */
    @Override
    public Collection<String> scopesFor(String user, Session session) {
        return Collections.singletonList("tech/" + user);
    }

    /** Where a row belongs, so who receives it. */
    @Override
    public Collection<String> scopesOf(Object row, Session session) {
        String technician = ((WorkOrder) row).technician;
        return technician == null ? Collections.<String>emptyList()
                : Collections.singletonList("tech/" + technician);
    }

    /** Why a device's edit isn't stored, or null to store it. */
    @Override
    public String refuse(SyncWrite write, Session session) {
        boolean work = write.changesOnly("status", "notes", "visits", "photo");
        // Technicians may also open orders of their own
        if (write.isInUserScope() && (work || write.isInsert())) {
            return null;
        }
        // The office reassigned it, or this edit does more than report work
        return work && !write.isInsert() ? "This order is no longer yours"
                : "Only the office can change that";
    }
}
// end::offline-sync-rules[]
