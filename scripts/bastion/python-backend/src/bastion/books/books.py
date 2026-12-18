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
#
"""``Books``: the bank's accounting read from the ledger -- the journal,
the general ledger, T-accounts, the trial balance, the balance sheet, the
income statement, reconciliation, volume and the closing of periods.

The statements are sums over postings in plain SQL, grouped by account
kind and asset; the chart (``chart.py``) names each kind. Money is never
converted between assets except for the USD column, which uses the same
prices as the limits.
"""
from sqlalchemy import text

from bastion import clock, ids
from bastion.audit import audit
from bastion.books import chart
from bastion.domain import LedgerAccount
from bastion.ledger import ledger
from bastion.money import money

DAY = 86400000
LEDGER_LINES = 2000
UNPRICED = -1

_HEAD = "SELECT id, created_at, kind, initiator, memo FROM journal_entry "
_LINE_COLUMNS = ("SELECT p.entry_id AS entry_id, p.account_id AS account_id, p.amount AS amount, "
                 "p.created_at AS created_at, a.kind AS kind, a.asset AS asset, a.owner AS owner, "
                 "e.kind AS ekind, e.memo AS memo FROM posting p JOIN ledger_account a ON a.id = p.account_id "
                 "JOIN journal_entry e ON e.id = p.entry_id ")


def rows(s, sql, params=None):
    return [dict(r) for r in s.execute(text(sql), params or {}).mappings()]


def num(r, key):
    v = r.get(key)
    if v is None:
        return 0
    if isinstance(v, (int, float)) and not isinstance(v, bool):
        return int(v)
    t = str(v).strip()
    if not t:
        return 0
    dot = t.find(".")
    return int(t if dot < 0 else t[:dot])


def st(r, key):
    v = r.get(key)
    return "" if v is None else str(v)


def _in(prefix, values, params):
    names = []
    for i, v in enumerate(values):
        params["%s%d" % (prefix, i)] = v
        names.append(":%s%d" % (prefix, i))
    return ", ".join(names)


def journal(s, frm, to, limit):
    heads = rows(s, _HEAD + "WHERE created_at >= :f AND created_at <= :t ORDER BY created_at DESC, id DESC "
                 "LIMIT %d" % limit, {"f": frm, "t": to})
    return _with_legs(s, heads)


def journal_after(s, after_at, after_id, to, limit):
    heads = rows(s, _HEAD + "WHERE created_at <= :t AND (created_at > :a OR (created_at = :a2 AND id > :i)) "
                 "ORDER BY created_at ASC, id ASC LIMIT %d" % limit,
                 {"t": to, "a": after_at, "a2": after_at, "i": after_id})
    return _with_legs(s, heads)


def entry(s, entry_id):
    heads = rows(s, _HEAD + "WHERE id = :i", {"i": entry_id})
    if not heads:
        raise ids.refused(404, "no-such-entry", "No such journal entry")
    return _with_legs(s, heads)[0]


def _account_name(r):
    owner = st(r, "owner")
    kind = st(r, "kind")
    return chart.name(kind) if owner == ledger.BANK else chart.name(kind) + " - " + owner


