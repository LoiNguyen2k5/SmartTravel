package com.smarttravel.services.impl;

import com.smarttravel.config.VNPayConfig;
import com.smarttravel.dto.request.PaymentRequest;
import com.smarttravel.dto.response.PaymentResponse;
import com.smarttravel.entities.Booking;
import com.smarttravel.entities.Payment;
import com.smarttravel.entities.Tour;
import com.smarttravel.entities.TourSchedule;
import com.smarttravel.entities.User;
import com.smarttravel.enums.BookingStatus;
import com.smarttravel.enums.PaymentMethod;
import com.smarttravel.enums.PaymentStatus;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ForbiddenException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.entities.Role;
import com.smarttravel.enums.RoleEnum;
import com.smarttravel.repositories.BookingRepository;
import com.smarttravel.repositories.PaymentRepository;
import com.smarttravel.repositories.UserRepository;
import com.smarttravel.repositories.VisaApplicationRepository;
import com.smarttravel.repositories.VisaStatusLogRepository;
import com.smarttravel.services.EmailService;
import com.smarttravel.services.InvoicePdfService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock private PaymentRepository paymentRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private UserRepository userRepository;
    @Mock private VisaApplicationRepository visaApplicationRepository;
    @Mock private VisaStatusLogRepository visaStatusLogRepository;
    @Mock private EmailService emailService;
    @Mock private InvoicePdfService invoicePdfService;

    private VNPayConfig vnPayConfig;
    private PaymentServiceImpl paymentService;
    private User customer;
    private Tour tour;

    @BeforeEach
    void setUp() {
        vnPayConfig = new VNPayConfig();
        ReflectionTestUtils.setField(vnPayConfig, "vnp_Url", "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html");
        ReflectionTestUtils.setField(vnPayConfig, "vnp_ReturnUrl", "https://smart-travel-tan.vercel.app/payment-result");
        ReflectionTestUtils.setField(vnPayConfig, "vnp_TmnCode", "DEMO1234");
        ReflectionTestUtils.setField(vnPayConfig, "vnp_HashSecret", "TEST_VNPAY_SECRET_KEY_123456");

        paymentService = new PaymentServiceImpl(
                paymentRepository,
                bookingRepository,
                userRepository,
                visaApplicationRepository,
                visaStatusLogRepository,
                vnPayConfig,
                emailService,
                invoicePdfService);
        ReflectionTestUtils.setField(paymentService, "sepayApiToken", "");
        ReflectionTestUtils.setField(paymentService, "sandboxEnabled", true);

        customer = User.builder()
                .email("payer@smarttravel.test")
                .fullName("Le Thanh Toan")
                .phone("0912345678")
                .build();
        customer.setId(5L);

        tour = Tour.builder()
                .title("Tour Phu Quoc 3N2D")
                .tourCode("PQ-3N2D")
                .departureLocation("TP. Ho Chi Minh")
                .price(new BigDecimal("10000000"))
                .build();
        tour.setId(20L);

        lenient().when(bookingRepository.save(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(99L);
            }
            return p;
        });
        lenient().when(invoicePdfService.generateInvoicePdf(any(), any())).thenReturn("%PDF-1.4-mock".getBytes());
    }

    private Booking buildBooking(Long id, String code, BigDecimal total, boolean isDeposit, BookingStatus status) {
        TourSchedule schedule = TourSchedule.builder()
                .tour(tour)
                .startDate(LocalDate.of(2026, 12, 25))
                .build();
        Booking b = Booking.builder()
                .bookingCode(code)
                .user(customer)
                .tour(tour)
                .tourSchedule(schedule)
                .contactName("Le Thanh Toan")
                .contactEmail("payer@smarttravel.test")
                .contactPhone("0912345678")
                .totalPrice(total)
                .isDeposit(isDeposit)
                .status(status)
                .build();
        b.setId(id);
        return b;
    }

    @Test
    void vnpayConfigHmacAndHashAllFieldsProduceDeterministicSignature() {
        assertNull(VNPayConfig.hmacSHA512(null, "data"));
        assertNull(VNPayConfig.hmacSHA512("key", null));

        Map<String, String> fields = new HashMap<>();
        fields.put("vnp_TxnRef", "BK-SIGN01");
        fields.put("vnp_Amount", "1000000000");
        fields.put("vnp_CurrCode", "VND");

        String sig1 = VNPayConfig.hashAllFields(fields, "SECRET_TEST_KEY");
        String sig2 = VNPayConfig.hashAllFields(fields, "SECRET_TEST_KEY");
        assertNotNull(sig1);
        assertEquals(128, sig1.length());
        assertEquals(sig1, sig2);
    }

    @Test
    void createVNPayPaymentFullAndDepositAndOwnershipGuard() {
        Booking fullBooking = buildBooking(1L, "BK-VNPFULL", new BigDecimal("10000000"), false, BookingStatus.PENDING);
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(fullBooking));
        when(paymentRepository.findByBookingId(1L)).thenReturn(Optional.empty());

        PaymentRequest req = new PaymentRequest(1L, PaymentMethod.VNPAY, new BigDecimal("10000000"), null);
        PaymentResponse res = paymentService.createVNPayPayment(req, "payer@smarttravel.test");

        assertEquals(new BigDecimal("10000000"), res.getAmount());
        assertEquals(PaymentStatus.UNPAID, res.getPaymentStatus());
        assertTrue(res.getPaymentUrl().startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?"));
        assertTrue(res.getPaymentUrl().contains("vnp_SecureHash="));
        assertTrue(res.getPaymentUrl().contains("vnp_Amount=1000000000"));

        // Deposit 30% calculates 3,000,000 VND
        Booking depBooking = buildBooking(2L, "BK-VNPDEP", new BigDecimal("10000000"), true, BookingStatus.PENDING);
        when(bookingRepository.findById(2L)).thenReturn(Optional.of(depBooking));
        when(paymentRepository.findByBookingId(2L)).thenReturn(Optional.empty());
        PaymentResponse depRes = paymentService.createVNPayPayment(
                new PaymentRequest(2L, PaymentMethod.VNPAY, null, null), "payer@smarttravel.test");
        assertEquals(new BigDecimal("3000000"), depRes.getAmount());
        assertTrue(depRes.getPaymentUrl().contains("vnp_Amount=300000000"));

        // Wrong owner rejected
        assertThrows(BadRequestException.class,
                () -> paymentService.createVNPayPayment(req, "intruder@smarttravel.test"));

        // Missing booking rejected
        when(bookingRepository.findById(999L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class,
                () -> paymentService.createVNPayPayment(new PaymentRequest(999L, PaymentMethod.VNPAY, null, null), "payer@smarttravel.test"));
    }

    @Test
    void processVNPayCallbackHandlesFullDepositBalanceSettlementAndFailure() {
        // 1. Full payment success (00)
        Booking fullBooking = buildBooking(11L, "BK-CBFULL", new BigDecimal("8000000"), false, BookingStatus.PENDING);
        Payment fullPayment = Payment.builder().booking(fullBooking).paymentMethod(PaymentMethod.VNPAY).paymentStatus(PaymentStatus.UNPAID).build();
        fullPayment.setId(111L);
        when(bookingRepository.findByBookingCode("BK-CBFULL")).thenReturn(Optional.of(fullBooking));
        when(paymentRepository.findByBookingId(11L)).thenReturn(Optional.of(fullPayment));

        PaymentResponse fullRes = paymentService.processVNPayCallback(Map.of(
                "vnp_ResponseCode", "00", "vnp_TxnRef", "BK-CBFULL", "vnp_TransactionNo", "VNP-001"));
        assertEquals(PaymentStatus.PAID, fullRes.getPaymentStatus());
        assertEquals(BookingStatus.PAID, fullBooking.getStatus());
        assertEquals(BigDecimal.ZERO, fullBooking.getRemainingAmount());
        verify(emailService, times(1)).sendETicketEmail(eq(fullBooking), any());
        verify(emailService, times(1)).sendInvoiceEmail(eq(fullBooking), any(), any());

        // Duplicate callback on already PAID does not resend email
        paymentService.processVNPayCallback(Map.of(
                "vnp_ResponseCode", "00", "vnp_TxnRef", "BK-CBFULL", "vnp_TransactionNo", "VNP-001"));
        verify(emailService, times(1)).sendETicketEmail(eq(fullBooking), any());

        // 2. Deposit 30% -> DEPOSITED, then 2nd callback settles 70% -> PAID
        Booking depBooking = buildBooking(12L, "BK-CBDEP2", new BigDecimal("10000000"), true, BookingStatus.PENDING);
        Payment depPayment = Payment.builder().booking(depBooking).paymentMethod(PaymentMethod.VNPAY).paymentStatus(PaymentStatus.UNPAID).build();
        depPayment.setId(112L);
        when(bookingRepository.findByBookingCode("BK-CBDEP2")).thenReturn(Optional.of(depBooking));
        when(paymentRepository.findByBookingId(12L)).thenReturn(Optional.of(depPayment));

        paymentService.processVNPayCallback(Map.of(
                "vnp_ResponseCode", "00", "vnp_TxnRef", "BK-CBDEP2", "vnp_TransactionNo", "VNP-DEP"));
        assertEquals(BookingStatus.DEPOSITED, depBooking.getStatus());
        assertEquals(new BigDecimal("3000000"), depBooking.getDepositAmount());
        assertEquals(new BigDecimal("7000000"), depBooking.getRemainingAmount());

        // Stage 2: pay remaining 70%
        paymentService.processVNPayCallback(Map.of(
                "vnp_ResponseCode", "00", "vnp_TxnRef", "BK-CBDEP2", "vnp_TransactionNo", "VNP-REM"));
        assertEquals(BookingStatus.PAID, depBooking.getStatus());
        assertFalse(Boolean.TRUE.equals(depBooking.getIsDeposit()));
        assertEquals(BigDecimal.ZERO, depBooking.getRemainingAmount());
        assertTrue(depBooking.getNotes().contains("TAT_TOAN_70%"));

        // 3. Non-00 response code marks payment FAILED
        Booking failBooking = buildBooking(13L, "BK-CBFAIL", new BigDecimal("5000000"), false, BookingStatus.PENDING);
        Payment failPayment = Payment.builder().booking(failBooking).paymentMethod(PaymentMethod.VNPAY).paymentStatus(PaymentStatus.UNPAID).build();
        failPayment.setId(113L);
        when(bookingRepository.findByBookingCode("BK-CBFAIL")).thenReturn(Optional.of(failBooking));
        when(paymentRepository.findByBookingId(13L)).thenReturn(Optional.of(failPayment));

        PaymentResponse failRes = paymentService.processVNPayCallback(Map.of(
                "vnp_ResponseCode", "24", "vnp_TxnRef", "BK-CBFAIL", "vnp_TransactionNo", "VNP-FAIL"));
        assertEquals(PaymentStatus.FAILED, failRes.getPaymentStatus());
        assertEquals(BookingStatus.PENDING, failBooking.getStatus());
    }

    @Test
    void processSepayWebhookHandlesDepositDuplicateGuardAndRemainingSettlement() {
        assertFalse(paymentService.processSepayWebhook(null));
        assertFalse(paymentService.processSepayWebhook(Map.of()));
        assertFalse(paymentService.processSepayWebhook(Map.of("content", "Chuyen khoan khong co ma don")));

        Booking depBooking = buildBooking(21L, "BK-SEP30A", new BigDecimal("10000000"), true, BookingStatus.PENDING);
        when(bookingRepository.findByBookingCode("BK-SEP30A")).thenReturn(Optional.of(depBooking));
        when(paymentRepository.findByBookingId(21L)).thenReturn(Optional.empty());

        // Stage 1: Deposit 30% via SePay webhook
        boolean stage1 = paymentService.processSepayWebhook(Map.of(
                "id", "TXN-DEP-01",
                "content", "Thanh toan coc BK-SEP30A",
                "transferAmount", 3000000
        ));
        assertTrue(stage1);
        assertEquals(BookingStatus.DEPOSITED, depBooking.getStatus());
        assertEquals(new BigDecimal("3000000"), depBooking.getPaidAmount());

        // Guard: Replaying exact same TXN-DEP-01 must NOT settle remaining 70%
        Payment depPayment = Payment.builder()
                .booking(depBooking)
                .transactionId("TXN-DEP-01")
                .paymentStatus(PaymentStatus.PAID)
                .build();
        when(paymentRepository.findByBookingId(21L)).thenReturn(Optional.of(depPayment));

        boolean duplicateIgnored = paymentService.processSepayWebhook(Map.of(
                "id", "TXN-DEP-01",
                "description", "BK-SEP30A"
        ));
        assertFalse(duplicateIgnored);
        assertEquals(BookingStatus.DEPOSITED, depBooking.getStatus());

        // Stage 2: New transaction settles 70% balance -> PAID 100%
        boolean stage2 = paymentService.processSepayWebhook(Map.of(
                "id", "TXN-REM-02",
                "transactionContent", "Tat toan BK-SEP30A"
        ));
        assertTrue(stage2);
        assertEquals(BookingStatus.PAID, depBooking.getStatus());
        assertEquals(BigDecimal.ZERO, depBooking.getRemainingAmount());
        assertEquals("SEPAY-REMAIN-TXN-REM-02", depPayment.getTransactionId());
    }

    @Test
    void checkStatusMarkPaidPayRemainingAndInvoiceResend() {
        // Blank booking code -> UNKNOWN
        Map<String, Object> unknown = paymentService.checkPaymentStatus("   ");
        assertEquals(false, unknown.get("isPaid"));
        assertEquals("UNKNOWN", unknown.get("status"));

        // Non-existent booking -> NOT_FOUND
        when(bookingRepository.findByBookingCode("BK-NOPE99")).thenReturn(Optional.empty());
        when(bookingRepository.findByBookingCode("BKNOPE99")).thenReturn(Optional.empty());
        Map<String, Object> notFound = paymentService.checkPaymentStatus("BK-NOPE99");
        assertEquals("NOT_FOUND", notFound.get("status"));

        // markBookingAsPaid (null -> false; deposit -> DEPOSITED)
        assertFalse(paymentService.markBookingAsPaid(null));
        Booking depBooking = buildBooking(31L, "BK-MRK31", new BigDecimal("6000000"), true, BookingStatus.PENDING);
        when(bookingRepository.findByBookingCode("BK-MRK31")).thenReturn(Optional.of(depBooking));
        when(paymentRepository.findByBookingId(31L)).thenReturn(Optional.empty());

        assertTrue(paymentService.markBookingAsPaid("BK-MRK31"));
        assertEquals(BookingStatus.DEPOSITED, depBooking.getStatus());
        assertEquals(new BigDecimal("1800000"), depBooking.getDepositAmount());

        Map<String, Object> depStatus = paymentService.checkPaymentStatus("BK-MRK31");
        assertEquals(true, depStatus.get("isPaid"));
        assertEquals(true, depStatus.get("isDeposited"));
        assertEquals(false, depStatus.get("isFullyPaid"));
        assertEquals("2026-12-25", depStatus.get("departureDate"));

        // payRemainingAmount (null -> false; DEPOSITED -> PAID 100%; repeat -> idempotent)
        assertFalse(paymentService.payRemainingAmount(null));
        assertTrue(paymentService.payRemainingAmount("BK-MRK31"));
        assertEquals(BookingStatus.PAID, depBooking.getStatus());
        assertEquals(BigDecimal.ZERO, depBooking.getRemainingAmount());

        // Repeat call skips duplicate notifications
        assertTrue(paymentService.payRemainingAmount("BK-MRK31"));
        verify(emailService, times(2)).sendETicketEmail(eq(depBooking), any());

        // getInvoicePdf & resendInvoiceEmail
        assertThrows(BadRequestException.class, () -> paymentService.getInvoicePdf(" "));
        byte[] pdf = paymentService.getInvoicePdf("BK-MRK31");
        assertTrue(pdf.length > 0);

        // Resend fails when email unconfigured
        when(emailService.isEmailUnconfigured()).thenReturn(true);
        assertThrows(BadRequestException.class, () -> paymentService.resendInvoiceEmail("BK-MRK31", "new@smarttravel.test"));
        verify(emailService, never()).sendInvoiceEmail(eq(depBooking), eq(null), any());

        // Resend succeeds when email configured (with authorized owner)
        when(emailService.isEmailUnconfigured()).thenReturn(false);
        String msg = paymentService.resendInvoiceEmail("BK-MRK31", "updated@smarttravel.test", "payer@smarttravel.test");
        assertTrue(msg.contains("updated@smarttravel.test"));
        assertEquals("updated@smarttravel.test", depBooking.getContactEmail());
    }

    @Test
    void invoiceDownloadAndResendEnforceOwnerVendorOrAdminAuthorization() {
        User tourVendor = User.builder().email("vendor@smarttravel.test").fullName("Vendor").build();
        tourVendor.setId(20L);
        tour.setVendor(tourVendor);

        User adminUser = User.builder()
                .email("admin@smarttravel.test")
                .roles(java.util.Set.of(new Role(3L, RoleEnum.ROLE_ADMIN)))
                .build();
        User stranger = User.builder()
                .email("stranger@smarttravel.test")
                .roles(java.util.Set.of(new Role(1L, RoleEnum.ROLE_USER)))
                .build();

        Booking paidBooking = buildBooking(41L, "BK-AUTH41", new BigDecimal("5000000"), false, BookingStatus.PAID);
        when(bookingRepository.findByBookingCode("BK-AUTH41")).thenReturn(Optional.of(paidBooking));
        when(paymentRepository.findByBookingId(41L)).thenReturn(Optional.empty());
        when(userRepository.findByEmail("admin@smarttravel.test")).thenReturn(Optional.of(adminUser));
        when(userRepository.findByEmail("stranger@smarttravel.test")).thenReturn(Optional.of(stranger));
        when(emailService.isEmailUnconfigured()).thenReturn(false);

        // Owner, tour's vendor, and admin are allowed to download invoice
        assertTrue(paymentService.getInvoicePdf("BK-AUTH41", "payer@smarttravel.test").length > 0);
        assertTrue(paymentService.getInvoicePdf("BK-AUTH41", "vendor@smarttravel.test").length > 0);
        assertTrue(paymentService.getInvoicePdf("BK-AUTH41", "admin@smarttravel.test").length > 0);

        // Unrelated authenticated user is forbidden from downloading or resending invoice
        assertThrows(ForbiddenException.class,
                () -> paymentService.getInvoicePdf("BK-AUTH41", "stranger@smarttravel.test"));
        assertThrows(ForbiddenException.class,
                () -> paymentService.resendInvoiceEmail("BK-AUTH41", "attacker@evil.test", "stranger@smarttravel.test"));
        assertEquals("payer@smarttravel.test", paidBooking.getContactEmail());

        // Tour's vendor can resend invoice
        String vendorMsg = paymentService.resendInvoiceEmail("BK-AUTH41", "support@smarttravel.test", "vendor@smarttravel.test");
        assertTrue(vendorMsg.contains("support@smarttravel.test"));
    }
}
