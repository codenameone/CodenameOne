"""The people this account has blocked."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage
from java.com.codename1.ui.layouts import BorderLayout

from parley import telemetry
from parley.net import api
from parley.ui import ui


def show(previous):
    form = ui.form("Blocked", "Blocked")
    ui.back(form, previous)
    page = ui.page()
    items = ui.itemList("blocked")
    page.add(items)
    form.add(BorderLayout.CENTER, page)
    form.show()
    _load(form, items)


def _load(form, items):
    def unblocked(username):
        telemetry.blocked(False)
        _load(form, items)

    def listed(blocked):
        items.removeAll()
        if len(blocked) == 0:
            items.add(ui.empty(FontImage.MATERIAL_BLOCK, "Nobody is blocked",
                               "Block someone from their chat's info screen."))
        for each in blocked:
            items.add(ui.person(
                each.displayName(), each.username(),
                ui.link("Unblock", "unblock-" + each.username(),
                        lambda e, c=each: api.contacts().unblock(c.username(), Net.to(
                            lambda gone: unblocked(c.username()), ui.fail)))))
        ui.refresh(form)

    api.contacts().blocked(Net.to(listed, ui.failed(items, lambda: _load(form, items))))