def _with_legs(s, heads):
    if not heads:
        return []
    entry_ids = [st(h, "id") for h in heads]
    params = {}
    within = _in("e", entry_ids, params)
    legs = {}
    for r in rows(s, "SELECT p.entry_id AS entry_id, p.account_id AS account_id, p.amount AS amount, "
                     "a.kind AS kind, a.asset AS asset, a.owner AS owner, a.name AS name FROM posting p "
                     "JOIN ledger_account a ON a.id = p.account_id WHERE p.entry_id IN (" + within + ") "
                     "ORDER BY p.amount ASC, p.id ASC", params):
        amount = num(r, "amount")
        legs.setdefault(st(r, "entry_id"), []).append({
            "accountId": st(r, "account_id"), "code": chart.code(st(r, "kind")), "accountName": _account_name(r),
            "owner": st(r, "owner"), "asset": st(r, "asset"), "debit": chart.debit(amount),
            "credit": chart.credit(amount)})
    params = {}
    a = _in("a", entry_ids, params)
    b = _in("b", entry_ids, params)
    reverses = {}
    reversed_by = {}
    for r in rows(s, "SELECT entry_id, reversed_by FROM reversal WHERE entry_id IN (" + a
                     + ") OR reversed_by IN (" + b + ")", params):
        reverses[st(r, "reversed_by")] = st(r, "entry_id")
        reversed_by[st(r, "entry_id")] = st(r, "reversed_by")
    return [{"id": st(h, "id"), "at": num(h, "created_at"), "kind": st(h, "kind"), "initiator": st(h, "initiator"),
             "memo": st(h, "memo"), "reverses": reverses.get(st(h, "id"), ""),
             "reversedBy": reversed_by.get(st(h, "id"), ""), "legs": legs.get(st(h, "id"), [])} for h in heads]


def _lines(found, kind, opening_net):
    out = []
    net = opening_net
    for r in found:
        amount = num(r, "amount")
        net += amount
        out.append({"entryId": st(r, "entry_id"), "at": num(r, "created_at"), "kind": st(r, "ekind"),
                    "memo": st(r, "memo"), "accountId": st(r, "account_id"), "owner": st(r, "owner"),
                    "code": chart.code(kind), "asset": st(r, "asset"), "debit": chart.debit(amount),
                    "credit": chart.credit(amount), "balance": chart.normal(kind, net)})
    return out


def _window(s, where, params, frm, to, kind):
    p = dict(params)
    p["f"] = frm
    opening = num((rows(s, "SELECT COALESCE(SUM(p.amount), 0) AS t " + where + " AND p.created_at < :f", p)
                   or [{}])[0], "t")
    p["t"] = to
    sums = (rows(s, "SELECT COALESCE(SUM(CASE WHEN p.amount < 0 THEN -p.amount ELSE 0 END), 0) AS dr, "
                    "COALESCE(SUM(CASE WHEN p.amount > 0 THEN p.amount ELSE 0 END), 0) AS cr, COUNT(*) AS n "
                 + where + " AND p.created_at >= :f AND p.created_at <= :t", p) or [{}])[0]
    debits = num(sums, "dr")
    credits = num(sums, "cr")
    truncated = num(sums, "n") > LEDGER_LINES
    newest = rows(s, _LINE_COLUMNS + where[where.index("WHERE"):] + " AND p.created_at >= :f "
                  "AND p.created_at <= :t ORDER BY p.created_at DESC, p.id DESC LIMIT %d" % LEDGER_LINES, p)
    ascending = list(reversed(newest))
    listed = sum(num(r, "amount") for r in ascending)
    closing_net = opening - debits + credits
    return opening, debits, credits, truncated, _lines(ascending, kind, closing_net - listed)


def general_ledger(s, account_code, asset, frm, to):
    kind = chart.kind_of(account_code)
    if kind is None:
        raise ids.refused(404, "no-such-account", "No such account")
    ledger.asset(s, asset)
    opening, debits, credits, truncated, lines = _window(
        s, "FROM posting p JOIN ledger_account a ON a.id = p.account_id WHERE a.kind = :k AND a.asset = :s",
        {"k": kind, "s": asset}, frm, to, kind)
    return {"code": account_code, "asset": asset, "from": frm, "to": to,
            "openingBalance": chart.normal(kind, opening), "lines": lines, "totalDebits": debits,
            "totalCredits": credits, "closingBalance": chart.normal(kind, opening - debits + credits),
            "truncated": truncated}


