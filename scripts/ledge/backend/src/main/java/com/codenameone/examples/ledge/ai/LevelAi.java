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
package com.codenameone.examples.ledge.ai;

import com.codename1.backend.Json;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.Web;
import com.codename1.backend.WebClient;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Value;
import com.codename1.gaming.platformer.InputLog;
import com.codenameone.examples.ledge.levels.LevelGenerator;
import com.codenameone.examples.ledge.api.GeneratedDto;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Levels from a description. A language model draws the level as a sketch
/// -- the same text format the shipped levels are written in -- and the
/// engine's `com.codename1.gaming.platformer.Solver` has to finish it before the player sees it. A model's level that
/// does not parse, or that the solver cannot finish, is replaced by one the
/// [LevelGenerator] builds from the same words, and the note says so.
///
/// The provider is configured as in the other samples, and the key never
/// reaches the app:
///
/// ```properties
/// # openai, anthropic, gemini, or url
/// ledge.ai.provider=openai
/// ledge.ai.key=...
/// ledge.ai.model=gpt-6-luna
/// # for "url": any OpenAI-compatible server
/// ledge.ai.url=http://localhost:11434/v1
/// ```
///
/// With no provider every level comes from the generator, which is what
/// development and the tests use.
@Component
public class LevelAi {
    static final int MAX_PROMPT = 300;
    static final long SOLVER_BUDGET = 20_000_000L;
    static final String SYSTEM = "You design levels for a 2D platformer. Reply with a level "
            + "sketch and nothing else. First line: a JSON object {\"name\": short title, "
            + "\"theme\": one of meadow, cavern, foundry, sky, forge, \"par\": seconds, "
            + "\"tuning\": {\"maxJumps\": 2}, \"abilities\": [\"move\", \"jump\", \"crouch\", "
            + "\"dash\", \"walljump\", \"ladder\"]}. Then a line '---'. Then exactly 16 rows of "
            + "equal length, 60 to 140 characters. Tiles: '.' air, '#' ground, '=' ledge you "
            + "can jump up through, '/' and '\\\\' slopes, 'H' ladder, '^' spikes, '~' water. "
            + "Things (each stands on the cell below it): S start (exactly one, left), X goal "
            + "(exactly one, right), C checkpoint, o coin, * gem, h heart, k key, D door, s "
            + "spring, e slime, w beetle, B brute, T turret, F frog, V bat. The bottom two rows "
            + "are mostly ground. A jump rises 3 rows (5 with the double jump) and crosses 4 "
            + "columns. Every gap must be crossable.";

    @Value("${ledge.ai.provider:}")
    private String provider;
    @Value("${ledge.ai.key:}")
    private String key;
    @Value("${ledge.ai.model:}")
    private String model;
    @Value("${ledge.ai.url:}")
    private String url;

    /// Makes a level the solver can finish.
    ///
    /// #### Parameters
    ///
    /// - `prompt`: what the player asked for
    /// - `seed`: varies the generator's answer
    ///
    /// #### Returns
    ///
    /// the level
    ///
    /// #### Throws
    ///
    /// - `ResponseStatusException`: 400 for an over-long description, 503 when
    ///   nothing finishable could be made
    public GeneratedDto generate(String prompt, long seed) {
        String words = prompt == null ? "" : prompt.trim();
        if (words.length() > MAX_PROMPT) {
            throw new ResponseStatusException(400, "Describe the level in " + MAX_PROMPT + " characters or fewer");
        }
        String note = null;
        if (base() != null) {
            String reply;
            try {
                reply = ask(words);
            } catch (IOException e) {
                reply = null;
            }
            String sketch = sketchOf(reply);
            InputLog run = sketch == null ? null : LevelGenerator.check(sketch, SOLVER_BUDGET);
            if (run != null) {
                return new GeneratedDto(sketch, "ai", null);
            }
            note = reply == null ? "The level designer is unavailable, so here is one built from your words"
                    : "The drawn level could not be finished, so here is one built from the same words";
        }
        String sketch = LevelGenerator.solvable(words, seed, SOLVER_BUDGET);
        if (sketch == null) {
            throw new ResponseStatusException(503, "No finishable level came out of that; try other words");
        }
        return new GeneratedDto(sketch, "pieces", note);
    }

