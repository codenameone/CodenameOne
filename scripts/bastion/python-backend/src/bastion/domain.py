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
"""The tables: ``domain`` and ``db/migration`` of the Java server, as
SQLAlchemy models.

The columns are the Java schema's (V2 to V9), so either server opens the
other's database: times are epoch milliseconds in BIGINT, flags SMALLINT 0
or 1, money BIGINT minor units. The rows V2 (the assets) and V3 (the audit
head) insert are written by ``seed_reference_rows``.

``Account``, ``SignIn``, ``AuthCode``, ``RefreshToken``, ``TotpRow``,
``RecoveryCode`` and ``Passkey`` are this server's own: the Java one keeps
them in the backend's security tables, which a Python server has no reason
to imitate.
"""
from sqlalchemy import BigInteger, Index, Integer, SmallInteger, String, Text
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


class Base(DeclarativeBase):
    pass


class Asset(Base):
    __tablename__ = "asset"
    code: Mapped[str] = mapped_column(String(12), primary_key=True)
    name: Mapped[str] = mapped_column(String(60))
    kind: Mapped[str] = mapped_column(String(8))
    decimals: Mapped[int] = mapped_column(Integer)
    enabled: Mapped[int] = mapped_column(SmallInteger, default=1)


class LedgerAccount(Base):
    __tablename__ = "ledger_account"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190))
    asset: Mapped[str] = mapped_column(String(12))
    kind: Mapped[str] = mapped_column(String(20))  # SYS_CHAIN_TRANSIT is 17; VARCHAR(16) refused it
    name: Mapped[str] = mapped_column(String(80))
    balance: Mapped[int] = mapped_column(BigInteger, default=0)
    frozen: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)
    __table_args__ = (Index("ledger_account_owner", "owner", "asset"),)


class JournalEntry(Base):
    __tablename__ = "journal_entry"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    idempotency_key: Mapped[str] = mapped_column(String(80))
    request_hash: Mapped[str] = mapped_column(String(64))
    kind: Mapped[str] = mapped_column(String(20))  # CRYPTO_OUT_FAILED is 17
    initiator: Mapped[str] = mapped_column(String(190))
    memo: Mapped[str] = mapped_column(String(140))
    created_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("journal_entry_key", "idempotency_key", unique=True),
                      Index("journal_entry_time", "created_at"))


class Posting(Base):
    __tablename__ = "posting"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    entry_id: Mapped[str] = mapped_column(String(32))
    account_id: Mapped[str] = mapped_column(String(32))
    asset: Mapped[str] = mapped_column(String(12))
    amount: Mapped[int] = mapped_column(BigInteger)
    created_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("posting_account", "account_id", "created_at"),
                      Index("posting_entry", "entry_id"),
                      Index("posting_time", "created_at"))


class AuditEvent(Base):
    __tablename__ = "audit_event"
    seq: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    at: Mapped[int] = mapped_column(BigInteger)
    actor: Mapped[str] = mapped_column(String(190))
    action: Mapped[str] = mapped_column(String(40))
    subject: Mapped[str] = mapped_column(String(190))
    detail: Mapped[str] = mapped_column(String(500))
    address: Mapped[str] = mapped_column(String(64))
    prev_hash: Mapped[str] = mapped_column(String(64))
    hash: Mapped[str] = mapped_column(String(64))
    __table_args__ = (Index("audit_event_actor", "actor", "seq"),
                      Index("audit_event_subject", "subject", "seq"),
                      Index("audit_event_action", "action", "seq"))


class AuditHead(Base):
    __tablename__ = "audit_head"
    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=False)
    seq: Mapped[int] = mapped_column(BigInteger)
    hash: Mapped[str] = mapped_column(String(64))


class Profile(Base):
    __tablename__ = "profile"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    display_name: Mapped[str] = mapped_column(String(120))
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class LoginFailure(Base):
    __tablename__ = "login_failure"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    failures: Mapped[int] = mapped_column(Integer, default=0)
    first_at: Mapped[int] = mapped_column(BigInteger, default=0)
    locked_until: Mapped[int] = mapped_column(BigInteger, default=0)


class Payee(Base):
    __tablename__ = "payee"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190))
    username: Mapped[str] = mapped_column(String(190))
    nickname: Mapped[str] = mapped_column(String(80))
    created_at: Mapped[int] = mapped_column(BigInteger)
    removed: Mapped[int] = mapped_column(SmallInteger, default=0)
    __table_args__ = (Index("payee_owner_username", "owner", "username", unique=True),)


class Card(Base):
    __tablename__ = "card"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190))
    account_id: Mapped[str] = mapped_column(String(32))
    last4: Mapped[str] = mapped_column(String(4))
    frozen: Mapped[int] = mapped_column(SmallInteger, default=0)
    daily_limit: Mapped[int] = mapped_column(BigInteger)
    created_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("card_account", "account_id", unique=True),)


