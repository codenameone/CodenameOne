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
package com.codenameone.examples.plaza.web;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.Controller;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.ResponseBody;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.network.Network;

/// The published network's look as CSS variables, which the stylesheet in
/// the layout reads. A template may not write dynamic style content, so the
/// colours come from this small stylesheet at a fixed address instead.
@Controller
public class WebTheme {
    private final Network network;

    public WebTheme(Network network) {
        this.network = network;
    }

    @GetMapping("/web/theme.css")
    @ResponseBody
    public HttpServer.Response theme() throws Exception {
        return new HttpServer.Response(200, "text/css; charset=utf-8",
                css(network.current()).getBytes("UTF-8"))
                .header("Cache-Control", FeedCaching.SETTINGS);
    }

    static String css(NetworkDto cfg) {
        String primary = colour(cfg.primaryColor(), "#4f46e5");
        String accent = colour(cfg.accentColor(), "#ec4899");
        int radius = Math.max(0, Math.min(28, cfg.cornerRadius()));
        return ":root{--brand:" + primary + ";--accent:" + accent + ";--radius:" + radius
                + "px}\n";
    }

    /// Only `#rgb` or `#rrggbb`: these are typed in by an administrator and
    /// end up inside a stylesheet.
    static String colour(String value, String fallback) {
        if (value == null || value.length() != 7 && value.length() != 4 || value.charAt(0) != '#') {
            return fallback;
        }
        for (int iter = 1; iter < value.length(); iter++) {
            if (Character.digit(value.charAt(iter), 16) < 0) {
                return fallback;
            }
        }
        return value;
    }
}
