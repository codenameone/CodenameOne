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
import com.codename1.io.rest.Response;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.util.OnComplete;
import com.codenameone.examples.plaza.api.FeedPageDto;
import com.codenameone.examples.plaza.api.MediaDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.ui.Layouts;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// A feed on a screen: pages of post ids, fetched as the reader scrolls, drawn
/// in the layout the network chose -- rows, cards, a grid of thumbnails, or
/// masonry columns of different heights.
public final class FeedView implements PostView.Host {
    /// Where the pages come from.
    public abstract static class Source {
        /// @param cursor the `next` of the page before, or empty for the first
        /// @param page the number of the page, from 0, for a feed that counts
        public abstract void load(String cursor, int page, OnComplete<Response<FeedPageDto>> callback);

        /// Whether the feed is read by page number and not by cursor.
        public boolean paged() {
            return false;
        }
    }

    private final Source source;
    private final String layout;
    private final Container list;
    private Component header;
    private Container body;
    private List<Container> columns;
    private String cursor = "";
    private int page;
    private boolean loading;
    private boolean done;
    private int generation;
    private int shown;
    private final Set<String> ids = new HashSet<String>();
    private final Map<String, PostView> views = new HashMap<String, PostView>();
    private Button more;

    public FeedView(String name, Source source) {
        this.source = source;
        this.layout = Network.get() == null || Network.get().layout() == null ? "LIST"
                : Network.get().layout();
        list = Ui.list(name);
        Ui.pull(list, this::reload);
        list.addScrollListener((x, y, oldX, oldY) -> {
            if (!done && !loading && list.getScrollY() + list.getHeight()
                    >= list.getScrollDimension().getHeight() - list.getHeight() / 2) {
                load();
            }
        });
    }

    public Container view() {
        return list;
    }

    /// A component that scrolls with the posts, at their head.
    public FeedView header(Component head) {
        header = head;
        return this;
    }

    /// Reads the feed from its newest end again.
    public void reload() {
        generation++;
        cursor = "";
        page = 0;
        done = false;
        loading = false;
        load();
    }

    /// Asks again for the counts of the posts on show, and redraws their bars.
    public void recount() {
        if (ids.isEmpty()) {
            return;
        }
        PostCache.fetch(new ArrayList<String>(ids), Ui::fail, () -> {
            for (PostView view : views.values()) {
                view.bar();
            }
        });
    }

    /// The card of the post `id` if it is in the feed now, or null.
    public PostView shownView(String id) {
        return views.get(id);
    }

    @Override
    public void removed(String id) {
        reload();
    }

    private void load() {
        if (loading || done) {
            return;
        }
        loading = true;
        final int mine = generation;
        final boolean first = shown == 0 || cursor.length() == 0 && page == 0;
        source.load(cursor, page, Net.to(found -> {
            if (mine == generation) {
                got(found, first);
            }
        }, (status, message) -> {
            if (mine == generation) {
                loading = false;
                Ui.failed(list, this::reload).failed(status, message);
            }
        }));
    }

    private void got(final FeedPageDto found, final boolean first) {
        final int mine = generation;
        final List<String> wanted = found.ids() == null ? new ArrayList<String>() : found.ids();
        cursor = found.next() == null ? "" : found.next();
        page++;
        done = source.paged() ? wanted.isEmpty() : cursor.length() == 0;
        PostCache.fetch(wanted, (status, message) -> {
            if (mine == generation) {
                Ui.fail(status, message);
            }
        }, () -> originals(wanted, () -> {
            if (mine != generation) {
                return;
            }
            if (first) {
                rebuild();
            }
            int before = shown;
            for (String id : wanted) {
                PostDto post = PostCache.post(id);
                if (post != null && ids.add(id)) {
                    append(post);
                    shown++;
                }
            }
            if (shown == 0) {
                body.add(Ui.empty(FontImage.MATERIAL_DYNAMIC_FEED, "Nothing yet",
                        "Posts appear here as people write them."));
            }
            if (more != null) {
                more.setHidden(done);
            }
            loading = false;
            list.revalidate();
            // A page that was mostly gone leaves the list short of a screen:
            // ask for the next without waiting for a scroll that cannot come.
            if (!done && shown == before) {
                load();
            }
        }));
    }

    /// Fetches the posts the reposts among `wanted` stand for, then runs `then`.
    private static void originals(List<String> wanted, Runnable then) {
        List<String> missing = new ArrayList<String>();
        for (String id : wanted) {
            PostDto post = PostCache.post(id);
            if (post != null && post.repostOf() != null && post.repostOf().length() > 0
                    && PostCache.post(post.repostOf()) == null && !missing.contains(post.repostOf())) {
                missing.add(post.repostOf());
            }
        }
        if (missing.isEmpty()) {
            then.run();
        } else {
            PostCache.fetch(missing, (status, message) -> then.run(), then);
        }
    }

