# com.codename1.bluetooth

Public API in `com.codename1.bluetooth` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AdapterState |  | com.codename1.bluetooth.AdapterState | Lifecycle states of the local Bluetooth adapter, a union of the Android BluetoothAdapter states and the iOS CBManagerState values. | 
AdapterStateListener |  | com.codename1.bluetooth.AdapterStateListener | Observes local adapter state changes registered via Bluetooth#addAdapterStateListener(AdapterStateListener). | 
AdvertiseData |  | com.codename1.bluetooth.le.server.AdvertiseData | The payload to advertise via BluetoothLE.startAdvertising. | 
AdvertisementData |  | com.codename1.bluetooth.le.AdvertisementData | The parsed payload of a BLE advertisement: local name, advertised service UUIDs, manufacturer data, service data and TX power. | 
AdvertiseMode |  | com.codename1.bluetooth.le.server.AdvertiseMode | Advertising-interval trade-off, mirroring Android's advertise modes. | 
AdvertiseSettings |  | com.codename1.bluetooth.le.server.AdvertiseSettings | Options for BluetoothLE.startAdvertising. | 
BleAdvertisement |  | com.codename1.bluetooth.le.server.BleAdvertisement | Live handle of a running advertisement returned by BluetoothLE.startAdvertising. | 
BleCentral |  | com.codename1.bluetooth.le.server.BleCentral | A remote central connected to the local GattServer -- the mirror image of BlePeripheral when this device acts as the peripheral. | 
BlePeripheral |  | com.codename1.bluetooth.le.BlePeripheral | A remote BLE peripheral: connection lifecycle, GATT client operations and L2CAP channels. | 
BleScan |  | com.codename1.bluetooth.le.BleScan | Live handle of a running BLE scan returned by BluetoothLE#startScan(ScanSettings, ScanListener). | 
Bluetooth |  | com.codename1.bluetooth.Bluetooth | Entry point for the Codename One Bluetooth API -- adapter state, runtime permissions and the capability queries that let cross-platform code branch cleanly. | 
BluetoothClassic | Bluetooth classic, SPP, RFCOMM, serial over bluetooth | com.codename1.bluetooth.classic.BluetoothClassic | The classic Bluetooth (BR/EDR) role: device discovery, bonding and RFCOMM stream connections. | 
BluetoothDevice |  | com.codename1.bluetooth.BluetoothDevice | Identity of a remote Bluetooth device, shared by the LE and classic stacks. | 
BluetoothError |  | com.codename1.bluetooth.BluetoothError | Typed error codes carried by every BluetoothException fired through the failure path of the asynchronous Bluetooth APIs. | 
BluetoothException |  | com.codename1.bluetooth.BluetoothException | Thrown via the failure path of every AsyncResource returned by the Bluetooth APIs. | 
BluetoothLE | Bluetooth Low Energy, BLE, CoreBluetooth, flutter_blue, GATT client, scan BLE devices | com.codename1.bluetooth.le.BluetoothLE | The BLE central role: scanning for peripherals and re-obtaining known ones. | 
BluetoothPermission |  | com.codename1.bluetooth.BluetoothPermission | The runtime permissions the Bluetooth API may need, abstracted across platforms. | 
BluetoothUuid |  | com.codename1.bluetooth.BluetoothUuid | Immutable 128-bit Bluetooth UUID value type used throughout the com.codename1.bluetooth API for services, characteristics and descriptors. | 
BondState |  | com.codename1.bluetooth.BondState | Pairing state of a remote BluetoothDevice. | 
ClassicDiscovery |  | com.codename1.bluetooth.classic.ClassicDiscovery | Live handle of a running classic discovery (inquiry scan, ~12 seconds) returned by BluetoothClassic#startDiscovery(ClassicDiscoveryListener). | 
ClassicDiscoveryListener |  | com.codename1.bluetooth.classic.ClassicDiscoveryListener | Receives device sightings during a classic discovery started via BluetoothClassic#startDiscovery(ClassicDiscoveryListener). | 
ClassicScanResult |  | com.codename1.bluetooth.classic.ClassicScanResult | One device sighting during a classic discovery, delivered to a ClassicDiscoveryListener. | 
com.codename1.bluetooth |  | com.codename1.bluetooth | Cross-platform Bluetooth API: adapter state, runtime permissions and capability queries. | 
com.codename1.bluetooth.classic |  | com.codename1.bluetooth.classic | Classic Bluetooth (BR/EDR): inquiry discovery (ClassicDiscovery), bonded-device listing and RFCOMM stream connections (RfcommConnection, RfcommServer). | 
com.codename1.bluetooth.gatt |  | com.codename1.bluetooth.gatt | The client-side GATT model discovered on a remote peripheral: GattService, GattCharacteristic (read/write/subscribe), GattDescriptor, notification listeners and ATT status codes. | 
com.codename1.bluetooth.le |  | com.codename1.bluetooth.le | BLE central role: scanning (BluetoothLE, ScanSettings, ScanFilter, ScanResult, BleScan), connections and the GATT client (BlePeripheral, connection events) and L2CAP connection-oriented channels (L2capChannel, L2capSe... | 
com.codename1.bluetooth.le.server |  | com.codename1.bluetooth.le.server | BLE peripheral role: the local GATT server (GattServer, GattLocalService, GattLocalCharacteristic, request envelopes) and advertising (AdvertiseSettings, AdvertiseData, BleAdvertisement). | 
ConnectionEvent |  | com.codename1.bluetooth.le.ConnectionEvent | Payload of a ConnectionListener callback describing a BlePeripheral state transition. | 
ConnectionListener |  | com.codename1.bluetooth.le.ConnectionListener | Observes BlePeripheral connection state transitions registered via BlePeripheral#addConnectionListener(ConnectionListener). | 
ConnectionOptions |  | com.codename1.bluetooth.le.ConnectionOptions | Options for BlePeripheral#connect(ConnectionOptions). | 
ConnectionPriority |  | com.codename1.bluetooth.le.ConnectionPriority | Connection-interval preference requested via BlePeripheral#requestConnectionPriority(ConnectionPriority). | 
ConnectionState |  | com.codename1.bluetooth.le.ConnectionState | Lifecycle states of a BlePeripheral connection. | 
DeviceType |  | com.codename1.bluetooth.DeviceType | The transport family a remote BluetoothDevice supports, mirroring Android's device-type classification. | 
GattCharacteristic |  | com.codename1.bluetooth.gatt.GattCharacteristic | A characteristic of a remote GattService -- the unit of data exchange with a BLE peripheral. | 
GattDescriptor |  | com.codename1.bluetooth.gatt.GattDescriptor | A descriptor of a remote GattCharacteristic. | 
GattLocalCharacteristic |  | com.codename1.bluetooth.le.server.GattLocalCharacteristic | A characteristic definition of a local GattLocalService served by this device's GattServer. | 
GattLocalDescriptor |  | com.codename1.bluetooth.le.server.GattLocalDescriptor | A descriptor definition of a local GattLocalCharacteristic served by this device's GattServer. | 
GattLocalService |  | com.codename1.bluetooth.le.server.GattLocalService | A service definition added to this device's GattServer via GattServer#addService(GattLocalService). | 
GattNotificationListener |  | com.codename1.bluetooth.gatt.GattNotificationListener | Receives characteristic value changes (notifications and indications) after subscribing via GattCharacteristic#subscribe(GattNotificationListener). | 
GattReadRequest |  | com.codename1.bluetooth.le.server.GattReadRequest | A read request from a connected central, delivered to GattServerListener#characteristicReadRequest(GattReadRequest) or GattServerListener#descriptorReadRequest(GattReadRequest). | 
GattServer |  | com.codename1.bluetooth.le.server.GattServer | The local GATT server, opened via BluetoothLE.openGattServer when this device acts as a BLE peripheral. | 
GattServerAdapter |  | com.codename1.bluetooth.le.server.GattServerAdapter | Convenience GattServerListener with empty implementations -- extend it and override only the events you handle. | 
GattServerListener |  | com.codename1.bluetooth.le.server.GattServerListener | Receives the events of a local GattServer: requests from centrals, subscription changes and central connections. | 
GattService |  | com.codename1.bluetooth.gatt.GattService | A service discovered on a remote GATT server via BlePeripheral#discoverServices(). | 
GattStatus |  | com.codename1.bluetooth.gatt.GattStatus | ATT protocol status codes, used both to interpret remote GATT failures and to respond to requests when acting as a GATT server. | 
GattWriteRequest |  | com.codename1.bluetooth.le.server.GattWriteRequest | A write request from a connected central, delivered to GattServerListener#characteristicWriteRequest(GattWriteRequest) or GattServerListener#descriptorWriteRequest(GattWriteRequest). | 
L2capChannel |  | com.codename1.bluetooth.le.L2capChannel | An open L2CAP connection-oriented channel -- a raw bidirectional byte stream to a peripheral, obtained via BlePeripheral#openL2capChannel(int, boolean) on the central side or accepted from an L2capServer on the periph... | 
L2capServer |  | com.codename1.bluetooth.le.L2capServer | A listening L2CAP endpoint on the local device, opened via BluetoothLE.openL2capServer(boolean) when acting as a peripheral. | 
RfcommConnection |  | com.codename1.bluetooth.classic.RfcommConnection | An open RFCOMM (Serial Port Profile style) stream connection to a classic Bluetooth device, obtained via BluetoothClassic#connect or accepted from an RfcommServer. | 
RfcommServer |  | com.codename1.bluetooth.classic.RfcommServer | A listening RFCOMM endpoint (SPP server) registered with the local SDP database via BluetoothClassic#listen(String, BluetoothUuid, boolean). | 
ScanFilter |  | com.codename1.bluetooth.le.ScanFilter | A single scan filter -- all criteria set on one filter are AND-combined; multiple filters added to a ScanSettings are OR-combined. | 
ScanListener |  | com.codename1.bluetooth.le.ScanListener | Receives advertisement sightings during a scan started via BluetoothLE#startScan(ScanSettings, ScanListener). | 
ScanMode |  | com.codename1.bluetooth.le.ScanMode | Power/latency trade-off of a BLE scan, mirroring Android's scan modes. | 
ScanResult |  | com.codename1.bluetooth.le.ScanResult | One advertisement sighting delivered to a ScanListener during a scan. | 
ScanSettings |  | com.codename1.bluetooth.le.ScanSettings | Options for a BLE scan started via BluetoothLE#startScan(ScanSettings, ScanListener). | 
TxPowerLevel |  | com.codename1.bluetooth.le.server.TxPowerLevel | Transmit power for advertising, trading range against battery. | 
