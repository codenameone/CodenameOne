# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.

"""``Payments``: saved cards, card setups and the holds, captures and
releases of deposits, over the configured processor.

The Java methods are separate transactions around the processor's calls: a
processor is never asked while a row is locked. The same boundaries are
``s.commit()`` here.
"""
import sys

from sqlalchemy import delete, func, select, update

from slate import clock, db, ids, services, web
from slate.domain import Appointment, PaymentCustomer, PaymentMethod, PaymentSetup, Profile
from slate.pay.payment_provider import PaymentDeclinedError
from slate.web import Status

CASH = "cash"
CASH_LABEL = "Cash"
OPEN_DEPOSITS = ("PENDING", "AUTHORIZED")
MAX_CARDS = 8
SETUP_MILLIS = 3600000
MAX_OPEN_SETUPS = 5


def _provider():
    return services.payments()


def config(currency):
    return {"provider": _provider().name(), "currency": currency}


# -- methods

def _card_dto(row, is_default=None):
    return {"id": row.id, "kind": "card", "brand": row.brand, "last4": row.last4, "expMonth": row.exp_month,
            "expYear": row.exp_year, "isDefault": bool(row.preferred) if is_default is None else is_default,
            "label": _label(row)}


def _cash(is_default):
    return {"id": CASH, "kind": "cash", "brand": "", "last4": "", "expMonth": 0, "expYear": 0,
            "isDefault": is_default, "label": CASH_LABEL}


def _label(row):
    return row.brand + " " + row.last4


def _cards(s, username):
    return list(s.scalars(select(PaymentMethod).where(PaymentMethod.username == username)
                          .order_by(PaymentMethod.created_at.asc(), PaymentMethod.id.asc())))


def methods(s, username):
    out = []
    marked = False
    for row in _cards(s, username):
        dto = _card_dto(row)
        marked = marked or dto["isDefault"]
        out.append(dto)
    out.append(_cash(not marked))
    return out


def default_method(s, username):
    row = s.scalar(select(PaymentMethod).where(PaymentMethod.username == username,
                                               PaymentMethod.preferred == 1).order_by(PaymentMethod.id))
    return CASH if row is None else row.id


def _count_cards(s, username):
    return s.scalar(select(func.count()).select_from(PaymentMethod).where(PaymentMethod.username == username))


def _unavailable(what, failed):
    sys.stderr.write("payment provider failed during %s: %s\n" % (what, failed))
    return Status(502, "Payments are unavailable right now")


def _refuse_too_many_setups(s, username):
    open_ = s.scalar(select(func.count()).select_from(PaymentSetup).where(
        PaymentSetup.username == username, PaymentSetup.completed == 0,
        PaymentSetup.created_at > clock.wall() - SETUP_MILLIS))
    if open_ >= MAX_OPEN_SETUPS:
        raise Status(429, "Too many cards are being added. Finish one, or try again later")


def sweep_setups(s):
    s.execute(delete(PaymentSetup).where(PaymentSetup.completed == 1))
    s.execute(delete(PaymentSetup).where(PaymentSetup.created_at < clock.wall() - 2 * SETUP_MILLIS))


def start_setup(s, username, display_name):
    provider = _provider()
    # read-only transaction
    if _count_cards(s, username) >= MAX_CARDS:
        raise Status(409, "Remove a card before adding another")
    # Refused before the processor is asked: every setup is a session made
    # there, so a loop of these would otherwise make sessions without end in
    # the service's name.
    _refuse_too_many_setups(s, username)
    row = s.get(PaymentCustomer, username)
    customer = None if row is None else row.reference
    s.commit()
    id_ = ids.next_id()
    try:
        if customer is None:
            created = provider.create_customer(username, display_name)
            customer = _keep_customer(s, username, created)
            if created != customer:
                # Not kept: the account was closed while the processor was
                # asked (its clean-up found no customer to delete, so this
                # one is ours to delete), or another request kept its own
                # first. Either way the record made here would otherwise
                # stay at the processor with the customer's name on it.
                _forget_quietly(provider, created)
            if customer is None:
                raise Status(404, "No such account")
        setup = provider.start_card_setup(customer, id_)
    except IOError as failed:
        raise _unavailable("card setup", failed)
    _keep_setup(s, username, id_, setup.reference)
    return {"id": id_, "hosted": setup.hosted, "url": setup.url}


