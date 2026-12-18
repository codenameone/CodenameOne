"""Card numbers as people type them: grouped, checked, named."""


def digits(text):
    return "".join(c for c in (text or "") if "0" <= c <= "9")


def group(text):
    d = digits(text)[:19]
    return " ".join(d[i:i + 4] for i in range(0, len(d), 4))


def expiry(text):
    d = digits(text)[:4]
    return d if len(d) <= 2 else d[:2] + "/" + d[2:]


def month(exp):
    d = digits(exp)
    return 0 if len(d) < 2 else int(d[:2])


def year(exp):
    d = digits(exp)
    return 0 if len(d) < 4 else 2000 + int(d[2:4])


def brand(d):
    if d.startswith("4"):
        return "Visa"
    if d.startswith("34") or d.startswith("37"):
        return "Amex"
    if d.startswith("6011") or d.startswith("65"):
        return "Discover"
    if len(d) >= 2:
        two = int(d[:2])
        if 51 <= two <= 55 or 22 <= two <= 27:
            return "Mastercard"
    return ""


def check(number, exp, cvc):
    """What is wrong with the card, in words, or None when nothing is."""
    d = digits(number)
    if len(d) < 12 or len(d) > 19 or not luhn(d):
        return "That is not a card number. Check the digits."
    m = month(exp)
    if m < 1 or m > 12 or year(exp) == 0:
        return "Write the expiry date as month and year: 04/28."
    code = "" if cvc is None else cvc.strip()
    if len(code) < 3 or len(code) > 4 or len(digits(code)) != len(code):
        return "The security code is the three or four digits on the card."
    return None


def luhn(d):
    total = 0
    twice = False
    for c in reversed(d):
        digit = ord(c) - ord("0")
        if twice:
            digit *= 2
            if digit > 9:
                digit -= 9
        total += digit
        twice = not twice
    return len(d) > 0 and total % 10 == 0
