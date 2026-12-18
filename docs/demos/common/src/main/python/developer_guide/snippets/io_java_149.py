# Python twin of io-java-149 (scripts/developer-guide/guide_languages.rb).
from java.java.lang import String, System, Thread
from java.com.codename1.io import Socket, SocketConnection
from java.com.codename1.ui import Button, Display, Form, Label, TextField
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.util import Resources


# tag::io-java-149[]
class MyApplication:
    def __init__(self):
        self.current = None

    def init(self, context):
        theme = Resources.openLayered("/theme")
        UIManager.getInstance().setThemeProps(theme.getTheme(theme.getThemeResourceNames()[0]))

    def start(self):
        if self.current is not None:
            self.current.show()
            return
        soc = Form("Socket Test")
        btn = Button("Create Server")
        connect = Button("Connect")
        host = TextField("127.0.0.1")
        # the handle is the only way to close the listening socket, so a second
        # tap would otherwise leave the first accept thread running for good.
        # A Python list holds it; the list is never passed to Java.
        listening = [None]

        def onCreate(evt):
            if listening[0] is not None:
                listening[0].stop()
            soc.addComponent(Label("Listening: " + Socket.getHostOrIP()))
            soc.revalidate()
            listening[0] = Socket.listen(5557, SocketListenerCallback)

        def onConnect(evt):
            Socket.connect(host.getText(), 5557, _Client())

        btn.addActionListener(onCreate)
        connect.addActionListener(onConnect)
        soc.setLayout(BoxLayout(BoxLayout.Y_AXIS))
        soc.addComponent(btn)
        soc.addComponent(connect)
        soc.addComponent(host)
        soc.show()

    def stop(self):
        self.current = Display.getInstance().getCurrent()

    def destroy(self):
        pass


class _Client(SocketConnection):
    def connectionError(self, errorCode, message):
        System.out.println("Error")

    def connectionEstablished(self, inp, out):
        try:
            counter = 1
            while self.isConnected():
                out.write(String("Hi: " + str(counter)).getBytes())
                counter += 1
                Thread.sleep(2000)
        except Exception as err:
            err.printStackTrace()


class SocketListenerCallback(SocketConnection):
    def __init__(self):
        self.connectionLabel = None

    def connectionError(self, errorCode, message):
        System.out.println("Error")

    def updateLabel(self, t):
        def apply():
            if self.connectionLabel is None:
                self.connectionLabel = Label(t)
                Display.getInstance().getCurrent().addComponent(self.connectionLabel)
            else:
                self.connectionLabel.setText(t)
            Display.getInstance().getCurrent().revalidate()

        Display.getInstance().callSerially(apply)

    def connectionEstablished(self, inp, out):
        try:
            # bytes passed to Java arrive as a copy, so Java cannot fill a
            # Python buffer in place: read a byte, then whatever else has arrived.
            while self.isConnected():
                first = inp.read()
                if first == -1:
                    return
                chunk = bytearray([first])
                while inp.available() > 0:
                    chunk.append(inp.read())
                self.updateLabel(chunk.decode("utf-8"))
        except Exception as err:
            err.printStackTrace()
# end::io-java-149[]
