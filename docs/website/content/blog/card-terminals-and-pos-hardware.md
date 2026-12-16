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

Here's the map, so you can see where each one fits:

| Class | Provider | Where it sells |
|---|---|---|
| `TapToPay` | Stripe Terminal, on the phone itself | Wherever Stripe offers Tap to Pay |
| `StripeReaderTerminal` | Stripe smart readers such as the WisePOS E | Stripe markets |
| `SquareTerminal` | Square Terminal | Square markets |
| `AdyenCloudTerminal`, `AdyenLocalTerminal` | Any Adyen terminal | Global |
| `ZvtTerminal` | Any ZVT terminal | Germany, Austria, Switzerland |
| `SwedbankPayTerminal`, `WestpayTerminal` | Swedbank Pay and Westpay, over nexo | Europe |
| `SumUpTerminal` | SumUp Solo | Europe, Latin America, Australia |
| `CloverTerminal` | Clover, through REST Pay Display | North America, Europe |
| `DojoTerminal` | Dojo | United Kingdom, Ireland |
| `MollieTerminal` | Mollie | Europe |
| `VivaTerminal` | Viva.com | Europe |
| `MercadoPagoTerminal` | Mercado Pago Point | Latin America |
| `CieloLioTerminal` | Cielo LIO, on the device itself | Brazil |
| `HelcimTerminal` | Helcim Smart Terminal | Canada, United States |
| `MonerisTerminal` | Moneris Go | Canada |
| `PaystackTerminal` | Paystack Terminal | Nigeria, Ghana, Kenya, South Africa |
| `PineLabsTerminal` | Pine Labs, through Plutus Cloud | India, Southeast Asia |
| `PaytmTerminal` | Paytm EDC | India |
| `MdbCashlessTerminal` | The card reader of a vending machine | Anywhere |
| `IntentPaymentTerminal` | The acquirer's app on a smart POS device | Anywhere |

Amounts are in minor units, so 450 is $4.50, and every result is approved, declined, canceled, or failed. There's one more outcome that matters a lot: if the connection drops after the card was read, you get `TerminalOutcomeUnknownException`, never "declined." Telling a customer their payment failed when it went through is how you charge someone twice, and the API refuses to let you do it by accident.

## Holds, captures, refunds and reversals

A sale is the easy case. Restaurants hold an amount and capture it later with the tip. Hotels pre-authorize. Shops refund. Everyone closes the day. These are all methods on `PaymentTerminal`, and `supports(TerminalOperation)` tells you up front which ones a provider can do:

| Operation | Call | What it's for |
|---|---|---|
| `SALE` | `collect(request)` | Charge the card now |
| `PRE_AUTHORIZATION` | `collect(request.setPreAuthorization(true))` | Reserve an amount, as a bar tab or a hotel does |
| `CAPTURE` | `capture(transactionId, amount, currency)` | Take the money a hold reserved, tip included |
| `REVERSAL` | `reverse(transactionId)` | Cancel a payment before it settles, so it never shows on the statement |
| `REFUND` | `refund(new TerminalRefundRequest(...))` | Return money for an earlier payment |
| `UNLINKED_REFUND` | `refund(...)` with no original ID | Return money to a card presented now |
| `LOOKUP` | `lookup(reference)` | Find out what became of a payment, by the ID the provider accepts |
| `RECONCILIATION` | `reconcile()` | Close the day's batch and get its totals |
| `TIPPING` | `request.setAskForTip(true)` | Let the customer add a tip on the terminal |
| `CASHBACK` | `request.setCashbackAmount(...)` | Hand the customer cash on top of the purchase |

Here's table service. The card is held for 50 dollars when the guests sit down, and the payment is completed when they leave. Square completes a hold at the authorized amount and can't add to it, so hold the whole bill, or take the tip on the terminal with `setAskForTip(true)` on a sale. The token is null because your server adds it, so point the terminal at that server:

```java {class="cn1-no-try"}
SquareTerminal terminal = new SquareTerminal("device-id", null);
terminal.setApiBase("https://example.com/square");
TerminalPaymentRequest hold = new TerminalPaymentRequest(5000, "USD")
        .setReference("table-7")
        .setPreAuthorization(true);
terminal.collect(hold).ready(auth -> {
    if (!auth.isApproved()) {
        return;
    }
    String id = auth.getTransactionId();
    // later: Square completes at the authorized amount
    terminal.capture(id, 5000, "USD").ready(done -> Log.p("Captured " + done.getStatus()));
}).except(err -> {
    if (err instanceof TerminalOutcomeUnknownException) {
        // the card may have been charged: look it up before charging again.
        // Square looks up by its payment ID, not by your reference.
        String txn = ((TerminalOutcomeUnknownException) err).getTransactionId();
        if (txn != null) {
            terminal.lookup(txn).ready(found -> Log.p("It was " + found.getStatus()))
                    .except(e -> Log.p("Still unknown, check the Square dashboard for table-7"));
        }
    }
});

if (terminal.supports(TerminalOperation.REFUND)) {
    terminal.refund(new TerminalRefundRequest(1250, "USD").setOriginalTransactionId("pi_123"));
}
```

