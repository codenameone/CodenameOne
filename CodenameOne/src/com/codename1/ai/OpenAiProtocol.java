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

import com.codename1.io.JSONParser;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The wire format of the OpenAI-compatible chat API that every remote
/// provider here speaks (OpenAI, Anthropic, Gemini, Ollama and any local model
/// server): request bodies, replies, embeddings and error envelopes.
///
/// It is shared with the backend, so an application's `LlmClient` and a
/// server's [LlmEndpoint] encode and parse the same way. It holds no
/// transport: callers send the bytes over whatever they have.
@com.codename1.impl.SharedWithBackend
final class OpenAiProtocol {
    /// The model a request without one asks for.
    static final String OPENAI_DEFAULT_MODEL = "gpt-6-luna";

    private OpenAiProtocol() {
    }

    /// The body of an embeddings request.
    static byte[] embeddingBody(EmbeddingRequest req) throws IOException {
        Map<String, Object> root = new HashMap<String, Object>();
        root.put("model", req.getModel() != null ? req.getModel() : "text-embedding-3-small");
        if (req.getInputs().size() == 1) {
            root.put("input", req.getInputs().get(0));
        } else {
            root.put("input", req.getInputs());
        }
        if (req.getDimensions() != null) {
            root.put("dimensions", req.getDimensions());
        }
        return JSONParser.toJson(root).getBytes("UTF-8");
    }

    /// Parses an embeddings reply.
    static EmbeddingResponse parseEmbeddings(byte[] data) throws IOException {
        Map root = JSONParser.parseJSON(new String(data, "UTF-8"));
        List<Object> dataArr = JSONParser.asList(root.get("data"));
        List<Embedding> out = new ArrayList<Embedding>(dataArr == null ? 0 : dataArr.size());
        if (dataArr != null) {
            for (int i = 0; i < dataArr.size(); i++) {
                Map e = JSONParser.asMap(dataArr.get(i));
                List<Object> v = JSONParser.asList(e.get("embedding"));
                float[] vec = new float[v == null ? 0 : v.size()];
                for (int j = 0; j < vec.length; j++) {
                    Object n = v.get(j);
                    vec[j] = n instanceof Number ? ((Number) n).floatValue()
                            : Float.parseFloat(n.toString());
                }
                out.add(new Embedding(vec, JSONParser.getInt(e, "index", i)));
            }
        }
        Map usageMap = JSONParser.asMap(root.get("usage"));
        Usage u = usageMap == null ? null
                : new Usage(JSONParser.getInt(usageMap, "prompt_tokens", -1), -1,
                    JSONParser.getInt(usageMap, "total_tokens", -1));
        return new EmbeddingResponse(out, u, JSONParser.getString(root, "model"));
    }

    /// Parses a chat reply.
    static ChatResponse parseChat(byte[] data) throws IOException {
        return parseChat(JSONParser.parseJSON(new String(data, "UTF-8")));
    }

    /// The typed error a reply carries, or null for a success. Some
    /// OpenAI-compatible servers answer 200 with an `{"error":...}` body, so
    /// that shape is an error too.
    static LlmException errorOrNull(int code, byte[] data) {
        String bodyText;
        try {
            bodyText = data == null ? "" : new String(data, "UTF-8");
        } catch (UnsupportedEncodingException uee) {
            bodyText = "";
        }
        boolean envelopeError = false;
        if (code < 400 && bodyText.length() > 0) {
            try {
                Map root = JSONParser.parseJSON(bodyText);
                envelopeError = root != null && root.get("error") != null;
            } catch (IOException ignored) {
                // not JSON: a normal body
            } catch (RuntimeException ignored) {
                // malformed structure: a normal body
            }
        }
        if (code >= 400 || envelopeError) {
            return error(code, bodyText);
        }
        return null;
    }

    /// `base` and `path` joined with exactly one slash.
    static String resolve(String base, String path) {
        if (base == null) {
            base = "";
        }
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        return base + path;
    }

    /// Whether `baseUrl` is OpenAI's own endpoint, which names the token cap
    /// differently.
    static boolean isOfficialOpenAi(String baseUrl) {
        String host = "https://api.openai.com/";
        return baseUrl != null && baseUrl.regionMatches(true, 0, host, 0, host.length());
    }

