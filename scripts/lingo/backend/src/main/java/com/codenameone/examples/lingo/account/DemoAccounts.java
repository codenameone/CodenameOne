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
package com.codenameone.examples.lingo.account;

import com.codename1.backend.Config;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.PostConstruct;
import com.codename1.backend.annotations.Value;

import java.io.IOException;

/// The accounts a server starts with.
///
/// On a development profile: a course creator, two learners and an admin.
///
/// Anywhere else, at most one: the admin named by `lingo.admin.email` and
/// `lingo.admin.password` (or the same two names in the environment, in
/// upper case with `_` for each `.`), because a new deployment needs somebody
/// able to grant the first roles. It is created once; changing the setting
/// later does not change the password of an account that exists.
@Component
public class DemoAccounts {
    public static final String CREATOR = "creator@lingo.example";
    public static final String LEARNER = "learner@lingo.example";
    public static final String SECOND_LEARNER = "learner2@lingo.example";
    public static final String ADMIN = "admin@lingo.example";
    /// The password of every demo account. Not a secret: these accounts exist
    /// only where the profile says the server is not a real one.
    public static final String PASSWORD = "lingo-demo";

    private final Accounts accounts;
    private final Config config;
    private final String adminEmail;
    private final String adminPassword;

    public DemoAccounts(Accounts accounts, Config config,
            @Value("${lingo.admin.email:}") String adminEmail,
            @Value("${lingo.admin.password:}") String adminPassword) {
        this.accounts = accounts;
        this.config = config;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    /// Runs once, when the server starts. Each account is made by a
    /// transactional method, so a server stopped half way through start-up
    /// is left with whole accounts and the next start adds the missing ones.
    @PostConstruct
    public void seed() throws IOException {
        if (!config.isDevelopmentProfile()) {
            if (adminEmail.length() > 0 && adminPassword.length() >= 8
                    && !accounts.exists(Accounts.email(adminEmail))) {
                accounts.create(Accounts.email(adminEmail), adminPassword, "Administrator", "",
                        false, true, true, System.currentTimeMillis());
            }
            return;
        }
        boolean first = !accounts.exists(CREATOR);
        long now = System.currentTimeMillis();
        if (first) {
            accounts.create(CREATOR, PASSWORD, "Lucia Moreno", "+15550200", false, true, false,
                    now);
        }
        if (!accounts.exists(ADMIN)) {
            accounts.create(ADMIN, PASSWORD, "Alex Admin", "+15550203", false, true, true, now);
        }
        if (!accounts.exists(LEARNER)) {
            accounts.create(LEARNER, PASSWORD, "Dana Okafor", "+15550201", true, false, false,
                    now);
        }
        if (!accounts.exists(SECOND_LEARNER)) {
            accounts.create(SECOND_LEARNER, PASSWORD, "Sam Whitaker", "+15550202", true, false,
                    false, now);
        }
    }
}
