# Python twin of io-java-072.
from java.com.codename1.components import ScaleImageLabel, SliderBridge
from java.com.codename1.io import ConnectionRequest, NetworkManager
from java.com.codename1.ui import Button, EncodedImage, Form, Slider
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::io-java-072[]
    hi = Form("Download Progress", BorderLayout())
    progress = Slider()
    download = Button("Download")

    def onDownload(e):
        cr = ConnectionRequest("https://www.codenameone.com/img/blog/new_icon.png", False)
        SliderBridge.bindProgress(cr, progress)
        NetworkManager.getInstance().addToQueueAndWait(cr)
        if cr.getResponseCode() == 200:
            hi.add(BorderLayout.CENTER, ScaleImageLabel(EncodedImage.create(cr.getResponseData())))
            hi.revalidate()

    download.addActionListener(onDownload)
    hi.add(BorderLayout.SOUTH, progress).add(BorderLayout.NORTH, download)
    hi.show()
    # end::io-java-072[]
