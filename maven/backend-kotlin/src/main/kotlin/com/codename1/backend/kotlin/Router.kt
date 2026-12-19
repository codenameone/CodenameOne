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

    /// The body as text.
    fun body(): String = request.getBody()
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
        val target = request.getTarget() ?: return null
        val query = target.indexOf('?')
        val path = split(if (query < 0) target else target.substring(0, query))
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
                    variables[want.substring(1, want.length - 1)] = path[i]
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

    private fun split(path: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        while (start <= path.length) {
            var end = path.indexOf('/', start)
            if (end < 0) {
                end = path.length
            }
            if (end > start) {
                out.add(path.substring(start, end))
            }
            start = end + 1
        }
        return out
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
fun router(routes: RouterDsl.() -> Unit): HttpServer.Handler {
    val dsl = RouterDsl()
    dsl.routes()
    return HttpServer.Handler { request -> dsl.handle(request) }
}

/// A 200 answer with `text` as its plain-text body.
fun ok(text: String): HttpServer.Response = HttpServer.Response.text(200, text)

/// An answer with `value` written as JSON.
fun json(value: Any?, status: Int = 200): HttpServer.Response = HttpServer.Response.jsonValue(status, value)

/// An answer with `status` and `text` as its plain-text body.
fun status(status: Int, text: String = ""): HttpServer.Response = HttpServer.Response.text(status, text)
