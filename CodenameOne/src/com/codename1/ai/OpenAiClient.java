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

import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;
import com.codename1.ui.Display;
import com.codename1.util.AsyncResource;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;

/// OpenAI-compatible chat / embeddings client. Drives Ollama,
/// llama.cpp, vLLM, Together, and any other endpoint that speaks the
/// `/v1/chat/completions` + `/v1/embeddings` shape.
class OpenAiClient extends LlmClient {
    private final String apiKey;
    // gpt-4o-mini shuts down on 2027-01-14 (OpenAI deprecations page,
    // issue #6409); gpt-6-luna is the replacement OpenAI recommends.
    static final String OPENAI_DEFAULT_MODEL = OpenAiProtocol.OPENAI_DEFAULT_MODEL;
    private String defaultModel = OPENAI_DEFAULT_MODEL;

    OpenAiClient(String apiKey, String baseUrl) {
        super(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey;
    }

    void setDefaultModel(String m) {
        this.defaultModel = m;
    }

    @Override
    public String getProvider() {
        return "openai";
    }

    @Override
    public AsyncResource<ChatResponse> chat(ChatRequest req) {
        final AsyncResource<ChatResponse> result = new AsyncResource<ChatResponse>();
        String reject = runSafetyFilter(req);
        if (reject != null) {
            result.error(new LlmException("Blocked by safety filter: " + reject,
                    400, "safety_filter", null, null, LlmException.ErrorType.INVALID_REQUEST));
            return result;
        }
        final byte[] body;
        try {
            body = OpenAiProtocol.chatBody(req, defaultModel, OpenAiProtocol.isOfficialOpenAi(getBaseUrl()), false);
        } catch (IOException ioe) {
            result.error(ioe);
            return result;
        }
        ConnectionRequest cr = new ConnectionRequest() {
            @Override
            protected void buildRequestBody(OutputStream os) throws IOException {
                os.write(body);
            }

            @Override
            protected void handleErrorResponseCode(int code, String message) {
                // Suppress framework's default dialog -- we'll deliver
                // an exception through the AsyncResource instead.
            }

            @Override
            protected void postResponse() {
                int code;
                try {
                    code = getResponseCode();
                } catch (Throwable t) {
                    code = 0;
                }
                final byte[] data = getResponseData();
                final LlmException httpErr = OpenAiProtocol.errorOrNull(code, data);
                if (httpErr != null) {
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            result.error(httpErr);
                        }
                    });
                    return;
                }
                try {
                    final ChatResponse cr2 = OpenAiProtocol.parseChat(data);
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            result.complete(cr2);
                        }
                    });
                } catch (IOException ex) {
                    failParse(result, ex, "Failed to parse response");
                } catch (RuntimeException ex) {
                    failParse(result, ex, "Failed to parse response");
                }
            }

            @Override
            protected void handleException(Exception errIn) {
                final Exception err = errIn;
                final int sc;
                try {
                    sc = getResponseCode();
                } catch (Throwable ignore) {
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            result.error(new LlmException(err.getMessage(), -1, null, null, err, LlmException.ErrorType.NETWORK));
                        }
                    });
                    return;
                }
                final String bodyText;
                try {
                    byte[] d = getResponseData();
                    bodyText = d == null ? "" : new String(d, "UTF-8");
                } catch (UnsupportedEncodingException ex) {
                    // UTF-8 is universally available; this branch is
                    // theoretical, but it satisfies the strict-catch
                    // static analyzer.
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            result.error(new LlmException(err.getMessage(), -1, null, null, err, LlmException.ErrorType.NETWORK));
                        }
                    });
                    return;
                }
                final LlmException mapped = OpenAiProtocol.error(sc, bodyText);
                Display.getInstance().callSerially(new Runnable() {
                    @Override
                    public void run() {
                        result.error(mapped);
                    }
                });
            }
        };
        configureRequest(cr, "/chat/completions");
        NetworkManager.getInstance().addToQueue(cr);
        return result;
    }

    @Override
    public AsyncResource<ChatResponse> chatStream(ChatRequest req, StreamingListener listener) {
        final AsyncResource<ChatResponse> result = new AsyncResource<ChatResponse>();
        String reject = runSafetyFilter(req);
        if (reject != null) {
            result.error(new LlmException("Blocked by safety filter: " + reject,
                    400, "safety_filter", null, null, LlmException.ErrorType.INVALID_REQUEST));
            return result;
        }
        final byte[] body;
        try {
            body = OpenAiProtocol.chatBody(req, defaultModel, OpenAiProtocol.isOfficialOpenAi(getBaseUrl()), true);
        } catch (IOException ioe) {
            result.error(ioe);
            return result;
        }
        final StreamingChatRequest scr = new StreamingChatRequest(
                OpenAiProtocol.resolve(getBaseUrl(), "/chat/completions"), body,
                listener == null ? new StreamingListener.Adapter() : listener,
                result,
                new OpenAiSseDecoder(req.getModel() != null ? req.getModel() : defaultModel)) {
            // Inherit body / SSE plumbing.
        };
        configureRequest(scr, null);
        scr.addRequestHeader("Accept", "text/event-stream");
        NetworkManager.getInstance().addToQueue(scr);
        // Bridge cancellation: when the caller cancels the AsyncResource
        // we kill the underlying socket so no further deltas arrive.
        // AsyncResource is Observable and fires `setChanged()` from
        // cancel(), complete(), and error(); we only act on cancellation.
        result.addObserver(new java.util.Observer() {
            @Override
            public void update(java.util.Observable o, Object arg) {
                if (result.isCancelled()) {
                    scr.kill();
                }
            }
        });
        return result;
    }

    @Override
    public AsyncResource<EmbeddingResponse> embed(EmbeddingRequest req) {
        final AsyncResource<EmbeddingResponse> result = new AsyncResource<EmbeddingResponse>();
        final byte[] body;
        try {
            body = OpenAiProtocol.embeddingBody(req);
        } catch (IOException ioe) {
            result.error(ioe);
            return result;
        }
        ConnectionRequest cr = new ConnectionRequest() {
            @Override
            protected void buildRequestBody(OutputStream os) throws IOException {
                os.write(body);
            }

            @Override
            protected void handleErrorResponseCode(int code, String message) {
            }

            @Override
            protected void postResponse() {
                int code;
                try {
                    code = getResponseCode();
                } catch (Throwable t) {
                    code = 0;
                }
                final byte[] data = getResponseData();
                final LlmException httpErr = OpenAiProtocol.errorOrNull(code, data);
                if (httpErr != null) {
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            result.error(httpErr);
                        }
                    });
                    return;
                }
                try {
                    final EmbeddingResponse er = OpenAiProtocol.parseEmbeddings(data);
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            result.complete(er);
                        }
                    });
                } catch (IOException ex) {
                    failParse(result, ex, "Failed to parse embedding response");
                } catch (RuntimeException ex) {
                    failParse(result, ex, "Failed to parse embedding response");
                }
            }

            @Override
            protected void handleException(Exception errIn) {
                final Exception err = errIn;
                Display.getInstance().callSerially(new Runnable() {
                    @Override
                    public void run() {
                        result.error(new LlmException(err.getMessage(), -1, null, null, err, LlmException.ErrorType.NETWORK));
                    }
                });
            }
        };
        configureRequest(cr, "/embeddings");
        NetworkManager.getInstance().addToQueue(cr);
        return result;
    }

    private void configureRequest(ConnectionRequest cr, String pathOrNull) {
        if (pathOrNull != null) {
            cr.setUrl(OpenAiProtocol.resolve(getBaseUrl(), pathOrNull));
        }
        cr.setPost(true);
        cr.setReadResponseForErrors(true);
        cr.setDuplicateSupported(true);
        cr.setContentType("application/json");
        cr.setTimeout(getHttpTimeoutMs());
        if (apiKey.length() > 0) {
            cr.addRequestHeader("Authorization", "Bearer " + apiKey);
        }
    }

    /// Shared error-fan-out for the post-response JSON parsers.
    /// Wraps `t` in an `LlmException` with the given message and
    /// completes the result on the EDT. Reused by the two catch
    /// blocks (IOException + RuntimeException) we need to keep
    /// the strict-catch static analyzer happy.
    private static void failParse(final AsyncResource<?> result,
                                  final Throwable t,
                                  final String message) {
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                ((AsyncResource) result).error(new LlmException(message, t));
            }
        });
    }
}
