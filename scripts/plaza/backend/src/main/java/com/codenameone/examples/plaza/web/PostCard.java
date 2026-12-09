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

import java.util.ArrayList;
import java.util.List;

/// One post as a card in a feed or at the top of its own page.
public class PostCard {
    public String id = "";
    public String url = "";
    public String author = "";
    public String authorName = "";
    public String authorUrl = "";
    public String avatar = "";
    public String initial = "";
    public String when = "";
    public String title = "";
    public String text = "";
    public String link = "";
    public String repostedBy = "";
    public String groupName = "";
    public String groupUrl = "";
    public List<LinkView> tags = new ArrayList<LinkView>();
    public List<MediaView> media = new ArrayList<MediaView>();
    public List<ReactionView> reactions = new ArrayList<ReactionView>();
    public int score;
    public int comments;
    public int reposts;
    public boolean saved;
    public String saveNext = "1";
    public String actUrl = "";
}
