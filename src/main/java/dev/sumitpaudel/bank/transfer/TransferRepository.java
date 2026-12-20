package dev.sumitpaudel.bank.transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface TransferRepository extends Repository<Transfer, UUID> {

    Transfer saveAndFlush(Transfer transfer);

    Optional<Transfer> findByInitiatedByAndIdempotencyKey(UUID initiatedBy, String idempotencyKey);

    /**
     * Every movement of money on one account, newest first: transfers in or out, plus
     * deposits. The two tables have different columns, so each half of the UNION reshapes
     * its rows into the same statement columns. Sorting by id after created_at keeps the
     * order stable when two rows share a timestamp, so pages never skip or repeat a row.
     */
    @Query(nativeQuery = true, value = """
            select t.id as "id", 'TRANSFER' as "type",
                   case when t.from_account_id = :accountId then 'DEBIT' else 'CREDIT' end as "direction",
                   t.amount as "amount", t.currency as "currency", t.memo as "memo", t.created_at as "createdAt"
            from transfers t
            where t.from_account_id = :accountId or t.to_account_id = :accountId
            union all
            select d.id, 'DEPOSIT', 'CREDIT', d.amount, a.currency, null, d.created_at
            from deposits d
            join accounts a on a.id = d.account_id
            where d.account_id = :accountId
            order by "createdAt" desc, "id"
            """, countQuery = """
            select (select count(*) from transfers where from_account_id = :accountId or to_account_id = :accountId)
                 + (select count(*) from deposits where account_id = :accountId)
            """)
    Page<StatementRow> findStatement(UUID accountId, Pageable pageable);

    /** One row of {@link #findStatement}; Spring Data fills it from the column aliases. */
    interface StatementRow {
        UUID getId();

        String getType();

        String getDirection();

        BigDecimal getAmount();

        String getCurrency();

        String getMemo();

        Instant getCreatedAt();
    }
}
