"""The shop: runners and trails for coins or gems, gem packs and the Royal
Pass for money. Spending is decided by the server, which answers with the
wallet as it now stands."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CN, Container, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codenameone.examples.dash.api import BuyDto, EquipDto

from dash.engage import store, telemetry
from dash.net import api, session
from dash.ui import kit, nav, ui


def _again():
    session.refreshUser(lambda: ui.later(show), ui.failed)


def show():
    f = ui.form("Shop", "shop")
    ui.back(f, nav.home)

    def granted(wallet):
        ui.toast("Purchase complete")
        _again()

    store.listen(granted)

    def gotWallet(wallet):
        def gotItems(items):
            def fill():
                if session.user() is None:
                    return
                f.add(ui.wallet(trophies=session.user().trophies(), coins=wallet.coins(), gems=wallet.gems()))
                _fill(f, items, wallet)
                f.revalidate()
            ui.later(fill)
        api.shop().items(Net.to(gotItems, ui.failed))

    api.shop().wallet(Net.to(gotWallet, ui.failed))
    f.show()


def _fill(f, items, wallet):
    for item in items:
        owned = wallet.owned() is not None and item.id() in wallet.owned()
        row = Container(BorderLayout())
        row.setUIID("ShopItem")
        row.add(BorderLayout.WEST, Label(kit.shopArt(item.id(), CN.convertToPixels(13)), "ShopArt"))
        text = Container(BoxLayout.y())
        text.add(ui.text(item.name(), "ShopItemName"))
        text.add(Label(_kindOf(item), "ShopItemKind"))
        row.add(BorderLayout.CENTER, text)
        if item.sku():
            if owned:
                row.add(BorderLayout.EAST, FlowLayout.encloseMiddle(Label("Owned", "Owned")))
            else:
                price = store.price(item.sku())
                row.add(BorderLayout.EAST, FlowLayout.encloseMiddle(ui.button(
                    "Buy" if price is None else price, "GemButton", "buy-" + item.id(), _storeBuy(item.sku()))))
        elif owned:
            on = item.id() == wallet.outfit()
            if item.id().startswith("trail-") and not on:
                action = ui.button("Use", "GhostButton", "equip-" + item.id(), _equipper(item.id()))
            else:
                action = Label("In use" if on else "Owned", "Owned")
            row.add(BorderLayout.EAST, FlowLayout.encloseMiddle(action))
        else:
            price = (str(item.priceGems()) + " gems" if item.priceGems() > 0
                     else str(item.priceCoins()) + " coins")
            row.add(BorderLayout.EAST, FlowLayout.encloseMiddle(ui.button(price, "PriceButton", "buy-" + item.id(),
                                                                          _buyer(item))))
        f.add(row)


def _storeBuy(sku):
    return lambda e: store.buy(sku)


def _equipper(id):
    return lambda e: _equip(id)


def _buyer(item):
    return lambda e: _buy(item)


def _kindOf(item):
    id = item.id()
    if id.startswith("runner-"):
        return "RUNNER"
    if id.startswith("trail-"):
        return "TRAIL"
    if id == "gems-500":
        return "BEST VALUE"
    if id.startswith("gems-"):
        return "GEM PACK"
    return "SEASON PASS" if item.sku() else "ITEM"


def _buy(item):
    def bought(wallet):
        telemetry.itemBought(item.id(), "gems" if item.priceGems() > 0 else "coins")
        _again()

    api.shop().buy(BuyDto(item.id()), Net.to(bought, ui.failed))


def _equip(outfit):
    api.shop().equip(EquipDto(outfit), Net.to(lambda wallet: _again(), ui.failed))
