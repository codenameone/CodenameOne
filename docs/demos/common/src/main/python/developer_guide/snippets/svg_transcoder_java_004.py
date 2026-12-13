# Python twin of svg-transcoder-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import ScaleImageLabel
from java.com.codename1.ui import Form
from java.com.codename1.ui.util import Resources
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::svg-transcoder-java-004[]
    form = Form("Rive", BorderLayout())
    juice = Resources.getGlobalResources().getImage("juice.riv")
    form.add(BorderLayout.CENTER, ScaleImageLabel(juice))
    form.show()
    # end::svg-transcoder-java-004[]
