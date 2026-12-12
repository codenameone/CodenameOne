# Python twin of mcp-guard-start (MCP-Headless-API.asciidoc).
from java.com.codename1.mcp import MCP
from java.com.codename1.ui import Display


def snippet():
    # tag::mcp-guard-start[]
    if Display.getInstance().isDebuggableBuild():
        MCP.startSocketServer(8765)
    # end::mcp-guard-start[]