def t_account(s, account_id, frm, to):
    account = None if account_id is None else s.get(LedgerAccount, account_id)
    if account is None:
        raise ids.refused(404, "no-such-account", "No such account")
    kind = account.kind
    opening, debits, credits, truncated, lines = _window(
        s, "FROM posting p JOIN ledger_account a ON a.id = p.account_id WHERE p.account_id = :i",
        {"i": account_id}, frm, to, kind)
    cls = chart.class_of(kind)
    return {"accountId": account_id, "code": chart.code(kind), "name": chart.name(kind) + " - " + account.name,
            "accountClass": cls, "normalBalance": chart.normal_of(cls), "asset": account.asset, "from": frm,
            "to": to, "openingBalance": chart.normal(kind, opening),
            "debits": [x for x in lines if x["debit"] > 0], "credits": [x for x in lines if not x["debit"] > 0],
            "totalDebits": debits, "totalCredits": credits,
            "closingBalance": chart.normal(kind, opening - debits + credits), "truncated": truncated}


def _balances(s, as_of):
    return rows(s, "SELECT a.kind AS kind, a.asset AS asset, SUM(p.amount) AS net FROM posting p "
                   "JOIN ledger_account a ON a.id = p.account_id WHERE p.created_at <= :t GROUP BY a.kind, a.asset",
                {"t": as_of})


def _by_asset_code(line):
    return (line["asset"], line["code"])


def trial_balance(s, as_of):
    totals = {}
    lines = []
    for r in _balances(s, as_of):
        kind = st(r, "kind")
        asset = st(r, "asset")
        net = num(r, "net")
        t = totals.setdefault(asset, [0, 0])
        t[0] += chart.debit(net)
        t[1] += chart.credit(net)
        lines.append({"code": chart.code(kind), "name": chart.name(kind), "accountClass": chart.class_of(kind),
                      "asset": asset, "debit": chart.debit(net), "credit": chart.credit(net)})
    lines.sort(key=_by_asset_code)
    sums = []
    balanced = True
    for asset in sorted(totals):
        t = totals[asset]
        ok = t[0] == t[1]
        balanced = balanced and ok
        sums.append({"asset": asset, "debits": t[0], "credits": t[1], "balanced": ok})
    return {"asOf": as_of, "lines": lines, "totals": sums, "balanced": balanced}


def balance_sheet(s, as_of):
    lines = []
    per_asset = {}
    total_usd = 0
    for r in _balances(s, as_of):
        kind = st(r, "kind")
        asset = st(r, "asset")
        net = num(r, "net")
        t = per_asset.setdefault(asset, [0, 0, 0, 0])
        cls = chart.class_of(kind)
        amount = chart.normal(kind, net)
        if cls == chart.REVENUE:
            t[3] += amount
            continue
        if cls == chart.EXPENSE:
            t[3] -= amount
            continue
        section = "ASSETS" if cls == chart.ASSET else "LIABILITIES" if cls == chart.LIABILITY else "EQUITY"
        t[0 if cls == chart.ASSET else 1 if cls == chart.LIABILITY else 2] += amount
        v = usd(s, asset, amount)
        if cls == chart.ASSET:
            total_usd += v
        lines.append({"section": section, "code": chart.code(kind), "name": chart.name(kind), "asset": asset,
                      "amount": amount, "usdCents": v})
    totals = []
    balanced = True
    for asset in sorted(per_asset):
        t = per_asset[asset]
        if t[3] != 0:
            lines.append({"section": "EQUITY", "code": "3900", "name": "Current period earnings", "asset": asset,
                          "amount": t[3], "usdCents": usd(s, asset, t[3])})
        totals.append({"asset": asset, "section": "ASSETS", "amount": t[0], "usdCents": usd(s, asset, t[0])})
        totals.append({"asset": asset, "section": "LIABILITIES", "amount": t[1], "usdCents": usd(s, asset, t[1])})
        totals.append({"asset": asset, "section": "EQUITY", "amount": t[2] + t[3],
                       "usdCents": usd(s, asset, t[2] + t[3])})
        totals.append({"asset": asset, "section": "CURRENT_EARNINGS", "amount": t[3],
                       "usdCents": usd(s, asset, t[3])})
        balanced = balanced and t[0] == t[1] + t[2] + t[3]
    lines.sort(key=_by_asset_code)
    return {"asOf": as_of, "lines": lines, "totals": totals, "totalAssetsUsdCents": total_usd,
            "balanced": balanced}


