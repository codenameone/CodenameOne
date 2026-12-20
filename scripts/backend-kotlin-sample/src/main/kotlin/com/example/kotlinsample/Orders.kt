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
package com.example.kotlinsample

import com.codename1.backend.annotations.GetMapping
import com.codename1.backend.annotations.PostMapping
import com.codename1.backend.annotations.RequestBody
import com.codename1.backend.annotations.RequestParam
import com.codename1.backend.annotations.RestController
import com.codename1.backend.annotations.Component

// tag::backend-kotlin-controller[]
data class OrderRequest(val item: String, val quantity: Int = 1, val note: String? = null)
data class OrderReply(val item: String, val quantity: Int, val note: String?, val total: Long)

@Component
class Prices {
    fun unit(item: String): Long = item.length * 100L
}
// end::backend-kotlin-controller[]

@RestController
class Orders(private val prices: Prices) {
    @PostMapping("/orders")
    fun place(@RequestBody order: OrderRequest): OrderReply =
        OrderReply(order.item, order.quantity, order.note, prices.unit(order.item) * order.quantity)

    @GetMapping("/search")
    fun search(@RequestParam("q") q: String?, @RequestParam("limit") limit: Int = 10): String =
        "q=${q ?: "<none>"} limit=$limit"
}

/** A nested data class with defaults: its creator bridge is a top-level class. */
class Labels {
    data class Tag(val name: String = "plain", val note: String? = "none")
}

@RestController
class Tags {
    @PostMapping("/tags")
    fun tag(@RequestBody tag: Labels.Tag): Labels.Tag = tag

    /** A default on a body is not applied: the body stays required. */
    @PostMapping("/tags-default")
    fun tagDefault(@RequestBody tag: Labels.Tag = Labels.Tag()): Labels.Tag = tag
}
