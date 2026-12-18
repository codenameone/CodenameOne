# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""``Chain``: real ETH custody on an EVM node, switched on by
``bastion.chain.rpc-url``.

With no node configured -- every profile this sample ships, and the
tests -- ETH moves only inside the ledger, as the Java server does then:
``handles`` is false, a withdrawal posts to ``SYS_CHAIN``, the deposit
address says it is not live and the custody report is empty.

With one, the bank holds the coins itself, as the Java server does. Each
customer gets a deposit address derived from ``bastion.chain.seed``
(BIP-44, ``m/44'/60'/0'/0/<index>``); the hot wallet is account 1. A tick
(``bastion.chain.period-ms``, one server at a time behind a lease):

- signs QUEUED rows -- a withdrawal only while the chain holds what the
  ledger owes and the hot wallet can pay it with the worst fee;
- broadcasts SIGNED rows, the same bytes any number of times;
- settles BROADCAST rows once their block is ``confirmations`` deep and
  still canonical, posting the transit balance out and the gas to
  ``SYS_NETWORK_FEES``;
- scans the blocks behind the safe head for value sent to a deposit
  address, crediting each transaction once, and stops at a reorganization;
- sweeps a deposit address holding ``sweep-minimum-gwei`` or more into the
  hot wallet.

The signing, the EIP-1559 encoding, the derivation and the JSON-RPC are the
Codename One crypto API the Java server calls.
"""
from sqlalchemy import select, update

from java.com.codename1.backend import WebRpcTransport
from java.com.codename1.crypto import UInt256
from java.com.codename1.crypto.evm import EvmAddress, EvmTransaction
from java.com.codename1.crypto.hd import DerivationPath
from java.com.codename1.crypto.rpc import EvmRpc, RpcException
from java.com.codename1.crypto.wallet import SeedSigner as KeySigner
from java.com.codename1.crypto.wallet import Wallet
from java.com.codename1.security import Hash

from bastion import clock, config, ids
from bastion.audit import audit
from bastion.domain import ChainCursor, ChainTransfer, DepositAddress, LedgerAccount
from bastion.ledger import ledger

ASSET = "ETH"
OUT = "OUT"
IN = "IN"
SWEEP = "SWP"
QUEUED = "QUEUED"
SIGNED = "SIGNED"
BROADCAST = "BROADCAST"
CONFIRMED = "CONFIRMED"
FAILED = "FAILED"
TRANSFER_GAS = 21000
CURSOR = "ETH"
HD_COUNTER = "ETH-HD"
BLOCKS_PER_TICK = 64
LEASE = "ETH-LEASE"
LEASE_MILLIS = 5 * 60 * 1000
GWEI = UInt256.valueOf(1000000000)

# The node and the keys, made by start(); one per process, as the Java
# component's fields. The lease holder names this process.
_state = {"rpc": None, "signer": None, "instance": None, "running": False}


def enabled():
    return len((config.get("bastion.chain.rpc-url") or "").strip()) > 0


def _rpc_url():
    return (config.get("bastion.chain.rpc-url") or "").strip()


def _seed_hex():
    return (config.get("bastion.chain.seed") or "").strip()


def _int(key):
    return int(str(config.get(key)).strip())


def chain_id():
    return _int("bastion.chain.id")


def confirmations():
    return max(1, _int("bastion.chain.confirmations"))


def check_configuration():
    """What ``Chain.start`` refuses before touching the node."""
    if not enabled():
        return
    if len(_seed_hex()) != 64:
        raise RuntimeError("bastion.chain.seed must be 32 bytes of hex")
    _checked(_rpc_url())


def _checked(url):
    """``EthRpc.checked``: a node answer decides when deposits are
    credited, so plain HTTP to anything but this machine would let the
    network forge them."""
    if not url.startswith("https://") and not url.startswith("http://127.0.0.1") \
            and not url.startswith("http://localhost"):
        raise ValueError("the node must be reached over HTTPS")
    return url


def start(s):
    """``Chain.start``: the node is on the configured chain, and the cursor
    exists before the first address is handed out -- made lazily by the
    first scan instead, it would start at the head of that moment, and a
    deposit sent between the address being shown and that scan would sit
    in a block nothing ever reads."""
    if not enabled():
        return
    check_configuration()
    rpc = EvmRpc(WebRpcTransport(), _checked(_rpc_url()))
    actual = rpc.chainId()
    if actual != chain_id():
        raise RuntimeError("the node is on chain %d, bastion.chain.id says %d" % (actual, chain_id()))
    _state["rpc"] = rpc
    _state["signer"] = SeedSigner(Hash.fromHex(_seed_hex()))
    _state["instance"] = ids.next_id()
    _cursor(s, max(0, rpc.blockNumber() - confirmations() + 1))
    s.commit()


def handles(asset):
    return enabled() and asset == ASSET


def hot_wallet():
    return _state["signer"].hot_address()


def network():
    c = chain_id()
    if c == 1:
        return "Ethereum"
    if c == 11155111:
        return "Sepolia test network"
    if c == 17000:
        return "Holesky test network"
    return "Development chain %d" % c


def custody_report(s):
    """``CustodyDto``."""
    if not enabled():
        return {"live": False, "asset": ASSET, "chainId": 0, "hotWallet": "", "hotBalance": 0, "onChain": 0,
                "owed": 0, "inTransit": 0}
    owed, transit = _owed(s)
    hot = EvmAddress.parse(hot_wallet())
    return {"live": True, "asset": ASSET, "chainId": chain_id(), "hotWallet": str(hot.toChecksumString()),
            "hotBalance": gwei(_state["rpc"].getBalance(hot)), "onChain": custody(s), "owed": owed,
            "inTransit": transit}


def _owed(s):
    owed = 0
    transit = 0
    for a in s.scalars(select(LedgerAccount).where(LedgerAccount.asset == ASSET)):
        if a.kind == ledger.SYS_CHAIN_TRANSIT:
            transit += a.balance
        if a.owner != ledger.BANK or a.kind == ledger.SYS_CHAIN_TRANSIT:
            owed += a.balance
    return owed, transit


# -- Deposits

def deposit_address(s, owner):
    mine = s.scalars(select(DepositAddress).where(DepositAddress.owner == owner)
                     .where(DepositAddress.asset == ASSET).order_by(DepositAddress.hd_index)).first()
    if mine is not None:
        return mine
    # The next index, behind the counter row: two customers asking at once
    # must not be given one address.
    counter = s.get(ChainCursor, HD_COUNTER)
    if counter is None:
        s.add(ChainCursor(chain=HD_COUNTER, next_block=0, last_hash="", updated_at=clock.wall()))
        s.flush()
    if s.execute(update(ChainCursor).where(ChainCursor.chain == HD_COUNTER)
                 .values(next_block=ChainCursor.next_block + 1, updated_at=clock.wall())).rowcount != 1:
        raise RuntimeError("the deposit address counter is missing")
    s.expire_all()
    index = s.get(ChainCursor, HD_COUNTER).next_block - 1
    d = DepositAddress(address=_state["signer"].deposit_address(index), owner=owner, asset=ASSET, hd_index=index,
                       created_at=clock.wall())
    s.add(d)
    s.flush()
    audit.append(s, owner, "DEPOSIT_ADDRESS", d.address, "index %d" % index)
    return d


def scan(s):
    rpc = _state["rpc"]
    safe_head = rpc.blockNumber() - confirmations() + 1
    cursor = _cursor(s, safe_head)
    s.commit()
    n = cursor.next_block
    end = min(safe_head, n + BLOCKS_PER_TICK - 1)
    while n <= end:
        block = rpc.call("eth_getBlockByNumber", UInt256.valueOf(n).toQuantity(), True)
        if block is None:
            return
        parent = str(block.get("parentHash"))
        last = s.get(ChainCursor, CURSOR).last_hash
        if len(last) > 0 and not _same_hex(last, parent):
            audit.append(s, "@chain", "CHAIN_REORG", str(n), "parent " + parent + " is not " + last)
            s.commit()
            raise RuntimeError("chain reorganized below the confirmation depth at block %d" % n)
        for tx in block.get("transactions"):
            to = tx.get("to")
            if to is None or not EvmAddress.isValid(str(to)):
                continue
            # Canonical form through EvmAddress, not lower(): the fold is
            # locale sensitive on the Java side, and a node-supplied value is
            # protocol text.
            d = s.get(DepositAddress, str(EvmAddress.parse(str(to)).toLowerCaseString()))
            if d is None:
                continue
            amount = gwei(UInt256.parse(str(tx.get("value"))))
            if amount <= 0:
                continue
            receipt = rpc.getTransactionReceipt(str(tx.get("hash")))
            if receipt is None or str(receipt.get("status")) != "0x1":
                # Included but reverted: no value moved.
                continue
            _credit(s, d, str(tx.get("hash")), amount, n, str(block.get("hash")))
            s.commit()
        _advance(s, n + 1, str(block.get("hash")))
        s.commit()
        n += 1


def _same_hex(a, b):
    return a.lower() == b.lower() if a.isascii() and b.isascii() else a == b


def _cursor(s, safe_head):
    c = s.get(ChainCursor, CURSOR)
    if c is None:
        # A new bank starts reading at the current safe head: there are no
        # deposit addresses before it, so nothing earlier is ours.
        c = ChainCursor(chain=CURSOR, next_block=max(0, safe_head), last_hash="", updated_at=clock.wall())
        s.add(c)
        s.flush()
    return c


def _advance(s, nxt, block_hash):
    c = s.get(ChainCursor, CURSOR)
    c.next_block = nxt
    c.last_hash = block_hash
    c.updated_at = clock.wall()
    s.flush()


def _credit(s, d, tx_hash, amount, block_number, block_hash):
    if s.scalars(select(ChainTransfer.id).where(ChainTransfer.direction == IN)
                 .where(ChainTransfer.tx_hash == tx_hash)).first() is not None:
        return
    wallet = _wallet(s, d.owner)
    chain = ledger.system(s, ASSET, ledger.SYS_CHAIN)
    ledger.post(s, "chain:in:" + tx_hash, "CRYPTO_IN", d.owner, "from the chain " + tx_hash,
                [(chain.id, -amount), (wallet.id, amount)])
    t = _row(ids.next_id(), IN, d.owner, d.address, amount, CONFIRMED)
    t.tx_hash = tx_hash
    t.block_number = block_number
    t.block_hash = block_hash
    t.reference = d.address[2:34]
    s.add(t)
    s.flush()
    audit.append(s, d.owner, "CRYPTO_IN", tx_hash, "%d %s at block %d" % (amount, ASSET, block_number))


# -- Withdrawals

def queue(s, entry_id, owner, to, amount):
    """A withdrawal the ledger has moved into transit, for the tick to sign;
    part of the caller's transaction."""
    if s.get(ChainTransfer, entry_id) is not None:
        return
    if not EvmAddress.isValid(to.address):
        # CryptoWallets checks this when the address is added; an address
        # added while the chain was simulated may predate the check.
        raise ValueError("not an Ethereum address")
    t = _row(entry_id, OUT, owner, str(EvmAddress.parse(to.address).toLowerCaseString()), amount, QUEUED)
    t.reference = to.id
    s.add(t)
    s.flush()


def tick(s):
    """The scheduled job. Every step commits on its own, as the Java
    server's short transactions do; a failure is audited and the next tick
    starts over from the rows."""
    if not enabled() or _state["rpc"] is None or _state["running"]:
        return
    _state["running"] = True
    try:
        if not _lease(s):
            return
        for status, step in ((QUEUED, _sign), (SIGNED, _broadcast), (BROADCAST, _settle)):
            for t in _in_state(s, status):
                step(s, t)
                s.commit()
        scan(s)
        _sweep(s)
        s.commit()
    except Exception as failed:  # noqa: BLE001 - Chain.tick catches IOException | RuntimeException
        s.rollback()
        audit.append(s, "@chain", "CHAIN_TICK_FAILED", "", str(failed))
        s.commit()
    finally:
        _state["running"] = False


def _lease(s):
    if s.get(ChainCursor, LEASE) is None:
        s.add(ChainCursor(chain=LEASE, next_block=0, last_hash="", updated_at=0))
        s.flush()
    now = clock.wall()
    holder = _state["instance"]
    taken = s.execute(update(ChainCursor).where(ChainCursor.chain == LEASE)
                      .where((ChainCursor.last_hash == holder) | (ChainCursor.updated_at < now - LEASE_MILLIS))
                      .values(last_hash=holder, updated_at=now)).rowcount == 1
    s.commit()
    return taken


def _in_state(s, status):
    return list(s.scalars(select(ChainTransfer).where(ChainTransfer.status == status)
                          .order_by(ChainTransfer.created_at, ChainTransfer.id)))


def _sign(s, t):
    rpc = _state["rpc"]
    signer = _state["signer"]
    if t.direction == OUT:
        shortfall = reserves(s, t)
        if shortfall is not None:
            # Stays QUEUED: the customer's coins wait in transit, nothing is
            # lost, and a person decides. Paying it would spend coins that
            # belong to other customers.
            if shortfall != t.detail:
                t.detail = shortfall
                s.flush()
                audit.append(s, "@chain", "CHAIN_RESERVES_SHORT", t.id, shortfall)
            return
    sender = signer.hot_address() if t.direction == OUT else t.address
    nonce = _next_nonce(s, sender)
    priority = rpc.maxPriorityFeePerGas()
    # Twice the next base fee plus the tip: enough to survive several full
    # blocks of rising fees; unused headroom is not charged.
    max_fee = _next_base_fee().multiply(2).add(priority)
    to = EvmAddress.parse(t.address if t.direction == OUT else signer.hot_address())
    amount = t.amount
    if t.direction == SWEEP:
        # A sweep sends everything but its own fee.
        fee = ceil_gwei(max_fee.multiply(TRANSFER_GAS))
        amount = t.amount - fee
        if amount <= 0:
            _finish(s, t, FAILED, "too little to pay its own fee")
            return
        tx = EvmTransaction.eip1559(chain_id(), nonce, priority, max_fee, TRANSFER_GAS, to, from_gwei(amount), None)
        signature = signer.sign_with_deposit(_deposit_index(s, t.address), tx.signingHash())
    else:
        tx = EvmTransaction.eip1559(chain_id(), nonce, priority, max_fee, TRANSFER_GAS, to, from_gwei(amount), None)
        signature = signer.sign_with_hot(tx.signingHash())
    signed = tx.withSignature(signature)
    # Saved before any broadcast, and only over the QUEUED row it was made
    # from: a second worker's signature is dropped here, unsent.
    s.execute(update(ChainTransfer).where(ChainTransfer.id == t.id).where(ChainTransfer.status == QUEUED)
              .values(status=SIGNED, nonce=nonce, raw=str(Hash.toHex(signed.encode())),
                      tx_hash="0x" + str(Hash.toHex(signed.hash())), amount=amount, updated_at=clock.wall()))


def _next_nonce(s, sender):
    nxt = _state["rpc"].getTransactionCount(EvmAddress.parse(sender), "pending")
    for status in (SIGNED, BROADCAST):
        for t in _in_state(s, status):
            frm = _state["signer"].hot_address() if t.direction == OUT else t.address
            if frm == sender and t.nonce >= nxt:
                nxt = t.nonce + 1
    return nxt


def _next_base_fee():
    """``EthRpc.nextBaseFee``: the last entry of a one-block fee history."""
    fees = _state["rpc"].feeHistory(1, "latest", None).get("baseFeePerGas")
    return UInt256.parse(str(fees.get(fees.size() - 1)))


def _send_raw(raw_hex):
    return _state["rpc"].call("eth_sendRawTransaction", "0x" + raw_hex)


def _broadcast(s, t):
    try:
        _send_raw(t.raw)
    except RpcException as refused:
        m = str(refused.getMessage())
        # The node already has it: from an earlier broadcast whose answer
        # was lost. Anything else stays SIGNED and is retried; the same bytes
        # can be sent any number of times.
        if "already known" not in m and "nonce too low" not in m:
            t.detail = m[:200]
            s.flush()
            return
    now = clock.wall()
    if s.execute(update(ChainTransfer).where(ChainTransfer.id == t.id).where(ChainTransfer.status == SIGNED)
                 .values(status=BROADCAST, broadcast_at=now, updated_at=now)).rowcount == 1:
        s.expire_all()


def _settle(s, t):
    rpc = _state["rpc"]
    receipt = rpc.getTransactionReceipt(t.tx_hash)
    if receipt is None:
        if clock.wall() - t.broadcast_at > _int("bastion.chain.rebroadcast-seconds") * 1000:
            # Dropped from a node's pool: send the same bytes again.
            try:
                _send_raw(t.raw)
            except RpcException:
                pass  # "already known" and "nonce too low" both mean wait.
            t.broadcast_at = clock.wall()
            s.flush()
        return
    mined = UInt256.parse(str(receipt.get("blockNumber"))).longValueExact()
    if rpc.blockNumber() - mined + 1 < confirmations():
        return
    canonical = rpc.call("eth_getBlockByNumber", UInt256.valueOf(mined).toQuantity(), True)
    if canonical is None or not _same_hex(str(canonical.get("hash")), str(receipt.get("blockHash"))):
        # Its block was replaced; the transaction will be mined again (same
        # nonce, same bytes) or its receipt will disappear.
        return
    gas_used = UInt256.parse(str(receipt.get("gasUsed"))).longValueExact()
    price = UInt256.parse(str(receipt.get("effectiveGasPrice")))
    t.block_number = mined
    t.block_hash = str(receipt.get("blockHash"))
    t.fee = ceil_gwei(price.multiply(gas_used))
    _finish(s, t, CONFIRMED if str(receipt.get("status")) == "0x1" else FAILED, "")


def _finish(s, t, status, detail):
    block_number, block_hash, fee = t.block_number, t.block_hash, t.fee
    if s.execute(update(ChainTransfer).where(ChainTransfer.id == t.id).where(ChainTransfer.status == t.status)
                 .values(status=status, block_number=block_number, block_hash=block_hash, fee=fee,
                         detail=detail if detail else t.detail, updated_at=clock.wall())).rowcount != 1:
        # Another worker settled it; its postings stand.
        s.rollback()
        return
    s.expire_all()
    t = s.get(ChainTransfer, t.id)
    chain = ledger.system(s, ASSET, ledger.SYS_CHAIN)
    if t.direction == OUT:
        transit = ledger.system(s, ASSET, ledger.SYS_CHAIN_TRANSIT)
        back = chain if status == CONFIRMED else _wallet(s, t.owner)
        ledger.post(s, "chain:out:" + t.id + ":" + status,
                    "CRYPTO_OUT_FINAL" if status == CONFIRMED else "CRYPTO_OUT_FAILED", t.owner,
                    ("final " if status == CONFIRMED else "failed, returned ") + t.tx_hash,
                    [(transit.id, -t.amount), (back.id, t.amount)])
    if t.fee > 0:
        fees = ledger.system(s, ASSET, ledger.SYS_NETWORK_FEES)
        ledger.post(s, "chain:fee:" + t.id, "NETWORK_FEE", "@chain", "gas for " + t.tx_hash,
                    [(fees.id, -t.fee), (chain.id, t.fee)])
    audit.append(s, t.owner, "CHAIN_" + t.direction + "_" + status, t.tx_hash,
                 "%d %s fee %d" % (t.amount, ASSET, t.fee))


def reserves(s, t):
    """Why a withdrawal must wait, or None: the chain holds less than the
    ledger owes, or the hot wallet cannot pay this one with its worst fee."""
    owed, _ = _owed(s)
    held = custody(s)
    if owed > held:
        return "the ledger owes %d gwei and the chain holds %d" % (owed, held)
    rpc = _state["rpc"]
    hot = gwei(rpc.getBalance(EvmAddress.parse(hot_wallet())))
    worst = ceil_gwei(_next_base_fee().multiply(2).multiply(TRANSFER_GAS)) \
        + ceil_gwei(rpc.maxPriorityFeePerGas().multiply(TRANSFER_GAS))
    if hot < t.amount + worst:
        return "the hot wallet holds %d gwei; this needs %d" % (hot, t.amount + worst)
    return None


# -- Sweep

def _sweep(s):
    # One in flight per address: its balance is what the next one reads.
    for d in list(s.scalars(select(DepositAddress).order_by(DepositAddress.hd_index))):
        if _sweeping(s, d.address):
            continue
        amount = gwei(_state["rpc"].getBalance(EvmAddress.parse(d.address)))
        if amount < _int("bastion.chain.sweep-minimum-gwei"):
            continue
        t = _row(ids.next_id(), SWEEP, ledger.BANK, d.address, amount, QUEUED)
        t.reference = str(d.hd_index)
        s.add(t)
        s.commit()


def _sweeping(s, address):
    return s.scalars(select(ChainTransfer.id).where(ChainTransfer.direction == SWEEP)
                     .where(ChainTransfer.address == address)
                     .where(ChainTransfer.status.in_([QUEUED, SIGNED, BROADCAST]))).first() is not None


def _deposit_index(s, address):
    d = s.get(DepositAddress, address)
    if d is None:
        raise RuntimeError("no deposit address " + address)
    return d.hd_index


# -- Helpers

def custody(s):
    """What the chain holds for the bank: the hot wallet and every deposit
    address, in gwei."""
    rpc = _state["rpc"]
    on_chain = gwei(rpc.getBalance(EvmAddress.parse(hot_wallet())))
    for d in s.scalars(select(DepositAddress)):
        on_chain += gwei(rpc.getBalance(EvmAddress.parse(d.address)))
    return on_chain


def transfer(s, transfer_id):
    return s.get(ChainTransfer, transfer_id)


def transfers(s):
    return list(s.scalars(select(ChainTransfer)))


def history(s, owner):
    return list(s.scalars(select(ChainTransfer).where(ChainTransfer.owner == owner)
                          .order_by(ChainTransfer.created_at.desc())))


def _wallet(s, owner):
    for a in ledger.accounts_of(s, owner):
        if a.asset == ASSET and a.kind == ledger.WALLET:
            return a
    return ledger.open_account(s, owner, ASSET, ledger.WALLET, ledger.WALLET)


def _row(transfer_id, direction, owner, address, amount, status):
    now = clock.wall()
    return ChainTransfer(id=transfer_id, direction=direction, owner=owner, asset=ASSET, address=address,
                         amount=amount, status=status, tx_hash="unsigned:" + transfer_id, log_index=0, nonce=-1,
                         raw="", block_number=0, block_hash="", fee=0, reference="", detail="", broadcast_at=0,
                         created_at=now, updated_at=now)


def gwei(wei):
    return wei.divide(GWEI).longValueExact()


def from_gwei(amount):
    return UInt256.valueOf(amount).multiply(GWEI)


def ceil_gwei(wei):
    g = gwei(wei)
    return g if wei.mod(GWEI).isZero() else g + 1


def transfer_dto(t):
    """``ChainTransferDto``."""
    return {"id": t.id, "direction": t.direction, "asset": t.asset, "address": t.address, "amount": t.amount,
            "status": t.status, "txHash": t.tx_hash if t.tx_hash.startswith("0x") else "",
            "blockNumber": t.block_number, "fee": t.fee, "detail": t.detail, "createdAt": t.created_at}


class SeedSigner:
    """``SeedSigner``: the hot wallet is account 1 of the seed's standard
    Ethereum path, deposit address ``i`` is ``m/44'/60'/0'/0/i``."""
    HOT_ACCOUNT = 1

    def __init__(self, seed):
        self.keys = KeySigner(seed)
        self.wallet = Wallet(self.keys)
        self.hot = str(self.wallet.getEvmAddress(Wallet.evmPath(self.HOT_ACCOUNT, 0)).toLowerCaseString())

    @staticmethod
    def _deposit_path(index):
        return DerivationPath.bip44(60, 0, 0, index)

    def hot_address(self):
        return self.hot

    def deposit_address(self, index):
        return str(self.wallet.getEvmAddress(self._deposit_path(index)).toLowerCaseString())

    def sign_with_hot(self, hash32):
        return self._sign(Wallet.evmPath(self.HOT_ACCOUNT, 0), hash32)

    def sign_with_deposit(self, index, hash32):
        return self._sign(self._deposit_path(index), hash32)

    def _sign(self, path, hash32):
        sig = self.keys.signSecp256k1(path, hash32).normalize()
        return bytes(sig.toCompact())[:64] + bytes([sig.recoveryId()])
