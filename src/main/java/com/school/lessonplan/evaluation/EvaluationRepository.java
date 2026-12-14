package com.school.lessonplan.evaluation;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface EvaluationRepository extends JpaRepository<Evaluation, Long> {

    List<Evaluation> findByPlanIdOrderByCreatedAtDesc(Long planId);

    List<Evaluation> findByPlanDepartmentIdOrderByCreatedAtDesc(Long departmentId, Pageable pageable);

    List<Evaluation> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("""
        SELECT e FROM Evaluation e
        LEFT JOIN FETCH e.plan p
        LEFT JOIN FETCH p.department
        LEFT JOIN FETCH e.version
        WHERE e.createdAt >= :start AND e.createdAt <= :end
        ORDER BY e.createdAt DESC
    """)
    List<Evaluation> findByCreatedAtBetweenWithDetails(
        @Param("start") Instant start,
        @Param("end") Instant end
    );

    @Query("""
        SELECT e FROM Evaluation e
        LEFT JOIN FETCH e.plan p
        LEFT JOIN FETCH p.department
        LEFT JOIN FETCH e.version
        WHERE p.schoolYear = :schoolYear
          AND (:semester IS NULL OR p.semester = :semester)
        ORDER BY e.createdAt DESC
    """)
    List<Evaluation> findBySchoolYearAndSemesterWithDetails(
        @Param("schoolYear") String schoolYear,
        @Param("semester") Integer semester
    );

    @Query("SELECT CASE WHEN COUNT(e) > 0 THEN true ELSE false END FROM Evaluation e WHERE e.plan.id = :planId")
    boolean existsByPlanId(@Param("planId") Long planId);

    @Query("SELECT CASE WHEN COUNT(e) > 0 THEN true ELSE false END FROM Evaluation e WHERE e.version.id = :versionId")
    boolean existsByVersionId(@Param("versionId") Long versionId);

    long countByPlanId(Long planId);

    @Query("""
        SELECT e FROM Evaluation e
        LEFT JOIN FETCH e.reviewer r
        LEFT JOIN FETCH e.plan p
        LEFT JOIN FETCH p.department d
        LEFT JOIN FETCH p.owner o
        LEFT JOIN FETCH e.version v
        WHERE r.id IN :reviewerIds
          AND (:since IS NULL OR e.createdAt >= :since)
        ORDER BY e.createdAt DESC
    """)
    List<Evaluation> findByReviewerIdsSince(
        @Param("reviewerIds") Collection<Long> reviewerIds,
        @Param("since") Instant since
    );

    @Query("""
        SELECT e.reviewer.id, MAX(e.createdAt), COUNT(e)
        FROM Evaluation e
        WHERE e.reviewer.id IN :reviewerIds
        GROUP BY e.reviewer.id
    """)
    List<Object[]> findAllTimeStatsByReviewerIds(@Param("reviewerIds") Collection<Long> reviewerIds);

    @Query("""
        SELECT DISTINCT e.plan.id FROM Evaluation e
        WHERE (:since IS NULL OR e.plan.createdAt >= :since)
    """)
    Set<Long> findEvaluatedPlanIdsByPlanCreatedSince(@Param("since") Instant since);
}
