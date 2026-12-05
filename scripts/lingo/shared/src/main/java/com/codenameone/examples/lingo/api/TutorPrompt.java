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
package com.codenameone.examples.lingo.api;

/// What the tutor is told, and how its answer is read, wherever it runs: the
/// phone's own model, one the app downloaded, or the cloud model the server
/// calls. One prompt, so a learner gets the same partner from each.
public final class TutorPrompt {
    /// The marker of the correction line.
    public static final String FIX = "FIX:";

    private TutorPrompt() {
    }

    /// The system prompt for a conversation in `languageTag` at CEFR
    /// `level`, playing out `scenario`.
    public static String system(String languageTag, String level, String scenario) {
        String language = Languages.name(languageTag);
        return "You are a friendly " + language + " conversation partner for a learner at CEFR "
                + "level " + (level == null || level.length() == 0 ? "A1" : level) + ". "
                + "Role-play this scenario: "
                + (scenario == null || scenario.length() == 0 ? "small talk" : scenario)
                + ". Reply only in " + language + ", in one or two short sentences the learner "
                + "can say back, and end with a question that keeps the conversation going. "
                + "If the learner's last message had a mistake, add a final line starting "
                + "with " + FIX + " giving the corrected sentence and a five-word reason in "
                + "English. Never discuss anything unrelated to practising the language.";
    }

    /// What a model is sent to open the conversation, before the learner
    /// has said anything.
    public static final String OPENING = "(The learner is ready. Open the conversation.)";

    /// The reply and the correction (empty for none) a model's `text` holds.
    public static String[] split(String text) {
        String all = text == null ? "" : text.trim();
        int at = all.lastIndexOf(FIX);
        if (at < 0) {
            return new String[] {all, ""};
        }
        return new String[] {all.substring(0, at).trim(), all.substring(at + FIX.length()).trim()};
    }
}
