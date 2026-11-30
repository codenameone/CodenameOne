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
package com.codenameone.examples.lingo.community;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.examples.lingo.api.CommentDraftDto;
import com.codenameone.examples.lingo.api.CommentDto;
import com.codenameone.examples.lingo.api.CommunityApiServer;
import com.codenameone.examples.lingo.api.LiveSessionDto;
import com.codenameone.examples.lingo.api.PurchaseDto;
import com.codenameone.examples.lingo.api.ReceiptDto;
import com.codenameone.examples.lingo.api.WalletDto;
import java.util.List;

/// [com.codenameone.examples.lingo.api.CommunityApi], served.
@Component
public class CommunityEndpoint implements CommunityApiServer {
    private final Community community;

    public CommunityEndpoint(Community community) {
        this.community = community;
    }

    @Override
    public List<CommentDto> comments(String id) throws Exception {
        return community.comments(id);
    }

    @Override
    public CommentDto comment(String id, CommentDraftDto draft) throws Exception {
        return community.comment(Caller.name(), id, draft);
    }

    @Override
    public List<LiveSessionDto> sessions() throws Exception {
        return community.sessions(Caller.name());
    }

    @Override
    public LiveSessionDto join(String id) throws Exception {
        return community.join(Caller.name(), id);
    }

    @Override
    public ReceiptDto purchase(PurchaseDto purchase) throws Exception {
        return community.purchase(Caller.name(), purchase);
    }

    @Override
    public WalletDto wallet() throws Exception {
        return community.wallet(Caller.name());
    }
}
