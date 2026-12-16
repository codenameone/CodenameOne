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
package com.codename1.backend.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// The most request body, in bytes as they arrive, a route accepts. A larger
/// one is answered 413 before it is read: over HTTP/1.1 from its
/// Content-Length, before any `100 Continue`, and a chunked body as soon as it
/// passes the limit. Over HTTP/2 the body is taken under the server's own
/// limits and then refused. What a Spring handler bounded with
/// `readNBytes(LIMIT + 1)`, without the body ever reaching it.
///
/// ```java
/// @PostMapping("/sign")
/// @RequestBodyLimit(16 * 1024)
/// public Signature sign(@RequestBody SigningRequest request) { ... }
/// ```
///
/// On a controller class, it is the limit of each of its routes that does not
/// set its own. The server's cap (`CN1_HTTP_MAX_BODY_MB`) still applies when
/// it is the smaller.
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequestBodyLimit {
    /// The limit in bytes, 0 or more.
    long value();
}
