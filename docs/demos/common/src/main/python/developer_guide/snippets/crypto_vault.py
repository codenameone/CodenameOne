# Python twin of crypto-vault (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.crypto.hd import Mnemonic
from java.com.codename1.crypto.wallet import VaultSigner, Wallet
from java.com.codename1.security.vault import Vault


def snippet():
    # tag::crypto-vault[]
    vault = Vault.named("wallet")
    words = Mnemonic.generate(256)
    # Once, when the wallet is created or restored:
    VaultSigner.store(vault, "main", words, "")

    # Every later launch: the phrase is opened only while the vault is unlocked.
    wallet = Wallet(VaultSigner(vault, "main"))
    # end::crypto-vault[]
