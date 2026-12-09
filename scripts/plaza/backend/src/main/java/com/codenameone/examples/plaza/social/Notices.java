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
package com.codenameone.examples.plaza.social;

import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.plaza.Ids;
import com.codenameone.examples.plaza.domain.Notification;
import com.codenameone.examples.plaza.domain.Preference;
import com.codenameone.examples.plaza.live.LiveHub;
import com.codenameone.examples.plaza.repository.NotificationRepository;
import com.codenameone.examples.plaza.repository.PreferenceRepository;
import com.codenameone.examples.plaza.repository.ProfileRepository;

import java.io.IOException;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Writes the notices a member sees: reactions, replies, mentions, follows.
/// Kinds are `reaction`, `reply`, `mention`, `follow`, `request` (a follow
/// waiting to be accepted) and `moderation`; a member who turned
/// that kind off in their settings gets none.
@Component
public class Notices {
    private final NotificationRepository notifications;
    private final PreferenceRepository preferences;
    private final LiveHub live;
    private final ProfileRepository profiles;

    public Notices(NotificationRepository notifications, PreferenceRepository preferences,
            LiveHub live, ProfileRepository profiles) {
        this.profiles = profiles;
        this.notifications = notifications;
        this.preferences = preferences;
        this.live = live;
    }

    /// Tells `username` that `actor` did something. Nothing for oneself.
    @Transactional
    public void add(String username, String kind, String actor, String postId, String text)
            throws IOException {
        if (username == null || username.length() == 0 || username.equals(actor)) {
            return;
        }
        Preference wanted = preferences.findById(username);
        if (wanted != null && !wants(wanted, kind)) {
            return;
        }
        Notification row = new Notification();
        row.setId(Ids.next());
        row.setUsername(username);
        row.setKind(kind);
        row.setActor(actor == null ? "" : actor);
        row.setPostId(postId == null ? "" : postId);
        String body = text == null ? "" : text;
        row.setBody(body.length() > 280 ? body.substring(0, 280) : body);
        row.setCreatedAt(Instant.now());
        notifications.insert(row);
        Map<String, Object> frame = new HashMap<String, Object>();
        frame.put("type", "notification");
        frame.put("kind", kind);
        frame.put("actor", row.getActor());
        frame.put("postId", row.getPostId());
        frame.put("body", row.getBody());
        // The name the app shows in the moment it arrives, so a live notice
        // needs no second request to say who it is from.
        String shown = row.getActor();
        if (shown.length() > 0) {
            List<Object[]> named = profiles.displayNames(Collections.singletonList(shown));
            if (!named.isEmpty() && named.get(0)[1] != null) {
                shown = String.valueOf(named.get(0)[1]);
            }
        }
        frame.put("actorName", shown);
        live.toUser(username, frame);
    }

    private static boolean wants(Preference p, String kind) {
        if ("reaction".equals(kind)) {
            return p.isNotifyReactions();
        }
        if ("reply".equals(kind) || "repost".equals(kind)) {
            return p.isNotifyReplies();
        }
        if ("mention".equals(kind)) {
            return p.isNotifyMentions();
        }
        if ("follow".equals(kind)) {
            return p.isNotifyFollows();
        }
        return true;
    }
}
