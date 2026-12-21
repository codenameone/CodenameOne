/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */package com.codename1.launchpad;

/// The view names a server passes to `com.codename1.generated.mvc.Views.render`, with
/// the models each reads. Every model a view reads must be present; a present null
/// renders as empty text.
///
/// The generated class has a fixed name, `com.codename1.generated.mvc.Views`, so a
/// server that embeds this jar cannot also compile views of its own into that name.
public final class LaunchpadViews {
    /// The whole launch page. Reads `page`; `leaderboard` when
    /// `page.isLeaderboard()` and `board` when `page.isSuggestions()`.
    public static final String PAGE = "page";

    /// The waitlist form alone, for an iframe on another site. Reads `page`.
    public static final String EMBED = "embed";

    /// A sign-up's own page: place, referral link, rewards. Reads `page` and `joined`.
    public static final String STATUS = "status";

    /// The waitlist form fragment, returned to htmx after a rejected sign-up. Reads `page`.
    public static final String WAITLIST = "partials :: waitlist";

    /// The fragment that replaces the form after a sign-up. Reads `joined`.
    public static final String JOINED = "partials :: joined";

    /// The leaderboard fragment, which refreshes itself every minute. Reads `leaderboard`.
    public static final String LEADERBOARD = "partials :: leaderboard";

    /// The suggestions fragment, returned after a vote or a new idea. Reads `board`.
    public static final String SUGGESTIONS = "partials :: suggestions";

    /// The double opt-in mail. Reads `mail`.
    public static final String VERIFY_MAIL = "mail/verify";

    private LaunchpadViews() {}
}
