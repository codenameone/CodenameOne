"""The shop: papers to cut the quill from, spare erasers for the next run,
ink coins for real money, and coins for watching an ad. Everything is
granted by the server; this screen only asks."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Preferences
from java.com.codename1.ui import Container, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.papercut.api import AdRewardDto, BuyDto, EquipDto
from java.java.lang import System

from papercut.engage import ads, store
from papercut.net import api, session
from papercut.ui import ui


def show():
    from papercut.ui import nav
    f = ui.form("Shop", "shop")
    ui.desktopColumn(f)
    ui.back(f, nav.home)
    body = Container(BoxLayout.y())
    f.add(body)

    def paid():
        Preferences.set("papercut.paid", True)
        reload(body)

    store.listen(lambda wallet: ui.later(paid))
    reload(body)
    f.show()


def reload(body):
    api.shop().wallet(Net.to(lambda wallet: api.shop().items(
        Net.to(lambda items: ui.later(lambda: _fill(body, wallet, items)), ui.failed)), ui.failed))


def _fill(body, w, items):
    body.removeAll()
    top = Container(BorderLayout(), "Card")
    top.add(BorderLayout.WEST, ui.wallet(w.inkCoins()))
    top.add(BorderLayout.EAST, Label(str(w.erasers()) + " spare erasers", "Muted"))
    body.add(top)
    reloader = Net.to(lambda after: ui.later(lambda: reload(body)), ui.failed)

    def rewarded():
        api.shop().adReward(AdRewardDto("ad-" + str(System.currentTimeMillis())), reloader)

    body.add(ui.button("Watch an ad for 15 ink", "Secondary", "adReward", lambda e: ads.rewarded(
        rewarded, lambda: ui.toast("No ad right now. Try again later."))))
    for item in items:
        row = Container(BorderLayout(), "Row")
        name = Label(item.name())
        if item.colour() is not None and item.colour().startswith("#"):
            c = int(item.colour()[1:], 16)
            # The paper's own colour, unless it is too pale to read on the card.
            lum = ((c >> 16) & 0xff) * 3 + ((c >> 8) & 0xff) * 6 + (c & 0xff)
            if lum < 2000:
                name.getAllStyles().setFgColor(c)
        row.add(BorderLayout.CENTER, name)
        row.add(BorderLayout.EAST, _action(body, w, item))
        body.add(row)
    body.revalidate()


def _action(body, w, item):
    if item.sku() is not None and len(item.sku()) > 0:
        price = store.price(item.sku())
        return ui.primary("Buy" if price is None else price, "buy-" + item.id(),
                          lambda e: store.buy(item.sku()))
    owned = w.owned() is not None and w.owned().contains(item.id())
    if item.kind() == "QUILL" and owned:
        on = item.id() == w.quill()

        def equipped(after):
            session.refreshUser(lambda: None, ui.failed)
            reload(body)

        b = ui.secondary("In use" if on else "Use", "equip-" + item.id(), lambda e: api.shop().equip(
            EquipDto(item.id()), Net.to(lambda after: ui.later(lambda: equipped(after)), ui.failed)))
        b.setEnabled(not on)
        return b
    b = ui.primary(str(item.priceCoins()) + " ink", "buy-" + item.id(), lambda e: api.shop().buy(
        BuyDto(item.id()), Net.to(lambda after: ui.later(lambda: reload(body)), ui.failed)))
    b.setEnabled(w.inkCoins() >= item.priceCoins())
    return b
