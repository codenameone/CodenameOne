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
package com.codename1.ai;

import com.codename1.crypto.rpc.RpcException;
import com.codename1.crypto.rpc.RpcTransport;
import com.codename1.io.JSONParser;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// A blocking call to an OpenAI-compatible model endpoint, the same on a
/// device and on the backend. OpenAI, Anthropic, Gemini, Ollama and any local
/// model server all speak that format, so one class covers every provider;
/// only the base URL, the key and the model name differ.
///
/// It sends through an [RpcTransport]: `NetworkTransport` in an application,
/// `com.codename1.backend.WebRpcTransport` on the server. The API key is a
/// header on that transport:
///
/// ```java
/// import com.codename1.crypto.rpc.NetworkTransport;
/// import com.codename1.crypto.rpc.RpcTransport;
///
/// String key = "sk-...";
/// RpcTransport t = new NetworkTransport().header("Authorization", "Bearer " + key);
/// LlmEndpoint model = new LlmEndpoint(t, LlmEndpoint.ANTHROPIC_URL, "claude-sonnet-5-5");
/// ChatResponse r = model.chat(ChatRequest.builder()
///         .addMessage(ChatMessage.user("Hello"))
///         .build());
/// ```
///
/// An application usually wants `LlmClient` instead, which does not block and
/// streams. Use this where blocking is right: on the server, or in a
/// background thread. Every call blocks until the reply arrives.
@com.codename1.impl.SharedWithBackend
public class LlmEndpoint {
    /// OpenAI's endpoint.
    public static final String OPENAI_URL = "https://api.openai.com/v1";
    /// Anthropic's OpenAI-compatible endpoint.
    public static final String ANTHROPIC_URL = "https://api.anthropic.com/v1";
    /// Gemini's OpenAI-compatible endpoint.
    public static final String GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/openai";
    /// A local Ollama server's endpoint.
    public static final String OLLAMA_URL = "http://localhost:11434/v1";

    private final RpcTransport transport;
    private final String baseUrl;
    private final String model;

    /// Creates an endpoint.
    ///
    /// #### Parameters
    ///
    /// - `transport`: sends the requests, carrying any API key header
    /// - `baseUrl`: the API root, for instance [#OPENAI_URL]. Use `https`
    ///   for a remote provider: the key travels with every request. Plain
    ///   `http` is accepted for a model server on the same machine or network
    ///   (Ollama, llama.cpp), which is the operator's choice to make.
    /// - `model`: the model a request names when it does not name one
    public LlmEndpoint(RpcTransport transport, String baseUrl, String model) {
        if (transport == null) {
            throw new IllegalArgumentException("transport");
        }
        this.transport = transport;
        this.baseUrl = baseUrl;
        this.model = model;
    }

    /// The model a request without one asks for.
    public String getModel() {
        return model;
    }

    /// The API root.
    public String getBaseUrl() {
        return baseUrl;
    }

    /// Sends a chat request and answers the reply.
    ///
    /// #### Throws
    ///
    /// - `LlmException`: for an error the provider answered
    /// - `IOException`: when the request could not be made
    public ChatResponse chat(ChatRequest req) throws IOException {
        SafetyFilter filter = req.getSafetyFilter();
        if (filter != null) {
            String reason = filter.check(req.getMessages());
            if (reason != null) {
                throw new LlmException(reason);
            }
        }
        byte[] body = OpenAiProtocol.chatBody(req, model, OpenAiProtocol.isOfficialOpenAi(baseUrl), false);
        byte[] reply = send("/chat/completions", body);
        try {
            Map root = JSONParser.parseJSON(new String(reply, "UTF-8"));
            List<Object> choices = root == null ? null : JSONParser.asList(root.get("choices"));
            if (choices == null || choices.isEmpty()) {
                // A 200 with no completion is a failed call, not an empty
                // answer; a choice with only tool calls is still a completion.
                throw new LlmException("the reply has no completion");
            }
            return OpenAiProtocol.parseChat(root);
        } catch (RuntimeException e) {
            throw new LlmException("unreadable reply: " + e, e);
        }
    }

    /// The reply's text to a conversation, or "" when it has none.
    ///
    /// #### Parameters
    ///
    /// - `messages`: the turns, system first
    /// - `maxTokens`: the cap on the reply's length
    public String complete(List<ChatMessage> messages, int maxTokens) throws IOException {
        ChatResponse r = chat(ChatRequest.builder().messages(messages).maxTokens(maxTokens > 0 ? Integer.valueOf(maxTokens) : null).build());
        return r.getText();
    }

    /// Embeds texts.
    ///
    /// #### Throws
    ///
    /// - `LlmException`: for an error the provider answered
    /// - `IOException`: when the request could not be made
    public EmbeddingResponse embed(EmbeddingRequest req) throws IOException {
        byte[] reply = send("/embeddings", OpenAiProtocol.embeddingBody(req));
        try {
            return OpenAiProtocol.parseEmbeddings(reply);
        } catch (RuntimeException e) {
            throw new LlmException("unreadable reply: " + e, e);
        }
    }

    /// The vectors of `texts`, in their order; an entry the provider did not
    /// answer is null.
    ///
    /// #### Parameters
    ///
    /// - `texts`: what to embed
    /// - `embeddingModel`: the embedding model, or null for this endpoint's model
    public List<float[]> embed(List<String> texts, String embeddingModel) throws IOException {
        EmbeddingRequest req = EmbeddingRequest.builder()
                .model(embeddingModel != null ? embeddingModel : model).inputs(texts).build();
        EmbeddingResponse r = embed(req);
        // Sized from what was sent, not from the caller's list.
        int n = req.getInputs().size();
        List<float[]> out = new ArrayList<float[]>(n);
        for (int i = 0; i < n; i++) { // NOPMD ForLoopCanBeForeach - fills one slot per text
            out.add(null);
        }
        for (Embedding e : r.getData()) {
            // An entry without coordinates is no answer: it stays null.
            float[] v = e.getVector();
            if (v != null && v.length > 0 && e.getIndex() >= 0 && e.getIndex() < n) {
                out.set(e.getIndex(), e.getVector());
            }
        }
        return out;
    }

    private byte[] send(String path, byte[] body) throws IOException {
        String reply;
        try {
            reply = transport.send("POST", OpenAiProtocol.resolve(baseUrl, path), "application/json",
                    new String(body, "UTF-8"));
        } catch (RpcException e) {
            if (!e.isHttp()) {
                throw e;
            }
            Object data = e.getData();
            LlmException mapped = OpenAiProtocol.errorOrNull(e.getCode(),
                    data == null ? null : data.toString().getBytes("UTF-8"));
            throw mapped != null ? mapped : e; // NOPMD PreserveStackTrace - mapped is the same reply, typed
        }
        byte[] data = reply.getBytes("UTF-8");
        LlmException envelope = OpenAiProtocol.errorOrNull(200, data);
        if (envelope != null) {
            throw envelope;
        }
        return data;
    }
}
