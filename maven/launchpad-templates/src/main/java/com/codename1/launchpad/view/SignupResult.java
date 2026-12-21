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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// What a sign-up sees after joining: queue position, referral link, share links
/// and reward progress. Share URLs are built by the server.
public final class SignupResult {
    private String slug;
    private String title;
    private int position;
    private int total;
    private int referrals;
    private String referralUrl;
    private boolean verified;
    private boolean betaInvited;
    private String message;
    private String shareX;
    private String shareLinkedIn;
    private String shareWhatsApp;
    private String shareEmail;
    private List<RewardTier> rewards = new ArrayList<RewardTier>();

    /// Returns the slug.
    public String getSlug() {
        return slug;
    }

    /// Sets the slug.
    public SignupResult setSlug(String value) {
        this.slug = value;
        return this;
    }

    /// Returns the title.
    public String getTitle() {
        return title;
    }

    /// Sets the title.
    public SignupResult setTitle(String value) {
        this.title = value;
        return this;
    }

    /// Returns the position.
    public int getPosition() {
        return position;
    }

    /// Sets the position.
    public SignupResult setPosition(int value) {
        this.position = value;
        return this;
    }

    /// Returns the total.
    public int getTotal() {
        return total;
    }

    /// Sets the total.
    public SignupResult setTotal(int value) {
        this.total = value;
        return this;
    }

    /// Returns the referrals.
    public int getReferrals() {
        return referrals;
    }

    /// Sets the referrals.
    public SignupResult setReferrals(int value) {
        this.referrals = value;
        return this;
    }

    /// Returns the referralUrl.
    public String getReferralUrl() {
        return referralUrl;
    }

    /// Sets the referralUrl.
    public SignupResult setReferralUrl(String value) {
        this.referralUrl = value;
        return this;
    }

    /// Returns the verified.
    public boolean isVerified() {
        return verified;
    }

    /// Sets the verified.
    public SignupResult setVerified(boolean value) {
        this.verified = value;
        return this;
    }

    /// Returns the betaInvited.
    public boolean isBetaInvited() {
        return betaInvited;
    }

    /// Sets the betaInvited.
    public SignupResult setBetaInvited(boolean value) {
        this.betaInvited = value;
        return this;
    }

    /// Returns the message.
    public String getMessage() {
        return message;
    }

    /// Sets the message.
    public SignupResult setMessage(String value) {
        this.message = value;
        return this;
    }

    /// Returns the shareX.
    public String getShareX() {
        return shareX;
    }

    /// Sets the shareX.
    public SignupResult setShareX(String value) {
        this.shareX = value;
        return this;
    }

    /// Returns the shareLinkedIn.
    public String getShareLinkedIn() {
        return shareLinkedIn;
    }

    /// Sets the shareLinkedIn.
    public SignupResult setShareLinkedIn(String value) {
        this.shareLinkedIn = value;
        return this;
    }

    /// Returns the shareWhatsApp.
    public String getShareWhatsApp() {
        return shareWhatsApp;
    }

    /// Sets the shareWhatsApp.
    public SignupResult setShareWhatsApp(String value) {
        this.shareWhatsApp = value;
        return this;
    }

    /// Returns the shareEmail.
    public String getShareEmail() {
        return shareEmail;
    }

    /// Sets the shareEmail.
    public SignupResult setShareEmail(String value) {
        this.shareEmail = value;
        return this;
    }

    /// Returns the rewards.
    public List<RewardTier> getRewards() {
        return Collections.unmodifiableList(rewards);
    }

    /// Replaces the rewards; null clears them.
    public SignupResult setRewards(List<RewardTier> value) {
        this.rewards = value == null ? new ArrayList<RewardTier>() : new ArrayList<RewardTier>(value);
        return this;
    }
}
