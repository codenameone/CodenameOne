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
package com.codenameone.examples.lingo;

import java.util.Map;

/// A pronunciation lesson, start to reward: the learner says each phrase
/// (typed, since a test has no microphone), is scored word by word, and
/// lands on the reward screen with the XP on their account.
public class LessonTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        Actor learner = Actor.signIn(LEARNER);
        Object before = learner.get("/api/me/stats").get("xp");
        signIn(LEARNER, "LearnHome");
        until(() -> has("practice"), 20000, "the continue button");
        click("practice");
        waitForForm("PhraseLesson");
        shot("phrase");
        boolean first = true;
        for (int iter = 0; iter < 12 && !"Reward".equals(currentForm()); iter++) {
            until(() -> findByName("typed") != null || has("next"), 20000, "a phrase to say");
            if (findByName("typed") != null) {
                String phrase = text("phrase");
                // The first is said with a word missing, to see the scoring.
                type("typed", first ? phrase.substring(0, phrase.lastIndexOf(' ') + 1)
                        : phrase);
                click("check");
                until(() -> has("next"), 20000, "the verdict");
                if (first) {
                    shot("phrase-scored");
                    first = false;
                }
            }
            click("next");
            waitFor(800);
        }
        waitForForm("Reward");
        until(() -> findByName("xp-earned") != null, 20000, "the reward");
        shot("reward");
        Map<String, Object> after = learner.get("/api/me/stats");
        assertTrue(Double.parseDouble(String.valueOf(after.get("xp")))
                > Double.parseDouble(String.valueOf(before)), "the lesson earned XP");
        click("continue");
        waitFor(1000);
        signOut();
        return true;
    }

    private String currentForm() {
        return com.codename1.ui.Display.getInstance().getCurrent().getName();
    }
}