    private static boolean isAnthropic(String baseUrl) {
        String host = "https://api.anthropic.com/";
        return baseUrl != null && baseUrl.regionMatches(true, 0, host, 0, host.length());
    }

    // GPT-6 family IDs. They reach us through api.openai.com, but also
    // through a proxy or gateway with its own base URL, so the model name
    // is checked as well as the endpoint.
    private static boolean isGpt6(String model) {
        return model != null && model.regionMatches(true, 0, "gpt-6", 0, 5);
    }

    private static boolean isGpt6Luna(String model) {
        return model != null && model.regionMatches(true, 0, OPENAI_DEFAULT_MODEL, 0,
                OPENAI_DEFAULT_MODEL.length());
    }

    @SuppressWarnings("unchecked")
    static byte[] chatBody(ChatRequest req, String defaultModel, String baseUrl, boolean stream) throws IOException {
        Map<String, Object> root = new HashMap<String, Object>();
        String model = req.getModel() != null ? req.getModel() : defaultModel;
        root.put("model", model);
        List<Object> messages = encodeMessages(req);
        root.put("messages", messages);
        root.put("stream", stream ? Boolean.TRUE : Boolean.FALSE);
        if (stream) {
            // Ask for usage in the final SSE chunk; modern OpenAI
            // endpoints only emit it when this option is set.
            Map<String, Object> so = new HashMap<String, Object>();
            so.put("include_usage", Boolean.TRUE);
            root.put("stream_options", so);
        }
        if (req.getTemperature() != null) {
            root.put("temperature", req.getTemperature());
        }
        if (req.getMaxTokens() != null) {
            // OpenAI's current models reject the deprecated max_tokens and
            // take max_completion_tokens. The compatible servers this class
            // also drives (Ollama, vLLM, llama.cpp, Gemini) do not all know
            // the new name, so they keep max_tokens.
            root.put(isOfficialOpenAi(baseUrl) || isGpt6(model) ? "max_completion_tokens" : "max_tokens",
                    req.getMaxTokens());
        }
        if (req.getTopP() != null) {
            root.put("top_p", req.getTopP());
        }
        if (req.getSeed() != null) {
            root.put("seed", req.getSeed());
        }
        if (!req.getStopSequences().isEmpty()) {
            root.put("stop", req.getStopSequences());
        }
        if (req.getResponseJsonSchema() != null) {
            // OpenAI, Anthropic and Gemini all take this shape. Anthropic
            // accepts it with strict only, and without strict the others
            // treat the schema as a suggestion.
            Map<String, Object> js = new HashMap<String, Object>();
            js.put("name", "response");
            js.put("strict", Boolean.TRUE);
            js.put("schema", JSONParser.rawJson(req.getResponseJsonSchema()));
            Map<String, Object> rf = new HashMap<String, Object>();
            rf.put("type", "json_schema");
            rf.put("json_schema", js);
            root.put("response_format", rf);
        } else if (req.getResponseFormat() == ResponseFormat.JSON_OBJECT && isAnthropic(baseUrl)) {
            // Its endpoint answers 400 to json_object, so the model is told.
            Map<String, Object> rule = new HashMap<String, Object>();
            rule.put("role", "system");
            rule.put("content", "Answer with one valid JSON object and nothing else: no "
                    + "explanation and no code fence.");
            messages.add(0, rule);
        } else if (req.getResponseFormat() == ResponseFormat.JSON_OBJECT) {
            Map<String, Object> rf = new HashMap<String, Object>();
            rf.put("type", "json_object");
            root.put("response_format", rf);
        }
        // gpt-6-luna "supports function calling only with reasoning_effort
        // set to none" on Chat Completions (its model page), and #6409
        // reports a 400 for a temperature other than 1 at its default effort.
        // ChatRequest has no reasoning setting, so either one asks for none.
        if (isGpt6Luna(model) && (!req.getTools().isEmpty() || req.getTemperature() != null)) {
            root.put("reasoning_effort", "none");
        }
        if (!req.getTools().isEmpty()) {
            root.put("tools", encodeTools(req.getTools()));
            if (req.getToolChoice() != null) {
                root.put("tool_choice", encodeToolChoice(req.getToolChoice()));
            }
        }
        if (!req.getMetadata().isEmpty()) {
            root.put("metadata", req.getMetadata());
        }
        return JSONParser.toJson(root).getBytes("UTF-8");
    }

