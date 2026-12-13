# Python twin of device-input-and-form-factors-java-005 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN, DevicePosture


def snippet(layoutForTableTop):
    # tag::device-input-and-form-factors-java-005[]
    p = CN.getDevicePosture()
    # isTableTop() is true for book posture too, so check the hinge is
    # horizontal before laying out top-and-bottom
    if (p.isFoldable() and p.isTableTop()
            and p.getFoldOrientation() == DevicePosture.FOLD_ORIENTATION_HORIZONTAL):
        layoutForTableTop(p.getFoldBounds(None))
    # end::device-input-and-form-factors-java-005[]
