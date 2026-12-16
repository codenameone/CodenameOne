# com.codename1.crypto

Public API in `com.codename1.crypto` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Abi |  | com.codename1.crypto.evm.Abi | The Solidity contract ABI: function selectors, call data and return values. | 
AccountMeta |  | com.codename1.crypto.solana.AccountMeta | One account an instruction touches, with whether it must sign and whether it is written. | 
Base58 |  | com.codename1.crypto.encoding.Base58 | Base58 encoding with the Bitcoin alphabet. | 
Base58Check |  | com.codename1.crypto.encoding.Base58Check | Base58Check: Base58 text of a payload followed by the first four bytes of its double SHA-256 digest. | 
Bech32 |  | com.codename1.crypto.encoding.Bech32 | Bech32 (BIP-173) and Bech32m (BIP-350) encoding, bit regrouping and the SegWit address helpers built on them. | 
Bip32 |  | com.codename1.crypto.hd.Bip32 | A BIP-32 hierarchical deterministic key on secp256k1: Bitcoin, every EVM chain and most others derive their accounts this way from one Mnemonic seed. | 
BitcoinAddress |  | com.codename1.crypto.bitcoin.BitcoinAddress | A Bitcoin address of any standard type, tied to its network. | 
BitcoinKey |  | com.codename1.crypto.bitcoin.BitcoinKey | A secp256k1 key that signs Bitcoin inputs without necessarily exposing its private key. | 
BitcoinNetwork |  | com.codename1.crypto.bitcoin.BitcoinNetwork | The parameters that make an address or key belong to one Bitcoin network. | 
BitcoinTransaction |  | com.codename1.crypto.bitcoin.BitcoinTransaction | A Bitcoin transaction: inputs spending previous outputs, new outputs, and the witness data SegWit inputs carry. | 
CachingPriceFeed |  | com.codename1.crypto.market.CachingPriceFeed | A PriceFeed that remembers each pair's answer for a while. | 
CoinGeckoFeed |  | com.codename1.crypto.market.CoinGeckoFeed | Prices from CoinGecko's simple/price API. | 
com.codename1.crypto |  | com.codename1.crypto | Crypto-currency support shared by the device and the server: com.codename1.crypto.UInt256 amounts, with keys in com.codename1.crypto.hd, chains in com.codename1.crypto.evm, com.codename1.crypto.bitcoin and com.codenam... | 
com.codename1.crypto.bitcoin |  | com.codename1.crypto.bitcoin | Bitcoin: com.codename1.crypto.bitcoin.BitcoinAddress for every standard output type, com.codename1.crypto.bitcoin.Script, com.codename1.crypto.bitcoin.BitcoinTransaction with the legacy, BIP-143 and BIP-341 signature... | 
com.codename1.crypto.encoding |  | com.codename1.crypto.encoding | Text and binary encodings used by blockchain and wallet code: Base58 and Base58Check, Bech32 and Bech32m with SegWit addresses, and Ethereum's Recursive Length Prefix serialization. | 
com.codename1.crypto.evm |  | com.codename1.crypto.evm | Ethereum and other EVM chains: com.codename1.crypto.evm.EvmAddress with the EIP-55 checksum, com.codename1.crypto.evm.EvmTransaction for legacy (EIP-155), access-list (EIP-2930) and dynamic-fee (EIP-1559) transactions... | 
com.codename1.crypto.hd |  | com.codename1.crypto.hd | Hierarchical deterministic keys: com.codename1.crypto.hd.Mnemonic backup phrases (BIP-39), com.codename1.crypto.hd.Bip32 derivation on secp256k1 with xprv/xpub serialization, com.codename1.crypto.hd.Slip10 for Ed25519... | 
com.codename1.crypto.market |  | com.codename1.crypto.market | Prices: the com.codename1.crypto.market.PriceFeed interface and its com.codename1.crypto.market.Quote, com.codename1.crypto.market.CoinGeckoFeed, the template-driven com.codename1.crypto.market.JsonPriceFeed for any J... | 
com.codename1.crypto.rpc |  | com.codename1.crypto.rpc | Chain network clients: com.codename1.crypto.rpc.EvmRpc for Ethereum JSON-RPC, com.codename1.crypto.rpc.EsploraClient for the Bitcoin Esplora REST API and com.codename1.crypto.rpc.SolanaRpc for Solana JSON-RPC, all wri... | 
com.codename1.crypto.solana |  | com.codename1.crypto.solana | Solana: com.codename1.crypto.solana.SolanaAddress with program-derived and associated token addresses, com.codename1.crypto.solana.SolanaMessage in the legacy and v0 formats, com.codename1.crypto.solana.SolanaTransact... | 
com.codename1.crypto.wallet |  | com.codename1.crypto.wallet | Wallets: the com.codename1.crypto.wallet.Signer interface that keeps private keys behind derivation paths, the in-memory com.codename1.crypto.wallet.SeedSigner, and the com.codename1.crypto.wallet.Wallet facade that a... | 
ComputeBudget |  | com.codename1.crypto.solana.ComputeBudget | Compute Budget and Memo instructions, the two most transactions add beside their payload. | 
Der |  | com.codename1.crypto.bitcoin.Der | Strict DER (BIP-66) encoding of an ECDSA signature. | 
DerivationPath |  | com.codename1.crypto.hd.DerivationPath | A BIP-32 derivation path such as m/44'/60'/0'/0/0: a list of child indices, each hardened when written with ', h or H. | 
Erc20 |  | com.codename1.crypto.evm.Erc20 | Call data for ERC-20 tokens (USDC, USDT, DAI...). | 
EsploraClient |  | com.codename1.crypto.rpc.EsploraClient | A Bitcoin client for the Esplora REST API, which Blockstream and mempool.space run in public and anyone can self-host: unspent outputs, balances, fee estimates and broadcasting. | 
EvmAddress |  | com.codename1.crypto.evm.EvmAddress | A 20-byte address on Ethereum or any EVM chain (Polygon, Arbitrum, Base, BNB Chain...). | 
EvmRpc |  | com.codename1.crypto.rpc.EvmRpc | An Ethereum JSON-RPC client, for any EVM chain: balances, nonces, fees, gas estimates, calls, broadcasting and receipts. | 
EvmTransaction |  | com.codename1.crypto.evm.EvmTransaction | An EVM transaction in any of the three envelopes nodes accept: legacy (with EIP-155 replay protection), EIP-2930 access-list (type 1) and EIP-1559 dynamic-fee (type 2). | 
Instruction |  | com.codename1.crypto.solana.Instruction | A call to an on-chain program: the program, the accounts it reads and writes, and its opaque instruction data. | 
JsonPriceFeed |  | com.codename1.crypto.market.JsonPriceFeed | A feed over any HTTP API that answers one price in JSON. | 
JsonRpc |  | com.codename1.crypto.rpc.JsonRpc | JSON-RPC 2.0 over an RpcTransport: what Ethereum and Solana nodes speak. | 
Mnemonic |  | com.codename1.crypto.hd.Mnemonic | BIP-39 mnemonic sentences: the 12 to 24 English words a wallet shows as its backup, and the 64-byte seed Bip32 and Slip10 derive every key from. | 
NetworkTransport |  | com.codename1.crypto.rpc.NetworkTransport | The application's RpcTransport: each request goes through the NetworkManager queue as a ConnectionRequest, waiting with addToQueueAndWait, so a call from the EDT keeps the UI responsive. | 
PersonalSign |  | com.codename1.crypto.evm.PersonalSign | EIP-191 personal_sign messages, the "Sign in with Ethereum" and wallet-ownership proof, and the 65-byte r // s // v signatures EVM wallets exchange. | 
PriceFeed |  | com.codename1.crypto.market.PriceFeed | A source of prices. | 
Psbt |  | com.codename1.crypto.bitcoin.Psbt | A Partially Signed Bitcoin Transaction (BIP-174, with the BIP-371 Taproot fields): the file hardware wallets, multisig coordinators and watch-only servers pass around until every signer has signed. | 
Quote |  | com.codename1.crypto.market.Quote | A price: one unit of base costs price units of quote, as a source reported it at a time. | 
Rlp |  | com.codename1.crypto.encoding.Rlp | Recursive Length Prefix encoding as used by Ethereum. | 
RpcException |  | com.codename1.crypto.rpc.RpcException | A failure the remote end reported: an HTTP status outside 2xx, or a JSON-RPC error object. | 
RpcTransport |  | com.codename1.crypto.rpc.RpcTransport | The one HTTP exchange every chain client needs: send a body, read the reply. | 
Script |  | com.codename1.crypto.bitcoin.Script | A Bitcoin script: the locking scriptPubKey of an output, or the scriptSig, redeem and witness scripts that unlock one. | 
SeedSigner |  | com.codename1.crypto.wallet.SeedSigner | A Signer over a BIP-39 seed held in memory. | 
Signer |  | com.codename1.crypto.wallet.Signer | Everything that touches a wallet's private keys, behind one interface. | 
Slip10 |  | com.codename1.crypto.hd.Slip10 | SLIP-10 key derivation for Ed25519, the scheme Solana, Stellar, Cardano-style and Aptos/Sui wallets use on a Mnemonic seed. | 
SolanaAddress |  | com.codename1.crypto.solana.SolanaAddress | A Solana account address: 32 bytes, written in Base58. | 
SolanaMessage |  | com.codename1.crypto.solana.SolanaMessage | The part of a transaction that is signed: the accounts, a recent blockhash and the compiled instructions. | 
SolanaRpc |  | com.codename1.crypto.rpc.SolanaRpc | A Solana JSON-RPC client: balances, the recent blockhash a transaction needs, rent, token balances, sending and confirmation. | 
SolanaTransaction |  | com.codename1.crypto.solana.SolanaTransaction | A Solana transaction: a SolanaMessage and one Ed25519 signature per required signer. | 
SystemProgram |  | com.codename1.crypto.solana.SystemProgram | Instructions of the System Program. | 
Taproot |  | com.codename1.crypto.bitcoin.Taproot | Taproot (BIP-341) key tweaking and script trees. | 
TokenProgram |  | com.codename1.crypto.solana.TokenProgram | Instructions of the SPL Token program and the Associated Token Account program. | 
TypedData |  | com.codename1.crypto.evm.TypedData | EIP-712 typed structured data: the eth_signTypedData_v4 document permits, orders and meta-transactions are signed as. | 
UInt256 |  | com.codename1.crypto.UInt256 | An unsigned 256-bit integer: the width of every EVM quantity and wide enough for any Bitcoin or Solana amount. | 
VaultSigner |  | com.codename1.crypto.wallet.VaultSigner | A Signer whose mnemonic is sealed in a Vault, so it is at rest only as ciphertext under the user's password, and on a remembered device under the platform key store (which on iOS and Android can require biometrics to... | 
Wallet |  | com.codename1.crypto.wallet.Wallet | One wallet across chains, over a Signer. | 
Wif |  | com.codename1.crypto.bitcoin.Wif | Wallet Import Format: a private key in Base58Check, the form paper wallets and dumpprivkey use. | 
