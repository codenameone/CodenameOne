"""Finding people: a search, the people the reader follows, the requests to
follow them, and the lists of someone's followers and following."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout

from plaza.feed import links
from plaza.net import api, session
from plaza.ui import lang, ui


class PeopleForm:
    def __init__(self, previous, title, name, search, loader):
        self._form = ui.form(title, name)
        self._list = ui.list("people")
        self._requests = Container(BoxLayout.y())
        self._asked = 0
        ui.back(self._form, previous)
        top = Container(BoxLayout.y())
        top.setUIID("PzPage")
        if search:
            field = TextField("", lang.tr("Search people, or #tags"), 24, TextField.ANY)
            field.setUIID("PzField")
            field.getHintLabel().setUIID("PzFieldHint")
            field.setName("search")
            field.addDataChangedListener(lambda type, index: self._find(field.getText().strip()))

            def entered(e):
                text = field.getText().strip()
                if text.startswith("#") and len(text) > 1:
                    links.tag(text[1:])

            field.addActionListener(entered)
            top.add(field)
            top.add(self._requests)
        self._form.add(BorderLayout.NORTH, top)
        self._form.add(BorderLayout.CENTER, self._list)
        if loader is not None:
            loader(self._fill, ui.failed(self._list, None))

    def requests(self):
        def found(cards):
            self._requests.removeAll()
            for card in cards:
                row = _row(card, None)
                answers = Container(FlowLayout())
                answers.add(ui.primary("Accept", "accept-" + card.username(),
                                       lambda e, card=card: api.social().accept(
                                           card.username(), Net.to(lambda done: self.requests(), ui.fail))))
                answers.add(ui.secondary("Decline", "decline-" + card.username(),
                                         lambda e, card=card: api.social().decline(
                                             card.username(), Net.to(lambda done: self.requests(), ui.fail))))
                self._requests.add(row)
                self._requests.add(answers)
            self._form.revalidate()

        api.social().requests(Net.to(found, lambda status, message: None))

    def _find(self, text):
        self._asked += 1
        mine = self._asked
        if len(text) < 2 or text.startswith("#"):
            self.idle()
            return

        def found(cards):
            if mine == self._asked:
                self._fill(cards)

        api.social().search(text, Net.to(found, ui.fail))

    def idle(self):
        self._asked += 1
        mine = self._asked
        me = session.user()
        if me is None:
            self._hint()
            return

        def found(cards):
            if mine != self._asked:
                return
            if cards.isEmpty():
                self._hint()
                return
            self._list.removeAll()
            ui.section(self._list, "You follow")
            for card in cards:
                self._list.add(_row(card, None))
            self._list.revalidate()

        api.social().following(me.username(), Net.to(found, lambda status, message: self._hint()))

    def _hint(self):
        self._list.removeAll()
        self._list.add(ui.empty(FontImage.MATERIAL_PERSON_SEARCH, "Find your people",
                                "Search by name, or a #tag for posts."))
        self._list.revalidate()

    def _fill(self, cards):
        self._list.removeAll()
        for card in cards:
            self._list.add(_row(card, None))
        if cards.isEmpty():
            self._list.add(ui.empty(FontImage.MATERIAL_PERSON_SEARCH, "Nobody here", None))
        self._list.revalidate()


def _row(card, value):
    detail = card.bio() or ""
    r = ui.row(0, card.displayName(), detail, value)
    r.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(ui.avatar(card.displayName())))
    return ui.tap(r, "person-" + card.username(), lambda e: links.person(card.username()))


def show(previous):
    screen = PeopleForm(previous, "People", "People", True, None)
    screen._form.show()
    screen.requests()
    screen.idle()


def followers(previous, username):
    _open(previous, "Followers", "Followers",
          lambda ok, failed: api.social().followers(username, Net.to(ok, failed)))


def following(previous, username):
    _open(previous, "Following", "Following",
          lambda ok, failed: api.social().following(username, Net.to(ok, failed)))


def _open(previous, title, name, loader):
    screen = PeopleForm(previous, title, name, False, loader)
    screen._form.show()
