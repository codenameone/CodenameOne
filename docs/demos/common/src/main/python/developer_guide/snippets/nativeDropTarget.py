# Python twin of nativeDropTarget (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import ClipboardContent, Container, Form, Label, NativeDragOperation
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


def snippet():
    # tag::nativeDropTarget[]
    hi = Form("Drop Here", BorderLayout())
    zone = Container(BoxLayout.y())
    zone.add(Label("Drop files here"))

    zone.setNativeDropTarget(True)
    zone.setAcceptedDropMimeTypes(ClipboardContent.MIME_FILE)
    zone.setAcceptedDropActions(NativeDragOperation.ACTION_COPY)

    def onDrop(e):
        drop = e
        for path in drop.getFiles():
            zone.add(Label(path))
        zone.getComponentForm().revalidateWithAnimationSafety()

    zone.addNativeDropListener(onDrop)

    hi.add(BorderLayout.CENTER, zone)
    hi.show()
    # end::nativeDropTarget[]
