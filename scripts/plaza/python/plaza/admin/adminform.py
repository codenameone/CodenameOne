"""The home screen of an admin on a phone: the dashboard, with the menu to
people, reports and the network. A wide window gets the console instead."""
from java.com.codename1.ui import CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codename1.ui.util import UITimer

from plaza.admin import console, dashboard, networkform, reportsform, usersform
from plaza.ui import layouts, nav, ui
from plaza.ui.menu import Menu

_POLL_MILLIS = 5000


class _Places:
    def __init__(self, form):
        self._form = form

    def flagged(self):
        usersform.show(self._form, usersform.FLAGGED)

    def reports(self):
        reportsform.show(self._form)


class AdminForm:
    def __init__(self):
        self._console = None
        self._dashboard = None
        if layouts.wide():
            self._console = console.Console()
            self._form = self._console.form()
            return
        f = ui.home("Admin")
        self._form = f
        menu = Menu(f, nav.ADMIN)
        self._dashboard = dashboard.Dashboard(False, _Places(f))
        menu.item(FontImage.MATERIAL_INSIGHTS, "Dashboard", "home", lambda: None)
        menu.item(FontImage.MATERIAL_GROUP, "People", "users", lambda: usersform.show(f, ""))
        menu.item(FontImage.MATERIAL_FLAG, "Reports", "reports", lambda: reportsform.show(f))
        menu.item(FontImage.MATERIAL_TUNE, "Network", "network", lambda: networkform.show(f))
        bar = Container(BorderLayout())
        bar.setUIID("PzHomeBar")
        bar.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(menu.flatButton()))
        bar.add(BorderLayout.CENTER, FlowLayout.encloseLeftMiddle(ui.label("Operations", "PzHeading")))
        admin = ui.badge("Admin", "PzModeBadge")
        admin.getAllStyles().setMargin(0, 0, 0, 0)
        bar.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(admin))
        page = self._dashboard.page()
        ui.section(page, "Manage")
        manage = Container(BoxLayout.y())
        manage.add(ui.tap(ui.row(FontImage.MATERIAL_GROUP, "People", "Roles, flags, and blocking an account", None),
                          "users", lambda e: usersform.show(f, "")))
        manage.add(ui.tap(ui.row(FontImage.MATERIAL_FLAG, "Reports",
                                 "What people reported, to hide, restore or dismiss", None),
                          "reports", lambda e: reportsform.show(f)))
        manage.add(ui.tap(ui.row(FontImage.MATERIAL_TUNE, "Network",
                                 "Compose the network: post types, reactions, feed and rules", None),
                          "network", lambda e: networkform.show(f)))
        page.add(manage)
        screen = Container(BorderLayout())
        screen.setUIID("PzForm")
        screen.setSafeArea(True)
        screen.add(BorderLayout.NORTH, bar)
        screen.add(BorderLayout.CENTER, page)
        f.add(screen)
        menu.install()
        layouts.dress(f)

        def shown(e):
            if layouts.wide():
                CN.callSerially(nav.home)
                return
            self._dashboard.shown()

        f.addShowListener(shown)
        layouts.onChange(f, nav.home)
        UITimer.timer(_POLL_MILLIS, True, f, self._dashboard.load)

    def form(self):
        return self._form

    def start(self):
        if self._console is not None:
            self._console.start()
            return
        self._dashboard.start()
        place = console.resumed()
        if place is not None:
            CN.callSerially(lambda: self._open(place))

    def show(self):
        self.start()
        self._form.show()

    def _open(self, place):
        if "users" == place:
            usersform.show(self._form, "")
        elif "reports" == place:
            reportsform.show(self._form)
        elif "network" == place:
            networkform.show(self._form)
