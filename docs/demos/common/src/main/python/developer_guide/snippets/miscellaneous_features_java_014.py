# Python twin of miscellaneous-features-java-014 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet():
    # tag::miscellaneous-features-java-014[]
    UIManager.getInstance().localize("KeyInBundle", "DefaultValue")
    # end::miscellaneous-features-java-014[]
