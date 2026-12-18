"""A feed as a list that loads as it is scrolled: pages of ids, the posts
behind them fetched together, rendered as rows, cards, a grid or columns of
cards as the network chose."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CN, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codenameone.examples.plaza.api import MediaDto

from plaza.feed import network, postcache, postview
from plaza.ui import layouts, ui


class Source:
    """Where a feed's pages come from: ``load(cursor, page, callback)`` asks
    for one, ``paged()`` says whether the cursor is a page number."""

    def __init__(self, load, paged=False):
        self.load = load
        self._paged = paged

    def paged(self):
        return self._paged


class FeedView:
    def __init__(self, name, source):
        self._source = source
        net = network.get()
        self._layout = "LIST" if net is None or net.layout() is None else net.layout()
        self._list = ui.list(name)
        ui.pull(self._list, self.reload)
        self._header = None
        self._body = None
        self._columns = None
        self._cursor = ""
        self._page = 0
        self._loading = False
        self._done = False
        self._generation = 0
        self._shown = 0
        self._ids = set()
        self._views = {}
        self._more = None
        self._list.addScrollListener(self._scrolled)

    def _scrolled(self, x, y, oldX, oldY):
        lst = self._list
        if (not self._done and not self._loading
                and lst.getScrollY() + lst.getHeight() >= lst.getScrollDimension().getHeight() - lst.getHeight() // 2):
            self._load()

    def view(self):
        return self._list

    def header(self, head):
        """A component shown above the posts, such as a profile's top."""
        self._header = head
        return self

    def reload(self):
        """Starts again from the newest."""
        self._generation += 1
        self._cursor = ""
        self._page = 0
        self._done = False
        self._loading = False
        self._load()

    def recount(self):
        """Refreshes the counts of what is shown."""
        if not self._ids:
            return
        views = self._views

        def redraw():
            for v in list(views.values()):
                v.bar()

        postcache.fetch(list(self._ids), ui.fail, redraw)

    def shownView(self, id):
        return self._views.get(id)

    def removed(self, id):
        """A post was deleted here: show the feed without it."""
        self.reload()

    def shownIds(self):
        return sorted(self._ids)

    def _load(self):
        if self._loading or self._done:
            return
        self._loading = True
        mine = self._generation
        first = self._shown == 0 or (len(self._cursor) == 0 and self._page == 0)

        def found(page):
            if mine == self._generation:
                self._got(page, first)

        def failed(status, message):
            if mine == self._generation:
                self._loading = False
                ui.failed(self._list, self.reload)(status, message)

        self._source.load(self._cursor, self._page, Net.to(found, failed))

    def _got(self, found, first):
        mine = self._generation
        wanted = [] if found.ids() is None else list(found.ids())
        self._cursor = "" if found.next() is None else found.next()
        self._page += 1
        self._done = (len(wanted) == 0) if self._source.paged() else len(self._cursor) == 0

        def failed(status, message):
            if mine == self._generation:
                ui.fail(status, message)

        def fetched():
            _originals(wanted, lambda: self._show(wanted, first, mine))

        postcache.fetch(wanted, failed, fetched)

    def _show(self, wanted, first, mine):
        if mine != self._generation:
            return
        if first:
            self._rebuild()
        before = self._shown
        for id in wanted:
            post = postcache.post(id)
            if post is not None and id not in self._ids:
                self._ids.add(id)
                self._append(post)
                self._shown += 1
        if self._shown == 0:
            self._body.add(ui.empty(FontImage.MATERIAL_DYNAMIC_FEED, "Nothing yet",
                                    "Posts appear here as people write them."))
        if self._more is not None:
            self._more.setHidden(self._done)
        self._loading = False
        self._list.revalidate()
        # A page of nothing the reader can see (all deleted) still has more
        # behind it.
        if not self._done and self._shown == before:
            self._load()

    def _rebuild(self):
        self._list.removeAll()
        self._ids.clear()
        self._views.clear()
        self._shown = 0
        if self._header is not None:
            self._list.add(self._header)
        if "GRID" == self._layout:
            self._body = Container(GridLayout(1, _columnCount(40.0, 4)))
        elif "MASONRY" == self._layout:
            count = 3 if layouts.wide() else 2
            self._body = Container(GridLayout(1, count))
            self._columns = []
            for i in range(count):
                column = Container(BoxLayout.y())
                self._columns.append(column)
                self._body.add(column)
        else:
            self._body = Container(BoxLayout.y())
        self._list.add(self._body)
        self._more = ui.link("Load more", "feed-more", lambda e: self._load())
        self._more.setHidden(True)
        self._list.add(self._more)

    def _append(self, post):
        original = _shownFor(post)
        if original is None:
            return
        reposter = None if original is post else post.authorName()
        post = original
        if "GRID" == self._layout:
            grid = self._body.getLayout()
            self._body.add(self._thumb(post, postview.width() // grid.getColumns()))
            n = grid.getColumns()
            self._body.setLayout(GridLayout((self._body.getComponentCount() + n - 1) // n, n))
        elif "MASONRY" == self._layout:
            width = postview.width() // len(self._columns)
            view = postview.PostView(post, postview.CARD, width, self).repostedBy(reposter)
            self._views[post.id()] = view
            shortest = self._columns[0]
            least = 1 << 30
            for column in self._columns:
                high = _height(column)
                if high < least or (high == least and column.getComponentCount() < shortest.getComponentCount()):
                    least = high
                    shortest = column
            shortest.add(view)
        else:
            mode = postview.CARD if "CARDS" == self._layout else postview.ROW
            view = postview.PostView(post, mode, postview.width(), self).repostedBy(reposter)
            self._views[post.id()] = view
            self._body.add(view)

    def _thumb(self, post, side):
        """A grid cell: the first picture squared, or the start of the text."""
        from plaza.feed import links
        cell = Container(BoxLayout.y())
        cell.setUIID("PzGridCell")
        picture = None if not post.media() else post.media().get(0)
        if picture is not None and "video" != picture.kind():
            square = MediaDto(picture.id(), picture.kind(), picture.contentType(), 1, 1,
                              picture.bytes(), picture.url())
            cell.add(postview.media(square, max(1, side - CN.convertToPixels(1.0)), 100, post.id(), None))
        else:
            if post.title():
                text = post.title()
            else:
                text = post.text() or ""
            cell.add(ui.text(text[:90] + "..." if len(text) > 90 else text, "PzThumbText"))
        outer = Container(BorderLayout())
        outer.add(BorderLayout.CENTER, cell)
        return ui.tap(outer, "thumb-" + post.id(), lambda e: links.post(post))


def _originals(wanted, then):
    """A repost shows the post it repeats, so fetch those too."""
    missing = []
    for id in wanted:
        post = postcache.post(id)
        if (post is not None and post.repostOf() and postcache.post(post.repostOf()) is None
                and post.repostOf() not in missing):
            missing.append(post.repostOf())
    if not missing:
        then()
    else:
        postcache.fetch(missing, lambda status, message: then(), then)


def _shownFor(post):
    if not post.repostOf():
        return post
    return postcache.post(post.repostOf())


def _height(column):
    high = 0
    for i in range(column.getComponentCount()):
        tile = column.getComponentAt(i)
        high += tile.getPreferredH() + tile.getStyle().getVerticalMargins()
    return high


def _columnCount(millimetres, most):
    return layouts.columns(min(CN.getDisplayWidth(), layouts.column()), millimetres, most)
