/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.lingo.ai;

import com.codename1.ai.ChatMessage;
import com.codename1.ai.ChatRequest;
import com.codename1.ai.LlmClient;
import com.codenameone.examples.lingo.api.TutorPrompt;
import com.codenameone.examples.lingo.api.TutorTurnDto;
import java.util.List;

/// A partner run by a language model on the device: the operating system's
/// own (Apple Intelligence, Gemini Nano) or the one the app downloaded and
/// runs with llama.cpp. Nothing the learner says leaves the phone.
final class LlmTutor implements TutorEngine {
    /// The turns sent: a small model's context is short, and the scenario
    /// needs only the last few.
    static final int RECENT = 12;

    private final LlmClient client;
    private final String kind;

    LlmTutor(LlmClient client, String kind) {
        this.client = client;
        this.kind = kind;
    }

    @Override
    public String kind() {
        return kind;
    }

    @Override
    public void reply(String languageTag, String level, String scenario,
            List<TutorTurnDto> turns, final Reply reply) {
        ChatRequest.Builder request = ChatRequest.builder()
                .addMessage(ChatMessage.system(TutorPrompt.system(languageTag, level, scenario)))
                .maxTokens(Integer.valueOf(160))
                .temperature(Float.valueOf(0.7f));
        if (turns.isEmpty()) {
            request.addMessage(ChatMessage.user(TutorPrompt.OPENING));
        }
        for (int iter = Math.max(0, turns.size() - RECENT); iter < turns.size(); iter++) {
            TutorTurnDto turn = turns.get(iter);
            request.addMessage("assistant".equals(turn.role()) ? ChatMessage.assistant(turn.text())
                    : ChatMessage.user(turn.text()));
        }
        client.chat(request.build()).ready(response -> {
            String[] parts = TutorPrompt.split(response.getText());
            if (parts[0].length() == 0) {
                reply.failed("The tutor had nothing to say. Try again.");
            } else {
                reply.said(parts[0], parts[1]);
            }
        }).except(error -> reply.failed("The tutor could not answer: " + error.getMessage()));
    }
}
