package com.smarttravel.services.impl;

import com.smarttravel.entities.Booking;
import com.smarttravel.entities.Tour;
import com.smarttravel.entities.TourSchedule;
import com.smarttravel.entities.VisaApplication;
import com.smarttravel.enums.BookingStatus;
import com.smarttravel.enums.VisaApplicationStatus;
import com.smarttravel.repositories.BookingRepository;
import com.smarttravel.repositories.TourRepository;
import com.smarttravel.repositories.TourScheduleRepository;
import com.smarttravel.services.VoucherService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Scheduled Task phục vụ Use Case UC_HoldSlot:
 * Tự động quét và giải phóng (hoàn trả) số slot chỗ, phòng đơn & lượt voucher
 * khi đơn đặt tour PENDING vượt quá thời gian giữ chỗ (3 phút).
 */
@Component
@Slf4j
public class BookingCleanupScheduler {

    private final BookingRepository bookingRepository;
    private final TourRepository tourRepository;
    private final TourScheduleRepository tourScheduleRepository;
    private final VoucherService voucherService;

    // Thời gian hết hạn giữ chỗ (3 phút = 180 giây)
    private static final int HOLD_SLOT_TIMEOUT_MINUTES = 3;

    @Autowired
    public BookingCleanupScheduler(
            BookingRepository bookingRepository,
            TourRepository tourRepository,
            TourScheduleRepository tourScheduleRepository,
            @Autowired(required = false) VoucherService voucherService
    ) {
        this.bookingRepository = bookingRepository;
        this.tourRepository = tourRepository;
        this.tourScheduleRepository = tourScheduleRepository;
        this.voucherService = voucherService;
    }

    public BookingCleanupScheduler(
            BookingRepository bookingRepository,
            TourRepository tourRepository,
            TourScheduleRepository tourScheduleRepository
    ) {
        this(bookingRepository, tourRepository, tourScheduleRepository, null);
    }

    @Scheduled(fixedDelay = 20000) // Tự động quét mỗi 20 giây
    @Transactional
    public void releaseExpiredPendingBookings() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expirationThreshold = now.minusMinutes(HOLD_SLOT_TIMEOUT_MINUTES);
        List<Booking> expiredBookings = bookingRepository.findByStatusAndCreatedAtBefore(BookingStatus.PENDING, expirationThreshold);

        if (expiredBookings == null || expiredBookings.isEmpty()) {
            return;
        }

        for (Booking booking : expiredBookings) {
            // P1-01/P1-09: Nếu đơn vừa được tái sử dụng gia hạn holdExpiresAt còn hiệu lực thì chưa hủy
            if (booking.getHoldExpiresAt() != null && booking.getHoldExpiresAt().isAfter(now)) {
                continue;
            }

            booking.setStatus(BookingStatus.CANCELLED);
            booking.setPaidAmount(BigDecimal.ZERO);
            booking.setRefundedAmount(BigDecimal.ZERO);
            booking.setCancelledAt(now);
            booking.setCancelledBy("SYSTEM");
            if (booking.getCancellationReason() == null || booking.getCancellationReason().isBlank()) {
                booking.setCancellationReason("Tự động hủy do quá thời hạn giữ chỗ thanh toán (" + HOLD_SLOT_TIMEOUT_MINUTES + " phút)");
            }

            Tour tour = booking.getTour();
            int numAdults = booking.getNumberOfAdults() != null ? booking.getNumberOfAdults() : 0;
            int numChildren = booking.getNumberOfChildren() != null ? booking.getNumberOfChildren() : 0;
            int seatsToRestore = numAdults + numChildren;
            int singleRoomsToRestore = booking.getSingleRoomCount() != null ? booking.getSingleRoomCount() : 0;

            if (tour != null && tour.getRemainingSeats() != null) {
                tour.setRemainingSeats(tour.getRemainingSeats() + seatsToRestore);
                tourRepository.save(tour);
            }

            TourSchedule schedule = booking.getTourSchedule();
            if (schedule == null && tour != null && booking.getDepartureDate() != null) {
                schedule = tourScheduleRepository.findFirstByTourIdAndStartDate(
                        tour.getId(), booking.getDepartureDate()).orElse(null);
            }
            if (schedule != null) {
                if (schedule.getBookedCount() != null) {
                    schedule.setBookedCount(Math.max(0, schedule.getBookedCount() - seatsToRestore));
                }
                if (singleRoomsToRestore > 0 && schedule.getBookedSingleRooms() != null) {
                    schedule.setBookedSingleRooms(Math.max(0, schedule.getBookedSingleRooms() - singleRoomsToRestore));
                }
                tourScheduleRepository.save(schedule);
            }

            // P1-04: Hoàn trả lượt sử dụng Voucher khi đơn PENDING quá hạn chưa thanh toán
            if (voucherService != null && booking.getVoucherCode() != null && !booking.getVoucherCode().isBlank()) {
                voucherService.decrementUsedCount(booking.getVoucherCode());
            }

            // P1-11: Dọn hồ sơ Visa rỗng nếu lỡ được khởi tạo trên đơn PENDING chưa thanh toán
            VisaApplication visaApp = booking.getVisaApplication();
            if (visaApp != null && visaApp.getStatus() == VisaApplicationStatus.PENDING_DOCS
                    && (visaApp.getDocuments() == null || visaApp.getDocuments().isEmpty())) {
                booking.setVisaApplication(null);
            }

            bookingRepository.save(booking);
            PaymentServiceImpl.evictPaymentCache(booking.getBookingCode());

            log.info("⏰ [UC_HoldSlot - Hết hạn 3 phút] Đơn hàng {} đã quá hạn thanh toán. Đã chuyển trạng thái sang CANCELLED và tự động hoàn trả {} slot chỗ cho tour ID {}.",
                    booking.getBookingCode(),
                    seatsToRestore,
                    tour != null ? tour.getId() : "N/A");
        }
    }
}
