# Python twin of miscellaneous-features-java-025 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.capture import Capture
from java.com.codename1.components import MultiButton
from java.com.codename1.io import FileSystemStorage, Log, Util
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.media import MediaManager
from java.com.codename1.ui import Form, FontImage, Toolbar
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codename1.ui.plaf import UIManager
from java.java.util import Date


def snippet():
    # tag::miscellaneous-features-java-025[]
    hi = Form("Capture", BoxLayout.y())
    hi.setToolbar(Toolbar())
    s = UIManager.getInstance().getComponentStyle("Title")
    icon = FontImage.createMaterial(FontImage.MATERIAL_MIC, s)

    fs = FileSystemStorage.getInstance()
    recordingsDir = fs.getAppHomePath() + "recordings/"
    fs.mkdir(recordingsDir)
    try:
        for file in fs.listFiles(recordingsDir):
            mb = MultiButton(file[file.rfind("/") + 1:])

            def playFile(e, name=file):
                try:
                    m = MediaManager.createMedia(recordingsDir + name, False)
                    m.play()
                except OSError as err:
                    Log.e(err)

            mb.addActionListener(playFile)
            hi.add(mb)

        def onRecord(ev):
            try:
                file = Capture.captureAudio()
                if file is not None:
                    sd = SimpleDateFormat("yyyy-MMM-dd-kk-mm")
                    fileName = sd.format(Date())
                    filePath = recordingsDir + fileName
                    Util.copy(fs.openInputStream(file), fs.openOutputStream(filePath))
                    mb = MultiButton(fileName)

                    def playNew(e, path=filePath):
                        try:
                            m = MediaManager.createMedia(path, False)
                            m.play()
                        except OSError as err:
                            Log.e(err)

                    mb.addActionListener(playNew)
                    hi.add(mb)
                    hi.revalidate()
            except OSError as err:
                Log.e(err)

        hi.getToolbar().addCommandToRightBar("", icon, onRecord)
    except OSError as err:
        Log.e(err)
    hi.show()
    # end::miscellaneous-features-java-025[]
