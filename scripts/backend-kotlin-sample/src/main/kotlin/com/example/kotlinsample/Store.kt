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

import com.codename1.annotations.Column
import com.codename1.annotations.Entity
import com.codename1.annotations.Id
import com.codename1.backend.annotations.Autowired
import com.codename1.backend.annotations.Component
import com.codename1.backend.annotations.ConfigurationProperties
import com.codename1.backend.annotations.GetMapping
import com.codename1.backend.annotations.RestController
import com.codename1.backend.orm.EntityManager

// tag::backend-kotlin-entity[]
@Entity(table = "memos")
class Memo(@Id var id: Long, @Column(nullable = false) var title: String)
// end::backend-kotlin-entity[]

interface Missing

// tag::backend-kotlin-properties[]
@ConfigurationProperties("shop")
@Component
class ShopSettings {
    var name: String = "unnamed"
    var limit: Int = 5
}
// end::backend-kotlin-properties[]

@RestController
class Memos(private val entities: EntityManager, private val missing: Missing?, private val shop: ShopSettings) {
    @GetMapping("/memos")
    fun all(): List<Memo> {
        val dao = entities.dao(Memo::class.java)
        if (dao.query().list().isEmpty()) {
            dao.insert(Memo(1, "first"))
        }
        return dao.query().list()
    }

    @GetMapping("/settings")
    fun settings(): String = "${shop.name}/${shop.limit}/missing=${missing == null}"

    /** Called although Missing has no bean: a nullable argument takes null. */
    private var configured = "never"

    @Autowired
    fun configure(settings: ShopSettings, extra: Missing?) {
        configured = "${settings.name}/extra=${extra == null}"
    }

    @GetMapping("/configured")
    fun configured(): String = configured
}
