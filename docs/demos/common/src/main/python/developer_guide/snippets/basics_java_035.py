# Python twin of basics-java-035.
from java.com.codename1.ui import Button, Form, Label, TextField
from java.com.codename1.ui.layouts import FlowLayout
from java.com.codename1.ui.layouts.mig import MigLayout
from java.com.codename1.ui.plaf import Border, Style


def snippet():
    # tag::basics-java-035[]
    def createForm():
        hi = Form("MigLayout", MigLayout("wrap 2, insets 4mm", "[right]3mm[32mm]", "[]12[]12[]12[]"))
        hi.add(Label("First name"))
        hi.add("growx, w 32mm", TextField("", "First name"))
        hi.add(Label("Last name"))
        hi.add("growx, w 32mm", TextField("", "Last name"))
        hi.add(Label("Phone"))
        hi.add("growx, w 32mm", TextField("", "Phone"))
        ok = Button("OK")
        ok.setCapsText(False)
        okStyle = ok.getAllStyles()
        okStyle.setBgColor(0xf4f8ff)
        okStyle.setBgTransparency(255)
        okStyle.setFgColor(0x0d47a1)
        okStyle.setBorder(Border.createLineBorder(1, 0x2b5c9e))
        okStyle.setPaddingUnit(Style.UNIT_TYPE_DIPS)
        okStyle.setPadding(2, 2, 2, 2)
        hi.add("span 2, growx", FlowLayout.encloseCenter(ok))
        return hi
    # end::basics-java-035[]
    createForm().show()
