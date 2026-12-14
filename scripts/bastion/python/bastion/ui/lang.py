"""The words on the screen. The English text is the key: a screen asks for
"Move money" and gets the translation in the chosen language, or the
English when there is none. The bundles are the Java edition's own
(common/src/main/l10n), compiled into the theme."""
from java.com.codename1.io import Preferences
from java.com.codename1.l10n import L10NManager
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.util import Resources
from java.java.util import HashMap

CODES = ("en", "es", "fr", "de", "he")
_BUNDLE = "Bundle"
_NAME_KEY = "language.name"


def current():
    chosen = _known(Preferences.get("bastion.language", ""))
    if chosen is not None:
        return chosen
    device = _known(L10NManager.getInstance().getLanguage())
    return CODES[0] if device is None else device


def apply():
    """Installs the chosen language. Right-to-left stays off whatever the
    language: amounts, card numbers and charts read left to right."""
    bundle = HashMap()
    bundle.put("@rtl", "false")
    translated = _table(current())
    if translated is not None:
        bundle.putAll(translated)
    UIManager.getInstance().setBundle(bundle)


def choose(code):
    Preferences.set("bastion.language", code)
    apply()


def name(code):
    """What a language's speakers call it."""
    translated = _table(code)
    value = None if translated is None else translated.get(_NAME_KEY)
    return code if value is None or len(value) == 0 else value


def tr(pattern, *values):
    """The translation of ``pattern``, with {0}, {1}... filled in."""
    text = UIManager.getInstance().localize(pattern, pattern)
    for index, value in enumerate(values):
        text = text.replace("{" + str(index) + "}", str(value))
    return text


def _known(language):
    if language is None or len(language) < 2:
        return None
    lead = language[:2].lower()
    if lead == "iw":
        return "he"
    for code in CODES:
        if lead == code:
            return code
    return None


def _table(code):
    theme = Resources.getGlobalResources()
    return None if theme is None else theme.getL10N(_BUNDLE, code)
