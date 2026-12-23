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

package bench

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.jackson.jackson
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.util.concurrent.atomic.AtomicLong

// The orders service on Ktor 2 (Netty engine, Jackson content negotiation).
data class Address(val street: String?, val city: String?, val region: String?, val postalCode: String?, val country: String?)
data class OrderLine(val sku: String?, val description: String?, val quantity: Int, val unitPrice: Double)
data class NewOrder(val customer: String?, val email: String?, val address: Address?, val lines: List<OrderLine?>?)
data class Order(val id: Long, val customer: String, val email: String, val address: Address, val lines: List<OrderLine>, val total: Double)

fun total(lines: List<OrderLine>): Double {
    var t = 0.0
    for (l in lines) { t += l.quantity * l.unitPrice }
    return t
}

val STORE: Map<Long, Order> = LinkedHashMap<Long, Order>().also { m ->
    for (i in 1L..1000L) {
        val lines = (0L until 20L).map { j -> OrderLine("SKU-WIDGET-" + (i * 20 + j), "Widget number $j of order $i", (1 + j % 5).toInt(), 9.5 + j) }
        m[i] = Order(i, "Customer $i", "customer$i@example.com", Address("1 Main Street", "Springfield", "IL", "62701", "US"), lines, total(lines))
    }
}
val IDS = AtomicLong(1000)

fun place(n: NewOrder): Order? {
    val a = n.address ?: return null
    val lines = n.lines ?: return null
    if (n.customer == null || n.email == null || a.street == null || a.city == null || a.region == null || a.postalCode == null || a.country == null) return null
    val ok = lines.filterNotNull()
    if (ok.size != lines.size || ok.any { it.sku.isNullOrEmpty() || it.description == null || it.quantity < 1 }) return null
    return Order(IDS.incrementAndGet(), n.customer, n.email, a, ok, total(ok))
}

fun main() {
    embeddedServer(Netty, port = 18080) {
        install(ContentNegotiation) { jackson() }
        routing {
            post("/orders") {
                val o = try { place(call.receive<NewOrder>()) } catch (e: Exception) { null }
                if (o == null) call.respond(HttpStatusCode.BadRequest, "") else call.respond(o)
            }
            get("/orders/{id}") {
                val o = STORE[call.parameters["id"]!!.toLong()]
                if (o == null) call.respond(HttpStatusCode.NotFound, "") else call.respond(o)
            }
            get("/orders") { call.respond(STORE.values.take(call.request.queryParameters["limit"]?.toInt() ?: 20)) }
            get("/hello") { call.respond(mapOf("message" to "Hello, v1")) }
        }
    }.start(wait = true)
}
