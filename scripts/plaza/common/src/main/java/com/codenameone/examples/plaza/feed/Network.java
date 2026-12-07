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
package com.codenameone.examples.plaza.feed;

import com.codename1.ui.Component;
import com.codename1.ui.plaf.UIManager;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.PostTypeDto;
import com.codenameone.examples.plaza.api.UserDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.net.Session;
import com.codenameone.examples.plaza.ui.Brand;
import com.codenameone.examples.plaza.ui.Nav;
import com.codename1.appkit.Net;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The network's settings as this app last read them, and what they decide.
///
/// The settings are public and shared by every reader, so they are fetched once
/// and kept. A live frame `{"type":"network","version":N}` with a higher version
/// than the one held means an admin published: they are read again and the home
/// screen is built anew from them.
public final class Network {
    private static NetworkDto current;
    private static boolean loading;

    private Network() {
    }

    /// The settings, or null until they have been read.
    public static NetworkDto get() {
        return current;
    }

    /// Reads the settings, and then runs `done` (also when they could not be read).
    public static void load(final Runnable done) {
        if (loading) {
            return;
        }
        loading = true;
        Api.network().network(Net.to(found -> {
            loading = false;
            current = found;
            brand();
            if (done != null) {
                done.run();
            }
        }, (status, message) -> {
            loading = false;
            if (done != null) {
                done.run();
            }
        }));
    }

    /// Takes `published` as the settings held, as when an admin has just published them.
    public static void set(NetworkDto published) {
        current = published;
        brand();
    }

    /// Lays the network's primary colour over the theme.
    private static void brand() {
        if (current != null && Brand.apply(primary())) {
            UIManager.getInstance().refreshTheme();
        }
    }

    /// Forgets the settings, as when the server changed.
    public static void forget() {
        current = null;
    }

    /// A frame came down the live channel.
    public static void frame(String type, Map<String, Object> frame) {
        if (!"network".equals(type) || current == null) {
            return;
        }
        Object version = frame.get("version");
        long newer = version instanceof Number ? ((Number) version).longValue() : current.version() + 1;
        if (newer <= current.version()) {
            return;
        }
        load(() -> {
            if (current != null && current.version() >= newer) {
                Nav.home();
            }
        });
    }

    /// The post types the signed-in reader may write.
    public static List<PostTypeDto> postable() {
        List<PostTypeDto> out = new ArrayList<PostTypeDto>();
        UserDto user = Session.user();
        boolean staff = user != null && (user.moderator() || user.admin());
        if (current == null || current.postTypes() == null) {
            return out;
        }
        for (int iter = 0; iter < current.postTypes().size(); iter++) {
            PostTypeDto type = current.postTypes().get(iter);
            if (!type.staffOnly() || staff) {
                out.add(type);
            }
        }
        return out;
    }

    /// The type with the id, or null.
    public static PostTypeDto type(String id) {
        if (current == null || current.postTypes() == null) {
            return null;
        }
        for (int iter = 0; iter < current.postTypes().size(); iter++) {
            if (current.postTypes().get(iter).id().equals(id)) {
                return current.postTypes().get(iter);
            }
        }
        return null;
    }

    /// Whether the network has a graph of people at all.
    public static boolean graph() {
        return current != null && !"OPEN".equals(current.relationship());
    }

    public static boolean comments() {
        return current != null && !"OFF".equals(current.comments());
    }

    public static boolean threaded() {
        return current != null && "THREADED".equals(current.comments());
    }

    /// The plural of what the network calls a group.
    public static String groupName() {
        String noun = current == null || current.groupNoun() == null || current.groupNoun().length() == 0
                ? "group" : current.groupNoun();
        StringBuilder out = new StringBuilder();
        char first = noun.charAt(0);
        out.append(first >= 'a' && first <= 'z' ? (char) (first - 32) : first);
        out.append(noun.substring(1));
        if (noun.charAt(noun.length() - 1) != 's') {
            out.append('s');
        }
        return out.toString();
    }

    /// A `#rrggbb` colour as an int, or `fallback` when it is not one.
    public static int color(String hex, int fallback) {
        if (hex == null) {
            return fallback;
        }
        String text = hex.startsWith("#") ? hex.substring(1) : hex;
        if (text.length() != 6) {
            return fallback;
        }
        for (int iter = 0; iter < 6; iter++) {
            char c = text.charAt(iter);
            boolean digit = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!digit) {
                return fallback;
            }
        }
        return Integer.parseInt(text, 16);
    }

    public static int primary() {
        return color(current == null ? null : current.primaryColor(), 0x1f5eff);
    }

    public static int accent() {
        return color(current == null ? null : current.accentColor(), 0xe0245e);
    }

    /// Paints `target` in the network's primary colour (its text or icon).
    public static void primaryText(Component target) {
        target.getAllStyles().setFgColor(primary());
    }

    /// Paints `target` in the network's accent colour (its text or icon).
    public static void accentText(Component target) {
        target.getAllStyles().setFgColor(accent());
    }
}
