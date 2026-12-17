"""The language the app speaks: the person's choice, else the device's, else English."""
from java.com.codename1.l10n import L10NManager
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.util import Resources

from parley import prefs

CODES = ["en", "es", "fr", "de", "he"]
_BUNDLE = "Bundle"
_NAME_KEY = "language.name"


def current():
    chosen = _known(prefs.language())
    if chosen is not None:
        return chosen
    device = _known(L10NManager.getInstance().getLanguage())
    return CODES[0] if device is None else device


def apply():
    """Installs the language's strings and its direction."""
    bundle = {
        # Always said, one way or the other: a bundle that is silent about
        # the direction leaves the one before it in force.
        "@rtl": "false",
    }
    translated = _table(current())
    if translated is not None:
        for key in translated.keySet():
            bundle[key] = translated.get(key)
    UIManager.getInstance().setBundle(bundle)


def name(code):
    """A language's name in its own language."""
    translated = _table(code)
    found = None if translated is None else translated.get(_NAME_KEY)
    return code if found is None or len(found) == 0 else found


def tr(text, *values):
    """Translates ``text``; ``{0}``, ``{1}`` in it are replaced by ``values``."""
    out = UIManager.getInstance().localize(text, text)
    for i, value in enumerate(values):
        out = out.replace("{" + str(i) + "}", str(value))
    return out


def _known(language):
    if language is None or len(language) < 2:
        return None
    head = language[0:2].lower()
    if head == "iw":
        return "he"
    for code in CODES:
        if head == code:
            return code
    return None


def _table(code):
    theme = Resources.getGlobalResources()
    return None if theme is None else theme.getL10N(_BUNDLE, code)
