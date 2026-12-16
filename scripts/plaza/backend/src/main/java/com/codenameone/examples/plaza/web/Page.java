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

/// What every page of the web version shows around its content: the network's
/// name, who is reading, and how the published network lays out and reacts.
public class Page {
    public String title = "";
    public String brand = "";
    public String tagline = "";
    public String description = "";
    /// The signed-in member's name, empty for a visitor.
    public String user = "";
    public boolean signedIn;
    public String profileUrl = "";
    /// `list`, `cards`, `grid` or `masonry`: a class on the feed.
    public String layout = "list";
    /// `single`, `set` or `vote`: a class on each post's actions.
    public String reactions = "single";
    public boolean saves;
    public boolean reposts;
    public boolean comments;
    public String heading = "";
    public String subheading = "";
    /// Which feed tab is lit: `latest`, `hot` or empty.
    public String tab = "";
    /// The next page of this feed, empty at its end.
    public String moreUrl = "";
    /// Where signing in returns to.
    public String back = "/web";
    public String problem = "";
}
