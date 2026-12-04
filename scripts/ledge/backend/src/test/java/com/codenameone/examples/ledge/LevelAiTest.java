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
package com.codenameone.examples.ledge;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.ledge.account.Accounts;
import java.util.Map;
import com.codenameone.examples.ledge.ai.LevelAi;
import com.codenameone.examples.ledge.api.GeneratedDto;
import com.codenameone.examples.ledge.levels.LevelGenerator;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Levels on request: with no model configured the generator answers, and
/// whatever comes back has been finished by the solver.
@BackendTest
class LevelAiTest {
    @Autowired
    private LevelAi ai;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    /// The route the editor's Ask AI button calls: a player gets a level, a
    /// stranger gets nothing, and a description past the limit is refused.
    @Test
    void theRouteAnswersPlayersOnly() throws Exception {
        String who = Api.player(accounts, "designer");
        Map level = Api.json(mvc, Api.as(Api.body(post("/api/levels/generate"),
                "{\"prompt\":\"a short meadow\",\"seed\":3}"), who));
        assertNotNull(LevelGenerator.check((String) level.get("sketch"), 20_000_000L));
        assertEquals(401, Api.statusOf(mvc, Api.body(post("/api/levels/generate"),
                "{\"prompt\":\"a short meadow\",\"seed\":3}")));
        StringBuilder longWords = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            longWords.append("spikes and ");
        }
        assertEquals(400, Api.statusOf(mvc, Api.as(Api.body(post("/api/levels/generate"),
                "{\"prompt\":\"" + longWords + "\",\"seed\":3}"), who)));
    }

    @Test
    void everyAnswerCanBeFinished() {
        String[] asks = {"", "a long cave full of spikes", "SKY WITH JUMPS", "enemies in a factory"};
        for (int i = 0; i < asks.length; i++) {
            GeneratedDto level = ai.generate(asks[i], i);
            assertEquals("pieces", level.source());
            assertNotNull(LevelGenerator.check(level.sketch(), 20_000_000L), asks[i]);
        }
    }

    @Test
    void theWordsPickTheWorld() {
        assertTrue(ai.generate("a dark crystal cave", 1).sketch().contains("\"cavern\""));
        assertTrue(ai.generate("A LAVA FORGE", 1).sketch().contains("\"forge\""));
    }

    @Test
    void aModelReplyLosesItsFence() {
        assertEquals("{\"a\":1}\n---\n...\n",
                LevelAi.sketchOf("Here you go:\n```\n{\"a\":1}\n---\n...\n```"));
    }
}
