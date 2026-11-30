package com.pointregister.transfer.application;

import java.util.List;
import java.util.UUID;

/**
 * The hand-over side of a transfer (the movement module's dispatch, receipt and completion). The receiving side calls
 * it when a transfer with an IMMEDIATE hand-over is accepted: ownership changes on acceptance, with the receiver's
 * evidence (its own uploaded files). Until an implementation exists such a transfer stays ACCEPTED.
 */
public interface TransferHandover {

    /** Completes an accepted IMMEDIATE transfer, in the caller's transaction (the receiver's). */
    void completeImmediate(UUID transferId, List<UUID> evidenceMediaIds);
}