def _keep_customer(s, username, reference):
    # Two first cards started together both find no row. Taking turns on the
    # account lets the second see the first's row and use it, where it would
    # otherwise insert a second and fail on the key. With no profile to hold
    # the account was closed meanwhile, and its clean-up has already run: a
    # row kept now would never be deleted.
    try:
        if db.hold(s, Profile, username) == 0:
            return None
        row = s.get(PaymentCustomer, username)
        if row is None:
            row = PaymentCustomer(username=username, reference=reference)
            s.add(row)
        out = row.reference
        s.commit()
        return out
    except Exception:
        s.rollback()
        raise


def _keep_setup(s, username, id_, reference):
    # As in keep_customer: an account closed while the processor was asked
    # gets no row its clean-up has already missed.
    try:
        if db.hold(s, Profile, username) == 0:
            raise Status(404, "No such account")
        # Counted again with the account held: several requests sent together
        # all pass the count made before the processor was asked.
        #
        # The session a refusal here leaves at the processor is not cleaned
        # up, on purpose. Its address is never answered, so nobody can open
        # it; a card entered there anyway could not be saved, because saving
        # claims this row and there is none; and the processor expires an
        # unfinished session by itself. Only the requests already past the
        # first count when the limit was reached can leave one, so a loop of
        # them still makes no more than a handful.
        _refuse_too_many_setups(s, username)
        s.add(PaymentSetup(id=id_, username=username, reference=reference, created_at=clock.wall(), completed=0))
        s.commit()
    except Exception:
        s.rollback()
        raise


def complete_setup(s, username, setup_id, typed):
    provider = _provider()
    references = _open_setup(s, username, setup_id)
    s.commit()
    try:
        card = provider.finish_card_setup(references[0], references[1], typed)
    except PaymentDeclinedError as declined:
        raise Status(402, str(declined))
    except IOError as failed:
        raise _unavailable("card setup", failed)
    try:
        out = _keep_card(s, username, setup_id, ids.next_id(), card)
        s.commit()
        return out
    except Status as refused:
        s.rollback()
        # The processor attached the card when the setup finished. Refused
        # here by the card limit -- two setups finishing together for the
        # last slot, or a slot filled meanwhile -- it has no row, so the
        # customer has nothing to remove it through: it is detached here
        # instead. The keep has rolled back by now, so this runs outside its
        # transaction and nothing undoes it.
        #
        # Undone after the fact rather than a slot reserved before the
        # processor is asked: a reservation is one more row with a life of
        # its own, given back when the processor declines, times out or the
        # server stops between the two, and swept when nothing gives it back.
        # A refusal is the rare case, and this costs only it.
        #
        # Only the limit's 409. The 404 is a setup claimed by a request sent
        # twice, whose other copy may have saved this very card.
        if refused.code == 409:
            _discard(provider, username, references[0], card)
        raise
    except Exception:
        s.rollback()
        raise


def _discard(provider, username, customer, card):
    try:
        provider.detach_card(customer, card.token)
    except IOError as failed:
        sys.stderr.write("a card refused for %s is still attached at the processor, as %s: %s\n"
                         % (username, card.token, failed))


def _open_setup(s, username, setup_id):
    setup = None
    if setup_id is not None and 0 < len(setup_id) <= 32:
        setup = s.scalar(select(PaymentSetup).where(PaymentSetup.id == setup_id, PaymentSetup.username == username))
    if setup is None or setup.completed or setup.created_at + SETUP_MILLIS < clock.wall():
        raise Status(404, "No such card setup")
    customer = s.get(PaymentCustomer, username)
    return ["" if customer is None else customer.reference, setup.reference]


def _keep_card(s, username, setup_id, id_, card):
    # Claimed with a conditional update, so a request sent twice saves the
    # card once.
    s.flush()
    claimed = s.execute(update(PaymentSetup).where(PaymentSetup.id == setup_id, PaymentSetup.completed == 0)
                        .values(completed=1)).rowcount
    if claimed != 1:
        raise Status(404, "No such card setup")
    # Counted again here, where the card is saved: starting a setup checks
    # the limit too, but several can be started while there is room for one.
    # The account's row at the processor is written first, so two setups
    # finishing together take turns and the second counts the first one's
    # card. Refusing rolls the claim back with everything else.
    db.hold(s, PaymentCustomer, username)
    if _count_cards(s, username) >= MAX_CARDS:
        raise Status(409, "Remove a card before adding another")
    first = s.scalar(select(PaymentMethod).where(PaymentMethod.username == username,
                                                 PaymentMethod.preferred == 1)) is None
    # Cards are listed in the order they were added, and two added in the
    # same millisecond would have no order: the later is stamped after the
    # one before it.
    newest = s.scalar(select(func.max(PaymentMethod.created_at)).where(PaymentMethod.username == username))
    now = clock.wall()
    after = 0 if newest is None else newest + 1
    row = PaymentMethod(id=id_, username=username, brand=_cut(card.brand, 24), last4=_cut(card.last4, 4),
                        exp_month=card.exp_month, exp_year=card.exp_year, token=card.token,
                        preferred=1 if first else 0, created_at=after if after > now else now)
    s.add(row)
    s.flush()
    return _card_dto(row)


