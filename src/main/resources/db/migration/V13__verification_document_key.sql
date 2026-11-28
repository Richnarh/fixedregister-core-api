-- One row per stored file: a repeated submit cannot record the same document twice.
CREATE UNIQUE INDEX uq_verification_document_key ON verification_document (storage_key);
