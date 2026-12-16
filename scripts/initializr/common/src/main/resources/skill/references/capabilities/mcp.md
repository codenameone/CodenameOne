# com.codename1.mcp

Public API in `com.codename1.mcp` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.mcp |  | com.codename1.mcp | Model Context Protocol (MCP) headless API for Codename One applications. | 
MCP | MCP, Model Context Protocol, agent tools server | com.codename1.mcp.MCP | Public entry point for the Codename One MCP headless API. | references/mcp-agent-control.md
MCPClientDescriptor |  | com.codename1.mcp.MCPClientDescriptor | Describes the MCP server entry to register with a host: the stable server name it appears under and the command line that launches the application in stdio MCP mode. | 
MCPClientRegistrar |  | com.codename1.mcp.MCPClientRegistrar | Detects installed MCP hosts and registers a Codename One application's stdio MCP server with them, so an end user can point Claude Desktop, Claude Code, Codex and similar tools at the application without editing confi... | 
MCPHttpClient |  | com.codename1.mcp.MCPHttpClient | A client for an MCP server reached over Streamable HTTP: it lists the server's tools and calls them. | 
MCPLoopbackSocketTransport |  | com.codename1.mcp.MCPLoopbackSocketTransport | Loopback socket MCP transport built on the portable com.codename1.io.Socket API, so an agent can attach to a running app on ANY port that can bind the loopback interface - a device or simulator, not only the desktop. | 
MCPServer |  | com.codename1.mcp.MCPServer | A Model Context Protocol server. | 
MCPTransport |  | com.codename1.mcp.MCPTransport | A bidirectional line delimited transport for MCP JSON-RPC messages. | 
MCPVerbosity |  | com.codename1.mcp.MCPVerbosity | How much of the MCP conversation the server echoes to the Codename One log, so a developer can watch and debug what an agent is doing. | 
