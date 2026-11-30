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
package com.codenameone.examples.lingo.learn;

import com.codename1.backend.annotations.Component;
import com.codenameone.examples.lingo.ai.ClaudeClient;
import com.codenameone.examples.lingo.api.TutorReplyDto;
import com.codenameone.examples.lingo.api.TutorRequestDto;
import com.codenameone.examples.lingo.api.TutorTurnDto;
import com.codenameone.examples.lingo.api.TutorPrompt;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The cloud tutor: a conversation partner for a phone that can run no
/// model of its own, and only for a learner who said yes to it in Settings.
///
/// The app tries the phone's own model first, then a downloaded one; this
/// is the last resort, and answers `available == false` when the server has
/// no key, so the app falls back to its scripted partner.
@Component
public class Tutor {
    static final int MAX_TURNS = 24;
    static final int MAX_TEXT = 600;

    private final ClaudeClient claude;

    public Tutor(ClaudeClient claude) {
        this.claude = claude;
    }

    public TutorReplyDto reply(TutorRequestDto request) {
        if (!claude.isLive() || request == null) {
            return new TutorReplyDto("", "", false);
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("max_tokens", Integer.valueOf(300));
        body.put("system", TutorPrompt.system(request.language(), request.level(),
                request.scenario()));
        List<Map<String, Object>> messages = new ArrayList<Map<String, Object>>();
        List<TutorTurnDto> turns = request.turns() == null ? new ArrayList<TutorTurnDto>()
                : request.turns();
        int from = Math.max(0, turns.size() - MAX_TURNS);
        for (int iter = from; iter < turns.size(); iter++) {
            TutorTurnDto turn = turns.get(iter);
            Map<String, Object> message = new LinkedHashMap<String, Object>();
            message.put("role", "assistant".equals(turn.role()) ? "assistant" : "user");
            String text = turn.text() == null ? "" : turn.text();
            message.put("content", text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text);
            messages.add(message);
        }
        if (messages.isEmpty()) {
            Map<String, Object> start = new LinkedHashMap<String, Object>();
            start.put("role", "user");
            start.put("content", TutorPrompt.OPENING);
            messages.add(start);
        }
        body.put("messages", messages);
        try {
            String text = ClaudeClient.text(claude.message(body)).trim();
            return split(text);
        } catch (IOException failed) {
            System.err.println("Cloud tutor: " + failed.getMessage());
            return new TutorReplyDto("", "", false);
        }
    }

    /// The model is asked to put a correction, when there is one, on a last
    /// line of its own that starts `FIX:`.
    static TutorReplyDto split(String text) {
        String[] parts = TutorPrompt.split(text);
        return new TutorReplyDto(parts[0], parts[1], true);
    }
}
