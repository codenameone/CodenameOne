# Python twin of color-picker.
from java.com.codename1.components import ColorPicker
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::color-picker[]
    form = Form("Accent color", BoxLayout.y())
    preview = Label("Preview")
    preview.getAllStyles().setBgTransparency(255)
    picker = ColorPicker(0x3b82f6)
    picker.setPresets(0xef4444, 0xf59e0b, 0x10b981, 0x3b82f6, 0x8b5cf6)

    def onPicked(e):
        preview.getAllStyles().setBgColor(picker.getColor())
        preview.repaint()

    picker.addActionListener(onPicked)
    form.addAll(picker, preview)
    form.show()
    # end::color-picker[]