Notice `setReference("table-7")`. That's your own ID for the payment. Some providers can look a payment up by it, Square only by its own payment ID, and either way it's what you search for on the provider's dashboard when nothing else answers. Always set one.

## When nobody knows if the card was charged

This is the part most payment code gets wrong, so I want to spend a minute on it. The terminal reads the card, the Wi-Fi drops, and your app never hears back. Was the customer charged? Nobody knows. Most SDKs report that as a generic error, the cashier reads it as "failed," and asks for the card again.

Here that case has its own exception, and it carries whatever transaction ID the terminal gave before it went quiet:

{{< mermaid >}}
flowchart TB
    P[collect] --> R{Answer?}
    R -->|approved, declined,<br/>canceled, failed| D[Show the result]
    R -->|connection lost<br/>after the card was read| U[TerminalOutcomeUnknownException]
    U --> L{supports LOOKUP?}
    L -->|yes| K["lookup(an ID the provider accepts)"]
    L -->|no| A[Ask the customer<br/>to check their banking app]
    K --> D
{{< /mermaid >}}

```java {class="cn1-no-try"}
TerminalPaymentRequest sale = new TerminalPaymentRequest(1250, "EUR")
        .setReference(orderId);
terminal.collect(sale).ready(result -> finishOrder(result))
        .except(err -> {
            if (!(err instanceof TerminalOutcomeUnknownException)) {
                showError(err.getMessage());
                return;
            }
            String txn = ((TerminalOutcomeUnknownException) err).getTransactionId();
            Log.p("Outcome unknown for " + orderId + ", terminal said " + txn);
            if (terminal.supports(TerminalOperation.LOOKUP)) {
                // The transaction ID where there is one; your reference only
                // on providers that search by it.
                terminal.lookup(txn != null ? txn : orderId).ready(found -> finishOrder(found))
                        .except(lookupErr -> askCashierToConfirm(orderId));
            } else {
                askCashierToConfirm(orderId);
            }
        });
```

`finishOrder` gets a `TerminalResult` either way. And an approved result is still a report from the device: confirm the payment on your server by its transaction ID before you hand over anything expensive.

## Closing the day

At the end of the shift the terminal closes its batch and reports what's in it. `reconcile()` returns a `TerminalReconciliation` with the count, the total and, when the terminal prints one, the report lines:

```java {class="cn1-no-try"}
if (terminal.supports(TerminalOperation.RECONCILIATION)) {
    terminal.reconcile().ready(day -> {
        Log.p(day.getTransactionCount() + " payments, " + day.getTotalAmount()
                + " " + day.getCurrency());
        if (!day.isSuccess()) {
            Log.p("Terminal said: " + day.getMessage());
        }
    });
}
```

Feed those numbers into the shift report and compare them with what your server recorded. A mismatch at closing time is a lot cheaper than one at month end.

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

### The server half of Tap to Pay

The `tokens` argument above is a `ConnectionTokenProvider`. The Stripe SDK calls it whenever it needs to talk to Stripe, and your server answers with a connection token it created with its secret key. The secret key never reaches the phone:

```java {class="cn1-no-try"}
ConnectionTokenProvider tokens = () -> {
    AsyncResource<String> out = new AsyncResource<>();
    Rest.post("https://example.com/terminal/token").onError(e -> {
        e.consume();  // no retry dialog: fail this token request instead
        out.error(e.getError() != null ? e.getError() : new IOException("token: network error"));
    }).fetchAsJsonMap(r -> {
        if (r.getResponseCode() == 200) {
            out.complete((String) r.getResponseData().get("secret"));
        } else {
            out.error(new IOException("token: HTTP " + r.getResponseCode()));
        }
    });
    return out;
};
```

Your server does three things: it issues connection tokens (`POST /v1/terminal/connection_tokens` on Stripe), it creates a PaymentIntent with `card_present` as the payment method type for each sale and hands back the client secret, and it confirms the PaymentIntent succeeded before the order is fulfilled:

