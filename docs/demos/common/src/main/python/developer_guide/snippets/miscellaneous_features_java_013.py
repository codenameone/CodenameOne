# Python twin of miscellaneous-features-java-013 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.l10n import L10NManager


def snippet():
    # tag::miscellaneous-features-java-013[]
    local = L10NManager.getInstance().getLanguage()
    # end::miscellaneous-features-java-013[]
