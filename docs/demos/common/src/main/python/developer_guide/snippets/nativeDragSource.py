# Python twin of nativeDragSource (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import ClipboardContent, Form, Label, NativeDragOperation
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::nativeDragSource[]
    hi = Form("Drag Out", BoxLayout.y())
    card = Label("Drag me into another application")

    content = (ClipboardContent()
               .setData(ClipboardContent.MIME_TEXT, "Dragged out of Codename One")
               .setData(ClipboardContent.MIME_HTML, "<b>Dragged</b> out of Codename One"))

    card.setNativeDragOperation(NativeDragOperation(content)
                                .setAllowedActions(NativeDragOperation.ACTION_COPY))

    hi.add(card)
    hi.show()
    # end::nativeDragSource[]