def make_default(s, username, id_):
    # One at a time for an account: two choices made together would each
    # clear the cards it had read and mark its own, and leave two marked.
    db.hold(s, Profile, username)
    chosen = None if id_ == CASH else _owned(s, username, id_)
    # The cards are few, and each is written only if its mark changed.
    for row in _cards(s, username):
        row.preferred = 1 if chosen is not None and row.id == chosen.id else 0
    if chosen is None:
        return _cash(True)
    chosen.preferred = 1
    return _card_dto(chosen)


def remove(s, username, id_):
    if id_ == CASH:
        raise Status(400, "Cash is always available")
    # Bookings holds the same row as it places a deposit hold, so a hold and a
    # removal sent together take turns: either the hold is there to be seen
    # below, or it no longer finds the card.
    db.hold(s, Profile, username)
    row = _owned(s, username, id_)
    # What is answered is the card as it was, no longer anyone's default.
    dto = _card_dto(row, False)
    # A deposit held, or still to be held, on the card is taken or let go
    # through it; with the card gone neither could be done.
    if s.scalar(select(func.count()).select_from(Appointment).where(
            Appointment.client == username, Appointment.method_id == id_,
            Appointment.payment_state.in_(OPEN_DEPOSITS))) > 0:
        raise Status(409, "That card holds a deposit for a booking. Cancel or finish it first")
    customer = s.get(PaymentCustomer, username)
    if customer is not None and len(customer.reference) > 0:
        try:
            _provider().detach_card(customer.reference, row.token)
        except IOError as failed:
            raise _unavailable("card removal", failed)
    s.delete(row)
    s.flush()
    return dto


def choose(s, username, wanted):
    id_ = default_method(s, username) if wanted is None or len(wanted.strip()) == 0 else wanted.strip()
    if id_ == CASH:
        return [CASH, CASH_LABEL]
    row = _card(s, username, id_)
    if row is None:
        raise Status(400, "Choose a way to pay")
    return [id_, _label(row)]


def forget(s, username):
    if s.scalar(select(func.count()).select_from(Appointment).where(
            Appointment.client == username, Appointment.payment_state.in_(OPEN_DEPOSITS))) > 0:
        raise Status(409, "A deposit is still held for a booking. Cancel or finish it first")
    customer = s.get(PaymentCustomer, username)
    reference = "" if customer is None else customer.reference
    s.execute(delete(PaymentMethod).where(PaymentMethod.username == username))
    s.execute(delete(PaymentSetup).where(PaymentSetup.username == username))
    s.execute(delete(PaymentCustomer).where(PaymentCustomer.username == username))
    if reference is not None and len(reference) > 0:
        _provider().forget_customer(reference)


# -- internals

def charge(s, key, username, method_id, amount_cents, currency, description):
    references = _chargeable(s, username, method_id)
    if references is None:
        raise PaymentDeclinedError("The card is no longer on the account")
    return _cut(_provider().charge(key, references[0], references[1], amount_cents, currency, description), 64)


def authorize(s, key, username, method_id, amount_cents, currency, description):
    references = _chargeable(s, username, method_id)
    if references is None:
        raise PaymentDeclinedError("The card is no longer on the account")
    return _cut(_provider().authorize(key, references[0], references[1], amount_cents, currency, description), 64)


def capture(reference, amount_cents):
    _provider().capture(reference, amount_cents)


def release(reference):
    _provider().release(reference)


def _chargeable(s, username, method_id):
    method = _card(s, username, method_id)
    customer = s.get(PaymentCustomer, username)
    if method is None or customer is None:
        return None
    return [customer.reference, method.token]


def _owned(s, username, id_):
    row = _card(s, username, id_)
    if row is None:
        # Someone else's card is told apart from no card by nobody.
        raise Status(404, "No such payment method")
    return row


def _card(s, username, id_):
    if id_ is None or len(id_) == 0 or len(id_) > 32:
        return None
    return s.scalar(select(PaymentMethod).where(PaymentMethod.id == id_, PaymentMethod.username == username))


def _cut(text, limit):
    return text[:limit] if len(text) > limit else text


def _forget_quietly(provider, reference):
    try:
        provider.forget_customer(reference)
    except IOError as failed:
        sys.stderr.write("could not delete an unused payment customer: %s\n" % failed)
