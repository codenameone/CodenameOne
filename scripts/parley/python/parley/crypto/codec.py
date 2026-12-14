"""The small conversions every part of the protocol needs: base64, UTF-8,
joined byte strings and numbers read out of parsed JSON."""
import base64
import json


class CryptoError(RuntimeError):
    """A message that cannot be opened, or a session that cannot be made."""


def b64(data):
    return base64.b64encode(bytes(data)).decode("ascii")


def unb64(value):
    """Decodes base64, answering None for a value that is missing or is not
    base64, so a damaged field fails a check instead of throwing."""
    if not isinstance(value, str) or len(value) == 0:
        return None
    try:
        return base64.b64decode(value.encode("utf-8"))
    except Exception:
        return None


def utf8(text):
    return text.encode("utf-8")


def text(data):
    return bytes(data).decode("utf-8")


def concat(*parts):
    out = b""
    for part in parts:
        out += bytes(part)
    return out


def num(value):
    """A number out of parsed JSON, which arrives as an int or a float."""
    if isinstance(value, bool):
        return 0
    if isinstance(value, (int, float)):
        return int(value)
    if isinstance(value, str):
        try:
            return int(value)
        except ValueError:
            return 0
    return 0


def string(value):
    return value if isinstance(value, str) else ""


def dumps(document):
    return json.dumps(document, separators=(",", ":"))


def parse(text_):
    """Parses a JSON object; None for anything else."""
    if text_ is None or len(text_) == 0:
        return None
    try:
        parsed = json.loads(text_)
    except Exception:
        return None
    return parsed if isinstance(parsed, dict) else None
