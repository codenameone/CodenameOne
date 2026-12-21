/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.backend.kotlin

import com.codename1.backend.HttpServer

/// A request as a [router] handler sees it: the server's request, with the
/// values the route's `{name}` segments matched.
class ServerRequest internal constructor(
    /// The server's own request, for everything this class does not model.
    val request: HttpServer.Request,
    private val variables: Map<String, String>
) {
    /// The value the route's `{name}` segment matched; null when it has none.
    fun pathVariable(name: String): String? = variables[name]

    /// The first value of the query parameter `name`, or null.
    fun param(name: String): String? = request.param(name)

    /// The header `name`, or null.
    fun header(name: String): String? = request.getHeader(name)

    /// The body as text, or null when the request carries none.
    fun body(): String? = request.getBody()
}

/// The routes of one [router]. Each verb takes a path, whose `{name}` segments
/// match one path segment each, and the handler that answers it. A handler that
/// returns null passes the request on, as when no route matched.
class RouterDsl internal constructor() {
    private class Route(val method: String, val segments: List<String>,
                        val handler: (ServerRequest) -> HttpServer.Response?)

    private val routes = ArrayList<Route>()

    /// Answers `GET path`.
    fun GET(path: String, handler: (ServerRequest) -> HttpServer.Response?) = route("GET", path, handler)

    /// Answers `POST path`.
    fun POST(path: String, handler: (ServerRequest) -> HttpServer.Response?) = route("POST", path, handler)

    /// Answers `PUT path`.
    fun PUT(path: String, handler: (ServerRequest) -> HttpServer.Response?) = route("PUT", path, handler)

    /// Answers `PATCH path`.
    fun PATCH(path: String, handler: (ServerRequest) -> HttpServer.Response?) = route("PATCH", path, handler)

    /// Answers `DELETE path`.
    fun DELETE(path: String, handler: (ServerRequest) -> HttpServer.Response?) = route("DELETE", path, handler)

    /// Answers `method path`, for a verb with no function of its own.
    fun route(method: String, path: String, handler: (ServerRequest) -> HttpServer.Response?) {
        require(path.startsWith("/")) { "A route's path starts with '/': $path" }
        routes.add(Route(method, split(path), handler))
    }

    internal fun handle(request: HttpServer.Request): HttpServer.Response? {
        // The canonical path (unreserved escapes resolved), so equivalent
        // spellings of a literal segment pick the same route; other escapes and
        // raw bytes are decoded per variable below.
        val target = request.pathFrom(0)
        // Only an origin path is routed: the "*" of `OPTIONS *` is no path, so
        // it matches neither "/" nor a "/{id}" variable.
        if (!target.startsWith("/")) {
            return null
        }
        val path = split(target)
        for (r in routes) {
            if (!r.method.equals(request.getMethod(), ignoreCase = true) || r.segments.size != path.size) {
                continue
            }
            var variables: MutableMap<String, String>? = null
            var matched = true
            for (i in path.indices) {
                val want = r.segments[i]
                if (want.length > 2 && want.startsWith("{") && want.endsWith("}")) {
                    if (variables == null) {
                        variables = HashMap()
                    }
                    variables[want.substring(1, want.length - 1)] = percentDecode(path[i])
                } else if (want != path[i]) {
                    matched = false
                    break
                }
            }
            if (matched) {
                val answer = r.handler(ServerRequest(request, variables ?: emptyMap()))
                if (answer != null) {
                    return answer
                }
            }
        }
        return null
    }

    /// The segments after the leading '/'. Empty segments are kept, so a
    /// path matches only as spelled: `/admin/` is not `/admin`, and a security
    /// rule written for one is never bypassed through the other.
    private fun split(path: String): List<String> {
        val out = ArrayList<String>()
        if (path.isEmpty() || path == "/") {
            return out
        }
        var start = if (path[0] == '/') 1 else 0
        while (true) {
            val end = path.indexOf('/', start)
            if (end < 0) {
                out.add(path.substring(start))
                return out
            }
            out.add(path.substring(start, end))
            start = end + 1
        }
    }

    /// A path variable as the handler should see it: percent escapes decoded as
    /// UTF-8, as Spring's router decodes them. '+' stays '+' in a path; a
    /// malformed escape is kept as written.
    private fun percentDecode(segment: String): String {
        var plain = true
        for (ch in segment) {
            if (ch == '%' || ch.code >= 0x80) {
                plain = false
                break
            }
        }
        if (plain) {
            return segment
        }
        val out = java.io.ByteArrayOutputStream(segment.length)
        var i = 0
        while (i < segment.length) {
            val c = segment[i]
            val hi = if (c == '%' && i + 2 < segment.length) hex(segment[i + 1]) else -1
            val lo = if (hi >= 0) hex(segment[i + 2]) else -1
            if (lo >= 0) {
                out.write(hi * 16 + lo)
                i += 3
            } else {
                // The server hands the path over one char per byte, so a raw
                // UTF-8 byte is written back as itself and decoded with the
                // escaped ones.
                out.write(c.code and 0xff)
                i++
            }
        }
        return String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8)
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}

/// A handler built from routes, the counterpart of Spring's `router { }`.
/// Returned from a `@Bean` method it joins the server's handlers after the
/// controllers:
///
/// ```kotlin
/// @Configuration
/// class Routes {
///     @Bean
///     fun api() = router {
///         GET("/hello/{name}") { ok("Hello ${it.pathVariable("name")}") }
///     }
/// }
/// ```
fun router(routes: RouterDsl.() -> Unit): RouterFunction {
    val dsl = RouterDsl()
    dsl.routes()
    return RouterFunction(dsl)
}

/// The routes `router { }` declared. A bean of this type is mounted by the
/// server after the controllers; a bean that is any other `HttpServer.Handler`
/// is not -- the application may use it internally or behind its own wrapper,
/// and declaring it must not publish it.
class RouterFunction internal constructor(private val dsl: RouterDsl) : HttpServer.Handler {
    override fun handle(request: HttpServer.Request): HttpServer.Response? = dsl.handle(request)
}

/// A 200 answer with `text` as its plain-text body.
fun ok(text: String): HttpServer.Response = HttpServer.Response.text(200, text)

/// An answer with `value` written as JSON.
fun json(value: Any?, status: Int = 200): HttpServer.Response = HttpServer.Response.jsonValue(status, value)

/// An answer with `status` and `text` as its plain-text body.
fun status(status: Int, text: String = ""): HttpServer.Response = HttpServer.Response.text(status, text)
