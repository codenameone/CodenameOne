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

import com.codename1.appkit.server.Caller;
import com.codename1.backend.HttpServer;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestParam;
import com.codename1.backend.annotations.RestController;

import java.io.IOException;

/// Receives an LTI 1.3 launch (the platform's form post of `id_token`) for an LTI
/// submission target and remembers it for the signed-in user, so the user's later Submit
/// to that target scores the launched line item.
@RestController
public class LtiLaunchEndpoint {
    /// Where launches are posted; the target id is the `target` query parameter.
    public static final String PATH = "/lti/launch";

    private final LtiSubmissions submissions;
    private final SubmitTargetRepository targets;

    /// The endpoint.
    public LtiLaunchEndpoint(LtiSubmissions submissions, SubmitTargetRepository targets) {
        this.submissions = submissions;
        this.targets = targets;
    }

    /// Verifies and records a launch.
    @PostMapping(PATH)
    public HttpServer.Response launch(@RequestParam("target") String targetId,
            @RequestParam("id_token") String idToken) throws IOException {
        SubmitTarget t = targets.findById(targetId);
        if (t == null || !"lti".equals(t.getKind())) {
            throw new ResponseStatusException(404, "No such LTI target");
        }
        submissions.launch(Caller.name(), t, idToken);
        return new HttpServer.Response(200, "text/plain; charset=utf-8",
                "Launched. Submit from Office to hand the document in.".getBytes("UTF-8"));
    }
}
