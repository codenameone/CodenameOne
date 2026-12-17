"""The home screen of a member: the network's feed, a side menu to everything
else, a bell, the reader's level and a button to write. On a tablet, a desktop
or an unfolded phone the live activity (or a post the reader opened) shows
beside the feed."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import FloatingActionButton
from java.com.codename1.ui import Button, CN, Container, FoldState, Font, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, FoldLayout, LayeredLayout

from plaza.feed import (activitypane, circleform, composeform, feedscreen, groupsform, links, network,
                        notificationsform, peopleform, personform, postcache, postform, unread)
from plaza.admin import reportsform
from plaza.feed.feedview import FeedView
from plaza.live import livechannel
from plaza.net import api, session
from plaza.ui import burst, layouts, nav, ui, xp
from plaza.ui.menu import Menu
from plaza.ui.xpbar import XpBar

# The feed on screen, so a post opened from it can go beside it.
_shown = None


class _HomeForm(Form):
    def __init__(self, owner):
        super().__init__("", LayeredLayout())
        self._owner = owner

    def onFoldChanged(self, state):
        self._owner._folded()


class FeedForm:
    def __init__(self):
        self._form = _HomeForm(self)
        self._center = Container(BorderLayout())
        self._body = Container(BorderLayout())
        self._side = Container(BorderLayout())
        self._activity = activitypane.ActivityPane()
        self._bell = None
        self._view = None
        self._feed = ""
        self._levels = self._levelled
        f = self._form
        f.setUIID("PzForm")
        f.setName("Feed")
        ui.watch(f)
        f.getToolbar().hideToolbar()
        f.setScrollable(False)
        f.addSizeChangedListener(lambda e: self._folded())
        self._menu = Menu(f, nav.FEED)
        self._body.add(BorderLayout.CENTER, ui.empty(FontImage.MATERIAL_DYNAMIC_FEED, "Loading", None))
        screen = Container(BorderLayout())
        screen.setUIID("PzForm")
        screen.setSafeArea(True)
        self._fold = FoldLayout(FoldLayout.FALLBACK_SPLIT if (CN.isTablet() or CN.isDesktop())
                                else FoldLayout.FALLBACK_PRIMARY_ONLY)
        self._fold.setSplitRatio(0.62)
        self._fold.setFoldAnimationDuration(650)
        panes = Container(self._fold)
        panes.setName("panes")
        self._side.setUIID("PzSide")
        self._side.setName("side")
        self._side.add(BorderLayout.CENTER, self._activity.view())
        self._center.add(BorderLayout.CENTER, self._body)
        panes.add(FoldLayout.PRIMARY, self._center)
        panes.add(FoldLayout.SECONDARY, self._side)
        screen.add(BorderLayout.CENTER, panes)
        f.add(screen)
        self._menu.install()
        self._screen = screen

    def form(self):
        return self._form

    def _levelled(self, gained, levelled):
        if levelled and nav.isHome(self.form()):
            CN.vibrate(30)

    def _beside(self):
        if self._fold.getFallback() == FoldLayout.FALLBACK_SPLIT:
            return True
        state = FoldState.current(self._form)
        return state is not None and state.isSeparating()

    def _folded(self):
        if not CN.isTablet() and not CN.isDesktop():
            wide = CN.getDisplayWidth() > CN.getDisplayHeight() * 11 // 10
            self._fold.setFallback(FoldLayout.FALLBACK_SPLIT if wide else FoldLayout.FALLBACK_PRIMARY_ONLY)
        on = self._beside()
        if self._side.isHidden() == on:
            self._side.setHidden(not on)

    def showActivity(self):
        self._side.removeAll()
        self._side.add(BorderLayout.CENTER, self._activity.view())
        self._side.animateLayout(250)

    def _arrived(self, frame):
        points = self._activity.arrived(frame, not self._beside() and CN.getCurrentForm() is self._form)
        k = activitypane.kind(frame)
        postId = frame.get("postId")
        if self._view is not None and postId is not None:
            card = self._view.shownView(str(postId))
            if card is not None:
                card.cheer(k)
        if self._bell is not None:
            burst.fromComponent(self._bell, FontImage.MATERIAL_NOTIFICATIONS_ACTIVE, 0xf59e0b)
        xp.earn(points)

    def start(self):
        global _shown
        if _shown is not None and _shown is not self:
            xp.forget(_shown._levels)
        _shown = self
        self._folded()
        xp.listen(self._levels)
        postcache.clear()
        unread.listen(self._unread)
        livechannel.listen(_Live(self))
        if network.get() is None:
            network.load(self._networkLoaded)
        else:
            self._populate()

    def _networkLoaded(self):
        if not nav.isHome(self._form):
            return
        if network.get() is None:
            self._body.removeAll()
            self._body.add(BorderLayout.CENTER, ui.empty(FontImage.MATERIAL_CLOUD_OFF,
                                                         "The network could not be read", None))
            self._body.add(BorderLayout.SOUTH, FlowLayout.encloseCenter(ui.link("Try again", "retry",
                                                                                 lambda e: nav.home())))
            self._form.revalidate()
        else:
            self._populate()

    def _populate(self):
        net = network.get()
        f = self._form
        menu = self._menu
        menu.item(FontImage.MATERIAL_DYNAMIC_FEED, "Feed", "home", lambda: self._show(self._feed))
        me = session.user()
        if me is not None:
            menu.item(FontImage.MATERIAL_PERSON, "My profile", "profile",
                      lambda: personform.show(f, me.username()))
            if network.graph():
                menu.item(FontImage.MATERIAL_HUB, "My circle", "circle",
                          lambda: circleform.show(f, me.username(), me.displayName()))
        menu.item(FontImage.MATERIAL_GROUP, "People", "people", lambda: peopleform.show(f))
        if net.groups():
            menu.item(FontImage.MATERIAL_GROUPS, network.groupName(), "groups", lambda: groupsform.show(f))
        menu.item(FontImage.MATERIAL_NOTIFICATIONS, "Notifications", "notices",
                  lambda: notificationsform.show(f))
        if me is not None and me.moderator() and not me.admin():
            menu.item(FontImage.MATERIAL_FLAG, "Reports", "reports", lambda: reportsform.show(f))
        if net.saves():
            menu.item(FontImage.MATERIAL_BOOKMARK, "Saved", "saved",
                      lambda: feedscreen.show(f, "Saved", "Saved", feedscreen.saved()))
        values = []
        labels = []
        if network.graph():
            values.append("home")
            labels.append("Home")
        values.append("latest")
        labels.append("Latest")
        if "TOP" == net.ordering() or "HOT" == net.ordering():
            values.append("ranked")
            labels.append("Top" if "TOP" == net.ordering() else "Hot")
        self._feed = values[0]
        title = Container(BorderLayout())
        title.setUIID("PzHomeTitle")
        title.add(BorderLayout.WEST, menu.flatButton())
        brand = Label(net.name() or "", "PzHomeBrand")
        brand.setShouldLocalize(False)
        brand.getAllStyles().setFgColor(network.primary())
        title.add(BorderLayout.CENTER, brand)
        self._bell = ui.flat(FontImage.MATERIAL_NOTIFICATIONS_NONE, "notifications",
                             lambda e: notificationsform.show(f))
        self._bell.setBadgeUIID("PzUnread")
        title.add(BorderLayout.EAST, self._bell)
        choices = ui.choice("feeds", labels, values, self._feed, self._show)
        choices.setUIID("PzFeedTabs")
        top = BoxLayout.encloseY(title, FlowLayout.encloseCenter(XpBar()))
        top.setUIID("PzHomeBar")
        if len(values) > 1:
            top.add(FlowLayout.encloseCenter(choices))
        self._unread()
        self._center.add(BorderLayout.NORTH, top)
        self._show(self._feed)

        def counted(found):
            count = 0
            for n in found:
                if not n.read():
                    count += 1
            unread.set(count)

        api.social().notifications(Net.to(counted, lambda status, message: None))
        layouts.dress(f)
        f.revalidate()

    def _unread(self):
        bell = self._bell
        if bell is not None:
            count = unread.count()
            bell.setBadgeText(None if count == 0 else ("99+" if count > 99 else str(count)))
            bell.setIcon(FontImage.createMaterial(FontImage.MATERIAL_NOTIFICATIONS_NONE if count == 0
                                                  else FontImage.MATERIAL_NOTIFICATIONS_ACTIVE,
                                                  bell.getUnselectedStyle()))
            bell.repaint()

    def _show(self, which):
        self._feed = which
        if "home" == which:
            source = feedscreen.home()
        elif "ranked" == which:
            source = feedscreen.ranked()
        else:
            source = feedscreen.latest()
        view = FeedView("feed", source)
        self._view = view
        self._body.removeAll()
        content = view.view()
        if network.postable():
            fab = FloatingActionButton.createFAB(FontImage.MATERIAL_EDIT)
            fab.setName("compose")
            fab.getAllStyles().setBgColor(network.primary())
            fab.addActionListener(lambda e: composeform.show(self._form, view.reload))
            content = fab.bindFabToContainer(content)
        self._body.add(BorderLayout.CENTER, content)
        self._form.revalidate()
        view.reload()


class _Live(livechannel.Adapter):
    def __init__(self, owner):
        super().__init__()
        self._owner = owner

    def changed(self, type, frame):
        if "network" == type:
            network.frame(type, frame)
        elif "notification" == type:
            unread.bump()
            self._owner._arrived(frame)
            if self._owner._view is not None:
                self._owner._view.recount()


def openBeside(post):
    """Opens ``post`` in the pane beside the feed when the feed is on screen
    with room for one; answers whether it did."""
    home = _shown
    if home is None or home._form is not CN.getCurrentForm() or not home._beside():
        return False
    talk = Container(BorderLayout())
    talk.setName("conversation")
    live = ui.link("Back to live activity", "live-activity", lambda e: home.showActivity())
    home._side.removeAll()
    home._side.add(BorderLayout.NORTH, FlowLayout.encloseIn(live))
    home._side.add(BorderLayout.CENTER, talk)
    home._side.revalidate()
    postform.embed(talk, post, home.showActivity,
                   max(CN.convertToPixels(40.0), home._side.getWidth() - CN.convertToPixels(6.0)))
    return True
