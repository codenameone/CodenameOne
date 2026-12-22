# com.codename1.payment

Public API in `com.codename1.payment` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AdyenCloudTerminal |  | com.codename1.payment.terminal.adyen.AdyenCloudTerminal | Any Adyen payment terminal, through Adyen's cloud Terminal API. | 
AdyenLocalTerminal |  | com.codename1.payment.terminal.adyen.AdyenLocalTerminal | Any Adyen payment terminal, reached directly over the shop's network with Adyen's local Terminal API -- no internet round trip, so a sale keeps working when the till's connection to Adyen is slow. | 
ApplePromotionalOffer |  | com.codename1.payment.ApplePromotionalOffer | Encapsulates a promotional offer for use with in-app-purchase in Apple's App store. | 
CardReceipt |  | com.codename1.payment.terminal.CardReceipt | What a card receipt has to show, as the terminal reported it. | 
CieloLioTerminal |  | com.codename1.payment.terminal.cielo.CieloLioTerminal | A Cielo LIO terminal, driven by an app that runs on the LIO itself through the LIO deep link integration. | 
CloverTerminal |  | com.codename1.payment.terminal.clover.CloverTerminal | A Clover Flex, Mini or Compact, driven through Clover's REST Pay Display API. | 
com.codename1.payment |  | com.codename1.payment | In-App Billing/Purchase API's are abstracted by this package. | 
com.codename1.payment.center |  | com.codename1.payment.center | The customer center of the Codename One Commerce service: one screen where a customer sees the active subscriptions and manages them, restores purchases, asks for a refund, cancels or reaches support. | 
com.codename1.payment.paywall |  | com.codename1.payment.paywall | Paywalls for the Codename One Commerce service: the screen that presents the packages of an com.codename1.payment.Offering and sells one. | 
com.codename1.payment.terminal |  | com.codename1.payment.terminal | In-person card payments: card terminals behind one interface. | 
com.codename1.payment.terminal.adyen |  | com.codename1.payment.terminal.adyen | Adyen payment terminals through Adyen's cloud Terminal API: AdyenCloudTerminal. | 
com.codename1.payment.terminal.cielo |  | com.codename1.payment.terminal.cielo | A Cielo LIO terminal driven from an app running on the LIO itself, through the LIO deep link integration. | 
com.codename1.payment.terminal.clover |  | com.codename1.payment.terminal.clover | A Clover Flex, Mini or Compact on the counter, driven through Clover's REST Pay Display API. | 
com.codename1.payment.terminal.dojo |  | com.codename1.payment.terminal.dojo | A Dojo card machine on the counter, driven through Dojo's Pay at Counter API. | 
com.codename1.payment.terminal.helcim |  | com.codename1.payment.terminal.helcim | A Helcim Smart Terminal, driven through Helcim's Payment Hardware API. | 
com.codename1.payment.terminal.intent |  | com.codename1.payment.terminal.intent | Card payments handed to another Android application -- a smart-POS terminal's payment app or an acquirer's app -- by intent, with the outcome read from the activity result. | 
com.codename1.payment.terminal.mdb |  | com.codename1.payment.terminal.mdb | MDB cashless payment for vending machines: the app is the vending machine controller and drives a card reader on the MDB bus through an adapter. | 
com.codename1.payment.terminal.mercadopago |  | com.codename1.payment.terminal.mercadopago | A Mercado Pago Point terminal, driven through Mercado Pago's Orders API. | 
com.codename1.payment.terminal.mollie |  | com.codename1.payment.terminal.mollie | A Mollie point-of-sale terminal on the counter, driven through Mollie's Payments API. | 
com.codename1.payment.terminal.moneris |  | com.codename1.payment.terminal.moneris | A Moneris Go card terminal driven through the Moneris Go Cloud API. | 
com.codename1.payment.terminal.nexo |  | com.codename1.payment.terminal.nexo | Vendor-neutral support for the nexo Retailer protocol, the SaleToPOIRequest / SaleToPOIResponse messages several card terminal vendors speak. | 
com.codename1.payment.terminal.paystack |  | com.codename1.payment.terminal.paystack | A Paystack Terminal driven through Paystack's payment request and terminal event APIs. | 
com.codename1.payment.terminal.paytm |  | com.codename1.payment.terminal.paytm | A Paytm EDC terminal, driven through Paytm's cloud payment request integration. | 
com.codename1.payment.terminal.pinelabs |  | com.codename1.payment.terminal.pinelabs | A Pine Labs Plutus terminal, driven through Pine Labs' Plutus Cloud integration. | 
com.codename1.payment.terminal.spi |  | com.codename1.payment.terminal.spi | The port side of Tap to Pay: the interface each platform implements over its payment SDK. | 
com.codename1.payment.terminal.square |  | com.codename1.payment.terminal.square | A Square Terminal on the counter, driven through Square's Terminal API. | 
com.codename1.payment.terminal.stripe |  | com.codename1.payment.terminal.stripe | Stripe smart readers (WisePOS E, S700) on the counter, driven through Stripe's server-driven Terminal integration: StripeReaderTerminal. | 
com.codename1.payment.terminal.sumup |  | com.codename1.payment.terminal.sumup | A SumUp Solo reader on the counter, driven through SumUp's Cloud API. | 
com.codename1.payment.terminal.swedbankpay |  | com.codename1.payment.terminal.swedbankpay | Swedbank Pay PAX terminals on the local network through nexo Retailer over HTTP and XML: SwedbankPayTerminal. | 
com.codename1.payment.terminal.tap |  | com.codename1.payment.terminal.tap | Tap to Pay: the phone itself reads a contactless card, on iPhone and Android, over the Stripe Terminal SDK. | 
com.codename1.payment.terminal.viva |  | com.codename1.payment.terminal.viva | A Viva.com card terminal driven through Viva's Cloud Terminal API. | 
com.codename1.payment.terminal.westpay |  | com.codename1.payment.terminal.westpay | Westpay terminals on the local network through nexo Retailer over HTTPS and JSON: WestpayTerminal. | 
com.codename1.payment.terminal.zvt |  | com.codename1.payment.terminal.zvt | ZVT, the German protocol between a till and a card terminal, over a serial cable or TCP. | 
CommerceManager |  | com.codename1.payment.CommerceManager | Client facade for the Codename One Commerce service. | 
CommercePackage |  | com.codename1.payment.CommercePackage | One thing a customer can buy from an Offering: a store product together with the role it plays in the offering (the monthly plan, the annual plan, a lifetime unlock). | 
ConnectionTokenProvider |  | com.codename1.payment.terminal.tap.ConnectionTokenProvider | Supplies Stripe Terminal connection tokens, which the Tap to Pay SDK asks for whenever it needs to talk to Stripe. | 
CustomerCenter |  | com.codename1.payment.center.CustomerCenter | The customer center: a form listing the customer's active subscriptions and what can be done about them. | 
CustomerInfo |  | com.codename1.payment.CustomerInfo | What the Codename One Commerce service knows about one customer: the entitlements held, the subscriptions that are active and the attributes the application attached. | 
DojoTerminal |  | com.codename1.payment.terminal.dojo.DojoTerminal | A Dojo card machine, driven through Dojo's Pay at Counter API. | 
EntitlementInfo |  | com.codename1.payment.EntitlementInfo | One entitlement of a customer, as the Codename One Commerce service reported it. | 
HelcimTerminal |  | com.codename1.payment.terminal.helcim.HelcimTerminal | A Helcim Smart Terminal, driven through Helcim's Payment Hardware API. | 
HttpTerminalTransport |  | com.codename1.payment.terminal.HttpTerminalTransport | The default TerminalTransport, over ConnectionRequest. | 
IntentPaymentTerminal |  | com.codename1.payment.terminal.intent.IntentPaymentTerminal | Takes a payment by handing it to another Android application -- the payment app of a smart-POS terminal or an acquirer's app -- with an intent, and reads the outcome from the extras of the activity's result. | 
MdbBus |  | com.codename1.payment.terminal.mdb.MdbBus | The MDB bus as an adapter presents it. | 
MdbCashlessTerminal |  | com.codename1.payment.terminal.mdb.MdbCashlessTerminal | A cashless reader on an MDB bus, driven by the app as the vending machine controller (VMC), following MDB/ICP level 1 cashless device commands. | 
MercadoPagoTerminal |  | com.codename1.payment.terminal.mercadopago.MercadoPagoTerminal | A Mercado Pago Point terminal, driven through Mercado Pago's Orders API. | 
MollieTerminal |  | com.codename1.payment.terminal.mollie.MollieTerminal | A Mollie point-of-sale terminal, driven through Mollie's Payments API. | 
MonerisTerminal |  | com.codename1.payment.terminal.moneris.MonerisTerminal | A Moneris Go terminal, driven through the Moneris Go Cloud API (version 3.0). | 
NexoMessages |  | com.codename1.payment.terminal.nexo.NexoMessages | Builds nexo Retailer requests. | 
NexoResponse |  | com.codename1.payment.terminal.nexo.NexoResponse | Reads nexo Retailer answers. | 
NexoTerminal |  | com.codename1.payment.terminal.nexo.NexoTerminal | A terminal that speaks nexo Retailer over HTTP request/response: the POS posts each request and the terminal answers it in the HTTP response. | 
Offering |  | com.codename1.payment.Offering | A set of packages the application offers a customer together, and optionally the paywall that presents them. | 
Offerings |  | com.codename1.payment.Offerings | The offerings the Codename One Commerce service configured for this customer: the one to present now, and every other one by id. | 
PaymentTerminal | card terminal, POS payment, card reader, Stripe Terminal, Square reader, tap to pay | com.codename1.payment.terminal.PaymentTerminal | A card terminal: takes in-person payments and, where the terminal supports it, everything a point of sale does around them -- refunds, reversals, pre-authorizations and their capture, lookups after a lost connection,... | 
PaystackTerminal |  | com.codename1.payment.terminal.paystack.PaystackTerminal | A Paystack Terminal, driven through Paystack's REST API. | 
PaytmTerminal |  | com.codename1.payment.terminal.paytm.PaytmTerminal | A Paytm EDC terminal, driven through Paytm's cloud "payment request" integration. | 
Paywall | paywall, subscription screen, upgrade screen | com.codename1.payment.paywall.Paywall | Shows the paywall of an offering as a form of its own. | 
PaywallListener |  | com.codename1.payment.paywall.PaywallListener | Receives what happens on a paywall. | 
PaywallView |  | com.codename1.payment.paywall.PaywallView | A paywall built from a paywall document and the offering it sells. | 
PendingPurchaseCallback |  | com.codename1.payment.PendingPurchaseCallback | Callback interface that the main class may implement to be notified of pending purchases. | 
PineLabsTerminal |  | com.codename1.payment.terminal.pinelabs.PineLabsTerminal | A Pine Labs Plutus terminal, driven through Pine Labs' Plutus Cloud integration. | 
PlatformPay | Apple Pay, Google Pay, wallet payment | com.codename1.payment.PlatformPay | Apple Pay and Google Pay: shows the platform payment sheet and hands back the encrypted payment token for the app's payment service provider (PSP). | 
Product |  | com.codename1.payment.Product | Represents a product within the system | 
PromotionalOffer |  | com.codename1.payment.PromotionalOffer | A marker interface representing a promotional offer for in-app purchase. | 
ProviderSupport |  | com.codename1.payment.terminal.ProviderSupport | Helpers shared by the PaymentTerminal implementations: reading the loosely typed maps JSONParser returns, request keys, and converting amounts between minor units and the decimal text many provider APIs use. | 
Purchase | in-app purchase, IAP, StoreKit, Google Play Billing, BillingClient, subscriptions, in_app_purchase, RevenueCat | com.codename1.payment.Purchase | Represents the status of in-app-purchase goods, this class provides information about products purchased by a user as well as the ability to purchase additional products. | 
PurchaseCallback |  | com.codename1.payment.PurchaseCallback | Callback interface that the main class must implement in order for in-app-purchasing to work. | 
Receipt |  | com.codename1.payment.Receipt | Encapsulates a receipt for an in-app purchase. | 
ReceiptStore |  | com.codename1.payment.ReceiptStore | Interface that can be implemented to provide store of receipts. | 
ReferralReward |  | com.codename1.payment.ReferralReward | A reward the service granted this customer for a referral: either an entitlement or an amount of a virtual currency. | 
RestoreCallback |  | com.codename1.payment.RestoreCallback | Callback interface that the main class must implement in order for the restore option of in-app-purchasing to work. | 
SquareTerminal |  | com.codename1.payment.terminal.square.SquareTerminal | A Square Terminal, driven through Square's Terminal API. | 
StripeReaderTerminal |  | com.codename1.payment.terminal.stripe.StripeReaderTerminal | A Stripe smart reader (WisePOS E, S700, S710) on the counter, driven through Stripe's server-driven integration. | 
SumUpTerminal |  | com.codename1.payment.terminal.sumup.SumUpTerminal | A SumUp Solo reader, driven through SumUp's Cloud API. | 
SwedbankPayTerminal |  | com.codename1.payment.terminal.swedbankpay.SwedbankPayTerminal | A Swedbank Pay (PAX) payment terminal on the local network, through Swedbank Pay's nexo Retailer 3.1 interface: XML messages posted over HTTP to /EPASSaleToPOI/3.1 on the terminal, each answered in its HTTP response. | 
TapToPay |  | com.codename1.payment.terminal.tap.TapToPay | Takes contactless card payments with the phone itself: Tap to Pay on iPhone and Tap to Pay on Android, over the Stripe Terminal SDK. | 
TapToPayBridge |  | com.codename1.payment.terminal.spi.TapToPayBridge | What a port implements to read a card with the phone itself. | 
TapToPayCallbacks |  | com.codename1.payment.terminal.tap.TapToPayCallbacks | The entry points a port's TapToPayBridge calls back into. | 
TerminalFactory |  | com.codename1.payment.terminal.TerminalFactory | Creates a PaymentTerminal from settings, so an app can choose its terminal from configuration. | 
TerminalOperation |  | com.codename1.payment.terminal.TerminalOperation | The operations a PaymentTerminal can perform, as reported by PaymentTerminal#supports(TerminalOperation). | 
TerminalOutcomeUnknownException |  | com.codename1.payment.terminal.TerminalOutcomeUnknownException | The terminal may or may not have charged the card, and could not say which. | 
TerminalPaymentRequest |  | com.codename1.payment.terminal.TerminalPaymentRequest | What a PaymentTerminal should charge. | 
TerminalReconciliation |  | com.codename1.payment.terminal.TerminalReconciliation | The outcome of PaymentTerminal#reconcile(): the terminal closed its batch and sent it to the acquirer for settlement. | 
TerminalRefundRequest |  | com.codename1.payment.terminal.TerminalRefundRequest | What a PaymentTerminal#refund(TerminalRefundRequest) should return. | 
TerminalRegistry |  | com.codename1.payment.terminal.TerminalRegistry | Creates terminals by provider ID, so the checkout code does not name a provider. | 
TerminalResult |  | com.codename1.payment.terminal.TerminalResult | The outcome of one operation on a PaymentTerminal: a sale, a pre-authorization, a capture, a reversal, a refund or a lookup. | 
TerminalSettings |  | com.codename1.payment.terminal.TerminalSettings | The settings that configure a terminal: string keys and values, such as a device ID, an address or an API key. | 
TerminalTransport |  | com.codename1.payment.terminal.TerminalTransport | How a network terminal reaches its provider: one HTTP exchange. | 
VivaTerminal |  | com.codename1.payment.terminal.viva.VivaTerminal | A Viva.com card terminal, driven through Viva's Cloud Terminal API. | 
WalletExtension |  | com.codename1.payment.WalletExtension | Publishes card data to the Apple Wallet issuer-provisioning extension so users can add the issuer's cards to Apple Wallet from inside the Wallet app ("From apps on your iPhone"). | 
WalletPassEntry |  | com.codename1.payment.WalletPassEntry | A card entry published to the Apple Wallet issuer-provisioning extension through WalletExtension. | 
WestpayTerminal |  | com.codename1.payment.terminal.westpay.WestpayTerminal | A Westpay payment terminal on the local network, through Westpay's nexo HTTPS interface: JSON nexo Retailer 3.1 messages posted to https://<terminal>:8443/nexo, each answered in its HTTP response. | 
ZvtTerminal |  | com.codename1.payment.terminal.zvt.ZvtTerminal | A card terminal that speaks ZVT, the till protocol of the German-speaking markets, over a serial cable, USB or the local network. | 
