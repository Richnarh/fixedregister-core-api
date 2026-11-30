-- The branch switcher's "All branches": a member who reaches more than one branch may look at all of them at once.
-- Like the active branch and the active sector, it is a view setting, not access: lists then cover everything the
-- member reaches. false (the default) keeps last_active_branch_id (or the home branch) as the view.

ALTER TABLE membership ADD COLUMN active_all_branches boolean NOT NULL DEFAULT false;
