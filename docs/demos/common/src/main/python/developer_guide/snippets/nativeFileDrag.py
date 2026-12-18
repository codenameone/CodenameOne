# Python twin of nativeFileDrag (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import FileSystemStorage
from java.com.codename1.ui import ClipboardContent, Form, Label, NativeDragOperation
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::nativeFileDrag[]
    hi = Form("Drag A File Out", BoxLayout.y())
    card = Label("Drag me onto the desktop")

    # The file is promised rather than written. The provider runs when a receiver actually
    # asks for the file list, so a drag the user abandons costs nothing.
    content = (ClipboardContent()
               .setData(ClipboardContent.MIME_TEXT, "note.txt")
               .setDataProvider(ClipboardContent.MIME_FILE, lambda mimeType: writeNote()))

    op = NativeDragOperation(content)
    op.addCompletionListener(lambda e: print("performed action: " + str(e.getSource().getPerformedAction())))
    card.setNativeDragOperation(op)

    hi.add(card)
    hi.show()

    def writeNote():
        fs = FileSystemStorage.getInstance()
        path = fs.getAppHomePath() + "note.txt"
        try:
            out = fs.openOutputStream(path)
            try:
                out.write("Written on drop\n".encode("UTF-8"))
            finally:
                out.close()
            return path
        except Exception as err:
            return None
    # end::nativeFileDrag[]
