# Python twin of currency-l10n (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.l10n import L10NManager


def snippet():
    # tag::currency-l10n[]
    amount = 19.99
    priceCurrency = "EUR"
    l10n = L10NManager.getInstance()
    userCurrency = l10n.getCurrencyCode()     # "USD" for a user in the US
    price = l10n.formatCurrency(amount, priceCurrency)
    symbol = l10n.getCurrencySymbol(priceCurrency)
    # end::currency-l10n[]
