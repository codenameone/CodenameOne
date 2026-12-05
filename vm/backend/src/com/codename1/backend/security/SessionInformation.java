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
package com.codename1.backend.security;

/// One signed-in session a [SessionRegistry] knows of, as Spring Security's
/// class of the same name describes it.
public final class SessionInformation {
    private final String principal;
    private final String sessionId;
    private final int maxInactiveSeconds;
    private long lastRequest;
    private boolean expired;

    SessionInformation(String principal, String sessionId, long lastRequest,
                       int maxInactiveSeconds) {
        this.principal = principal;
        this.sessionId = sessionId;
        this.lastRequest = lastRequest;
        this.maxInactiveSeconds = maxInactiveSeconds;
    }

    /// The name the user signed in as.
    public String getPrincipal() {
        return principal;
    }

    /// The session's id. Secret: never log it.
    public String getSessionId() {
        return sessionId;
    }

    /// When the session last served a request, in milliseconds since the epoch.
    public synchronized long getLastRequest() {
        return lastRequest;
    }

    public synchronized boolean isExpired() {
        return expired;
    }

    /// Marks the session expired: its next request is signed out.
    public synchronized void expireNow() {
        expired = true;
    }

    synchronized void refresh(long now) {
        lastRequest = now;
    }

    /// Whether the session timed out by now, which the registry cannot be told.
    synchronized boolean timedOut(long now) {
        return maxInactiveSeconds > 0 && now - lastRequest > maxInactiveSeconds * 1000L;
    }
}
