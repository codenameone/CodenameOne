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
 */
package com.codename1.backend.mail;

import com.codename1.mail.MailException;
import com.codename1.mail.MailReceiver;
import com.codename1.mail.MailServerSettings;
import com.codename1.backend.Config;
import com.codename1.mail.store.ImapStore;
import com.codename1.mail.store.Pop3Store;
import java.io.IOException;

/// Opens the [MailReceiver] a configuration names.
///
/// | Setting | Default | |
/// |---|---|---|
/// | `cn1.mail.store.protocol` | | `imap` or `pop3` |
/// | `cn1.mail.store.host` | | the mail server |
/// | `cn1.mail.store.port` | 993 or 995; 143 or 110 when not `tls` | |
/// | `cn1.mail.store.username`, `cn1.mail.store.password` | | credentials |
/// | `cn1.mail.store.accessToken` | | IMAP only: an OAuth 2 access token, sent with `AUTHENTICATE XOAUTH2` instead of the password |
/// | `cn1.mail.store.auth` | `login` | IMAP only: `login`, or `plain` for `AUTHENTICATE PLAIN` |
/// | `cn1.mail.store.security` | `tls` | `tls` from the first byte, `starttls`, or `none` |
/// | `cn1.mail.store.allowInsecureAuth` | false | send credentials over a connection that is not encrypted |
/// | `cn1.mail.store.caFile` | | a certificate file to trust instead of the system's |
/// | `cn1.mail.store.connectTimeout` | 10000 | milliseconds |
/// | `cn1.mail.store.readTimeout` | 60000 | milliseconds |
/// | `cn1.mail.store.maxMessageSize` | 52428800 | bytes; a larger message ends the fetch |
///
/// As with SMTP, credentials are never sent in the clear unless
/// `allowInsecureAuth` says so.
public final class MailReceivers {
    private MailReceivers() {
    }

    /// Opens and signs in to the mailbox `config` names; the caller closes it.
    public static MailReceiver fromConfig(Config config) throws IOException {
        String protocol = config.get("cn1.mail.store.protocol");
        if ("imap".equalsIgnoreCase(protocol)) {
            return ImapStore.open(settings(config, "login"));
        }
        if ("pop3".equalsIgnoreCase(protocol)) {
            return Pop3Store.open(settings(config, null));
        }
        throw new MailException("cn1.mail.store.protocol=" + protocol
                + " is not a protocol this client has; it has imap and pop3");
    }

    /// The `cn1.mail.store.*` settings, read and checked.
    static MailServerSettings settings(Config config, String defaultAuth) throws IOException {
        String host = config.get("cn1.mail.store.host");
        if (host == null || host.length() == 0) {
            throw new MailException("cn1.mail.store.host is not set");
        }
        String s = config.get("cn1.mail.store.security", "tls");
        MailServerSettings.Security security;
        if ("tls".equalsIgnoreCase(s)) {
            security = MailServerSettings.Security.TLS;
        } else if ("starttls".equalsIgnoreCase(s)) {
            security = MailServerSettings.Security.STARTTLS;
        } else if ("none".equalsIgnoreCase(s)) {
            security = MailServerSettings.Security.NONE;
        } else {
            throw new MailException("cn1.mail.store.security=" + s + " is not one of tls, "
                    + "starttls and none");
        }
        MailServerSettings out = new MailServerSettings(host,
                new TcpConnector(config.get("cn1.mail.store.caFile")))
                .setSecurity(security)
                .setPort(config.getInt("cn1.mail.store.port", 0))
                .setConnectTimeout(config.getInt("cn1.mail.store.connectTimeout", 10000))
                .setReadTimeout(config.getInt("cn1.mail.store.readTimeout", 60000))
                .setAllowInsecureAuth(config.getBoolean("cn1.mail.store.allowInsecureAuth", false))
                .setMaxMessageSize(config.getInt("cn1.mail.store.maxMessageSize", 52428800))
                .setAuthMechanism(config.get("cn1.mail.store.auth", defaultAuth));
        String user = config.get("cn1.mail.store.username");
        String token = config.get("cn1.mail.store.accessToken");
        out.setCredentials(user, config.get("cn1.mail.store.password", ""));
        if (token != null) {
            out.setAccessToken(user, token);
        }
        return out;
    }
}
