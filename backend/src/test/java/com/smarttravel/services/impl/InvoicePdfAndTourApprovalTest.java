package com.smarttravel.services.impl;

import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfReader;
import com.smarttravel.dto.request.BookingCreateRequest;
import com.smarttravel.dto.request.TourCreateRequest;
import com.smarttravel.dto.response.TourResponse;
import com.smarttravel.entities.*;
import com.smarttravel.enums.*;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.repositories.*;
import com.smarttravel.services.EmailService;
import com.smarttravel.services.VoucherService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InvoicePdfAndTourApprovalTest {

    @Mock private TourRepository tourRepository;
    @Mock private UserRepository userRepository;
    @Mock private DestinationRepository destinationRepository;
    @Mock private TourScheduleRepository tourScheduleRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private VisaRequirementRepository visaRequirementRepository;
    @Mock private VisaTemplateRepository visaTemplateRepository;
    @Mock private VoucherRepository voucherRepository;
    @Mock private VoucherService voucherService;
    @Mock private EmailService emailService;
    @Mock private PaymentRepository paymentRepository;
    @Mock private VisaApplicationRepository visaApplicationRepository;
    @Mock private VisaStatusLogRepository visaStatusLogRepository;
    @Mock private JavaMailSender javaMailSender;

    private InvoicePdfServiceImpl invoicePdfService;
    private TourServiceImpl tourService;
    private BookingServiceImpl bookingService;

    private User vendorUser;
    private User adminUser;
    private User customerUser;

    @BeforeEach
    void setUp() {
        invoicePdfService = new InvoicePdfServiceImpl();
        tourService = new TourServiceImpl(
                tourRepository,
                userRepository,
                destinationRepository,
                visaTemplateRepository,
                visaRequirementRepository
        );
        bookingService = new BookingServiceImpl(
                bookingRepository,
                tourRepository,
                tourScheduleRepository,
                userRepository,
                voucherRepository,
                voucherService,
                emailService,
                paymentRepository,
                visaRequirementRepository,
                visaApplicationRepository,
                visaStatusLogRepository
        );

        Role userRole = new Role(1L, RoleEnum.ROLE_USER);
        Role vendorRole = new Role(2L, RoleEnum.ROLE_VENDOR);
        Role adminRole = new Role(3L, RoleEnum.ROLE_ADMIN);

        customerUser = User.builder()
                .email("customer@test.com")
                .fullName("Nguyễn Duy Quang")
                .phone("0378869290")
                .roles(Set.of(userRole))
                .build();
        customerUser.setId(1L);

        vendorUser = User.builder()
                .email("vendor@test.com")
                .fullName("Công ty Du Lịch Á Châu")
                .roles(Set.of(userRole, vendorRole))
                .build();
        vendorUser.setId(2L);

        adminUser = User.builder()
                .email("admin@test.com")
                .fullName("Quản trị viên Hệ thống")
                .roles(Set.of(adminRole))
                .build();
        adminUser.setId(3L);
    }

    @Test
    void invoicePdf_embedsUnicodeFontAndSupportsFullVietnameseGlyphs() throws Exception {
        BaseFont baseFont = invoicePdfService.resolveUnicodeBaseFont();

        assertEquals(BaseFont.IDENTITY_H, baseFont.getEncoding(),
                "Phải sử dụng encoding Identity-H thay vì WinAnsi để không mất dấu tiếng Việt");
        assertTrue(baseFont.isEmbedded(), "Font Unicode phải được nhúng (embedded) trực tiếp vào file PDF");
        assertFalse(baseFont.getPostscriptFontName().toLowerCase().contains("helvetica"),
                "Không được fallback sang Helvetica khi đã đóng gói DejaVuSans.ttf trong classpath");

        String vietnameseSample = "HÓA ĐƠN GIÁ TRỊ GIA TĂNG NGƯỜI MUA ĐƯỢC PHƯỢNG HOÀNG CỔ TRẤN "
                + "Số điện thoại Địa chỉ Đơn vị Thành tiền VNĐ Mười tám triệu năm trăm chín mươi nghìn đồng "
                + "ÀÁÂÃÈÉÊÌÍÒÓÔÕÙÚÝàáâãèéêìíòóôõùúýĂăĐđĨĩŨũƠơƯư"
                + "ẠạẢảẤấẦầẨẩẪẫẬậẮắẰằẲẳẴẵẶặẸẹẺẻẼẽẾếỀềỂểỄễỆệỈỉỊị"
                + "ỌọỎỏỐốỒồỔổỖỗỘộỚớỜờỞởỠỡỢợỤụỦủỨứỪừỬửỮữỰựỲỳỴỵỶỷỸỹ"
                + "✔✖•—";
        for (char c : vietnameseSample.toCharArray()) {
            if (Character.isWhitespace(c)) continue;
            assertTrue(baseFont.charExists(c),
                    "Font PDF thiếu glyph cho ký tự '" + c + "' (U+" + Integer.toHexString(c).toUpperCase() + ")");
        }

        Tour tour = Tour.builder()
                .title(Normalizer.normalize("TOUR ÂN THI - PHƯỢNG HOÀNG CỔ TRẤN - TRƯƠNG GIA GIỚI 6N5Đ", Normalizer.Form.NFD))
                .tourCode("AT-PHCT-TGG-6N5D")
                .departureLocation("TP. Hồ Chí Minh")
                .price(new BigDecimal("17990000"))
                .build();

        Booking booking = Booking.builder()
                .bookingCode("BKCHCOJ2")
                .user(customerUser)
                .tour(tour)
                .contactName("Nguyễn Duy Quang")
                .contactPhone("0378869290")
                .contactEmail("duyquang22042005@gmail.com")
                .departureDate(LocalDate.of(2026, 12, 28))
                .numberOfAdults(1)
                .numberOfChildren(0)
                .adultPrice(new BigDecimal("17990000"))
                .visaOptIn(true)
                .visaFee(new BigDecimal("600000"))
                .consularFee(new BigDecimal("900000"))
                .totalPrice(new BigDecimal("18590000"))
                .paidAmount(new BigDecimal("18590000"))
                .status(BookingStatus.PAID)
                .build();

        Payment payment = Payment.builder()
                .booking(booking)
                .paymentMethod(PaymentMethod.BANK_TRANSFER)
                .paymentStatus(PaymentStatus.PAID)
                .transactionId("TEST-1796386297752")
                .amount(new BigDecimal("18590000"))
                .paymentTime(LocalDateTime.of(2026, 12, 5, 10, 30))
                .build();

        byte[] pdfBytes = invoicePdfService.generateInvoicePdf(booking, payment);
        assertNotNull(pdfBytes);
        assertTrue(pdfBytes.length > 5000, "PDF có nhúng font Unicode phải hợp lệ và có kích thước lớn hơn PDF Helvetica rỗng");
        String pdfRaw = new String(pdfBytes, StandardCharsets.ISO_8859_1);
        assertTrue(pdfRaw.startsWith("%PDF-"), "Dữ liệu xuất ra phải đúng chuẩn header PDF");
        assertTrue(pdfRaw.contains("Identity-H"), "PDF phải chứa bảng mã Identity-H");
        assertTrue(pdfRaw.contains("DejaVuSans"), "PDF phải nhúng subset font DejaVuSans");

        try (PdfReader reader = new PdfReader(pdfBytes)) {
            assertTrue(reader.getNumberOfPages() >= 1);
        }
    }

    @Test
    void createTour_setsPendingApprovalForVendor_andActiveForAdmin() {
        TourCreateRequest req = new TourCreateRequest();
        req.setTitle("Tour Phú Quốc 3N2Đ");
        req.setDescription("Khám phá đảo ngọc Phú Quốc");
        req.setPrice(new BigDecimal("4990000"));
        req.setDurationDays(3);
        req.setDurationNights(2);
        req.setDepartureLocation("TP. Hồ Chí Minh");
        req.setCategory(TourCategory.DOMESTIC);
        req.setRemainingSeats(25);

        when(tourRepository.save(any(Tour.class))).thenAnswer(inv -> {
            Tour saved = inv.getArgument(0);
            if (saved.getId() == null) saved.setId(101L);
            return saved;
        });

        // Vendor tạo tour -> phải ở trạng thái PENDING_APPROVAL chờ Admin duyệt
        when(userRepository.findByEmail("vendor@test.com")).thenReturn(Optional.of(vendorUser));
        TourResponse vendorTour = tourService.createTour(req, "vendor@test.com");
        assertEquals(TourStatus.PENDING_APPROVAL, vendorTour.getStatus(),
                "Tour do Vendor tạo mới bắt buộc phải ở trạng thái PENDING_APPROVAL chờ Admin duyệt");

        // Admin tạo tour -> được kích hoạt ACTIVE ngay
        when(userRepository.findByEmail("admin@test.com")).thenReturn(Optional.of(adminUser));
        TourResponse adminTour = tourService.createTour(req, "admin@test.com");
        assertEquals(TourStatus.ACTIVE, adminTour.getStatus(),
                "Tour do Admin tạo trực tiếp có thể kích hoạt ACTIVE ngay");
    }

    @Test
    void createBooking_rejectsPendingOrRejectedTour() {
        Tour pendingTour = Tour.builder()
                .title("Tour Chờ Duyệt")
                .tourCode("PEND-01")
                .category(TourCategory.DOMESTIC)
                .price(new BigDecimal("3500000"))
                .remainingSeats(20)
                .status(TourStatus.PENDING_APPROVAL)
                .vendor(vendorUser)
                .build();
        pendingTour.setId(200L);

        BookingCreateRequest req = new BookingCreateRequest();
        req.setTourId(200L);
        req.setNumberOfAdults(1);
        req.setDepartureDate(LocalDate.now().plusDays(10));

        when(userRepository.findByEmail("customer@test.com")).thenReturn(Optional.of(customerUser));
        when(tourRepository.findById(200L)).thenReturn(Optional.of(pendingTour));

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> bookingService.createBooking(req, "customer@test.com"));
        assertTrue(ex.getMessage().contains("kiểm duyệt"));
        verify(bookingRepository, never()).save(any());

        pendingTour.setStatus(TourStatus.REJECTED);
        assertThrows(BadRequestException.class,
                () -> bookingService.createBooking(req, "customer@test.com"));
        verify(bookingRepository, never()).save(any());

        // P1-12: Khách ẩn danh hoặc khách hàng thường không được xem trước chi tiết tour PENDING_APPROVAL/REJECTED
        pendingTour.setStatus(TourStatus.PENDING_APPROVAL);
        assertThrows(com.smarttravel.exceptions.ResourceNotFoundException.class,
                () -> tourService.getTourById(200L, null));
        assertThrows(com.smarttravel.exceptions.ResourceNotFoundException.class,
                () -> tourService.getTourById(200L, "customer@test.com"));
        // Chủ tour (Vendor) và Admin được phép xem để kiểm duyệt / chỉnh sửa
        assertEquals(200L, tourService.getTourById(200L, "vendor@test.com").getId());
        when(userRepository.findByEmail("admin@test.com")).thenReturn(Optional.of(adminUser));
        assertEquals(200L, tourService.getTourById(200L, "admin@test.com").getId());
    }

    @Test
    void emailService_detectsUnconfigured_supportsBrevoWithoutSmtpUsername_andSendsSmtpWithPdf() {
        EmailServiceImpl realEmailService = new EmailServiceImpl(javaMailSender);

        // 1. Khi chưa cấu hình cả SMTP lẫn Brevo -> báo unconfigured rõ ràng
        ReflectionTestUtils.setField(realEmailService, "fromEmail", "");
        ReflectionTestUtils.setField(realEmailService, "mailPassword", "");
        ReflectionTestUtils.setField(realEmailService, "brevoApiKey", "");
        ReflectionTestUtils.setField(realEmailService, "brevoSenderEmail", "");
        assertTrue(realEmailService.isEmailUnconfigured());

        // 2. Khi cấu hình Brevo (BREVO_API_KEY + BREVO_SENDER_EMAIL) nhưng SPRING_MAIL_USERNAME rỗng
        //    -> vẫn hợp lệ và resolveSenderEmail() dùng BREVO_SENDER_EMAIL
        ReflectionTestUtils.setField(realEmailService, "brevoApiKey", "xkeysib-demo-key");
        ReflectionTestUtils.setField(realEmailService, "brevoSenderEmail", "sender@smarttravel.vn");
        assertFalse(realEmailService.isEmailUnconfigured());
        assertEquals("sender@smarttravel.vn", realEmailService.resolveSenderEmail());

        // 3. Khi cấu hình Gmail SMTP local -> gửi thành công cả E-Ticket và Hóa đơn đính kèm PDF
        ReflectionTestUtils.setField(realEmailService, "brevoApiKey", "");
        ReflectionTestUtils.setField(realEmailService, "brevoSenderEmail", "");
        ReflectionTestUtils.setField(realEmailService, "fromEmail", "smarttravel@gmail.com");
        ReflectionTestUtils.setField(realEmailService, "mailPassword", "app-password-16-chars");
        assertFalse(realEmailService.isEmailUnconfigured());

        when(javaMailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));

        Tour tour = Tour.builder()
                .title("Tour Đà Nẵng 3N2Đ")
                .tourCode("DN-3N2D")
                .departureLocation("TP. Hồ Chí Minh")
                .durationDays(3)
                .durationNights(2)
                .price(new BigDecimal("4500000"))
                .build();
        Booking booking = Booking.builder()
                .bookingCode("BK-MAIL01")
                .user(customerUser)
                .tour(tour)
                .contactName("Nguyễn Duy Quang")
                .contactEmail("duyquang22042005@gmail.com")
                .contactPhone("0378869290")
                .departureDate(LocalDate.of(2026, 12, 28))
                .numberOfAdults(1)
                .numberOfChildren(0)
                .adultPrice(new BigDecimal("4500000"))
                .totalPrice(new BigDecimal("4500000"))
                .paidAmount(new BigDecimal("4500000"))
                .status(BookingStatus.PAID)
                .build();
        Payment payment = Payment.builder()
                .booking(booking)
                .paymentMethod(PaymentMethod.BANK_TRANSFER)
                .paymentStatus(PaymentStatus.PAID)
                .transactionId("TXN-MAIL01")
                .amount(new BigDecimal("4500000"))
                .paymentTime(LocalDateTime.now())
                .build();

        byte[] pdfBytes = invoicePdfService.generateInvoicePdf(booking, payment);
        realEmailService.sendETicketEmail(booking, payment);
        realEmailService.sendInvoiceEmail(booking, payment, pdfBytes);

        verify(javaMailSender, times(2)).send(any(MimeMessage.class));
    }
}
