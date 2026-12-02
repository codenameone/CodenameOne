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
package com.codenameone.examples.lingo.net;

import com.codenameone.examples.lingo.api.AccountApi;
import com.codenameone.examples.lingo.api.AdminApi;
import com.codenameone.examples.lingo.api.CommunityApi;
import com.codenameone.examples.lingo.api.LearnApi;
import com.codenameone.examples.lingo.api.StudioApi;
import com.codename1.io.rest.RestClients;

/// The server, as the app calls it.
///
/// Each of these is an implementation the build generated from an interface in
/// the `shared` module. The server implements the other half of the same
/// interface, so a path or a field that changes on one side stops the other
/// from compiling.
public final class Api {
    private static AccountApi account;
    private static LearnApi learn;
    private static CommunityApi community;
    private static StudioApi studio;
    private static AdminApi admin;
    private static String base = "";

    private Api() {
    }

    static void connect(String baseUrl) {
        account = RestClients.create(AccountApi.class, baseUrl);
        learn = RestClients.create(LearnApi.class, baseUrl);
        community = RestClients.create(CommunityApi.class, baseUrl);
        studio = RestClients.create(StudioApi.class, baseUrl);
        admin = RestClients.create(AdminApi.class, baseUrl);
        base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    public static AccountApi account() {
        return account;
    }

    /// Courses, lessons, progress, badges, certificates and the tutor.
    public static LearnApi learn() {
        return learn;
    }

    /// Questions, live tutorials and paying creators.
    public static CommunityApi community() {
        return community;
    }

    /// A creator's courses, recordings and live sessions.
    public static StudioApi studio() {
        return studio;
    }

    public static AdminApi admin() {
        return admin;
    }

    /// `path` -- a recorded lesson's `/media/...` -- as an address a media
    /// player can open. One already absolute is left as it is.
    public static String absolute(String path) {
        if (path == null || path.length() == 0 || path.startsWith("http://")
                || path.startsWith("https://")) {
            return path;
        }
        return base + (path.startsWith("/") ? path : "/" + path);
    }
}
