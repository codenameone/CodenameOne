"""One post, as a row of a list, a card, or the whole post on a screen of its
own: who wrote it and when, the words, the pictures, a bar of reactions, and
the first few answers under it.

What the bar shows is the network's choice: a heart, a vote, or a set of
reactions behind a long press."""
import time

from java.com.codename1.appkit import Net
from java.com.codename1.components import Avatar, ScaleImageLabel, SpanLabel
from java.com.codename1.ui import (Button, CN, Component, Container, Dialog, EncodedImage, FontImage, Image, Label,
                                   URLImage)
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, LayeredLayout
from java.com.codename1.ui.plaf import RoundRectBorder, Style
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.plaza.api import NewPostDto, ReactDto, ReportDto

from plaza.feed import network, pick, postcache
from plaza.net import api, session
from plaza.ui import burst, lang, layouts, ui, xp

# What a PostView shows of a post: a compact row, a card, or all of it.
ROW = "ROW"
CARD = "CARD"
DETAIL = "DETAIL"

_EXCERPT = 280
_TILE_EXCERPT = 90
_DOUBLE_TAP = 280


def _now():
    return int(time.time() * 1000)


def _links():
    from plaza.feed import links
    return links


class PostView(Container):
    """``host`` hears ``removed(id)`` when the reader deletes the post."""

    def __init__(self, post, mode, width, host, settings=None):
        super().__init__(BoxLayout.y())
        self._post = post
        self._mode = mode
        self._host = host
        self._settings = settings
        self._bar = Container(FlowLayout(Component.LEFT, Component.CENTER))
        self._talk = Container(BoxLayout.y())
        self._talked = -1
        self._lastTap = 0
        self._pending = None
        self._tile = mode == CARD and width <= CN.convertToPixels(40.0)
        tile = self._tile
        self.setUIID("PzTile" if tile else ("PzPostCard" if mode == CARD else "PzPost"))
        shape = self._shape()
        if mode == CARD and shape is not None and shape.cornerRadius() > 0:
            self.getAllStyles().setBorder(RoundRectBorder.create().cornerRadius(shape.cornerRadius() / 6.0)
                                          .strokeColor(0xcfd4dc).strokeOpacity(140).stroke(0.2, True))
        self.setName("post-" + post.id())
        self.add(self._header())
        if tile:
            self._pictures(width)
        if post.title():
            self.add(ui.text(post.title(), "PzPostTitle"))
        if post.text():
            shown = post.text()
            excerpt = _TILE_EXCERPT if tile else _EXCERPT
            if mode != DETAIL and len(shown) > excerpt:
                shown = shown[:excerpt] + "..."
            text = ui.text(shown, "PzTileText" if tile else "PzPostText")
            text.setShouldLocalize(False)
            if mode == DETAIL:
                self.add(text)
            else:
                words = Container(BorderLayout())
                words.add(BorderLayout.CENTER, text)
                self.add(ui.tap(words, "open-" + post.id(), lambda e: _links().post(post)))
        if not tile:
            self.add(self._entities())
        if post.link():
            self.add(_link(post.link()))
        if post.repostOf():
            repost = ui.label("Reposted", "PzMuted")
            ui.icon(repost, FontImage.MATERIAL_REPEAT, 3.0)
            self.add(repost)
        if not tile:
            self._pictures(width)
        self.add(self._bar)
        self._bar.setUIID("PzPostBar")
        self.bar()
        if (mode == CARD and width > CN.convertToPixels(40.0)) or mode == ROW:
            self.add(self._talk)
            self.talk()

    def _pictures(self, width):
        post = self._post
        if post.media() is None:
            return
        limit = post.media().size() if self._mode == DETAIL else min(1, post.media().size())
        for i in range(limit):
            picture = []
            single = None if self._mode == DETAIL else (lambda: _links().post(post))
            c = media(post.media().get(i), width, 125 if self._mode == CARD else 90, post.id(),
                      self._taps(single, picture))
            picture.append(c)
            self.add(c)

    def post(self):
        return self._post

    def _shape(self):
        return self._settings if self._settings is not None else network.get()

    def talk(self):
        """The last couple of answers and a field to write one, under the
        post."""
        net = self._shape()
        if net is None or "OFF" == net.comments() or self._settings is not None:
            self._talk.setHidden(True)
            return
        post = self._post
        counts = postcache.counts(post.id())
        count = 0 if counts is None else counts.comments()
        if count == self._talked:
            return
        self._talked = count
        self._talk.removeAll()
        self._talk.setUIID("PzTalk")
        if count > 0:
            lines = Container(BoxLayout.y())
            self._talk.add(lines)

            def found(comments):
                lines.removeAll()
                live = [c for c in comments if "live" == c.state()]
                for c in live[max(0, len(live) - 2):]:
                    lines.add(self._snippet(c))
                if self.getComponentForm() is not None:
                    self.getComponentForm().revalidateWithAnimationSafety()

            api.feed().comments(post.id(), Net.to(found, lambda status, message: None))
            if count > 2:
                more = ui.link(lang.tr("View all {0} answers", str(count)), "answers-" + post.id(),
                               lambda e: _links().post(post))
                more.setUIID("PzTalkMore")
                self._talk.add(more)
        me = session.user()
        if me is not None:
            mine = Avatar(me.username() if me.displayName() is None else me.displayName(), None)
            mine.setSize(6.0)
            write = Button(lang.tr("Add an answer..."), "PzTalkField")
            write.setName("answer-" + post.id())
            from plaza.feed import postform
            write.addActionListener(lambda e: postform.show(CN.getCurrentForm(), post, True))
            row = Container(BorderLayout())
            row.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(mine))
            row.add(BorderLayout.CENTER, write)
            self._talk.add(row)

    def _snippet(self, c):
        text = c.text() or ""
        if len(text) > 120:
            text = text[:120] + "..."
        row = Container(BorderLayout())
        row.setUIID("PzSnippet")
        who = Button(c.authorName() or "", "PzSnippetName")
        who.setShouldLocalize(False)
        who.addActionListener(lambda e: _links().person(c.author()))
        row.add(BorderLayout.WEST, who)
        words = ui.text(text, "PzSnippetText")
        words.setShouldLocalize(False)
        opened = Container(BorderLayout())
        opened.add(BorderLayout.CENTER, words)
        post = self._post
        row.add(BorderLayout.CENTER, ui.tap(opened, "thread-" + c.id(), lambda e: _links().post(post)))
        return row

    def repostedBy(self, name):
        """Marks the post as shown because ``name`` reposted it."""
        if name is not None:
            line = Label(lang.tr("{0} reposted", name), "PzReposted")
            line.setShouldLocalize(False)
            ui.icon(line, FontImage.MATERIAL_REPEAT, 3.0)
            self.addComponent(0, line)
        return self

    def bar(self):
        """Redraws the bar from what is known now."""
        bar = self._bar
        bar.removeAll()
        net = self._shape()
        if net is None:
            return
        style = net.reactionStyle()
        id = self._post.id()
        if "VOTE" == style:
            bar.add(self._action(FontImage.MATERIAL_ARROW_UPWARD, None, "up", postcache.reacted(id, "up"),
                                 lambda: self._react("up")))
            counts = postcache.counts(id)
            score = Label(str(0 if counts is None else counts.score()), "PzPostScore")
            score.setShouldLocalize(False)
            score.setName("score-" + id)
            bar.add(score)
            bar.add(self._action(FontImage.MATERIAL_ARROW_DOWNWARD, None, "down", postcache.reacted(id, "down"),
                                 lambda: self._react("down")))
        elif "SET" == style and net.reactions() is not None and not net.reactions().isEmpty():
            mine = postcache.reaction(id)

            def tapped():
                now = postcache.reaction(id)
                self._react(net.reactions().get(0) if now is None else now)

            main = self._action(FontImage.MATERIAL_THUMB_UP_OFF_ALT if mine is None else _icon(mine),
                                str(postcache.count(id, None)), "react", mine is not None, tapped)
            main.addLongPressListener(lambda e: self._picker())
            bar.add(main)
            bar.add(self._action(FontImage.MATERIAL_ADD_REACTION, None, "more", False, self._picker))
        else:
            kind = "like" if net.reactions() is None or net.reactions().isEmpty() else net.reactions().get(0)
            on = postcache.reacted(id, kind)
            bar.add(self._action(FontImage.MATERIAL_FAVORITE if on else FontImage.MATERIAL_FAVORITE_BORDER,
                                 str(postcache.count(id, None)), "react", on, lambda: self._react(kind)))
        if "OFF" != net.comments() and not self._tile:
            counts = postcache.counts(id)

            def open():
                if self._mode != DETAIL:
                    _links().post(self._post)

            bar.add(self._action(FontImage.MATERIAL_CHAT_BUBBLE_OUTLINE,
                                 str(0 if counts is None else counts.comments()), "comments", False, open))
        if net.reposts() and not self._tile and not self._post.repostOf():
            counts = postcache.counts(id)
            bar.add(self._action(FontImage.MATERIAL_REPEAT, str(0 if counts is None else counts.reposts()),
                                 "repost", False, self._repost))
        if net.saves():
            saved = postcache.saved(id)
            bar.add(self._action(FontImage.MATERIAL_BOOKMARK if saved else FontImage.MATERIAL_BOOKMARK_BORDER,
                                 None, "save", saved, lambda: self._react("save")))
        bar.revalidate()
        bar.layoutContainer()
        bar.repaint()
        if self._talked >= 0:
            self.talk()

    def _action(self, glyph, count, name, on, run):
        button = Button("" if count is None else count, "PzPostActionOn" if on else "PzPostAction")
        button.setShouldLocalize(False)
        button.setName(name + "-" + self._post.id())
        if on:
            button.getAllStyles().setFgColor(network.color(self._shape().accentColor(), network.accent()))
        ui.icon(button, glyph, 3.6)
        button.addActionListener(lambda e: run())
        return button

    def _picker(self):
        net = network.get()
        labels = [_reactionName(kind) for kind in net.reactions()]
        pick.show("React", labels, lambda index: self._react(net.reactions().get(index)))

    def _react(self, kind):
        id = self._post.id()
        save = "save" == kind
        on = not postcache.saved(id) if save else not postcache.reacted(id, kind)
        if on:
            self._reward(kind)
        postcache.optimistic(id, kind, on)
        self.bar()

        def done(counts):
            postcache.answered(id)
            postcache.put(counts)
            self.bar()

        def failed(status, message):
            postcache.answered(id)
            postcache.optimistic(id, kind, not on)
            postcache.answered(id)
            self.bar()
            ui.fail(status, message)

        api.post().react(id, ReactDto(kind, on), Net.to(done, failed))

    def _reward(self, kind):
        """A burst out of the button, a buzz and a point."""
        id = self._post.id()
        colour = network.color(self._shape().accentColor(), network.accent())
        if "save" == kind:
            origin = _find(self._bar, "save-" + id)
            glyph = FontImage.MATERIAL_BOOKMARK
            colour = network.color(self._shape().primaryColor(), network.primary())
        elif "up" == kind or "down" == kind:
            origin = _find(self._bar, kind + "-" + id)
            glyph = FontImage.MATERIAL_ARROW_UPWARD if "up" == kind else FontImage.MATERIAL_ARROW_DOWNWARD
        else:
            origin = _find(self._bar, "react-" + id)
            glyph = FontImage.MATERIAL_FAVORITE if "like" == kind else _icon(kind)
        burst.fromComponent(origin, glyph, colour)
        CN.vibrate(12)
        xp.earn(xp.LIKE_GIVEN)

    def cheer(self, kind):
        """A burst for something that happened to the post from elsewhere, as
        the live channel tells it, when its button is on screen."""
        id = self._post.id()
        if "repost" == kind:
            origin = _find(self._bar, "repost-" + id)
            glyph = FontImage.MATERIAL_REPEAT
            colour = 0x16a34a
        elif "reply" == kind or "mention" == kind:
            origin = _find(self._bar, "comments-" + id)
            glyph = FontImage.MATERIAL_CHAT_BUBBLE
            colour = 0x2563eb
        else:
            origin = _find(self._bar, "react-" + id)
            glyph = FontImage.MATERIAL_FAVORITE
            colour = 0xe11d48
        if (origin is not None and origin.getComponentForm() is not None and origin.getAbsoluteY() > 0
                and origin.getAbsoluteY() < CN.getDisplayHeight()):
            burst.fromComponent(origin, glyph, colour)

    def doubleTapped(self, picture):
        """A double tap on a picture reacts, as on the networks it is copied
        from."""
        net = self._shape()
        if net is None:
            return
        if "VOTE" == net.reactionStyle():
            kind = "up"
        elif net.reactions() is None or net.reactions().isEmpty():
            kind = "like"
        else:
            kind = net.reactions().get(0)
        glyph = (FontImage.MATERIAL_ARROW_UPWARD if "up" == kind
                 else FontImage.MATERIAL_FAVORITE if "like" == kind else _icon(kind))
        burst.over(picture, glyph, 0xffffff)
        if not postcache.reacted(self._post.id(), kind):
            self._react(kind)

    def _taps(self, single, picture):
        """What a tap on a picture does: a single tap opens the post once the
        second tap has had time to come; two taps react."""
        def tapped():
            now = _now()
            if now - self._lastTap < _DOUBLE_TAP:
                self._lastTap = 0
                if self._pending is not None:
                    self._pending.cancel()
                    self._pending = None
                self.doubleTapped(picture[0])
                return
            self._lastTap = now
            if single is not None and self.getComponentForm() is not None:
                def fire():
                    self._pending = None
                    single()

                self._pending = UITimer.timer(_DOUBLE_TAP, False, self.getComponentForm(), fire)

        return tapped

    def _repost(self):
        post = self._post
        again = NewPostDto(post.type(), "", "", "", [], [], post.group(), network.get().defaultVisibility(),
                           post.id())
        burst.fromComponent(_find(self._bar, "repost-" + post.id()), FontImage.MATERIAL_REPEAT, 0x16a34a)
        CN.vibrate(12)
        xp.earn(xp.REPOST_GIVEN)

        def made(item):
            postcache.put(item)
            ui.say("Reposted")

        api.post().publish(again, Net.to(made, ui.fail))

    def _header(self):
        post = self._post
        who = Container(BorderLayout())
        who.add(BorderLayout.WEST, self._avatar())
        lines = Container(BoxLayout.y())
        name = Label(post.authorName() or "", "PzRowTitle")
        name.setShouldLocalize(False)
        lines.add(name)
        when = Label(ago(post.createdAt()), "PzMuted")
        when.setShouldLocalize(False)
        lines.add(when)
        if self._tile:
            name.setUIID("PzTileName")
            when.setUIID("PzTileMeta")
        who.add(BorderLayout.CENTER, lines)
        ui.tap(who, "author-" + post.id(), lambda e: _links().person(post.author()))
        head = Container(BorderLayout())
        head.add(BorderLayout.CENTER, who)
        if not self._tile:
            more = ui.flat(FontImage.MATERIAL_MORE_HORIZ, "more-" + post.id(), lambda e: self._overflow())
            head.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(more))
        return head

    def _avatar(self):
        post = self._post
        address = post.authorAvatar()
        avatar = Avatar(post.authorName() or "", None)
        avatar.setSize(6.0 if self._tile else 9.0)
        avatar.getAllStyles().setMargin(0, 0, 0, CN.convertToPixels(1.6))
        avatar.setName("avatar-" + post.id())
        if address:
            side = max(1, CN.convertToPixels(6.0 if self._tile else 9.0))
            holder = Image.createImage(side, side, _signed(0xffe6e9ee))
            file = "plaza-avatar-" + "".join(c if _word(c) else "_" for c in address)
            avatar.setImage(_cachedPicture(file, session.serverUrl() + address if address.startswith("/") else address,
                                           EncodedImage.createFromImage(holder, False)))
        return avatar

    def _overflow(self):
        me = session.user()
        own = me is not None and me.username() == self._post.author()
        staff = me is not None and (me.moderator() or me.admin())
        labels = []
        canReport = not own
        canDelete = own or staff
        if canReport:
            labels.append("Report")
        if canDelete:
            labels.append("Delete")
        pick.show("Post", labels, lambda index: self._report() if (canReport and index == 0) else self._delete())

    def _report(self):
        reasons = network.get().reportReasons()
        if reasons is None or reasons.isEmpty():
            return
        post = self._post
        pick.show("Why are you reporting this?", list(reasons),
                  lambda index: api.post().report(ReportDto("post", post.id(), reasons.get(index)),
                                                   Net.to(lambda count: ui.say("Thank you. A moderator will look at it."),
                                                          ui.fail)))

    def _delete(self):
        if not Dialog.show(lang.tr("Delete post"), lang.tr("This cannot be undone."), lang.tr("Delete"),
                           lang.tr("Cancel")):
            return
        post = self._post

        def gone(x):
            postcache.forget(post.id())
            if self._host is not None:
                self._host.removed(post.id())

        api.post().remove(post.id(), Net.to(gone, ui.fail))

    def _entities(self):
        """The tags and the people the post names, as chips that open them."""
        post = self._post
        row = Container(FlowLayout())
        seen = []
        if post.tags() is not None:
            for t in post.tags():
                self._addEntity(row, seen, "#", t)
        text = post.text() or ""
        at = 0
        while at < len(text) and len(seen) < 8:
            if text[at] == "@" and (at == 0 or text[at - 1] == " " or text[at - 1] == "\n"):
                end = at + 1
                while end < len(text) and _word(text[end]):
                    end += 1
                if end > at + 1:
                    self._addEntity(row, seen, "@", text[at + 1:end])
            at += 1
        row.setHidden(not seen)
        return row

    def _addEntity(self, row, seen, mark, name):
        if (mark + name) in seen:
            return
        seen.append(mark + name)
        chip = Button(mark + name, "PzTag")
        chip.setShouldLocalize(False)
        chip.setName("tag-" + mark + name)
        chip.getAllStyles().setFgColor(network.color(self._shape().primaryColor(), network.primary()))
        chip.addActionListener(lambda e: _links().tag(name) if "#" == mark else _links().person(name))
        row.add(chip)


