# com.codename1.nfc

Public API in `com.codename1.nfc` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

ApduResponse |  | com.codename1.nfc.ApduResponse | Helpers for working with the ISO 7816 status word (SW1/SW2) trailer at the end of every APDU response. | 
com.codename1.nfc |  | com.codename1.nfc | Near Field Communication (NFC) API: read and write NDEF messages, exchange APDUs with contactless smart cards, and host-emulate as a card. | 
HostCardEmulationService |  | com.codename1.nfc.HostCardEmulationService | Application-supplied handler for Host Card Emulation (HCE) -- the mode where the device acts as a contactless smart card and answers APDUs from a nearby reader/terminal. | 
IsoDep |  | com.codename1.nfc.IsoDep | ISO 14443-4 / ISO 7816-4 technology view: send APDU command-response pairs to a contactless smart card (EMV payment, ePassport, government ID, transit). | 
MifareClassic |  | com.codename1.nfc.MifareClassic | NXP MIFARE Classic 1K/4K technology view. | 
MifareUltralight |  | com.codename1.nfc.MifareUltralight | NXP MIFARE Ultralight / Ultralight C / NTAG21x technology view. | 
NdefMessage |  | com.codename1.nfc.NdefMessage | An NDEF message -- the payload of an NDEF-formatted tag. | 
NdefRecord |  | com.codename1.nfc.NdefRecord | A single NDEF (NFC Data Exchange Format) record. | 
Nfc | NFC, read NFC tag, NDEF, CoreNFC, nfc_manager | com.codename1.nfc.Nfc | Entry point for the Codename One NFC API -- read and write NDEF messages, exchange APDUs with smart cards, and host-emulate as a contactless card. | 
NfcA |  | com.codename1.nfc.NfcA | NFC-A (ISO 14443-3A) raw transceive view. | 
NfcB |  | com.codename1.nfc.NfcB | NFC-B (ISO 14443-3B) raw transceive view. | 
NfcError |  | com.codename1.nfc.NfcError | Typed error codes returned by Nfc and HostCardEmulationService when an asynchronous NFC operation fails. | 
NfcException |  | com.codename1.nfc.NfcException | Thrown via the failure path of an AsyncResource returned by Nfc when an NFC read, write, or HCE operation fails. | 
NfcF |  | com.codename1.nfc.NfcF | FeliCa (JIS X 6319-4) technology view -- the contactless protocol used by Suica, PASMO, ICOCA and other Japanese transit / payment cards. | 
NfcListener |  | com.codename1.nfc.NfcListener | Callback for long-running tag-discovery sessions registered via Nfc#addTagListener(NfcListener). | 
NfcReadOptions |  | com.codename1.nfc.NfcReadOptions | Configures a single call to Nfc#readTag(NfcReadOptions) or Nfc#addTagListener(NfcListener). | 
NfcV |  | com.codename1.nfc.NfcV | ISO 15693 (vicinity-card) technology view. | 
Tag |  | com.codename1.nfc.Tag | A tag discovered by Nfc#readTag(NfcReadOptions) or Nfc#addTagListener(NfcListener). | 
TagTechnology |  | com.codename1.nfc.TagTechnology | Common surface for the low-level technology views attached to a Tag -- IsoDep, MifareClassic, MifareUltralight, NfcA, NfcB, NfcF, NfcV. | 
TagType |  | com.codename1.nfc.TagType | Tag technologies that a discovered Tag may support. | 