def income_statement(s, frm, to):
    lines = []
    per_asset = {}
    net_usd = 0
    for r in rows(s, "SELECT a.kind AS kind, a.asset AS asset, SUM(p.amount) AS net FROM posting p "
                     "JOIN ledger_account a ON a.id = p.account_id JOIN journal_entry e ON e.id = p.entry_id "
                     "WHERE p.created_at >= :f AND p.created_at <= :t AND e.kind <> :c GROUP BY a.kind, a.asset",
                  {"f": frm, "t": to, "c": ledger.CLOSING}):
        kind = st(r, "kind")
        if not chart.is_nominal(kind):
            continue
        asset = st(r, "asset")
        amount = chart.normal(kind, num(r, "net"))
        revenue = chart.class_of(kind) == chart.REVENUE
        t = per_asset.setdefault(asset, [0, 0])
        t[0 if revenue else 1] += amount
        lines.append({"section": "REVENUE" if revenue else "EXPENSES", "code": chart.code(kind),
                      "name": chart.name(kind), "asset": asset, "amount": amount, "usdCents": usd(s, asset, amount)})
    totals = []
    for asset in sorted(per_asset):
        t = per_asset[asset]
        totals.append({"asset": asset, "section": "REVENUE", "amount": t[0], "usdCents": usd(s, asset, t[0])})
        totals.append({"asset": asset, "section": "EXPENSES", "amount": t[1], "usdCents": usd(s, asset, t[1])})
        net = t[0] - t[1]
        v = usd(s, asset, net)
        net_usd += v
        totals.append({"asset": asset, "section": "NET_INCOME", "amount": net, "usdCents": v})
    lines.sort(key=_by_asset_code)
    return {"from": frm, "to": to, "lines": lines, "totals": totals, "netIncomeUsdCents": net_usd}


def reconcile(s):
    breaks = []
    controls = {}
    for r in rows(s, "SELECT a.id AS id, a.kind AS kind, a.asset AS asset, a.balance AS balance, "
                     "COALESCE(SUM(p.amount), 0) AS total FROM ledger_account a LEFT JOIN posting p "
                     "ON p.account_id = a.id GROUP BY a.id, a.kind, a.asset, a.balance"):
        kind = st(r, "kind")
        asset = st(r, "asset")
        kept = num(r, "balance")
        posted = num(r, "total")
        if kept != posted:
            breaks.append({"type": "CACHED_BALANCE", "asset": asset, "reference": st(r, "id"), "expected": posted,
                           "actual": kept, "difference": kept - posted})
        if ledger.is_customer(kind):
            c = controls.setdefault(asset + "|" + chart.code(kind), [0, 0])
            c[0] += posted
            c[1] += kept
    out = []
    for key in sorted(controls):
        asset, account_code = key.split("|", 1)
        control, sub = controls[key]
        out.append({"asset": asset, "code": account_code, "name": chart.name(chart.kind_of(account_code)),
                    "control": control, "subledger": sub, "difference": sub - control})
        if control != sub:
            breaks.append({"type": "CONTROL", "asset": asset, "reference": account_code, "expected": control,
                           "actual": sub, "difference": sub - control})
    for r in rows(s, "SELECT entry_id, asset, SUM(amount) AS total FROM posting GROUP BY entry_id, asset "
                     "HAVING SUM(amount) <> 0"):
        total = num(r, "total")
        breaks.append({"type": "UNBALANCED_ENTRY", "asset": st(r, "asset"), "reference": st(r, "entry_id"),
                       "expected": 0, "actual": total, "difference": total})
    return {"at": clock.wall(), "clean": not breaks, "controls": out, "breaks": breaks}


