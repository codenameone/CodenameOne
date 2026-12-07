-- The folded display name a search by prefix reads (see Profile#searchName), and the
-- index that makes it a range scan instead of a read of every profile.
ALTER TABLE profile ADD search_name NVARCHAR(320) COLLATE Latin1_General_100_BIN2 NOT NULL DEFAULT '';
-- A batch cannot name a column it adds, so what uses it runs as its own batch.
EXEC('UPDATE profile SET search_name = LOWER(display_name)');
EXEC('CREATE INDEX profile_search_name ON profile (search_name)');
