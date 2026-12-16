-- The folded display name a search by prefix reads (see Profile#searchName), and the
-- index that makes it a range scan instead of a read of every profile.
-- Oracle stores '' as NULL, so the column is nullable; the ORM reads NULL back as ''.
ALTER TABLE profile ADD (search_name VARCHAR2(320 CHAR));
UPDATE profile SET search_name = LOWER(display_name);
CREATE INDEX profile_search_name ON profile (search_name);
