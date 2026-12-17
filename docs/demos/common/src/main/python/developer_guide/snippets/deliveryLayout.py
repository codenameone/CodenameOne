# Python twin of deliveryLayout (External-Surfaces.asciidoc).
from java.com.codename1.surfaces import SurfaceColor, SurfaceColumn, SurfaceDynamicText, SurfaceFontWeight, SurfaceImage, SurfaceProgress, SurfaceRow, SurfaceText

ACCENT_COLOR = 0xff6a1b9a  # the application's accent, as in the surrounding sample


def snippet(courierAvatar):
    # tag::deliveryLayout[]
    params = {"orderId": "CN1-12345"}
    return (SurfaceColumn().setSpacing(6).setPadding(12)
            .add(SurfaceRow().setSpacing(10)
                    .add(SurfaceImage(courierAvatar)
                            .setSize(40, 40).setCornerRadius(20))
                    .add(SurfaceColumn().setSpacing(2).setWeight(1)
                            .add(SurfaceText("${status}")
                                    .setFontSize(15)
                                    .setFontWeight(SurfaceFontWeight.SEMIBOLD)
                                    .setMaxLines(1))
                            .add(SurfaceDynamicText(
                                    SurfaceDynamicText.STYLE_TIMER_DOWN, "eta")
                                    .setFontSize(24)
                                    .setFontWeight(SurfaceFontWeight.BOLD)
                                    .setColor(SurfaceColor.ACCENT))))
            .add(SurfaceProgress(SurfaceProgress.STYLE_LINEAR)
                    .setValueState("progress")
                    .setColor(SurfaceColor.rgb(ACCENT_COLOR)))
            .setAction("open_order", params))
    # end::deliveryLayout[]