def _signed(v):
    v = int(v) & 0xFFFFFFFF
    return v - 0x100000000 if v & 0x80000000 else v


def _find(parent, name):
    for i in range(parent.getComponentCount()):
        c = parent.getComponentAt(i)
        if name == c.getName():
            return c
    return parent


def _icon(kind):
    """The icon of a reaction kind."""
    if "love" == kind or "heart" == kind:
        return FontImage.MATERIAL_FAVORITE
    if "haha" == kind or "laugh" == kind:
        return FontImage.MATERIAL_SENTIMENT_VERY_SATISFIED
    if "wow" == kind:
        return FontImage.MATERIAL_STAR
    if "sad" == kind:
        return FontImage.MATERIAL_SENTIMENT_DISSATISFIED
    if "angry" == kind:
        return FontImage.MATERIAL_MOOD_BAD
    if "fire" == kind:
        return FontImage.MATERIAL_WHATSHOT
    return FontImage.MATERIAL_THUMB_UP


def icon(kind):
    return _icon(kind)


def reactionName(kind):
    return _reactionName(kind)


def _reactionName(kind):
    """What a reaction is called: the translation of ``reaction.<kind>`` when
    there is one, else the kind with a capital."""
    key = "reaction." + kind
    found = lang.tr(key)
    if key != found:
        return found
    return kind if len(kind) == 0 else kind[0].upper() + kind[1:]


