-- The receiver sees a transfer from the moment it is sent, and never before: V41 keyed this on the status, so a draft
-- cancelled before it was ever sent (status CANCELLED, sent_at null) became visible to the receiver, with its items,
-- files, price and notes. sent_at is set only when the sender's last approval sends the transfer, and never cleared.
-- Items, files, approvals and events follow through their subqueries on org_transfer, so they change with it.
DROP POLICY two_sided ON org_transfer;
CREATE POLICY two_sided ON org_transfer
    USING (sender_org_id = app_current_org()
           OR (receiver_org_id = app_current_org() AND sent_at IS NOT NULL))
    WITH CHECK (sender_org_id = app_current_org() OR receiver_org_id = app_current_org());
