package com.memecreator.account;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

public interface MemeJobRepository extends JpaRepository<MemeJob, Long> {

    Optional<MemeJob> findByAccountIdAndRequestId(Long accountId, String requestId);

    /** The newest finished set of this account that no page has shown yet. */
    Optional<MemeJob> findFirstByAccountIdAndStatusAndDeliveredAtIsNullAndFinishedAtAfterOrderByFinishedAtDesc(
            Long accountId, MemeJob.Status status, Instant finishedAfter);

    /** At startup: requests the last run never finished. They were never counted. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update MemeJob j set j.status = :failed, j.errorStatus = :httpStatus, j.errorCode = :code, "
            + "j.errorMessage = :message, j.finishedAt = :now where j.status in :unfinished")
    int failUnfinished(@Param("unfinished") Collection<MemeJob.Status> unfinished,
                       @Param("failed") MemeJob.Status failed, @Param("httpStatus") int httpStatus,
                       @Param("code") String code, @Param("message") String message, @Param("now") Instant now);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MemeJob j where j.finishedAt < :cutoff")
    int deleteFinishedBefore(@Param("cutoff") Instant cutoff);
}
