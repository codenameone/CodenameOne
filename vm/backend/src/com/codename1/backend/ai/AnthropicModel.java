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

/// A [ChatModel] over Anthropic's Messages API.
///
/// `system` turns are joined into the request's `system` field, as that API
/// requires; the rest are sent in order.
public class AnthropicModel implements ChatModel {
    /// Anthropic's endpoint.
    public static final String URL = "https://api.anthropic.com/v1";

    private final String apiKey;
    private final String model;
    private final String baseUrl;

    /// A Claude model.
    ///
    /// #### Parameters
    ///
    /// - `apiKey`: the API key
    ///
    /// - `model`: the model id
    public AnthropicModel(String apiKey, String model) {
        this(URL, apiKey, model);
    }

    /// A Claude model behind another URL, such as a gateway.
    public AnthropicModel(String baseUrl, String apiKey, String model) {
        if (apiKey == null || model == null) {
            throw new IllegalArgumentException("apiKey and model are required");
        }
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
    }

    @Override
    public String complete(List<ModelMessage> messages, int maxTokens) throws IOException {
        StringBuilder system = new StringBuilder();
        List<Object> turns = new ArrayList<Object>();
        for (ModelMessage m : messages) {
            if (ModelMessage.SYSTEM.equals(m.getRole())) {
                if (system.length() > 0) {
                    system.append("\n\n");
                }
                system.append(m.getContent());
            } else {
                Map<String, Object> turn = new HashMap<String, Object>();
                turn.put("role", m.getRole());
                turn.put("content", m.getContent());
                turns.add(turn);
            }
        }
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("model", model);
        body.put("max_tokens", Integer.valueOf(maxTokens > 0 ? maxTokens : 1024));
        if (system.length() > 0) {
            body.put("system", system.toString());
        }
        body.put("messages", turns);
        List<String> headers = new ArrayList<String>();
        headers.add("Content-Type: application/json");
        headers.add("x-api-key: " + apiKey);
        headers.add("anthropic-version: 2023-06-01");
        Web.Result r = Web.request("POST", baseUrl + "/messages", headers,
                Json.write(body).getBytes("UTF-8"));
        if (!r.isSuccess()) {
            throw new IOException("model endpoint answered " + r.getStatus());
        }
        Map reply = Json.parseObject(r.getBodyAsString());
        Object content = reply.get("content");
        StringBuilder text = new StringBuilder();
        if (content instanceof List) {
            for (Object block : (List) content) {
                if (block instanceof Map && "text".equals(((Map) block).get("type"))) {
                    Object t = ((Map) block).get("text");
                    if (t != null) {
                        text.append(t);
                    }
                }
            }
        }
        return text.toString();
    }
}
