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
package com.codenameone.office.server.workflow;

import com.codename1.backend.Base64;
import com.codename1.backend.HttpServer;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.RestController;

import java.io.IOException;

/// Serves a file submitted through LTI deep linking to the platform that was handed its
/// link. No sign-in: the token is the authorization, an HMAC over one launch's file
/// version and an expiry, so a link opens exactly one file until it expires or the user
/// submits again.
@RestController
public class LtiFileEndpoint {
    /// The path prefix the signed token follows.
    public static final String PREFIX = "/lti/file/";

    private final LtiSubmissions submissions;

    /// The endpoint.
    public LtiFileEndpoint(LtiSubmissions submissions) {
        this.submissions = submissions;
    }

    /// The file a valid token names; 403 for a tampered, expired or superseded one.
    @GetMapping(PREFIX + "{token}")
    public HttpServer.Response file(@PathVariable("token") String token) throws IOException {
        LtiLaunchRecord r = submissions.file(token, System.currentTimeMillis() / 1000L);
        if (r == null) {
            throw new ResponseStatusException(403, "This link is not valid or has expired");
        }
        // The bytes and their type are the submitter's, and this address is on the
        // origin people sign in to: as a download and never sniffed, so a file that
        // says it is HTML is saved, not run here.
        return new HttpServer.Response(200, r.getFileType(), Base64.decode(r.getFileData()))
                .header("Content-Disposition", "attachment")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox; default-src 'none'");
    }
}
