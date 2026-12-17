# Python twin of modern-chart-financial.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, SessionTimeAxis
from java.com.codename1.ui.chart.indicator import Indicators
from java.com.codename1.ui.chart.series import CandlestickSeries, VolumeSeries


def snippet():
    # tag::modern-chart-financial[]
    day = 24 * 60 * 60 * 1000
    times = [0, day, 2 * day, 3 * day, 6 * day]
    open = [10, 11, 12, 11, 13]
    high = [12, 13, 14, 13, 15]
    low = [9, 10, 11, 10, 12]
    close = [11, 12, 11, 13, 14]
    vol = [1200, 1800, 900, 1500, 2100]
    prices = CandlestickSeries("ACME")
    prices.setOhlc(None, open, high, low, close)
    main = Chart().setXAxis(SessionTimeAxis(Axis.BOTTOM, times))
    main.addSeries(prices)
    main.addSeries(Indicators.line("SMA 3", prices, Indicators.sma(close, 3)))

    volume = Chart().setXAxis(SessionTimeAxis(Axis.BOTTOM, times))
    volume.addSeries(VolumeSeries("Volume", prices, vol))
    main.setTooltipMode(Chart.TOOLTIP_SHARED)
    volume.setTooltipMode(Chart.TOOLTIP_SHARED)
    main.syncWith(volume)
    # end::modern-chart-financial[]
