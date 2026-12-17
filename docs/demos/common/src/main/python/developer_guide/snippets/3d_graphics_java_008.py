# Python twin of 3d-graphics-java-008.
from java.com.codename1.gpu import Material
from java.com.codename1.gpu.shaders import ScenePresets, Surface, Water


def snippet(device):
    # tag::3d-graphics-java-008[]
    # A harbour: the dusk preset sets light, fog, ambient and the post chain,
    # and every surface comes from the library.
    look = ScenePresets.harbourDusk()
    look.apply(device)
    sky = Material(Material.Type.UNLIT).setShader(look.getSky()).setFogged(False)
    sea = Material(Material.Type.PBR).setShader(
            Water.ocean().setUniform(Water.WAVE_HEIGHT, 0.6))
    quay = Material(Material.Type.PBR).setShader(Surface.concrete())
    crates = Material(Material.Type.PBR).setShader(Surface.paintedMetal())
    post = look.getPost().setGodRays(0.5).setFxaa(True)
    # end::3d-graphics-java-008[]
