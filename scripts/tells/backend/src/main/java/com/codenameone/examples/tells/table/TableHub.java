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
package com.codenameone.examples.tells.table;

import com.codename1.backend.WebSocketSession;
import com.codename1.backend.annotations.Component;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The open table sockets, by account. The director says what to send to
/// whom; this finds the connections. A player may have the game open on two
/// devices, and both see the table.
@Component
public class TableHub {
    private final Map<String, List<WebSocketSession>> byUser =
            new HashMap<String, List<WebSocketSession>>();

    synchronized void add(String username, WebSocketSession session) {
        List<WebSocketSession> open = byUser.get(username);
        if (open == null) {
            open = new ArrayList<WebSocketSession>();
            byUser.put(username, open);
        }
        open.add(session);
    }

    /// Removes a connection; answers true when it was the account's last.
    synchronized boolean remove(String username, WebSocketSession session) {
        List<WebSocketSession> open = byUser.get(username);
        if (open == null) {
            return true;
        }
        open.remove(session);
        if (open.isEmpty()) {
            byUser.remove(username);
            return true;
        }
        return false;
    }

    /// True while the account has a table socket open.
    public synchronized boolean isOnline(String username) {
        return byUser.containsKey(username);
    }

    /// Closes every table socket of an account, for a suspension.
    public void drop(String username) {
        List<WebSocketSession> open;
        synchronized (this) {
            open = byUser.remove(username);
        }
        for (int iter = 0; open != null && iter < open.size(); iter++) {
            open.get(iter).close(4403, "suspended");
        }
    }

    /// Sends a frame to every connection of an account. Never called while
    /// the director holds its lock: a slow socket must not stall the tables.
    public void send(String username, String text) {
        List<WebSocketSession> to;
        synchronized (this) {
            List<WebSocketSession> open = byUser.get(username);
            to = open == null ? null : new ArrayList<WebSocketSession>(open);
        }
        for (int iter = 0; to != null && iter < to.size(); iter++) {
            try {
                to.get(iter).sendText(text);
            } catch (Exception gone) {
                // The close callback cleans up; nothing to do here.
            }
        }
    }
}
