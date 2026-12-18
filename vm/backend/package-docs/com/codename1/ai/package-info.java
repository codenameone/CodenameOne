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
/// The part of the client's AI layer a server shares with it: the message,
/// request and reply types, and [LlmEndpoint], the blocking call to any
/// OpenAI-compatible model.
///
/// - [LlmEndpoint] -- chat, completion and embeddings over a
///   `com.codename1.crypto.rpc.RpcTransport`; a server passes a
///   `com.codename1.backend.WebRpcTransport` carrying the API key. Its
///   constants name the OpenAI, Anthropic, Gemini and local endpoints.
/// - [ChatMessage], [ChatRequest], [ChatResponse], [Tool], [ToolCall] --
///   the same classes an application builds its requests from, so a server
///   encodes and parses exactly as the app does.
/// - [EmbeddingRequest], [EmbeddingResponse] -- embeddings, used by
///   `com.codename1.ai.rag.KnowledgeBase`.
/// - [LlmException] -- every failure, typed by [LlmException#getType()].
///
/// The application's asynchronous clients, streaming and on-device models
/// are client-only.
package com.codename1.ai;
