# Python twin of device-input-and-form-factors-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import FoldLayout


def snippet(inbox, message):
    # tag::device-input-and-form-factors-java-007[]
    # List on its own when the device is closed; list | message across the hinge of a
    # book foldable; list above, message below, in table-top posture.
    mail = Form("Mail", FoldLayout(FoldLayout.FALLBACK_PRIMARY_ONLY))
    mail.add(FoldLayout.PRIMARY, inbox)
    mail.add(FoldLayout.SECONDARY, message)
    mail.show()
    # end::device-input-and-form-factors-java-007[]
