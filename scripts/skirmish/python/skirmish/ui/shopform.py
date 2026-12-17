"""The shop. Gems and the Royal Pass are real-money purchases through the
platform store (``store``); arenas and emotes cost coins or gems and are
bought from the game's own server. Either way the server holds the wallet."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, Label
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codenameone.examples.skirmish.api import BuyDto, EquipDto

from skirmish.engage import store, telemetry
from skirmish.net import api, session
from skirmish.ui import nav, ui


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
                    # Signed out while the shop was loading.
                    return
                f.add(ui.wallet(session.user()))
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
        row.add(BorderLayout.CENTER, Label(item.name(), "ShopItemName"))
        if item.sku():
            if owned:
                row.add(BorderLayout.EAST, Label("Owned", "Owned"))
            else:
                row.add(BorderLayout.EAST, ui.button("Buy", "GemButton", "buy-" + item.id(), _storeBuy(item.sku())))
        elif owned:
            on = item.id() == wallet.arena()
            if item.id().startswith("arena-") and not on:
                row.add(BorderLayout.EAST, ui.button("Use", "StoneButton", "equip-" + item.id(), _equipper(item.id())))
            else:
                row.add(BorderLayout.EAST, Label("In use" if on else "Owned", "Owned"))
        else:
            price = (str(item.priceGems()) + " gems" if item.priceGems() > 0
                     else str(item.priceCoins()) + " coins")
            row.add(BorderLayout.EAST, ui.button(price, "PriceButton", "buy-" + item.id(), _buyer(item)))
        f.add(row)


def _storeBuy(sku):
    return lambda e: store.buy(sku)


def _equipper(id):
    return lambda e: _equip(id)


def _buyer(item):
    return lambda e: _buy(item)


def _buy(item):
    def bought(wallet):
        telemetry.itemBought(item.id(), "gems" if item.priceGems() > 0 else "coins")
        _again()

    api.shop().buy(BuyDto(item.id()), Net.to(bought, ui.failed))


def _equip(arena):
    api.shop().equip(EquipDto(arena), Net.to(lambda wallet: _again(), ui.failed))
