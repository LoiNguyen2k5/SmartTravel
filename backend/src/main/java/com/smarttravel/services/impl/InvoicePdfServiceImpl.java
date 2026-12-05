package com.smarttravel.services.impl;

import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import com.smarttravel.entities.Booking;
import com.smarttravel.entities.Payment;
import com.smarttravel.enums.BookingStatus;
import com.smarttravel.enums.PaymentStatus;
import com.smarttravel.services.InvoicePdfService;
import com.smarttravel.utils.BookingFinancialUtils;
import com.smarttravel.utils.VietnameseNumberToWords;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

@Service
@Slf4j
public class InvoicePdfServiceImpl implements InvoicePdfService {

    private static final String BUNDLED_FONT_RESOURCE = "fonts/DejaVuSans.ttf";
    private static volatile byte[] cachedBundledFontBytes;

    // Đồng bộ tên pháp nhân chính thức với AboutPage.tsx
    private static final String COMPANY_NAME = BookingFinancialUtils.COMPANY_LEGAL_NAME;
    private static final String COMPANY_TAX_CODE = "0317892345";
    private static final String COMPANY_ADDRESS = "Tầng 8, Tòa nhà Travel Plaza, 1 Võ Văn Ngân, TP. Thủ Đức, TP. Hồ Chí Minh";
    private static final String COMPANY_HOTLINE = "1900 6868 - 0941 899 554";
    private static final String COMPANY_EMAIL = "billing@smarttravel.vn";
    private static final String COMPANY_WEBSITE = "https://smarttravel.vn";

    // Primary Colors
    private static final Color PRIMARY_COLOR = new Color(15, 23, 42);      // Slate 900
    private static final Color BRAND_BLUE = new Color(2, 132, 199);        // Sky 600
    private static final Color BORDER_COLOR = new Color(226, 232, 240);    // Slate 200
    private static final Color TEXT_DARK = new Color(30, 41, 59);          // Slate 800
    private static final Color TEXT_MUTED = new Color(100, 116, 139);      // Slate 500
    private static final Color SUCCESS_GREEN = new Color(16, 185, 129);    // Emerald 500
    private static final Color DANGER_RED = new Color(220, 38, 38);        // Red 600
    private static final Color DANGER_BG = new Color(254, 242, 242);       // Red 50
    private static final Color HIGHLIGHT_BG = new Color(248, 250, 252);    // Slate 50

