# Python twin of commerce-java-004.
from java.com.codename1.payment import Purchase
from java.com.codename1.ui import CN
from java.java.lang import Boolean, Thread


def snippet(cm, showPurchasePendingRetry):
    # tag::commerce-java-004[]
    # Purchase submits a new receipt to the receipt store asynchronously,
    # and refresh() only validates the receipts already stored. Called
    # straight after a purchase it would not see the new one, and nothing
    # retries it later, so chain it off the synchronization instead.
    def on_synchronized(synced):
        if not Boolean.TRUE.equals(synced):
            # The receipt was not submitted or fetched, so it is still
            # pending and the stored list is the old one. Refreshing from
            # it would read a stale entitlement and leave a paying user
            # locked out with no sign anything went wrong.
            showPurchasePendingRetry()
            return

        # This callback arrives on the EDT and refresh() blocks on the
        # network, so it needs a thread of its own.
        def check():
            # Same rule as the entitlement sample earlier in the chapter:
            # the store-direct check is for when the cloud had no answer,
            # not an override of one it gave.
            pro = cm.isEntitled("pro")
            if not pro and (not cm.isCloudEnabled() or cm.isDegraded()):
                pro = Purchase.getInAppPurchase().isSubscribed("pro_monthly")
            if pro:
                # unlock the paid features here
                pass

        def refresh():
            cm.refresh()
            # Back to the EDT to read the entitlement and touch the UI:
            # Codename One UI calls are only legal there.
            CN.callSerially(check)

        Thread(refresh).start()

    Purchase.getInAppPurchase().synchronizeReceipts(0, on_synchronized)
    # end::commerce-java-004[]
