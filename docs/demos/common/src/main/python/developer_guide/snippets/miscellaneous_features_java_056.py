# Python twin of miscellaneous-features-java-056 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import UIManager
from java.java.util import HashMap


def snippet():
    # tag::miscellaneous-features-java-056[]
    # the port reads these through UIManager.localize(). There is only one
    # bundle, so add to the installed one rather than replacing it -- a
    # fresh map here would drop every other localized string in the app.
    # setBundle keeps whatever map it was handed, so the installed one may
    # be immutable -- copy before adding
    installed = UIManager.getInstance().getBundle()
    bundle = HashMap() if installed is None else HashMap(installed)
    # the bare key is the body of the first prompt; the suffixed ones
    # dress the follow-up dialog that sends the user to settings
    bundle.put("android.permission.ACCESS_BACKGROUND_LOCATION",
            "Reminders need your location while the app is closed.")
    bundle.put("android.permission.ACCESS_BACKGROUND_LOCATION.title",
            "Location needed")
    bundle.put("android.permission.ACCESS_BACKGROUND_LOCATION.explanation_body",
            "Choose \"Allow all the time\" so reminders still arrive when the app is closed.")
    bundle.put("android.permission.ACCESS_BACKGROUND_LOCATION.explanation_title",
            "One more step")
    bundle.put("android.permission.ACCESS_BACKGROUND_LOCATION.settings", "Open settings")
    bundle.put("android.permission.ACCESS_BACKGROUND_LOCATION.ok", "Done")
    bundle.put("android.permission.ACCESS_BACKGROUND_LOCATION.cancel", "Not now")
    UIManager.getInstance().setBundle(bundle)
    # end::miscellaneous-features-java-056[]
