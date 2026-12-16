# com.codename1.vpn

Public API in `com.codename1.vpn` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.vpn |  | com.codename1.vpn | Installing and controlling a VPN configuration. | 
com.codename1.vpn.profile |  | com.codename1.vpn.profile | Asking the operating system to run a standard VPN tunnel. | 
com.codename1.vpn.spi |  | com.codename1.vpn.spi | The seam between the portable com.codename1.vpn API and each platform's native VPN machinery. | 
com.codename1.vpn.tunnel |  | com.codename1.vpn.tunnel | Writing the tunnel itself, rather than asking the system to run one. | 
PacketBuffer |  | com.codename1.vpn.tunnel.PacketBuffer | One IP packet on its way through the tunnel. | 
TunnelBuffers |  | com.codename1.vpn.tunnel.TunnelBuffers | How a transport allocates and fills the buffers it pools. | 
TunnelConfiguration |  | com.codename1.vpn.tunnel.TunnelConfiguration | What the tunnel was started with. | 
TunnelHost |  | com.codename1.vpn.tunnel.TunnelHost | Runs a VpnTunnel over a TunnelTransport. | 
Tunnels |  | com.codename1.vpn.tunnel.Tunnels | Starts and stops a packet tunnel this application implements. | 
TunnelSetup |  | com.codename1.vpn.tunnel.TunnelSetup | What an application asks the platform to set up before its tunnel runs. | 
TunnelStopReason |  | com.codename1.vpn.tunnel.TunnelStopReason | Why a tunnel stopped. | 
TunnelTransport |  | com.codename1.vpn.tunnel.TunnelTransport | How packets reach the tunnel, which is where the two platforms differ. | 
Vpn | VPN, VpnService, NEVPNManager, network extension | com.codename1.vpn.profile.Vpn | Installing and controlling a VPN configuration the operating system runs for you. | 
VpnBridge |  | com.codename1.vpn.spi.VpnBridge | Internal service-provider interface implemented by each platform port to carry the com.codename1.vpn API onto the native VPN machinery: Apple's NEVPNManager and NETunnelProviderManager, and Android's VpnManager and Vp... | 
VpnError |  | com.codename1.vpn.VpnError | Typed error codes carried by VpnException. | 
VpnException |  | com.codename1.vpn.VpnException | Thrown through the failure path of every AsyncResource returned by the com.codename1.vpn APIs. | 
VpnProfile |  | com.codename1.vpn.profile.VpnProfile | A VPN configuration: which server, which protocol, and how to prove who you are. | 
VpnProtocol |  | com.codename1.vpn.VpnProtocol | The tunnelling protocol a configuration uses. | 
VpnStatus |  | com.codename1.vpn.VpnStatus | Where a VPN connection is in its life. | 
VpnStatusListener |  | com.codename1.vpn.profile.VpnStatusListener | Told when the tunnel's state changes. | 
VpnTunnel |  | com.codename1.vpn.tunnel.VpnTunnel | The packet loop, written once for both platforms. | 
