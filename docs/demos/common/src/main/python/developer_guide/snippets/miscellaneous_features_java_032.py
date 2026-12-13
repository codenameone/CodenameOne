# Python twin of miscellaneous-features-java-032 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.l10n import L10NManager
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout
from java.java.util import Date


def snippet():
    # tag::miscellaneous-features-java-032[]
    hi = Form("Pull To Refresh", BoxLayout.y())
    hi.getContentPane().addPullToRefresh(lambda: hi.add("Pulled at " + L10NManager.getInstance().formatDateTimeShort(Date())))
    hi.show()
    # end::miscellaneous-features-java-032[]
