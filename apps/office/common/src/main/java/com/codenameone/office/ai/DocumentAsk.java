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
package com.codenameone.office.ai;

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatRequest;
import com.codename1.ai.ChatResponse;
import com.codename1.ai.EmbeddingRequest;
import com.codename1.ai.EmbeddingResponse;
import com.codename1.ai.LlmClient;
import com.codename1.io.Preferences;
import com.codename1.search.SearchHit;
import com.codename1.util.AsyncResource;
import com.codenameone.office.search.LocalSearch;

import java.util.ArrayList;
import java.util.List;

/// Connects [LocalSearch] to the model chosen in [AiSettings], for "Ask your
/// documents". The operating system's model and a downloaded one run on the device
/// and are the local model; an endpoint is treated as cloud, used only when
/// `office.ai.searchCloud` allows it (organization policy may set it) and never for
/// a passage of a confidential (password protected or end-to-end encrypted) file.
public final class DocumentAsk {
    /// The preference that lets an endpoint model answer from the person's files.
    public static final String CLOUD_PREF = "office.ai.searchCloud";
    private static final int EMBED_TIMEOUT = 5000;

    private DocumentAsk() {
    }

    /// True when a model of `kind` runs on the device.
    ///
    /// #### Parameters
    ///
    /// - `kind`: an [AiSettings#getKind()] value
    ///
    /// #### Returns
    ///
    /// true for the system and downloaded models
    public static boolean isLocal(String kind) {
        return AiSettings.SYSTEM.equals(kind) || AiSettings.DOWNLOADED.equals(kind);
    }

    /// Hands the chosen model and its embeddings to [LocalSearch]. Call again after
    /// the AI settings change.
    public static void install() {
        LlmClient client = AiSettings.client();
        if (client == null) {
            LocalSearch.get().setModels(null, null, false);
            LocalSearch.get().setEmbedder(null);
            return;
        }
        boolean local = isLocal(AiSettings.getKind());
        LocalSearch.Model m = model(client);
        LocalSearch.get().setModels(local ? m : null, local ? null : m,
                Preferences.get(CLOUD_PREF, false));
        // a cloud endpoint would see every passage while indexing; only a local one embeds
        LocalSearch.get().setEmbedder(local ? embedder(client) : null);
    }

    /// Asks `question` of the person's files, with the model [#install] chose.
    ///
    /// #### Parameters
    ///
    /// - `question`: the question
    /// - `answer`: receives the answer and the passages it was given
    public static void ask(String question, LocalSearch.Answer answer) {
        install();
        LocalSearch.get().ask(question, answer);
    }

    /// The answer followed by the files it came from, for a chat bubble.
    ///
    /// #### Parameters
    ///
    /// - `text`: the answer
    /// - `passages`: the passages it was given
    ///
    /// #### Returns
    ///
    /// the text
    public static String withSources(String text, List<SearchHit> passages) {
        StringBuilder sb = new StringBuilder(text == null ? "" : text);
        for (int i = 0; passages != null && i < passages.size(); i++) {
            SearchHit h = passages.get(i);
            sb.append(i == 0 ? "\n\nSources:" : "").append("\n[").append(i + 1).append("] ").append(h.getTitle());
            if (h.getLocation().length() > 0) {
                sb.append(" (").append(h.getLocation()).append(')');
            }
        }
        return sb.toString();
    }

    private static LocalSearch.Model model(final LlmClient client) {
        return (prompt, answer) -> {
            List<ChatMessage> msgs = new ArrayList<ChatMessage>();
            msgs.add(ChatMessage.user(prompt));
            AsyncResource<ChatResponse> r = client.chat(ChatRequest.builder().messages(msgs).build());
            r.ready(resp -> answer.done(resp.getText(), null));
            r.except(err -> answer.done("The model failed: " + err.getMessage(), null));
        };
    }

    private static LocalSearch.Embedder embedder(final LlmClient client) {
        return text -> {
            try {
                EmbeddingResponse resp = client.embed(EmbeddingRequest.of(null, text)).get(EMBED_TIMEOUT);
                return resp == null || resp.getData().isEmpty() ? new float[0] : resp.getData().get(0).getVector();
            } catch (InterruptedException ex) {
                return new float[0];
            } catch (RuntimeException ex) { //NOPMD AvoidCatchingGenericException - a model without embeddings leaves search keyword only
                return new float[0];
            }
        };
    }
}