def _word(c):
    return ("a" <= c <= "z") or ("A" <= c <= "Z") or ("0" <= c <= "9") or c == "_"


def _cachedPicture(name, address, placeholder):
    picture = URLImage.createCachedImage(name, address, placeholder, URLImage.FLAG_RESIZE_SCALE_TO_FILL)
    if isinstance(picture, URLImage):
        picture.fetch()
    return picture


def _link(url):
    host = url
    slashes = host.find("//")
    if slashes >= 0:
        host = host[slashes + 2:]
    slash = host.find("/")
    if slash > 0:
        host = host[:slash]
    button = Button(host, "PzPostLink")
    button.setShouldLocalize(False)
    ui.icon(button, FontImage.MATERIAL_LINK, 3.4)

    def opened(e):
        lower = url.lower()
        if lower.startswith("http://") or lower.startswith("https://"):
            CN.execute(url)

    button.addActionListener(opened)
    return button


def width():
    """The width a post has, for the pictures in it."""
    return min(CN.getDisplayWidth(), layouts.column()) - CN.convertToPixels(8.0)


def url(m):
    """Where a picture is fetched from: relative addresses are the server's."""
    address = m.url() or ""
    return session.serverUrl() + address if address.startswith("/") else address


class _Scaled(ScaleImageLabel):
    """A picture of a known size: the box is the size before the bytes
    arrive, and the picture fills it when they do."""

    def __init__(self, picture, boxW, boxH):
        super().__init__(picture)
        self._picture = picture
        self._boxW = boxW
        self._boxH = boxH

    def calcPreferredSize(self):
        s = self.getStyle()
        return Dimension(self._boxW + s.getHorizontalPadding(), self._boxH + s.getVerticalPadding())

    def initComponent(self):
        super().initComponent()
        if self.getComponentForm() is not None:
            self.getComponentForm().registerAnimated(self)

    def deinitialize(self):
        if self.getComponentForm() is not None:
            self.getComponentForm().deregisterAnimated(self)
        super().deinitialize()

    def animate(self):
        picture = self._picture
        if picture.animate():
            if isinstance(picture, EncodedImage):
                data = picture.getImageData()
                if data is not None and len(data) > 0:
                    self.setIcon(EncodedImage.create(data))
            else:
                self.setIcon(picture)
            if self.getComponentForm() is not None:
                self.getComponentForm().deregisterAnimated(self)
            self.repaint()
            return True
        return super().animate()


