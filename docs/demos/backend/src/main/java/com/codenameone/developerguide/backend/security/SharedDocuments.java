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
package com.codenameone.developerguide.backend.security;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.P;
import com.codename1.backend.annotations.PostAuthorize;
import com.codename1.backend.annotations.PostFilter;
import java.util.ArrayList;
import java.util.List;

@Component
public class SharedDocuments {
    public static class Doc {
        private final long id;
        private final String owner;

        public Doc(long id, String owner) {
            this.id = id;
            this.owner = owner;
        }

        public long getId() {
            return id;
        }

        public String getOwner() {
            return owner;
        }
    }

    private final List<Doc> docs = new ArrayList<Doc>();

// tag::backend-security-post-filter[]
    @PostAuthorize("returnObject.owner == authentication.name or hasRole('ADMIN')")
    public Doc load(@P("id") long id) {
        for (Doc doc : docs) {
            if (doc.getId() == id) {
                return doc;
            }
        }
        return null;
    }

    @PostFilter("hasPermission(filterObject, 'read')")
    public List<Doc> all() {
        return new ArrayList<Doc>(docs);
    }
// end::backend-security-post-filter[]
}
