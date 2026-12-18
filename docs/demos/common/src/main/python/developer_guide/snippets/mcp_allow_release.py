# Python twin of mcp-allow-release (MCP-Headless-API.asciidoc).
from java.com.codename1.mcp import MCP


def snippet():
    # tag::mcp-allow-release[]
    # Only for a build that ships to devices you control, such as a kiosk fleet:
    MCP.setAllowOnReleaseBuilds(True)
    MCP.startSocketServer(8765)
    # end::mcp-allow-release[]
