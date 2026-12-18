# Python twin of monetization-java-035.
from java.com.codename1.io import Storage
from java.com.codename1.payment import Receipt, ReceiptStore
from java.java.util import List


class _Receipts(ReceiptStore):
    # tag::monetization-java-035[]
    # static declarations used by receipt store

    # Storage key where list of receipts are stored
    RECEIPTS_KEY = "RECEIPTS.dat"

    def fetchReceipts(self, callback):
        s = Storage.getInstance()
        # The Java version holds a monitor on RECEIPTS_KEY here. This edition
        # has no synchronized block, so the checks below run without one.
        # readObject() answers None when the entry cannot be read or
        # deserialized. Throwing would leave synchronization marked in
        # progress for the rest of the session, and answering with an empty
        # list would overwrite the receipts already known, so None fails the
        # fetch and only a genuinely absent entry is empty.
        entry_exists = s.exists(self.RECEIPTS_KEY)
        raw = s.readObject(self.RECEIPTS_KEY) if entry_exists else None
        if isinstance(raw, List):
            # Checking the container is not checking its contents: a list
            # holding anything else makes the callback fail, so copy element
            # by element and fail the fetch if one does not belong.
            found = []
            for o in raw:
                if not isinstance(o, Receipt):
                    found = None
                    break
                found.append(o)
        elif entry_exists:
            found = None
        else:
            found = []
        # Make sure this is outside the synchronized block
        callback.onSucess(found)
    # end::monetization-java-035[]
