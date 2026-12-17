# Python twin of io-java-093.
from java.com.codename1.io import Log, Storage
from java.com.codename1.ui import Command, Dialog, Form, TextArea, TextField, Toolbar
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.java.util import Arrays


def snippet(createFileEntry):
    # tag::io-java-093[]
    Toolbar.setGlobalToolbar(True)
    hi = Form("Storage", BoxLayout(BoxLayout.Y_AXIS))

    def onAdd(e):
        tf = TextField("", "File Name", 20, TextField.ANY)
        body = TextArea(5, 20)
        body.setHint("File Body")
        ok = Command("OK")
        cancel = Command("Cancel")
        result = Dialog.show("File Name", BorderLayout.north(tf).add(BorderLayout.CENTER, body), ok, cancel)
        if ok is result:
            name = tf.getText()
            isNew = not Arrays.asList(Storage.getInstance().listEntries()).contains(name)
            try:
                with Storage.getInstance().createOutputStream(name) as os:
                    os.write(body.getText().encode("UTF-8"))
            except Exception as err:
                Log.e(err)
                return
            # entrySize() is only right once the stream is closed, and an
            # overwrite already has a row whose size label is now stale
            if isNew:
                createFileEntry(hi, name)
            else:
                hi.removeAll()
                for file in Storage.getInstance().listEntries():
                    createFileEntry(hi, file)
            hi.getContentPane().animateLayout(250)

    hi.getToolbar().addCommandToRightBar("+", None, onAdd)
    for file in Storage.getInstance().listEntries():
        createFileEntry(hi, file)
    hi.show()
    # end::io-java-093[]