    private static List<Object> encodeMessages(ChatRequest req) {
        List<Object> out = new ArrayList<Object>(req.getMessages().size());
        for (int i = 0; i < req.getMessages().size(); i++) {
            ChatMessage m = req.getMessages().get(i);
            Map<String, Object> jm = new HashMap<String, Object>();
            jm.put("role", roleString(m.getRole()));
            // OpenAI accepts content as either a string (text-only)
            // or a content-array (multi-modal). Prefer the string
            // form when there's only one TextPart.
            if (m.getRole() == Role.TOOL && m.getToolCallId() != null) {
                jm.put("tool_call_id", m.getToolCallId());
            }
            if (m.getParts().size() == 1 && m.getParts().get(0) instanceof TextPart) {
                jm.put("content", ((TextPart) m.getParts().get(0)).getText());
            } else if (m.getRole() == Role.TOOL && m.getToolCallId() != null) {
                jm.put("tool_call_id", m.getToolCallId());
                StringBuilder buf = new StringBuilder();
                for (int p = 0; p < m.getParts().size(); p++) {
                    MessagePart part = m.getParts().get(p);
                    if (part instanceof TextPart) {
                        buf.append(((TextPart) part).getText());
                    } else if (part instanceof ToolResultPart) {
                        buf.append(((ToolResultPart) part).getResultJson());
                    }
                }
                jm.put("content", buf.toString());
            } else {
                List<Object> parts = new ArrayList<Object>();
                for (int p = 0; p < m.getParts().size(); p++) {
                    MessagePart part = m.getParts().get(p);
                    if (part instanceof TextPart) {
                        Map<String, Object> jp = new HashMap<String, Object>();
                        jp.put("type", "text");
                        jp.put("text", ((TextPart) part).getText());
                        parts.add(jp);
                    } else if (part instanceof ImagePart) {
                        ImagePart ip = (ImagePart) part;
                        Map<String, Object> jp = new HashMap<String, Object>();
                        jp.put("type", "image_url");
                        Map<String, Object> iu = new HashMap<String, Object>();
                        if (ip.isUrl()) {
                            iu.put("url", ip.getUrl());
                        } else {
                            iu.put("url", "data:" + ip.getMimeType() + ";base64,"
                                    + com.codename1.impl.backend.StrictBase64.encode(ip.getData()));
                        }
                        jp.put("image_url", iu);
                        parts.add(jp);
                    }
                }
                jm.put("content", parts);
            }
            if (m.getName() != null) {
                jm.put("name", m.getName());
            }
            if (!m.getToolCalls().isEmpty()) {
                List<Object> tcs = new ArrayList<Object>();
                for (ToolCall tc : m.getToolCalls()) {
                    Map<String, Object> jtc = new HashMap<String, Object>();
                    jtc.put("id", tc.getId());
                    jtc.put("type", "function");
                    Map<String, Object> fn = new HashMap<String, Object>();
                    fn.put("name", tc.getName());
                    fn.put("arguments", tc.getArgumentsJson());
                    jtc.put("function", fn);
                    tcs.add(jtc);
                }
                jm.put("tool_calls", tcs);
            }
            out.add(jm);
        }
        return out;
    }

    private static String roleString(Role r) {
        switch (r) {
            case SYSTEM: return "system";
            case USER: return "user";
            case ASSISTANT: return "assistant";
            case TOOL: return "tool";
            default: return "user";
        }
    }

    private static List<Object> encodeTools(List<Tool> tools) {
        List<Object> out = new ArrayList<Object>(tools.size());
        for (Tool t : tools) {
            Map<String, Object> jt = new HashMap<String, Object>();
            jt.put("type", "function");
            Map<String, Object> fn = new HashMap<String, Object>();
            fn.put("name", t.getName());
            fn.put("description", t.getDescription());
            fn.put("parameters", JSONParser.rawJson(t.getParametersJsonSchema()));
            jt.put("function", fn);
            out.add(jt);
        }
        return out;
    }

