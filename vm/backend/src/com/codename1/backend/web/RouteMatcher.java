/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.web;

import com.codename1.backend.HttpServer;

/// Implemented by every generated router: the route template a request would
/// be dispatched to, found the way the router's `handle` finds it, without
/// running anything. What [com.codename1.backend.Backend#matchRoute] asks.
///
/// Internal to generated code; an application does not implement it.
public interface RouteMatcher {
    /// The template of the route `request` is for -- `/api/v2/apps/{id}` --
    /// or null when no route of this router takes it.
    String matchRoute(HttpServer.Request request);

    /// Whether a route of this router takes `request`; see [#matchRoute].
    /// @param request the request, its head being enough
    /// @return the `@RequestBodyLimit` of the route `request` is for, -1 when
    ///         that route sets none, or -2 when no route of this router takes it
    long bodyLimit(HttpServer.Request request);
}
