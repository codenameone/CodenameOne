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
package com.codenameone.office.server.documents;

import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.PutMapping;
import com.codename1.backend.annotations.RequestBody;
import com.codename1.backend.annotations.RestController;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.DocumentDto;

import java.io.IOException;

/// A document opened through a public link, `/link/<token>`, without signing in.
/// The token is the whole credential: it opens the one document it was made for,
/// with the one role it was made with. [com.codenameone.office.server.SecurityConfig]
/// lets exactly `/link/<one segment>` past the bearer chain and nothing under it.
@RestController
public class LinkEndpoint {
    /// The path a link opens, the token being the one segment after it.
    public static final String PREFIX = Documents.LINK_PATH;

    private final Documents documents;

    public LinkEndpoint(Documents documents) {
        this.documents = documents;
    }

    /// A link with no token: 401, as a wrong token is, rather than a bare 404.
    @GetMapping(PREFIX)
    public ContentDto noToken() throws IOException {
        return documents.contentByLink("");
    }

    /// The document's title and content; 401 for a link that is unknown, revoked or expired.
    @GetMapping(PREFIX + "{token}")
    public ContentDto content(@PathVariable("token") String token) throws IOException {
        return documents.contentByLink(token);
    }

    /// Saves the document through an editor's link; 403 through a reader's.
    @PutMapping(PREFIX + "{token}")
    public DocumentDto save(@PathVariable("token") String token, @RequestBody ContentDto content)
            throws IOException {
        return documents.saveByLink(token, content);
    }
}
