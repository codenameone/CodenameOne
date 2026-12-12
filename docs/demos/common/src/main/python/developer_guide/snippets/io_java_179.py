# Python twin of io-java-179.
from java.com.codename1.io.filechooser import FileDialogFeatures
from java.com.codename1.ui import Display


def snippet():
    # tag::io-java-179[]
    if Display.getInstance().isFileDialogFeatureSupported(FileDialogFeatures.PREVIEW):
        # offer the richer import flow
        pass
    # end::io-java-179[]
