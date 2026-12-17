# Python twin of mcp-verbosity (MCP-Headless-API.asciidoc).
from java.com.codename1.mcp import MCP, MCPVerbosity


def snippet():
    # tag::mcp-verbosity[]
    # Echo every request and response to the log while debugging an agent:
    MCP.setVerbosity(MCPVerbosity.FULL)
    # end::mcp-verbosity[]
