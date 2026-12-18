# Python twin of mcp-add-tool (MCP-Headless-API.asciidoc).
from java.com.codename1.ai import Tool
from java.com.codename1.mcp import MCP


def snippet(signedInUser):
    # tag::mcp-add-tool[]
    def invoke(argumentsJson):
        return "{\"name\":\"" + signedInUser + "\"}"

    MCP.addTool(Tool(
            "current_user",
            "Returns the signed in user",
            "{\"type\":\"object\",\"properties\":{}}",
            invoke))
    # end::mcp-add-tool[]
