"""The language the app speaks.

The translations are the ``Bundle_<code>.properties`` files in
``src/main/l10n``, which the build packs into the theme. One of them at a time
is installed as the ``UIManager``'s bundle, and from then on every label,
button, title and hint looks its text up there as it is set: the English text
in the source is the key, and a text with no entry is shown as it is. So a
screen written in English is translated without saying so.

What a component cannot do by itself is a sentence with something put into
it -- "Pick up Riley". Those go through ``tr(pattern, *values)``, with the
whole sentence as the key and ``{0}`` where the name goes, because where it
goes is the translator's decision.
"""
from java.com.codename1.l10n import L10NManager
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.util import Resources
from java.java.util import HashMap

from lingo import prefs

# The languages there is a translation for. English is the source.
CODES = ("en", "es", "fr", "de", "he")
_BUNDLE = "Bundle"
# The entry each file names its own language in, in that language.
_NAME_KEY = "language.name"


def current():
    """The language in use: the one chosen in Settings, else the device's
    when there is a translation for it, else English."""
    chosen = _known(prefs.language())
    if chosen is not None:
        return chosen
    device = _known(L10NManager.getInstance().getLanguage())
    return CODES[0] if device is None else device


def apply():
    """Installs the translation for current(). A screen built after this is
    in the new language, and laid out right to left when the language is
    written that way; one already built keeps the words it was built with."""
    bundle = HashMap()
    # Always said, one way or the other: a bundle that is silent about the
    # direction leaves the one before it in force.
    bundle.put("@rtl", "false")
    translated = _table(current())
    if translated is not None:
        bundle.putAll(translated)
    UIManager.getInstance().setBundle(bundle)


def name(code):
    """What ``code``'s language calls itself."""
    translated = _table(code)
    called = None if translated is None else translated.get(_NAME_KEY)
    return code if not called else called


def tr(pattern, *values):
    """Translates ``pattern`` and puts ``values`` where it says ``{0}``,
    ``{1}``..."""
    text = UIManager.getInstance().localize(pattern, pattern)
    for i, value in enumerate(values):
        text = text.replace("{" + str(i) + "}", str(value))
    return text


def count(n, one, many):
    """``one`` translated when ``n`` is 1, otherwise ``many`` with the count
    in place of ``{0}``: "1 lesson left", "3 lessons left"."""
    return tr(one) if n == 1 else tr(many, str(n))


def _known(language):
    # The code among CODES that ``language`` is, or None. A device reports
    # its language with or without a country (es, es_MX) and Hebrew under
    # either of two codes; compared as the ASCII it is.
    if language is None or len(language) < 2:
        return None
    head = _asciiLower(language[:2])
    if head == "iw":
        return "he"
    for code in CODES:
        if head == code:
            return code
    return None


def _asciiLower(text):
    out = []
    for c in text:
        if "A" <= c <= "Z":
            c = chr(ord(c) + 32)
        out.append(c)
    return "".join(out)


def _table(code):
    theme = Resources.getGlobalResources()
    return None if theme is None else theme.getL10N(_BUNDLE, code)
