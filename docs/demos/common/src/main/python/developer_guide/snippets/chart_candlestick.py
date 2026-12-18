# Python twin of chart-candlestick.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.indicator import Indicators
from java.com.codename1.ui.chart.series import CandlestickSeries
from java.java.lang import Math


def snippet():
    # tag::chart-candlestick[]
    open = [100, 102, 101, 104, 103, 106, 108, 107, 105, 109, 111, 110]
    close = [102, 101, 104, 103, 106, 108, 107, 105, 109, 111, 110, 113]
    high = [0.0] * len(open)
    low = [0.0] * len(open)
    for i in range(len(open)):
        high[i] = Math.max(open[i], close[i]) + 1.5
        low[i] = Math.min(open[i], close[i]) - 1.2
    prices = CandlestickSeries("ACME")
    prices.setOhlc(None, open, high, low, close)
    chart = Chart().setTitle("ACME")
    chart.addSeries(prices)
    chart.addSeries(Indicators.line("SMA 4", prices, Indicators.sma(close, 4)))
    # end::chart-candlestick[]