class Device(Base):
    __tablename__ = "device"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190))
    public_key: Mapped[str] = mapped_column(String(400))
    platform: Mapped[str] = mapped_column(String(20))
    rooted: Mapped[int] = mapped_column(SmallInteger, default=0)
    attested: Mapped[int] = mapped_column(SmallInteger, default=0)
    revoked: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("device_owner", "owner"),)


class UsedNonce(Base):
    __tablename__ = "used_nonce"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    expires_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("used_nonce_expiry", "expires_at"),)


class Transfer(Base):
    __tablename__ = "transfer"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190))
    kind: Mapped[str] = mapped_column(String(16))
    from_account: Mapped[str] = mapped_column(String(32))
    to_account: Mapped[str] = mapped_column(String(32))
    via: Mapped[str] = mapped_column(String(32))
    asset: Mapped[str] = mapped_column(String(12))
    amount: Mapped[int] = mapped_column(BigInteger)
    outgoing: Mapped[int] = mapped_column(SmallInteger)
    memo: Mapped[str] = mapped_column(String(140))
    created_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("transfer_owner", "owner", "created_at"),
                      Index("transfer_via", "via", "created_at"))


class Market(Base):
    __tablename__ = "market"
    id: Mapped[str] = mapped_column(String(16), primary_key=True)
    base: Mapped[str] = mapped_column(String(12))
    quote: Mapped[str] = mapped_column(String(12))
    lot: Mapped[int] = mapped_column(BigInteger)
    index_price: Mapped[int] = mapped_column(BigInteger)
    last_price: Mapped[int] = mapped_column(BigInteger)
    seq: Mapped[int] = mapped_column(BigInteger, default=0)


class TradeOrder(Base):
    __tablename__ = "trade_order"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190))
    market: Mapped[str] = mapped_column(String(16))
    side: Mapped[str] = mapped_column(String(4))
    type: Mapped[str] = mapped_column(String(6))
    price: Mapped[int] = mapped_column(BigInteger)
    quantity: Mapped[int] = mapped_column(BigInteger)
    budget: Mapped[int] = mapped_column(BigInteger)
    filled: Mapped[int] = mapped_column(BigInteger, default=0)
    notional: Mapped[int] = mapped_column(BigInteger, default=0)
    settled: Mapped[int] = mapped_column(BigInteger, default=0)
    fee: Mapped[int] = mapped_column(BigInteger, default=0)
    held: Mapped[int] = mapped_column(BigInteger, default=0)
    status: Mapped[str] = mapped_column(String(10))
    seq: Mapped[int] = mapped_column(BigInteger)
    client_key: Mapped[str] = mapped_column(String(80))
    created_at: Mapped[int] = mapped_column(BigInteger)
    updated_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("trade_order_book", "market", "side", "status", "price", "seq"),
                      Index("trade_order_owner", "owner", "status"),
                      Index("trade_order_key", "owner", "client_key", unique=True))


class Trade(Base):
    __tablename__ = "trade"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    market: Mapped[str] = mapped_column(String(16))
    buy_order: Mapped[str] = mapped_column(String(32))
    sell_order: Mapped[str] = mapped_column(String(32))
    buyer: Mapped[str] = mapped_column(String(190))
    seller: Mapped[str] = mapped_column(String(190))
    taker_side: Mapped[str] = mapped_column(String(4))
    price: Mapped[int] = mapped_column(BigInteger)
    quantity: Mapped[int] = mapped_column(BigInteger)
    buyer_paid: Mapped[int] = mapped_column(BigInteger)
    seller_got: Mapped[int] = mapped_column(BigInteger)
    fee: Mapped[int] = mapped_column(BigInteger)
    entry_id: Mapped[str] = mapped_column(String(32))
    created_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("trade_buyer", "buyer", "created_at"),
                      Index("trade_seller", "seller", "created_at"),
                      Index("trade_market_time", "market", "created_at"))


class CryptoAddress(Base):
    __tablename__ = "crypto_address"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190))
    asset: Mapped[str] = mapped_column(String(12))
    address: Mapped[str] = mapped_column(String(100))
    label: Mapped[str] = mapped_column(String(80))
    usable_at: Mapped[int] = mapped_column(BigInteger)
    removed: Mapped[int] = mapped_column(SmallInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("crypto_address_owner", "owner"),)


class Reversal(Base):
    __tablename__ = "reversal"
    entry_id: Mapped[str] = mapped_column(String(32), primary_key=True)
    reversed_by: Mapped[str] = mapped_column(String(32))
    at: Mapped[int] = mapped_column(BigInteger)


