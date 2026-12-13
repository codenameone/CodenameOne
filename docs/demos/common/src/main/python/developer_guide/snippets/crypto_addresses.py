# Python twin of crypto-addresses (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.crypto.bitcoin import BitcoinNetwork
from java.com.codename1.crypto.hd import Mnemonic
from java.com.codename1.crypto.wallet import Wallet


def snippet():
    # tag::crypto-addresses[]
    wallet = Wallet.fromMnemonic(Mnemonic.generate(128), "")
    eth = wallet.getEvmAddress(0, 0)            # m/44'/60'/0'/0/0
    btc = wallet.getBitcoinAddress(BitcoinNetwork.MAINNET,
                                   Wallet.BIP84, 0, 0, 0)                         # m/84'/0'/0'/0/0, bc1q...
    sol = wallet.getSolanaAddress(0)         # m/44'/501'/0'/0'

    shown = eth.toChecksumString()                  # EIP-55 mixed case
    # end::crypto-addresses[]
