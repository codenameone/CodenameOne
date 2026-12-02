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
package com.codenameone.examples.lingo.admin;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.examples.lingo.account.Accounts;
import com.codenameone.examples.lingo.api.AccountChangeDto;
import com.codenameone.examples.lingo.api.AdminApiServer;
import com.codenameone.examples.lingo.api.UserDto;
import java.util.List;

/// [com.codenameone.examples.lingo.api.AdminApi], served. The security
/// configuration lets only admins reach it; [Accounts#change] keeps an admin
/// from locking everyone out.
@Component
public class AdminEndpoint implements AdminApiServer {
    private final Accounts accounts;

    public AdminEndpoint(Accounts accounts) {
        this.accounts = accounts;
    }

    @Override
    public List<UserDto> accounts() throws Exception {
        return accounts.all();
    }

    @Override
    public UserDto changeAccount(AccountChangeDto change) throws Exception {
        accounts.change(Caller.name(), change);
        return accounts.describe(change.username());
    }
}
