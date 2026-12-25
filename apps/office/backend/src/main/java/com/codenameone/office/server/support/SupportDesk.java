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
package com.codenameone.office.server.support;

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Bean;
import com.codename1.backend.annotations.Configuration;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.mail.MailSender;
import com.codename1.backend.messaging.support.MailAndPushNotifier;
import com.codename1.backend.messaging.support.SqlSupportStore;
import com.codename1.backend.messaging.support.SupportAgents;
import com.codename1.backend.messaging.support.SupportHandler;
import com.codename1.backend.messaging.support.SupportIdentity;
import com.codename1.backend.messaging.support.SupportService;
import com.codenameone.office.server.account.Accounts;

/// Builds the desk. Every signed-in account chats as itself (the security chain for
/// [#PREFIX] reads the same tokens as the rest of the API), every administrator is on the
/// team and may run it, and a reply that waits is mailed to the person who asked.
///
/// The assistant is off: the desk answers with people, and a server that wants a model in
/// front of them is a later setting, not a default that sends conversations to one.
@Configuration
public class SupportDesk {
    /// Where the desk is served; the app's chat and the inbox both talk to it here.
    public static final String PREFIX = "/support";

    /// The administrator role as the security context holds it.
    static final String ADMIN_AUTHORITY = "ROLE_" + Accounts.ADMIN;

    /// The desk itself: conversations in the server's database.
    ///
    /// #### Parameters
    ///
    /// - `db`: the server's database
    ///
    /// - `mail`: the server's mail, for the replies that wait
    ///
    /// - `team`: the name replies are signed with (`office.support.team`)
    ///
    /// - `alertTo`: an address told when a conversation waits for the team
    ///   (`office.support.alert-email`), or empty for none
    ///
    /// #### Returns
    ///
    /// the desk
    @Bean
    public SupportService supportService(DataSource db, MailSender mail,
            @Value("${office.support.team:Quantum Office Support}") String team,
            @Value("${office.support.alert-email:}") String alertTo) {
        MailAndPushNotifier notifier = new MailAndPushNotifier(mail, null, team);
        if (alertTo.trim().length() > 0) {
            notifier.addAgentEmail(alertTo.trim());
        }
        return new SupportService(new SqlSupportStore(db))
                .setTeamName(team)
                .setAssistantEnabled(false)
                .setNotifier(notifier);
    }

    /// The desk over HTTP, mounted by [SupportRoutes].
    ///
    /// #### Parameters
    ///
    /// - `desk`: the desk
    ///
    /// #### Returns
    ///
    /// the handler
    @Bean
    public SupportHandler supportHandler(SupportService desk) {
        return new SupportHandler(desk, PREFIX)
                .setIdentity(SupportIdentity.securityContext())
                .setAgents(SupportAgents.securityContext(ADMIN_AUTHORITY, ADMIN_AUTHORITY));
    }
}
