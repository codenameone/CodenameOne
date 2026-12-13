# Python twin of miscellaneous-features-java-045 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Form
from java.com.codename1.ui.table import TableLayout
from java.com.codename1.l10n import L10NManager
from java.java.util import Date


def snippet():
    # tag::miscellaneous-features-java-045[]
    hi = Form("L10N", TableLayout(16, 2))
    l10n = L10NManager.getInstance()
    # the parsers take locale-formatted input -- a hard coded "34.35" is
    # read as 3435 anywhere "." groups digits -- so round-trip the
    # formatters' own output
    localeDouble = l10n.format(34.35)
    localeCurrency = l10n.formatCurrency(33.77)
    (hi.add("format(double)").add(l10n.format(11.11))
        .add("format(int)").add(l10n.format(33))
        .add("formatCurrency").add(l10n.formatCurrency(53.267))
        .add("formatDateLongStyle").add(l10n.formatDateLongStyle(Date()))
        .add("formatDateShortStyle").add(l10n.formatDateShortStyle(Date()))
        .add("formatDateTime").add(l10n.formatDateTime(Date()))
        .add("formatDateTimeMedium").add(l10n.formatDateTimeMedium(Date()))
        .add("formatDateTimeShort").add(l10n.formatDateTimeShort(Date()))
        .add("getCurrencySymbol").add(l10n.getCurrencySymbol())
        .add("getLanguage").add(l10n.getLanguage())
        .add("getLocale").add(l10n.getLocale())
        .add("isRTLLocale").add("" + str(l10n.isRTLLocale()))
        .add("parseCurrency").add(l10n.formatCurrency(l10n.parseCurrency(localeCurrency)))
        .add("parseDouble").add(l10n.format(l10n.parseDouble(localeDouble)))
        .add("parseInt").add(l10n.format(l10n.parseInt("56")))
        .add("parseLong").add("" + str(l10n.parseLong("4444444"))))
    hi.show()
    # end::miscellaneous-features-java-045[]
