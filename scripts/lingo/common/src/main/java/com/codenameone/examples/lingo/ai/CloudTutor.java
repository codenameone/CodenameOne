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

import com.codename1.appkit.Net;
import com.codenameone.examples.lingo.api.TutorRequestDto;
import com.codenameone.examples.lingo.api.TutorTurnDto;
import com.codenameone.examples.lingo.net.Api;
import java.util.ArrayList;
import java.util.List;

/// A partner run by a cloud model, through the Lingo server. Only for a
/// learner who turned it on in Settings: what they say is sent to the
/// server and on to the model's provider.
final class CloudTutor implements TutorEngine {
    @Override
    public String kind() {
        return Tutors.CLOUD;
    }

    @Override
    public void reply(String languageTag, String level, String scenario,
            List<TutorTurnDto> turns, final Reply reply) {
        Api.learn().tutor(new TutorRequestDto(languageTag, level, scenario,
                new ArrayList<TutorTurnDto>(turns)), Net.to(answer -> {
                    if (!answer.available()) {
                        // The server has no model configured: the scripted
                        // partner keeps the lesson going.
                        Tutors.cloudUnavailable();
                        new ScriptedTutor().reply(languageTag, level, scenario, turns, reply);
                    } else {
                        reply.said(answer.text(), answer.correction());
                    }
                }, (status, message) -> reply.failed(message)));
    }
}
