-- Required evidence, after review.
--
-- MEDIA_LOCKED: a file already on an asset or event that is locked as evidence later gets its own ledger entry, so the
-- history shows when it became evidence (MEDIA_ATTACHED alone would still say "locked": false).
ALTER TABLE asset_event DROP CONSTRAINT asset_event_event_type_check;
ALTER TABLE asset_event ADD CONSTRAINT asset_event_event_type_check
    CHECK (event_type IN ('REGISTERED', 'UPDATED', 'MEDIA_ATTACHED', 'MEDIA_LOCKED'));

-- One active rule per sector, category, event type and kind: a second, identical rule would only repeat its check.
CREATE UNIQUE INDEX uq_evidence_rule_active ON evidence_rule
    (organisation_id, COALESCE(sector_code, ''), COALESCE(category_id::text, ''), event_type, COALESCE(media_kind, ''))
    WHERE active AND deleted_at IS NULL;