def media(m, w, maxPct, owner, tap):
    """A picture (or a play button for a video) of the size it will be, so the
    list does not jump as pictures arrive. ``tap`` (or None) runs when it is
    tapped."""
    if m.width() > 0 and m.height() > 0:
        height = w * m.height() // m.width()
    else:
        height = w * 3 // 4
    height = max(w // 4, min(height, w * maxPct // 100))
    if "video" == m.kind():
        play = Button("Play video", "PzPlay")
        ui.icon(play, FontImage.MATERIAL_PLAY_CIRCLE_FILLED, 6.0)
        play.setName("play-" + m.id())
        play.addActionListener(lambda e: CN.execute(url(m)))
        return play
    holder = Image.createImage(max(1, w), max(1, height), _signed(0xffe6e9ee))
    placeholder = EncodedImage.createFromImage(holder, False)
    mid = m.id() or ""
    file = "plaza-" + "".join(c if _word(c) else "_" for c in mid) + "-" + str(w)
    picture = _cachedPicture(file, url(m), placeholder)
    scaled = _Scaled(picture, max(1, w), max(1, height))
    scaled.setUIID("PzMedia")
    scaled.setName("media-" + owner)
    scaled.setBackgroundType(Style.BACKGROUND_IMAGE_SCALED_FILL)
    if tap is None:
        return scaled
    button = Button("", "Container")
    button.setName("open-" + owner)
    button.addActionListener(lambda e: tap())
    tappable = LayeredLayout.encloseIn(scaled, button)
    tappable.setLeadComponent(button)
    return tappable


def ago(millis):
    """How long ago, short: ``now``, ``5m``, ``3h``, ``2d``, then the date."""
    age = (_now() - millis) // 1000
    if age < 60:
        return lang.tr("now")
    if age < 3600:
        return lang.tr("{0}m", str(age // 60))
    if age < 86400:
        return lang.tr("{0}h", str(age // 3600))
    if age < 7 * 86400:
        return lang.tr("{0}d", str(age // 86400))
    return ui.day(millis)
