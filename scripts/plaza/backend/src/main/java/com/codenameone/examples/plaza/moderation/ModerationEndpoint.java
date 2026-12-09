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
package com.codenameone.examples.plaza.moderation;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.examples.plaza.api.ModerationActionDto;
import com.codenameone.examples.plaza.api.ModerationApiServer;
import com.codenameone.examples.plaza.api.ReportItemDto;
import java.util.List;

/// The moderation queue over HTTP. Only moderators and admins get past
/// `SecurityConfig`; the rules are [ReportQueue]'s.
@Component
public class ModerationEndpoint implements ModerationApiServer {
    private final ReportQueue queue;

    public ModerationEndpoint(ReportQueue queue) {
        this.queue = queue;
    }

    @Override
    public List<ReportItemDto> reports() throws Exception {
        return queue.queue();
    }

    @Override
    public ReportItemDto act(String kind, String id, ModerationActionDto body) throws Exception {
        return queue.act(Caller.name(), kind, id, body);
    }
}
