package dev.sumitpaudel.bank.transfer;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface TransferRepository extends Repository<Transfer, UUID> {

    Transfer saveAndFlush(Transfer transfer);

    Optional<Transfer> findByInitiatedByAndIdempotencyKey(UUID initiatedBy, String idempotencyKey);

    @Query("""
            select t from Transfer t
            where t.fromAccountId = :accountId or t.toAccountId = :accountId
            order by t.createdAt desc
            """)
    Page<Transfer> findByAccount(UUID accountId, Pageable pageable);
}
