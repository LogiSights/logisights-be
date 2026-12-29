package com.logisights.cash;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class LedgerRepository implements PanacheRepositoryBase<LedgerEntryEntity, UUID> {

    private static final String UNSETTLED = "from LedgerEntryEntity e where e.kind = ?1 and not exists "
            + "(select 1 from LedgerEntryEntity s where s.parcelId = e.parcelId and s.kind = ?2)";

    /** Cash that drivers and pickup agents still have to hand in. */
    public List<LedgerEntryEntity> cashHeld() {
        return list(UNSETTLED, LedgerKind.CASH_COLLECTED, LedgerKind.CASH_HANDED_IN);
    }

    public List<LedgerEntryEntity> cashHeldBy(UUID userId) {
        return list(UNSETTLED + " and e.userId = ?3", LedgerKind.CASH_COLLECTED, LedgerKind.CASH_HANDED_IN, userId);
    }

    /** Money for goods that senders have not been sent yet. */
    public List<LedgerEntryEntity> goodsOwed() {
        return list(UNSETTLED, LedgerKind.GOODS_OWED, LedgerKind.GOODS_PAID_OUT);
    }

    public List<LedgerEntryEntity> goodsOwedTo(UUID senderId) {
        return list(UNSETTLED + " and e.userId = ?3", LedgerKind.GOODS_OWED, LedgerKind.GOODS_PAID_OUT, senderId);
    }

    public List<LedgerEntryEntity> paidOutTo(UUID senderId) {
        return list("userId = ?1 and kind = ?2", senderId, LedgerKind.GOODS_PAID_OUT);
    }
}
