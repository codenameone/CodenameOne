# Python twin of addThemeProps (scripts/developer-guide/python_twins.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet(theme):
    # tag::addThemeProps[]
    UIManager.getInstance().addThemeProps(theme.getTheme("NameOfLayerTheme"))
    # end::addThemeProps[]
