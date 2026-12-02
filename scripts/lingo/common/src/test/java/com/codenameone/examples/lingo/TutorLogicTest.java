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

import com.codename1.testing.AbstractTest;
import com.codenameone.examples.lingo.ai.Tutors;
import com.codenameone.examples.lingo.speech.PronunciationScorer;

/// The two decisions the tutor makes with no server and no device: which
/// engine answers, and how close what was heard is to what was meant.
public class TutorLogicTest extends AbstractTest {
    @Override
    public boolean runTest() throws Exception {
        // The phone's own model first, then a downloaded one, then the cloud
        // only if the learner allowed it, and the scripted partner last.
        assertEqual(Tutors.SYSTEM, Tutors.choose(true, true, true, true));
        assertEqual(Tutors.LOCAL, Tutors.choose(false, true, true, true));
        assertEqual(Tutors.CLOUD, Tutors.choose(false, true, false, true));
        assertEqual(Tutors.CLOUD, Tutors.choose(false, false, true, true),
                "a model on disk is no use where it cannot run");
        assertEqual(Tutors.SCRIPTED, Tutors.choose(false, true, false, false),
                "nothing is sent to the cloud without the opt-in");

        // Case, accents and punctuation are not pronunciation.
        PronunciationScorer.Result exact = PronunciationScorer.score("Hola, \u00bfqu\u00e9 tal?",
                "hola que tal");
        assertTrue(exact.score >= PronunciationScorer.GOOD, "same words: " + exact.score);
        assertEqual(3, exact.words.size());

        // A missing word costs, and is the one marked.
        PronunciationScorer.Result missing = PronunciationScorer.score("Quiero un caf\u00e9 con leche",
                "quiero un cafe con");
        assertTrue(missing.score < exact.score, "a missing word scores lower");
        assertFalse(missing.words.get(missing.words.size() - 1).good(), "the last word was not said");
        assertTrue(missing.words.get(0).good(), "the first word was said");

        // Nothing heard is nothing scored.
        assertEqual(0, PronunciationScorer.score("Bonjour", "").score);

        // An alternative the recognizer offered can rescue a near miss.
        PronunciationScorer.Result alt = PronunciationScorer.score("La cuenta, por favor",
                "la cuesta por favor", new String[] {"la cuenta por favor"}, 0.6f);
        assertTrue(alt.score >= PronunciationScorer.GOOD, "the alternative counts: " + alt.score);
        return true;
    }

    @Override
    public boolean shouldExecuteOnEDT() {
        return false;
    }
}