class PeriodClose(Base):
    __tablename__ = "period_close"
    seq: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=False)
    closed_through: Mapped[int] = mapped_column(BigInteger)
    closed_by: Mapped[str] = mapped_column(String(190))
    closed_at: Mapped[int] = mapped_column(BigInteger)
    entries: Mapped[str] = mapped_column(String(500))


class Approval(Base):
    __tablename__ = "approval"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    kind: Mapped[str] = mapped_column(String(16))
    status: Mapped[str] = mapped_column(String(10))
    maker: Mapped[str] = mapped_column(String(190))
    checker: Mapped[str] = mapped_column(String(190))
    account_id: Mapped[str] = mapped_column(String(32))
    entry_id: Mapped[str] = mapped_column(String(32))
    asset: Mapped[str] = mapped_column(String(12))
    amount: Mapped[int] = mapped_column(BigInteger)
    usd_cents: Mapped[int] = mapped_column(BigInteger)
    memo: Mapped[str] = mapped_column(String(140))
    request_key: Mapped[str] = mapped_column(String(80))
    result_entry: Mapped[str] = mapped_column(String(32))
    created_at: Mapped[int] = mapped_column(BigInteger)
    decided_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("approval_key", "request_key", unique=True),
                      Index("approval_status", "status", "created_at"))


class ChainTransfer(Base):
    __tablename__ = "chain_transfer"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    direction: Mapped[str] = mapped_column(String(3))
    owner: Mapped[str] = mapped_column(String(190))
    asset: Mapped[str] = mapped_column(String(12))
    address: Mapped[str] = mapped_column(String(42))
    amount: Mapped[int] = mapped_column(BigInteger)
    status: Mapped[str] = mapped_column(String(12))
    tx_hash: Mapped[str] = mapped_column(String(66))
    log_index: Mapped[int] = mapped_column(Integer)
    nonce: Mapped[int] = mapped_column(BigInteger)
    raw: Mapped[str] = mapped_column(String(4000))
    block_number: Mapped[int] = mapped_column(BigInteger)
    block_hash: Mapped[str] = mapped_column(String(66))
    fee: Mapped[int] = mapped_column(BigInteger)
    reference: Mapped[str] = mapped_column(String(32))
    detail: Mapped[str] = mapped_column(String(200))
    broadcast_at: Mapped[int] = mapped_column(BigInteger)
    created_at: Mapped[int] = mapped_column(BigInteger)
    updated_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("chain_transfer_owner", "owner"),
                      Index("chain_transfer_status", "status"),
                      Index("chain_transfer_tx", "direction", "tx_hash", "log_index", unique=True))


class DepositAddress(Base):
    __tablename__ = "deposit_address"
    address: Mapped[str] = mapped_column(String(42), primary_key=True)
    owner: Mapped[str] = mapped_column(String(190))
    asset: Mapped[str] = mapped_column(String(12))
    hd_index: Mapped[int] = mapped_column(BigInteger)
    created_at: Mapped[int] = mapped_column(BigInteger)
    __table_args__ = (Index("deposit_address_index", "hd_index", unique=True),
                      Index("deposit_address_owner", "owner", "asset", unique=True))


class ChainCursor(Base):
    __tablename__ = "chain_cursor"
    chain: Mapped[str] = mapped_column(String(12), primary_key=True)
    next_block: Mapped[int] = mapped_column(BigInteger)
    last_hash: Mapped[str] = mapped_column(String(66))
    updated_at: Mapped[int] = mapped_column(BigInteger)


# ---------------------------------------------------------------- sign-in

class Account(Base):
    """A sign-in: the password hash, whether it may sign in, its roles."""
    __tablename__ = "account"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    password: Mapped[str] = mapped_column(String(200))
    enabled: Mapped[int] = mapped_column(SmallInteger, default=1)
    roles: Mapped[str] = mapped_column(String(64), default="")


class SignIn(Base):
    """A browser-style session from ``POST /login``, keyed by the digest of
    its cookie. ``pending`` marks a password accepted for an account with
    an authenticator app, waiting for its code (``/login/mfa``); ``amr`` is
    how it was signed in, which the tokens it leads to carry."""
    __tablename__ = "sign_in"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    auth_time: Mapped[int] = mapped_column(BigInteger, default=0)
    sid: Mapped[str] = mapped_column(String(64), default="")
    amr: Mapped[str] = mapped_column(String(64), default="")
    pending: Mapped[int] = mapped_column(SmallInteger, default=0)


