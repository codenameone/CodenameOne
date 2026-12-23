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
package com.codenameone.office.server;

import com.codename1.ui.CN;
import com.codenameone.office.api.DeleteAccountDto;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.e2ee.DeviceIdentity;

/// Leaving a server: signing out of it, and deleting the account for good. Both are in
/// Settings, Accounts, and both are commands, so a person finds them where the
/// account is shown and by searching.
public final class AccountUi {
    private static Runnable afterLeaving;

    private AccountUi() {
    }

    /// What the application does once the person is signed out, such as going back to
    /// the files on this device.
    ///
    /// #### Parameters
    ///
    /// - `r`: run on the EDT after a sign-out or a deletion
    public static void setAfterLeaving(Runnable r) {
        afterLeaving = r;
    }

    private static String server() {
        String name = OfficeServer.name();
        return name == null ? "your server" : name;
    }

    private static void left() {
        OfficeServer.signOut();
        if (afterLeaving != null) {
            afterLeaving.run();
        }
    }

    /// Signs out of the server after asking. The documents stay on the server.
    public static void signOut() {
        if (!OfficeServer.isSignedIn()) {
            Ask.tell("Sign out", "You are not signed in to a server.");
            return;
        }
        if (Ask.confirm("Sign out of " + server() + "?",
                "Your documents stay on the server. Sign in again to open them.", "Sign out")) {
            left();
        }
    }

    /// What the person is told before an account is deleted.
    ///
    /// #### Parameters
    ///
    /// - `user`: the account
    /// - `server`: the server's name
    ///
    /// #### Returns
    ///
    /// the warning
    static String warning(String user, String server) {
        return "This deletes " + user + " on " + server + " for good: every document you own there, "
                + "also for the people you shared them with, your encryption keys, API keys and group "
                + "memberships. Files on this device and in your own Google Drive or OneDrive stay. "
                + "This cannot be undone.";
    }

    /// What a refusal to delete means, in words for the person.
    ///
    /// #### Parameters
    ///
    /// - `code`: the HTTP status, 0 when the server was not reached
    ///
    /// #### Returns
    ///
    /// the message
    static String refusal(int code) {
        if (code == 0) {
            return "The server could not be reached. Your account was not deleted; try again when you are online.";
        }
        if (code == 400) {
            return "The address you typed is not this account's. Your account was not deleted.";
        }
        if (code == 403) {
            return "That is not the account's password. Your account was not deleted.";
        }
        if (code == 409) {
            return "This server cannot delete the account now: it is under a legal hold, or you are its only "
                    + "administrator. Make somebody else an administrator, or ask yours.";
        }
        return "The server answered " + code + ". Your account was not deleted.";
    }

    /// After the server deleted `user`: signed out, the device's keys for the account
    /// forgotten, and the person told.
    static void deleted(final String user) {
        final String from = server();
        // the private keys go first: nothing that rebuilds the screens afterwards can leave
        // them on the device by failing
        CN.invokeAndBlock(() -> DeviceIdentity.forget(user));
        left();
        Ask.tell("Account deleted", user + " and everything it owned on " + from + " are gone.");
    }

    /// Deletes the signed-in account after the person confirmed twice: once by reading
    /// what goes, once by typing their own address.
    public static void deleteAccount() {
        if (!OfficeServer.isSignedIn()) {
            Ask.tell("Delete account", "Sign in to the server whose account you want to delete.");
            return;
        }
        final String user = OfficeServer.user();
        if (!Ask.confirm("Delete your account?", warning(user, server()), "Continue")) {
            return;
        }
        String typed = Ask.value("Delete your account", "Type " + user + " to confirm.", "E-mail", "",
                "Delete account");
        if (typed == null) {
            return;
        }
        if (!typed.trim().equalsIgnoreCase(user)) {
            Ask.tell("Delete account", "That is not this account's address. Nothing was deleted.");
            return;
        }
        String password = Ask.password("Your password", "Password");
        if (password == null && !Ask.confirm("No password?", "An account that signs in through your "
                + "organization has no password here. Delete " + user + " without one?", "Delete account")) {
            return;
        }
        OfficeServer.account().delete(new DeleteAccountDto(user, password == null ? "" : password), resp -> {
            final int code = resp == null ? 0 : resp.getResponseCode();
            CN.callSerially(() -> {
                if (code >= 200 && code < 300) {
                    deleted(user);
                } else {
                    Ask.tell("Account not deleted", refusal(code));
                }
            });
        });
    }
}
