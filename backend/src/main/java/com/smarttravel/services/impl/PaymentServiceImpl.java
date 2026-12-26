package com.smarttravel.services.impl;



import com.smarttravel.config.VNPayConfig;



import com.smarttravel.dto.request.PaymentRequest;



import com.smarttravel.dto.response.PaymentResponse;



import com.smarttravel.entities.Booking;
import com.smarttravel.entities.Payment;
import com.smarttravel.entities.User;
import com.smarttravel.entities.VisaApplication;
import com.smarttravel.entities.VisaStatusLog;
import com.smarttravel.enums.BookingStatus;
import com.smarttravel.enums.PaymentMethod;
import com.smarttravel.enums.PaymentStatus;
import com.smarttravel.enums.RoleEnum;
import com.smarttravel.enums.VisaApplicationStatus;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ForbiddenException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.BookingRepository;
import com.smarttravel.repositories.PaymentRepository;
import com.smarttravel.repositories.UserRepository;
import com.smarttravel.repositories.VisaApplicationRepository;
import com.smarttravel.repositories.VisaStatusLogRepository;



import com.smarttravel.services.PaymentService;



import lombok.RequiredArgsConstructor;



import lombok.extern.slf4j.Slf4j;



import org.springframework.stereotype.Service;



import org.springframework.transaction.annotation.Transactional;



import java.net.URLEncoder;



import java.nio.charset.StandardCharsets;



import java.text.SimpleDateFormat;



import java.math.BigDecimal;



import java.time.LocalDateTime;



import java.util.*;



@Slf4j



@Service



@RequiredArgsConstructor



public class PaymentServiceImpl implements PaymentService {



    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final VisaApplicationRepository visaApplicationRepository;
    private final VisaStatusLogRepository visaStatusLogRepository;
    private final VNPayConfig vnPayConfig;
    private final com.smarttravel.services.EmailService emailService;
    private final com.smarttravel.services.InvoicePdfService invoicePdfService;

    @org.springframework.beans.factory.annotation.Value("${app.sepay.api-token:}")
    private String sepayApiToken;

    @org.springframework.beans.factory.annotation.Value("${app.sepay.webhook-secret:}")
    private String sepayWebhookSecret;

    @org.springframework.beans.factory.annotation.Value("${app.payment.sandbox-enabled:true}")
    private boolean sandboxEnabled;

