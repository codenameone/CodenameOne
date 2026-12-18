"""One market: the price, its last day in candles, the order book, an
order ticket and the customer's open orders, refreshed every few seconds
while the screen is up."""
from java.com.codename1.ui import Button, Container, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.bastion.api import NewOrderDto

from bastion.money import amounts, assets
from bastion.net import api, net
from bastion.security import requestsigner
from bastion.ui import charts, devicesetup, lang, nav, ui

_DEPTH = 6
_REFRESH_MILLIS = 4000


def show(market, back):
    screen = nav.form(market.base() + " / " + market.quote(), back)
    ticker = Label(" ", "BnHeroAmount")
    spread = Label(" ", "BnHeroNote")
    hero = Container(BoxLayout.y(), "BnHero")
    hero.add(Label(lang.tr("Last price"), "BnHeroLabel"))
    hero.add(ticker)
    hero.add(spread)
    screen.add(hero)
    chart = Container(BoxLayout.y())
    screen.add(chart)
    _candles(market, chart)
    book = Container(BoxLayout.y())
    orders = Container(BoxLayout.y())

    def tick():
        _refresh(market, ticker, spread, book, orders)

    screen.add(ui.section("Order book"))
    screen.add(book)
    screen.add(ui.section("Place an order"))
    screen.add(_ticket(market, tick))
    screen.add(ui.section("Your open orders"))
    screen.add(orders)
    ui.show(screen, True)
    tick()
    UITimer.timer(_REFRESH_MILLIS, True, screen, tick)


def _refresh(market, ticker, spread, book, orders):
    def quiet(status, message):
        pass

    def gotTicker(t):
        last = t.lastPrice() if t.lastPrice() > 0 else t.indexPrice()
        ticker.setText(amounts.format(last, market.quote()))
        spread.setText(lang.tr("Bid {0} - Ask {1}", _price(t.bestBid(), market), _price(t.bestAsk(), market)))
        ticker.getParent().revalidate()

    api.exchange().ticker(market.id(), net.to(gotTicker, quiet))
    api.exchange().book(market.id(), net.to(lambda b: _fillBook(book, b, market), quiet))
    api.exchange().openOrders(net.to(lambda open_: _fillOrders(
        orders, open_, market, lambda: _refresh(market, ticker, spread, book, orders)), quiet))


def _candles(market, box):
    def got(candles):
        if len(candles) < 2:
            return
        q = float(amounts.pow10(assets.decimals(market.quote())))
        b = float(amounts.pow10(assets.decimals(market.base())))
        starts = [c.start() for c in candles]
        box.add(ui.section("Price, 24 hours"))
        box.add(charts.candles("price-chart", starts, [c.open() / q for c in candles],
                               [c.high() / q for c in candles], [c.low() / q for c in candles],
                               [c.close() / q for c in candles]))
        box.add(Label(lang.tr("Volume ({0})", market.base()), "BnChartCaption"))
        box.add(charts.bars("volume-chart", starts, [c.volume() / b for c in candles], "BnChartGrid"))
        if box.getComponentForm() is not None:
            box.getComponentForm().revalidate()

    api.insights().candles(market.id(), None, "24", net.to(got, lambda status, message: None))


def _price(units, market):
    return amounts.format(units, market.quote()) if units > 0 else "-"


def _fillBook(book, b, market):
    book.removeAll()
    asks = b.asks()
    bids = b.bids()
    if len(asks) == 0 and len(bids) == 0:
        book.add(ui.empty("The book is empty."))
    for at in range(min(_DEPTH, len(asks)) - 1, -1, -1):
        book.add(_level(asks[at], market, "BnAsk"))
    for at in range(min(_DEPTH, len(bids))):
        book.add(_level(bids[at], market, "BnBid"))
    book.revalidate()


def _level(level, market, uiid):
    row = Container(GridLayout(1, 2), "BnBookRow")
    row.add(Label(amounts.format(level.price(), market.quote()), uiid))
    row.add(Label(amounts.format(level.quantity(), market.base()), "BnBookQty"))
    return row


def _fillOrders(orders, open_, market, changed):
    orders.removeAll()
    anything = False
    for order in open_:
        if order.market() != market.id():
            continue
        anything = True
        what = lang.tr("Buy" if order.side() == "BUY" else "Sell") + " " + amounts.format(order.quantity(), market.base())
        detail = lang.tr("at {0}, {1} filled", _price(order.price(), market),
                         amounts.format(order.filled(), market.base()))
        row = Container(BorderLayout(), "BnRow")
        words = Container(BoxLayout.y())
        words.add(Label(what, "BnRowTitle"))
        words.add(Label(detail, "BnRowDetail"))
        row.add(BorderLayout.CENTER, words)
        row.add(BorderLayout.EAST, _cancelButton(order, changed))
        orders.add(row)
    if not anything:
        orders.add(ui.empty("No open orders in this market."))
    orders.revalidate()


def _cancelButton(order, changed):
    cancel = Button(lang.tr("Cancel"), "BnLink")

    def refused(status, message):
        cancel.setEnabled(True)
        ui.toast(message)

    def pressed(evt):
        cancel.setEnabled(False)
        api.exchange().cancel(order.id(), net.to(lambda done: changed(), refused))

    cancel.addActionListener(pressed)
    return cancel


