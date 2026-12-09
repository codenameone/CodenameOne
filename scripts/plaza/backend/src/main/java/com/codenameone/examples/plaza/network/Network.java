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
package com.codenameone.examples.plaza.network;

import com.codename1.backend.Json;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.PostConstruct;
import com.codename1.backend.annotations.Transactional;
import com.codenameone.examples.plaza.Ids;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.PostTypeDto;
import com.codenameone.examples.plaza.domain.NetworkSetting;
import com.codenameone.examples.plaza.live.LiveHub;
import com.codenameone.examples.plaza.repository.NetworkSettingRepository;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The network's settings: the latest published version, kept in a field and
/// read from the database once. A fresh database starts as `Presets.initial()`.
@Component
public class Network {
    private static final String[] RELATIONSHIPS = {"OPEN", "FOLLOW", "FRIEND"};
    private static final String[] STYLES = {"SINGLE", "SET", "VOTE"};
    private static final String[] COMMENTS = {"OFF", "FLAT", "THREADED"};
    private static final String[] LAYOUTS = {"LIST", "CARDS", "MASONRY"};
    private static final String[] ORDERINGS = {"LATEST", "TOP", "HOT"};
    private static final String[] VISIBILITIES = {"PUBLIC", "FOLLOWERS", "FRIENDS"};

    private final NetworkSettingRepository settings;
    private final LiveHub live;
    private NetworkDto cached;

    public Network(NetworkSettingRepository settings, LiveHub live) {
        this.settings = settings;
        this.live = live;
    }

    /// Publishes the starting network as version 1 on a fresh database.
    @PostConstruct
    public void start() throws IOException {
        seed();
    }

    @Transactional
    synchronized void seed() throws IOException {
        if (settings.findTop1ByVersionGreaterThanOrderByVersionDesc(-1L).isEmpty()) {
            cached = store("", Presets.initial(), 1L);
        }
    }

    /// The latest published settings.
    @Transactional(readOnly = true)
    public synchronized NetworkDto current() throws IOException {
        if (cached != null) {
            return cached;
        }
        List<NetworkSetting> latest = settings.findTop1ByVersionGreaterThanOrderByVersionDesc(-1L);
        if (latest.isEmpty()) {
            return withVersion(Presets.initial(), 1L);
        }
        NetworkSetting row = latest.get(0);
        cached = withVersion(Json.read(row.getBody(), NetworkDto.class), row.getVersion());
        return cached;
    }

    /// Validates and publishes new settings as the next version, and tells every
    /// open connection to read them again.
    @Transactional
    public synchronized NetworkDto publish(String by, NetworkDto wanted) throws IOException {
        NetworkDto clean = normalize(wanted);
        NetworkDto now = current();
        cached = store(by, clean, now.version() + 1L);
        Map<String, Object> frame = new HashMap<String, Object>();
        frame.put("type", "network");
        frame.put("version", Long.valueOf(cached.version()));
        live.toEveryone(frame);
        return cached;
    }

    private NetworkDto store(String by, NetworkDto dto, long version) throws IOException {
        NetworkDto numbered = withVersion(dto, version);
        NetworkSetting row = new NetworkSetting();
        row.setId(Ids.next());
        row.setVersion(version);
        row.setBody(Json.write(numbered));
        row.setPublishedAt(Instant.now());
        row.setPublishedBy(by);
        settings.insert(row);
        return numbered;
    }

    /// The type with this id, or null.
    public static PostTypeDto type(NetworkDto config, String id) {
        for (int iter = 0; iter < config.postTypes().size(); iter++) {
            if (config.postTypes().get(iter).id().equals(id)) {
                return config.postTypes().get(iter);
            }
        }
        return null;
    }

    private static NetworkDto withVersion(NetworkDto n, long version) {
        return new NetworkDto(version, n.name(), n.tagline(), n.preset(), n.relationship(),
                n.groups(), n.groupNoun(), n.postTypes(), n.reactionStyle(), n.reactions(),
                n.comments(), n.commentDepth(), n.reposts(), n.saves(), n.layout(), n.ordering(),
                n.topWindowHours(), n.hotHalfLifeHours(), n.defaultVisibility(),
                n.visibilityChoice(), n.celebrityThreshold(), n.reportReasons(), n.autoHideReports(),
                n.bannedWords(), n.approveNewAccounts(), n.postsPerHour(), n.primaryColor(),
                n.accentColor(), n.cornerRadius());
    }

