# Python twin of the-components-of-codename-one-java-077.
from java.com.codename1.components import ShareButton
from java.com.codename1.io import Log
from java.com.codename1.share import ShareResult


def snippet(form):
    # tag::the-components-of-codename-one-java-077[]
    sb = ShareButton()
    sb.setTextToShare("Check this out!")

    def onShareResult(result: ShareResult):
        if result.isSharedTo():
            Log.p("Shared to " + result.getPackageName())
        elif result.isDismissed():
            Log.p("User dismissed the share sheet")
        elif result.isFailed():
            Log.p("Share failed: " + str(result.getError()))

    sb.setShareResultListener(onShareResult)
    form.add(sb)
    # end::the-components-of-codename-one-java-077[]