def _ticket(market, placed):
    ticket = Container(BoxLayout.y(), "BnPanel")
    state = {"buy": True, "limit": True, "tried": None, "key": None}
    price = ui.field(lang.tr("Price in {0}", market.quote()), TextField.DECIMAL)
    quantity = ui.field(lang.tr("Amount of {0}", market.base()), TextField.DECIMAL)
    budget = ui.field(lang.tr("Spend, in {0}", market.quote()), TextField.DECIMAL)
    hint = Label(lang.tr("In steps of {0}", amounts.format(market.lot(), market.base())), "BnMuted")
    fields = Container(BoxLayout.y())

    def layout():
        fields.removeAll()
        if state["limit"]:
            fields.add(price)
            fields.add(quantity)
            fields.add(hint)
        elif state["buy"]:
            fields.add(budget)
        else:
            fields.add(quantity)
            fields.add(hint)
        fields.revalidate()

    def side(index):
        state["buy"] = index == 0
        layout()

    def kind(index):
        state["limit"] = index == 0
        layout()

    ticket.add(ui.segments(["Buy", "Sell"], 0, side))
    ticket.add(ui.segments(["Limit", "Market"], 0, kind))
    error = ui.error()
    place = ui.primary("Place order")
    ticket.add(fields)
    ticket.add(error)
    ticket.add(place)

    def done(result):
        place.setEnabled(True)
        state["tried"] = None
        quantity.setText("")
        budget.setText("")
        ui.toast(lang.tr("Order {0}", _status(result.status())))
        placed()

    def refused(status, message):
        place.setEnabled(True)
        ui.showError(error, lang.tr(message))

    def pressed(evt):
        ui.showError(error, None)
        new = order(market, state["buy"], state["limit"], price, quantity, budget, error)
        if new is None:
            return
        if not ui.confirm("Confirm order", _describe(new, market), "Place"):
            return
        if state["tried"] is None or not state["tried"].equals(new):
            state["tried"] = new
            state["key"] = requestsigner.idempotencyKey()
        place.setEnabled(False)
        key = state["key"]

        def attempt(retry):
            api.exchange().place(key, requestsigner.sign("POST", "/api/exchange/orders", key, new), new,
                                 net.to(done, retry))

        devicesetup.withDevice(attempt, refused)

    place.addActionListener(pressed)
    return ticket


def order(market, buy, limit, price, quantity, budget, error):
    """The order the ticket describes, or None (with the reason shown)."""
    side = "BUY" if buy else "SELL"
    if not limit and buy:
        spend = amounts.parse(budget.getText(), market.quote())
        if spend <= 0:
            ui.showError(error, lang.tr("Enter how much to spend."))
            return None
        return NewOrderDto(market.id(), side, "MARKET", 0, 0, spend)
    qty = amounts.parse(quantity.getText(), market.base())
    if qty <= 0 or qty % market.lot() != 0:
        ui.showError(error, lang.tr("Enter an amount in steps of {0}.", amounts.format(market.lot(), market.base())))
        return None
    if not limit:
        return NewOrderDto(market.id(), side, "MARKET", 0, qty, 0)
    at = amounts.parse(price.getText(), market.quote())
    if at <= 0:
        ui.showError(error, lang.tr("Enter a price."))
        return None
    return NewOrderDto(market.id(), side, "LIMIT", at, qty, 0)


def _describe(new, market):
    if new.budget() > 0:
        return lang.tr("Buy {0} at the best prices, spending up to {1}?", market.base(),
                       amounts.format(new.budget(), market.quote()))
    amount = amounts.format(new.quantity(), market.base())
    if new.price() == 0:
        return lang.tr("Sell {0} at the best prices?", amount)
    worth = amounts.format(amounts.value(new.quantity(), assets.decimals(market.base()), new.price()), market.quote())
    return lang.tr("Buy {0} at {1} (about {2})?" if new.side() == "BUY" else "Sell {0} at {1} (about {2})?",
                   amount, amounts.format(new.price(), market.quote()), worth)


def _status(status):
    if status == "FILLED":
        return lang.tr("filled")
    if status == "OPEN":
        return lang.tr("on the book")
    if status == "CANCELLED":
        return lang.tr("ended, the rest unfilled")
    return status


def tradeRow(trade, markets):
    base = trade.market()
    quote = "USD"
    for market in markets:
        if market.id() == trade.market():
            base = market.base()
            quote = market.quote()
    bought = trade.side() == "BUY"
    title = lang.tr("Bought {0}" if bought else "Sold {0}", amounts.format(trade.quantity(), base))
    detail = lang.tr("at {0}, fee {1}", amounts.format(trade.price(), quote),
                     amounts.format(trade.fee(), quote)) + " - " + ui.when(trade.createdAt())
    return ui.row(title, detail, ("-" if bought else "+") + amounts.format(trade.quote(), quote),
                  "BnAmountOut" if bought else "BnAmountIn", None)
