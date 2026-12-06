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

import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.examples.plaza.ui.Menu;
import com.codenameone.examples.plaza.ui.Nav;
import com.codenameone.examples.plaza.ui.Ui;

/// The member's home: the feed of the network, laid out as the network's
/// settings say.
///
/// A placeholder until the feed is built: it carries the menu, so settings,
/// the profile, switching to the console and signing out all work.
public class FeedForm implements Nav.Home {
    private final Form form;

    public FeedForm() {
        form = Ui.home("Feed");
        Menu menu = new Menu(form, Nav.FEED);
        form.add(BorderLayout.CENTER, Ui.empty(FontImage.MATERIAL_DYNAMIC_FEED, "Nothing yet",
                "Posts from the people you follow appear here."));
        menu.install();
    }

    @Override
    public Form form() {
        return form;
    }

    @Override
    public void start() {
    }
}
