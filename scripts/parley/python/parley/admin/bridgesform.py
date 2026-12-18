"""The chats linked to Telegram or WhatsApp."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BoxLayout

from parley.admin import panes as panesmod
from parley.net import api
from parley.ui import ui


class BridgesForm:
    def __init__(self, panes):
        self.panes = panes
        self.items = ui.itemList("bridges")
        top = Container(BoxLayout.y())
        top.setUIID("PlPage")
        top.add(ui.text("Messages in these chats are not end-to-end encrypted. Bridges are "
                        "off until the server is given a Telegram bot token or WhatsApp "
                        "Cloud API credentials.", "PlMuted"))
        panes.list("Bridges", "Bridges", panesmod.listed(top, self.items), self.load)

    def load(self):
        api.admin().bridges(Net.to(self.fill, ui.failed(self.items, self.load)))

    def fill(self, links):
        self.items.removeAll()
        if links is not None:
            for link in links:
                network = "WhatsApp" if link.network() == "WHATSAPP" else "Telegram"
                row = ui.row(FontImage.MATERIAL_LINK, link.label(),
                             network + ui.DOT + link.externalChat() + ui.DOT + ui.day(link.createdAt()), None)
                row.setName("bridge-" + str(link.id()))
                self.items.add(row)
        if self.items.getComponentCount() == 0:
            self.items.add(ui.empty(FontImage.MATERIAL_LINK_OFF, "No linked chats", None))
        self.panes.refresh()


def show(previous):
    BridgesForm(panesmod.phone(previous))
