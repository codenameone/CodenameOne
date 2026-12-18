# Python twin of 3d-graphics-java-006.
from java.com.codename1.io import Log
from java.com.codename1.ui import CN
from java.java.lang import Math


def snippet(device):
    # tag::3d-graphics-java-006[]
    if CN.isGpuSupported():
        caps = device.getCapabilities()
        Log.p("GPU " + str(caps.getRendererName())
                + ", max texture " + str(caps.getMaxTextureSize())
                + ", shader level 3: " + str(caps.isShaderLevel3()))

        # Size the atlas to what this device can actually hold rather than
        # assuming a figure: the limit is as low as 2048 on older hardware.
        edge = Math.min(2048, caps.getMaxTextureSize())
        Log.p("atlas edge " + str(edge))

        if caps.isIntIndicesSupported():
            # 32-bit indices are available, so a mesh may exceed 65535 vertices
            pass
    # end::3d-graphics-java-006[]
