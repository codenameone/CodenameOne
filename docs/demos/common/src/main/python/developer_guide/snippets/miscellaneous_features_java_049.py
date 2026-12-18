# Python twin of miscellaneous-features-java-049 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.capture import Capture
from java.com.codename1.io import Log
from java.com.codename1.ui import Image
from java.com.codename1.ui.list import DefaultListModel


def snippet(hi, icon, iv):
    # tag::miscellaneous-features-java-049[]
    def onPhoto(e):
        if e is not None and e.getSource() is not None:
            try:
                m = iv.getImageList()
                img = Image.createImage(e.getSource())
                if m is None:
                    m = DefaultListModel(img)
                    iv.setImageList(m)
                    iv.setImage(img)
                else:
                    m.addItem(img)
                m.setSelectedIndex(m.getSize() - 1)
            except OSError as err:
                Log.e(err)

    def onCommand(ev):
        Capture.capturePhoto(onPhoto)

    hi.getToolbar().addCommandToRightBar("", icon, onCommand)
    # end::miscellaneous-features-java-049[]
