# Python twin of input-mask.
from java.com.codename1.components import CreditCardField
from java.com.codename1.ui import Button, InputMask, TextField


def snippet():
    # tag::input-mask[]
    phone = TextField()
    phone.setInputMask(InputMask("(999) 999-9999"))
    card = CreditCardField()
    pay = Button("Pay")
    card.addDataChangedListener(lambda type, index: pay.setEnabled(card.isValidNumber()))
    # end::input-mask[]
