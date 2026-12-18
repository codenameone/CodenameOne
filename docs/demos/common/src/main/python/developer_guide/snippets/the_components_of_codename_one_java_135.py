# Python twin of the-components-of-codename-one-java-135.
from java.com.codename1.components import SignatureComponent
from java.com.codename1.ui import Form, TextField
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-135[]
    hi = Form("Signature Component")
    hi.setLayout(BoxLayout(BoxLayout.Y_AXIS))
    hi.add("Enter Your Name:")
    hi.add(TextField())
    hi.add("Signature:")
    sig = SignatureComponent()

    def onChanged(evt):
        print("The signature was changed")
        img = sig.getSignatureImage()
        # Now we can do whatever we want with the image of this signature.
    sig.addActionListener(onChanged)
    hi.addComponent(sig)
    hi.show()
    # end::the-components-of-codename-one-java-135[]
