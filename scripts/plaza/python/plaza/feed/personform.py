"""A person's profile: who they are, their counts and badges, the way to follow
them, and their posts under it."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import Confetti
from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout

from plaza.feed import network, peopleform, circleform
from plaza.feed.feedview import FeedView
from plaza.feed import feedscreen
from plaza.net import api
from plaza.ui import badgeshelf, profileform, ui


class PersonForm:
    def __init__(self, previous, username):
        self._username = username
        self._form = ui.form("Profile", "Person")
        ui.back(self._form, previous)
        self._head = Container(BoxLayout.y())
        self._head.setUIID("PzPage")

    def render(self, card):
        self._fill(card)
        view = FeedView("feed", feedscreen.user(card.username())).header(self._head)
        self._form.add(BorderLayout.CENTER, view.view())
        self._form.revalidate()
        view.reload()

    def _fill(self, card):
        head = self._head
        form = self._form
        head.removeAll()
        head.add(ui.person(card.displayName(), card.username(), None))
        if card.bio():
            head.add(ui.text(card.bio(), "PzText"))
        if card.website():
            site = card.website()

            def opened(e):
                lower = site.lower()
                if lower.startswith("http://") or lower.startswith("https://"):
                    CN.execute(site)

            head.add(ui.link(site, "website", opened))
        head.add(ui.stats(3).stat(str(card.posts()), "Posts", "personPosts")
                 .stat(str(card.followers()), "Followers", "personFollowers")
                 .stat(str(card.following()), "Following", "personFollowing"))
        links = Container(FlowLayout())
        links.add(ui.link("Followers", "followers", lambda e: peopleform.followers(form, card.username())))
        links.add(ui.link("Following", "following", lambda e: peopleform.following(form, card.username())))
        head.add(links)
        relation = "NONE" if card.relation() is None else card.relation()
        head.add(badgeshelf.BadgeShelf(badgeshelf.earned(card.posts(), card.followers(), card.following()),
                                       "SELF" == relation))
        if network.graph() and card.following() > 0:
            head.add(ui.secondary("See the circle", "circle",
                                  lambda e: circleform.show(form, card.username(), card.displayName())))
        if "SELF" == relation:
            head.add(ui.secondary("Edit profile", "edit", lambda e: profileform.show(form, lambda: None)))
        elif network.graph():
            if "INCOMING" == relation:
                head.add(ui.primary("Accept", "accept", lambda e: self._act(api.social().accept)))
                head.add(ui.secondary("Decline", "decline", lambda e: self._act(api.social().decline)))
            elif "NONE" == relation:
                head.add(ui.primary("Add friend" if "FRIEND" == network.get().relationship() else "Follow",
                                    "follow", lambda e: self._act(api.social().follow)))
            else:
                label = ("Requested" if "REQUESTED" == relation
                         else "Friends" if "FRIENDS" == relation else "Following")
                head.add(ui.secondary(label, "unfollow", lambda e: self._act(api.social().unfollow)))
        head.revalidate()

    def _act(self, call):
        def done(card):
            now = "NONE" if card.relation() is None else card.relation()
            if "FOLLOWING" == now or "FRIENDS" == now:
                Confetti.burst(self._form, 90)
                CN.vibrate(20)
            self._fill(card)

        call(self._username, Net.to(done, ui.fail))


def show(previous, username):
    screen = PersonForm(previous, username)
    screen._form.show()
    api.social().person(username, Net.to(screen.render, ui.fail))
