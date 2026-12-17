# Python twin of mcp-start-socket (MCP-Headless-API.asciidoc).
from java.com.codename1.mcp import MCP


def snippet():
    # tag::mcp-start-socket[]
    MCP.startSocketServer(8765)
    # end::mcp-start-socket[]
