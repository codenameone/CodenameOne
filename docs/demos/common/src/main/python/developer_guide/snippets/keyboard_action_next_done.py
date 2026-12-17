# Python twin of keyboard-action-next-done.
from java.com.codename1.ui import Dialog, TextArea, TextField


def snippet():
    # tag::keyboard-action-next-done[]
    quantity = TextField("", "Quantity", 6, TextArea.NUMERIC)
    price = TextField("", "Price", 8, TextArea.DECIMAL)

    # Numeric, and offering Next even if the field has a Done listener
    quantity.putClientProperty("nextButton", True)

    # Offers Done even if another field follows it, and calls the listener
    price.putClientProperty("doneButton", True)
    price.setDoneListener(lambda e: Dialog.show("Saved", price.getText(), "OK", None))
    # end::keyboard-action-next-done[]
