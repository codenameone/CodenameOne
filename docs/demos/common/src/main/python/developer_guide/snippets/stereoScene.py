# Python twin of stereoScene.
from java.com.codename1.gpu import Material, Matrix4, Primitives
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.vr import VRRenderer, VRView


def snippet():
    # tag::stereoScene[]
    class _Renderer(VRRenderer):
        def __init__(self):
            super().__init__()
            self.cube = None
            self.material = None

        def onInit(self, device):
            self.cube = Primitives.cube(device, 0.5)
            self.material = Material(Material.Type.PHONG).setColor(0xff3366ff)

        def onEyeFrame(self, device, eye, camera):
            device.draw(self.cube, self.material, Matrix4.translation(0.0, 0.0, -2.0))

        def onDispose(self, device):
            pass

    vr = VRView(_Renderer())
    vr.setContinuous(True)  # head tracked scenes want continuous rendering

    f = Form("VR", BorderLayout())
    f.add(BorderLayout.CENTER, vr)
    f.show()
    # end::stereoScene[]
    return f
