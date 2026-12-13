# Python twin of monetization-java-037 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.payment import Purchase
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet(current, showRentalStatus, addExpiryLabel, addSyncButton):
    # tag::monetization-java-037[]
    if current is not None:
        # A resume. The form and everything on it survived, so rebuilding it
        # would hand a second form components the first one still owns, which
        # Container rejects.
        current.show()
    else:
        hi = Form("Hello World", BoxLayout.y())

        # ... the rest of the form

        # The expiry label and the button that refreshes it, both of which
        # the next two listings build.
        addExpiryLabel(hi)
        addSyncButton(hi)

        current = hi
        hi.show()

    # Outside the branch on purpose: a subscription can be bought, renewed
    # or cancelled on another device while this one is suspended, so the
    # resume needs this as much as the launch does.
    def on_synced(success):
        # Whatever this brought back, the expiry label is now out of date.
        # Repaint it from the same method the manual button uses.
        if success:
            showRentalStatus()
            current.revalidate()
    Purchase.getInAppPurchase().synchronizeReceipts(0, on_synced)
    # end::monetization-java-037[]
