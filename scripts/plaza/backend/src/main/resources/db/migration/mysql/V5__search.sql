-- The folded display name a search by prefix reads (see Profile#searchName), and the
-- index that makes it a range scan instead of a read of every profile.
-- The table was converted to a binary collation by V4, and a new column takes the table's.
ALTER TABLE profile ADD COLUMN search_name VARCHAR(320) NOT NULL DEFAULT '';
UPDATE profile SET search_name = LOWER(display_name);
CREATE INDEX profile_search_name ON profile (search_name);
