# Python twin of monetization-java-040 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.payment import Purchase
from java.com.codename1.ui import Button, Dialog


def snippet(SKU_WORLD_1_MONTH, SKU_WORLD_1_YEAR, PRODUCTS):
    # tag::monetization-java-040[]
    # A fresh Purchase on every click, never one captured by the
    # listener: receipts are cached per instance, so a captured one keeps
    # answering from before the purchase the user just made.
    # ...
    def on_rent_1_month(e):
        msg = None
        iap = Purchase.getInAppPurchase()
        if iap.isSubscribed(PRODUCTS):  # <1>
            msg = ("you're already renting the world until "
                    + str(iap.getExpiryDate(PRODUCTS))  # <2>
                    + ". Extend it for one more month?")
        else:
            msg = "Rent the world for 1 month?"
        if Dialog.show("Confirm", msg, "Yes", "No"):
            iap.purchase(SKU_WORLD_1_MONTH)  # <3>
            # Note: since this is a non-renewable subscription it's a regular
            # product in the play store - therefore you use the purchase() method.
            # If it were a "subscription" product in the play store, then you
            # would use subscribe() instead.
    rentWorld1M = Button("Rent World 1 Month")
    rentWorld1M.addActionListener(on_rent_1_month)

    def on_rent_1_year(e):
        msg = None
        iap = Purchase.getInAppPurchase()
        if iap.isSubscribed(PRODUCTS):
            msg = ("you're already renting the world until "
                    + str(iap.getExpiryDate(PRODUCTS))
                    + ". Extend it for one more year?")
        else:
            msg = "Rent the world for 1 year?"
        if Dialog.show("Confirm", msg, "Yes", "No"):
            iap.purchase(SKU_WORLD_1_YEAR)
            # Note: since this is a non-renewable subscription it's a regular
            # product in the play store - therefore you use the purchase() method.
            # If it were a "subscription" product in the play store, then you
            # would use subscribe() instead.
    rentWorld1Y = Button("Rent World 1 Year")
    rentWorld1Y.addActionListener(on_rent_1_year)
    # end::monetization-java-040[]
