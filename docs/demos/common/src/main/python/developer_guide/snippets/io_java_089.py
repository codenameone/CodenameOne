# Python twin of io-java-089.
from java.com.codename1.io import FileSystemStorage, Log, Util
from java.com.codename1.ui import CN


def snippet():
    # tag::io-java-089[]
    def onChosen(evt):
        if evt is None or evt.getSource() is None:
            return
        path = str(evt.getSource())
        try:
            with FileSystemStorage.getInstance().openInputStream(path) as stream:
                text = Util.readToString(stream, "UTF-8")
                # import the selected file
        except Exception as err:
            Log.e(err)

    CN.openFileChooser(onChosen, "pdf,txt")
    # end::io-java-089[]
