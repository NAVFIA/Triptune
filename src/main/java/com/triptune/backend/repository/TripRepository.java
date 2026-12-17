package com.triptune.backend.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.triptune.backend.entity.Trip;

@Repository
public interface TripRepository extends JpaRepository<Trip, Long> {

    Page<Trip> findByCreatedById(Long userId, Pageable pageable);

    Optional<Trip> findByIdAndCreatedById(Long tripId, Long userId);

    boolean existsByIdAndCreatedById(Long tripId, Long userId);

    @Query("SELECT DISTINCT t FROM Trip t LEFT JOIN t.members m WHERE t.createdBy.id = :userId OR m.id = :userId")
    Page<Trip> findAccessibleTripsByUserId(@Param("userId") Long userId, Pageable pageable);

    @Query("SELECT DISTINCT t FROM Trip t LEFT JOIN t.members m WHERE t.id = :tripId AND (t.createdBy.id = :userId OR m.id = :userId)")
    Optional<Trip> findAccessibleByIdAndUserId(@Param("tripId") Long tripId, @Param("userId") Long userId);
}
