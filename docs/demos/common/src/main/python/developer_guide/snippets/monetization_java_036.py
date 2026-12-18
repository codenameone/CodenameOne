# Python twin of monetization-java-036.
import threading
from datetime import datetime, timedelta
from java.com.codename1.io import Storage
from java.com.codename1.payment import Receipt, ReceiptStore
from java.java.util import Date, List


class _Receipts(ReceiptStore):
    # tag::monetization-java-036[]
    # static declarations used by receipt store
    RECEIPTS_KEY = "RECEIPTS.dat"
    SKU_WORLD_1_MONTH = "com.example.world.month"
    SKU_WORLD_1_YEAR = "com.example.world.year"
    PRODUCTS = [SKU_WORLD_1_MONTH, SKU_WORLD_1_YEAR]

    # Plays the part of the synchronized block on RECEIPTS_KEY.
    _lock = threading.Lock()

    def submitReceipt(self, receipt, callback):
        s = Storage.getInstance()
        with self._lock:
            stored = self._submit_locked(s, receipt)
        # Outside the lock, as the Java version is: the callback may call
        # back into the store.
        callback.onSucess(stored)

    def _submit_locked(self, s, receipt):
        # readObject() answers None when the entry cannot be read or
        # deserialized, and this runs under the lock, so an exception here
        # would leave the lock held for the rest of the session. An
        # unreadable entry is not an empty one, though: carrying on as if it
        # were would write this single receipt over every receipt the user
        # has already paid for. Report failure and write nothing, and Purchase
        # keeps the receipt pending and retries later.
        entry_exists = s.exists(self.RECEIPTS_KEY)
        raw = s.readObject(self.RECEIPTS_KEY) if entry_exists else None
        if entry_exists and not isinstance(raw, List):
            return False

        # The container's type says nothing about its elements, so copy with
        # a check, the same way fetchReceipts() does.
        receipts = []
        if isinstance(raw, List):
            for o in raw:
                if not isinstance(o, Receipt):
                    return False
                receipts.append(o)

        # Check to see if this receipt already exists. That should not happen,
        # but a store can resend one.
        for r in receipts:
            if self._same_receipt(r, receipt):
                # Already stored. Report success, or synchronizeReceipts() never finishes.
                return True

        # Now try to find the current expiry date
        current = Date().getTime()
        for r in receipts:
            if r.getSku() not in self.PRODUCTS:
                continue
            if r.getCancellationDate() is not None:
                continue
            if r.getExpiryDate() is None:
                continue
            if r.getExpiryDate().getTime() > current:
                current = r.getExpiryDate().getTime()

        # Now set the appropriate expiry date by adding time onto the end of
        # the current expiry date
        base = datetime.fromtimestamp(current / 1000.0)
        new_expiry = None
        if receipt.getSku() == self.SKU_WORLD_1_MONTH:
            new_expiry = self._add_months(base, 1)
        elif receipt.getSku() == self.SKU_WORLD_1_YEAR:
            new_expiry = self._add_months(base, 12)

        # Purchase submits every receipt to the store, including products
        # outside this subscription group. Only the subscription SKUs get an
        # expiry date: stamping a consumable or a one-off purchase with the
        # subscription's expiry would make isSubscribed() report it as an
        # active subscription.
        if new_expiry is not None:
            receipt.setExpiryDate(Date(int(new_expiry.timestamp() * 1000)))
        receipts.append(receipt)
        # Report what the write actually did: on a failure Purchase would
        # otherwise record the transaction as processed and drop it from the
        # pending queue, losing a receipt the user paid for.
        return s.writeObject(self.RECEIPTS_KEY, receipts)

    @staticmethod
    def _add_months(when, months):
        index = when.year * 12 + (when.month - 1) + months
        year, month = divmod(index, 12)
        month += 1
        # The last day of the target month, so January 31 plus one month is
        # February's last day, as Calendar.add gives.
        if month == 12:
            following = datetime(year + 1, 1, 1)
        else:
            following = datetime(year, month + 1, 1)
        last_day = (following - timedelta(days=1)).day
        return when.replace(year=year, month=month, day=min(when.day, last_day))

    # Two receipts are the same purchase when they come from the same store
    # and carry the same transaction id. The store code is part of that
    # identity because a transaction id is only unique within its own store,
    # as Receipt.getTransactionId() says. A null transaction id is not an
    # identity either: two distinct receipts can both carry one, so fall back
    # to the fields that together identify a purchase.
    #
    # Purchase compares one device's pending queue, where every receipt comes
    # from the same store, so it can lean on the transaction id alone. A
    # ReceiptStore holds receipts from every store and cannot.
    @staticmethod
    def _same_receipt(a, b):
        if a.getStoreCode() != b.getStoreCode():
            return False
        a_tx = a.getTransactionId()
        b_tx = b.getTransactionId()
        if a_tx is not None and b_tx is not None:
            return a_tx == b_tx
        if a_tx is not None or b_tx is not None:
            return False
        return (a.getSku() == b.getSku()
                and a.getPurchaseDate() == b.getPurchaseDate()
                and a.getOrderData() == b.getOrderData())
    # end::monetization-java-036[]
