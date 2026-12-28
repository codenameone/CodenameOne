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

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;
import com.codename1.annotations.db.Synced;
import com.codename1.annotations.db.SyncedFile;

// The server's copy of the class the guide shows, which is in docs/demos/common.
// An application has it once, in the module its app and server share.
@Entity
@Synced(counters = "visits")
public class WorkOrder {
    @Id(autoIncrement = false)
    public String id;
    public String technician;
    public String title;
    public String status;
    public String notes;
    /** Two phones that each add one make two. */
    public int visits;
    /** Refers to a picture, which travels beside the row. */
    @SyncedFile
    @Column(type = "VARCHAR(80)")
    public String photo;
}
