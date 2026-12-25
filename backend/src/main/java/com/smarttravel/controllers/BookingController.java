package com.smarttravel.controllers;

import com.smarttravel.dto.request.BookingCreateRequest;
import com.smarttravel.dto.response.ApiResponse;
import com.smarttravel.dto.response.BookingResponse;
import com.smarttravel.services.BookingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/bookings")
@RequiredArgsConstructor
@Tag(name = "Booking Management", description = "APIs đặt tour du lịch và quản lý đơn hàng")
public class BookingController {

    private final BookingService bookingService;

    @PostMapping
    @Operation(summary = "Tạo đơn đặt tour mới")
    public ResponseEntity<ApiResponse<BookingResponse>> createBooking(
            @Valid @RequestBody BookingCreateRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        BookingResponse booking = bookingService.createBooking(request, userDetails.getUsername());
        return ResponseEntity.status(201).body(ApiResponse.created("Đặt tour thành công", booking));
    }

    @GetMapping("/my-bookings")
    @Operation(summary = "Lấy lịch sử đặt tour của tôi")
    public ResponseEntity<ApiResponse<List<BookingResponse>>> getMyBookings(@AuthenticationPrincipal UserDetails userDetails) {
        List<BookingResponse> bookings = bookingService.getMyBookings(userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success(bookings));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Xem chi tiết đơn đặt tour")
    public ResponseEntity<ApiResponse<BookingResponse>> getBookingById(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {
        BookingResponse booking = bookingService.getBookingById(id, userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success(booking));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Hủy đơn đặt tour")
    public ResponseEntity<ApiResponse<BookingResponse>> cancelBooking(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {
        BookingResponse booking = bookingService.cancelBooking(id, userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success("Hủy đơn thành công", booking));
    }

    @PatchMapping("/{id}/hide")
    @Operation(summary = "Ẩn mềm đơn đặt tour đã hoàn thành hoặc đã hủy khỏi lịch sử cá nhân của khách hàng")
    public ResponseEntity<ApiResponse<BookingResponse>> hideBookingForCustomer(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails) {
        BookingResponse booking = bookingService.hideBookingForCustomer(id, userDetails.getUsername());
        return ResponseEntity.ok(ApiResponse.success("Đã ẩn đơn hàng khỏi lịch sử cá nhân", booking));
    }

    @PostMapping("/{id}/refund")
    @PreAuthorize("hasAnyRole('VENDOR', 'ADMIN')")
    @Operation(summary = "Xử lý hoàn tiền cho đơn đặt tour đã hủy và ghi nhận sổ sách kế toán")
    public ResponseEntity<ApiResponse<BookingResponse>> refundBooking(
            @PathVariable Long id,
            @RequestParam(required = false) Integer refundPercent,
            @RequestParam(required = false) BigDecimal refundAmount,
            @RequestParam(required = false) String reason,
            @AuthenticationPrincipal UserDetails userDetails) {
        String actorEmail = userDetails != null ? userDetails.getUsername() : null;
        BookingResponse booking = bookingService.refundBooking(id, refundPercent, refundAmount, reason, actorEmail);
        return ResponseEntity.ok(ApiResponse.success("Xử lý hoàn tiền thành công", booking));
    }

    @PostMapping("/{id}/check-in")
    @PreAuthorize("hasAnyRole('VENDOR', 'ADMIN')")
    @Operation(summary = "Xác nhận khách hàng Check-in lên tour bằng mã QR (chuyển sang CHECKED_IN)")
    public ResponseEntity<ApiResponse<BookingResponse>> checkInBooking(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean collectRemainingDeposit,
            @AuthenticationPrincipal UserDetails userDetails) {
        String actorEmail = userDetails != null ? userDetails.getUsername() : null;
        BookingResponse booking = bookingService.checkInBooking(id, collectRemainingDeposit, actorEmail);
        return ResponseEntity.ok(ApiResponse.success("Check-in khách hàng lên tour thành công", booking));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('VENDOR', 'ADMIN')")
    @Operation(summary = "Cập nhật trạng thái đơn đặt tour")
    public ResponseEntity<ApiResponse<BookingResponse>> updateBookingStatus(
            @PathVariable Long id,
            @RequestParam com.smarttravel.enums.BookingStatus status,
            @RequestParam(required = false) String reason,
            @AuthenticationPrincipal UserDetails userDetails) {
        String actorEmail = userDetails != null ? userDetails.getUsername() : null;
        BookingResponse booking = bookingService.updateBookingStatus(id, status, reason, actorEmail);
        return ResponseEntity.ok(ApiResponse.success("Cập nhật trạng thái thành công", booking));
    }

    @PostMapping("/validate-voucher")
    @Operation(summary = "Kiểm tra mã giảm giá và tính tiền giảm")
    public ResponseEntity<ApiResponse<Map<String, Object>>> validateVoucher(
            @RequestBody Map<String, Object> payload) {
        String code = (String) payload.get("code");
        BigDecimal originalTotal = new BigDecimal(payload.get("originalTotal").toString());
        BigDecimal discount = bookingService.validateAndCalculateVoucher(code, originalTotal);
        return ResponseEntity.ok(ApiResponse.success(Map.of(
                "voucherCode", code,
                "discountAmount", discount,
                "finalTotal", originalTotal.subtract(discount)
        )));
    }

    @PostMapping("/{bookingCode}/resend-eticket")
    @Operation(summary = "Gửi lại Vé điện tử E-Ticket qua email")
    public ResponseEntity<ApiResponse<String>> resendETicket(
            @PathVariable String bookingCode,
            @RequestParam(required = false) String email,
            @AuthenticationPrincipal UserDetails userDetails) {
        String actorEmail = userDetails != null ? userDetails.getUsername() : null;
        String msg = bookingService.resendETicket(bookingCode, email, actorEmail);
        return ResponseEntity.ok(ApiResponse.success(msg, msg));
    }
}
