# Python twin of nativeDragSupport (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import NativeDragAndDrop


def snippet():
    # tag::nativeDragSupport[]
    def canDragOut():
        return NativeDragAndDrop.isSupported() and NativeDragAndDrop.isDragOutsideApplicationSupported()
    # end::nativeDragSupport[]
    return canDragOut
