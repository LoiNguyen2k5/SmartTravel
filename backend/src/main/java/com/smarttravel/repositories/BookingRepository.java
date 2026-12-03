package com.smarttravel.repositories;

import com.smarttravel.entities.Booking;
import com.smarttravel.enums.BookingStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByUserId(Long userId);
    List<Booking> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<Booking> findByUserIdAndTourIdAndStatusOrderByCreatedAtDesc(Long userId, Long tourId, BookingStatus status);
    List<Booking> findByTourVendorId(Long vendorId);
    List<Booking> findByTourVendorIdOrderByCreatedAtDesc(Long vendorId);

    @EntityGraph(attributePaths = {"user", "tour", "tourSchedule"})
    Optional<Booking> findByBookingCode(String bookingCode);

    boolean existsByUserIdAndTourIdAndStatus(Long userId, Long tourId, BookingStatus status);
    long countByStatus(BookingStatus status);
    List<Booking> findAllByOrderByCreatedAtDesc();
    List<Booking> findByStatusAndCreatedAtBefore(BookingStatus status, java.time.LocalDateTime dateTime);
    List<Booking> findByTourScheduleId(Long tourScheduleId);
    List<Booking> findByTourIdAndDepartureDate(Long tourId, java.time.LocalDate departureDate);
}