    private static Object encodeToolChoice(ToolChoice c) {
        if ("named".equals(c.getMode())) {
            Map<String, Object> tc = new HashMap<String, Object>();
            tc.put("type", "function");
            Map<String, Object> fn = new HashMap<String, Object>();
            fn.put("name", c.getForcedToolName());
            tc.put("function", fn);
            return tc;
        }
        return c.getMode();
    }

    /// Shared with the non-streaming code path, hence static.
    static LlmException error(int httpStatus, String body) {
        String code = null;
        String message = body;
        try {
            Map root = JSONParser.parseJSON(body);
            Map err = JSONParser.asMap(root.get("error"));
            if (err != null) {
                code = JSONParser.getString(err, "code");
                String em = JSONParser.getString(err, "message");
                if (em != null) {
                    message = em;
                }
                String type = JSONParser.getString(err, "type");
                if ("context_length_exceeded".equals(code) || "context_length_exceeded".equals(type)) {
                    return new LlmException(message, httpStatus, code, body, null, LlmException.ErrorType.CONTEXT_LENGTH);
                }
            }
        } catch (IOException ignored) {
            // Body wasn't valid JSON; fall through to status-only mapping.
        } catch (RuntimeException ignored) {
            // Cast / NPE while walking the error map; same fallback.
        }
        if (httpStatus == 401 || httpStatus == 403) {
            return new LlmException(message, httpStatus, code, body, null, LlmException.ErrorType.AUTH);
        }
        if (httpStatus == 429) {
            return new LlmException(message, 429, code, body, null, LlmException.ErrorType.RATE_LIMIT, -1);
        }
        if (httpStatus == 503 || httpStatus == 529) {
            return new LlmException(message, httpStatus, code, body, null, LlmException.ErrorType.MODEL_OVERLOADED);
        }
        if (httpStatus >= 400 && httpStatus < 500) {
            return new LlmException(message, httpStatus, code, body, null, LlmException.ErrorType.INVALID_REQUEST);
        }
        if (httpStatus >= 500) {
            return new LlmException(message, httpStatus, code, body, null, LlmException.ErrorType.SERVER);
        }
        return new LlmException(message, httpStatus, code, body, null, LlmException.ErrorType.UNKNOWN);
    }

    /// Parses a single non-streaming response body into a
    /// `ChatResponse`. Shared with the synchronous `chat()` path.
    static ChatResponse parseChat(Map root) {
        StringBuilder content = new StringBuilder();
        List<ToolCall> toolCalls = new ArrayList<ToolCall>();
        String finishReason = "stop";

        List<Object> choices = JSONParser.asList(root.get("choices"));
        if (choices != null && !choices.isEmpty()) {
            Map choice = JSONParser.asMap(choices.get(0));
            String fr = JSONParser.getString(choice, "finish_reason");
            if (fr != null) {
                finishReason = fr;
            }
            Map msg = JSONParser.asMap(choice.get("message"));
            if (msg != null) {
                String c = JSONParser.getString(msg, "content");
                if (c == null) {
                    // A model that declines a request with a schema says why
                    // here, and leaves the content out.
                    c = JSONParser.getString(msg, "refusal");
                }
                if (c != null) {
                    content.append(c);
                }
                List<Object> tcs = JSONParser.asList(msg.get("tool_calls"));
                if (tcs != null) {
                    for (Object rawTc : tcs) {
                        Map tc = JSONParser.asMap(rawTc);
                        Map fn = JSONParser.asMap(tc.get("function"));
                        toolCalls.add(new ToolCall(
                                JSONParser.getString(tc, "id"),
                                fn == null ? null : JSONParser.getString(fn, "name"),
                                fn == null ? null : JSONParser.getString(fn, "arguments")));
                    }
                }
            }
        }
        Map u = JSONParser.asMap(root.get("usage"));
        Usage usage = u == null ? null : new Usage(
                JSONParser.getInt(u, "prompt_tokens", -1),
                JSONParser.getInt(u, "completion_tokens", -1),
                JSONParser.getInt(u, "total_tokens", -1));

        ChatMessage assistant = new ChatMessage(Role.ASSISTANT,
                Arrays.<MessagePart>asList(new TextPart(content.toString())),
                toolCalls, null, null);
        return new ChatResponse(assistant, toolCalls, finishReason, usage,
                JSONParser.getString(root, "model"));
    }
}
