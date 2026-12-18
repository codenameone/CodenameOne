# Python twin of crypto-sol-send (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.crypto.hd import Mnemonic
from java.com.codename1.crypto.rpc import NetworkTransport, SolanaRpc
from java.com.codename1.crypto.solana import SolanaAddress, SolanaMessage, SolanaTransaction, SystemProgram
from java.com.codename1.crypto.wallet import Wallet
from java.java.util import ArrayList


def snippet():
    # tag::crypto-sol-send[]
    wallet = Wallet.fromMnemonic(Mnemonic.generate(128), "")
    recipient = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
    rpc = SolanaRpc(NetworkTransport(), SolanaRpc.DEVNET)
    from_ = wallet.getSolanaAddress(0)

    instructions = ArrayList()
    instructions.add(SystemProgram.transfer(from_, SolanaAddress.parse(recipient), 10000000))
    message = SolanaMessage.compile(from_, instructions, rpc.getLatestBlockhash())

    tx = SolanaTransaction(message)
    wallet.signSolanaTransaction(tx, 0)
    signature = rpc.sendTransaction(tx)
    # end::crypto-sol-send[]
