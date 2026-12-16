# com.codename1.hardware

Public API in `com.codename1.hardware` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CanBus |  | com.codename1.hardware.CanBus | A CAN network interface, opened through Hardware#openCan(String). | 
CanFrame |  | com.codename1.hardware.CanFrame | One classic CAN frame: an identifier and up to eight data bytes. | 
com.codename1.hardware |  | com.codename1.hardware | Buses and pins of embedded devices: GPIO lines (GpioPin, GpioListener), I2C (I2cDevice), SPI (SpiDevice), serial ports (SerialPort), PWM (PwmChannel), CAN (CanBus, CanFrame), the hardware watchdog (Watchdog) and backl... | 
GpioListener |  | com.codename1.hardware.GpioListener | Receives edge events from a GpioPin that was opened as an input with edge detection. | 
GpioPin |  | com.codename1.hardware.GpioPin | A claimed GPIO line, opened through Hardware#openGpioOutput(String, int, boolean) or Hardware#openGpioInput(String, int, int, int). | 
Hardware | GPIO, I2C, SPI, serial port, Raspberry Pi, embedded hardware, CAN bus | com.codename1.hardware.Hardware | Entry point to the buses and pins of the device the application runs on: GPIO lines, I2C, SPI, serial ports, PWM, CAN, the hardware watchdog and the display backlight. | 
HardwareException |  | com.codename1.hardware.HardwareException | Thrown when a hardware bus or pin cannot be opened or an I/O operation on it fails: the device node is absent, the process lacks permission for it, the line is already claimed, or the peripheral did not acknowledge. | 
I2cDevice |  | com.codename1.hardware.I2cDevice | A device on an I2C bus, opened through Hardware#openI2c(int, int). | 
PwmChannel |  | com.codename1.hardware.PwmChannel | A hardware PWM channel, opened through Hardware#openPwm(int, int). | 
SerialPort |  | com.codename1.hardware.SerialPort | A serial port in raw mode, opened through Hardware#openSerial(String, int, int, int, int). | 
SpiDevice |  | com.codename1.hardware.SpiDevice | A device on an SPI bus, opened through Hardware#openSpi(int, int, int, int, int). | 
Watchdog |  | com.codename1.hardware.Watchdog | The hardware watchdog, opened through Hardware#openWatchdog(int). | 
