package dev.sumitpaudel.bank.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    List<Account> findByOwnerIdOrderByCreatedAt(UUID ownerId);

    /** Returns only the id so no account state is loaded before the row is locked. */
    @Query("select a.id from Account a where a.accountNumberIndex = :accountNumberIndex")
    Optional<UUID> findIdByAccountNumberIndex(String accountNumberIndex);

    boolean existsByIdAndOwnerId(UUID id, UUID ownerId);

    boolean existsByAccountNumberIndex(String accountNumberIndex);

    /** SELECT ... FOR UPDATE: blocks other writers until this transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findByIdForUpdate(UUID id);
}
