# Python twin of liveActivity (External-Surfaces.asciidoc).
from java.com.codename1.surfaces import LiveActivity, LiveActivityDescriptor, SurfaceColor, SurfaceDynamicText, SurfaceFontWeight, SurfaceImage, SurfaceProgress, SurfaceText
from java.java.lang import System

ACCENT_COLOR = 0xff6a1b9a  # the application's accent, as in the surrounding sample


def snippet(courierAvatar, buildDeliveryLayout, deliveryState):
    # tag::liveActivity[]
    eta = System.currentTimeMillis() + 4 * 60000
    descriptor = (LiveActivityDescriptor("delivery")
            .setContent(buildDeliveryLayout())
            .setCompactLeading(SurfaceImage(courierAvatar)
                    .setSize(24, 24).setCornerRadius(12))
            .setCompactTrailing(SurfaceDynamicText(
                    SurfaceDynamicText.STYLE_TIMER_DOWN, "eta")
                    .setFontSize(14).setColor(SurfaceColor.ACCENT))
            .setExpandedCenter(SurfaceText("${status}")
                    .setFontSize(16).setFontWeight(SurfaceFontWeight.SEMIBOLD))
            .setExpandedBottom(SurfaceProgress(SurfaceProgress.STYLE_LINEAR)
                    .setValueState("progress")
                    .setColor(SurfaceColor.rgb(ACCENT_COLOR)))
            .setTint(SurfaceColor.rgb(ACCENT_COLOR)))
    activity = LiveActivity.start(descriptor,
            deliveryState("Out for delivery", eta, 0.25))
    # end::liveActivity[]
