"""Money as whole units of the asset's smallest denomination, never as
floating point: cents for dollars, satoshi for bitcoin. Formatting and
parsing follow the device's separators."""
from java.com.codename1.l10n import L10NManager

from bastion.money import assets

INVALID = -1
_LONG_MAX = 9223372036854775807
_decimal = "."
_grouping = ","


def useLocale():
    try:
        sample = L10NManager.getInstance().format(1234567.5, 1)
    except RuntimeError:
        return
    first = -1
    last = -1
    if sample is not None:
        for at, c in enumerate(sample):
            if c < "0" or c > "9":
                if first < 0:
                    first = at
                last = at
    if last < 0:
        return
    dec = sample[last]
    group = "" if first == last else sample[first]
    if group == dec:
        return
    useSeparators(dec, group)


def useSeparators(decimalSeparator, groupingSeparator):
    global _decimal, _grouping
    _decimal = decimalSeparator
    _grouping = groupingSeparator


def decimalSeparator():
    return _decimal


def formatUnits(units, decimals, minFraction, grouping=None):
    if grouping is None:
        grouping = _grouping
    negative = units < 0
    digits = str(-units if negative else units)
    while len(digits) <= decimals:
        digits = "0" + digits
    whole = digits[:len(digits) - decimals]
    fraction = digits[len(digits) - decimals:]
    keep = len(fraction)
    while keep > minFraction and fraction[keep - 1] == "0":
        keep -= 1
    fraction = fraction[:keep]
    out = ["-"] if negative else []
    for at, c in enumerate(whole):
        if at > 0 and grouping and (len(whole) - at) % 3 == 0:
            out.append(grouping)
        out.append(c)
    if len(fraction) > 0:
        out.append(_decimal)
        out.append(fraction)
    return "".join(out)


def format(units, asset):
    """``units`` of ``asset`` as a person reads it: $1,234.50, 0.25 BTC."""
    decimals = assets.decimals(asset)
    crypto = assets.isCrypto(asset)
    number = formatUnits(units, decimals, min(2, decimals) if crypto else decimals)
    if asset == "USD":
        return "-$" + number[1:] if number.startswith("-") else "$" + number
    return number + " " + asset


def plain(units, asset):
    """For a field to edit: no grouping, no currency."""
    decimals = assets.decimals(asset)
    return formatUnits(units, decimals, 0 if assets.isCrypto(asset) else decimals, "")


def parse(text, asset):
    """What a person typed, in units, or INVALID. ``asset`` is an asset code
    or a number of decimal places."""
    decimals = asset if isinstance(asset, int) else assets.decimals(asset)
    if text is None:
        return INVALID
    trimmed = text.strip()
    if len(trimmed) == 0:
        return INVALID
    value = 0
    places = -1
    anyDigit = False
    run = 0
    grouped = False
    for c in trimmed:
        if _isGrouping(c):
            if places >= 0 or run == 0 or (run != 3 if grouped else run > 3):
                return INVALID
            grouped = True
            run = 0
            continue
        if c == _decimal:
            if places >= 0 or (grouped and run != 3):
                return INVALID
            places = 0
            continue
        if c < "0" or c > "9":
            return INVALID
        if places >= 0:
            places += 1
            if places > decimals:
                return INVALID
        else:
            run += 1
        anyDigit = True
        value = value * 10 + (ord(c) - 48)
        if value > _LONG_MAX:
            return INVALID
    if not anyDigit or (grouped and places < 0 and run != 3):
        return INVALID
    for _ in range(max(places, 0), decimals):
        value = value * 10
        if value > _LONG_MAX:
            return INVALID
    return value


def _isGrouping(c):
    if not _grouping:
        return False
    if _isSpace(_grouping):
        return _isSpace(c)
    return c == _grouping


def _isSpace(c):
    return c in (" ", " ", " ")


def value(quantity, baseDecimals, price):
    """What ``quantity`` of a base asset is worth at ``price`` per whole unit,
    rounded down, without overflowing on the way."""
    scale = pow10(baseDecimals)
    whole = quantity // scale
    part = quantity % scale
    return whole * price + part * price // scale


def pow10(n):
    return 10 ** n
