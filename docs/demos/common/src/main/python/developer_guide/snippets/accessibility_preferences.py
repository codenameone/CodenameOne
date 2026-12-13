# Python twin of accessibility-preferences (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import AccessibilityColorVisionDeficiency, CN
from java.java.lang import Boolean


def snippet(animatedChart, connectionStatus):
    # tag::accessibility-preferences[]
    if CN.isHighContrastEnabled():
        animatedChart.setUIID("HighContrastChart")

    # Important state always uses text or an icon as well as color. The
    # preference is an extra signal, not permission to use color alone.
    if (CN.isDifferentiateWithoutColorEnabled()
            or CN.getColorVisionDeficiency() != AccessibilityColorVisionDeficiency.NONE):
        connectionStatus.setText("Disconnected: action required")

    if CN.isReduceMotionEnabled():
        animatedChart.putClientProperty("animate", Boolean.FALSE)
    if CN.isReduceTransparencyEnabled():
        animatedChart.setUIID("OpaqueChart")
    # end::accessibility-preferences[]
