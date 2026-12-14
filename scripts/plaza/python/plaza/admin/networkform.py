"""The network editor: an admin composes the network (post types, reactions,
feed, rules and looks), sees a preview, and publishes it."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Container, FontImage, Label, TextArea, TextField
from java.com.codename1.ui.layouts import BorderLayout, FlowLayout

from plaza.admin import networkpreview, panes as panesModule
from plaza.admin.networkdraft import NetworkDraft, TypeDraft
from plaza.feed import network, postview
from plaza.net import api
from plaza.ui import lang, layouts, ui

_RELATIONSHIPS = ["FOLLOW", "FRIEND", "OPEN"]
_RELATIONSHIP_NAMES = ["Follow", "Friends", "Open"]
_VISIBILITIES = ["PUBLIC", "FOLLOWERS", "FRIENDS"]
_VISIBILITY_NAMES = ["Public", "Followers", "Friends"]
_STYLES = ["SINGLE", "SET", "VOTE"]
_STYLE_NAMES = ["Single like", "A set", "Up and down"]
_COMMENTS = ["OFF", "FLAT", "THREADED"]
_COMMENT_NAMES = ["Off", "Flat", "Threaded"]
_LAYOUTS = ["LIST", "CARDS", "GRID", "MASONRY"]
_LAYOUT_NAMES = ["List", "Cards", "Grid", "Masonry"]
_ORDERINGS = ["LATEST", "TOP", "HOT"]
_ORDERING_NAMES = ["Latest", "Top", "Hot"]


def _target(to, fallback) -> Container:
    """Where a row goes: the container asked for, else the editor."""
    return fallback if to is None else to


def _parse(text):
    out = 0
    for c in text[:9]:
        if c < "0" or c > "9":
            return 0
        out = out * 10 + (ord(c) - 48)
    return out


class _Side(Container):
    def calcPreferredSize(self):
        size = super().calcPreferredSize()
        size.setWidth(networkpreview.sideWidth())
        return size


class NetworkForm:
    def __init__(self, panes):
        self._panes = panes
        self._wide = layouts.wide()
        self._editor = ui.page()
        self._previewHolder = Container(BorderLayout())
        self._error = ui.text("", "PzError")
        self._published = Label("", "PzMuted")
        self._draft = None
        self._presets = []
        self._error.setName("error")
        self._published.setName("published")
        self._published.setShouldLocalize(False)
        content = Container(BorderLayout())
        content.add(BorderLayout.CENTER, self._editor)
        if self._wide:
            side = _Side(BorderLayout())
            side.setUIID("PzPage")
            side.setScrollableY(True)
            side.add(BorderLayout.NORTH, ui.label("Preview", "PzLabel"))
            side.add(BorderLayout.CENTER, self._previewHolder)
            content.add(BorderLayout.EAST, side)
        panes.page("Network", "Network", content)
        network.load(self._loaded)

    def _loaded(self):
        if network.get() is None:
            self._editor.add(ui.empty(FontImage.MATERIAL_CLOUD_OFF, "The network could not be read", None))
            self._panes.refresh()
            return
        self._draft = NetworkDraft.of(network.get())

        def found(presets):
            self._presets = presets
            self._rebuild()

        def failed(status, message):
            ui.fail(status, message)
            self._rebuild()

        api.networkAdmin().presets(Net.to(found, failed))

    def _rebuild(self):
        e = self._editor
        e.removeAll()
        ui.section(e, "Start from a preset")
        for preset in self._presets:
            e.add(ui.tap(ui.row(FontImage.MATERIAL_DASHBOARD, preset.name(), preset.description(), None),
                         "preset-" + preset.id(), lambda ev, preset=preset: self._confirm(preset)))
        self._identity()
        self._relationships()
        self._postTypes()
        self._interactions()
        self._feed()
        self._moderation()
        e.add(self._error)
        self._published.setText(lang.tr("Current version {0}", str(self._draft.version)))
        e.add(self._published)
        if not self._wide:
            e.add(ui.secondary("Preview", "preview",
                               lambda ev: self._panes.over("Preview", "Preview", self._previewPage())))
        e.add(ui.primary("Publish", "publish", lambda ev: self._publish()))
        e.add(ui.secondary("Discard changes", "discard", lambda ev: self._discard()))
        self._preview()
        self._panes.refresh()

    def _previewPage(self):
        page = ui.page()
        page.add(networkpreview.build(self._draft.toDto(), postview.width()))
        return page

    def _preview(self):
        if not self._wide:
            return
        h = self._previewHolder
        h.removeAll()
        h.add(BorderLayout.CENTER, networkpreview.build(self._draft.toDto(),
                                                        networkpreview.sideWidth() - CN.convertToPixels(6.0)))
        h.revalidate()

    def _confirm(self, preset):
        page = ui.page()
        page.add(ui.text(lang.tr("Replace the draft with {0}? What you changed is lost.", preset.name()), "PzText"))

        def replace(ev):
            fresh = NetworkDraft.of(preset.network())
            fresh.version = self._draft.version
            fresh.preset = preset.id()
            self._draft = fresh
            self._panes.back()
            self._rebuild()

        page.add(ui.primary("Replace", "confirm", replace))
        page.add(ui.secondary("Cancel", "cancel", lambda ev: self._panes.back()))
        self._panes.over("Start from a preset", "Confirm", page)

    def _discard(self):
        if network.get() is not None:
            self._draft = NetworkDraft.of(network.get())
            self._error.setText("")
            self._rebuild()

    def _publish(self):
        self._error.setText("")

        def saved(n):
            network.set(n)
            self._draft = NetworkDraft.of(n)
            self._published.setText(lang.tr("Published version {0}", str(n.version())))
            self._panes.refresh()

        def failed(status, message):
            self._error.setText(lang.tr(message))
            self._panes.refresh()

        api.networkAdmin().publish(self._draft.toDto(), Net.to(saved, failed))

    def _changed(self):
        self._preview()

    def _identity(self):
        d = self._draft
        ui.section(self._editor, "Identity")
        self._text("Name", "net-name", d.name, lambda v: setattr(d, "name", v))
        self._text("Tagline", "net-tagline", d.tagline, lambda v: setattr(d, "tagline", v))
        self._color("Primary colour", "net-primary", d.primaryColor, lambda v: setattr(d, "primaryColor", v))
        self._color("Accent colour", "net-accent", d.accentColor, lambda v: setattr(d, "accentColor", v))
        self._number("Corner radius", "net-radius", d.cornerRadius, lambda v: setattr(d, "cornerRadius", v))

    def _relationships(self):
        d = self._draft
        e = self._editor
        ui.section(e, "Relationships")
        e.add(ui.label("How people connect", "PzLabel"))
        e.add(ui.choice("relationship", _RELATIONSHIP_NAMES, _RELATIONSHIPS, d.relationship,
                        lambda v: self._chose("relationship", v)))
        self._toggle("Groups", "People can gather in groups", "net-groups", d.groups,
                     lambda v: self._chose("groups", v))
        if d.groups:
            self._text("What a group is called", "net-groupNoun", d.groupNoun,
                       lambda v: setattr(d, "groupNoun", v))
        e.add(ui.label("A new post is seen by", "PzLabel"))
        e.add(ui.choice("visibility", _VISIBILITY_NAMES, _VISIBILITIES, d.defaultVisibility,
                        lambda v: self._chose("defaultVisibility", v)))
        self._toggle("Choice of visibility", "The author picks who sees a post", "net-visibilityChoice",
                     d.visibilityChoice, lambda v: setattr(d, "visibilityChoice", v))
        self._number("Celebrity threshold (followers)", "net-celebrity", d.celebrityThreshold,
                     lambda v: setattr(d, "celebrityThreshold", v))

    def _postTypes(self):
        d = self._draft
        ui.section(self._editor, "Post types")
        for i in range(len(d.postTypes)):
            self._editor.add(self._typeEditor(i))

        def add(ev):
            t = TypeDraft()
            t.id = "type" + str(len(d.postTypes) + 1)
            t.name = "New type"
            d.postTypes.append(t)
            self._rebuild()

        self._editor.add(ui.secondary("Add a post type", "type-add", add))

    def _typeEditor(self, index):
        d = self._draft
        t = d.postTypes[index]
        prefix = "type-" + str(index) + "-"
        card = ui.card()
        bar = Container(BorderLayout())
        bar.add(BorderLayout.CENTER, ui.plain(t.name, "PzRowTitle"))
        moves = Container(FlowLayout())
        moves.add(ui.flat(FontImage.MATERIAL_ARROW_UPWARD, prefix + "up", lambda ev: self._move(index, -1)))
        moves.add(ui.flat(FontImage.MATERIAL_ARROW_DOWNWARD, prefix + "down", lambda ev: self._move(index, 1)))

        def remove(ev):
            if len(d.postTypes) > 1:
                del d.postTypes[index]
                self._rebuild()

        moves.add(ui.flat(FontImage.MATERIAL_DELETE, prefix + "remove", remove))
        bar.add(BorderLayout.EAST, moves)
        card.add(bar)
        self._text("Id", prefix + "id", t.id, lambda v: setattr(t, "id", v), card)
        self._text("Name", prefix + "name", t.name, lambda v: setattr(t, "name", v), card)
        self._text("Icon name", prefix + "icon", t.icon, lambda v: setattr(t, "icon", v), card)
        self._toggle("Title", None, prefix + "title", t.title, lambda v: setattr(t, "title", v), card)
        self._toggle("Text", None, prefix + "text", t.text, lambda v: setattr(t, "text", v), card)
        self._toggle("Link", None, prefix + "link", t.link, lambda v: setattr(t, "link", v), card)
        self._toggle("Tags", None, prefix + "tags", t.tags, lambda v: setattr(t, "tags", v), card)
        self._toggle("Video", None, prefix + "video", t.video, lambda v: setattr(t, "video", v), card)
        self._toggle("Needs a picture or video", None, prefix + "requireMedia", t.requireMedia,
                     lambda v: setattr(t, "requireMedia", v), card)
        self._toggle("Staff only", "Only moderators and admins post it", prefix + "staffOnly", t.staffOnly,
                     lambda v: setattr(t, "staffOnly", v), card)
        self._number("Longest text", prefix + "textMax", t.textMax, lambda v: setattr(t, "textMax", v), card)
        self._number("Pictures", prefix + "images", t.images, lambda v: setattr(t, "images", v), card)
        return card

    def _move(self, index, by):
        to = index + by
        types = self._draft.postTypes
        if to < 0 or to >= len(types):
            return
        t = types.pop(index)
        types.insert(to, t)
        self._rebuild()

    def _interactions(self):
        d = self._draft
        e = self._editor
        ui.section(e, "Interactions")
        e.add(ui.label("Reactions", "PzLabel"))
        e.add(ui.choice("reactionStyle", _STYLE_NAMES, _STYLES, d.reactionStyle,
                        lambda v: self._chose("reactionStyle", v)))
        if "SET" == d.reactionStyle:
            self._text("Reactions, separated by commas", "net-reactions", d.reactions,
                       lambda v: setattr(d, "reactions", v))
        elif "VOTE" == d.reactionStyle:
            e.add(ui.text("Members vote up or down; the votes add to a score.", "PzMuted"))
        else:
            e.add(ui.text("Members like a post.", "PzMuted"))
        e.add(ui.label("Comments", "PzLabel"))
        e.add(ui.choice("comments", _COMMENT_NAMES, _COMMENTS, d.comments, lambda v: self._chose("comments", v)))
        if "THREADED" == d.comments:
            self._number("Levels of replies", "net-depth", d.commentDepth, lambda v: setattr(d, "commentDepth", v))
        self._toggle("Reposts", "Members share a post to their followers", "net-reposts", d.reposts,
                     lambda v: self._chose("reposts", v))
        self._toggle("Saves", "Members keep posts to read later", "net-saves", d.saves,
                     lambda v: self._chose("saves", v))

    def _feed(self):
        d = self._draft
        e = self._editor
        ui.section(e, "Feed")
        e.add(ui.label("Layout", "PzLabel"))
        e.add(ui.choice("layout", _LAYOUT_NAMES, _LAYOUTS, d.layout, lambda v: self._chose("layout", v), 2))
        e.add(ui.label("Ordering", "PzLabel"))
        e.add(ui.choice("ordering", _ORDERING_NAMES, _ORDERINGS, d.ordering,
                        lambda v: self._chose("ordering", v)))
        if "TOP" == d.ordering:
            self._number("Top window (hours)", "net-topWindow", d.topWindowHours,
                         lambda v: setattr(d, "topWindowHours", v))
        elif "HOT" == d.ordering:
            self._number("Hot half-life (hours)", "net-hotHalfLife", d.hotHalfLifeHours,
                         lambda v: setattr(d, "hotHalfLifeHours", v))

    def _moderation(self):
        d = self._draft
        ui.section(self._editor, "Moderation")
        self._text("Report reasons, separated by commas", "net-reasons", d.reportReasons,
                   lambda v: setattr(d, "reportReasons", v))
        self._number("Reports that hide a post (0 never)", "net-autoHide", d.autoHideReports,
                     lambda v: setattr(d, "autoHideReports", v))
        self._text("Banned words, separated by commas", "net-banned", d.bannedWords,
                   lambda v: setattr(d, "bannedWords", v))
        self._toggle("Approve new accounts", "A moderator lets each new member in", "net-approve",
                     d.approveNewAccounts, lambda v: setattr(d, "approveNewAccounts", v))
        self._number("Posts per hour", "net-perHour", d.postsPerHour, lambda v: setattr(d, "postsPerHour", v))

    def _chose(self, attribute, value):
        """A choice that changes what else is shown: set it, then build again."""
        setattr(self._draft, attribute, value)
        CN.callSerially(self._rebuild)

    def _text(self, caption, name, value, setter, to=None):
        to = _target(to, self._editor)
        to.add(ui.label(caption, "PzLabel"))
        to.add(self._field(name, value, TextArea.ANY, setter))

    def _field(self, name, value, constraint, setter):
        f = TextField("" if value is None else value, "", 24, constraint)
        f.setUIID("PzField")
        f.getHintLabel().setUIID("PzFieldHint")
        f.setName(name)

        def typed(type, index):
            setter(f.getText())
            self._changed()

        f.addDataChangedListener(typed)
        return f

    def _number(self, caption, name, value, setter, to=None):
        to = _target(to, self._editor)
        to.add(ui.label(caption, "PzLabel"))
        to.add(self._field(name, str(value), TextArea.NUMERIC, lambda text: setter(_parse(text))))

    def _color(self, caption, name, value, setter):
        self._editor.add(ui.label(caption, "PzLabel"))
        swatch = Label("      ", "PzLabel")
        swatch.setShouldLocalize(False)
        swatch.getAllStyles().setBgTransparency(255)
        swatch.getAllStyles().setBgColor(network.color(value, 0xcccccc))
        line = Container(BorderLayout())

        def typed(text):
            setter(text)
            swatch.getAllStyles().setBgColor(network.color(text, 0xcccccc))
            swatch.repaint()

        line.add(BorderLayout.CENTER, self._field(name, value, TextArea.ANY, typed))
        line.add(BorderLayout.EAST, swatch)
        self._editor.add(line)

    def _toggle(self, title, detail, name, value, setter, to=None):
        to = _target(to, self._editor)

        def flipped(on):
            setter(on)
            self._changed()

        to.add(ui.row(0, title, detail, ui.toggle(name, value, flipped)))


def show(previous):
    """On a phone, as a screen of its own."""
    NetworkForm(panesModule.phone(previous))


def showIn(panes):
    """In the console's panes."""
    NetworkForm(panes)
