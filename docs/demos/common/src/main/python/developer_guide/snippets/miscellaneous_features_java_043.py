# Python twin of miscellaneous-features-java-043 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.plaf import UIManager


def snippet(res, local):
    # tag::miscellaneous-features-java-043[]
    # the bundle id is the .properties base name, not the directory: the
    # archetype ships common/src/main/l10n/Bundle.properties
    bundle = res.getL10N("Bundle", local)
    if bundle is None:
        # a file with no _locale suffix is filed under the empty locale,
        # and getL10N is an exact lookup that will not fall back for you
        bundle = res.getL10N("Bundle", "")
    UIManager.getInstance().setBundle(bundle)
    # end::miscellaneous-features-java-043[]
