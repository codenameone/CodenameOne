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
package com.codename1.ai.edit;

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatRequest;
import com.codename1.ai.ChatResponse;
import com.codename1.ai.LlmClient;
import com.codename1.ai.Tool;
import com.codename1.ai.ToolCall;
import com.codename1.ai.ToolLoop;
import com.codename1.art.Raster;
import com.codename1.art.RasterNode;
import com.codename1.mcp.MCPHttpClient;
import com.codename1.ui.Image;
import com.codename1.util.AsyncResource;
import com.codename1.util.Base64;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Edits designs with IMG.LY's CoDesign engine on IMG.LY's runtime, under your IMG.LY
/// license. The design lives in CoDesign; this class lets any tool-capable `LlmClient`
/// drive it, and brings the rendered result back into Codename One on every platform, with
/// no native SDK.
///
/// CoDesign exposes its tools over MCP. Point this class at a CoDesign MCP endpoint that
/// speaks Streamable HTTP, such as one served with CoDesign's own "serve tools as an MCP
/// server" starter, which you run with your license key. Its tools are discovered when the
/// connection opens, because IMG.LY renames them between releases.
///
/// ```java
/// String token = "YOUR_CODESIGN_TOKEN";
/// String key = "YOUR_API_KEY";
/// ImglyCoDesign codesign = new ImglyCoDesign("https://design.example.com/mcp", token);
/// codesign.edit(LlmClient.anthropic(key), "Instagram post for our summer sale, export a PNG")
///         .ready(r -> Log.p(r.getText()));
/// ```
///
/// The same request can run without IMG.LY: `EditAgent` over an `EditSession` applies it on
/// the device. `importInto` copies a CoDesign render into a session so it can be refined
/// locally.
public final class ImglyCoDesign {
    private final MCPHttpClient mcp;
    private int maxRounds = 16;
    private String model;
    private Image lastImage;

    /// Connects to a CoDesign MCP endpoint.
    ///
    /// #### Parameters
    ///
    /// - `mcpUrl`: the endpoint, ending in `/mcp`
    /// - `bearerToken`: the endpoint's access token, or null
    public ImglyCoDesign(String mcpUrl, String bearerToken) {
        this(new MCPHttpClient(mcpUrl));
        if (bearerToken != null) {
            mcp.setBearerToken(bearerToken);
        }
    }

    /// Uses an already configured MCP client.
    ///
    /// #### Parameters
    ///
    /// - `client`: the client
    public ImglyCoDesign(MCPHttpClient client) {
        if (client == null) {
            throw new IllegalArgumentException("client is required");
        }
        this.mcp = client;
    }

    /// The MCP client, for calling CoDesign tools directly.
    public MCPHttpClient getClient() {
        return mcp;
    }

    /// The most requests one edit may send.
    ///
    /// #### Parameters
    ///
    /// - `maxRounds`: at least 1
    public ImglyCoDesign setMaxRounds(int maxRounds) {
        this.maxRounds = Math.max(1, maxRounds);
        return this;
    }

    /// The model name passed to the client, or null for its default.
    ///
    /// #### Parameters
    ///
    /// - `model`: provider model name
    public ImglyCoDesign setModel(String model) {
        this.model = model;
        return this;
    }

    /// The last image a CoDesign tool returned (a preview or an export), or null.
    public Image getLastImage() {
        return lastImage;
    }

    /// Asks the model to carry out `prompt` with CoDesign's tools.
    ///
    /// #### Parameters
    ///
    /// - `client`: a client that accepts tools
    /// - `prompt`: what to make or change
    ///
    /// #### Returns
    ///
    /// the tools that ran and the model's closing words
    public AsyncResource<EditResult> edit(final LlmClient client, final String prompt) {
        final AsyncResource<EditResult> out = new AsyncResource<EditResult>();
        mcp.listTools().ready(new SuccessCallback<List<Tool>>() {
            @Override
            public void onSucess(List<Tool> tools) {
                run(client, prompt, tools, out);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                out.error(t);
            }
        });
        return out;
    }

