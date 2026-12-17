# Python twin of small-widgets.
from java.com.codename1.components import (AnimatedNumber, Banner, Breadcrumbs, Confetti,
                                           SlideToConfirm, SplitButton, TypewriterLabel)
from java.com.codename1.io import Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::small-widgets[]
    form = Form("Checkout", BoxLayout.y())
    offline = Banner("You are offline. The order is sent when you reconnect.")
    offline.addAction("Retry", lambda e: Log.p("Retry"))
    offline.setDismissible(True)

    crumbs = Breadcrumbs("Shop", "Cart", "Checkout")
    crumbs.addActionListener(lambda e: Log.p("Back to " + str(crumbs.getSelectedItem())))

    save = SplitButton("Save")
    save.addActionListener(lambda e: Log.p("Save"))
    save.addMenuAction("Save as draft", lambda e: Log.p("Draft"))

    greeting = TypewriterLabel()
    greeting.type("Almost done!")

    total = AnimatedNumber()
    total.setPrefix("$")
    total.setDecimals(2)
    total.setValue(84.5)

    pay = SlideToConfirm("Slide to pay")
    pay.addActionListener(lambda e: Confetti.burst(form))

    form.addAll(offline, crumbs, greeting, total, save, pay)
    form.show()
    # end::small-widgets[]
