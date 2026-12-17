# Python twin of smart-home-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.home import HomeAvailability, SmartHome, Trait
from java.com.codename1.io import Log
from java.com.codename1.ui import Label


def snippet(cnt):
    # tag::smart-home-java-001[]
    home = SmartHome.getInstance()
    availability = home.getAvailability()
    if availability == HomeAvailability.PROVIDER_NOT_INSTALLED or availability == HomeAvailability.PROVIDER_UPDATE_REQUIRED:
        home.openProviderSetup()
        return
    if availability == HomeAvailability.NOT_CONFIGURED:
        # Authorized, and the user has never set up a home. Sending them
        # to the ecosystem app is the only way forward.
        home.openEcosystemApp()
        return
    if availability == HomeAvailability.COMMISSIONING_ONLY:
        # The ordinary Android answer: accessories can be ADDED and not
        # read. Say so rather than rendering an empty house.
        Log.p("smart home is add-only on this build")

    def on_structures(structures, err):
        if err is not None:
            return
        h = home.getPrimaryStructure()
        if h is None:
            return
        for a in h.getAccessoriesSupporting(Trait.ON_OFF):
            cnt.add(Label(a.getName()))

    home.refresh().onResult(on_structures)
    # end::smart-home-java-001[]
