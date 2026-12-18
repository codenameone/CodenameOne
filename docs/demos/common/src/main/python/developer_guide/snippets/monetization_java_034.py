# Python twin of monetization-java-034.
from java.com.codename1.payment import Purchase, ReceiptStore


class _Receipts(ReceiptStore):
    def fetchReceipts(self, callback):
        # Fetch receipts from storage and pass them to the callback
        pass

    def submitReceipt(self, receipt, callback):
        # Save a receipt to storage. Make sure to call callback when done.
        pass


# tag::monetization-java-034[]
def init(context):
    # ...
    Purchase.getInAppPurchase().setReceiptStore(_Receipts())
# end::monetization-java-034[]