{{< mermaid >}}
sequenceDiagram
    participant App as App (TapToPay)
    participant Srv as Your server
    participant Stripe
    App->>Srv: connection token, please
    Srv->>Stripe: create connection token
    Stripe-->>Srv: secret
    Srv-->>App: secret
    App->>Srv: new sale, 4.50 USD
    Srv->>Stripe: create PaymentIntent (card_present)
    Srv-->>App: client secret
    App->>App: customer taps the card
    App->>Stripe: SDK confirms the payment
    App->>Srv: done, transaction ID
    Srv->>Stripe: verify the PaymentIntent succeeded
{{< /mermaid >}}

The simulator follows a simple rule so you can walk every branch: an amount ending in 01, such as 1001, is declined, and one ending in 02 fails. Everything else is approved. On a real device, `setSimulated(true)` uses Stripe's simulated reader with a test mode PaymentIntent. The hardware floor is an iPhone XS or newer on iOS 16.4, or an Android 8 phone with NFC, and the app asks for the location permission before the first payment because Stripe requires it.

This is the setup for market stalls, food trucks, delivery drivers, home services and pop-up shops. Anyone with a Stripe account and a recent phone can take cards.

## The rest of the register

`com.codename1.pos` covers what sits around the card reader. `PosSession` ties it together: the terminal, the receipt printer, the cash drawer and a customer display, with one call to pay and print.

```java {class="cn1-no-try"}
SumUpTerminal.register();
TerminalSettings settings = new TerminalSettings()
        .set("readerId", "rdr_1JHCVHG5QJ8T0R4Q1FMA7ZKH0Y")
        .set("merchantCode", "MH4H92C7")
        .set("apiBase", "https://example.com/sumup");  // your server adds the API key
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

### ZVT, the German till protocol

Walk into any bakery in Germany and the card terminal next to the till speaks ZVT. `ZvtTerminal` takes a byte link and the till password, so the same class works over the network, on the usual port 20007, or over a serial cable:

```java {class="cn1-no-try"}
ZvtTerminal overLan = new ZvtTerminal(new TcpLink("192.168.1.80", 20007), 0);
ZvtTerminal overCable = new ZvtTerminal(new SerialLink("COM3", 9600, 8, SerialPort.PARITY_NONE, 2), 123456);
overCable.setReceiptsToApp(true);
overLan.collect(new TerminalPaymentRequest(1250, "EUR")).ready(result -> {
    if (result.getReceipt() != null) {
        Log.p("Card " + result.getReceipt().getBrand());
    }
});
overLan.reconcile().ready(day -> Log.p("Batch total " + day.getTotalAmount()));
```

On a serial or USB link ZVT frames and checksums every message, and `ZvtTerminal` handles that on any link other than TCP. By default the terminal prints its own slips. `setReceiptsToApp(true)` hands them to your app instead, so the card slip and the sale come out of one printer. ZVT has no refund of a specific payment, so reverse it while it's still in the current batch, or refund an amount.

### Printing: ESC/POS, Epson and Star

When you want full control, `EscPosPrinter` is a fluent builder over the raw command set. It also implements `CashDrawer`, because on most counters the drawer is plugged into the printer:

```java {class="cn1-no-try"}
EscPosPrinter printer = new EscPosPrinter(new TcpLink("192.168.1.60", 9100));
printer.align(EscPosPrinter.CENTER).bold(true).size(2, 2).line("CAFE")
        .size(1, 1).bold(false).align(EscPosPrinter.LEFT)
        .line("Latte              3.50")
        .qr("https://example.com/r/1042")
        .feed(3).cut().openDrawer();
printer.print().except(err -> Log.p("Printer: " + err.getMessage()));
```

Network printers from Epson and Star don't need a link at all. `EpsonEposPrinter` posts to the ePOS-Print service built into Epson's network printers. `StarCloudPrnt` flips the direction: it runs on your server, and a Star printer anywhere on the internet polls it for jobs. That's how a kitchen printer across town gets the order with no connection from the till:

```java {class="cn1-no-try"}
ReceiptDocument order = new ReceiptDocument().bold(true).line("Order 42").bold(false)
        .columns("Margherita", "11.00").qr("https://example.com/o/42").cut();

EpsonEposPrinter epson = new EpsonEposPrinter("192.168.1.61");
epson.print(order).except(err -> Log.p("Epson: " + err.getMessage()));

