# Python twin of 3d-graphics-java-005.
from java.com.codename1.gpu import GltfLoader, Material
from java.com.codename1.ui import CN


def snippet(device):
    # tag::3d-graphics-java-005[]
    in_ = CN.getResourceAsStream("/boombox.glb")
    loaded = GltfLoader.loadModel(device, in_)
    material = Material(Material.Type.PHONG).setShininess(16.0)
    if loaded.getBaseColorTexture() is not None:
        material.setTexture(loaded.getBaseColorTexture())
    model = loaded.getMesh()           # draw it like any other mesh
    # end::3d-graphics-java-005[]
    return model
