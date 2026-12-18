"""The shop: card backs to deal with, spare rebuys for the next run,
coins for real money, and coins for watching an ad. Everything is
granted by the server; this screen only asks."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Preferences
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Component, Container, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.tells.api import AdRewardDto, BuyDto, EquipDto
from java.java.lang import System

from tells.engage import ads, store
from tells.net import api, session
from tells.play import paint
from tells.ui import ui


def show():
    from tells.ui import nav
    f = ui.form("Shop", "shop")
    ui.desktopColumn(f)
    def leave():
        store.listen(None)
        nav.home()

    ui.back(f, leave)
    body = Container(BoxLayout.y())
    f.add(body)

    # Any real-money purchase turns the ads off, as the shop promises.
    # Restores after a sign-in grant nothing new; the listener is this
    # screen's alone and is dropped when it is left.
    def paid():
        Preferences.set("tells.paid", True)
        if f == CN.getCurrentForm():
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
    top.add(BorderLayout.WEST, ui.wallet(w.coins()))
    top.add(BorderLayout.EAST, Label(str(w.rebuys()) + " spare rebuys", "Muted"))
    body.add(top)
    reloader = Net.to(lambda after: ui.later(lambda: reload(body)), ui.failed)

    def rewarded():
        api.shop().adReward(AdRewardDto("ad-" + str(System.currentTimeMillis())), reloader)

    body.add(ui.button("Watch an ad for 15 coins", "Secondary", "adReward", lambda e: ads.rewarded(
        rewarded, lambda: ui.toast("No ad right now. Try again later."))))
    for item in items:
        row = Container(BorderLayout(), "Row")
        # Wraps rather than truncating: "Grandma's Doilies" beside a
        # price tag does not fit one line on a phone.
        name = SpanLabel(item.name())
        name.setTextUIID("ShopName")
        if item.id().startswith("back-"):
            # A card back shows itself, small, beside its name.
            h = CN.convertToPixels(9)
            name.setIcon(paint.back(item.id()).scaled(h * paint.CARD_W // paint.CARD_H, h))
            name.setGap(CN.convertToPixels(3))
            name.setIconValign(Component.CENTER)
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
    if item.kind() == "CARD_BACK" and owned:
        on = item.id() == w.cardBack()

        def equipped(after):
            session.refreshUser(lambda: None, ui.failed)
            reload(body)

        b = ui.secondary("In use" if on else "Use", "equip-" + item.id(), lambda e: api.shop().equip(
            EquipDto(item.id()), Net.to(lambda after: ui.later(lambda: equipped(after)), ui.failed)))
        b.setEnabled(not on)
        b.setUIID("PriceTagQuiet" if on else "PriceTag")
        return b
    b = ui.primary(str(item.priceCoins()) + " coins", "buy-" + item.id(), lambda e: api.shop().buy(
        BuyDto(item.id()), Net.to(lambda after: ui.later(lambda: reload(body)), ui.failed)))
    b.setEnabled(w.coins() >= item.priceCoins())
    b.setUIID("PriceTag")
    return b