    private void run(LlmClient client, String prompt, List<Tool> tools, final AsyncResource<EditResult> out) {
        final List<String> applied = new ArrayList<String>();
        final List<String> errors = new ArrayList<String>();
        ChatRequest.Builder b = ChatRequest.builder()
                .addMessage(ChatMessage.system("You design and edit with the IMG.LY CoDesign tools. Read the "
                        + "relevant skills before editing. When the design is done, render or export it as a PNG so "
                        + "the user can see it, then reply with one short sentence."))
                .addMessage(ChatMessage.user(prompt))
                .tools(tools);
        if (model != null) {
            b.model(model);
        }
        ToolLoop.run(client, b.build(), maxRounds, new ToolLoop.Executor() {
            @Override
            public AsyncResource<String> execute(final ToolCall call) {
                final AsyncResource<String> r = new AsyncResource<String>();
                final String line = call.getName() + " " + call.getArgumentsJson();
                mcp.callTool(call.getName(), EditJson.parseObject(call.getArgumentsJson()))
                        .ready(new SuccessCallback<Map<String, Object>>() {
                            @Override
                            public void onSucess(Map<String, Object> result) {
                                String reply;
                                try {
                                    reply = record(result);
                                } catch (RuntimeException err) {
                                    errors.add(line + " -> " + EditSession.message(err));
                                    reply = ToolLoop.errorJson(err);
                                }
                                // Outside the try, so a failure in the loop's own continuation
                                // cannot complete this call a second time.
                                r.complete(reply);
                            }

                            private String record(Map<String, Object> result) {
                                Image img = firstImage(result);
                                if (img != null) {
                                    lastImage = img; // NOPMD LateCallback - the tool loop runs one call at a time
                                }
                                if (Boolean.TRUE.equals(result.get("isError"))) {
                                    errors.add(line + " -> " + MCPHttpClient.textOf(result));
                                } else {
                                    applied.add(line);
                                }
                                // Images are not sent back to the model; the text says what happened.
                                return ("{\"isError\":" + Boolean.TRUE.equals(result.get("isError"))
                                        + ",\"text\":" + EditJson.quote(MCPHttpClient.textOf(result))
                                        + (img == null ? "" : ",\"image\":\"received\"") + "}");
                            }
                        }).except(new SuccessCallback<Throwable>() {
                            @Override
                            public void onSucess(Throwable t) {
                                errors.add(line + " -> " + EditSession.message(t));
                                r.complete(ToolLoop.errorJson(t));
                            }
                        });
                return r;
            }
        }).ready(new SuccessCallback<ChatResponse>() {
            @Override
            public void onSucess(ChatResponse resp) {
                out.complete(new EditResult(resp.getText(), applied, errors));
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                out.error(t);
            }
        });
    }

    /// The first image part of a tool result, decoded, or null.
    ///
    /// #### Parameters
    ///
    /// - `result`: an MCP tool result
    public static Image firstImage(Map<String, Object> result) {
        for (Map<?, ?> part : MCPHttpClient.parts(result, "image")) {
            Object data = part.get("data");
            if (data instanceof String) {
                try {
                    byte[] bytes = Base64.decode(((String) data).getBytes("UTF-8"));
                    if (bytes != null && bytes.length > 0) {
                        try {
                            return Image.createImage(bytes, 0, bytes.length);
                        } catch (RuntimeException notDecodable) {
                            // A format this platform cannot decode (SVG, for one): try the next part.
                            continue;
                        }
                    }
                } catch (java.io.UnsupportedEncodingException e) {
                    return null;
                }
            }
        }
        return null;
    }

    /// Adds the last CoDesign image to a session as a new layer filling the canvas, so it
    /// can be edited further on the device.
    ///
    /// #### Parameters
    ///
    /// - `session`: the session
    ///
    /// #### Returns
    ///
    /// the new layer's id
    public String importInto(EditSession session) {
        if (lastImage == null) {
            throw new IllegalStateException("CoDesign has not returned an image yet");
        }
        RasterNode n = new RasterNode(new Raster(0, 0, lastImage.getWidth(), lastImage.getHeight(),
                lastImage.getRGB()));
        n.setName("codesign");
        double sx = session.getDocument().getWidth() / lastImage.getWidth();
        double sy = session.getDocument().getHeight() / lastImage.getHeight();
        double s = Math.min(sx, sy);
        n.setTransform(com.codename1.art.Matrix.scale(s, s));
        session.addLayer(n);
        return n.getId();
    }
}