    /// What a feed draws for `post`: the post a repost stands for, with a
    /// line naming who reposted it; null for a repost of a post gone.
    private static PostDto shownFor(PostDto post) {
        if (post.repostOf() == null || post.repostOf().length() == 0) {
            return post;
        }
        return PostCache.post(post.repostOf());
    }

    private void rebuild() {
        list.removeAll();
        ids.clear();
        views.clear();
        shown = 0;
        if (header != null) {
            list.add(header);
        }
        if ("GRID".equals(layout)) {
            body = new Container(new GridLayout(1, columnCount(40f, 4)));
        } else if ("MASONRY".equals(layout)) {
            // Two on a phone, as a pin board is laid out there; three in the
            // page's column on a wide screen, where four left each tile too
            // narrow for a name.
            int count = Layouts.wide() ? 3 : 2;
            body = new Container(new GridLayout(1, count));
            columns = new ArrayList<Container>();
            for (int iter = 0; iter < count; iter++) {
                Container column = new Container(BoxLayout.y());
                columns.add(column);
                body.add(column);
            }
        } else {
            body = new Container(BoxLayout.y());
        }
        list.add(body);
        more = Ui.link("Load more", "feed-more", e -> load());
        more.setHidden(true);
        list.add(more);
    }

    /// How tall a masonry column has grown, summed from its tiles.
    private static int height(Container column) {
        int high = 0;
        for (int iter = 0; iter < column.getComponentCount(); iter++) {
            com.codename1.ui.Component tile = column.getComponentAt(iter);
            high += tile.getPreferredH() + tile.getStyle().getVerticalMargins();
        }
        return high;
    }

    private static int columnCount(float millimetres, int most) {
        return Layouts.columns(Math.min(CN.getDisplayWidth(), Layouts.column()), millimetres, most);
    }

    private void append(PostDto post) {
        PostDto original = shownFor(post);
        if (original == null) {
            return;
        }
        String reposter = original == post ? null : post.authorName();
        post = original;
        if ("GRID".equals(layout)) {
            GridLayout grid = (GridLayout) body.getLayout();
            body.add(thumb(post, PostView.width() / grid.getColumns()));
            int columnsNow = grid.getColumns();
            body.setLayout(new GridLayout((body.getComponentCount() + columnsNow - 1) / columnsNow,
                    columnsNow));
        } else if ("MASONRY".equals(layout)) {
            int width = PostView.width() / columns.size();
            PostView view = new PostView(post, PostView.Mode.CARD, width, this).repostedBy(reposter);
            views.put(post.id(), view);
            // The shortest column, and on a tie the one with fewer tiles: a
            // page measured before its tiles had a size reads every column as
            // equally tall, and every tile went to the first.
            Container shortest = columns.get(0);
            int least = Integer.MAX_VALUE;
            for (Container column : columns) {
                int high = height(column);
                if (high < least || high == least
                        && column.getComponentCount() < shortest.getComponentCount()) {
                    least = high;
                    shortest = column;
                }
            }
            shortest.add(view);
        } else {
            PostView view = new PostView(post, "CARDS".equals(layout) ? PostView.Mode.CARD
                    : PostView.Mode.ROW, PostView.width(), this).repostedBy(reposter);
            views.put(post.id(), view);
            body.add(view);
        }
    }

    /// A square of a grid: the first picture, or the start of the text.
    private Component thumb(final PostDto post, int side) {
        Container cell = new Container(BoxLayout.y());
        cell.setUIID("WlGridCell");
        MediaDto picture = post.media() == null || post.media().isEmpty() ? null : post.media().get(0);
        if (picture != null && !"video".equals(picture.kind())) {
            MediaDto square = new MediaDto(picture.id(), picture.kind(), picture.contentType(), 1, 1,
                    picture.bytes(), picture.url());
            cell.add(PostView.media(square, Math.max(1, side - CN.convertToPixels(1f)), 100, post.id(), null));
        } else {
            String text = post.title() != null && post.title().length() > 0 ? post.title()
                    : post.text() == null ? "" : post.text();
            cell.add(Ui.text(text.length() > 90 ? text.substring(0, 90) + "..." : text, "WlThumbText"));
        }
        return Ui.tap(wrap(cell), "thumb-" + post.id(), e -> Links.post(post));
    }

    private static Container wrap(Container cell) {
        Container outer = new Container(new com.codename1.ui.layouts.BorderLayout());
        outer.add(com.codename1.ui.layouts.BorderLayout.CENTER, cell);
        return outer;
    }

    /// The post ids shown, sorted, for a test to read.
    public List<String> shownIds() {
        return new ArrayList<String>(new TreeSet<String>(ids));
    }
}
