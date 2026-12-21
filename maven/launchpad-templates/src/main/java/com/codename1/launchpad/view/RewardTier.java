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
package com.codename1.launchpad.view;

/// A referral milestone: reaching `referrals` verified sign-ups unlocks the reward.
public final class RewardTier {
    private int referrals;
    private String title;
    private String description;
    private boolean reached;

    /// Returns the referrals.
    public int getReferrals() {
        return referrals;
    }

    /// Sets the referrals.
    public RewardTier setReferrals(int value) {
        this.referrals = value;
        return this;
    }

    /// Returns the title.
    public String getTitle() {
        return title;
    }

    /// Sets the title.
    public RewardTier setTitle(String value) {
        this.title = value;
        return this;
    }

    /// Returns the description.
    public String getDescription() {
        return description;
    }

    /// Sets the description.
    public RewardTier setDescription(String value) {
        this.description = value;
        return this;
    }

    /// Returns the reached.
    public boolean isReached() {
        return reached;
    }

    /// Sets the reached.
    public RewardTier setReached(boolean value) {
        this.reached = value;
        return this;
    }
}
