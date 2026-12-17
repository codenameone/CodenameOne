# Python twin of smart-home-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.home import SmartHome
from java.com.codename1.home.commissioning import CommissioningRequest, SetupPayload


def snippet(label):
    # tag::smart-home-java-005[]
    scannedCode = "MT:Y.K9042C00KA0648G00"
    commissioner = SmartHome.getInstance().getCommissioner()
    if not commissioner.isSupported():
        commissioner.openEcosystemApp()
        return

    # Validated here, in your own words, rather than failing inside the
    # operating system's sheet with wording about the app.
    try:
        payload = SetupPayload.parse(scannedCode)
    except ValueError as badCode:
        label.setText(str(badCode))
        return

    def on_commissioned(result, err):
        if err is not None:
            return
        if result.wasCommissionedToThisApp():
            SmartHome.getInstance().refresh()
        else:
            # Added to the user's home, and this app cannot
            # address it. Say that, rather than showing an empty
            # device screen.
            label.setText("Added " + str(result.getAccessoryName()) + " to your home")

    commissioner.commission(CommissioningRequest()
            .setSetupPayload(payload)
            .setSuggestedName("Kettle")).onResult(on_commissioned)
    # end::smart-home-java-005[]
