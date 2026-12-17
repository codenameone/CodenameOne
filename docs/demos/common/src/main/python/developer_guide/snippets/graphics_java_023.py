# Python twin of graphics-java-023.
from java.com.codename1.io import Log
from java.com.codename1.ui import Form, Graphics, Image, Stroke
from java.com.codename1.ui.geom import GeneralPath, Rectangle


def snippet():
    # tag::graphics-java-023[]
    duke: Image = None
    try:
        # duke.png is just the default Codename One icon copied into place
        duke = Image.createImage("/duke.png")
    except OSError as err:
        Log.e(err)
    finalDuke = duke

    hi = Form("Shape Clip")

    # We create a 50 x 100 shape, this is arbitrary since we can scale it easily
    path = GeneralPath()
    path.moveTo(20, 0)
    path.lineTo(30, 0)
    path.lineTo(30, 100)
    path.lineTo(20, 100)
    path.lineTo(20, 15)
    path.lineTo(5, 40)
    path.lineTo(5, 25)
    path.lineTo(20, 0)

    stroke = Stroke(0.5, Stroke.CAP_ROUND, Stroke.JOIN_ROUND, 4.0)

    def background(g: Graphics, rect: Rectangle):
        g.setColor(0xff)
        widthRatio: float = float(rect.getWidth()) / 50.0
        heightRatio: float = float(rect.getHeight()) / 100.0
        g.scale(widthRatio, heightRatio)
        g.translate(int(float(rect.getX()) / widthRatio), int(float(rect.getY()) / heightRatio))
        g.setClip(path)
        g.setAntiAliased(True)
        g.drawImage(finalDuke, 0, 0, 50, 100)
        g.setClip(path.getBounds())
        g.drawShape(path, stroke)
        g.translate(-int(float(rect.getX()) / widthRatio), -int(float(rect.getY()) / heightRatio))
        g.resetAffine()

    hi.getContentPane().getUnselectedStyle().setBgPainter(background)

    hi.show()
    # end::graphics-java-023[]
