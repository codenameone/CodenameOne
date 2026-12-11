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

import com.codename1.backend.Json;
import com.codename1.backend.Web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A [ChatModel] and [Embedder] over the OpenAI chat-completions protocol.
///
/// The same protocol is served by Gemini's compatible endpoint and by every
/// common local model server, so a model downloaded to the server is used by
/// pointing this at it:
///
/// ```java
/// ChatModel cloud = OpenAiCompatibleModel.openai(apiKey, "gpt-4o-mini");
/// ChatModel local = new OpenAiCompatibleModel("http://127.0.0.1:8080/v1", null, "qwen2.5-3b");
/// ```
public class OpenAiCompatibleModel implements ChatModel, Embedder {
    /// OpenAI's endpoint.
    public static final String OPENAI_URL = "https://api.openai.com/v1";
    /// Gemini's OpenAI-compatible endpoint.
    public static final String GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/openai";
    /// Ollama's default local endpoint.
    public static final String OLLAMA_URL = "http://127.0.0.1:11434/v1";

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private String embeddingModel;

    /// A model behind any compatible endpoint.
    ///
    /// #### Parameters
    ///
    /// - `baseUrl`: the URL `/chat/completions` is appended to
    ///
    /// - `apiKey`: the bearer token, or null for a local server that needs none
    ///
    /// - `model`: the model name the server knows it by
    public OpenAiCompatibleModel(String baseUrl, String apiKey, String model) {
        if (baseUrl == null || model == null) {
            throw new IllegalArgumentException("baseUrl and model are required");
        }
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.embeddingModel = model;
    }

    /// OpenAI itself.
    public static OpenAiCompatibleModel openai(String apiKey, String model) {
        return new OpenAiCompatibleModel(OPENAI_URL, apiKey, model);
    }

    /// Gemini, through its compatible endpoint.
    public static OpenAiCompatibleModel gemini(String apiKey, String model) {
        return new OpenAiCompatibleModel(GEMINI_URL, apiKey, model);
    }

    /// The model `embed` asks for; the chat model by default.
    public OpenAiCompatibleModel setEmbeddingModel(String name) {
        embeddingModel = name == null ? model : name;
        return this;
    }

    @Override
    public String complete(List<ModelMessage> messages, int maxTokens) throws IOException {
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("model", model);
        List<Object> list = new ArrayList<Object>();
        for (ModelMessage m : messages) {
            Map<String, Object> turn = new HashMap<String, Object>();
            turn.put("role", m.getRole());
            turn.put("content", m.getContent());
            list.add(turn);
        }
        body.put("messages", list);
        if (maxTokens > 0) {
            body.put("max_tokens", Integer.valueOf(maxTokens));
        }
        Map reply = post("/chat/completions", Json.write(body));
        Object choices = reply.get("choices");
        if (choices instanceof List && !((List) choices).isEmpty()) {
            Object first = ((List) choices).get(0);
            if (first instanceof Map) {
                Object message = ((Map) first).get("message");
                if (message instanceof Map) {
                    Object content = ((Map) message).get("content");
                    return content == null ? "" : content.toString();
                }
            }
        }
        throw new IOException("the model answered without a choice");
    }

    @Override
    public List<float[]> embed(List<String> texts) throws IOException {
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("model", embeddingModel);
        body.put("input", new ArrayList<String>(texts));
        Map reply = post("/embeddings", Json.write(body));
        Object data = reply.get("data");
        if (!(data instanceof List)) {
            throw new IOException("the model answered without embeddings");
        }
        List<float[]> out = new ArrayList<float[]>();
        for (Object item : (List) data) {
            Object vector = item instanceof Map ? ((Map) item).get("embedding") : null;
            if (!(vector instanceof List)) {
                throw new IOException("an embedding is not a list");
            }
            List values = (List) vector;
            float[] f = new float[values.size()];
            for (int i = 0; i < f.length; i++) {
                Object v = values.get(i);
                f[i] = v instanceof Number ? ((Number) v).floatValue() : 0f;
            }
            out.add(f);
        }
        return out;
    }

    private Map post(String path, String json) throws IOException {
        List<String> headers = new ArrayList<String>();
        headers.add("Content-Type: application/json");
        headers.add("Accept: application/json");
        if (apiKey != null && apiKey.length() > 0) {
            headers.add("Authorization: Bearer " + apiKey);
        }
        Web.Result r = Web.request("POST", baseUrl + path, headers, json.getBytes("UTF-8"));
        if (!r.isSuccess()) {
            throw new IOException("model endpoint answered " + r.getStatus());
        }
        return Json.parseObject(r.getBodyAsString());
    }
}
