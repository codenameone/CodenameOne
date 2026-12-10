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

import com.codename1.appkit.Net;
import com.codename1.ui.CN;
import com.codename1.ui.Form;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.ArrayList;
import java.util.List;

/// Where a tap on a post, a person or a tag leads. Each screen opens over the
/// one on display and goes back to it.
public final class Links {
    private Links() {
    }

    public static void post(PostDto post) {
        if (!FeedForm.openBeside(post)) {
            PostForm.show(CN.getCurrentForm(), post);
        }
    }

    /// Opens a post known by its id only, such as the one a notification is about.
    public static void post(final String id) {
        final Form from = CN.getCurrentForm();
        List<String> ids = new ArrayList<String>();
        ids.add(id);
        PostCache.fetch(ids, Ui::fail, () -> {
            PostDto found = PostCache.post(id);
            if (found == null) {
                Ui.say("That post is no longer there");
            } else {
                PostForm.show(from, found);
            }
        });
    }

    public static void person(String username) {
        PersonForm.show(CN.getCurrentForm(), username);
    }

    public static void tag(String tag) {
        FeedScreen.show(CN.getCurrentForm(), "#" + tag, "Tag", FeedScreen.tag(tag));
    }

    /// The error handler most calls end with.
    public static Net.Failed fail() {
        return Ui::fail;
    }
}
