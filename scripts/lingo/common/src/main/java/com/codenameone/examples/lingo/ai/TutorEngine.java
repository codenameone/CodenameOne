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

/// A conversation partner: something that answers the learner's last turn.
/// [Tutors] picks which one a device uses.
public interface TutorEngine {
    /// What answered.
    interface Reply {
        /// The partner's next line, and a correction of the learner's last
        /// one (empty when there was nothing to correct).
        void said(String text, String correction);

        /// No answer came; `why` is for the learner.
        void failed(String why);
    }

    /// Which engine this is: one of the `Tutors` constants.
    String kind();

    /// Answers the conversation so far, on the EDT. An empty `turns` asks
    /// the partner to open.
    void reply(String languageTag, String level, String scenario, List<TutorTurnDto> turns,
            Reply reply);
}
