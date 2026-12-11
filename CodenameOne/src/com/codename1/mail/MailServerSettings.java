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
package com.codename1.mail;

/// Where and how to reach a mail server: host, port, encryption, timeouts and
/// credentials. Used by `com.codename1.mail.store.ImapStore`,
/// `com.codename1.mail.store.Pop3Store` and `com.codename1.mail.smtp.SmtpConnection`.
///
/// Setters return this object, so settings read as one statement:
///
/// ```java
/// MailServerSettings imapSettings(String password) {
///     return new MailServerSettings("imap.example.com", new SocketConnector())
///             .setCredentials("me@example.com", password);
/// }
/// ```
@com.codename1.impl.SharedWithBackend
public final class MailServerSettings {
    /// How the connection is encrypted.
    public enum Security {
        /// TLS from the first byte (IMAP 993, POP3 995, SMTP 465).
        TLS,

        /// Plain at first, then upgraded with STARTTLS (IMAP 143, POP3 110, SMTP 587).
        /// Refused when the server does not offer it.
        STARTTLS,

        /// Not encrypted. Credentials are refused unless
        /// [MailServerSettings#setAllowInsecureAuth(boolean)] says otherwise.
        NONE
    }

    private final String host;
    private final StreamConnector connector;
    private Security security = Security.TLS;
    private int port;
    private int connectTimeout = 10000;
    private int readTimeout = 60000;
    private boolean allowInsecureAuth;
    private int maxMessageSize = 52428800;
    private String username;
    private String password;
    private String accessToken;
    private String authMechanism;

    /// Creates settings for `host`, encrypted with TLS on the protocol's
    /// standard port.
    ///
    /// #### Parameters
    ///
    /// - `host`: the server
    ///
    /// - `connector`: what opens the connection
    public MailServerSettings(String host, StreamConnector connector) {
        if (host == null || host.length() == 0 || connector == null) {
            throw new IllegalArgumentException("host and connector are required");
        }
        this.host = host;
        this.connector = connector;
    }

    /// The server.
    ///
    /// #### Returns
    ///
    /// the host name
    public String getHost() {
        return host;
    }

    /// What opens the connection.
    ///
    /// #### Returns
    ///
    /// the connector
    public StreamConnector getConnector() {
        return connector;
    }

    /// How the connection is encrypted.
    ///
    /// #### Returns
    ///
    /// the security mode
    public Security getSecurity() {
        return security;
    }

    /// Sets how the connection is encrypted.
    ///
    /// #### Parameters
    ///
    /// - `security`: the mode
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setSecurity(Security security) {
        this.security = security == null ? Security.TLS : security;
        return this;
    }

    /// The port set, or the protocol's standard one.
    ///
    /// #### Parameters
    ///
    /// - `tlsPort`: the protocol's standard port for [Security#TLS]
    ///
    /// - `plainPort`: its standard port otherwise
    ///
    /// #### Returns
    ///
    /// the port to connect to
    public int getPort(int tlsPort, int plainPort) {
        if (port > 0) {
            return port;
        }
        return security == Security.TLS ? tlsPort : plainPort;
    }

    /// Sets the port; 0 means the protocol's standard port.
    ///
    /// #### Parameters
    ///
    /// - `port`: the port
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setPort(int port) {
        this.port = port;
        return this;
    }

    /// How long to wait for the connection, in milliseconds.
    ///
    /// #### Returns
    ///
    /// the timeout
    public int getConnectTimeout() {
        return connectTimeout;
    }

    /// Sets the connect timeout.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the timeout
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setConnectTimeout(int millis) {
        this.connectTimeout = millis;
        return this;
    }

    /// How long to wait for a reply, in milliseconds; 0 waits forever.
    ///
    /// #### Returns
    ///
    /// the timeout
    public int getReadTimeout() {
        return readTimeout;
    }

    /// Sets the read timeout.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the timeout, 0 for none
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setReadTimeout(int millis) {
        this.readTimeout = millis;
        return this;
    }

    /// Whether credentials may go over an unencrypted connection.
    ///
    /// #### Returns
    ///
    /// true if allowed
    public boolean isAllowInsecureAuth() {
        return allowInsecureAuth;
    }

    /// Allows credentials over an unencrypted connection. Only for a server on
    /// a trusted network.
    ///
    /// #### Parameters
    ///
    /// - `allow`: true to allow
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setAllowInsecureAuth(boolean allow) {
        this.allowInsecureAuth = allow;
        return this;
    }

    /// The largest message or line accepted from the server, in bytes.
    ///
    /// #### Returns
    ///
    /// the limit
    public int getMaxMessageSize() {
        return maxMessageSize;
    }

    /// Sets the largest message accepted from the server.
    ///
    /// #### Parameters
    ///
    /// - `bytes`: the limit
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setMaxMessageSize(int bytes) {
        this.maxMessageSize = bytes;
        return this;
    }

    /// The user to sign in as.
    ///
    /// #### Returns
    ///
    /// the user, or null to not sign in
    public String getUsername() {
        return username;
    }

    /// The password.
    ///
    /// #### Returns
    ///
    /// the password, or null
    public String getPassword() {
        return password;
    }

    /// Signs in with a user name and password.
    ///
    /// #### Parameters
    ///
    /// - `username`: the user
    ///
    /// - `password`: the password
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setCredentials(String username, String password) {
        this.username = username;
        this.password = password;
        return this;
    }

    /// The OAuth access token, for XOAUTH2.
    ///
    /// #### Returns
    ///
    /// the token, or null
    public String getAccessToken() {
        return accessToken;
    }

    /// Signs in with XOAUTH2 (Gmail, Outlook) instead of a password. Get the
    /// token with `com.codename1.io.Oauth2`.
    ///
    /// #### Parameters
    ///
    /// - `username`: the user
    ///
    /// - `accessToken`: the token
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setAccessToken(String username, String accessToken) {
        this.username = username;
        this.accessToken = accessToken;
        return this;
    }

    /// The password mechanism: `login` or `plain`, or null for the protocol's default.
    ///
    /// #### Returns
    ///
    /// the mechanism
    public String getAuthMechanism() {
        return authMechanism;
    }

    /// Sets the password mechanism.
    ///
    /// #### Parameters
    ///
    /// - `mechanism`: `login`, `plain`, or null
    ///
    /// #### Returns
    ///
    /// this object
    public MailServerSettings setAuthMechanism(String mechanism) {
        this.authMechanism = mechanism;
        return this;
    }
}
