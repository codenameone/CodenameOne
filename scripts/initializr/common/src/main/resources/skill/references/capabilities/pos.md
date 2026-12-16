# com.codename1.pos

Public API in `com.codename1.pos` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

BarcodeReader |  | com.codename1.pos.BarcodeReader | A barcode scanner that reports each code it reads. | 
BroadcastScanner |  | com.codename1.pos.BroadcastScanner | A scanner that delivers its reads as Android broadcasts: the common base of SunmiScanner and DataWedgeScanner. | 
CashDrawer |  | com.codename1.pos.CashDrawer | A cash drawer. | 
com.codename1.pos |  | com.codename1.pos | Point-of-sale peripherals: ESC/POS receipt printers and the cash drawer they drive, customer pole displays and serial barcode scanners, over the byte links of com.codename1.io.link. | 
com.codename1.pos.spi |  | com.codename1.pos.spi | The port side of the smart-POS peripherals in com.codename1.pos and of the app-to-app payment bridge in com.codename1.payment.terminal.intent: the interface a platform implements over its own APIs. | 
CustomerDisplay |  | com.codename1.pos.CustomerDisplay | A customer-facing pole display with the Epson DM-D (ESC/POS) command set, two lines of 20 characters by default, as most VFD and LCD pole displays accept. | 
DataWedgeScanner |  | com.codename1.pos.DataWedgeScanner | A Zebra scanner driven by DataWedge. | 
EpsonEposPrinter |  | com.codename1.pos.EpsonEposPrinter | An Epson network receipt printer driven through ePOS-Print, the XML service built into Epson's TM-m30, TM-T88VI/VII and other ePOS-capable models. | 
EscPosPrinter |  | com.codename1.pos.EscPosPrinter | A receipt printer that speaks ESC/POS -- Epson, Star in ESC/POS mode, Bixolon, Xprinter and most thermal printers -- over the network (port 9100), a serial line or USB. | 
LinkScanner |  | com.codename1.pos.LinkScanner | A barcode scanner that sends each code as a line over a serial port, USB serial or TCP. | 
MtSicsScale |  | com.codename1.pos.MtSicsScale | A scale that speaks MT-SICS, the command set of Mettler Toledo balances and many compatible scales, over a serial, USB serial or network link. | 
PosBridge |  | com.codename1.pos.spi.PosBridge | What a port offers the smart-POS classes: a built-in printer service, broadcast scanners and launching another application for a result. | 
PosSession |  | com.codename1.pos.PosSession | One checkout station: a payment terminal and the peripherals around it. | 
ReceiptDocument |  | com.codename1.pos.ReceiptDocument | A receipt described independently of any printer: text lines with emphasis, alignment and size, QR codes, images, feeds and a cut. | 
ReceiptPrinter | receipt printer, ESC/POS, thermal printer | com.codename1.pos.ReceiptPrinter | A printer that prints a ReceiptDocument. | 
Scale |  | com.codename1.pos.Scale | A weighing scale, such as a checkout scale for produce. | 
StarCloudPrnt |  | com.codename1.pos.StarCloudPrnt | The server side of Star CloudPRNT: a queue of print jobs that a Star printer (mC-Print, TSP100IV and others) collects by polling a URL you configure on it. | 
SunmiPrinter |  | com.codename1.pos.SunmiPrinter | The printer built into Sunmi smart-POS terminals, reached through Sunmi's printer service on the device. | 
SunmiScanner |  | com.codename1.pos.SunmiScanner | The scanner built into Sunmi terminals, whose scanner service broadcasts each read as com.sunmi.scanner.ACTION_DATA_CODE_RECEIVED with the text in the data extra. | 
Weight |  | com.codename1.pos.Weight | A weight read from a Scale. | 
