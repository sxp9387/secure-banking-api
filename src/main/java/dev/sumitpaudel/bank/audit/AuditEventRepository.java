package dev.sumitpaudel.bank.audit;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.repository.Repository;

/** Deliberately exposes no update or delete methods. */
public interface AuditEventRepository extends Repository<AuditEvent, Long> {

    AuditEvent save(AuditEvent event);

    Optional<AuditEvent> findTopByOrderByIdDesc();

    Page<AuditEvent> findAllByOrderByIdDesc(Pageable pageable);

    Slice<AuditEvent> findByIdGreaterThanOrderByIdAsc(long afterId, Pageable pageable);

    long count();
}
