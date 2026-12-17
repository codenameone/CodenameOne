-- AccountKinds.SYS_CHAIN_TRANSIT and the CRYPTO_OUT_FAILED entry kind are
-- 17 characters, one past the VARCHAR(16) V2 gave ledger_account.kind and
-- journal_entry.kind: the first real-chain withdrawal on a strict engine
-- failed to open its transit account. V2 has been applied, so the columns
-- are widened here, in each engine's own syntax.
-- SQLite does not enforce a VARCHAR length, so there is nothing to widen;
-- the version is kept so every engine's history has the same numbers.
SELECT 1;
