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
package com.codenameone.examples.plaza.net;

import com.codename1.io.rest.RestClients;
import com.codenameone.examples.plaza.api.AccountApi;
import com.codenameone.examples.plaza.api.AdminApi;
import com.codenameone.examples.plaza.api.FeedApi;
import com.codenameone.examples.plaza.api.ModerationApi;
import com.codenameone.examples.plaza.api.NetworkAdminApi;
import com.codenameone.examples.plaza.api.NetworkApi;
import com.codenameone.examples.plaza.api.PostApi;
import com.codenameone.examples.plaza.api.SocialApi;

/// The server, as the app calls it.
///
/// Each of these is an implementation the build generated from an interface in
/// the `shared` module. The server implements the other half of the same
/// interface, so a path or a field that changes on one side stops the other
/// from compiling.
public final class Api {
    private static AccountApi account;
    private static AdminApi admin;
    private static FeedApi feed;
    private static PostApi post;
    private static SocialApi social;
    private static NetworkApi network;
    private static NetworkAdminApi networkAdmin;
    private static ModerationApi moderation;

    private Api() {
    }

    static void connect(String baseUrl) {
        account = RestClients.create(AccountApi.class, baseUrl);
        admin = RestClients.create(AdminApi.class, baseUrl);
        feed = RestClients.create(FeedApi.class, baseUrl);
        post = RestClients.create(PostApi.class, baseUrl);
        social = RestClients.create(SocialApi.class, baseUrl);
        network = RestClients.create(NetworkApi.class, baseUrl);
        networkAdmin = RestClients.create(NetworkAdminApi.class, baseUrl);
        moderation = RestClients.create(ModerationApi.class, baseUrl);
    }

    public static AccountApi account() {
        return account;
    }

    public static AdminApi admin() {
        return admin;
    }

    public static FeedApi feed() {
        return feed;
    }

    public static PostApi post() {
        return post;
    }

    public static SocialApi social() {
        return social;
    }

    public static NetworkApi network() {
        return network;
    }

    public static NetworkAdminApi networkAdmin() {
        return networkAdmin;
    }

    public static ModerationApi moderation() {
        return moderation;
    }
}
