# Python twin of device-input-and-form-factors-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN


def snippet():
    # tag::device-input-and-form-factors-java-002[]
    button = CN.getPointerButton()      # PointerEvent.BUTTON_PRIMARY, BUTTON_SECONDARY, ...
    pressure = CN.getPointerPressure()  # 0.0 - 1.0, defaults to 1.0
    pen = CN.isStylusPointer()
    current = CN.getCurrentPointerEvent()
    # end::device-input-and-form-factors-java-002[]
