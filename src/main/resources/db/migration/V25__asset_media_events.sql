-- Media on assets: attaching a photo, video or document to an asset (or one of its events) is part of the asset's
-- history, so the ledger records it as MEDIA_ATTACHED: {"mediaId", "kind", "fileName", "locked", "eventId"?}.

ALTER TABLE asset_event DROP CONSTRAINT asset_event_event_type_check;
ALTER TABLE asset_event ADD CONSTRAINT asset_event_event_type_check
    CHECK (event_type IN ('REGISTERED', 'UPDATED', 'MEDIA_ATTACHED'));
