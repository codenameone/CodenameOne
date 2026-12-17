"""The exchange: the markets, and the customer's trades."""
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BoxLayout

from bastion.money import amounts
from bastion.net import api, net
from bastion.ui import lang, marketform, nav, ui


def show(back):
    screen = nav.form("Exchange", back)
    content = Container(BoxLayout.y())
    screen.add(content)
    ui.show(screen, True)
    _load(content, back)


def _load(content, back):
    ui.loading(content)

    def gotMarkets(markets):
        api.exchange().trades(net.to(lambda trades: _fill(content, markets, trades, back),
                                     lambda status, message: _fill(content, markets, None, back)))

    api.exchange().markets(net.to(gotMarkets, lambda status, message: ui.failed(
        content, message, lambda: _load(content, back))))


def _fill(content, markets, trades, back):
    content.removeAll()
    content.add(ui.section("Markets"))
    if len(markets) == 0:
        content.add(ui.empty("No markets are open."))
    for market in markets:
        shown = market.lastPrice() if market.lastPrice() > 0 else market.indexPrice()
        content.add(ui.row(market.base() + " / " + market.quote(),
                           lang.tr("Index {0}", amounts.format(market.indexPrice(), market.quote())),
                           amounts.format(shown, market.quote()), "BnRowValue", _opener(market, back)))
    if trades is not None:
        content.add(ui.section("Your trades"))
        if len(trades) == 0:
            content.add(ui.empty("You have not traded yet."))
        for trade in trades:
            content.add(marketform.tradeRow(trade, markets))
    content.revalidate()


def _opener(market, back):
    return lambda: marketform.show(market, lambda: show(back))
