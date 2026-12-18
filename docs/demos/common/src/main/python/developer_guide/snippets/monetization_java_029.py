# Python twin of monetization-java-029 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.payment import Purchase
from java.com.codename1.ui import Button, Dialog, Form


def snippet(SKU_WORLD, current):
    # tag::monetization-java-029[]
    if current is not None:
        current.show()
        return
    hi = Form("Hi World")
    buyWorld = Button("Buy World")

    def on_buy(e):
        if Purchase.getInAppPurchase().wasPurchased(SKU_WORLD):
            Dialog.show("can't Buy It", "You already Own It", "OK", None)
        else:
            Purchase.getInAppPurchase().purchase(SKU_WORLD)
    buyWorld.addActionListener(on_buy)

    hi.addComponent(buyWorld)
    hi.show()
    # end::monetization-java-029[]
