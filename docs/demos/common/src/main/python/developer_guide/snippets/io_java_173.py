# Python twin of io-java-173.
from java.com.codename1.properties import InstantUI


def snippet(myContact):
    # tag::io-java-173[]
    iui = InstantUI()
    iui.excludeProperty(myContact.id)  # <1>
    iui.setMultiChoiceLabels(myContact.gender, "Male", "Female", "Undefined")  # <2>
    iui.setMultiChoiceValues(myContact.gender, "M", "F", "U")
    cnt = iui.createEditUI(myContact, True)  # <3>
    # end::io-java-173[]
