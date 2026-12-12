# Python twin of media-edit-script.
from java.com.codename1.ai.edit import EditSession
from java.com.codename1.ui import Image


def snippet():
    # tag::media-edit-script[]
    session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc))
    session.runScript('adjust contrast=0.2 vibrance=0.3\n'
            + 'add_text text="Golden hour" x=24 y=24 size=36 color=#ffffff shadow\n'
            + 'filter name=warm')
    # end::media-edit-script[]
