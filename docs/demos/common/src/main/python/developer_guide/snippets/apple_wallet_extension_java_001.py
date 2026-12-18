# Python twin of apple-wallet-extension-java-001.
from java.com.codename1.payment import WalletExtension, WalletPassEntry


def snippet(identifier, last4, full_name, card_art, session, same_entries):
    # tag::apple-wallet-extension-java-001[]
    if WalletExtension.isSupported():
        # A Python list passed to an array parameter becomes the array.
        WalletExtension.setPassEntries([
            WalletPassEntry()
                .identifier(identifier)
                .title("My Bank Debit Card")
                .cardholderName(full_name)
                .primaryAccountSuffix(last4)
                .paymentNetwork("Visa")
                .localizedDescription("My Bank Debit Card")
                .artPng(card_art.getImageData())
        ])
        WalletExtension.setRemotePassEntries(same_entries)  # Apple Watch list
        WalletExtension.setAuthToken(session.getToken())
        WalletExtension.setRequiresAuthentication(False)
    # end::apple-wallet-extension-java-001[]
