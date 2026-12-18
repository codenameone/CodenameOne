# Python twin of clockFace (External-Surfaces.asciidoc).
from java.com.codename1.surfaces import SurfaceColor, SurfaceVector

ACCENT_COLOR = 0xff6a1b9a  # the application's accent, as in the surrounding sample


def snippet():
    # tag::clockFace[]
    face = (SurfaceVector(200, 200)
            .fillEllipse(100, 100, 96, 96, SurfaceColor.rgb(0xfffafafa, 0xff1c1c1e))
            .strokeEllipse(100, 100, 96, 96, 4, SurfaceColor.rgb(ACCENT_COLOR)))
    for hour in range(12):
        quarter = hour % 3 == 0
        (face.beginRotation(hour * 30.0, 100, 100)
                .line(100, 10, 100, 24 if quarter else 18, 5 if quarter else 3, SurfaceColor.LABEL)
                .endRotation())
    (face.beginRotation("hourAngle", 100, 100)
            .line(100, 100, 100, 52, 8, SurfaceColor.LABEL)
            .endRotation()
            .beginRotation("minuteAngle", 100, 100)
            .line(100, 100, 100, 26, 5, SurfaceColor.rgb(ACCENT_COLOR))
            .endRotation()
            .fillEllipse(100, 100, 6, 6, SurfaceColor.rgb(ACCENT_COLOR)))
    return face
    # end::clockFace[]