def day(ms):
    return (ms // DAY) * DAY


def volume(s, days):
    today = day(clock.wall())
    start = today - (days - 1) * DAY
    buckets = {}
    last_entry = {}
    per_day = {}
    for r in rows(s, "SELECT p.entry_id AS entry_id, p.asset AS asset, p.amount AS amount, "
                     "p.created_at AS created_at FROM posting p JOIN journal_entry e ON e.id = p.entry_id "
                     "WHERE p.created_at >= :s AND p.amount > 0 AND e.kind <> 'ORDER_HOLD' "
                     "AND e.kind <> 'ORDER_RELEASE' ORDER BY p.entry_id", {"s": start}):
        d = day(num(r, "created_at"))
        key = (d, st(r, "asset"))
        b = buckets.setdefault(key, [0, 0])
        e = st(r, "entry_id")
        per_day.setdefault(d, set()).add(e)
        if last_entry.get(key) != e:
            b[0] += 1
            last_entry[key] = e
        b[1] += num(r, "amount")
    return [{"day": k[0], "asset": k[1], "entries": buckets[k][0], "dayEntries": len(per_day[k[0]]),
             "volume": buckets[k][1]} for k in sorted(buckets, key=lambda k: ("%020d" % k[0], k[1]))]


def _period(r):
    entries = [x for x in st(r, "entries").split(",") if x]
    return {"seq": num(r, "seq"), "closedThrough": num(r, "closed_through"), "closedBy": st(r, "closed_by"),
            "closedAt": num(r, "closed_at"), "entries": entries}


def periods(s):
    return [_period(r) for r in rows(s, "SELECT seq, closed_through, closed_by, closed_at, entries "
                                        "FROM period_close ORDER BY seq DESC")]


def close(s, admin, through):
    last = ledger.closed_through(s)
    if through <= last or through >= clock.wall():
        raise ids.refused(400, "period-end-past-last-close",
                          "A period must end in the past, after the last one closed")
    seq = num((rows(s, "SELECT COALESCE(MAX(seq), 0) AS s FROM period_close") or [{}])[0], "s") + 1
    per_asset = {}
    retained = {}
    for r in rows(s, "SELECT a.id AS id, a.kind AS kind, a.asset AS asset, SUM(p.amount) AS net FROM posting p "
                     "JOIN ledger_account a ON a.id = p.account_id WHERE p.created_at <= :t "
                     "GROUP BY a.id, a.kind, a.asset", {"t": through}):
        kind = st(r, "kind")
        net = num(r, "net")
        if not chart.is_nominal(kind) or net == 0:
            continue
        asset = st(r, "asset")
        per_asset.setdefault(asset, []).append((st(r, "id"), -net))
        retained[asset] = retained.get(asset, 0) + net
    posted = []
    for asset in sorted(per_asset):
        legs = per_asset[asset]
        to_retained = retained[asset]
        if to_retained != 0:
            legs.append((ledger.system(s, asset, ledger.SYS_RETAINED).id, to_retained))
        if len(legs) < 2:
            continue
        e = ledger.post_closing(s, "period-close:%d:%s" % (seq, asset), admin,
                                "Closing entry, period %d (%s)" % (seq, asset), legs, through)
        posted.append(e.id)
    listed = ""
    for entry_id in posted:
        if len(listed) + len(entry_id) + 1 > 500:
            break
        listed += ("" if not listed else ",") + entry_id
    now = clock.wall()
    s.execute(text("INSERT INTO period_close (seq, closed_through, closed_by, closed_at, entries) "
                   "VALUES (:s, :t, :b, :a, :e)"), {"s": seq, "t": through, "b": admin, "a": now, "e": listed})
    audit.append(s, admin, "PERIOD_CLOSED", "period:%d" % seq,
                 "through %d, %d closing entries %s" % (through, len(posted), listed))
    return {"seq": seq, "closedThrough": through, "closedBy": admin, "closedAt": now, "entries": posted}


def priced(s, asset, amount):
    if amount == 0:
        return 0
    return money.usd_value(s, asset, amount) if money.has_usd_price(s, asset) else UNPRICED


def usd(s, asset, amount):
    if amount == 0 or not money.has_usd_price(s, asset):
        return 0
    v = money.usd_value(s, asset, -amount if amount < 0 else amount)
    return -v if amount < 0 else v
