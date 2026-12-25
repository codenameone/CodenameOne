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

import com.codename1.l10n.SimpleDateFormat;

import java.util.Date;

/// The words the storage pages use, kept apart so tests read them without a screen.
public final class StorageText {
    /// An account a person pays for, or the free one.
    public static final String USER = "user";
    /// A team's account.
    public static final String GROUP = "group";
    /// The organization's account.
    public static final String ORG = "org";

    /// Said wherever an edit could not reach a full account.
    public static final String KEPT = "Your changes are kept on this device and will sync when there is space.";
    /// The status of a live document whose account is full.
    public static final String NOT_SYNCING = "Not syncing: storage full";

    private StorageText() {
    }

    /// "12 MB of 100 MB used", or "12 MB used - no limit".
    ///
    /// #### Parameters
    ///
    /// - `used`: bytes held
    /// - `quota`: bytes allowed, -1 for no limit
    ///
    /// #### Returns
    ///
    /// the line
    public static String usage(long used, long quota) {
        if (quota < 0) {
            return AdminDashboard.bytes(used) + " used - unlimited";
        }
        return AdminDashboard.bytes(used) + " of " + AdminDashboard.bytes(quota) + " used";
    }

    /// What the refused write needed, against what is left: "This file is 1.5 KB, more than
    /// the 1000 bytes your plan holds in all." or "Saving this needs 2 MB more; 512 KB is
    /// left."
    ///
    /// #### Parameters
    ///
    /// - `used`: bytes held
    /// - `quota`: bytes allowed, -1 for no limit
    /// - `requested`: what the write would have added, 0 when not known
    ///
    /// #### Returns
    ///
    /// the line, or null when there is nothing to say
    public static String need(long used, long quota, long requested) {
        if (requested <= 0 || quota < 0) {
            return null;
        }
        if (requested > quota) {
            return "This file is " + AdminDashboard.bytes(requested) + ", more than the "
                    + AdminDashboard.bytes(quota) + " your plan holds in all.";
        }
        return "Saving this needs " + AdminDashboard.bytes(requested) + " more; "
                + AdminDashboard.bytes(Math.max(0, quota - used)) + " is left.";
    }

    /// Whether the refused write is larger than the whole plan, so freeing space cannot help.
    ///
    /// #### Parameters
    ///
    /// - `quota`: bytes allowed, -1 for no limit
    /// - `requested`: what the write would have added, 0 when not known
    ///
    /// #### Returns
    ///
    /// true when only more storage makes it fit
    public static boolean largerThanPlan(long quota, long requested) {
        return quota >= 0 && requested > quota;
    }

    /// Who pays: "Your free storage", "Your own plan", "Paid by Design team".
    ///
    /// #### Parameters
    ///
    /// - `kind`: `user`, `group` or `org`
    /// - `name`: the team's or organization's name
    /// - `plan`: the plan's label
    ///
    /// #### Returns
    ///
    /// the line
    public static String payer(String kind, String name, String plan) {
        if (GROUP.equals(kind)) {
            return "Paid by " + (empty(name) ? "your team" : name);
        }
        if (ORG.equals(kind)) {
            return "Paid by " + (empty(name) ? "your organization" : name);
        }
        return empty(plan) || "free".equalsIgnoreCase(plan) ? "Your free storage" : "Your own plan";
    }

    /// The plan and when it is paid until: "Plan: Team 50 GB, paid until Mar 1, 2027".
    ///
    /// #### Parameters
    ///
    /// - `plan`: the label, or null
    /// - `paidUntil`: milliseconds since the epoch, or 0 when there is no end date
    ///
    /// #### Returns
    ///
    /// the line, or null when there is nothing to say
    public static String plan(String plan, long paidUntil) {
        String label = empty(plan) ? null : "Plan: " + plan;
        if (paidUntil <= 0) {
            return label;
        }
        String until = "paid until " + new SimpleDateFormat("MMM d, yyyy").format(new Date(paidUntil));
        return label == null ? "Paid until " + until.substring(11) : label + ", " + until;
    }

    /// Whom to ask for more space when this person cannot get it.
    ///
    /// #### Parameters
    ///
    /// - `kind`: `user`, `group` or `org`
    ///
    /// #### Returns
    ///
    /// the sentence
    public static String askWho(String kind) {
        return GROUP.equals(kind) ? "Ask your team lead or administrator for more space."
                : "Ask your administrator for more space.";
    }

    private static boolean empty(String s) {
        return s == null || s.length() == 0;
    }
}
