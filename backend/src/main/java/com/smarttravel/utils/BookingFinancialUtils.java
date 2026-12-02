package com.smarttravel.utils;

import com.smarttravel.entities.Booking;
import com.smarttravel.entities.Payment;
import com.smarttravel.enums.BookingStatus;
import com.smarttravel.enums.PaymentStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Nguồn chuẩn duy nhất (Single Source of Truth) cho các phép tính tài chính,
 * nhận diện lịch sử cọc 30% và thông tin pháp nhân doanh nghiệp của Booking.
 */
public final class BookingFinancialUtils {

    public static final String COMPANY_LEGAL_NAME = "CÔNG TY TNHH DỊCH VỤ DU LỊCH VÀ SỰ KIỆN SMART TRAVEL";
    public static final String COMPANY_SEAL_NAME = "CÔNG TY TNHH DV DU LỊCH & SỰ KIỆN SMART TRAVEL";

    private BookingFinancialUtils() {}

    /**
     * Trả về số tiền thực tế khách hàng đã thanh toán cho đơn hàng (kể cả khi đơn sau đó bị CANCELLED/REFUNDED).
     */
    public static BigDecimal getEffectivePaidAmount(Booking b) {
        return getEffectivePaidAmount(b, b != null ? b.getPayment() : null);
    }

    public static BigDecimal getEffectivePaidAmount(Booking b, Payment payment) {
        if (b == null) return BigDecimal.ZERO;

        if (b.getPaidAmount() != null && b.getPaidAmount().compareTo(BigDecimal.ZERO) > 0) {
            return b.getPaidAmount();
        }

        if (payment != null && payment.getAmount() != null && payment.getAmount().compareTo(BigDecimal.ZERO) > 0
                && (payment.getPaymentStatus() == PaymentStatus.PAID || payment.getPaymentStatus() == PaymentStatus.REFUNDED)) {
            return payment.getAmount();
        }

        BigDecimal total = b.getTotalPrice() != null ? b.getTotalPrice() : BigDecimal.ZERO;
        BookingStatus status = b.getStatus();
        if (status == null || status == BookingStatus.PENDING) {
            return BigDecimal.ZERO;
        }
        if (status == BookingStatus.DEPOSITED) {
            if (b.getDepositAmount() != null && b.getDepositAmount().compareTo(BigDecimal.ZERO) > 0) {
                return b.getDepositAmount();
            }
            return total.multiply(new BigDecimal("0.30")).setScale(0, RoundingMode.HALF_UP);
        }
        if (status == BookingStatus.PAID
                || status == BookingStatus.CONFIRMED
                || status == BookingStatus.CHECKED_IN
                || status == BookingStatus.COMPLETED) {
            return total;
        }

        // Legacy CANCELLED / REFUNDED rows without paid_amount column populated yet:
        // Only infer if there is concrete deposit/payment evidence (otherwise 0 for cancelled PENDING orders).
        if (status == BookingStatus.CANCELLED || status == BookingStatus.REFUNDED) {
            if (Boolean.TRUE.equals(b.getIsDeposit())
                    && b.getDepositAmount() != null
                    && b.getDepositAmount().compareTo(BigDecimal.ZERO) > 0
                    && payment != null
                    && payment.getPaymentStatus() == PaymentStatus.PAID) {
                return b.getDepositAmount();
            }
        }
        return BigDecimal.ZERO;
    }

    /**
     * Trả về số tiền đã hoàn trả lại cho khách hàng.
     */
    public static BigDecimal getEffectiveRefundedAmount(Booking b) {
        if (b == null || b.getRefundedAmount() == null) return BigDecimal.ZERO;
        return b.getRefundedAmount().compareTo(BigDecimal.ZERO) > 0 ? b.getRefundedAmount() : BigDecimal.ZERO;
    }

    /**
     * Doanh thu thực nhận còn giữ lại trên sổ sách = Thực thu - Đã hoàn (>= 0).
     * Đảm bảo khi khách hủy đơn đã cọc 30% (hoặc phạt hủy một phần), khoản tiền giữ lại không bị mất khỏi báo cáo doanh thu.
     */
    public static BigDecimal getRecognizedRevenue(Booking b) {
        if (b == null) return BigDecimal.ZERO;
        BigDecimal paid = getEffectivePaidAmount(b);
        BigDecimal refunded = getEffectiveRefundedAmount(b);
        BigDecimal net = paid.subtract(refunded);
        return net.compareTo(BigDecimal.ZERO) > 0 ? net : BigDecimal.ZERO;
    }

    /**
     * Xác định chặt chẽ đơn hàng đã tất toán 100% có trải qua giai đoạn đặt cọc 30% hay không.
     * Tuyệt đối KHÔNG dò chuỗi lỏng ("cọc", "COC", "30%", "70%") trong ghi chú tự do của khách hàng.
     */
    public static boolean hasDepositHistory(Booking b, Payment payment, boolean isCurrentlyDeposit) {
        if (b == null || isCurrentlyDeposit) return false;
        BookingStatus st = b.getStatus();
        if (st == BookingStatus.PENDING || st == BookingStatus.DEPOSITED) return false;

        BigDecimal totalOrderPrice = b.getTotalPrice() != null ? b.getTotalPrice() : BigDecimal.ZERO;

        boolean hasStructuredDepositAmount = b.getDepositAmount() != null
                && b.getDepositAmount().compareTo(BigDecimal.ZERO) > 0
                && totalOrderPrice.compareTo(BigDecimal.ZERO) > 0
                && b.getDepositAmount().compareTo(totalOrderPrice) < 0;

        boolean hasRemainingPaymentTxn = payment != null
                && payment.getTransactionId() != null
                && (payment.getTransactionId().startsWith("REMAIN-")
                    || payment.getTransactionId().startsWith("SEPAY-REMAIN-")
                    || payment.getTransactionId().startsWith("VNPAY-REMAIN-"));

        boolean hasSystemDepositSettlementTags = b.getNotes() != null
                && b.getNotes().contains("[DAT_COC_30%]")
                && b.getNotes().contains("[TAT_TOAN_70%]");

        return hasStructuredDepositAmount || hasRemainingPaymentTxn || hasSystemDepositSettlementTags;
    }
}
