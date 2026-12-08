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
package com.codenameone.examples.plaza.admin;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.PostTypeDto;
import com.codenameone.examples.plaza.feed.PostView;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.ArrayList;
import java.util.List;

/// A few sample posts drawn from a draft of the network's settings, in the
/// layout the draft chose, by the same [PostView] the feed uses. Nothing in it
/// answers a tap: the posts are not real.
final class NetworkPreview {
    private static final String[] SAMPLES = {
        "Welcome everyone. This is how a post looks on this network.",
        "Short and sweet. #hello",
        "A longer one, to show how the text is cut in a list and kept whole in a card, "
                + "with a few more words so that there is something to cut.",
        "Last of the samples, from someone you follow."};
    private static final String[] AUTHORS = {"Alex Rivera", "Sam Chen", "Priya Nair", "Jo Weber"};

    private NetworkPreview() {
    }

    /// @param width the room the preview has, in pixels
    static Component build(NetworkDto draft, int width) {
        final Container posts = new Container(BoxLayout.y());
        posts.setName("preview");
        String layout = draft.layout() == null ? "LIST" : draft.layout();
        List<PostDto> samples = samples(draft);
        if ("GRID".equals(layout)) {
            Container grid = new Container(new GridLayout(2, 2));
            for (PostDto post : samples) {
                Container cell = new Container(BoxLayout.y());
                cell.setUIID("PzGridCell");
                cell.add(Ui.text(post.text(), "PzThumbText"));
                grid.add(cell);
            }
            posts.add(grid);
        } else if ("MASONRY".equals(layout)) {
            // Two columns of their own heights, as the feed lays a wall out.
            Container left = new Container(BoxLayout.y());
            Container right = new Container(BoxLayout.y());
            for (int iter = 0; iter < samples.size(); iter++) {
                (iter % 2 == 0 ? left : right).add(
                        new PostView(samples.get(iter), PostView.Mode.CARD, width / 2, null, draft));
            }
            posts.add(GridLayout.encloseIn(2, left, right));
        } else {
            PostView.Mode mode = "CARDS".equals(layout) ? PostView.Mode.CARD : PostView.Mode.ROW;
            for (PostDto post : samples) {
                posts.add(new PostView(post, mode, width, null, draft));
            }
        }
        // A pane over the posts takes every tap, so that none of them is sent.
        Container glass = new Container(new LayeredLayout());
        glass.add(posts);
        glass.add(new Container());
        return glass;
    }

    private static List<PostDto> samples(NetworkDto draft) {
        List<PostDto> out = new ArrayList<PostDto>();
        List<PostTypeDto> types = draft.postTypes();
        long now = System.currentTimeMillis();
        for (int iter = 0; iter < SAMPLES.length; iter++) {
            PostTypeDto type = types == null || types.isEmpty() ? null : types.get(iter % types.size());
            String text = SAMPLES[iter];
            if (type != null && type.textMax() > 0 && text.length() > type.textMax()) {
                text = text.substring(0, type.textMax());
            }
            out.add(new PostDto("preview-" + iter, type == null ? "post" : type.id(), "sample" + iter,
                    AUTHORS[iter], "", now - (iter + 1) * 600000L,
                    type != null && type.title() ? type.name() + " " + (iter + 1) : "",
                    type != null && !type.text() ? "" : text,
                    type != null && type.link() && iter == 1 ? "https://example.com/story" : "",
                    new ArrayList<String>(), new ArrayList<com.codenameone.examples.plaza.api.MediaDto>(),
                    "", "", draft.defaultVisibility(), "live"));
        }
        return out;
    }

    /// The width of the preview beside the editor, in pixels.
    static int sideWidth() {
        return CN.convertToPixels(90f);
    }
}
