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
package com.codenameone.office.server.support;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.messaging.support.SupportHandler;

/// Hands every request under [SupportDesk#PREFIX] to the desk's own handler, which routes
/// it. A handler bean is not mounted by itself on a server built from annotations, so this
/// controller is the mount: it adds nothing, and what the desk answers is what is sent.
@RestController
public class SupportRoutes {
    private final SupportHandler support;

    /// The routes over the desk's handler.
    ///
    /// #### Parameters
    ///
    /// - `support`: the handler
    public SupportRoutes(SupportHandler support) {
        this.support = support;
    }

    /// A read: a conversation, the inbox, the live updates.
    ///
    /// #### Parameters
    ///
    /// - `request`: the request
    ///
    /// #### Returns
    ///
    /// the desk's answer
    @GetMapping(SupportDesk.PREFIX + "/**")
    public HttpServer.Response read(HttpServer.Request request) throws Exception {
        return answer(request);
    }

    /// A write: a message, a reply, an action on a conversation.
    ///
    /// #### Parameters
    ///
    /// - `request`: the request
    ///
    /// #### Returns
    ///
    /// the desk's answer
    @PostMapping(SupportDesk.PREFIX + "/**")
    public HttpServer.Response write(HttpServer.Request request) throws Exception {
        return answer(request);
    }

    private HttpServer.Response answer(HttpServer.Request request) throws Exception {
        HttpServer.Response r = support.handle(request);
        return r != null ? r : HttpServer.Response.json(404, "{\"error\":\"not found\"}");
    }
}
