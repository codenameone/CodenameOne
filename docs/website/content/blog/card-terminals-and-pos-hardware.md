---
title: "Take Card Payments and Run a Register From Java"
slug: card-terminals-and-pos-hardware
url: /blog/card-terminals-and-pos-hardware/
date: '2026-12-15'
author: Shai Almog
description: "com.codename1.payment.terminal takes in-person card payments through Tap to Pay on iPhone and Android, Stripe, Square and Adyen readers, ZVT, nexo, vending machines and more than a dozen regional cloud terminals, all behind one PaymentTerminal class. com.codename1.pos adds the rest of the register: receipt printers, cash drawers, customer displays, barcode scanners and scales."
feed_html: "<img src=\"https://www.codenameone.com/blog/card-terminals-and-pos-hardware.jpg\" alt=\"Card payments and a whole register from Java\" /> Tap to Pay, more than twenty terminal providers and the printers, drawers, scanners and scales around them, with one checkout that works on phones, tablets and desktops."
series: ["release-2026-12-11"]
---

![Card payments and a whole register from Java](/blog/card-terminals-and-pos-hardware.jpg)

A point of sale app looks simple from the outside. A product grid, a cart, a pay button. Then you meet the hardware. The card reader has its own SDK, different on iOS and Android. The receipt printer speaks ESC/POS over the network, unless it's an Epson that wants XML over HTTP. The cash drawer opens through the printer. The barcode scanner pretends to be a keyboard, or a serial port, or broadcasts Android intents. The scale at the deli counter speaks a protocol from the 1990s. And the café in Munich wants its ZVT terminal, because that's what every till in Germany uses.

Most teams give up and buy a POS platform with its own lock-in and its own monthly fee. As of this week you can build the register yourself, in Java, and run it on an iPad, an Android tablet or a Windows box behind the counter.

## One terminal class, every provider

Every kind of terminal extends `PaymentTerminal`. Your checkout code calls `collect` and gets a result, and it doesn't change when the shop switches providers:

{{< mermaid >}}
flowchart TB
    C[Your checkout code] --> P[PaymentTerminal]
    P --> T[TapToPay<br/>the phone is the reader]
    P --> S[Stripe, Square,<br/>Adyen cloud and local]
    P --> Z[ZVT<br/>Germany, Austria, Switzerland]
    P --> N[nexo<br/>Swedbank Pay, Westpay]
    P --> R[Regional cloud terminals<br/>SumUp, Clover, Dojo, Mollie, Viva,<br/>Mercado Pago, Moneris, Paystack, Pine Labs, Paytm and more]
    P --> V[MDB<br/>vending machines]
{{< /mermaid >}}

That's more than twenty providers across Europe, the Americas, Africa, and Asia. The cloud terminals drive the provider's own reader through its REST API, so they work wherever the app has internet, including a desktop register and a web app. ZVT runs over a serial cable, USB or the network. Adyen's local mode talks to the terminal over the shop's own network, encrypted, with no internet round trip.

Amounts are in minor units, so 450 is $4.50, and every result is approved, declined, canceled, or failed. There's one more outcome that matters a lot: if the connection drops after the card was read, you get `TerminalOutcomeUnknownException`, never "declined." Telling a customer their payment failed when it went through is how you charge someone twice, and the API refuses to let you do it by accident.

## The phone is the card reader

Tap to Pay turns an iPhone or an Android phone into the reader. The customer holds a card or a phone to the back of yours, and that's it. There's nothing to pair:

```java {class="cn1-no-try"}
if (TapToPay.isSupported()) {
    TapToPay tap = new TapToPay(tokens, "tml_FDOtHwxAAdIJOh");
    tap.setMerchantDisplayName("Corner Bakery");
    TerminalPaymentRequest req = new TerminalPaymentRequest(450, "USD")
            .setProviderReference(clientSecretFromServer);
    tap.collect(req).ready(result -> {
        if (result.isApproved()) {
            Dialog.show("Paid", result.getTransactionId(), "OK", null);
        }
    });
}
```

