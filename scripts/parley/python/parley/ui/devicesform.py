"""The devices this account is signed in on."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage
from java.com.codename1.ui.layouts import BorderLayout

from parley.crypto import identity
from parley.net import api
from parley.ui import ui


def show(previous):
    form = ui.form("Linked devices", "Devices")
    ui.back(form, previous)
    page = ui.page()
    items = ui.itemList("devices")
    page.add(ui.text("Messages are encrypted for each of these separately. Sign in on a new phone or in a "
                     "browser and it appears here; it sees what is sent from then on, not what came "
                     "before.", "PlMuted"))
    page.add(items)
    form.add(BorderLayout.CENTER, page)
    form.show()
    _load(form, items)


def _load(form, items):
    def listed(devices):
        items.removeAll()
        for device in devices:
            mine = device.id() == identity.deviceId()
            detail = ("This device" + ui.DOT if mine else "") + "Last active " + ui.when(device.lastSeenAt())
            platform = device.platform()
            if platform == "HTML5":
                glyph = FontImage.MATERIAL_LANGUAGE
            elif platform == "ios" or platform == "and":
                glyph = FontImage.MATERIAL_SMARTPHONE
            else:
                glyph = FontImage.MATERIAL_COMPUTER
            unlink = None if mine else ui.link(
                "Unlink", "unlink-" + device.id(),
                lambda e, d=device: api.devices().unlink(d.id(), Net.to(lambda gone: _load(form, items), ui.fail)))
            items.add(ui.row(glyph, device.name(), detail, unlink))
        ui.refresh(form)

    api.devices().list(Net.to(listed, ui.failed(items, lambda: _load(form, items))))
