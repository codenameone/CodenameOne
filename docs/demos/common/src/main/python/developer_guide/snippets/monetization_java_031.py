# Python twin of monetization-java-031 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.payment import Purchase
from java.com.codename1.ui import Button, Dialog


def snippet(getNumWorlds, SKU_WORLD):
    # tag::monetization-java-031[]
    buyWorld = Button("Buy")

    def on_buy(e):
        if Dialog.show("Confirm", "You own " + str(getNumWorlds())
                + " worlds. Do you want to buy another one?", "Yes", "No"):
            Purchase.getInAppPurchase().purchase(SKU_WORLD)
    buyWorld.addActionListener(on_buy)
    # end::monetization-java-031[]
