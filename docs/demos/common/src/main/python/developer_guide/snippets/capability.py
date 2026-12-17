# Python twin of capability (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.continuity import Continuity


def snippet(showBanner):
    # tag::capability[]
    def describeWhatThisDeviceCanDo():
        if Continuity.isContinuationSupported():
            showBanner("Open this app on your other device to carry on there.")
    # end::capability[]
