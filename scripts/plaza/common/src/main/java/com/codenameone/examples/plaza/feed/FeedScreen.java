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

import com.codename1.io.rest.Response;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.util.OnComplete;
import com.codenameone.examples.plaza.api.FeedPageDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Ui;

/// A screen that is only a feed: a tag's, a group's, the saved posts.
public final class FeedScreen {
    private FeedScreen() {
    }

    public static void show(Form previous, String title, String name, FeedView.Source source) {
        Form form = Ui.form(title, name);
        Ui.back(form, previous);
        FeedView view = new FeedView("feed", source);
        form.add(BorderLayout.CENTER, view.view());
        form.show();
        view.reload();
    }

    public static FeedView.Source tag(final String tag) {
        return new FeedView.Source() {
            @Override
            public void load(String cursor, int page, OnComplete<Response<FeedPageDto>> callback) {
                Api.feed().tag(tag, cursor, callback);
            }
        };
    }

    public static FeedView.Source group(final String id) {
        return new FeedView.Source() {
            @Override
            public void load(String cursor, int page, OnComplete<Response<FeedPageDto>> callback) {
                Api.feed().group(id, cursor, callback);
            }
        };
    }

    public static FeedView.Source user(final String username) {
        return new FeedView.Source() {
            @Override
            public void load(String cursor, int page, OnComplete<Response<FeedPageDto>> callback) {
                Api.feed().user(username, cursor, callback);
            }
        };
    }

    public static FeedView.Source saved() {
        return new FeedView.Source() {
            @Override
            public void load(String cursor, int page, OnComplete<Response<FeedPageDto>> callback) {
                Api.feed().saved(cursor, callback);
            }
        };
    }

    public static FeedView.Source home() {
        return new FeedView.Source() {
            @Override
            public void load(String cursor, int page, OnComplete<Response<FeedPageDto>> callback) {
                Api.feed().home(cursor, callback);
            }
        };
    }

    public static FeedView.Source latest() {
        return new FeedView.Source() {
            @Override
            public void load(String cursor, int page, OnComplete<Response<FeedPageDto>> callback) {
                Api.feed().latest(cursor, callback);
            }
        };
    }

    public static FeedView.Source ranked() {
        return new FeedView.Source() {
            @Override
            public void load(String cursor, int page, OnComplete<Response<FeedPageDto>> callback) {
                Api.feed().ranked(page, callback);
            }

            @Override
            public boolean paged() {
                return true;
            }
        };
    }
}
