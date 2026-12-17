# Python twin of currency-java (scripts/developer-guide/guide_languages.rb).
from java.java.text import NumberFormat
from java.java.util import Currency, Locale


def snippet():
    # tag::currency-java[]
    minorUnits = 1999                           # 19.99 in cents
    yen = Currency.getInstance("JPY")
    digits = yen.getDefaultFractionDigits()       # 0: no sen in prices
    local = Currency.getInstance(Locale("de", "DE")) # EUR

    format = NumberFormat.getCurrencyInstance()
    format.setCurrency(local)
    text = format.format(minorUnits / 100.0)
    # end::currency-java[]
