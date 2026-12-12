# Python twin of native-theme-os-settings (scripts/developer-guide/python_twins.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::native-theme-os-settings[]
    ui = UIManager.getInstance()
    ui.setUseNativeColors(True)
    ui.setUseNativeFonts(True)
    ui.setUseLargerTextScale(True)
    # end::native-theme-os-settings[]
