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

import com.codename1.backend.annotations.Component;
import com.codenameone.examples.ledge.api.GenerateDto;
import com.codenameone.examples.ledge.api.GeneratedDto;
import com.codenameone.examples.ledge.api.LevelsApiServer;

/// `LevelsApi` on the server.
@Component
public class LevelsEndpoint implements LevelsApiServer {
    private final LevelAi ai;

    public LevelsEndpoint(LevelAi ai) {
        this.ai = ai;
    }

    @Override
    public GeneratedDto generate(GenerateDto request) throws Exception {
        return ai.generate(request == null ? null : request.prompt(), request == null ? 0 : request.seed());
    }
}
