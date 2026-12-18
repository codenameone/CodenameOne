# Python twin of media-edit-mcp.
from java.com.codename1.ai.edit import EditSession
from java.com.codename1.mcp import MCPServer
from java.com.codename1.ui import Image


def snippet():
    # tag::media-edit-mcp[]
    session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc))
    server = MCPServer()
    for t in session.toTools():
        server.addTool(t)
    # end::media-edit-mcp[]
