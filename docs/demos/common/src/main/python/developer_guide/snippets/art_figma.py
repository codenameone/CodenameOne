# Python twin of art-figma (Graphics-Documents.asciidoc).
from java.com.codename1.art import ArtModel, ArtView, FigmaClient
from java.com.codename1.io import Log
from java.com.codename1.ui import Display, Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::art-figma[]
    token = "PERSONAL_ACCESS_TOKEN"  # typed by the user

    def fetch():
        try:
            figma = FigmaClient(token)  # never stored
            doc = figma.fetch("FILE_KEY")  # blocks: off the EDT

            def show():
                form = Form("Figma", BorderLayout())
                form.add(BorderLayout.CENTER, ArtView(ArtModel(doc)))
                form.show()

            Display.getInstance().callSerially(show)
        except OSError as err:
            Log.e(err)

    Display.getInstance().startThread(fetch, "figma").start()
    # end::art-figma[]
