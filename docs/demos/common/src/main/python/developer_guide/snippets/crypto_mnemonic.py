# Python twin of crypto-mnemonic (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.crypto.hd import Mnemonic
from java.com.codename1.crypto.wallet import Wallet


def snippet():
    # tag::crypto-mnemonic[]
    # 24 words; 128 gives 12.
    words = Mnemonic.generate(256)

    # Words typed back in by the user are checked before anything is derived from them.
    if not Mnemonic.isValid(words):
        raise ValueError("not a valid recovery phrase")
    # The passphrase is the optional "25th word"; "" when the user set none.
    wallet = Wallet.fromMnemonic(words, "")
    # end::crypto-mnemonic[]