    private static volatile long lastSepayPollTime = 0L;
    private static final java.net.http.HttpClient SEPAY_HTTP_CLIENT = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(4))
            .build();
    private static final com.fasterxml.jackson.databind.ObjectMapper OBJECT_MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();



    @Override



    @Transactional



    public PaymentResponse createVNPayPayment(PaymentRequest request, String userEmail) {



        Booking booking = bookingRepository.findById(request.getBookingId())



                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", request.getBookingId()));



        if (!booking.getUser().getEmail().equals(userEmail)) {
            throw new BadRequestException("Bạn không có quyền thanh toán cho đơn hàng này");
        }
        if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REFUNDED) {
            throw new BadRequestException("Đơn hàng đã bị hủy hoặc đã hoàn tiền, không thể thanh toán.");
        }

        // P0-03: Nếu đơn đã cọc 30% (DEPOSITED) thì tạo link thu 70% remainingAmount, KHÔNG thu lại 30% depositAmount
        boolean isPayingRemaining = booking.getStatus() == BookingStatus.DEPOSITED;
        boolean isDeposit = !isPayingRemaining && (Boolean.TRUE.equals(booking.getIsDeposit())
                || (booking.getNotes() != null && booking.getNotes().contains("DAT_COC_30")));

        BigDecimal totalAmount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
        BigDecimal actualPayAmount;
        if (isPayingRemaining) {
            BigDecimal rem = booking.getRemainingAmount();
            if (rem == null || rem.compareTo(BigDecimal.ZERO) <= 0) {
                BigDecimal dep = booking.getDepositAmount() != null && booking.getDepositAmount().compareTo(BigDecimal.ZERO) > 0
                        ? booking.getDepositAmount()
                        : totalAmount.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP);
                rem = totalAmount.subtract(dep).max(BigDecimal.ZERO);
            }
            actualPayAmount = rem;
        } else if (isDeposit) {
            actualPayAmount = booking.getDepositAmount() != null && booking.getDepositAmount().compareTo(BigDecimal.ZERO) > 0
                    ? booking.getDepositAmount()
                    : totalAmount.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP);
        } else {
            actualPayAmount = totalAmount;
        }

        long amountInVND = actualPayAmount.longValue() * 100;
        Map<String, String> vnp_Params = new HashMap<>();
        vnp_Params.put("vnp_Version", "2.1.0");
        vnp_Params.put("vnp_Command", "pay");
        vnp_Params.put("vnp_TmnCode", vnPayConfig.getVnp_TmnCode());
        vnp_Params.put("vnp_Amount", String.valueOf(amountInVND));
        vnp_Params.put("vnp_CurrCode", "VND");
        vnp_Params.put("vnp_TxnRef", booking.getBookingCode());
        vnp_Params.put("vnp_OrderInfo", (isPayingRemaining
                ? "Tat toan 70% con lai don hang: "
                : (isDeposit ? "Dat coc 30% don hang: " : "Thanh toan don hang: ")) + booking.getBookingCode());



        vnp_Params.put("vnp_OrderType", "other");



        vnp_Params.put("vnp_Locale", "vn");



        vnp_Params.put("vnp_ReturnUrl", vnPayConfig.getVnp_ReturnUrl());



        vnp_Params.put("vnp_IpAddr", "127.0.0.1");



        Calendar cld = Calendar.getInstance(TimeZone.getTimeZone("Etc/GMT+7"));



        SimpleDateFormat formatter = new SimpleDateFormat("yyyyMMddHHmmss");



        String vnp_CreateDate = formatter.format(cld.getTime());



        vnp_Params.put("vnp_CreateDate", vnp_CreateDate);



        cld.add(Calendar.MINUTE, 15);



        String vnp_ExpireDate = formatter.format(cld.getTime());



        vnp_Params.put("vnp_ExpireDate", vnp_ExpireDate);



        List<String> fieldNames = new ArrayList<>(vnp_Params.keySet());



        Collections.sort(fieldNames);



        StringBuilder hashData = new StringBuilder();



        StringBuilder query = new StringBuilder();



        Iterator<String> itr = fieldNames.iterator();



        while (itr.hasNext()) {



            String fieldName = itr.next();



            String fieldValue = vnp_Params.get(fieldName);



            if ((fieldValue != null) && (fieldValue.length() > 0)) {



                hashData.append(fieldName).append('=').append(URLEncoder.encode(fieldValue, StandardCharsets.US_ASCII));



                query.append(URLEncoder.encode(fieldName, StandardCharsets.US_ASCII)).append('=').append(URLEncoder.encode(fieldValue, StandardCharsets.US_ASCII));



                if (itr.hasNext()) {



                    query.append('&');



                    hashData.append('&');



                }



            }



        }



        String queryUrl = query.toString();



        String vnp_SecureHash = VNPayConfig.hmacSHA512(vnPayConfig.getVnp_HashSecret(), hashData.toString());



        queryUrl += "&vnp_SecureHash=" + vnp_SecureHash;



        String paymentUrl = vnPayConfig.getVnp_Url() + "?" + queryUrl;



        Payment payment = paymentRepository.findByBookingId(booking.getId())



                .orElse(Payment.builder()



                        .booking(booking)



                        .amount(actualPayAmount)



                        .paymentMethod(request.getPaymentMethod())



                        .paymentStatus(PaymentStatus.UNPAID)



                        .build());



        payment.setAmount(actualPayAmount);



        paymentRepository.save(payment);



        return PaymentResponse.builder()



                .bookingId(booking.getId())



                .bookingCode(booking.getBookingCode())



                .amount(actualPayAmount)



                .paymentMethod(request.getPaymentMethod())



                .paymentStatus(PaymentStatus.UNPAID)



                .paymentUrl(paymentUrl)



                .build();



    }



    @Override



    @Transactional



    public PaymentResponse processVNPayCallback(Map<String, String> queryParams) {
        // P0-04: Xác minh chữ ký HMAC-SHA512 VNPay nếu có chữ ký hoặc đang dùng TmnCode thật
        String receivedHash = queryParams.get("vnp_SecureHash");
        boolean isLiveTmn = vnPayConfig.getVnp_TmnCode() != null && !"DEMO1234".equalsIgnoreCase(vnPayConfig.getVnp_TmnCode());
        if ((receivedHash != null && !receivedHash.isBlank()) || isLiveTmn) {
            if (receivedHash == null || receivedHash.isBlank()) {
                throw new BadRequestException("Thiếu chữ ký xác thực vnp_SecureHash từ VNPay.");
            }
            Map<String, String> fieldsToSign = new HashMap<>(queryParams);
            fieldsToSign.remove("vnp_SecureHash");
            fieldsToSign.remove("vnp_SecureHashType");
            String expectedHash = VNPayConfig.hashAllFields(fieldsToSign, vnPayConfig.getVnp_HashSecret());
            if (!receivedHash.equalsIgnoreCase(expectedHash)) {
                throw new BadRequestException("Chữ ký giao dịch VNPay không hợp lệ (sai vnp_SecureHash).");
            }
        }

        String vnp_ResponseCode = queryParams.get("vnp_ResponseCode");
        String vnp_TxnRef = queryParams.get("vnp_TxnRef");
        String vnp_TransactionNo = queryParams.get("vnp_TransactionNo");

        Booking booking = findBookingFlexible(vnp_TxnRef)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "bookingCode", vnp_TxnRef));

        if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REFUNDED) {
            throw new BadRequestException("Đơn hàng " + booking.getBookingCode() + " đã bị hủy hoặc hoàn tiền.");
        }

        Payment payment = paymentRepository.findByBookingId(booking.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Payment", "bookingId", booking.getId()));

        if ("00".equals(vnp_ResponseCode)) {
            BigDecimal totalAmount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
            boolean isCurrentlyDeposited = booking.getStatus() == BookingStatus.DEPOSITED;

            Payment savedPayment;
            if (isCurrentlyDeposited) {
                // ĐỢT 2: TẤT TOÁN 70% CÒN LẠI VÀ QUYẾT TOÁN HỢP ĐỒNG 100%
                booking.setStatus(BookingStatus.PAID);
                booking.setIsDeposit(false);
                booking.setRemainingAmount(BigDecimal.ZERO);
                booking.setPaidAmount(totalAmount);
                if (booking.getDepositAmount() == null || booking.getDepositAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    booking.setDepositAmount(totalAmount.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP));
                }
                String oldNotes = booking.getNotes() != null ? booking.getNotes() : "";
                if (!oldNotes.contains("TAT_TOAN_70%")) {
                    booking.setNotes((oldNotes + " [DAT_COC_30%] [TAT_TOAN_70%]").trim());
                }
                bookingRepository.save(booking);

                payment.setAmount(totalAmount);
                payment.setPaymentStatus(PaymentStatus.PAID);
                payment.setTransactionId(vnp_TransactionNo != null ? vnp_TransactionNo : "VNPAY-REMAIN-" + System.currentTimeMillis());
                payment.setPaymentTime(LocalDateTime.now());
                savedPayment = paymentRepository.save(payment);

                REMAINING_PAID_CODES_CACHE.put(vnp_TxnRef, System.currentTimeMillis());
                if (vnp_TxnRef.contains("-")) {
                    REMAINING_PAID_CODES_CACHE.put(vnp_TxnRef.replace("-", ""), System.currentTimeMillis());
                } else if (vnp_TxnRef.startsWith("BK")) {
                    REMAINING_PAID_CODES_CACHE.put("BK-" + vnp_TxnRef.substring(2), System.currentTimeMillis());
                }
                log.info("VNPay callback: Đơn hàng {} đã tất toán 70% thành công.", vnp_TxnRef);
                triggerPostPaymentNotificationAndInvoice(booking, savedPayment);
            } else {
                // ĐỢT 1: THANH TOÁN LẦN ĐẦU (CỌC 30% HOẶC FULL 100%)
                boolean isDepositChoice = Boolean.TRUE.equals(booking.getIsDeposit())
                        || (booking.getNotes() != null && booking.getNotes().contains("DAT_COC_30"));
                BigDecimal actualPayAmount = isDepositChoice
                        ? (booking.getDepositAmount() != null && booking.getDepositAmount().compareTo(BigDecimal.ZERO) > 0
                                ? booking.getDepositAmount()
                                : totalAmount.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP))
                        : totalAmount;
                BookingStatus targetStatus = isDepositChoice ? BookingStatus.DEPOSITED : BookingStatus.PAID;
                boolean isAlreadyPaid = (booking.getStatus() == BookingStatus.PAID) || (payment.getPaymentStatus() == PaymentStatus.PAID);

                if (isDepositChoice) {
                    if (booking.getDepositAmount() == null || booking.getDepositAmount().compareTo(BigDecimal.ZERO) <= 0) {
                        booking.setDepositAmount(actualPayAmount);
                    }
                    if (booking.getRemainingAmount() == null || booking.getRemainingAmount().compareTo(BigDecimal.ZERO) <= 0) {
                        booking.setRemainingAmount(totalAmount.subtract(actualPayAmount));
                    }
                    booking.setPaidAmount(actualPayAmount);
                } else {
                    booking.setRemainingAmount(BigDecimal.ZERO);
                    booking.setPaidAmount(totalAmount);
                }

                booking.setStatus(targetStatus);
                bookingRepository.save(booking);

                payment.setAmount(actualPayAmount);
                payment.setPaymentStatus(PaymentStatus.PAID);
                payment.setTransactionId(vnp_TransactionNo);
                if (payment.getPaymentTime() == null) {
                    payment.setPaymentTime(LocalDateTime.now());
                }
                savedPayment = paymentRepository.save(payment);

                PAID_CODES_CACHE.put(vnp_TxnRef, System.currentTimeMillis());
                if (!isAlreadyPaid) {
                    triggerPostPaymentNotificationAndInvoice(booking, savedPayment);
                } else {
                    log.info("VNPay callback: Đơn hàng {} đã được xử lý thanh toán trước đó. Bỏ qua gửi email trùng lặp.", vnp_TxnRef);
                }
            }



            return PaymentResponse.builder()



                    .id(savedPayment.getId())



                    .bookingId(booking.getId())



                    .bookingCode(booking.getBookingCode())



                    .transactionId(vnp_TransactionNo)



                    .amount(savedPayment.getAmount())



                    .paymentMethod(savedPayment.getPaymentMethod())



                    .paymentStatus(savedPayment.getPaymentStatus())



                    .paymentTime(savedPayment.getPaymentTime())



                    .build();



        } else {



            payment.setPaymentStatus(PaymentStatus.FAILED);



            Payment savedPayment = paymentRepository.save(payment);



            return PaymentResponse.builder()



                    .id(savedPayment.getId())



                    .bookingId(booking.getId())



                    .bookingCode(booking.getBookingCode())



                    .transactionId(vnp_TransactionNo)



                    .amount(savedPayment.getAmount())



                    .paymentMethod(savedPayment.getPaymentMethod())



                    .paymentStatus(savedPayment.getPaymentStatus())



                    .paymentTime(savedPayment.getPaymentTime())



                    .build();



        }



    }



    // Bộ nhớ đệm lưu trữ các mã đơn hàng đã thanh toán thành công (hỗ trợ Polling phản hồi tức thì 100%)



    private static final long PAYMENT_CACHE_TTL_MS = 15L * 60L * 1000L; // 15 phút
    private static final Map<String, Long> PAID_CODES_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, Long> REMAINING_PAID_CODES_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    public static void evictPaymentCache(String bookingCode) {
        if (bookingCode == null || bookingCode.isBlank()) {
            return;
        }
        String clean = bookingCode.trim().replaceAll("\\s+", "").toUpperCase();
        PAID_CODES_CACHE.remove(clean);
        REMAINING_PAID_CODES_CACHE.remove(clean);
        if (clean.contains("-")) {
            String noHyphen = clean.replace("-", "");
            PAID_CODES_CACHE.remove(noHyphen);
            REMAINING_PAID_CODES_CACHE.remove(noHyphen);
        } else if (clean.startsWith("BK")) {
            String withHyphen = "BK-" + clean.substring(2);
            PAID_CODES_CACHE.remove(withHyphen);
            REMAINING_PAID_CODES_CACHE.remove(withHyphen);
        }
    }

    private static void pruneExpiredCache() {
        long cutoff = System.currentTimeMillis() - PAYMENT_CACHE_TTL_MS;
        PAID_CODES_CACHE.entrySet().removeIf(e -> e.getValue() == null || e.getValue() < cutoff);
        REMAINING_PAID_CODES_CACHE.entrySet().removeIf(e -> e.getValue() == null || e.getValue() < cutoff);
    }

    private Optional<Booking> findBookingFlexible(String bookingCode) {
        if (bookingCode == null || bookingCode.isBlank()) return Optional.empty();
        String clean = bookingCode.trim().replaceAll("\\s+", "").toUpperCase();
        return bookingRepository.findByBookingCode(clean)
                .or(() -> !clean.contains("-") && clean.startsWith("BK") ? bookingRepository.findByBookingCode("BK-" + clean.substring(2)) : Optional.empty())
                .or(() -> clean.contains("-") ? bookingRepository.findByBookingCode(clean.replace("-", "")) : Optional.empty());
    }



    @Override



    @Transactional



    public boolean processSepayWebhook(Map<String, Object> webhookData) {



        if (webhookData == null || webhookData.isEmpty()) {



            return false;



        }



        // SePay sends payload fields: content, description, transactionContent, code, transferAmount



        StringBuilder sb = new StringBuilder();



        if (webhookData.containsKey("content") && webhookData.get("content") != null) {



            sb.append(" ").append(webhookData.get("content").toString());



        }



        if (webhookData.containsKey("description") && webhookData.get("description") != null) {



            sb.append(" ").append(webhookData.get("description").toString());



        }



        if (webhookData.containsKey("transactionContent") && webhookData.get("transactionContent") != null) {



            sb.append(" ").append(webhookData.get("transactionContent").toString());



        }



        if (webhookData.containsKey("code") && webhookData.get("code") != null) {



            sb.append(" ").append(webhookData.get("code").toString());



        }



        String content = sb.toString();



        // Regex search for booking code: e.g. BK-[A-Z0-9]+, BK[A-Z0-9]+, or BK [A-Z0-9]+



        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("(BK\\s*-?\\s*[A-Z0-9]{4,12})", java.util.regex.Pattern.CASE_INSENSITIVE);



        java.util.regex.Matcher matcher = pattern.matcher(content);



        String matchedBookingCode = null;



        if (matcher.find()) {



            matchedBookingCode = matcher.group(1).replaceAll("\\s+", "").toUpperCase();



        }



        if (matchedBookingCode == null) {
            return false;
        }

        // P0-04: Xác thực webhook secret nếu đã cấu hình trên môi trường Production
        if (sepayWebhookSecret != null && !sepayWebhookSecret.isBlank()) {
            Object authObj = webhookData.get("_authHeader");
            String authStr = authObj != null ? authObj.toString().trim() : "";
            boolean secretMatches = authStr.equals(sepayWebhookSecret.trim())
                    || authStr.equals("Apikey " + sepayWebhookSecret.trim())
                    || authStr.equals("Bearer " + sepayWebhookSecret.trim());
            if (!secretMatches && !Boolean.TRUE.equals(webhookData.get("_internalSync"))) {
                log.warn("processSepayWebhook: Từ chối webhook SePay do sai secret/Authorization.");
                return false;
            }
        }

        pruneExpiredCache();

        // Look for exact code or without hyphen in DB
        final String searchCode = matchedBookingCode;
        Optional<Booking> optionalBooking = findBookingFlexible(searchCode);

        if (optionalBooking.isPresent()) {
            Booking booking = optionalBooking.get();
            if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REFUNDED) {
                log.warn("processSepayWebhook: Bỏ qua giao dịch cho đơn {} vì đơn đã ở trạng thái {}.", booking.getBookingCode(), booking.getStatus());
                return false;
            }
            BigDecimal totalAmount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
            String txnId = webhookData.containsKey("id") ? webhookData.get("id").toString() : UUID.randomUUID().toString();
            boolean isCurrentlyDeposited = booking.getStatus() == BookingStatus.DEPOSITED;

            // Kiểm tra số tiền chuyển khoản thực tế (nếu tắt Sandbox thì bắt buộc đủ số tiền cần thu)
            Object amtObj = webhookData.get("transferAmount");
            if (amtObj != null) {
                try {
                    BigDecimal transferAmt = new BigDecimal(amtObj.toString().trim());
                    if (transferAmt.compareTo(BigDecimal.ZERO) <= 0) {
                        return false;
                    }
                    BigDecimal expectedMin = isCurrentlyDeposited
                            ? (booking.getRemainingAmount() != null ? booking.getRemainingAmount() : BigDecimal.ZERO)
                            : (Boolean.TRUE.equals(booking.getIsDeposit())
                                ? (booking.getDepositAmount() != null ? booking.getDepositAmount() : BigDecimal.ZERO)
                                : totalAmount);
                    if (!sandboxEnabled && expectedMin.compareTo(BigDecimal.ZERO) > 0 && transferAmt.compareTo(expectedMin) < 0) {
                        log.warn("processSepayWebhook: Số tiền chuyển ({}) thấp hơn số tiền cần thu ({}) cho đơn {}.", transferAmt, expectedMin, booking.getBookingCode());
                        return false;
                    }
                } catch (Exception ignored) {
                }
            }

            PAID_CODES_CACHE.put(matchedBookingCode, System.currentTimeMillis());
            if (matchedBookingCode.contains("-")) {
                PAID_CODES_CACHE.put(matchedBookingCode.replace("-", ""), System.currentTimeMillis());
            } else if (matchedBookingCode.startsWith("BK")) {
                PAID_CODES_CACHE.put("BK-" + matchedBookingCode.substring(2), System.currentTimeMillis());
            }

            if (isCurrentlyDeposited) {
                Payment existingPayment = paymentRepository.findByBookingId(booking.getId()).orElse(null);
                String oldTxnId = (existingPayment != null && existingPayment.getTransactionId() != null)
                        ? existingPayment.getTransactionId().trim()
                        : "";
                // Kiểm tra bảo vệ: Nếu txnId này trùng với giao dịch đã dùng cho đợt cọc thì bỏ qua ngay
                if (!oldTxnId.isEmpty() && (oldTxnId.equals(txnId) || oldTxnId.contains(txnId) || ("SEPAY-REMAIN-" + txnId).equals(oldTxnId))) {
                    log.warn("processSepayWebhook: Giao dịch SePay {} đã được dùng cho đợt cọc của đơn {}, bỏ qua để tránh tất toán trùng lặp.", txnId, booking.getBookingCode());
                    return false;
                }

                // ĐỢT 2: TẤT TOÁN 70% CÒN LẠI VÀ QUYẾT TOÁN HỢP ĐỒNG 100%
                booking.setStatus(BookingStatus.PAID);
                booking.setIsDeposit(false);
                booking.setRemainingAmount(BigDecimal.ZERO);
                booking.setPaidAmount(totalAmount);
                if (booking.getDepositAmount() == null || booking.getDepositAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    booking.setDepositAmount(totalAmount.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP));
                }
                String oldNotes = booking.getNotes() != null ? booking.getNotes() : "";
                if (!oldNotes.contains("TAT_TOAN_70%")) {
                    booking.setNotes((oldNotes + " [DAT_COC_30%] [TAT_TOAN_70%]").trim());
                }
                bookingRepository.save(booking);

                Payment payment = paymentRepository.findByBookingId(booking.getId())
                        .orElse(Payment.builder()
                                .booking(booking)
                                .amount(totalAmount)
                                .paymentMethod(PaymentMethod.BANK_TRANSFER)
                                .build());
                payment.setAmount(totalAmount);
                payment.setPaymentStatus(PaymentStatus.PAID);
                payment.setTransactionId("SEPAY-REMAIN-" + txnId);
                payment.setPaymentTime(LocalDateTime.now());
                Payment savedPayment = paymentRepository.save(payment);

                REMAINING_PAID_CODES_CACHE.put(matchedBookingCode, System.currentTimeMillis());
                if (matchedBookingCode.contains("-")) {
                    REMAINING_PAID_CODES_CACHE.put(matchedBookingCode.replace("-", ""), System.currentTimeMillis());
                } else if (matchedBookingCode.startsWith("BK")) {
                    REMAINING_PAID_CODES_CACHE.put("BK-" + matchedBookingCode.substring(2), System.currentTimeMillis());
                }
                log.info("processSepayWebhook: Đơn hàng {} đã tất toán 70% thành công.", booking.getBookingCode());
                triggerPostPaymentNotificationAndInvoice(booking, savedPayment);
            } else {
                // ĐỢT 1: THANH TOÁN LẦN ĐẦU (CỌC 30% HOẶC FULL 100%)
                boolean isDepositChoice = Boolean.TRUE.equals(booking.getIsDeposit())
                        || (booking.getNotes() != null && booking.getNotes().contains("DAT_COC_30"));
                BigDecimal actualPayAmount = isDepositChoice
                        ? (booking.getDepositAmount() != null && booking.getDepositAmount().compareTo(BigDecimal.ZERO) > 0
                                ? booking.getDepositAmount()
                                : totalAmount.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP))
                        : totalAmount;
                BookingStatus targetStatus = isDepositChoice ? BookingStatus.DEPOSITED : BookingStatus.PAID;
                boolean isAlreadyPaid = (booking.getStatus() == BookingStatus.PAID) || (booking.getStatus() == BookingStatus.DEPOSITED);

                if (isDepositChoice) {
                    if (booking.getDepositAmount() == null || booking.getDepositAmount().compareTo(BigDecimal.ZERO) <= 0) {
                        booking.setDepositAmount(actualPayAmount);
                    }
                    if (booking.getRemainingAmount() == null || booking.getRemainingAmount().compareTo(BigDecimal.ZERO) <= 0) {
                        booking.setRemainingAmount(totalAmount.subtract(actualPayAmount));
                    }
                    booking.setPaidAmount(actualPayAmount);
                } else {
                    booking.setRemainingAmount(BigDecimal.ZERO);
                    booking.setPaidAmount(totalAmount);
                }

                booking.setStatus(targetStatus);
                bookingRepository.save(booking);

                Payment payment = paymentRepository.findByBookingId(booking.getId())
                        .orElse(Payment.builder()
                                .booking(booking)
                                .amount(actualPayAmount)
                                .paymentMethod(PaymentMethod.BANK_TRANSFER)
                                .build());
                payment.setAmount(actualPayAmount);
                payment.setPaymentStatus(PaymentStatus.PAID);
                payment.setTransactionId(txnId);
                if (payment.getPaymentTime() == null) {
                    payment.setPaymentTime(LocalDateTime.now());
                }
                Payment savedPayment = paymentRepository.save(payment);

                if (!isAlreadyPaid) {
                    triggerPostPaymentNotificationAndInvoice(booking, savedPayment);
                } else {
                    log.info("SePay webhook: Đơn hàng {} đã được ghi nhận thanh toán trước đó. Bỏ qua gửi email trùng lặp.", booking.getBookingCode());
                }
            }



        }



        return true;



    }



    private void syncWithSepayApiIfNeeded(String cleanCode) {
        if (sepayApiToken == null || sepayApiToken.trim().isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastSepayPollTime < 1800) {
            return;
        }
        lastSepayPollTime = now;

        Optional<Booking> optBooking = findBookingFlexible(cleanCode);
        if (optBooking.isEmpty()) {
            return;
        }
        Booking booking = optBooking.get();
        if (booking.getStatus() == BookingStatus.PAID || booking.getStatus() == BookingStatus.COMPLETED) {
            return;
        }

        Payment existingPayment = paymentRepository.findByBookingId(booking.getId()).orElse(null);
        String usedTxnId = (existingPayment != null && existingPayment.getTransactionId() != null)
                ? existingPayment.getTransactionId().trim()
                : "";

        try {
            java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create("https://my.sepay.vn/userapi/transactions/list?limit=20"))
                    .timeout(java.time.Duration.ofSeconds(4))
                    .header("Authorization", "Bearer " + sepayApiToken.trim())
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            java.net.http.HttpResponse<String> response = SEPAY_HTTP_CLIENT.send(
                    request,
                    java.net.http.HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() == 200 && response.body() != null) {
                com.fasterxml.jackson.databind.JsonNode root = OBJECT_MAPPER.readTree(response.body());
                com.fasterxml.jackson.databind.JsonNode transactions = root.get("transactions");
                if (transactions != null && transactions.isArray()) {
                    String normalizedTarget = cleanCode.replace("-", "").toUpperCase();
                    for (com.fasterxml.jackson.databind.JsonNode tx : transactions) {
                        String txId = tx.path("id").asText("").trim();
                        // Nếu giao dịch này đã được ghi nhận trước đó cho booking này (ví dụ đợt cọc 30%), bỏ qua!
                        if (!usedTxnId.isEmpty() && !txId.isEmpty() && (usedTxnId.equals(txId) || usedTxnId.contains(txId) || ("SEPAY-REMAIN-" + txId).equals(usedTxnId))) {
                            continue;
                        }

                        String txContent = tx.path("transaction_content").asText("") + " "
                                + tx.path("content").asText("") + " "
                                + tx.path("code").asText("");
                        String normalizedTx = txContent.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
                        if (normalizedTx.contains(normalizedTarget)) {
                            Map<String, Object> webhookPayload = new HashMap<>();
                            webhookPayload.put("id", txId.isEmpty() ? UUID.randomUUID().toString() : txId);
                            webhookPayload.put("content", txContent);
                            webhookPayload.put("transactionContent", tx.path("transaction_content").asText(""));
                            webhookPayload.put("transferAmount", tx.path("amount_in").asText("5000"));
                            webhookPayload.put("_internalSync", true);
                            processSepayWebhook(webhookPayload);
                            break;
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.debug("SePay API direct polling skipped: {}", e.getMessage());
        }
    }

    @Override
    @Transactional
    public Map<String, Object> checkPaymentStatus(String bookingCode) {
        if (bookingCode == null || bookingCode.trim().isEmpty()) {
            return Map.of("isPaid", false, "status", "UNKNOWN");
        }

        String cleanCode = bookingCode.trim().replaceAll("\\s+", "").toUpperCase();

        // Tự động đồng bộ trực tiếp từ SePay UserAPI (giúp mọi máy trong nhóm không cần chạy Ngrok vẫn nhận được giao dịch)
        if (!PAID_CODES_CACHE.containsKey(cleanCode) || !REMAINING_PAID_CODES_CACHE.containsKey(cleanCode)) {
            syncWithSepayApiIfNeeded(cleanCode);
        }

        boolean isPaidFromCache = PAID_CODES_CACHE.containsKey(cleanCode)
                || PAID_CODES_CACHE.containsKey(cleanCode.replace("-", ""))
                || (!cleanCode.contains("-") && cleanCode.startsWith("BK") && PAID_CODES_CACHE.containsKey("BK-" + cleanCode.substring(2)));

        boolean isFullyPaidFromCache = REMAINING_PAID_CODES_CACHE.containsKey(cleanCode)
                || REMAINING_PAID_CODES_CACHE.containsKey(cleanCode.replace("-", ""))
                || (!cleanCode.contains("-") && cleanCode.startsWith("BK") && REMAINING_PAID_CODES_CACHE.containsKey("BK-" + cleanCode.substring(2)));

        pruneExpiredCache();
        Optional<Booking> optionalBooking = findBookingFlexible(cleanCode);

        if (optionalBooking.isPresent()) {
            Booking booking = optionalBooking.get();
            // P1-02: Nếu đơn đã bị hủy hoặc hoàn tiền trong DB thì luôn báo chưa thanh toán (không dùng cache cũ)
            if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REFUNDED) {
                evictPaymentCache(booking.getBookingCode());
                Map<String, Object> cancelledRes = new HashMap<>();
                cancelledRes.put("bookingCode", booking.getBookingCode());
                cancelledRes.put("status", booking.getStatus().name());
                cancelledRes.put("isPaid", false);
                cancelledRes.put("isFullyPaid", false);
                cancelledRes.put("isDeposited", false);
                cancelledRes.put("remainingAmount", BigDecimal.ZERO);
                cancelledRes.put("depositAmount", booking.getDepositAmount() != null ? booking.getDepositAmount() : BigDecimal.ZERO);
                cancelledRes.put("totalPrice", booking.getTotalPrice());
                return cancelledRes;
            }

            boolean isDepositChoice = Boolean.TRUE.equals(booking.getIsDeposit())
                    || (booking.getNotes() != null && booking.getNotes().contains("DAT_COC_30"));

            boolean isAlreadyFullyPaid = (booking.getStatus() == BookingStatus.PAID || booking.getStatus() == BookingStatus.CHECKED_IN || booking.getStatus() == BookingStatus.COMPLETED)
                    && !Boolean.TRUE.equals(booking.getIsDeposit())
                    && (booking.getNotes() == null || !booking.getNotes().contains("DAT_COC_30") || booking.getNotes().contains("TAT_TOAN_70%"))
                    && (booking.getRemainingAmount() == null || booking.getRemainingAmount().compareTo(BigDecimal.ZERO) <= 0);

            boolean isDeposited = booking.getStatus() == BookingStatus.DEPOSITED
                    || (isPaidFromCache && isDepositChoice && !isFullyPaidFromCache);

            boolean isFullyPaid = isFullyPaidFromCache || isAlreadyFullyPaid;
            boolean isPaid = isPaidFromCache
                    || booking.getStatus() == BookingStatus.DEPOSITED
                    || booking.getStatus() == BookingStatus.PAID
                    || booking.getStatus() == BookingStatus.CHECKED_IN
                    || booking.getStatus() == BookingStatus.COMPLETED;

            Map<String, Object> result = new HashMap<>();
            result.put("bookingCode", booking.getBookingCode());
            result.put("status", booking.getStatus().name());
            result.put("isPaid", isPaid);
            result.put("isFullyPaid", isFullyPaid);
            result.put("isDeposited", isDeposited);
            result.put("remainingAmount", booking.getRemainingAmount() != null ? booking.getRemainingAmount() : BigDecimal.ZERO);
            result.put("depositAmount", booking.getDepositAmount() != null ? booking.getDepositAmount() : BigDecimal.ZERO);
            result.put("tourTitle", booking.getTour() != null ? booking.getTour().getTitle() : "");
            result.put("totalPrice", booking.getTotalPrice());

            String departureDateStr = (booking.getTourSchedule() != null && booking.getTourSchedule().getStartDate() != null)
                    ? booking.getTourSchedule().getStartDate().toString()
                    : "";
            result.put("departureDate", departureDateStr);
            result.put("qrCodeUrl", booking.getQrCodeUrl());
            return result;
        }

        // P1-02: Không trả số cứng 700000 khi đơn không tồn tại trong DB
        return Map.of("isPaid", false, "isFullyPaid", false, "isDeposited", false, "status", "NOT_FOUND");
    }

    @Override
    @Transactional
    public boolean markBookingAsPaid(String bookingCode) {
        return markBookingAsPaid(bookingCode, null);
    }

    @Override
    @Transactional
    public boolean markBookingAsPaid(String bookingCode, String actorEmail) {
        if (!sandboxEnabled) {
            throw new ForbiddenException("Chế độ xác nhận thanh toán Sandbox đang bị tắt trên môi trường này.");
        }
        if (bookingCode == null || bookingCode.isBlank()) {
            return false;
        }

        String cleanCode = bookingCode.trim().replaceAll("\\s+", "").toUpperCase();
        Booking booking = findBookingFlexible(cleanCode)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "bookingCode", cleanCode));

        assertBookingOwnerOrAdmin(booking, actorEmail);

        if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REFUNDED) {
            evictPaymentCache(booking.getBookingCode());
            throw new BadRequestException("Đơn hàng " + booking.getBookingCode() + " đã bị hủy hoặc hết thời hạn giữ chỗ 3 phút. Vui lòng tạo đơn đặt tour mới.");
        }

        pruneExpiredCache();
        PAID_CODES_CACHE.put(cleanCode, System.currentTimeMillis());
        if (cleanCode.contains("-")) {
            PAID_CODES_CACHE.put(cleanCode.replace("-", ""), System.currentTimeMillis());
        } else if (cleanCode.startsWith("BK")) {
            PAID_CODES_CACHE.put("BK-" + cleanCode.substring(2), System.currentTimeMillis());
        }

        boolean isDeposit = (booking.getStatus() == BookingStatus.DEPOSITED)
                || Boolean.TRUE.equals(booking.getIsDeposit())
                || (booking.getNotes() != null && booking.getNotes().contains("DAT_COC_30"));

        BigDecimal totalAmount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
        BigDecimal actualPayAmount = isDeposit
                ? (booking.getDepositAmount() != null && booking.getDepositAmount().compareTo(BigDecimal.ZERO) > 0
                        ? booking.getDepositAmount()
                        : totalAmount.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP))
                : totalAmount;

        BookingStatus targetStatus = isDeposit ? BookingStatus.DEPOSITED : BookingStatus.PAID;
        boolean isAlreadyPaid = (booking.getStatus() == BookingStatus.PAID || booking.getStatus() == BookingStatus.DEPOSITED);

        Payment payment = paymentRepository.findByBookingId(booking.getId())
                .orElse(Payment.builder()
                        .booking(booking)
                        .amount(actualPayAmount)
                        .paymentMethod(PaymentMethod.BANK_TRANSFER)
                        .build());
        if (payment.getPaymentStatus() == PaymentStatus.PAID) {
            isAlreadyPaid = true;
        }

        if (isDeposit) {
            if (booking.getDepositAmount() == null || booking.getDepositAmount().compareTo(BigDecimal.ZERO) <= 0) {
                booking.setDepositAmount(actualPayAmount);
            }
            if (booking.getRemainingAmount() == null || booking.getRemainingAmount().compareTo(BigDecimal.ZERO) <= 0) {
                booking.setRemainingAmount(totalAmount.subtract(actualPayAmount));
            }
            booking.setPaidAmount(actualPayAmount);
        } else {
            booking.setRemainingAmount(BigDecimal.ZERO);
            booking.setPaidAmount(totalAmount);
        }

        booking.setStatus(targetStatus);
        bookingRepository.save(booking);

        payment.setAmount(actualPayAmount);
        payment.setPaymentStatus(PaymentStatus.PAID);
        if (payment.getTransactionId() == null || payment.getTransactionId().isBlank()) {
            payment.setTransactionId("TEST-" + System.currentTimeMillis());
        }
        if (payment.getPaymentTime() == null) {
            payment.setPaymentTime(LocalDateTime.now());
        }
        Payment savedPayment = paymentRepository.save(payment);

        if (!isAlreadyPaid) {
            triggerPostPaymentNotificationAndInvoice(booking, savedPayment);
        } else {
            ensureVisaApplicationInitialized(booking);
            log.info("markBookingAsPaid: Đơn hàng {} đã được thanh toán trước đó. Bỏ qua gửi email trùng lặp.", cleanCode);
        }

        return true;
    }

    @Override
    @Transactional
    public boolean payRemainingAmount(String bookingCode) {
        return payRemainingAmount(bookingCode, null);
    }

    @Override
    @Transactional
    public boolean payRemainingAmount(String bookingCode, String actorEmail) {
        if (!sandboxEnabled) {
            throw new ForbiddenException("Chế độ xác nhận tất toán Sandbox đang bị tắt trên môi trường này.");
        }
        if (bookingCode == null || bookingCode.isBlank()) {
            return false;
        }

        String cleanCode = bookingCode.trim().replaceAll("\\s+", "").toUpperCase();
        Optional<Booking> optionalBooking = findBookingFlexible(cleanCode);
        if (optionalBooking.isEmpty()) {
            throw new ResourceNotFoundException("Booking", "bookingCode", cleanCode);
        }
        Booking booking = optionalBooking.get();
        assertBookingOwnerOrAdmin(booking, actorEmail);

        if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REFUNDED) {
            evictPaymentCache(booking.getBookingCode());
            throw new BadRequestException("Đơn hàng đã bị hủy hoặc hoàn tiền, không thể tất toán.");
        }

        pruneExpiredCache();
        PAID_CODES_CACHE.put(cleanCode, System.currentTimeMillis());
        REMAINING_PAID_CODES_CACHE.put(cleanCode, System.currentTimeMillis());
        if (cleanCode.contains("-")) {
            PAID_CODES_CACHE.put(cleanCode.replace("-", ""), System.currentTimeMillis());
            REMAINING_PAID_CODES_CACHE.put(cleanCode.replace("-", ""), System.currentTimeMillis());
        } else if (cleanCode.startsWith("BK")) {
            PAID_CODES_CACHE.put("BK-" + cleanCode.substring(2), System.currentTimeMillis());
            REMAINING_PAID_CODES_CACHE.put("BK-" + cleanCode.substring(2), System.currentTimeMillis());
        }

        if (optionalBooking.isPresent()) {

            // Chống gửi email trùng lặp nếu đơn hàng đã được tất toán 100% trước đó

            if (booking.getStatus() == BookingStatus.PAID 

                    && Boolean.FALSE.equals(booking.getIsDeposit()) 

                    && (booking.getRemainingAmount() == null || booking.getRemainingAmount().compareTo(BigDecimal.ZERO) == 0)) {

                log.info("payRemainingAmount: Đơn hàng {} đã được tất toán 100% trước đó. Bỏ qua xử lý trùng lặp.", cleanCode);

                return true;

            }



            BigDecimal totalAmount = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;



            // Giữ nguyên số tiền cọc 30% ban đầu để phục vụ in bảng đối soát lịch sử trên Hóa đơn VAT 100%

            BigDecimal originalDeposit = (booking.getDepositAmount() != null && booking.getDepositAmount().compareTo(BigDecimal.ZERO) > 0 && booking.getDepositAmount().compareTo(totalAmount) < 0)

                    ? booking.getDepositAmount()

                    : totalAmount.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP);



            booking.setStatus(BookingStatus.PAID);



            booking.setIsDeposit(false);



            booking.setRemainingAmount(BigDecimal.ZERO);



            booking.setDepositAmount(originalDeposit);

            booking.setPaidAmount(totalAmount);



            String oldNotes = booking.getNotes() != null ? booking.getNotes() : "";



            booking.setNotes(oldNotes + " [DAT_COC_30%] [TAT_TOAN_70%]");



            bookingRepository.save(booking);



            Payment payment = paymentRepository.findByBookingId(booking.getId())



                    .orElse(Payment.builder()



                            .booking(booking)



                            .paymentMethod(PaymentMethod.BANK_TRANSFER)



                            .build());



            payment.setAmount(totalAmount);



            payment.setPaymentStatus(PaymentStatus.PAID);



            payment.setTransactionId("REMAIN-" + System.currentTimeMillis());



            payment.setPaymentTime(LocalDateTime.now());



            Payment savedPayment = paymentRepository.save(payment);



            log.info("payRemainingAmount: Đơn hàng {} đã tất toán 70% thành công. Phát hành Hóa đơn VAT 100% và Vé điện tử chính thức.", cleanCode);



            triggerPostPaymentNotificationAndInvoice(booking, savedPayment);



            return true;



        }



        return true;



    }



    private void triggerPostPaymentNotificationAndInvoice(Booking booking, Payment payment) {
        if (booking == null) return;
        try {
            if (booking.getTour() != null) {
                booking.getTour().getTitle();
                booking.getTour().getTourCode();
                booking.getTour().getDepartureLocation();
            }
            if (booking.getUser() != null) {
                booking.getUser().getFullName();
                booking.getUser().getEmail();
                booking.getUser().getPhone();
            }
            if (booking.getTourSchedule() != null) {
                booking.getTourSchedule().getStartDate();
            }
        } catch (Exception ignored) {}

        // P1-11: Khởi tạo tự động hồ sơ Visa khi đơn ủy quyền Visa đã thanh toán thành công (DEPOSITED / PAID)
        ensureVisaApplicationInitialized(booking);

        // 1. Gửi email Vé điện tử E-Ticket
        emailService.sendETicketEmail(booking, payment);

        // 2. Xuất Hóa đơn điện tử PDF và tự động gửi email đính kèm hóa đơn cho khách hàng
        try {
            byte[] invoicePdf = invoicePdfService.generateInvoicePdf(booking, payment);
            emailService.sendInvoiceEmail(booking, payment, invoicePdf);
        } catch (Exception e) {
            log.error("Lỗi khi tự động xuất và gửi hóa đơn điện tử PDF: {}", e.getMessage(), e);
        }
    }

    private void ensureVisaApplicationInitialized(Booking booking) {
        if (booking == null || booking.getId() == null || !Boolean.TRUE.equals(booking.getVisaOptIn())) {
            return;
        }
        if (booking.getStatus() != BookingStatus.DEPOSITED && booking.getStatus() != BookingStatus.PAID) {
            return;
        }
        if (visaApplicationRepository.findByBookingId(booking.getId()).isPresent()) {
            return;
        }
        VisaApplication visaApp = VisaApplication.builder()
                .booking(booking)
                .status(VisaApplicationStatus.PENDING_DOCS)
                .notes("Đã xác nhận thanh toán đơn đặt tour có dịch vụ ủy quyền làm Visa. Vui lòng tải bản mềm giấy tờ trước hạn "
                        + (booking.getVisaDeadline() != null ? booking.getVisaDeadline() : "quy định") + " để Đại lý sơ duyệt.")
                .build();
        VisaApplication savedVisaApp = visaApplicationRepository.save(visaApp);
        visaStatusLogRepository.save(VisaStatusLog.builder()
                .application(savedVisaApp)
                .fromStatus(null)
                .toStatus(VisaApplicationStatus.PENDING_DOCS)
                .note("Tự động khởi tạo hồ sơ Visa sau khi đơn đặt tour hoàn tất thanh toán/đặt cọc")
                .actorEmail(booking.getUser() != null ? booking.getUser().getEmail() : "SYSTEM")
                .actorRole("SYSTEM")
                .build());
    }

    private void assertBookingOwnerOrAdmin(Booking booking, String actorEmail) {
        if (actorEmail == null || actorEmail.isBlank()) {
            return;
        }
        boolean isOwner = booking.getUser() != null && booking.getUser().getEmail() != null
                && booking.getUser().getEmail().equalsIgnoreCase(actorEmail);
        if (isOwner) {
            return;
        }
        boolean isAdmin = userRepository.findByEmail(actorEmail)
                .map(u -> u.getRoles() != null && u.getRoles().stream().anyMatch(r -> r.getName() == RoleEnum.ROLE_ADMIN))
                .orElse(false);
        if (!isAdmin) {
            throw new ForbiddenException("Bạn không có quyền xác nhận thanh toán cho đơn đặt tour của người dùng khác.");
        }
    }



    private void assertBookingAccess(Booking booking, String actorEmail, String errorMsg) {
        if (actorEmail == null || actorEmail.isBlank()) {
            return;
        }
        boolean isOwner = booking.getUser() != null && booking.getUser().getEmail() != null
                && booking.getUser().getEmail().equalsIgnoreCase(actorEmail);
        boolean isTourVendor = booking.getTour() != null && booking.getTour().getVendor() != null
                && booking.getTour().getVendor().getEmail() != null
                && booking.getTour().getVendor().getEmail().equalsIgnoreCase(actorEmail);
        if (isOwner || isTourVendor) {
            return;
        }
        boolean isAdmin = userRepository.findByEmail(actorEmail)
                .map(u -> u.getRoles() != null && u.getRoles().stream().anyMatch(r -> r.getName() == RoleEnum.ROLE_ADMIN))
                .orElse(false);
        if (!isAdmin) {
            throw new ForbiddenException(errorMsg);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] getInvoicePdf(String bookingCode) {
        return getInvoicePdf(bookingCode, null);
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] getInvoicePdf(String bookingCode, String actorEmail) {



        if (bookingCode == null || bookingCode.isBlank()) {



            throw new BadRequestException("Mã đơn hàng không hợp lệ");



        }



        String cleanCode = bookingCode.trim().replaceAll("\\s+", "").toUpperCase();

        // Tự động đồng bộ trực tiếp từ SePay UserAPI (giúp mọi máy trong nhóm không cần chạy Ngrok vẫn nhận được giao dịch)
        if (!PAID_CODES_CACHE.containsKey(cleanCode) || !REMAINING_PAID_CODES_CACHE.containsKey(cleanCode)) {
            syncWithSepayApiIfNeeded(cleanCode);
        }



        Booking booking = findBookingFlexible(cleanCode)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "bookingCode", cleanCode));

        assertBookingAccess(booking, actorEmail, "Bạn không có quyền xem hoặc tải hóa đơn của đơn đặt tour này.");



        Payment payment = paymentRepository.findByBookingId(booking.getId()).orElse(null);
        // Đối soát lịch sử cọc 30% theo dữ liệu chuẩn (không dò chuỗi lỏng trong notes, không hardcode mã đơn)
        if (booking.getStatus() == BookingStatus.PAID) {
            BigDecimal totalPrice = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
            boolean hasDepositClue = com.smarttravel.utils.BookingFinancialUtils.hasDepositHistory(booking, payment, false);
            if (hasDepositClue) {
                if (booking.getDepositAmount() == null || booking.getDepositAmount().compareTo(BigDecimal.ZERO) <= 0 || booking.getDepositAmount().compareTo(totalPrice) >= 0) {
                    BigDecimal origDep = totalPrice.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP);
                    booking.setDepositAmount(origDep);
                    booking.setRemainingAmount(BigDecimal.ZERO);
                }
            }
        }



        return invoicePdfService.generateInvoicePdf(booking, payment);



    }



    @Override
    @Transactional
    public String resendInvoiceEmail(String bookingCode, String targetEmail) {
        return resendInvoiceEmail(bookingCode, targetEmail, null);
    }

    @Override
    @Transactional
    public String resendInvoiceEmail(String bookingCode, String targetEmail, String actorEmail) {
        if (bookingCode == null || bookingCode.isBlank()) {
            throw new BadRequestException("Mã đơn hàng không hợp lệ");
        }

        String cleanCode = bookingCode.trim().replaceAll("\\s+", "").toUpperCase();
        Booking booking = findBookingFlexible(cleanCode)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "bookingCode", cleanCode));

        // P0-04: Chỉ chủ đơn, đại lý phụ trách tour hoặc Admin mới được gửi lại hóa đơn / đổi contactEmail
        assertBookingAccess(booking, actorEmail, "Bạn không có quyền gửi lại hóa đơn cho đơn đặt tour của người dùng khác.");
        if (targetEmail != null && targetEmail.contains("@") && actorEmail != null && !actorEmail.isBlank()) {
            booking.setContactEmail(targetEmail.trim());
            bookingRepository.save(booking);
        }

        Payment payment = paymentRepository.findByBookingId(booking.getId()).orElse(null);
        // Đối soát lịch sử cọc 30% theo dữ liệu chuẩn (không dò chuỗi lỏng trong notes, không hardcode mã đơn)
        if (booking.getStatus() == BookingStatus.PAID) {
            BigDecimal totalPrice = booking.getTotalPrice() != null ? booking.getTotalPrice() : BigDecimal.ZERO;
            boolean hasDepositClue = com.smarttravel.utils.BookingFinancialUtils.hasDepositHistory(booking, payment, false);
            if (hasDepositClue) {
                if (booking.getDepositAmount() == null || booking.getDepositAmount().compareTo(BigDecimal.ZERO) <= 0 || booking.getDepositAmount().compareTo(totalPrice) >= 0) {
                    BigDecimal origDep = totalPrice.multiply(new BigDecimal("0.3")).setScale(0, java.math.RoundingMode.HALF_UP);
                    booking.setDepositAmount(origDep);
                    booking.setRemainingAmount(BigDecimal.ZERO);
                }
            }
        }

        if (emailService.isEmailUnconfigured()) {
            throw new BadRequestException("Hệ thống chưa cấu hình dịch vụ gửi email (BREVO_API_KEY/BREVO_SENDER_EMAIL hoặc SPRING_MAIL_USERNAME/SPRING_MAIL_PASSWORD). Vui lòng cấu hình rồi thử lại.");
        }

        byte[] invoicePdf = invoicePdfService.generateInvoicePdf(booking, payment);
        emailService.sendInvoiceEmail(booking, payment, invoicePdf);

        String destinationEmail = booking.getContactEmail();
        return "Hóa đơn điện tử PDF đã được gửi tới email " + destinationEmail + " thành công! Quý khách vui lòng kiểm tra hộp thư đến (Inbox) hoặc Thư rác (Spam).";
    }

    @Override
    public void resendInvoiceEmail(String bookingCode) {
        resendInvoiceEmail(bookingCode, null);
    }



}

