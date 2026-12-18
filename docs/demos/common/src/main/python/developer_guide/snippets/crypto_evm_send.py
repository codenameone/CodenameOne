# Python twin of crypto-evm-send (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.crypto import UInt256
from java.com.codename1.crypto.evm import EvmAddress, EvmTransaction
from java.com.codename1.crypto.hd import Mnemonic
from java.com.codename1.crypto.rpc import EvmRpc, NetworkTransport
from java.com.codename1.crypto.wallet import Wallet


def snippet():
    # tag::crypto-evm-send[]
    wallet = Wallet.fromMnemonic(Mnemonic.generate(128), "")
    recipient = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
    rpc = EvmRpc(NetworkTransport(), "https://ethereum-sepolia-rpc.publicnode.com")
    path = Wallet.evmPath(0, 0)
    from_ = wallet.getEvmAddress(path)
    to = EvmAddress.parse(recipient)
    value = UInt256.parseUnits("0.01", 18)

    nonce = rpc.getTransactionCount(from_, "pending")
    fees = rpc.suggestFees()                     # {tip, fee cap}
    gas = rpc.estimateGas(from_, to, value, None)

    tx = EvmTransaction.eip1559(rpc.chainId(), nonce, fees[0], fees[1],
                                gas, to, value, None)
    hash = rpc.sendRawTransaction(wallet.signEvmTransaction(tx, path))
    # end::crypto-evm-send[]
