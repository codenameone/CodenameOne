# Python twin of accessibility-semantics-roles (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui.accessibility import AccessibilityCheckedState, AccessibilityRole
from java.java.lang import Boolean


def snippet(wifiSwitch, title):
    # tag::accessibility-semantics-roles[]
    (wifiSwitch.getSemantics()
            .setRole(AccessibilityRole.SWITCH)
            .setLabel("Wi-Fi")
            .setChecked(AccessibilityCheckedState.CHECKED)
            .setEnabled(Boolean.TRUE)
            .setHint("Double tap to turn Wi-Fi off"))

    (title.getSemantics()
            .setHeadingLevel(2)
            .setIdentifier("network-heading"))
    # end::accessibility-semantics-roles[]
