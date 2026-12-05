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

import com.codenameone.examples.lingo.api.TutorTurnDto;
import java.util.List;

/// A partner with no model at all: a short scripted exchange in the lesson's
/// language. It is what a device with no model, no download and no cloud
/// opt-in gets -- and the simulator, and the tests -- so a conversation
/// lesson always runs, if less freely.
final class ScriptedTutor implements TutorEngine {
    private static final String[] SPANISH = {
        "\u00a1Hola! Bienvenido. \u00bfQu\u00e9 te pongo hoy?",
        "Muy bien. \u00bfY para beber?",
        "Perfecto. \u00bfAlgo m\u00e1s?",
        "Ahora mismo te lo traigo. \u00bfEres de aqu\u00ed?",
        "\u00a1Qu\u00e9 bien! \u00bfTe gusta la ciudad?",
        "Me alegro. \u00a1Que aproveche!",
    };
    private static final String[] FRENCH = {
        "Bonjour ! Qu'est-ce que je vous sers ?",
        "Tr\u00e8s bien. Et avec \u00e7a ?",
        "Parfait. Vous \u00eates en vacances ?",
        "C'est super. Vous aimez Paris ?",
        "Moi aussi ! Vous avez visit\u00e9 le Louvre ?",
        "Bonne journ\u00e9e !",
    };
    private static final String[] ENGLISH = {
        "Hello! What can I get you today?",
        "Great choice. Anything to drink?",
        "Perfect. Are you visiting?",
        "Lovely. How do you like it here?",
        "Glad to hear it. Enjoy your day!",
    };

    @Override
    public String kind() {
        return Tutors.SCRIPTED;
    }

    @Override
    public void reply(String languageTag, String level, String scenario,
            List<TutorTurnDto> turns, Reply reply) {
        String[] lines = lines(languageTag);
        int said = 0;
        for (TutorTurnDto turn : turns) {
            if ("assistant".equals(turn.role())) {
                said++;
            }
        }
        reply.said(lines[Math.min(said, lines.length - 1)], "");
    }

    static String[] lines(String languageTag) {
        if (languageTag != null && languageTag.startsWith("es")) {
            return SPANISH;
        }
        if (languageTag != null && languageTag.startsWith("fr")) {
            return FRENCH;
        }
        return ENGLISH;
    }
}
