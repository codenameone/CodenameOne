/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
 */
package com.codenameone.office.server.account;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.PostConstruct;
import com.codename1.backend.annotations.Value;
import com.codenameone.office.server.documents.Documents;

import java.io.IOException;

/// The accounts a server starts with.
///
/// Two demonstration accounts with a published password, and one document the
/// first shares with the second as an editor, exist only when
/// `office.demo.accounts` is `true` (`OFFICE_DEMO_ACCOUNTS=true`) -- never
/// because of the profile alone, so a dev profile left on a public address does
/// not hand out an admin login -- and the server says so loudly at start-up.
/// Without the flag it gets nothing but the first admin, when
/// `office.admin.email` and `office.admin.password` are set. The admin, and
/// Alice in a demonstration, hold [Accounts#ADMIN], which is what may invite
/// people.
@Component
public class DemoAccounts {
    public static final String ALICE = "alice@office.example";
    public static final String BOB = "bob@office.example";
    public static final String PASSWORD = "office-demo";
    public static final String SAMPLE_TITLE = "Welcome";

    private final Accounts accounts;
    private final Documents documents;
    private final boolean demo;
    private final String adminEmail;
    private final String adminPassword;

    public DemoAccounts(Accounts accounts, Documents documents,
            @Value("${office.demo.accounts:false}") String demo,
            @Value("${office.admin.email:}") String adminEmail,
            @Value("${office.admin.password:}") String adminPassword) {
        this.accounts = accounts;
        this.documents = documents;
        this.demo = "true".equalsIgnoreCase(demo == null ? "" : demo.trim());
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @PostConstruct
    public void seed() throws IOException {
        if (!demo) {
            String admin = Accounts.email(adminEmail);
            if (admin.length() > 0 && adminPassword.length() >= Accounts.MIN_PASSWORD) {
                accounts.createAdmin(admin, adminPassword);
            }
            return;
        }
        warn();
        // A database that persists keeps what it was seeded with the first time.
        if (accounts.exists(ALICE)) {
            return;
        }
        accounts.createAdmin(ALICE, PASSWORD);
        accounts.create(BOB, PASSWORD);
        String id = documents.create(ALICE, SAMPLE_TITLE, "").id();
        documents.share(ALICE, id, BOB, Documents.EDITOR);
    }

    /// Whether the demonstration accounts are on.
    ///
    /// #### Returns
    ///
    /// true when `office.demo.accounts` is true
    public boolean isDemo() {
        return demo;
    }

    private static void warn() {
        String line = "**********************************************************************";
        System.err.println(line); //NOPMD SystemPrintln - a start-up warning an operator must see whatever logging is set up
        System.err.println("WARNING: office.demo.accounts is on. " + ALICE + " (an ADMIN) and " + BOB //NOPMD SystemPrintln - see above
                + " exist with the published password '" + PASSWORD + "'.");
        System.err.println("WARNING: anyone who can reach this server can sign in as them. Never set it " //NOPMD SystemPrintln - see above
                + "on a server others can reach.");
        System.err.println(line); //NOPMD SystemPrintln - see above
    }
}
