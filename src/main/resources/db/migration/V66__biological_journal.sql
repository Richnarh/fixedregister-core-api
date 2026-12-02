-- Phase 9: biological assets in the books (IAS 41). Two more accounts in the general ledger mapping: the biological
-- assets themselves (at fair value less costs to sell) and the gain or loss on their fair value. Valuations journal the
-- gain or loss between them; purchases and sales journal against the proceeds clearing account.

ALTER TABLE gl_mapping ADD COLUMN biological_assets text;
ALTER TABLE gl_mapping ADD COLUMN fair_value_gain_loss text;