    /// The sketch in a model's reply: from the first `{` on, without a
    /// Markdown fence around it; null when there is none.
    public static String sketchOf(String reply) {
        if (reply == null) {
            return null;
        }
        int start = reply.indexOf('{');
        if (start < 0 || reply.indexOf("\n---\n", start) < 0) {
            return null;
        }
        String s = reply.substring(start);
        int fence = s.indexOf("```");
        return fence >= 0 ? s.substring(0, fence) : s;
    }

    /// A model writing a whole level takes longer than Web's 30 second read
    /// timeout, especially one running on a CPU; two minutes, then the
    /// pieces-built fallback.
    private static final WebClient MODEL_CLIENT = new WebClient()
            .setReadTimeoutMillis(120000)
            .setRequestTimeoutMillis(150000);

    private String ask(String words) throws IOException {
        List<Map<String, Object>> messages = new ArrayList<Map<String, Object>>();
        messages.add(message("system", SYSTEM));
        messages.add(message("user", words.length() == 0 ? "Surprise me." : words));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("model", modelName());
        out.put("messages", messages);
        // OpenAI's current models reject max_tokens; the compatible
        // endpoints the other providers expose still expect it.
        String b = base();
        boolean openAi = (b != null && b.regionMatches(true, 0, "https://api.openai.com/", 0, 23))
                || modelName().regionMatches(true, 0, "gpt-6", 0, 5);
        out.put(openAi ? "max_completion_tokens" : "max_tokens", 4000);
        List<String> headers = new ArrayList<String>();
        headers.add("Authorization: Bearer " + key);
        headers.add("Content-Type: application/json");
        Web.Result answer = MODEL_CLIENT.request("POST", base() + "/chat/completions", headers,
                Json.write(out).getBytes("UTF-8"));
        if (answer.getStatus() < 200 || answer.getStatus() >= 300) {
            return null;
        }
        Object choices = Json.parseObject(answer.getBodyAsString()).get("choices");
        if (!(choices instanceof List) || ((List<?>) choices).isEmpty()) {
            return null;
        }
        Object first = ((List<?>) choices).get(0);
        Object msg = first instanceof Map ? ((Map<?, ?>) first).get("message") : null;
        Object content = msg instanceof Map ? ((Map<?, ?>) msg).get("content") : null;
        return content instanceof String ? (String) content : null;
    }

    private static Map<String, Object> message(String role, String content) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("role", role);
        m.put("content", content);
        return m;
    }

    /// The provider's OpenAI-compatible base, or null when none is set.
    String base() {
        String p = provider == null ? "" : provider.trim();
        if ("openai".equalsIgnoreCase(p)) {
            return "https://api.openai.com/v1";
        }
        if ("anthropic".equalsIgnoreCase(p)) {
            return "https://api.anthropic.com/v1";
        }
        if ("gemini".equalsIgnoreCase(p)) {
            return "https://generativelanguage.googleapis.com/v1beta/openai";
        }
        if ("url".equalsIgnoreCase(p) && url != null && url.trim().length() > 0) {
            return url.trim();
        }
        return null;
    }

    private String modelName() {
        if (model != null && model.trim().length() > 0) {
            return model.trim();
        }
        String p = provider == null ? "" : provider.trim();
        if ("anthropic".equalsIgnoreCase(p)) {
            return "claude-haiku-5-5";
        }
        if ("gemini".equalsIgnoreCase(p)) {
            return "gemini-3.5-flash-lite";
        }
        // gpt-4o-mini shuts down on 2027-01-14 (issue #6409).
        return "gpt-6-luna";
    }
}
