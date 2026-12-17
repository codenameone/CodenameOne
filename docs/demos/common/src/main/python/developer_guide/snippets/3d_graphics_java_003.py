# Python twin of 3d-graphics-java-003.
from java.com.codename1.gpu import IndexBuffer, Mesh, PrimitiveType, VertexBuffer, VertexFormat


def snippet(device):
    # tag::3d-graphics-java-003[]
    vb = device.createVertexBuffer(VertexFormat.POSITION_NORMAL_TEXCOORD, 4)
    vb.setData([])  # px,py,pz, nx,ny,nz, u,v per vertex
    ib = device.createIndexBuffer(6)
    ib.setData([0, 1, 2, 0, 2, 3])
    mesh = Mesh(vb, ib, PrimitiveType.TRIANGLES)
    # end::3d-graphics-java-003[]
