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
package com.codename1.backend.ai;

import java.io.IOException;
import java.util.List;

/// A language model a server can ask for a reply.
///
/// [OpenAiCompatibleModel] covers OpenAI, Gemini's compatible endpoint and every
/// local server that speaks that protocol (llama.cpp's `llama-server`, Ollama,
/// vLLM, LM Studio), which is how a model downloaded to the server is used.
/// [AnthropicModel] covers Claude. A test or an application can implement this
/// interface directly.
public interface ChatModel {
    /// Asks for one reply.
    ///
    /// #### Parameters
    ///
    /// - `messages`: the conversation, oldest first
    ///
    /// - `maxTokens`: an upper bound on the reply, or 0 for the provider default
    ///
    /// #### Returns
    ///
    /// the reply text, never null
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the provider cannot be reached or refuses
    String complete(List<ModelMessage> messages, int maxTokens) throws IOException;
}
