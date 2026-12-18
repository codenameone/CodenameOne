# Python twin of miscellaneous-features-java-040 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.contacts import ContactPicker


def snippet(numberField):
    # tag::miscellaneous-features-java-040[]
    picker = ContactPicker()
    picker.setRequestedFields(ContactPicker.NAME | ContactPicker.PHONE)

    def onPick(ev):
        picked = ContactPicker.getPickedContacts(ev)
        if len(picked) > 0:
            numberField.setText(picked[0].getPrimaryPhoneNumber())

    picker.pick(onPick)
    # end::miscellaneous-features-java-040[]
