# Python twin of svg-transcoder-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.util import Resources


def snippet():
    # tag::svg-transcoder-java-003[]
    spin = Resources.getGlobalResources().getImage("spinner.json")
    # or by stem, like a multi-image:
    spin2 = Resources.getGlobalResources().getImage("spinner")
    # end::svg-transcoder-java-003[]