class AuthCode(Base):
    __tablename__ = "auth_code"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    redirect_uri: Mapped[str] = mapped_column(String(255))
    scope: Mapped[str] = mapped_column(String(255), default="")
    challenge: Mapped[str] = mapped_column(String(128))
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    grant: Mapped[str] = mapped_column(String(64), default="")
    nonce: Mapped[str] = mapped_column(String(255), nullable=True)
    auth_time: Mapped[int] = mapped_column(BigInteger, default=0)
    sid: Mapped[str] = mapped_column(String(64), default="")
    amr: Mapped[str] = mapped_column(String(64), default="")


class RefreshToken(Base):
    __tablename__ = "refresh_token"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190))
    scope: Mapped[str] = mapped_column(String(255), default="")
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)
    grant: Mapped[str] = mapped_column(String(64), default="", index=True)
    replaced: Mapped[int] = mapped_column(Integer, default=0)
    nonce: Mapped[str] = mapped_column(String(255), nullable=True)
    auth_time: Mapped[int] = mapped_column(BigInteger, default=0)
    sid: Mapped[str] = mapped_column(String(64), default="")
    amr: Mapped[str] = mapped_column(String(64), default="")


class TotpRow(Base):
    """``cn1_mfa_totp``: an authenticator app's secret, sealed with AES-GCM
    (base64, with its base64 nonce), whether its first code was shown, and
    the last time step a code was accepted in."""
    __tablename__ = "mfa_totp"
    username: Mapped[str] = mapped_column(String(190), primary_key=True)
    secret: Mapped[str] = mapped_column(String(128))
    nonce: Mapped[str] = mapped_column(String(32), default="")
    confirmed: Mapped[int] = mapped_column(SmallInteger, default=0)
    last_used_step: Mapped[int] = mapped_column(BigInteger, default=-1)
    created_at: Mapped[int] = mapped_column(BigInteger, default=0)


class RecoveryCode(Base):
    __tablename__ = "mfa_recovery_code"
    id: Mapped[str] = mapped_column(String(32), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    code_hash: Mapped[str] = mapped_column(String(200))


class Passkey(Base):
    """A WebAuthn credential (``cn1_webauthn_credential``): its id, whose
    it is, its COSE public key and algorithm, the signature count and the
    flags ``WebAuthnRelyingPartyOperations`` keeps. Binary values are
    base64url, as the Java repository stores them."""
    __tablename__ = "passkey"
    id: Mapped[str] = mapped_column(String(255), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), index=True)
    user_id: Mapped[str] = mapped_column(String(64), default="", index=True)
    label: Mapped[str] = mapped_column(String(80), default="")
    algorithm: Mapped[int] = mapped_column(BigInteger, default=-7)
    public_key: Mapped[str] = mapped_column(String(1000))
    sign_count: Mapped[int] = mapped_column(BigInteger, default=0)
    uv_initialized: Mapped[int] = mapped_column(SmallInteger, default=0)
    backup_eligible: Mapped[int] = mapped_column(SmallInteger, default=0)
    backup_state: Mapped[int] = mapped_column(SmallInteger, default=0)
    transports: Mapped[str] = mapped_column(String(200), default="")
    attestation_object: Mapped[str] = mapped_column(Text, default="")
    attestation_client_data: Mapped[str] = mapped_column(Text, default="")
    created: Mapped[int] = mapped_column(BigInteger, default=0)
    last_used: Mapped[int] = mapped_column(BigInteger, default=0)


class PasskeyUser(Base):
    """``cn1_webauthn_user``: the random 32-byte handle (base64url) a
    user's passkeys carry instead of their name."""
    __tablename__ = "passkey_user"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    username: Mapped[str] = mapped_column(String(190), unique=True)
    display_name: Mapped[str] = mapped_column(String(190), default="")


class WebAuthnCeremony(Base):
    """A ceremony's options waiting for their answer, in the slot of the
    session cookie that started it (the Java server's session attribute):
    ``id`` is the cookie digest and the kind, ``auth`` or ``register``."""
    __tablename__ = "webauthn_ceremony"
    id: Mapped[str] = mapped_column(String(80), primary_key=True)
    options: Mapped[str] = mapped_column(Text)
    expires_at: Mapped[int] = mapped_column(BigInteger, default=0)


ASSETS = (("USD", "US Dollar", "FIAT", 2), ("EUR", "Euro", "FIAT", 2),
          ("BTC", "Bitcoin", "CRYPTO", 8), ("ETH", "Ether", "CRYPTO", 9))
GENESIS = "0" * 64


def seed_reference_rows(s):
    """The rows V2 and V3 insert: the assets and the audit chain's head."""
    for code, name, kind, decimals in ASSETS:
        if s.get(Asset, code) is None:
            s.add(Asset(code=code, name=name, kind=kind, decimals=decimals, enabled=1))
    if s.get(AuditHead, 1) is None:
        s.add(AuditHead(id=1, seq=0, hash=GENESIS))
    s.commit()
