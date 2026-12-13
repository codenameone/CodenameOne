# Python twin of monetization-java-101 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import ToastBar
from java.com.codename1.payment import Purchase
from java.com.codename1.ui import Button


def snippet(hi, showRentalStatus):
    # tag::monetization-java-101[]
    syncReceipts = Button("Synchronize Receipts")

    def on_sync_clicked(e):
        def on_synced(success):
            # synchronizeReceipts reports true only when every pending
            # purchase reached the receipt store AND the receipts came
            # back. On false nothing was reloaded, so there is nothing
            # new to show and the status on screen stays as it was.
            if success:
                showRentalStatus()
                hi.revalidate()
            else:
                ToastBar.showErrorMessage("Could not reach the receipt store")
        Purchase.getInAppPurchase().synchronizeReceipts(0, on_synced)
    syncReceipts.addActionListener(on_sync_clicked)

    hi.add(syncReceipts)
    # end::monetization-java-101[]
