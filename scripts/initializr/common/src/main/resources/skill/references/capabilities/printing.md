# com.codename1.printing

Public API in `com.codename1.printing` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.printing |  | com.codename1.printing | Cross platform printing: hand a PDF or image file to the platform printing system, which shows the native print dialog where the user picks a printer and confirms the job. | 
Printer | print, AirPrint, PrintManager, print document | com.codename1.printing.Printer | Cross platform printing API that hands a document to the platform printing system, typically by popping up the native print dialog where the user picks a printer and options. | references/printing.md
PrintResult |  | com.codename1.printing.PrintResult | Outcome of a print request initiated through Printer or com.codename1.ui.Display#print. | 
PrintResultListener |  | com.codename1.printing.PrintResultListener | Receives the outcome of a print request. | 
