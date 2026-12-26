package com.smarttravel.services;

import com.smarttravel.dto.request.PaymentRequest;
import com.smarttravel.dto.response.PaymentResponse;

import java.util.Map;

public interface PaymentService {
    PaymentResponse createVNPayPayment(PaymentRequest request, String userEmail);
    PaymentResponse processVNPayCallback(Map<String, String> queryParams);
    boolean processSepayWebhook(Map<String, Object> webhookData);
    Map<String, Object> checkPaymentStatus(String bookingCode);
    boolean markBookingAsPaid(String bookingCode);
    default boolean markBookingAsPaid(String bookingCode, String actorEmail) {
        return markBookingAsPaid(bookingCode);
    }
    boolean payRemainingAmount(String bookingCode);
    default boolean payRemainingAmount(String bookingCode, String actorEmail) {
        return payRemainingAmount(bookingCode);
    }
    byte[] getInvoicePdf(String bookingCode);
    default byte[] getInvoicePdf(String bookingCode, String actorEmail) {
        return getInvoicePdf(bookingCode);
    }
    String resendInvoiceEmail(String bookingCode, String targetEmail);
    default String resendInvoiceEmail(String bookingCode, String targetEmail, String actorEmail) {
        return resendInvoiceEmail(bookingCode, targetEmail);
    }
    default void resendInvoiceEmail(String bookingCode) {
        resendInvoiceEmail(bookingCode, null);
    }
}
