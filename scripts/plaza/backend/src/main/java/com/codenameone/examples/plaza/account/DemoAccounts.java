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
package com.codenameone.examples.plaza.account;

import com.codename1.backend.Config;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.PostConstruct;
import com.codename1.backend.annotations.Transactional;
import com.codename1.backend.annotations.Value;
import com.codenameone.examples.plaza.Days;
import com.codenameone.examples.plaza.domain.Profile;
import com.codenameone.examples.plaza.repository.ProfileRepository;

import java.io.IOException;
import java.time.Instant;

/// The accounts a server starts with.
///
/// On a development profile, enough of each kind that every screen of the app
/// has something to show straight after a checkout: members, a moderator, an
/// admin and an account the moderators have flagged.
///
/// Anywhere else, at most one: the admin named by `plaza.admin.email` and
/// `plaza.admin.password` (or the same two names in the environment, in upper
/// case with `_` for each `.`), because a new deployment needs somebody able to
/// grant the first roles. It is created once; changing the setting later does
/// not change the password of an account that exists.
@Component
public class DemoAccounts {
    public static final String MEMBER = "member@plaza.example";
    public static final String SECOND_MEMBER = "member2@plaza.example";
    public static final String MODERATOR = "moderator@plaza.example";
    public static final String ADMIN = "admin@plaza.example";

    /// A member the moderators have flagged.
    public static final String FLAGGED_MEMBER = "member3@plaza.example";

    /// The password of every demo account. Not a secret: these accounts exist
    /// only where the profile says the server is not a real one.
    public static final String PASSWORD = "plaza-demo";

    private final Accounts accounts;
    private final Moderation moderation;
    private final ProfileRepository profiles;
    private final Config config;
    private final String adminEmail;
    private final String adminPassword;

    public DemoAccounts(Accounts accounts, Moderation moderation, ProfileRepository profiles,
            Config config, @Value("${plaza.admin.email:}") String adminEmail,
            @Value("${plaza.admin.password:}") String adminPassword) {
        this.accounts = accounts;
        this.moderation = moderation;
        this.profiles = profiles;
        this.config = config;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    /// Runs once, when the server starts. Not a transaction itself: each
    /// account is made by a transactional method -- [Accounts]' or one of this
    /// class's own -- so a server stopped half way through start-up is left
    /// with whole accounts, and the next start adds the ones that are missing.
    @PostConstruct
    public void seed() throws IOException {
        if (!config.isDevelopmentProfile()) {
            if (adminEmail.length() > 0 && adminPassword.length() >= 8) {
                add(Accounts.email(adminEmail), adminPassword, "Administrator", "+10000000",
                        false, true, 0);
            }
            return;
        }
        add(MEMBER, PASSWORD, "Morgan Member", "+15550100", false, false, 0);
        add(SECOND_MEMBER, PASSWORD, "Robin Member", "+15550106", false, false, 11);
        add(MODERATOR, PASSWORD, "Mika Moderator", "+15550101", true, false, 20);
        add(ADMIN, PASSWORD, "Alex Admin", "+15550103", false, true, 30);
        boolean flag = !accounts.exists(FLAGGED_MEMBER);
        add(FLAGGED_MEMBER, PASSWORD, "Rae Member", "+15550107", false, false, 6);
        if (flag) {
            flag(FLAGGED_MEMBER, "Three reported posts in one week", 3);
        }
    }

    /// Marks an account as one the moderators flagged some days ago, with the
    /// event that says who did and why.
    @Transactional(rollbackFor = IOException.class)
    void flag(String username, String why, int daysAgo) throws IOException {
        Profile profile = profiles.findById(username);
        profile.setFlagged(true);
        profile.setFlagReason(why);
        moderation.record(username, MODERATOR, Moderation.FLAG, why,
                Instant.now().minusMillis(daysAgo * Days.MILLIS));
    }

    private void add(String username, String password, String name, String phone,
            boolean moderator, boolean admin, int daysAgo) throws IOException {
        if (accounts.exists(username)) {
            return;
        }
        try {
            accounts.create(username, password, name, phone, true, moderator, admin,
                    Instant.now().minusMillis(daysAgo * Days.MILLIS));
        } catch (IOException | RuntimeException failed) {
            // Two servers started together against a new database both find
            // no admin and both make one; the second insert fails on the name.
            // create() is one transaction, so the loser left nothing behind,
            // and the account the other server made is the one wanted. Any
            // other failure leaves no account, and is the start-up's to report.
            if (!accounts.exists(username)) {
                throw failed;
            }
        }
    }
}
