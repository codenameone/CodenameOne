# Python twin of range-slider.
from java.com.codename1.components import RangeSlider
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::range-slider[]
    form = Form("Filters", BoxLayout.y())
    summary = Label("$100 - $350")
    price = RangeSlider(0, 500, 100, 350)
    price.setStep(10)
    price.addActionListener(lambda e: summary.setText(
        "$" + str(price.getLowerValue()) + " - $" + str(price.getUpperValue())))
    form.addAll(summary, price)
    form.show()
    # end::range-slider[]
