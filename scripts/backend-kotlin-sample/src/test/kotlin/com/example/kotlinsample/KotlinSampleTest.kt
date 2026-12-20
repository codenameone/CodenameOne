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

import com.codename1.backend.annotations.Autowired
import com.codename1.backend.test.BackendTest
import com.codename1.backend.test.MockMvc
import com.codename1.backend.test.MockMvcRequestBuilders.get
import com.codename1.backend.test.MockMvcRequestBuilders.post
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// tag::backend-kotlin-test[]
@BackendTest
class OrdersTest {
    @Autowired
    lateinit var mvc: MockMvc

    private fun order(body: String) = mvc.perform(post("/orders")
        .header("Content-Type", "application/json").content(body)).andReturn().response

    @Test
    fun defaultsFillAbsentMembers() {
        val r = order("{\"item\":\"pen\"}")
        assertEquals(200, r.status)
        assertEquals("{\"item\":\"pen\",\"quantity\":1,\"note\":null,\"total\":300}", r.contentAsString)
    }

    @Test
    fun givenMembersWin() {
        val r = order("{\"item\":\"pen\",\"quantity\":3,\"note\":\"gift\"}")
        assertEquals("{\"item\":\"pen\",\"quantity\":3,\"note\":\"gift\",\"total\":900}", r.contentAsString)
    }

    @Test
    fun missingRequiredMemberIs400() {
        assertEquals(400, order("{\"quantity\":3}").status)
    }

    @Test
    fun nullForNonNullIs400() {
        assertEquals(400, order("{\"item\":null}").status)
        // A defaulted Int: absent takes the default, an explicit null is refused.
        assertEquals(400, order("{\"item\":\"pen\",\"quantity\":null}").status)
    }

    @Test
    fun nullableAndDefaultedParams() {
        assertEquals("q=<none> limit=10", mvc.perform(get("/search")).andReturn().response.contentAsString)
        assertEquals("q=x limit=2", mvc.perform(get("/search").param("q", "x").param("limit", "2"))
            .andReturn().response.contentAsString)
    }
}
// end::backend-kotlin-test[]

@BackendTest
class AsyncTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Test
    fun suspendHandler() {
        assertEquals("{\"text\":\"item7\",\"length\":7}", mvc.perform(get("/async")).andReturn().response.contentAsString)
    }

    @Test
    fun realSuspension() {
        assertEquals("late", mvc.perform(get("/slow")).andReturn().response.contentAsString)
    }

    @Test
    fun suspendedFailureIsAnError() {
        val e = org.junit.jupiter.api.Assertions.assertThrows(Exception::class.java) { mvc.perform(get("/boom")) }
        assertEquals(true, generateSequence<Throwable>(e) { it.cause }.any { it is IllegalArgumentException && it.message == "bad" })
    }

    @Test
    fun flowIsArray() {
        assertEquals("[{\"text\":\"g1\",\"length\":1},{\"text\":\"g2\",\"length\":2},{\"text\":\"g3\",\"length\":3}]",
            mvc.perform(get("/stream")).andReturn().response.contentAsString)
    }
}

@BackendTest
class StoreTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Test
    fun kotlinEntityRoundTrips() {
        assertEquals("[{\"id\":1,\"title\":\"first\"}]", mvc.perform(get("/memos")).andReturn().response.contentAsString)
    }

    @Test
    fun optionalBeanAndSettings() {
        assertEquals("kshop/5/missing=true", mvc.perform(get("/settings")).andReturn().response.contentAsString)
        assertEquals("kshop/extra=true", mvc.perform(get("/configured")).andReturn().response.contentAsString)
    }
}

@BackendTest
class DslTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Test
    fun routerBean() {
        assertEquals("dsl abc 9", mvc.perform(get("/dsl/abc").param("x", "9")).andReturn().response.contentAsString)
        assertEquals(404, mvc.perform(get("/dsl/abc/more")).andReturn().response.status)
        assertEquals("dsl a b -", mvc.perform(get("/dsl/a%20b")).andReturn().response.contentAsString)
        assertEquals(404, mvc.perform(get("/dsl/abc/")).andReturn().response.status)
    }

    private fun tag(path: String, body: String) = mvc.perform(post(path)
        .header("Content-Type", "application/json").content(body)).andReturn().response

    @Test
    fun nestedDataClassDefaultsAndExplicitNull() {
        assertEquals("{\"name\":\"plain\",\"note\":\"none\"}", tag("/tags", "{}").contentAsString)
        // An explicit null is not the default: it is passed on, or refused.
        assertEquals("{\"name\":\"plain\",\"note\":null}", tag("/tags", "{\"note\":null}").contentAsString)
        assertEquals(400, tag("/tags", "{\"name\":null}").status)
    }

    @Test
    fun suspendHandlerWithBodyAndInheritedDefaults() {
        assertEquals("{\"item\":\"pen\",\"quantity\":1,\"note\":null}",
            tag("/later", "{\"item\":\"pen\"}").contentAsString)
        assertEquals("q=all", mvc.perform(get("/base")).andReturn().response.contentAsString)
        assertEquals("q=x", mvc.perform(get("/base").param("q", "x")).andReturn().response.contentAsString)
    }

    @Test
    fun defaultedBodyIsStillRequired() {
        assertEquals(400, tag("/tags-default", "").status)
    }
}
