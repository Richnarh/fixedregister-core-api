-- Members whose home branch was moved out of their scope (Phase 2 carry-over item 11). Access always includes the
-- home branch, so a move never locks anyone out; but when a branch move takes a SELECTED member's home branch out
-- from under the extra branches it was in, their access quietly follows it to another part of the tree. The move
-- flags them, the members screen shows it, and the flag clears once an Admin sets their home branch or branch access
-- again. (A closed home branch is flagged from the branch itself, not stored.)
ALTER TABLE membership
    ADD COLUMN home_review    text CHECK (home_review IN ('MOVED_OUT_OF_SCOPE')),
    ADD COLUMN home_review_at timestamptz;