    private static NetworkDto normalize(NetworkDto n) {
        if (n == null) {
            throw new ResponseStatusException(400, "No settings");
        }
        String name = text(n.name(), 60);
        if (name.length() == 0) {
            throw new ResponseStatusException(422, "The network needs a name");
        }
        if (n.postTypes() == null || n.postTypes().isEmpty() || n.postTypes().size() > 12) {
            throw new ResponseStatusException(422, "Between 1 and 12 post types are needed");
        }
        List<PostTypeDto> types = new ArrayList<PostTypeDto>();
        Set<String> seen = new HashSet<String>();
        for (int iter = 0; iter < n.postTypes().size(); iter++) {
            PostTypeDto t = n.postTypes().get(iter);
            String id = t == null ? "" : text(t.id(), 32);
            if (id.length() == 0 || !seen.add(id)) {
                throw new ResponseStatusException(422, "Post type ids must be unique and not empty");
            }
            if (t.textMax() < 0 || t.textMax() > 50000 || t.images() < 0 || t.images() > 20) {
                throw new ResponseStatusException(422, "A post type has a limit out of range");
            }
            if (!t.title() && !t.text() && t.images() == 0 && !t.video() && !t.link()) {
                throw new ResponseStatusException(422, "A post type needs at least one field");
            }
            types.add(new PostTypeDto(id, text(t.name(), 40), text(t.icon(), 40), t.title(),
                    t.text(), t.textMax(), t.images(), t.video(), t.link(), t.tags(),
                    t.requireMedia(), t.staffOnly()));
        }
        String relationship = known(n.relationship(), RELATIONSHIPS, "relationship");
        String style = known(n.reactionStyle(), STYLES, "reaction style");
        String comments = known(n.comments(), COMMENTS, "comments");
        List<String> reactions = new ArrayList<String>();
        if (n.reactions() != null) {
            for (int iter = 0; iter < n.reactions().size() && iter < 12; iter++) {
                String r = text(n.reactions().get(iter), 24);
                if (r.length() > 0 && !reactions.contains(r)) {
                    reactions.add(r);
                }
            }
        }
        if ("VOTE".equals(style)) {
            reactions = new ArrayList<String>();
            reactions.add("up");
            reactions.add("down");
        } else if (reactions.isEmpty() && "OFF".equals(comments)) {
            throw new ResponseStatusException(422,
                    "Reactions may be empty only when comments are on");
        }
        if ("SINGLE".equals(style) && reactions.size() > 1) {
            reactions = reactions.subList(0, 1);
        }
        String visibility = known(n.defaultVisibility(), VISIBILITIES, "visibility");
        List<String> reasons = words(n.reportReasons(), 20, 40);
        if (reasons.isEmpty()) {
            reasons.add("other");
        }
        return new NetworkDto(0L, name, text(n.tagline(), 120), text(n.preset(), 32),
                relationship, n.groups(), text(n.groupNoun(), 24).length() == 0 ? "group"
                        : text(n.groupNoun(), 24),
                types, style, reactions, comments, range(n.commentDepth(), 1, 10, "comment depth"),
                n.reposts(), n.saves(), known(n.layout(), LAYOUTS, "layout"),
                known(n.ordering(), ORDERINGS, "ordering"),
                range(n.topWindowHours(), 1, 24 * 365, "top window"),
                range(n.hotHalfLifeHours(), 1, 24 * 365, "hot half life"), visibility,
                n.visibilityChoice(), range(n.celebrityThreshold(), 0, 100000000,
                        "celebrity threshold"), reasons, range(n.autoHideReports(), 0, 1000,
                        "auto hide"), words(n.bannedWords(), 500, 40), n.approveNewAccounts(),
                range(n.postsPerHour(), 0, 10000, "posts per hour"), color(n.primaryColor()),
                color(n.accentColor()), range(n.cornerRadius(), 0, 48, "corner radius"));
    }

    private static String text(String value, int max) {
        String t = value == null ? "" : value.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static List<String> words(List<String> in, int maxCount, int maxLength) {
        List<String> out = new ArrayList<String>();
        for (int iter = 0; in != null && iter < in.size() && out.size() < maxCount; iter++) {
            String w = text(in.get(iter), maxLength);
            if (w.length() > 0 && !out.contains(w)) {
                out.add(w);
            }
        }
        return out;
    }

    private static String known(String value, String[] allowed, String what) {
        for (int iter = 0; value != null && iter < allowed.length; iter++) {
            if (allowed[iter].equals(value)) {
                return value;
            }
        }
        throw new ResponseStatusException(422, "Unknown " + what + ": " + value);
    }

    private static int range(int value, int min, int max, String what) {
        if (value < min || value > max) {
            throw new ResponseStatusException(422, "The " + what + " must be from " + min
                    + " to " + max);
        }
        return value;
    }

    private static String color(String value) {
        String c = value == null ? "" : value.trim();
        boolean ok = c.length() == 7 && c.charAt(0) == '#';
        for (int iter = 1; ok && iter < 7; iter++) {
            char ch = c.charAt(iter);
            ok = ch >= '0' && ch <= '9' || ch >= 'a' && ch <= 'f' || ch >= 'A' && ch <= 'F';
        }
        if (!ok) {
            throw new ResponseStatusException(422, "Colors are written #rrggbb");
        }
        return c;
    }
}
