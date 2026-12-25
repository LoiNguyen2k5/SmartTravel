package com.smarttravel.services;

import com.smarttravel.dto.request.BookingCreateRequest;
import com.smarttravel.dto.response.BookingResponse;

import java.math.BigDecimal;
import java.util.List;

public interface BookingService {
    BookingResponse createBooking(BookingCreateRequest request, String userEmail);
    List<BookingResponse> getMyBookings(String userEmail);
    List<BookingResponse> getAllBookings();
    BookingResponse getBookingById(Long id, String userEmail);
    BookingResponse cancelBooking(Long id, String userEmail);
    BookingResponse hideBookingForCustomer(Long id, String userEmail);
    BookingResponse refundBooking(Long id, Integer refundPercent, BigDecimal refundAmount, String reason, String actorEmail);
    BookingResponse checkInBooking(Long id, boolean collectRemainingDeposit, String actorEmail);
    BookingResponse updateBookingStatus(Long id, com.smarttravel.enums.BookingStatus status);
    BookingResponse updateBookingStatus(Long id, com.smarttravel.enums.BookingStatus status, String reason, String actorEmail);
    BigDecimal validateAndCalculateVoucher(String voucherCode, BigDecimal originalTotal);
    String resendETicket(String bookingCode, String targetEmail);
    default String resendETicket(String bookingCode, String targetEmail, String actorEmail) {
        return resendETicket(bookingCode, targetEmail);
    }
    /** Xóa đơn đặt tour (kèm payment) để reset doanh thu. vendorEmail = null → toàn sàn. Trả về số đơn đã xóa. */
    int resetBookings(String vendorEmail);
    default void resendETicket(String bookingCode) {
        resendETicket(bookingCode, null);
    }
}