    @Override
    public byte[] generateInvoicePdf(Booking booking, Payment payment) {
        if (booking == null) {
            throw new IllegalArgumentException("Không thể tạo hóa đơn từ thông tin Booking rỗng");
        }

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter writer = PdfWriter.getInstance(document, baos);
            document.open();

            BaseFont baseFont = resolveUnicodeBaseFont();
            Font fontCompanyTitle = new Font(baseFont, 10.5f, Font.BOLD, PRIMARY_COLOR);
            Font fontCompanySub = new Font(baseFont, 8, Font.NORMAL, TEXT_MUTED);
            Font fontInvoiceTitle = new Font(baseFont, 15, Font.BOLD, BRAND_BLUE);
            Font fontInvoiceTitleDanger = new Font(baseFont, 15, Font.BOLD, DANGER_RED);
            Font fontInvoiceSub = new Font(baseFont, 8, Font.ITALIC, TEXT_MUTED);
            Font fontBadge = new Font(baseFont, 9, Font.BOLD, Color.WHITE);
            Font fontSectionHeader = new Font(baseFont, 9.5f, Font.BOLD, PRIMARY_COLOR);
            Font fontTableHeader = new Font(baseFont, 8, Font.BOLD, Color.WHITE);
            Font fontTableCell = new Font(baseFont, 8, Font.NORMAL, TEXT_DARK);
            Font fontTableCellBold = new Font(baseFont, 8, Font.BOLD, TEXT_DARK);
            Font fontTableCellMuted = new Font(baseFont, 7.5f, Font.NORMAL, TEXT_MUTED);
            Font fontTotalLabel = new Font(baseFont, 9, Font.BOLD, PRIMARY_COLOR);
            Font fontTotalValue = new Font(baseFont, 11, Font.BOLD, new Color(180, 83, 9));
            Font fontTotalValueDanger = new Font(baseFont, 11, Font.BOLD, DANGER_RED);
            Font fontWords = new Font(baseFont, 8, Font.ITALIC, TEXT_DARK);
            Font fontSignTitle = new Font(baseFont, 9, Font.BOLD, PRIMARY_COLOR);
            Font fontSignSub = new Font(baseFont, 7.5f, Font.ITALIC, TEXT_MUTED);
            Font fontSignatureSeal = new Font(baseFont, 7.8f, Font.BOLD, SUCCESS_GREEN);
            Font fontVoidSeal = new Font(baseFont, 7.8f, Font.BOLD, DANGER_RED);
            Font fontFooter = new Font(baseFont, 7, Font.ITALIC, TEXT_MUTED);

            boolean isCancelled = booking.getStatus() == BookingStatus.CANCELLED;
            boolean isRefunded = booking.getStatus() == BookingStatus.REFUNDED;
            boolean isVoided = isCancelled || isRefunded;

            BigDecimal totalOrderPrice = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
            BigDecimal paidAmount = BookingFinancialUtils.getEffectivePaidAmount(booking, payment);
            BigDecimal refundedAmount = BookingFinancialUtils.getEffectiveRefundedAmount(booking);
            BigDecimal retainedAmount = paidAmount.subtract(refundedAmount).max(BigDecimal.ZERO);

            boolean isDeposit = !isVoided
                    && booking.getStatus() != BookingStatus.PAID
                    && booking.getStatus() != BookingStatus.CONFIRMED
                    && booking.getStatus() != BookingStatus.CHECKED_IN
                    && booking.getStatus() != BookingStatus.COMPLETED
                    && ((booking.getStatus() == BookingStatus.DEPOSITED)
                        || Boolean.TRUE.equals(booking.getIsDeposit())
                        || (booking.getNotes() != null && booking.getNotes().contains("[DAT_COC_30%]"))
                        || (totalOrderPrice.compareTo(BigDecimal.ZERO) > 0
                            && paidAmount.compareTo(BigDecimal.ZERO) > 0
                            && paidAmount.compareTo(totalOrderPrice) < 0));

            BigDecimal remainingAmount = isDeposit ? totalOrderPrice.subtract(paidAmount).max(BigDecimal.ZERO) : BigDecimal.ZERO;
            boolean hasDepositHistory = !isVoided && BookingFinancialUtils.hasDepositHistory(booking, payment, isDeposit);

            BigDecimal depAmount = BigDecimal.ZERO;
            if (hasDepositHistory) {
                if (booking.getDepositAmount() != null
                        && booking.getDepositAmount().compareTo(BigDecimal.ZERO) > 0
                        && booking.getDepositAmount().compareTo(totalOrderPrice) < 0) {
                    depAmount = booking.getDepositAmount();
                } else {
                    depAmount = totalOrderPrice.multiply(new BigDecimal("0.3")).setScale(0, RoundingMode.HALF_UP);
                }
            }
            BigDecimal remAmount = totalOrderPrice.subtract(depAmount).max(BigDecimal.ZERO);

            // 1. TOP HEADER SECTION
            PdfPTable headerTable = new PdfPTable(2);
            headerTable.setWidthPercentage(100);
            headerTable.setWidths(new float[]{60, 40});

            PdfPCell leftCompanyCell = new PdfPCell();
            leftCompanyCell.setBorder(Rectangle.NO_BORDER);
            leftCompanyCell.setPadding(0);
            String brandPrefix = baseFont.charExists('✈') ? "✈ " : "";
            leftCompanyCell.addElement(new Paragraph(brandPrefix + COMPANY_NAME, fontCompanyTitle));
            leftCompanyCell.addElement(new Paragraph("Mã số thuế: " + COMPANY_TAX_CODE + " | Hotline: " + COMPANY_HOTLINE, fontCompanySub));
            leftCompanyCell.addElement(new Paragraph("Địa chỉ: " + COMPANY_ADDRESS, fontCompanySub));
            leftCompanyCell.addElement(new Paragraph("Email: " + COMPANY_EMAIL + " | Web: " + COMPANY_WEBSITE, fontCompanySub));
            headerTable.addCell(leftCompanyCell);

            PdfPCell rightInvoiceCell = new PdfPCell();
            rightInvoiceCell.setBorder(Rectangle.NO_BORDER);
            rightInvoiceCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
            rightInvoiceCell.setPadding(0);

            Paragraph badgePara = new Paragraph();
            badgePara.setAlignment(Element.ALIGN_RIGHT);
            String badgeLabel = isRefunded
                    ? "  HÓA ĐƠN ĐÃ HOÀN TIỀN (REFUNDED)  "
                    : (isCancelled ? "  HÓA ĐƠN ĐÃ HỦY (CANCELLED)  " : "  HÓA ĐƠN ĐIỆN TỬ (E-INVOICE)  ");
            Chunk badgeChunk = new Chunk(badgeLabel, fontBadge);
            badgeChunk.setBackground(isVoided ? DANGER_RED : BRAND_BLUE, 3, 3, 3, 3);
            badgePara.add(badgeChunk);
            rightInvoiceCell.addElement(badgePara);

            String invoiceCode = "HD-" + booking.getBookingCode();
            String issueDateStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
            if (payment != null && payment.getPaymentTime() != null) {
                issueDateStr = payment.getPaymentTime().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
            }

            Paragraph metaPara = new Paragraph();
            metaPara.setAlignment(Element.ALIGN_RIGHT);
            metaPara.setSpacingBefore(8);
            metaPara.add(new Chunk("Mẫu số: 01GTKT0/001  •  Ký hiệu: ST/26E\n", fontCompanySub));
            metaPara.add(new Chunk("Số hóa đơn: ", fontCompanySub));
            metaPara.add(new Chunk(invoiceCode + "\n", fontTableCellBold));
            metaPara.add(new Chunk("Ngày phát hành: " + issueDateStr, fontCompanySub));
            rightInvoiceCell.addElement(metaPara);

            headerTable.addCell(rightInvoiceCell);
            document.add(headerTable);
            document.add(createDividerLine(isVoided ? DANGER_RED : BRAND_BLUE, 2f, 10f, 10f));

            // 2. TIÊU ĐỀ CHÍNH
            Paragraph titlePara = new Paragraph();
            titlePara.setAlignment(Element.ALIGN_CENTER);

            String mainTitleText;
            String subTitleText;
            if (isRefunded) {
                mainTitleText = "HÓA ĐƠN ĐIỆN TỬ — ĐƠN HÀNG ĐÃ HỦY & HOÀN TIỀN";
                subTitleText = "(Chứng từ đối soát trạng thái hủy đơn và hoàn tiền — Không có giá trị sử dụng làm vé khởi hành)";
            } else if (isCancelled) {
                mainTitleText = "HÓA ĐƠN ĐIỆN TỬ — ĐƠN HÀNG ĐÃ HỦY (CANCELLED)";
                subTitleText = "(Chứng từ ghi nhận trạng thái đã hủy đơn — Không có giá trị sử dụng làm vé khởi hành)";
            } else if (isDeposit) {
                mainTitleText = "HÓA ĐƠN ĐIỆN TỬ - THU TIỀN ĐẶT CỌC GIỮ CHỖ (30%)";
                subTitleText = "(Bản thể hiện hóa đơn điện tử thu tiền cọc đợt 1 - Dịch vụ du lịch lữ hành & bảo đảm giữ chỗ)";
            } else {
                mainTitleText = "HÓA ĐƠN GIÁ TRỊ GIA TĂNG (E-INVOICE)";
                subTitleText = hasDepositHistory
                        ? "(Hóa đơn Giá Trị Gia Tăng quyết toán 100% hợp đồng tour — Quyết toán Cọc 30% và Tất toán 70%)"
                        : "(Bản thể hiện của hóa đơn điện tử - Dịch vụ du lịch lữ hành & vé tham quan)";
            }

            titlePara.add(new Paragraph(mainTitleText, isVoided ? fontInvoiceTitleDanger : fontInvoiceTitle));
            titlePara.add(new Paragraph(subTitleText, fontInvoiceSub));
            titlePara.setSpacingAfter(10f);
            document.add(titlePara);

            if (isVoided) {
                PdfPTable cancelBanner = new PdfPTable(1);
                cancelBanner.setWidthPercentage(100);
                cancelBanner.setSpacingAfter(10f);
                PdfPCell cancelCell = new PdfPCell();
                cancelCell.setBorderColor(DANGER_RED);
                cancelCell.setBorderWidth(1.2f);
                cancelCell.setBackgroundColor(DANGER_BG);
                cancelCell.setPadding(8f);
                String cancelTime = booking.getCancelledAt() != null
                        ? booking.getCancelledAt().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
                        : LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
                String reasonText = booking.getCancellationReason() != null && !booking.getCancellationReason().isBlank()
                        ? booking.getCancellationReason()
                        : "Hủy đơn đặt tour theo yêu cầu / chính sách hủy tour";
                cancelCell.addElement(new Paragraph(
                        (isRefunded ? "TRẠNG THÁI CHỨNG TỪ: ĐÃ HỦY & HOÀN TIỀN (REFUNDED)" : "TRẠNG THÁI CHỨNG TỪ: ĐÃ HỦY ĐƠN (CANCELLED)"),
                        fontVoidSeal
                ));
                cancelCell.addElement(new Paragraph("Thời điểm ghi nhận hủy: " + cancelTime + " | Lý do: " + normalizeText(reasonText), fontTableCell));
                cancelBanner.addCell(cancelCell);
                document.add(cancelBanner);
            }

            // 3. THÔNG TIN KHÁCH HÀNG & HÀNH TRÌNH
            PdfPTable customerInfoTable = new PdfPTable(2);
            customerInfoTable.setWidthPercentage(100);
            customerInfoTable.setWidths(new float[]{50, 50});
            customerInfoTable.setSpacingAfter(10f);

            PdfPCell buyerCell = new PdfPCell();
            buyerCell.setBorderColor(BORDER_COLOR);
            buyerCell.setBackgroundColor(HIGHLIGHT_BG);
            buyerCell.setPadding(8);
            buyerCell.addElement(new Paragraph("THÔNG TIN KHÁCH HÀNG / NGƯỜI MUA", fontSectionHeader));

            String buyerName = booking.getContactName() != null ? booking.getContactName()
                    : (booking.getUser() != null ? booking.getUser().getFullName() : "Khách hàng");
            String buyerPhone = booking.getContactPhone() != null ? booking.getContactPhone()
                    : (booking.getUser() != null ? booking.getUser().getPhone() : "Chưa cung cấp");
            String buyerEmail = booking.getContactEmail() != null ? booking.getContactEmail()
                    : (booking.getUser() != null ? booking.getUser().getEmail() : "");

            buyerCell.addElement(createFieldPhrase("Họ và tên: ", buyerName, fontTableCellMuted, fontTableCellBold));
            buyerCell.addElement(createFieldPhrase("Số điện thoại: ", buyerPhone, fontTableCellMuted, fontTableCell));
            buyerCell.addElement(createFieldPhrase("Địa chỉ Email: ", buyerEmail, fontTableCellMuted, fontTableCell));
            buyerCell.addElement(createFieldPhrase("Đơn vị / Ghi chú: ",
                    booking.getNotes() != null && !booking.getNotes().isBlank() ? booking.getNotes() : "Khách hàng cá nhân",
                    fontTableCellMuted, fontTableCell));
            customerInfoTable.addCell(buyerCell);

            PdfPCell tourMetaCell = new PdfPCell();
            tourMetaCell.setBorderColor(BORDER_COLOR);
            tourMetaCell.setBackgroundColor(HIGHLIGHT_BG);
            tourMetaCell.setPadding(8);
            tourMetaCell.addElement(new Paragraph("HÀNH TRÌNH & DỊCH VỤ TOUR", fontSectionHeader));

            String tourTitle = booking.getTour() != null ? booking.getTour().getTitle() : "Tour Du Lịch Smart Travel";
            String tourCode = booking.getTour() != null && booking.getTour().getTourCode() != null ? booking.getTour().getTourCode() : "ST-TOUR";
            String departure = booking.getTour() != null && booking.getTour().getDepartureLocation() != null ? booking.getTour().getDepartureLocation() : "TP. Hồ Chí Minh";
            String startDate = "Theo lịch tiêu chuẩn";
            if (booking.getDepartureDate() != null) {
                startDate = booking.getDepartureDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            } else if (booking.getTourSchedule() != null && booking.getTourSchedule().getStartDate() != null) {
                startDate = booking.getTourSchedule().getStartDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            }

            tourMetaCell.addElement(createFieldPhrase("Mã đơn (Booking): ", booking.getBookingCode(), fontTableCellMuted, fontTableCellBold));
            tourMetaCell.addElement(createFieldPhrase("Tên tour: ", tourTitle + " (" + tourCode + ")", fontTableCellMuted, fontTableCell));
            tourMetaCell.addElement(createFieldPhrase("Khởi hành từ: ", departure, fontTableCellMuted, fontTableCell));
            tourMetaCell.addElement(createFieldPhrase("Ngày khởi hành: ", startDate, fontTableCellMuted, fontTableCellBold));
            customerInfoTable.addCell(tourMetaCell);
            document.add(customerInfoTable);

            // 4. BẢNG CHI TIẾT DỊCH VỤ (LINE ITEMS)
            PdfPTable itemsTable = new PdfPTable(6);
            itemsTable.setWidthPercentage(100);
            itemsTable.setWidths(new float[]{6, 44, 10, 10, 15, 15});
            itemsTable.setSpacingAfter(6f);

            Color tableHeaderBg = isVoided ? DANGER_RED : BRAND_BLUE;
            addTableHeader(itemsTable, "STT", fontTableHeader, Element.ALIGN_CENTER, tableHeaderBg);
            addTableHeader(itemsTable, "Tên dịch vụ / Diễn giải", fontTableHeader, Element.ALIGN_LEFT, tableHeaderBg);
            addTableHeader(itemsTable, "ĐVT", fontTableHeader, Element.ALIGN_CENTER, tableHeaderBg);
            addTableHeader(itemsTable, "Số lượng", fontTableHeader, Element.ALIGN_CENTER, tableHeaderBg);
            addTableHeader(itemsTable, "Đơn giá (VNĐ)", fontTableHeader, Element.ALIGN_RIGHT, tableHeaderBg);
            addTableHeader(itemsTable, "Thành tiền (VNĐ)", fontTableHeader, Element.ALIGN_RIGHT, tableHeaderBg);

            DecimalFormat currencyFormat = getCurrencyFormatter();
            int stt = 1;

            int adults = booking.getNumberOfAdults() != null ? booking.getNumberOfAdults() : 1;
            BigDecimal adultPrice = booking.getAdultPrice() != null ? booking.getAdultPrice() : BigDecimal.ZERO;
            BigDecimal adultTotal = adultPrice.multiply(BigDecimal.valueOf(adults));
            addTableRow(itemsTable, String.valueOf(stt++), Element.ALIGN_CENTER, fontTableCell);
            addTableRow(itemsTable, "Vé tour du lịch trọn gói - Người lớn (" + tourTitle + ")", Element.ALIGN_LEFT, fontTableCell);
            addTableRow(itemsTable, "Khách", Element.ALIGN_CENTER, fontTableCell);
            addTableRow(itemsTable, String.valueOf(adults), Element.ALIGN_CENTER, fontTableCell);
            addTableRow(itemsTable, currencyFormat.format(adultPrice), Element.ALIGN_RIGHT, fontTableCell);
            addTableRow(itemsTable, currencyFormat.format(adultTotal), Element.ALIGN_RIGHT, fontTableCell);

            int children = booking.getNumberOfChildren() != null ? booking.getNumberOfChildren() : 0;
            if (children > 0) {
                BigDecimal childPrice = booking.getChildPrice() != null ? booking.getChildPrice() : BigDecimal.ZERO;
                BigDecimal childTotal = childPrice.multiply(BigDecimal.valueOf(children));
                addTableRow(itemsTable, String.valueOf(stt++), Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, "Vé tour du lịch trọn gói - Trẻ em (Dưới 12 tuổi)", Element.ALIGN_LEFT, fontTableCell);
                addTableRow(itemsTable, "Khách", Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, String.valueOf(children), Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, currencyFormat.format(childPrice), Element.ALIGN_RIGHT, fontTableCell);
                addTableRow(itemsTable, currencyFormat.format(childTotal), Element.ALIGN_RIGHT, fontTableCell);
            }

            if (Boolean.TRUE.equals(booking.getSingleRoomSurcharge())
                    && booking.getSingleRoomSurchargeAmount() != null
                    && booking.getSingleRoomSurchargeAmount().compareTo(BigDecimal.ZERO) > 0) {
                addTableRow(itemsTable, String.valueOf(stt++), Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, "Phụ thu phòng đơn riêng biệt tiêu chuẩn khách sạn", Element.ALIGN_LEFT, fontTableCell);
                addTableRow(itemsTable, "Gói", Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, "1", Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, currencyFormat.format(booking.getSingleRoomSurchargeAmount()), Element.ALIGN_RIGHT, fontTableCell);
                addTableRow(itemsTable, currencyFormat.format(booking.getSingleRoomSurchargeAmount()), Element.ALIGN_RIGHT, fontTableCell);
            }

            // LỖI-07: Bổ sung dòng Phí dịch vụ ủy quyền làm Visa nếu khách chọn
            if (Boolean.TRUE.equals(booking.getVisaOptIn())
                    && booking.getVisaFee() != null
                    && booking.getVisaFee().compareTo(BigDecimal.ZERO) > 0) {
                int totalGuests = Math.max(1, adults + children);
                BigDecimal unitVisaFee = booking.getVisaFee().divide(BigDecimal.valueOf(totalGuests), 0, RoundingMode.HALF_UP);
                addTableRow(itemsTable, String.valueOf(stt++), Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, "Phí dịch vụ ủy quyền làm hồ sơ Visa (Không gồm lệ phí Lãnh sự)", Element.ALIGN_LEFT, fontTableCell);
                addTableRow(itemsTable, "Khách", Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, String.valueOf(totalGuests), Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, currencyFormat.format(unitVisaFee), Element.ALIGN_RIGHT, fontTableCell);
                addTableRow(itemsTable, currencyFormat.format(booking.getVisaFee()), Element.ALIGN_RIGHT, fontTableCell);
            }

            if (booking.getDiscountAmount() != null && booking.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
                String voucherLabel = "Chiết khấu khuyến mại (Mã ưu đãi: " + (booking.getVoucherCode() != null ? booking.getVoucherCode() : "VOUCHER") + ")";
                addTableRow(itemsTable, String.valueOf(stt++), Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, voucherLabel, Element.ALIGN_LEFT, fontTableCell);
                addTableRow(itemsTable, "Mã", Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, "1", Element.ALIGN_CENTER, fontTableCell);
                addTableRow(itemsTable, "-" + currencyFormat.format(booking.getDiscountAmount()), Element.ALIGN_RIGHT, fontTableCell);
                addTableRow(itemsTable, "-" + currencyFormat.format(booking.getDiscountAmount()), Element.ALIGN_RIGHT, fontTableCell);
            }

            document.add(itemsTable);

            // 5. BẢNG TỔNG KẾT TÀI CHÍNH & TIỀN VIẾT BẰNG CHỮ
            PdfPTable summaryTable = new PdfPTable(2);
            summaryTable.setWidthPercentage(100);
            summaryTable.setWidths(new float[]{50, 50});
            summaryTable.setSpacingAfter(8f);

            PdfPCell paymentInfoCell = new PdfPCell();
            paymentInfoCell.setBorderColor(BORDER_COLOR);
            paymentInfoCell.setBackgroundColor(HIGHLIGHT_BG);
            paymentInfoCell.setPadding(8);

            String headerLabel = isVoided
                    ? "CHI TIẾT TRẠNG THÁI HỦY & ĐỐI SOÁT"
                    : (isDeposit ? "CHI TIẾT THANH TOÁN CỌC (ĐỢT 1)" : "CHI TIẾT THANH TOÁN");
            paymentInfoCell.addElement(new Paragraph(headerLabel, fontSectionHeader));

            String payMethodStr = payment != null && payment.getPaymentMethod() != null ? payment.getPaymentMethod().name() : "Chuyển khoản / Trực tuyến";
            String txnId = payment != null && payment.getTransactionId() != null ? payment.getTransactionId() : "TXN-" + booking.getBookingCode();

            String payStatusStr;
            if (isRefunded) {
                payStatusStr = "ĐÃ HỦY & HOÀN TIỀN (REFUNDED)";
            } else if (isCancelled) {
                payStatusStr = "ĐÃ HỦY ĐƠN (CANCELLED)";
            } else if (isDeposit) {
                payStatusStr = "ĐÃ ĐẶT CỌC 30% (DEPOSITED) ✔";
            } else if ((payment != null && payment.getPaymentStatus() == PaymentStatus.PAID)
                    || booking.getStatus() == BookingStatus.PAID
                    || booking.getStatus() == BookingStatus.CONFIRMED
                    || booking.getStatus() == BookingStatus.CHECKED_IN
                    || booking.getStatus() == BookingStatus.COMPLETED) {
                payStatusStr = "ĐÃ THANH TOÁN ĐỦ 100% (PAID) ✔";
            } else {
                payStatusStr = "ĐANG CHỜ THANH TOÁN (PENDING)";
            }

            paymentInfoCell.addElement(createFieldPhrase("Phương thức: ", payMethodStr, fontTableCellMuted, fontTableCellBold));
            paymentInfoCell.addElement(createFieldPhrase("Mã giao dịch: ", txnId, fontTableCellMuted, fontTableCell));
            paymentInfoCell.addElement(createFieldPhrase("Trạng thái: ", payStatusStr, fontTableCellMuted, isVoided ? fontVoidSeal : fontTableCellBold));

            if (Boolean.TRUE.equals(booking.getVisaOptIn())
                    && booking.getConsularFee() != null
                    && booking.getConsularFee().compareTo(BigDecimal.ZERO) > 0) {
                paymentInfoCell.addElement(createFieldPhrase("Lệ phí Lãnh sự tham khảo: ",
                        currencyFormat.format(booking.getConsularFee()) + " đ (tách riêng, thu hộ theo ĐSQ)",
                        fontTableCellMuted, fontTableCell));
            }

            if (isDeposit) {
                paymentInfoCell.addElement(createFieldPhrase("Hạn tất toán 70% còn lại: ",
                        "Trước ngày khởi hành 03 - 07 ngày (hoặc theo hạn Visa)", fontTableCellMuted, fontTableCellBold));
            } else if (hasDepositHistory) {
                paymentInfoCell.addElement(createFieldPhrase("Lịch sử thu tiền: ",
                        "Đã thu đủ 2 đợt (Cọc 30% + Tất toán 70%)", fontTableCellMuted, fontTableCellBold));
                paymentInfoCell.addElement(createFieldPhrase("Công nợ còn lại: ",
                        "0 VNĐ (ĐÃ TẤT TOÁN HOÀN TẤT)", fontTableCellMuted, fontSignatureSeal));
            }

            paymentInfoCell.addElement(createFieldPhrase("Thuế suất GTGT: ",
                    "Đã bao gồm trong giá vé dịch vụ tour trọn gói", fontTableCellMuted, fontTableCellMuted));
            summaryTable.addCell(paymentInfoCell);

            PdfPCell totalsCell = new PdfPCell();
            totalsCell.setBorderColor(isVoided ? DANGER_RED : BORDER_COLOR);
            totalsCell.setPadding(8);

            if (isVoided) {
                totalsCell.addElement(new Paragraph("ĐỐI SOÁT TÀI CHÍNH ĐƠN HỦY", fontTotalLabel));
                Paragraph voidValPara = new Paragraph(currencyFormat.format(retainedAmount) + " VNĐ", fontTotalValueDanger);
                voidValPara.setSpacingBefore(2);
                voidValPara.setSpacingAfter(4);
                totalsCell.addElement(voidValPara);

                Paragraph voidBreakdown = new Paragraph();
                voidBreakdown.add(new Chunk("Tổng giá trị đơn ban đầu: ", fontTableCellMuted));
                voidBreakdown.add(new Chunk(currencyFormat.format(totalOrderPrice) + " đ\n", fontTableCellBold));
                voidBreakdown.add(new Chunk("Số tiền khách đã thanh toán: ", fontTableCellMuted));
                voidBreakdown.add(new Chunk(currencyFormat.format(paidAmount) + " đ\n", fontTableCellBold));
                voidBreakdown.add(new Chunk("Số tiền đã hoàn trả khách: ", fontTableCellMuted));
                voidBreakdown.add(new Chunk(currencyFormat.format(refundedAmount) + " đ\n", fontSignatureSeal));
                voidBreakdown.add(new Chunk("Phí hủy / Tiền cọc giữ lại: ", fontTableCellMuted));
                voidBreakdown.add(new Chunk(currencyFormat.format(retainedAmount) + " đ", fontVoidSeal));
                totalsCell.addElement(voidBreakdown);
            } else if (isDeposit) {
                totalsCell.addElement(new Paragraph("TIỀN CỌC THỰC THU (30%)", fontTotalLabel));
                Paragraph depositValPara = new Paragraph(currencyFormat.format(paidAmount) + " VNĐ", fontTotalValue);
                depositValPara.setSpacingBefore(2);
                depositValPara.setSpacingAfter(4);
                totalsCell.addElement(depositValPara);

                Paragraph breakdownPara = new Paragraph();
                breakdownPara.add(new Chunk("Tổng đơn hàng: ", fontTableCellMuted));
                breakdownPara.add(new Chunk(currencyFormat.format(totalOrderPrice) + " đ\n", fontTableCellBold));
                breakdownPara.add(new Chunk("Còn lại cần trả: ", fontTableCellMuted));
                breakdownPara.add(new Chunk(currencyFormat.format(remainingAmount) + " đ", fontTableCellBold));
                totalsCell.addElement(breakdownPara);
            } else {
                totalsCell.addElement(new Paragraph("TỔNG TIỀN THANH TOÁN (100%)", fontTotalLabel));
                Paragraph totalValPara = new Paragraph(currencyFormat.format(totalOrderPrice) + " VNĐ", fontTotalValue);
                totalValPara.setSpacingBefore(2);
                totalValPara.setSpacingAfter(4);
                totalsCell.addElement(totalValPara);

                if (hasDepositHistory) {
                    PdfPTable reconTable = new PdfPTable(2);
                    reconTable.setWidthPercentage(100);
                    reconTable.setWidths(new float[]{62, 38});
                    reconTable.setSpacingBefore(2f);

                    PdfPCell h1 = new PdfPCell(new Phrase("ĐỐI SOÁT LỊCH SỬ THU TIỀN 2 ĐỢT", fontTableCellBold));
                    h1.setColspan(2);
                    h1.setBorder(Rectangle.NO_BORDER);
                    h1.setPaddingBottom(3f);
                    reconTable.addCell(h1);

                    addReconRow(reconTable, "• Tổng giá trị tour trọn gói:", currencyFormat.format(totalOrderPrice) + " đ", fontTableCell, fontTableCellBold, false);
                    addReconRow(reconTable, "• Đã thu cọc đợt 1 (30%):", currencyFormat.format(depAmount) + " đ", fontTableCell, fontTableCellBold, false);
                    addReconRow(reconTable, "• Thu tất toán đợt 2 (70%):", currencyFormat.format(remAmount) + " đ", fontTableCell, fontTableCellBold, false);
                    addReconRow(reconTable, "• Số tiền còn lại:", "0 đ (Đã tất toán 100% ✔)", fontTableCellBold, fontSignatureSeal, true);

                    totalsCell.addElement(reconTable);
                } else {
                    totalsCell.addElement(new Paragraph("Đã thanh toán đủ 100% (Thanh toán 1 lần)", fontTableCellMuted));
                }
            }

            summaryTable.addCell(totalsCell);
            document.add(summaryTable);

            // Số tiền viết bằng chữ
            BigDecimal wordsAmount = isVoided ? retainedAmount : (isDeposit ? paidAmount : totalOrderPrice);
            Paragraph wordsPara = new Paragraph();
            wordsPara.setSpacingBefore(2);
            wordsPara.setSpacingAfter(10);
            String wordsLabel = isVoided
                    ? "Số tiền giữ lại sau đối soát hủy/hoàn bằng chữ: "
                    : (isDeposit ? "Số tiền cọc thực thu bằng chữ: " : "Số tiền viết bằng chữ: ");
            wordsPara.add(new Chunk(wordsLabel, fontTableCellBold));
            wordsPara.add(new Chunk(VietnameseNumberToWords.convertToWords(wordsAmount), fontWords));
            if (isDeposit) {
                wordsPara.add(new Chunk(" (Tiền đặt cọc giữ chỗ 30% đợt 1)", fontTableCellMuted));
            }
            document.add(wordsPara);

            // 6. KHUNG CHỮ KÝ ĐIỆN TỬ
            PdfPTable signTable = new PdfPTable(2);
            signTable.setWidthPercentage(100);
            signTable.setWidths(new float[]{50, 50});
            signTable.setSpacingBefore(12f);
            signTable.setSpacingAfter(14f);

            PdfPCell buyerSignCell = new PdfPCell();
            buyerSignCell.setBorder(Rectangle.NO_BORDER);
            buyerSignCell.setHorizontalAlignment(Element.ALIGN_CENTER);
            Paragraph b1 = new Paragraph("NGƯỜI MUA HÀNG (BUYER)", fontSignTitle);
            b1.setAlignment(Element.ALIGN_CENTER);
            Paragraph b2 = new Paragraph("(Ký, ghi rõ họ tên hoặc xác nhận qua OTP/Cổng TT)", fontSignSub);
            b2.setAlignment(Element.ALIGN_CENTER);
            Paragraph b3 = new Paragraph("\n\nĐã xác thực giao dịch trực tuyến\n" + normalizeText(buyerName), fontTableCellBold);
            b3.setAlignment(Element.ALIGN_CENTER);
            buyerSignCell.addElement(b1);
            buyerSignCell.addElement(b2);
            buyerSignCell.addElement(b3);
            signTable.addCell(buyerSignCell);

            PdfPCell sellerSignCell = new PdfPCell();
            sellerSignCell.setBorder(Rectangle.NO_BORDER);
            sellerSignCell.setHorizontalAlignment(Element.ALIGN_CENTER);
            Paragraph s1 = new Paragraph("NGƯỜI BÁN HÀNG (SELLER)", fontSignTitle);
            s1.setAlignment(Element.ALIGN_CENTER);
            Paragraph s2 = new Paragraph("(Ký điện tử bởi Doanh nghiệp)", fontSignSub);
            s2.setAlignment(Element.ALIGN_CENTER);

            PdfPTable sealBox = new PdfPTable(1);
            sealBox.setWidthPercentage(90);
            sealBox.setSpacingBefore(8f);
            PdfPCell sealCell = new PdfPCell();
            sealCell.setBorderColor(isVoided ? DANGER_RED : SUCCESS_GREEN);
            sealCell.setBorderWidth(1.2f);
            sealCell.setBackgroundColor(isVoided ? DANGER_BG : new Color(236, 253, 245));
            sealCell.setPadding(6);
            sealCell.setHorizontalAlignment(Element.ALIGN_CENTER);

            Paragraph sealP1 = new Paragraph(
                    isVoided
                            ? (isRefunded ? "✖ ĐÃ HỦY & HOÀN TIỀN (REFUNDED)" : "✖ HÓA ĐƠN ĐÃ HỦY (CANCELLED)")
                            : ("✔ SIGNED BY: " + BookingFinancialUtils.COMPANY_SEAL_NAME),
                    isVoided ? fontVoidSeal : fontSignatureSeal
            );
            sealP1.setAlignment(Element.ALIGN_CENTER);
            Paragraph sealP2 = new Paragraph("Mã số thuế: " + COMPANY_TAX_CODE + "\nThời gian ký: " + issueDateStr, fontTableCellMuted);
            sealP2.setAlignment(Element.ALIGN_CENTER);
            sealCell.addElement(sealP1);
            sealCell.addElement(sealP2);
            sealBox.addCell(sealCell);

            sellerSignCell.addElement(s1);
            sellerSignCell.addElement(s2);
            sellerSignCell.addElement(sealBox);
            signTable.addCell(sellerSignCell);
            document.add(signTable);

            // 7. FOOTER PHÁP LÝ
            document.add(createDividerLine(BORDER_COLOR, 1f, 8f, 6f));
            Paragraph footerPara = new Paragraph();
            footerPara.setAlignment(Element.ALIGN_CENTER);
            footerPara.add(new Chunk(COMPANY_NAME + " — Hóa đơn điện tử khởi tạo theo Nghị định 123/2020/NĐ-CP và Thông tư 78/2021/TT-BTC.\n", fontFooter));
            footerPara.add(new Chunk("Tra cứu và đối soát tính xác thực của hóa đơn tại: " + COMPANY_WEBSITE + "/tra-cuu-hoa-don với Mã đơn: " + booking.getBookingCode(), fontFooter));
            document.add(footerPara);

            // Đóng dấu watermark chéo ĐÃ HỦY / ĐÃ HOÀN TIỀN lên toàn trang PDF
            if (isVoided) {
                stampCancelledWatermark(writer, baseFont, isRefunded ? "ĐÃ HOÀN TIỀN / REFUNDED" : "ĐÃ HỦY / CANCELLED");
            }

            document.close();
            return baos.toByteArray();
        } catch (Exception e) {
            log.error("Lỗi khi kết xuất hóa đơn điện tử PDF cho đơn hàng {}: {}", booking.getBookingCode(), e.getMessage(), e);
            throw new RuntimeException("Không thể tạo file PDF hóa đơn: " + e.getMessage(), e);
        }
    }

    private void stampCancelledWatermark(PdfWriter writer, BaseFont baseFont, String text) {
        PdfContentByte canvas = writer.getDirectContent();
        canvas.saveState();
        PdfGState gState = new PdfGState();
        gState.setFillOpacity(0.16f);
        canvas.setGState(gState);
        canvas.setColorFill(DANGER_RED);
        canvas.beginText();
        canvas.setFontAndSize(baseFont, 46);
        canvas.showTextAligned(
                Element.ALIGN_CENTER,
                text,
                PageSize.A4.getWidth() / 2f,
                PageSize.A4.getHeight() / 2f,
                38f
        );
        canvas.endText();
        canvas.restoreState();
    }

    private void addReconRow(PdfPTable table, String label, String value, Font labelFont, Font valFont, boolean topBorder) {
        PdfPCell lCell = new PdfPCell(new Phrase(label, labelFont));
        lCell.setBorder(topBorder ? Rectangle.TOP : Rectangle.NO_BORDER);
        if (topBorder) lCell.setBorderColor(BORDER_COLOR);

        PdfPCell vCell = new PdfPCell(new Phrase(value, valFont));
        vCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
        vCell.setBorder(topBorder ? Rectangle.TOP : Rectangle.NO_BORDER);
        if (topBorder) vCell.setBorderColor(BORDER_COLOR);

        table.addCell(lCell);
        table.addCell(vCell);
    }

    BaseFont resolveUnicodeBaseFont() {
        // 1. Ưu tiên tuyệt đối font Unicode đóng gói sẵn trong JAR (chạy ổn định trên mọi OS/Docker Alpine/Render)
        try {
            byte[] fontBytes = getBundledFontBytes();
            if (fontBytes != null && fontBytes.length > 0) {
                return BaseFont.createFont(
                        "DejaVuSans.ttf",
                        BaseFont.IDENTITY_H,
                        BaseFont.EMBEDDED,
                        true,
                        fontBytes,
                        null
                );
            }
        } catch (Exception e) {
            log.warn("Không thể nạp font Unicode đóng gói sẵn ({}): {}", BUNDLED_FONT_RESOURCE, e.getMessage());
        }

        // 2. Fallback sang font hệ thống (Windows / Linux / Alpine)
        String[] fontCandidates = {
                "/usr/share/fonts/dejavu/DejaVuSans.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                "/usr/share/fonts/ttf-dejavu/DejaVuSans.ttf",
                "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
                "C:/Windows/Fonts/DejaVuSans.ttf",
                "C:/Windows/Fonts/arial.ttf",
                "C:/Windows/Fonts/times.ttf",
                "C:/Windows/Fonts/tahoma.ttf",
                "C:/Windows/Fonts/calibri.ttf",
                "C:/Windows/Fonts/segoeui.ttf"
        };

        for (String path : fontCandidates) {
            File fontFile = new File(path);
            if (fontFile.exists() && fontFile.canRead()) {
                try {
                    return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
                } catch (Exception e) {
                    log.warn("Không thể tải font từ {}: {}", path, e.getMessage());
                }
            }
        }

        log.error("Không tìm thấy bất kỳ font Unicode TTF nào — fallback sang Helvetica WinAnsi (tiếng Việt sẽ bị mất dấu)!");
        try {
            return BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
        } catch (Exception e) {
            throw new RuntimeException("Không thể tạo BaseFont mặc định", e);
        }
    }

    private byte[] getBundledFontBytes() {
        if (cachedBundledFontBytes != null) {
            return cachedBundledFontBytes;
        }
        ClassPathResource resource = new ClassPathResource(BUNDLED_FONT_RESOURCE);
        if (!resource.exists()) {
            return null;
        }
        try (InputStream is = resource.getInputStream()) {
            byte[] bytes = is.readAllBytes();
            cachedBundledFontBytes = bytes;
            return bytes;
        } catch (Exception e) {
            log.warn("Lỗi đọc resource font {}: {}", BUNDLED_FONT_RESOURCE, e.getMessage());
            return null;
        }
    }

    private String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return Normalizer.isNormalized(text, Normalizer.Form.NFC)
                ? text
                : Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    private Paragraph createDividerLine(Color color, float thickness, float before, float after) {
        Paragraph p = new Paragraph();
        p.setSpacingBefore(before);
        p.setSpacingAfter(after);
        Chunk c = new Chunk(new com.lowagie.text.pdf.draw.LineSeparator(thickness, 100, color, Element.ALIGN_CENTER, -1));
        p.add(c);
        return p;
    }

    private Phrase createFieldPhrase(String label, String value, Font labelFont, Font valFont) {
        Phrase phrase = new Phrase();
        phrase.add(new Chunk(normalizeText(label), labelFont));
        phrase.add(new Chunk(normalizeText(value), valFont));
        return phrase;
    }

    private void addTableHeader(PdfPTable table, String text, Font font, int alignment, Color bgColor) {
        PdfPCell cell = new PdfPCell(new Phrase(normalizeText(text), font));
        cell.setBackgroundColor(bgColor);
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(6f);
        cell.setBorderColor(BORDER_COLOR);
        table.addCell(cell);
    }

    private void addTableRow(PdfPTable table, String text, int alignment, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(normalizeText(text), font));
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setPadding(5f);
        cell.setBorderColor(BORDER_COLOR);
        table.addCell(cell);
    }

    private DecimalFormat getCurrencyFormatter() {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(new Locale("vi", "VN"));
        symbols.setGroupingSeparator('.');
        return new DecimalFormat("#,###", symbols);
    }
}
