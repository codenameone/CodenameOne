"""The admin console's home: the numbers, and the ways to act on them."""
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codename1.ui.util import UITimer

from parley.admin import bridgesform, reportsform, usersform
from parley.admin.dashboard import Dashboard
from parley.ui import layouts, ui
from parley.ui.menu import Menu
from parley.ui import nav

_POLL_MILLIS = 5000


class AdminForm:
    def __init__(self):
        form = ui.home("Admin")
        self._form = form
        menu = Menu(form, nav.ADMIN)
        self.dashboard = Dashboard(lambda: reportsform.show(form), lambda: usersform.show(form, usersform.FLAGGED))
        menu.item(FontImage.MATERIAL_INSIGHTS, "Dashboard", "home", lambda: None)
        menu.item(FontImage.MATERIAL_REPORT, "Reports", "reports", lambda: reportsform.show(form))
        menu.item(FontImage.MATERIAL_GROUP, "People", "users", lambda: usersform.show(form, ""))
        menu.item(FontImage.MATERIAL_LINK, "Bridges", "bridges", lambda: bridgesform.show(form))
        # The mode is said beside the title: an admin who also chats should
        # never have to wonder which app this is.
        bar = Container(BorderLayout())
        bar.setUIID("PlHomeBar")
        bar.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(menu.flatButton()))
        bar.add(BorderLayout.CENTER, FlowLayout.encloseLeftMiddle(ui.label("Operations", "PlHeading")))
        admin = ui.badge("Admin", "PlModeBadge")
        admin.getAllStyles().setMargin(0, 0, 0, 0)
        bar.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(admin))
        page = self.dashboard.page()
        ui.section(page, "Manage")
        manage = Container(BoxLayout.y())
        manage.add(ui.tap(ui.row(FontImage.MATERIAL_REPORT, "Reports", "What people reported, and what was done",
                                 None), "reports", lambda e: reportsform.show(form)))
        manage.add(ui.tap(ui.row(FontImage.MATERIAL_GROUP, "People", "Roles, flags, and blocking an account",
                                 None), "users", lambda e: usersform.show(form, "")))
        manage.add(ui.tap(ui.row(FontImage.MATERIAL_LINK, "Bridges", "Chats linked to Telegram or WhatsApp",
                                 None), "bridges", lambda e: bridgesform.show(form)))
        page.add(manage)
        screen = Container(BorderLayout())
        screen.setUIID("PlForm")
        screen.setSafeArea(True)
        screen.add(BorderLayout.NORTH, bar)
        screen.add(BorderLayout.CENTER, page)
        form.add(screen)
        menu.install()
        layouts.dress(form)
        form.addShowListener(lambda e: self.dashboard.shown())
        UITimer.timer(_POLL_MILLIS, True, form, self.dashboard.load)

    def form(self):
        return self._form

    def start(self):
        self.dashboard.start()

    def show(self):
        self.start()
        self._form.show()
