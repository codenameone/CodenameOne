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
/// Private, on-device full text search.
///
/// [SearchIndex] is an incremental inverted index ranked with BM25, with phrase and prefix
/// queries, field weights, snippets and optional hybrid ranking over embedding vectors the
/// application supplies. It is persisted sealed with AES-GCM under a key kept in secure
/// storage, so nothing it holds is readable on disk and nothing is sent anywhere.
/// [TextAnalyzer] does the folding and stemming without regular expressions or locales.
///
/// This is search over what the device itself holds. Search over data many users share belongs
/// on the server, in the backend's `com.codename1.backend.search`, which speaks to Elasticsearch,
/// OpenSearch or the server's SQL database. To find passages for a model to answer from, use
/// [com.codename1.ai.rag.KnowledgeBase], which reads words with the same [TextAnalyzer].
package com.codename1.search;
