# Python twin of crypto-btc-send (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.crypto.bitcoin import BitcoinAddress, BitcoinNetwork, BitcoinTransaction, Psbt
from java.com.codename1.crypto.hd import Mnemonic
from java.com.codename1.crypto.rpc import EsploraClient, NetworkTransport
from java.com.codename1.crypto.wallet import Wallet


def snippet():
    # tag::crypto-btc-send[]
    wallet = Wallet.fromMnemonic(Mnemonic.generate(128), "")
    recipient = "tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx"
    feeSats = 1500
    net = BitcoinNetwork.TESTNET
    esplora = EsploraClient(NetworkTransport(), EsploraClient.MEMPOOL_TESTNET)
    path = Wallet.bitcoinPath(net, Wallet.BIP84, 0, 0, 0)
    from_ = wallet.getBitcoinAddress(net, Wallet.BIP84, 0, 0, 0)

    coin = esplora.getUtxos(from_).get(0)
    tx = BitcoinTransaction()
    tx.addInput(coin.getTxid(), coin.getVout())
    tx.addOutput(coin.getValue() - feeSats, BitcoinAddress.parse(recipient, net))

    # The PSBT carries what a signer needs to know about the coin being spent.
    psbt = Psbt.fromTransaction(tx)
    psbt.setWitnessUtxo(0, coin.toOutput())
    psbt.signAll(wallet.getBitcoinKey(path))
    psbt.finalizeAll()
    txid = esplora.broadcast(psbt.extract())
    # end::crypto-btc-send[]
