# Python twin of textureSource.
from java.com.codename1.vr import TextureSource


def snippet(pano, initialPixels):
    # tag::textureSource[]
    class _Source(TextureSource):
        def createTexture(self, device):
            return device.createTexture(1024, 512, initialPixels)

        def updateTexture(self, device, texture):
            # mutate pixels and re-upload as needed; return true when changed
            return False

        def dispose(self, device):
            pass

    pano.setTextureSource(_Source())
    # end::textureSource[]
    return pano
