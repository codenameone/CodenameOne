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
package com.codenameone.examples.tells.domain;

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;
import java.time.Instant;

/// A player's game data beyond the sign-in record: wallet, bests per mode, card backs and moderation state.
@Entity
public class Profile {
    @Id(autoIncrement = false)
    @Column(nullable = false, type = "VARCHAR(190)")
    private String username = "";

    @Column(nullable = false, type = "VARCHAR(40)")
    private String displayName = "";

    @Column(nullable = false)
    private int coins;

    @Column(nullable = false)
    private int rebuys;

    @Column(nullable = false)
    private long bestSolo;

    @Column(nullable = false)
    private long bestTrainer;

    @Column(nullable = false)
    private long bestDaily;

    @Column(nullable = false)
    private long bestRoyale;

    @Column(nullable = false)
    private int runs;

    @Column(nullable = false, type = "VARCHAR(40)")
    private String cardBack = "";

    @Column(nullable = false, type = "VARCHAR(1000)")
    private String owned = "";

    @Column(nullable = false)
    private boolean flagged;

    @Column(nullable = false)
    private Instant suspendedUntil = Instant.EPOCH;

    @Column(nullable = false)
    private boolean banned;

    @Column(nullable = false)
    private Instant createdAt = Instant.EPOCH;

    @Column(nullable = false)
    private Instant lastSeen = Instant.EPOCH;

    public Profile() {
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public int getCoins() {
        return coins;
    }

    public void setCoins(int coins) {
        this.coins = coins;
    }

    public int getRebuys() {
        return rebuys;
    }

    public void setRebuys(int rebuys) {
        this.rebuys = rebuys;
    }

    public long getBestSolo() {
        return bestSolo;
    }

    public void setBestSolo(long bestSolo) {
        this.bestSolo = bestSolo;
    }

    public long getBestTrainer() {
        return bestTrainer;
    }

    public void setBestTrainer(long bestTrainer) {
        this.bestTrainer = bestTrainer;
    }

    public long getBestRoyale() {
        return bestRoyale;
    }

    public void setBestRoyale(long bestRoyale) {
        this.bestRoyale = bestRoyale;
    }

    public long getBestDaily() {
        return bestDaily;
    }

    public void setBestDaily(long bestDaily) {
        this.bestDaily = bestDaily;
    }

    public int getRuns() {
        return runs;
    }

    public void setRuns(int runs) {
        this.runs = runs;
    }

    public String getCardBack() {
        return cardBack;
    }

    public void setCardBack(String cardBack) {
        this.cardBack = cardBack;
    }

    public String getOwned() {
        return owned;
    }

    public void setOwned(String owned) {
        this.owned = owned;
    }

    public boolean isFlagged() {
        return flagged;
    }

    public void setFlagged(boolean flagged) {
        this.flagged = flagged;
    }

    public Instant getSuspendedUntil() {
        return suspendedUntil;
    }

    public void setSuspendedUntil(Instant suspendedUntil) {
        this.suspendedUntil = suspendedUntil;
    }

    public boolean isBanned() {
        return banned;
    }

    public void setBanned(boolean banned) {
        this.banned = banned;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(Instant lastSeen) {
        this.lastSeen = lastSeen;
    }
}
