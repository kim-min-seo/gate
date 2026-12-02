package com.gate.reservation;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {
    java.util.List<Reservation> findByUserIdOrderByCreatedAtDesc(Long userId);
    java.util.List<Reservation> findByOrderIdAndUserId(String orderId, Long userId);
    long countBySlotId(Long slotId);
    long countBySlotIdAndUserIdAndStatusIn(Long slotId, Long userId, java.util.Collection<ReservationStatus> statuses);
    java.util.List<Reservation> findByStatus(ReservationStatus status);
    java.util.List<Reservation> findTop100ByStatusAndExpiresAtBeforeOrderByExpiresAtAsc(ReservationStatus status, java.time.LocalDateTime before);
    boolean existsBySlotIdAndUserIdAndStatus(Long slotId, Long userId, ReservationStatus status);
    java.util.Optional<Reservation> findByIdAndUserId(Long id, Long userId);
    java.util.List<Reservation> findByUserIdAndSlotIdAndStatusIn(Long userId, Long slotId, java.util.Collection<ReservationStatus> statuses);
}
