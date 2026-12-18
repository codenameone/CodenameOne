# Python twin of 3d-graphics-java-004.
from java.com.codename1.gpu import Material, Texture


def snippet(device, myImage):
    # tag::3d-graphics-java-004[]
    tex = device.createTexture(myImage)  # or createTexture(w, h, argb)
    # NEAREST keeps texel edges crisp, which is what the checkerboard in the
    # figure below needs. LINEAR is the better default for photographic
    # textures, where smoothing is wanted rather than avoided.
    tex.setFilter(Texture.Filter.NEAREST).setWrap(Texture.Wrap.REPEAT)
    m = Material(Material.Type.UNLIT).setTexture(tex)
    # end::3d-graphics-java-004[]
