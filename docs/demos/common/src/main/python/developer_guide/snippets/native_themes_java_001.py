# Python twin of native-themes-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN
from java.com.codename1.ui.plaf import UIManager
from java.java.util import Hashtable


def snippet():
    # tag::native-themes-java-001[]
    override = Hashtable()
    override.put("@accent-color", "ff2d95")
    override.put("@accent-color-dark", "ff2d95")
    override.put("@accent-pressed-color", "c71a75")
    override.put("@accent-pressed-color-dark", "c71a75")
    override.put("@accent-on-color", "ffffff")
    # every colour that has a -dark twin needs both, or dark mode keeps the
    # theme's original value for the half you left out
    override.put("@accent-on-color-dark", "ffffff")
    override.put("@accent-disabled-color", "f9a8d0")
    override.put("@accent-disabled-color-dark", "7a1547")
    override.put("@accent-container-color", "ff2d95")
    override.put("@accent-container-color-dark", "ff2d95")
    override.put("@accent-on-container-color", "ffffff")
    override.put("@accent-on-container-color-dark", "ffffff")
    UIManager.getInstance().addThemeProps(override)
    # null before the first form is shown, which is exactly when a branded
    # flavour applies its overrides; forms built afterwards pick the new
    # props up on their own
    current = CN.getCurrentForm()
    if current is not None:
        current.refreshTheme()
    # end::native-themes-java-001[]
