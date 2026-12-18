# Python twin of miscellaneous-features-java-007 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::miscellaneous-features-java-007[]
    UIManager.getInstance().setUseLargerTextScale(True)
    # end::miscellaneous-features-java-007[]