Your server issues the Stripe connection tokens and creates the payment intent, the phone collects the card. The build does the platform work as soon as your code references Tap to Pay: it adds the Stripe Terminal SDK, the NFC and location permissions, and Apple's proximity reader entitlement. Apple grants that entitlement per developer account, so request it before your first iOS build. In the simulator a fake phone stands in for the reader, so you can build the whole checkout flow at your desk.

This is the setup for market stalls, food trucks, delivery drivers, home services and pop-up shops. Anyone with a Stripe account and a recent phone can take cards.

## The rest of the register

`com.codename1.pos` covers what sits around the card reader. `PosSession` ties it together: the terminal, the receipt printer, the cash drawer and a customer display, with one call to pay and print.

```java {class="cn1-no-try"}
SumUpTerminal.register();
TerminalSettings settings = new TerminalSettings()
        .set("readerId", "rdr_1JHCVHG5QJ8T0R4Q1FMA7ZKH0Y")
        .set("merchantCode", "MH4H92C7");
PaymentTerminal terminal = TerminalRegistry.create("sumup", settings);

EscPosPrinter printer = new EscPosPrinter(new TcpLink("192.168.1.60", 9100));
PosSession pos = new PosSession(terminal)
        .setPrinter(printer)
        .setDrawer(printer);

ReceiptDocument sale = new ReceiptDocument()
        .align(ReceiptDocument.CENTER).bold(true).line("CAFE").bold(false)
        .align(ReceiptDocument.LEFT)
        .columns("Latte", "3.50")
        .columns("Croissant", "2.20")
        .rule()
        .columns("Total", "5.70 EUR");
pos.pay(new TerminalPaymentRequest(570, "EUR"), sale)
        .ready(result -> Log.p("Paid: " + result.isApproved()));
```

Notice that the provider is a name and a settings object. Store those in the shop's configuration and the same app serves a SumUp café in Lisbon and a ZVT bakery in Vienna. That's how you sell one POS product into many markets.

The receipt is a `ReceiptDocument`, written once and printed on whatever's there: an ESC/POS thermal printer over the network, Bluetooth or USB, an Epson over ePOS-Print, a Star printer through CloudPRNT, or the printer built into a Sunmi terminal.

## Scanners, drawers and scales

The peripherals are where POS projects usually stall, so they're covered too:

```java {class="cn1-no-try"}
LinkScanner scanner = new LinkScanner(new SerialLink("/dev/ttyACM0", 9600));
scanner.start(code -> Log.p("Scanned " + code));

MtSicsScale scale = new MtSicsScale(new SerialLink("/dev/ttyUSB0", 9600));
scale.readStable().ready(w -> Log.p(w.getGrams() + " g"));
```

Barcode scanners come in every flavor: keyboard mode needs nothing, line scanners over serial or USB use `LinkScanner`, Android devices that broadcast scans use `BroadcastScanner`, Zebra devices use `DataWedgeScanner`, and Sunmi devices their own. Scales speak Mettler Toledo's MT-SICS, with `readStable()` waiting for the weight to settle before you charge for it. Cash drawers open through the printer or on their own, and a pole display shows the customer the total.

All of it travels over the same link classes, `SerialLink`, `TcpLink`, `UsbLink` and `BluetoothLink`, and `MemoryLink.pair()` gives you a fake device for unit tests. Links refuse to run on the EDT, so a slow serial port can't freeze the register.

## Vending machines and smart terminals

Two more cases round it out. `MdbCashlessTerminal` sits on a vending machine's MDB bus as its card reader, so an Android board inside a machine can take cards. And on smart POS devices, the Android terminals with a built-in reader and printer, `IntentPaymentTerminal` hands the payment to the acquirer's app on the device and gets the result back.

## Why build it yourself

Because the register is where the business logic lives. Loyalty, inventory, kitchen tickets, table service, the deli scale, the self-checkout kiosk. Off-the-shelf POS platforms charge you monthly to make those decisions for you. With Codename One you write the app your client actually needs, run it on the hardware they already own, and switch payment providers without rewriting checkout.

The [Card Terminals chapter](/developer-guide/#card-terminals) of the developer guide covers every provider, the operations beyond a sale (holds, captures, refunds, reversals and closing the day) and each link type. Tomorrow: {{< post-link path="/blog/agentic-photo-and-video-editing" text="photo and video editing your users can describe in words" >}}.