// On your server: the Star printer polls a URL you route to this queue
StarCloudPrnt kitchen = new StarCloudPrnt();
// POST (the poll)        -> answer kitchen.handlePoll(body) as JSON
// GET ?token=...         -> answer kitchen.getJobData(token),
//                           typed kitchen.getJobMediaType(token)
// DELETE ?token=&code=   -> kitchen.handleConfirm(token, code)
kitchen.print(order).ready(ok -> Log.p("Kitchen printed"));
```

The same `ReceiptDocument` went to both. That's the point of describing a receipt once.

### The customer display, and errors that aren't payment errors

A pole display shows the customer the line item and the total. `CustomerDisplay` drives one over any link, and `PosSession` puts the amount on it before it asks for the card:

```java {class="cn1-no-try"}
CustomerDisplay pole = new CustomerDisplay(new SerialLink("/dev/ttyUSB1", 9600));
pos.setDisplay(pole)
        .setPrintMerchantCopy(true)
        .setDeviceErrorHandler(err -> showBanner("Device: " + err.getMessage()));
pos.show("Latte", "3.50");
```

That error handler matters. A printer out of paper never fails a payment that went through. The money moved, the sale is done, and the device problem goes to its own handler where you can tell the cashier to change the roll. `pos.cashSale(receipt)` does the cash path, printing and opening the drawer with no terminal involved.

{{< mermaid >}}
flowchart LR
    S["pos.pay(request, sale)"] --> D[Customer display<br/>shows the amount]
    D --> T[Terminal collects]
    T -->|approved| R[Print sale plus<br/>card details]
    T -->|declined or failed| X[Result to your code]
    R -.->|paper out| E[Device error handler]
{{< /mermaid >}}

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

### Testing without hardware

Nobody wants a receipt printer on their CI runner. `MemoryLink.pair()` returns two links joined back to back. Hand one to the driver, read the other from your test, and you can assert on the exact bytes a printer would have received:

```java {class="cn1-no-try"}
MemoryLink[] pair = MemoryLink.pair();
EscPosPrinter printer = new EscPosPrinter(pair[0]);
printer.bold(true).line("TOTAL 5.70").cut();
printer.send();   // blocking, so call it off the EDT as tests do

byte[] buf = new byte[256];
int n = pair[1].read(buf, 0, buf.length, 1000);
String printed = new String(buf, 0, n, "ISO-8859-1");
assertTrue(printed.contains("TOTAL 5.70"));
```

The same trick works for a scanner: write `"4006381333931\n"` into one end and watch `LinkScanner` deliver the code. For a terminal protocol like ZVT, a test thread on the far end plays the terminal and answers each command, so you can test the outcome unknown path by simply closing the link at the wrong moment.

## Vending machines and smart terminals

Two more cases round it out. `MdbCashlessTerminal` sits on a vending machine's MDB bus as its card reader, so an Android board inside a machine can take cards. And on smart POS devices, the Android terminals with a built-in reader and printer, `IntentPaymentTerminal` hands the payment to the acquirer's app on the device and gets the result back.

Acquirers name their intent extras differently, so every name is a setting you copy from their integration guide, and one build serves a counter tablet and a handheld:

```java {class="cn1-no-try"}
IntentPaymentTerminal terminal = new IntentPaymentTerminal(
        "com.example.acquirer.PAY", "com.example.acquirer");
terminal.setAmountKey("amount");
terminal.setCurrencyKey("currency");
terminal.setResultKey("status");
terminal.setApprovedValues("APPROVED");
terminal.setDeclinedValues("DECLINED");
terminal.setTransactionIdKey("transactionId");

PosSession pos = new PosSession(terminal);
SunmiPrinter printer = new SunmiPrinter();
if (printer.isSupported()) {
    pos.setPrinter(printer);
    pos.setScanner(new SunmiScanner());
} else {
    pos.setScanner(new DataWedgeScanner());
}
pos.startScanning(code -> Log.p("Scanned " + code));
```

If the payment app closes without an answer after it took over, that's the outcome unknown case again, and you get the same `TerminalOutcomeUnknownException`.

For the vending machine, MDB runs a 9-bit serial line that ordinary serial ports can't produce, so the app reaches it through an adapter board and you implement the one-method `MdbBus` interface over that board's commands. An approval arrives before anything is dispensed, and you call `completeVend` with whether the product actually came out. The reader then settles the payment or gives the money back.

## Why build it yourself

Because the register is where the business logic lives. Loyalty, inventory, kitchen tickets, table service, the deli scale, the self-checkout kiosk. Off-the-shelf POS platforms charge you monthly to make those decisions for you. With Codename One you write the app your client actually needs, run it on the hardware they already own, and switch payment providers without rewriting checkout.

The [Card Terminals chapter](/developer-guide/#card-terminals) of the developer guide covers every provider, the operations beyond a sale (holds, captures, refunds, reversals and closing the day) and each link type. Tomorrow: {{< post-link path="/blog/agentic-photo-and-video-editing" text="photo and video editing your users can describe in words" >}}.
