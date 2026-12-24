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
package com.codenameone.office.server.quota;

import java.net.UnknownHostException;

/// A connect step that failed, as the person is told: a stable `code`, what went
/// wrong and what to do next. Never carries a credential or a stack trace to the
/// client; [#classify] reads a provider's error codes, not its prose.
final class ConnectFailure extends Exception {
    private static final long serialVersionUID = 1L;
    final String step;
    final String code;
    final String hint;

    ConnectFailure(String step, String code, String message, String hint) {
        super(message);
        this.step = step;
        this.code = code;
        this.hint = hint;
    }

    /// The guided failure for `failed` at `step`.
    ///
    /// #### Parameters
    ///
    /// - `step`: `token`, `bucket`, `probe` or `move`
    /// - `failed`: what the provider or the network threw
    /// - `provider`: the provider id, for its own advice
    /// - `pastedAccount`: whether the person typed the R2 account id
    static ConnectFailure classify(String step, Throwable failed, String provider, boolean pastedAccount) {
        StringBuilder all = new StringBuilder();
        for (Throwable t = failed; t != null; t = t.getCause()) {
            // The native server's class library has UnknownHostException and no other
            // java.net failure type: a refused, unroutable or timed-out connection is a
            // plain IOException there, told apart by its message.
            if (t instanceof UnknownHostException || unreachable(t.getMessage())) {
                return new ConnectFailure(step, "unreachable", "The storage service could not be reached.",
                        "Check the endpoint and region, and that this server can reach the internet, then try again.");
            }
            all.append(' ').append(t.getMessage());
        }
        String m = all.toString();
        boolean r2 = StorageProviders.R2.equals(provider);
        if (has(m, "NotEntitled", "10042", "enable R2", "not enabled")) {
            return new ConnectFailure(step, "r2-not-enabled", "R2 is not enabled on this Cloudflare account.",
                    "Open R2 Object Storage in the Cloudflare dashboard and enable it; Cloudflare asks for a "
                            + "payment method first, and usage within the free tier is not charged.");
        }
        if (has(m, "InvalidAccessKeyId", "SignatureDoesNotMatch", "InvalidToken", "AuthenticationFailed",
                "Unauthorized", "invalid_grant", "InvalidSecurity")) {
            if (r2 && pastedAccount) {
                return new ConnectFailure(step, "wrong-account-id", "Cloudflare did not accept the token for that "
                        + "account.", "Check the account ID: it is the one in the dashboard URL of the account "
                        + "that owns the token.");
            }
            return new ConnectFailure(step, "bad-credentials", "The storage service did not accept the key.",
                    "Copy the access key and secret again; a key that was deleted or rotated no longer works.");
        }
        if (has(m, "AccessDenied", "AuthorizationPermissionMismatch", "AuthorizationFailure", "Forbidden",
                " 403")) {
            return new ConnectFailure(step, "missing-permission", "The key is valid but may not do this.",
                    r2 ? "Create the token again with R2 storage edit permission (the token link fills it in)."
                            : "Give the key read, write, list and delete access to buckets, or name a bucket it "
                            + "may use.");
        }
        if (has(m, "BucketAlreadyExists", "ContainerAlreadyExists", " 409")) {
            return new ConnectFailure(step, "bucket-taken", "That bucket name is taken by somebody else.",
                    "Bucket names are global: leave the bucket empty to get a fresh name, or choose another.");
        }
        if (has(m, "AuthorizationHeaderMalformed", "PermanentRedirect", "IllegalLocationConstraint",
                "InvalidLocationConstraint", "InvalidRegion", " 301")) {
            return new ConnectFailure(step, "region-mismatch", "The bucket is in another region than the one given.",
                    "Enter the region the bucket was created in, or leave the bucket empty to create a new one.");
        }
        if (has(m, "NoSuchBucket")) {
            return new ConnectFailure(step, "bucket-missing", "The bucket does not exist and could not be created.",
                    "Create the bucket in the provider's console, or give the key permission to create buckets.");
        }
        return new ConnectFailure(step, "failed", "The storage service refused: " + shorten(m.trim()),
                "Check the details and try again.");
    }

    /// Whether `message` is a connection that never reached the service: refused,
    /// unroutable or timed out, as the JVM and the native runtime word it.
    private static boolean unreachable(String message) {
        return message != null && has(message, "Connection refused", "connection refused", "No route to host",
                "timed out", "Timed out", "Network is unreachable", "Connection reset");
    }

    private static boolean has(String text, String... any) {
        for (String a : any) {
            if (text.contains(a)) {
                return true;
            }
        }
        return false;
    }

    private static String shorten(String s) {
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
