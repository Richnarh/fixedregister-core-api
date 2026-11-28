-- Extensions used by Phase 1 (all three are trusted extensions, so the database owner can create them).
--   citext   case-insensitive email addresses
--   ltree    the branch tree (branch.path)
--   pgcrypto gen_random_uuid() for seed rows; application rows get UUID v7 ids from Java
CREATE EXTENSION IF NOT EXISTS citext;
CREATE EXTENSION IF NOT EXISTS ltree;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
