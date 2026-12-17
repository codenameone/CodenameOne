# Python twin of permissionPromptLocalization (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import UIManager
from java.java.util import Hashtable


def snippet():
    # tag::permissionPromptLocalization[]
    bundle = Hashtable()
    bundle.put("android.permission.READ_CONTACTS", "Localized rationale for contacts")
    bundle.put("android.permission.READ_CONTACTS.title", "Localized permission title")
    bundle.put("android.permission.READ_CONTACTS.askAgain", "Localized ask again")
    bundle.put("android.permission.READ_CONTACTS.dontAsk", "Localized don't ask")
    UIManager.getInstance().setBundle(bundle)
    # end::permissionPromptLocalization[]
