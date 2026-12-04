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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/// The signed-in sessions of each user, which
/// `sessionManagement().maximumSessions(n)` counts, as Spring Security's
/// `SessionRegistryImpl` does.
///
/// Like Spring's default, it is held in memory by one server: behind a load
/// balancer each instance counts the sessions it served. A session is
/// forgotten when it signs out, or once it has been idle for its timeout.
public final class SessionRegistry {
    private static final long EXPIRED_KEPT_MILLIS = 24L * 60 * 60 * 1000;
    private final Map<String, SessionInformation> byId = new HashMap<String, SessionInformation>();
    private final Map<String, List<SessionInformation>> byPrincipal =
            new HashMap<String, List<SessionInformation>>();

    /// Every session of `principal`, least recently used first, with the
    /// expired ones only when `includeExpiredSessions`.
    public synchronized List<SessionInformation> getAllSessions(String principal,
                                                                boolean includeExpiredSessions) {
        List<SessionInformation> out = new ArrayList<SessionInformation>();
        List<SessionInformation> all = byPrincipal.get(principal);
        if (all == null) {
            return out;
        }
        long now = System.currentTimeMillis();
        for (Iterator<SessionInformation> it = all.iterator(); it.hasNext();) {
            SessionInformation s = it.next();
            if (s.timedOut(now)) {
                it.remove();
                byId.remove(s.getSessionId());
            } else if (includeExpiredSessions || !s.isExpired()) {
                out.add(s);
            }
        }
        if (all.isEmpty()) {
            byPrincipal.remove(principal);
        }
        // Insertion sort by last request: a handful of sessions per user.
        for (int i = 1; i < out.size(); i++) {
            SessionInformation s = out.get(i);
            int j = i - 1;
            while (j >= 0 && out.get(j).getLastRequest() > s.getLastRequest()) {
                out.set(j + 1, out.get(j));
                j--;
            }
            out.set(j + 1, s);
        }
        return out;
    }

    /// The session with this id, or null when it is not registered.
    public synchronized SessionInformation getSessionInformation(String sessionId) {
        return sessionId == null ? null : byId.get(sessionId);
    }

    /// Records a sign-in of `principal` on the session `sessionId`, which
    /// times out after `maxInactiveSeconds` (0: never).
    public synchronized void registerNewSession(String sessionId, String principal,
                                                int maxInactiveSeconds) {
        if (sessionId == null || principal == null) {
            return;
        }
        removeSessionInformation(sessionId);
        sweep();
        SessionInformation s = new SessionInformation(principal, sessionId,
                System.currentTimeMillis(), maxInactiveSeconds);
        byId.put(sessionId, s);
        List<SessionInformation> list = byPrincipal.get(principal);
        if (list == null) {
            list = new ArrayList<SessionInformation>();
            byPrincipal.put(principal, list);
        }
        list.add(s);
    }

    /// Notes that the session served a request now.
    public synchronized void refreshLastRequest(String sessionId) {
        SessionInformation s = getSessionInformation(sessionId);
        if (s != null) {
            s.refresh(System.currentTimeMillis());
        }
    }

    /// Forgets every timed-out session, so a user who never signs in again
    /// leaves nothing behind. Called on each sign-in.
    private void sweep() {
        long now = System.currentTimeMillis();
        List<String> gone = null;
        for (SessionInformation s : byId.values()) {
            // An expired entry is kept so its holder is told on return; one
            // nobody has used for a day is let go, or sessions that never time
            // out would pile up forever.
            if (s.timedOut(now) || s.isExpired() && now - s.getLastRequest() > EXPIRED_KEPT_MILLIS) {
                if (gone == null) {
                    gone = new ArrayList<String>();
                }
                gone.add(s.getSessionId());
            }
        }
        if (gone != null) {
            for (String id : gone) {
                removeSessionInformation(id);
            }
        }
    }

    /// Forgets the session.
    public synchronized void removeSessionInformation(String sessionId) {
        SessionInformation s = sessionId == null ? null : byId.remove(sessionId);
        if (s == null) {
            return;
        }
        List<SessionInformation> list = byPrincipal.get(s.getPrincipal());
        if (list != null) {
            list.remove(s);
            if (list.isEmpty()) {
                byPrincipal.remove(s.getPrincipal());
            }
        }
    }
}
