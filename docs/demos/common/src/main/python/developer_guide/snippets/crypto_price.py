# Python twin of crypto-price (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.crypto import UInt256
from java.com.codename1.crypto.market import CachingPriceFeed, CoinGeckoFeed
from java.com.codename1.crypto.rpc import NetworkTransport


def snippet():
    # tag::crypto-price[]
    weiBalance = UInt256.parseUnits("1.5", 18)
    prices = CachingPriceFeed(CoinGeckoFeed(NetworkTransport()),
                              60000, 600000)                                 # fresh 1 min, usable 10 min
    q = prices.getQuote("ETH", "USD")
    usd = q.valueOf(weiBalance, 18)
    # end::crypto-price[]
