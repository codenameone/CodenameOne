# Python twin of 3d-graphics-java-007.
from java.com.codename1.gaming import GameView
from java.com.codename1.gpu import PostProcess


def snippet():
    # tag::3d-graphics-java-007[]
    class _View(GameView):
        def update(self, deltaSeconds):
            pass

    view = _View()
    (view.getEnvironment()
        .setFog(0xffb9c6cf, 0.0075, 0.05)
        .setHemisphere(0xffa9bdd2, 0xff4f5a3c)
        .setToneMapping(True)
        .setExposure(1.3)
        .setSky(0xff4f7fb8, 0xffb9c6cf, 0xfffff0d0, 0.45))
    view.getLight().setShadows(True).setShadowMap(2048, 18.0)
    view.setPostProcess(PostProcess()
        .setBloom(0.78, 0.55)
        .setGrade(1.12, 0.86, 0xff0b1720, 0xfffff2dc)
        .setVignette(0.42)
        .setGrain(0.035))
    # end::3d-graphics-java-007[]
    return view
