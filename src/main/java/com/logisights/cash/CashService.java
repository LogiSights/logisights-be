package com.logisights.cash;

import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.common.Money;
import com.logisights.notification.inbox.InboxService;
import com.logisights.parcel.entity.ParcelEntity;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Keeps track of cash that drivers and pickup agents hold for us, and of what we owe senders for their goods.
 * It records payouts that an admin made. It does not send money.
 */
@ApplicationScoped
public class CashService {

    @Inject
    LedgerRepository ledger;

    @Inject
    UserRepository userRepository;

    @Inject
    InboxService inboxService;

    public void cashCollected(ParcelEntity parcel, UUID holderId, UUID recordedBy) {
        add(LedgerKind.CASH_COLLECTED, parcel.id, holderId, parcel.collectionKes(), null, recordedBy);
    }

    public void goodsSold(ParcelEntity parcel, UUID recordedBy) {
        add(LedgerKind.GOODS_OWED, parcel.id, parcel.senderId, parcel.goodsAmountKes, null, recordedBy);
    }

    public BigDecimal heldBy(UUID userId) {
        return total(ledger.cashHeldBy(userId));
    }

    public Map<UUID, BigDecimal> heldByUser() {
        return ledger.cashHeld().stream().collect(Collectors.groupingBy(entry -> entry.userId,
                Collectors.reducing(BigDecimal.ZERO, entry -> entry.amountKes, BigDecimal::add)));
    }

    public OwedDto owedTo(UUID senderId) {
        List<LedgerEntryEntity> owed = ledger.goodsOwedTo(senderId);
        BigDecimal ready = total(handedIn(owed));
        return new OwedDto(ready, total(owed).subtract(ready), total(ledger.paidOutTo(senderId)));
    }

    public CashOverviewDto overview() {
        Map<UUID, List<LedgerEntryEntity>> held = byUser(ledger.cashHeld());
        Map<UUID, List<LedgerEntryEntity>> owed = byUser(ledger.goodsOwed());
        Set<UUID> ids = Stream.concat(held.keySet().stream(), owed.keySet().stream()).collect(Collectors.toSet());
        Map<UUID, UserEntity> users = ids.isEmpty() ? Map.of() : userRepository.list("id in ?1", ids).stream()
                .collect(Collectors.toMap(user -> user.id, Function.identity()));

        var holders = held.entrySet().stream().map(entry -> {
            UserEntity user = users.get(entry.getKey());
            return new CashOverviewDto.Holder(user.id, user.name, user.phone, user.role,
                    total(entry.getValue()), entry.getValue().size());
        }).sorted((a, b) -> b.heldKes().compareTo(a.heldKes())).toList();

        var payouts = owed.entrySet().stream().map(entry -> {
            UserEntity user = users.get(entry.getKey());
            BigDecimal ready = total(handedIn(entry.getValue()));
            return new CashOverviewDto.Payout(user.id, user.name, user.phone, ready,
                    total(entry.getValue()).subtract(ready));
        }).sorted((a, b) -> b.readyKes().compareTo(a.readyKes())).toList();
        return new CashOverviewDto(holders, payouts);
    }

    @Transactional
    public CashOverviewDto confirmHandIn(UUID adminId, HandInRequest request) {
        UserEntity holder = lock(request.userId());
        List<LedgerEntryEntity> held = ledger.cashHeldBy(holder.id);
        requireAmount(request.amountKes(), total(held), holder.name + " now has %s to hand in. Count it again");
        settle(held, LedgerKind.CASH_HANDED_IN, null, adminId);
        inboxService.cashHandedIn(holder, request.amountKes());
        return overview();
    }

    @Transactional
    public CashOverviewDto recordPayout(UUID adminId, PayoutRequest request) {
        UserEntity sender = lock(request.senderId());
        List<LedgerEntryEntity> ready = handedIn(ledger.goodsOwedTo(sender.id));
        requireAmount(request.amountKes(), total(ready), "We now owe " + sender.name + " %s. Check the amount again");
        settle(ready, LedgerKind.GOODS_PAID_OUT, request.reference().trim(), adminId);
        inboxService.paidOut(sender.id, request.amountKes(), request.reference().trim());
        return overview();
    }

    /** Locking the person means two admins cannot settle the same money at once. */
    private UserEntity lock(UUID userId) {
        return userRepository.findByIdOptional(userId, LockModeType.PESSIMISTIC_WRITE)
                .orElseThrow(() -> ApiException.notFound("User not found"));
    }

    private static void requireAmount(BigDecimal given, BigDecimal actual, String message) {
        if (given.compareTo(actual) != 0) {
            throw ApiException.conflict(message.formatted(Money.ksh(actual)));
        }
    }

    private void settle(List<LedgerEntryEntity> entries, LedgerKind kind, String reference, UUID adminId) {
        entries.forEach(entry -> add(kind, entry.parcelId, entry.userId, entry.amountKes, reference, adminId));
    }

    /** Leaves out goods whose cash is still with a driver or agent. */
    private List<LedgerEntryEntity> handedIn(List<LedgerEntryEntity> owed) {
        if (owed.isEmpty()) {
            return owed;
        }
        Set<UUID> notHandedIn = ledger.cashHeld().stream().map(entry -> entry.parcelId).collect(Collectors.toSet());
        return owed.stream().filter(entry -> !notHandedIn.contains(entry.parcelId)).toList();
    }

    private void add(LedgerKind kind, UUID parcelId, UUID userId, BigDecimal amount, String reference, UUID createdBy) {
        LedgerEntryEntity entry = new LedgerEntryEntity();
        entry.kind = kind;
        entry.parcelId = parcelId;
        entry.userId = userId;
        entry.amountKes = amount;
        entry.reference = reference;
        entry.createdBy = createdBy;
        ledger.persist(entry);
    }

    private static Map<UUID, List<LedgerEntryEntity>> byUser(List<LedgerEntryEntity> entries) {
        return entries.stream().collect(Collectors.groupingBy(entry -> entry.userId));
    }

    private static BigDecimal total(Collection<LedgerEntryEntity> entries) {
        return entries.stream().map(entry -> entry.amountKes).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
