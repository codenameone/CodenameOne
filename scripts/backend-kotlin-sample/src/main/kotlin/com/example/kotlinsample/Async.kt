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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.yield
import kotlinx.coroutines.delay

@RestController
class Async {
    private suspend fun lookup(id: Int): Greeting {
        yield()
        return Greeting("item$id", id)
    }

    // tag::backend-kotlin-suspend[]
    @GetMapping("/async")
    suspend fun one(@RequestParam("id") id: Int = 7): Greeting = lookup(id)
    // end::backend-kotlin-suspend[]

    @GetMapping("/slow")
    suspend fun slow(): String {
        delay(20)
        return "late"
    }

    @GetMapping("/boom")
    suspend fun boom(): String {
        delay(5)
        throw IllegalArgumentException("bad")
    }

    // tag::backend-kotlin-flow[]
    @GetMapping("/stream")
    fun many(): Flow<Greeting> = flow {
        for (i in 1..3) emit(Greeting("g$i", i))
    }
    // end::backend-kotlin-flow[]
}

/** A suspend handler that takes a body, and a defaulted handler inherited from a base. */
open class BaseApi {
    @GetMapping("/base")
    fun base(@RequestParam("q") q: String = "all"): String = "q=$q"
}

@RestController
class DerivedApi : BaseApi() {
    @PostMapping("/later")
    suspend fun later(@RequestBody order: OrderRequest): OrderRequest {
        delay(1)
        return order
    }
}
