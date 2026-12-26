package com.smarttravel.services.impl;

import com.smarttravel.dto.request.BookingCreateRequest;
import com.smarttravel.dto.response.BookingResponse;
import com.smarttravel.entities.*;
import com.smarttravel.enums.BookingStatus;
import com.smarttravel.enums.PaymentStatus;
import com.smarttravel.enums.RoleEnum;
import com.smarttravel.enums.TourCategory;
import com.smarttravel.enums.TourScheduleStatus;
import com.smarttravel.enums.TourStatus;
import com.smarttravel.enums.VisaApplicationStatus;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ForbiddenException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.*;
import com.smarttravel.services.BookingService;
import com.smarttravel.services.EmailService;
import com.smarttravel.services.VoucherService;
import com.smarttravel.utils.BookingFinancialUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BookingServiceImpl implements BookingService {

    private final BookingRepository bookingRepository;
    private final TourRepository tourRepository;
    private final TourScheduleRepository tourScheduleRepository;
    private final UserRepository userRepository;
    private final VoucherRepository voucherRepository;
    private final VoucherService voucherService;
    private final EmailService emailService;
    private final PaymentRepository paymentRepository;
    private final VisaRequirementRepository visaRequirementRepository;
    private final VisaApplicationRepository visaApplicationRepository;
    private final VisaStatusLogRepository visaStatusLogRepository;

    @Override
    @Transactional
    public BookingResponse createBooking(BookingCreateRequest request, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User", "email", userEmail));

        Tour tour = tourRepository.findById(request.getTourId())
                .orElseThrow(() -> new ResourceNotFoundException("Tour", "id", request.getTourId()));

        if (tour.getStatus() != null
                && tour.getStatus() != TourStatus.ACTIVE
                && tour.getStatus() != TourStatus.APPROVED) {
            throw new BadRequestException("Tour du lịch này hiện đang chờ kiểm duyệt hoặc chưa mở bán.");
        }

        VisaTemplate visaTemplate = tour.getVisaTemplate();
        boolean hasCustomVisaReqs = tour.getId() != null && visaRequirementRepository.existsByTourId(tour.getId());
        boolean requiresVisa = visaTemplate != null || hasCustomVisaReqs;
        boolean isInternational = tour.getCategory() == TourCategory.NUOC_NGOAI;

        int visaProcessingDays = visaTemplate != null && visaTemplate.getProcessingDays() != null ? visaTemplate.getProcessingDays() : 10;
        int visaBufferDays = visaTemplate != null && visaTemplate.getBufferDays() != null ? visaTemplate.getBufferDays() : 3;
        int minLeadDays = requiresVisa ? (visaProcessingDays + visaBufferDays) : (isInternational ? 7 : 3);

        LocalDate departureDate = request.getDepartureDate();
        TourSchedule resolvedSchedule = null;
        if (request.getTourScheduleId() != null) {
            // P1-06: Dùng Pessimistic Write Lock trên TourSchedule để chống race condition overbooking
            Optional<TourSchedule> lockedOpt = tourScheduleRepository.findByIdForUpdate(request.getTourScheduleId());
            if (lockedOpt != null && lockedOpt.isPresent()) {
                resolvedSchedule = lockedOpt.get();
            } else {
                resolvedSchedule = tourScheduleRepository.findById(request.getTourScheduleId())
                        .orElseThrow(() -> new ResourceNotFoundException("TourSchedule", "id", request.getTourScheduleId()));
            }
            if (resolvedSchedule.getTour() != null && !resolvedSchedule.getTour().getId().equals(tour.getId())) {
                throw new BadRequestException("Đợt khởi hành không thuộc tour đã chọn.");
            }
            if (departureDate == null) {
                departureDate = resolvedSchedule.getStartDate();
            }
        } else if (departureDate != null && tour.getId() != null) {
            resolvedSchedule = tourScheduleRepository.findFirstByTourIdAndStartDate(tour.getId(), departureDate)
                    .orElse(null);
            if (resolvedSchedule != null && resolvedSchedule.getId() != null) {
                Optional<TourSchedule> lockedOpt = tourScheduleRepository.findByIdForUpdate(resolvedSchedule.getId());
                if (lockedOpt != null && lockedOpt.isPresent()) {
                    resolvedSchedule = lockedOpt.get();
                }
            }
        }

        if (resolvedSchedule != null) {
            TourScheduleStatus schStatus = resolvedSchedule.getStatus();
            if (schStatus == TourScheduleStatus.COMPLETED || schStatus == TourScheduleStatus.CANCELLED) {
                throw new BadRequestException("Đợt khởi hành này đã kết thúc hoặc đã bị hủy, không thể đặt thêm chỗ.");
            }
        }

        boolean visaOptIn = requiresVisa && Boolean.TRUE.equals(request.getVisaOptIn());
        LocalDate visaDeadline = null;

        // 1. Kiểm tra quy định thời gian đặt trước theo cấu hình mẫu Visa thực tế (thay số 15 cứng)
        if (departureDate != null) {
            LocalDate today = LocalDate.now();
            long daysUntil = ChronoUnit.DAYS.between(today, departureDate);
            if (daysUntil < 0) {
                throw new BadRequestException("Chuyến đi đã qua ngày khởi hành (" + departureDate + "). Vui lòng chọn đợt khởi hành khác.");
            }
            if (daysUntil < minLeadDays) {
                String msg = requiresVisa
                        ? "Đã hết hạn nhận hồ sơ Visa cho đợt khởi hành này (Yêu cầu đặt trước tối thiểu " + minLeadDays + " ngày = " + visaProcessingDays + " ngày xử lý Lãnh sự + " + visaBufferDays + " ngày Đại lý sơ duyệt)."
                        : (isInternational
                            ? "Đã đóng cổng nhận khách cho đợt khởi hành quốc tế này (Yêu cầu đặt trước tối thiểu " + minLeadDays + " ngày)."
                            : "Đã đóng cổng nhận khách cho đợt khởi hành này (Tour trong nước yêu cầu đặt trước tối thiểu " + minLeadDays + " ngày).");
                throw new BadRequestException(msg);
            }
            if (visaOptIn) {
                visaDeadline = departureDate.minusDays(minLeadDays);
            }
        }

        // P0-02: Luôn khởi tạo trạng thái PENDING ở Backend, không tin tưởng status do client tự gửi lên
        BookingStatus initialStatus = BookingStatus.PENDING;
        LocalDateTime holdExpiresAt = LocalDateTime.now().plusMinutes(3);

        // Chống tạo 2-3 đơn trùng lặp cùng phiên (LỖI-01): tái sử dụng đơn PENDING gần đây cùng user + tour + ngày khởi hành
        Booking reusablePending = null;
        String previousVoucherCode = null;
        if (initialStatus == BookingStatus.PENDING) {
            LocalDateTime reuseThreshold = LocalDateTime.now().minusMinutes(15);
            List<Booking> recentPending = bookingRepository
                    .findByUserIdAndTourIdAndStatusOrderByCreatedAtDesc(user.getId(), tour.getId(), BookingStatus.PENDING);
            final LocalDate targetDeparture = departureDate;
            final Long targetScheduleId = resolvedSchedule != null ? resolvedSchedule.getId() : null;
            final String requestedCode = request.getBookingCode() != null ? request.getBookingCode().trim().toUpperCase() : null;
            for (Booking candidate : recentPending) {
                boolean sameCode = requestedCode != null && requestedCode.equalsIgnoreCase(candidate.getBookingCode());
                boolean recentEnough = candidate.getCreatedAt() == null || !candidate.getCreatedAt().isBefore(reuseThreshold);
                boolean sameSchedule = targetScheduleId != null && candidate.getTourSchedule() != null
                        && Objects.equals(targetScheduleId, candidate.getTourSchedule().getId());
                boolean sameDate = targetDeparture == null || candidate.getDepartureDate() == null
                        || Objects.equals(targetDeparture, candidate.getDepartureDate());
                if (sameCode || (recentEnough && (sameSchedule || sameDate))) {
                    reusablePending = candidate;
                    break;
                }
            }
            if (reusablePending != null) {
                previousVoucherCode = reusablePending.getVoucherCode();
                // Hoàn trả tạm số chỗ & phòng đơn của đơn PENDING cũ trước khi tính và trừ lại số chỗ mới
                restoreBookingSeats(reusablePending);
            }
        }

        BigDecimal adultPrice = tour.getPrice();
        BigDecimal childPrice = tour.getChildPrice() != null ? tour.getChildPrice() : adultPrice.multiply(new BigDecimal("0.7"));

        int numAdults = request.getNumberOfAdults() != null ? request.getNumberOfAdults() : 1;
        int numChildren = request.getNumberOfChildren() != null ? request.getNumberOfChildren() : 0;
        int totalGuests = numAdults + numChildren;

        // P1-10 (PA 2): Số lượng phòng đơn linh hoạt (1..adults) và kiểm tra hạn mức quota phòng đơn của đợt khởi hành
        boolean wantsSingleRoom = Boolean.TRUE.equals(request.getSingleRoomSurcharge());
        int singleRoomCount = 0;
        if (wantsSingleRoom) {
            int requestedRooms = request.getSingleRoomCount() != null ? request.getSingleRoomCount() : numAdults;
            singleRoomCount = Math.max(1, Math.min(requestedRooms, numAdults));
        }

        // Verify and deduct available slots/seats & single rooms for the schedule & tour (1 khách = 1 chỗ vận chuyển)
        if (resolvedSchedule != null) {
            int maxP = resolvedSchedule.getMaxParticipants() != null ? resolvedSchedule.getMaxParticipants() : 40;
            int currentBooked = resolvedSchedule.getBookedCount() != null ? resolvedSchedule.getBookedCount() : 0;
            int remainingOnSchedule = Math.max(0, maxP - currentBooked);
            if (remainingOnSchedule < totalGuests) {
                throw new BadRequestException("Đợt khởi hành này không đủ chỗ cho " + totalGuests + " khách (chỉ còn " + remainingOnSchedule + " chỗ).");
            }
            if (singleRoomCount > 0) {
                int maxSingle = resolvedSchedule.getMaxSingleRooms() != null ? resolvedSchedule.getMaxSingleRooms() : 4;
                int bookedSingle = resolvedSchedule.getBookedSingleRooms() != null ? resolvedSchedule.getBookedSingleRooms() : 0;
                int remainingSingle = Math.max(0, maxSingle - bookedSingle);
                if (remainingSingle < singleRoomCount) {
                    throw new BadRequestException(remainingSingle == 0
                            ? "Đợt khởi hành này đã hết quỹ phòng đơn riêng. Quý khách vui lòng chọn tiêu chuẩn ghép phòng."
                            : "Đợt khởi hành này chỉ còn " + remainingSingle + " phòng đơn riêng (bạn đang chọn " + singleRoomCount + " phòng).");
                }
                resolvedSchedule.setBookedSingleRooms(bookedSingle + singleRoomCount);
            }
            resolvedSchedule.setBookedCount(currentBooked + totalGuests);
            tourScheduleRepository.save(resolvedSchedule);
        }

        if (tour.getRemainingSeats() != null) {
            if (tour.getRemainingSeats() < totalGuests) {
                throw new BadRequestException("Số chỗ còn lại của tour không đủ cho " + totalGuests + " khách (chỉ còn " + tour.getRemainingSeats() + " chỗ).");
            }
            tour.setRemainingSeats(tour.getRemainingSeats() - totalGuests);
            tourRepository.save(tour);
        }

        // P0-02 + P1-10: Tính tiền phụ thu phòng đơn hoàn toàn ở Server (không tin tưởng số tiền/số âm từ Client)
        BigDecimal unitSingleRoomFee = isInternational ? new BigDecimal("3500000") : new BigDecimal("950000");
        BigDecimal surchargeAmount = singleRoomCount > 0
                ? unitSingleRoomFee.multiply(BigDecimal.valueOf(singleRoomCount))
                : BigDecimal.ZERO;

        BigDecimal tourSubtotal = adultPrice.multiply(BigDecimal.valueOf(numAdults))
                .add(childPrice.multiply(BigDecimal.valueOf(numChildren)))
                .add(surchargeAmount);

        BigDecimal discountAmount = BigDecimal.ZERO;
        String normalizedVoucherCode = request.getVoucherCode() != null && !request.getVoucherCode().trim().isEmpty()
                ? request.getVoucherCode().trim().toUpperCase()
                : null;
        if (normalizedVoucherCode != null) {
            discountAmount = validateAndCalculateVoucher(normalizedVoucherCode, tourSubtotal);
        }

        // 3. Tính phí dịch vụ ủy quyền làm Visa (cộng vào totalPrice), tách riêng lệ phí lãnh sự (không cộng gộp)
        BigDecimal visaFeeTotal = BigDecimal.ZERO;
        BigDecimal consularFeeTotal = BigDecimal.ZERO;
        if (visaOptIn && visaTemplate != null) {
            BigDecimal unitVisaFee = visaTemplate.getVisaFee() != null ? visaTemplate.getVisaFee() : BigDecimal.ZERO;
            BigDecimal unitConsularFee = visaTemplate.getConsularFee() != null ? visaTemplate.getConsularFee() : BigDecimal.ZERO;
            visaFeeTotal = unitVisaFee.multiply(BigDecimal.valueOf(totalGuests));
            consularFeeTotal = unitConsularFee.multiply(BigDecimal.valueOf(totalGuests));
        }

        BigDecimal totalPrice = tourSubtotal.subtract(discountAmount).add(visaFeeTotal);
        if (totalPrice.compareTo(BigDecimal.ZERO) < 0) {
            totalPrice = BigDecimal.ZERO;
        }

        boolean isDeposit = Boolean.TRUE.equals(request.getIsDeposit())
                || (request.getNote() != null && request.getNote().contains("DAT_COC_30"));

        // P0-02: Luôn tự tính tiền cọc 30% ở Server (không lấy depositAmount tùy ý từ Client)
        BigDecimal depositAmount = BigDecimal.ZERO;
        BigDecimal remainingAmount = BigDecimal.ZERO;
        if (isDeposit) {
            depositAmount = totalPrice.multiply(new BigDecimal("0.3")).setScale(0, RoundingMode.HALF_UP);
            remainingAmount = totalPrice.subtract(depositAmount).max(BigDecimal.ZERO);
        }

        BigDecimal initialPaidAmount = BigDecimal.ZERO;

        String bookingCode;
        Booking booking;
        boolean isReusing = reusablePending != null;
        if (isReusing) {
            booking = reusablePending;
            bookingCode = booking.getBookingCode();
            String qrContent = "SMARTTRAVEL-E-TICKET|" + bookingCode + "|" + tour.getTitle() + "|GUESTS:" + totalGuests;
            booking.setTourSchedule(resolvedSchedule);
            booking.setDepartureDate(departureDate);
            booking.setNumberOfAdults(numAdults);
            booking.setNumberOfChildren(numChildren);
            booking.setAdultPrice(adultPrice);
            booking.setChildPrice(childPrice);
            booking.setVoucherCode(normalizedVoucherCode);
            booking.setDiscountAmount(discountAmount);
            booking.setTotalPrice(totalPrice);
            booking.setIsDeposit(isDeposit);
            booking.setDepositAmount(depositAmount);
            booking.setRemainingAmount(remainingAmount);
            booking.setPaidAmount(initialPaidAmount);
            booking.setRefundedAmount(BigDecimal.ZERO);
            booking.setHiddenByCustomer(false);
            booking.setSingleRoomSurcharge(singleRoomCount > 0);
            booking.setSingleRoomCount(singleRoomCount);
            booking.setSingleRoomSurchargeAmount(surchargeAmount);
            booking.setRoomAllocation(request.getRoomAllocation());
            booking.setHoldExpiresAt(holdExpiresAt);
            booking.setContactName(request.getContactName() != null ? request.getContactName() : user.getFullName());
            booking.setContactEmail(request.getContactEmail() != null ? request.getContactEmail() : user.getEmail());
            booking.setContactPhone(request.getContactPhone() != null ? request.getContactPhone() : user.getPhone());
            booking.setNotes(request.getNote());
            booking.setVisaOptIn(visaOptIn);
            booking.setVisaFee(visaFeeTotal);
            booking.setConsularFee(consularFeeTotal);
            booking.setVisaDeadline(visaDeadline);
            booking.setQrCodeUrl("https://api.qrserver.com/v1/create-qr-code/?size=250x250&data=" + URLEncoder.encode(qrContent, StandardCharsets.UTF_8));
        } else {
            bookingCode = (request.getBookingCode() != null && !request.getBookingCode().trim().isEmpty())
                    ? request.getBookingCode().trim().toUpperCase()
                    : "BK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            String qrContent = "SMARTTRAVEL-E-TICKET|" + bookingCode + "|" + tour.getTitle() + "|GUESTS:" + totalGuests;

            booking = Booking.builder()
                    .bookingCode(bookingCode)
                    .user(user)
                    .tour(tour)
                    .tourSchedule(resolvedSchedule)
                    .departureDate(departureDate)
                    .numberOfAdults(numAdults)
                    .numberOfChildren(numChildren)
                    .adultPrice(adultPrice)
                    .childPrice(childPrice)
                    .voucherCode(normalizedVoucherCode)
                    .discountAmount(discountAmount)
                    .totalPrice(totalPrice)
                    .isDeposit(isDeposit)
                    .depositAmount(depositAmount)
                    .remainingAmount(remainingAmount)
                    .paidAmount(initialPaidAmount)
                    .refundedAmount(BigDecimal.ZERO)
                    .hiddenByCustomer(false)
                    .singleRoomSurcharge(singleRoomCount > 0)
                    .singleRoomCount(singleRoomCount)
                    .singleRoomSurchargeAmount(surchargeAmount)
                    .roomAllocation(request.getRoomAllocation())
                    .holdExpiresAt(holdExpiresAt)
                    .status(initialStatus)
                    .contactName(request.getContactName() != null ? request.getContactName() : user.getFullName())
                    .contactEmail(request.getContactEmail() != null ? request.getContactEmail() : user.getEmail())
                    .contactPhone(request.getContactPhone() != null ? request.getContactPhone() : user.getPhone())
                    .notes(request.getNote())
                    .visaOptIn(visaOptIn)
                    .visaFee(visaFeeTotal)
                    .consularFee(consularFeeTotal)
                    .visaDeadline(visaDeadline)
                    .qrCodeUrl("https://api.qrserver.com/v1/create-qr-code/?size=250x250&data=" + URLEncoder.encode(qrContent, StandardCharsets.UTF_8))
                    .build();
        }

        Booking saved = bookingRepository.save(booking);

        // P1-04: Đồng bộ lượt sử dụng Voucher chính xác kể cả khi đổi mã trên đơn PENDING tái sử dụng
        if (!isReusing) {
            if (normalizedVoucherCode != null) {
                voucherService.incrementUsedCount(normalizedVoucherCode);
            }
        } else {
            String oldCode = previousVoucherCode != null && !previousVoucherCode.trim().isEmpty()
                    ? previousVoucherCode.trim().toUpperCase()
                    : null;
            if (!Objects.equals(oldCode, normalizedVoucherCode)) {
                if (oldCode != null) {
                    voucherService.decrementUsedCount(oldCode);
                }
                if (normalizedVoucherCode != null) {
                    voucherService.incrementUsedCount(normalizedVoucherCode);
                }
            }
        }

        // P1-11: Không tạo hồ sơ Visa khi đơn mới PENDING chưa thanh toán (hồ sơ Visa sẽ tự khởi tạo khi đơn chuyển DEPOSITED/PAID)
        if (!visaOptIn) {
            Optional<VisaApplication> existingVisaApp = visaApplicationRepository.findByBookingId(saved.getId());
            if (existingVisaApp.isPresent()) {
                VisaApplication appToRemove = existingVisaApp.get();
                if (appToRemove.getStatus() == VisaApplicationStatus.PENDING_DOCS
                        && (appToRemove.getDocuments() == null || appToRemove.getDocuments().isEmpty())) {
                    saved.setVisaApplication(null);
                    visaApplicationRepository.delete(appToRemove);
                }
            }
        }

        return mapToResponse(saved);
    }

    @Override
    public List<BookingResponse> getMyBookings(String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User", "email", userEmail));

        return bookingRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .filter(b -> !Boolean.TRUE.equals(b.getHiddenByCustomer()))
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Override
    public List<BookingResponse> getAllBookings() {
        return bookingRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Override
    public BookingResponse getBookingById(Long id, String userEmail) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));
        if (userEmail != null && !userEmail.isBlank()) {
            User currentUser = userRepository.findByEmail(userEmail)
                    .orElseThrow(() -> new ResourceNotFoundException("User", "email", userEmail));
            boolean isAdmin = hasRole(currentUser, RoleEnum.ROLE_ADMIN);
            boolean isOwner = booking.getUser() != null && booking.getUser().getId().equals(currentUser.getId());
            boolean isTourVendor = booking.getTour() != null
                    && booking.getTour().getVendor() != null
                    && booking.getTour().getVendor().getId().equals(currentUser.getId());
            if (!isAdmin && !isOwner && !isTourVendor) {
                throw new ForbiddenException("Bạn không có quyền xem đơn đặt tour này.");
            }
        }
        return mapToResponse(booking);
    }

    @Override
    @Transactional
    public BookingResponse cancelBooking(Long id, String userEmail) {
        User currentUser = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User", "email", userEmail));

        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));

        // LỖI-04: Kiểm tra quyền sở hữu đơn đặt tour trước khi cho phép hủy
        boolean isAdmin = hasRole(currentUser, RoleEnum.ROLE_ADMIN);
        boolean isOwner = booking.getUser() != null && booking.getUser().getId().equals(currentUser.getId());
        boolean isTourVendor = booking.getTour() != null
                && booking.getTour().getVendor() != null
                && booking.getTour().getVendor().getId().equals(currentUser.getId());
        if (!isOwner && !isAdmin && !isTourVendor) {
            throw new ForbiddenException("Bạn không có quyền hủy đơn đặt tour của người dùng khác.");
        }

        if (booking.getStatus() == BookingStatus.COMPLETED || booking.getStatus() == BookingStatus.CHECKED_IN) {
            throw new BadRequestException("Không thể hủy tour đã check-in hoặc đã hoàn thành");
        }
        if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REFUNDED) {
            throw new BadRequestException("Đơn hàng này đã được hủy trước đó.");
        }

        // LỖI-06: Bảo toàn số tiền khách đã thực thanh toán/đặt cọc trước khi chuyển trạng thái CANCELLED
        BookingStatus previousStatus = booking.getStatus();
        Payment payment = paymentRepository.findByBookingId(booking.getId()).orElse(booking.getPayment());
        BigDecimal effectivePaid = BookingFinancialUtils.getEffectivePaidAmount(booking, payment);
        BigDecimal currentRefunded = BookingFinancialUtils.getEffectiveRefundedAmount(booking);

        booking.setPaidAmount(effectivePaid);
        booking.setRefundedAmount(currentRefunded);
        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(LocalDateTime.now());
        booking.setCancelledBy(isOwner ? "CUSTOMER" : (isAdmin ? "ADMIN" : "VENDOR"));
        if (booking.getCancellationReason() == null || booking.getCancellationReason().isBlank()) {
            booking.setCancellationReason(effectivePaid.compareTo(BigDecimal.ZERO) > 0
                    ? "Khách hàng hủy đơn sau khi đã thanh toán/đặt cọc (theo chính sách hủy tour)"
                    : "Khách hàng hủy đơn chờ thanh toán");
        }

        // P1-11: Dọn hồ sơ Visa rỗng nếu đơn bị hủy khi chưa thanh toán
        if (previousStatus == BookingStatus.PENDING) {
            VisaApplication visaApp = booking.getVisaApplication();
            if (visaApp != null && visaApp.getStatus() == VisaApplicationStatus.PENDING_DOCS
                    && (visaApp.getDocuments() == null || visaApp.getDocuments().isEmpty())) {
                booking.setVisaApplication(null);
            }
        }

        Booking updated = bookingRepository.save(booking);
        restoreBookingSeats(updated);
        PaymentServiceImpl.evictPaymentCache(updated.getBookingCode());

        // P1-04: Hoàn trả lượt dùng Voucher nếu hủy đơn PENDING chưa thanh toán
        if (previousStatus == BookingStatus.PENDING && updated.getVoucherCode() != null && !updated.getVoucherCode().isBlank()) {
            voucherService.decrementUsedCount(updated.getVoucherCode());
        }

        // LỖI-07: Chỉ gửi email xác nhận hủy đơn cho các đơn đã phát sinh thanh toán/đặt cọc (tránh spam với đơn PENDING chưa trả tiền)
        if (effectivePaid.compareTo(BigDecimal.ZERO) > 0) {
            initializeBookingAssociations(updated);
            emailService.sendBookingCancellationOrRefundEmail(
                    updated,
                    effectivePaid,
                    currentRefunded,
                    updated.getCancellationReason(),
                    false
            );
        }

        return mapToResponse(updated);
    }

    @Override
    @Transactional
    public BookingResponse hideBookingForCustomer(Long id, String userEmail) {
        User currentUser = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User", "email", userEmail));

        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));

        boolean isOwner = booking.getUser() != null && booking.getUser().getId().equals(currentUser.getId());
        if (!isOwner) {
            throw new ForbiddenException("Bạn chỉ có thể ẩn đơn đặt tour thuộc tài khoản của chính mình.");
        }

        BookingStatus st = booking.getStatus();
        if (st != BookingStatus.COMPLETED && st != BookingStatus.CANCELLED && st != BookingStatus.REFUNDED) {
            throw new BadRequestException("Chỉ có thể ẩn khỏi lịch sử các đơn đã hoàn thành hoặc đã hủy/hoàn tiền.");
        }

        booking.setHiddenByCustomer(true);
        Booking updated = bookingRepository.save(booking);
        return mapToResponse(updated);
    }

    @Override
    @Transactional
    public BookingResponse refundBooking(Long id, Integer refundPercent, BigDecimal refundAmount, String reason, String actorEmail) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));

        if (actorEmail != null && !actorEmail.isBlank()) {
            User actor = userRepository.findByEmail(actorEmail)
                    .orElseThrow(() -> new ResourceNotFoundException("User", "email", actorEmail));
            boolean isAdmin = hasRole(actor, RoleEnum.ROLE_ADMIN);
            boolean isTourVendor = booking.getTour() != null
                    && booking.getTour().getVendor() != null
                    && booking.getTour().getVendor().getId().equals(actor.getId());
            if (!isAdmin && !isTourVendor) {
                throw new ForbiddenException("Bạn không có quyền xử lý hoàn tiền cho đơn hàng thuộc đại lý khác.");
            }
        }

        if (booking.getStatus() == BookingStatus.REFUNDED) {
            throw new BadRequestException("Đơn hàng này đã được xử lý hoàn tiền trước đó.");
        }
        if (booking.getStatus() != BookingStatus.CANCELLED) {
            throw new BadRequestException("Chỉ có thể xử lý hoàn tiền cho đơn hàng ở trạng thái Đã hủy (CANCELLED).");
        }

        Payment payment = paymentRepository.findByBookingId(booking.getId()).orElse(booking.getPayment());
        BigDecimal effectivePaid = BookingFinancialUtils.getEffectivePaidAmount(booking, payment);

        BigDecimal computedRefund;
        if (refundAmount != null) {
            computedRefund = refundAmount.max(BigDecimal.ZERO).min(effectivePaid);
        } else {
            int pct = refundPercent != null ? Math.max(0, Math.min(100, refundPercent)) : 100;
            computedRefund = effectivePaid
                    .multiply(BigDecimal.valueOf(pct))
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
        }

        booking.setPaidAmount(effectivePaid);
        booking.setRefundedAmount(computedRefund);
        booking.setStatus(BookingStatus.REFUNDED);
        if (booking.getCancelledAt() == null) {
            booking.setCancelledAt(LocalDateTime.now());
        }
        String resolvedReason = (reason != null && !reason.isBlank())
                ? reason.trim()
                : (refundPercent != null
                        ? "Đại lý xác nhận xử lý hoàn tiền " + Math.max(0, Math.min(100, refundPercent)) + "% số tiền thực thu theo chính sách hủy tour"
                        : "Đại lý xác nhận xử lý hoàn tiền theo chính sách hủy tour");
        booking.setCancellationReason(resolvedReason);

        if (payment != null && computedRefund.compareTo(BigDecimal.ZERO) > 0 && computedRefund.compareTo(effectivePaid) >= 0) {
            payment.setPaymentStatus(PaymentStatus.REFUNDED);
            paymentRepository.save(payment);
        }

        Booking updated = bookingRepository.save(booking);
        PaymentServiceImpl.evictPaymentCache(updated.getBookingCode());

        // LỖI-07: Gửi email xác nhận hoàn tiền cho khách hàng
        initializeBookingAssociations(updated);
        emailService.sendBookingCancellationOrRefundEmail(
                updated,
                effectivePaid,
                computedRefund,
                resolvedReason,
                true
        );

        return mapToResponse(updated);
    }

    @Override
    @Transactional
    public BookingResponse checkInBooking(Long id, boolean collectRemainingDeposit, String actorEmail) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));

        if (actorEmail != null && !actorEmail.isBlank()) {
            User actor = userRepository.findByEmail(actorEmail)
                    .orElseThrow(() -> new ResourceNotFoundException("User", "email", actorEmail));
            boolean isAdmin = hasRole(actor, RoleEnum.ROLE_ADMIN);
            boolean isTourVendor = booking.getTour() != null
                    && booking.getTour().getVendor() != null
                    && booking.getTour().getVendor().getId().equals(actor.getId());
            if (!isAdmin && !isTourVendor) {
                throw new ForbiddenException("Bạn không có quyền check-in đơn đặt tour thuộc đại lý khác.");
            }
        }

        BookingStatus current = booking.getStatus();
        if (current == BookingStatus.CANCELLED || current == BookingStatus.REFUNDED) {
            throw new BadRequestException("Đơn hàng đã bị hủy/hoàn tiền, không thể thực hiện check-in.");
        }
        if (current == BookingStatus.PENDING) {
            throw new BadRequestException("Đơn hàng chưa thanh toán, không thể thực hiện check-in.");
        }
        if (current == BookingStatus.CHECKED_IN) {
            throw new BadRequestException("Đơn hàng đã được check-in trước đó.");
        }
        if (current == BookingStatus.COMPLETED) {
            throw new BadRequestException("Đơn hàng đã hoàn thành chuyến đi trước đó.");
        }

        if (current == BookingStatus.DEPOSITED) {
            if (!collectRemainingDeposit) {
                throw new BadRequestException("Khách hàng mới đặt cọc 30%. Vui lòng xác nhận đã thu đủ 70% còn lại trước khi Check-in.");
            }
            booking.setRemainingAmount(BigDecimal.ZERO);
            booking.setIsDeposit(false);
            booking.setPaidAmount(booking.getTotalPrice());
        } else if (booking.getPaidAmount() == null || booking.getPaidAmount().compareTo(BigDecimal.ZERO) <= 0) {
            booking.setPaidAmount(booking.getTotalPrice());
        }

        booking.setStatus(BookingStatus.CHECKED_IN);
        Booking updated = bookingRepository.save(booking);
        return mapToResponse(updated);
    }

    @Override
    @Transactional
    public BookingResponse updateBookingStatus(Long id, BookingStatus status) {
        return updateBookingStatus(id, status, null, null);
    }

    @Override
    @Transactional
    public BookingResponse updateBookingStatus(Long id, BookingStatus status, String reason, String actorEmail) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "id", id));

        String actorRole = "VENDOR";
        if (actorEmail != null && !actorEmail.isBlank()) {
            User actor = userRepository.findByEmail(actorEmail)
                    .orElseThrow(() -> new ResourceNotFoundException("User", "email", actorEmail));
            boolean isAdmin = hasRole(actor, RoleEnum.ROLE_ADMIN);
            boolean isTourVendor = booking.getTour() != null
                    && booking.getTour().getVendor() != null
                    && booking.getTour().getVendor().getId().equals(actor.getId());
            if (!isAdmin && !isTourVendor) {
                throw new ForbiddenException("Bạn không có quyền cập nhật trạng thái đơn đặt tour của đại lý khác.");
            }
            actorRole = isAdmin ? "ADMIN" : "VENDOR";
        }

        BookingStatus previous = booking.getStatus();
        if (status == BookingStatus.CANCELLED && (previous == BookingStatus.CHECKED_IN || previous == BookingStatus.COMPLETED)) {
            throw new BadRequestException("Không thể hủy đơn đã check-in hoặc đã hoàn thành.");
        }

        Payment payment = paymentRepository.findByBookingId(booking.getId()).orElse(booking.getPayment());
        BigDecimal effectivePaid = BookingFinancialUtils.getEffectivePaidAmount(booking, payment);

        if (status == BookingStatus.CANCELLED) {
            booking.setPaidAmount(effectivePaid);
            if (booking.getRefundedAmount() == null) {
                booking.setRefundedAmount(BigDecimal.ZERO);
            }
            if (booking.getCancelledAt() == null) {
                booking.setCancelledAt(LocalDateTime.now());
            }
            booking.setCancelledBy(actorRole);
            if (reason != null && !reason.isBlank()) {
                booking.setCancellationReason(reason.trim());
            } else if (booking.getCancellationReason() == null || booking.getCancellationReason().isBlank()) {
                booking.setCancellationReason("Đại lý / Quản trị viên thông báo hủy đơn đặt tour (Khách hàng được hoàn 100% số tiền đã thanh toán)");
            }
        } else if (status == BookingStatus.PAID || status == BookingStatus.CONFIRMED || status == BookingStatus.COMPLETED) {
            if (booking.getPaidAmount() == null || booking.getPaidAmount().compareTo(booking.getTotalPrice()) < 0) {
                booking.setPaidAmount(booking.getTotalPrice());
            }
        }

        booking.setStatus(status);
        Booking updated = bookingRepository.save(booking);

        if (status == BookingStatus.CANCELLED && previous != BookingStatus.CANCELLED && previous != BookingStatus.REFUNDED) {
            restoreBookingSeats(updated);
            PaymentServiceImpl.evictPaymentCache(updated.getBookingCode());
            if (previous == BookingStatus.PENDING && updated.getVoucherCode() != null && !updated.getVoucherCode().isBlank()) {
                voucherService.decrementUsedCount(updated.getVoucherCode());
            }
            initializeBookingAssociations(updated);
            emailService.sendBookingCancellationOrRefundEmail(
                    updated,
                    effectivePaid,
                    BookingFinancialUtils.getEffectiveRefundedAmount(updated),
                    updated.getCancellationReason(),
                    false
            );
        }

        return mapToResponse(updated);
    }

    private boolean hasRole(User user, RoleEnum role) {
        return user != null && user.getRoles() != null
                && user.getRoles().stream().anyMatch(r -> r.getName() == role);
    }

    private void initializeBookingAssociations(Booking booking) {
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
    }

    private void restoreBookingSeats(Booking booking) {
        int guests = (booking.getNumberOfAdults() != null ? booking.getNumberOfAdults() : 0)
                + (booking.getNumberOfChildren() != null ? booking.getNumberOfChildren() : 0);
        if (guests <= 0) return;

        if (booking.getTour() != null && booking.getTour().getRemainingSeats() != null) {
            Tour tour = booking.getTour();
            tour.setRemainingSeats(tour.getRemainingSeats() + guests);
            tourRepository.save(tour);
        }

        TourSchedule schedule = booking.getTourSchedule();
        if (schedule == null && booking.getTour() != null && booking.getDepartureDate() != null) {
            schedule = tourScheduleRepository.findFirstByTourIdAndStartDate(
                    booking.getTour().getId(), booking.getDepartureDate()).orElse(null);
        }
        int singleRooms = booking.getSingleRoomCount() != null ? booking.getSingleRoomCount() : 0;
        if (schedule != null) {
            if (schedule.getBookedCount() != null) {
                schedule.setBookedCount(Math.max(0, schedule.getBookedCount() - guests));
            }
            if (singleRooms > 0 && schedule.getBookedSingleRooms() != null) {
                schedule.setBookedSingleRooms(Math.max(0, schedule.getBookedSingleRooms() - singleRooms));
            }
            tourScheduleRepository.save(schedule);
        }
    }

    @Override
    public BigDecimal validateAndCalculateVoucher(String voucherCode, BigDecimal originalTotal) {
        Map<String, Object> result = voucherService.validateAndCalculateVoucher(voucherCode, originalTotal);
        Object discount = result.get("discountAmount");
        if (discount instanceof BigDecimal) {
            return (BigDecimal) discount;
        } else if (discount instanceof Number) {
            return BigDecimal.valueOf(((Number) discount).doubleValue());
        }
        return BigDecimal.ZERO;
    }

    private BookingResponse mapToResponse(Booking b) {
        Tour tour = b.getTour();
        VisaTemplate tpl = tour != null ? tour.getVisaTemplate() : null;
        boolean requiresVisa = tpl != null
                || (tour != null && tour.getId() != null && visaRequirementRepository.existsByTourId(tour.getId()))
                || Boolean.TRUE.equals(b.getVisaOptIn());
        boolean visaOptIn = Boolean.TRUE.equals(b.getVisaOptIn());

        LocalDate depDate = b.getDepartureDate();
        if (depDate == null && b.getTourSchedule() != null) {
            depDate = b.getTourSchedule().getStartDate();
        }

        LocalDate computedDeadline = b.getVisaDeadline();
        if (computedDeadline == null && visaOptIn && depDate != null) {
            int proc = tpl != null && tpl.getProcessingDays() != null ? tpl.getProcessingDays() : 10;
            int buf = tpl != null && tpl.getBufferDays() != null ? tpl.getBufferDays() : 3;
            computedDeadline = depDate.minusDays(proc + buf);
        }

        BigDecimal effectivePaid = BookingFinancialUtils.getEffectivePaidAmount(b);
        BigDecimal effectiveRefunded = BookingFinancialUtils.getEffectiveRefundedAmount(b);

        LocalDateTime effectiveHoldExpiresAt = b.getHoldExpiresAt() != null
                ? b.getHoldExpiresAt()
                : (b.getCreatedAt() != null ? b.getCreatedAt().plusMinutes(3) : null);
        Long holdExpiresAtEpochMs = effectiveHoldExpiresAt != null
                ? effectiveHoldExpiresAt.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                : null;
        Long remainingHoldSeconds = null;
        if (b.getStatus() == BookingStatus.PENDING && effectiveHoldExpiresAt != null) {
            long secs = java.time.Duration.between(LocalDateTime.now(), effectiveHoldExpiresAt).getSeconds();
            remainingHoldSeconds = Math.max(0L, secs);
        }

        return BookingResponse.builder()
                .id(b.getId())
                .bookingCode(b.getBookingCode())
                .tourId(tour != null ? tour.getId() : null)
                .tourTitle(tour != null ? tour.getTitle() : null)
                .tourThumbnailUrl(tour != null ? tour.getThumbnailUrl() : null)
                .tourCode(tour != null ? tour.getTourCode() : null)
                .tourCategory(tour != null ? tour.getCategory() : null)
                .durationDays(tour != null ? tour.getDurationDays() : null)
                .durationNights(tour != null ? tour.getDurationNights() : null)
                .departureLocation(tour != null ? tour.getDepartureLocation() : null)
                .departureDate(depDate)
                .tourScheduleId(b.getTourSchedule() != null ? b.getTourSchedule().getId() : null)
                .endDate(b.getTourSchedule() != null ? b.getTourSchedule().getEndDate() : null)
                .userId(b.getUser() != null ? b.getUser().getId() : null)
                .userName(b.getUser() != null ? b.getUser().getFullName() : null)
                .numberOfAdults(b.getNumberOfAdults())
                .numberOfChildren(b.getNumberOfChildren())
                .adultPrice(b.getAdultPrice())
                .childPrice(b.getChildPrice())
                .voucherCode(b.getVoucherCode())
                .discountAmount(b.getDiscountAmount())
                .totalPrice(b.getTotalPrice())
                .status(b.getStatus())
                .contactName(b.getContactName())
                .contactEmail(b.getContactEmail())
                .contactPhone(b.getContactPhone())
                .singleRoomSurcharge(b.getSingleRoomSurcharge())
                .singleRoomCount(b.getSingleRoomCount() != null ? b.getSingleRoomCount() : 0)
                .singleRoomSurchargeAmount(b.getSingleRoomSurchargeAmount())
                .roomAllocation(b.getRoomAllocation())
                .holdExpiresAt(effectiveHoldExpiresAt)
                .holdExpiresAtEpochMs(holdExpiresAtEpochMs)
                .remainingHoldSeconds(remainingHoldSeconds)
                .isDeposit(b.getIsDeposit())
                .depositAmount(b.getDepositAmount())
                .remainingAmount(b.getRemainingAmount())
                .paidAmount(effectivePaid)
                .refundedAmount(effectiveRefunded)
                .hiddenByCustomer(Boolean.TRUE.equals(b.getHiddenByCustomer()))
                .cancelledAt(b.getCancelledAt())
                .cancellationReason(b.getCancellationReason())
                .cancelledBy(b.getCancelledBy())
                .notes(b.getNotes())
                .vendorId(tour != null && tour.getVendor() != null ? tour.getVendor().getId() : null)
                .vendorName(tour != null && tour.getVendor() != null ? tour.getVendor().getFullName() : null)
                .qrCodeUrl(b.getQrCodeUrl())
                .requiresVisa(requiresVisa)
                .visaOptIn(visaOptIn)
                .visaFee(b.getVisaFee())
                .consularFee(b.getConsularFee())
                .visaDeadline(visaOptIn ? computedDeadline : null)
                .createdAt(b.getCreatedAt())
                .build();
    }

    @Override
    @Transactional
    public String resendETicket(String bookingCode, String targetEmail) {
        return resendETicket(bookingCode, targetEmail, null);
    }

    @Override
    @Transactional
    public String resendETicket(String bookingCode, String targetEmail, String actorEmail) {
        if (bookingCode == null || bookingCode.isBlank()) {
            throw new BadRequestException("Mã vé / đơn hàng không hợp lệ");
        }
        String cleanCode = bookingCode.trim().replaceAll("\\s+", "").toUpperCase();
        Booking booking = bookingRepository.findByBookingCode(cleanCode)
                .or(() -> !cleanCode.contains("-") && cleanCode.startsWith("BK") ? bookingRepository.findByBookingCode("BK-" + cleanCode.substring(2)) : Optional.empty())
                .or(() -> cleanCode.contains("-") ? bookingRepository.findByBookingCode(cleanCode.replace("-", "")) : Optional.empty())
                .orElseThrow(() -> new ResourceNotFoundException("Booking", "bookingCode", cleanCode));

        // LỖI-07: Chặn gửi lại Vé QR E-Ticket đối với đơn đã hủy hoặc đã hoàn tiền để vô hiệu hóa mã check-in
        if (booking.getStatus() == BookingStatus.CANCELLED || booking.getStatus() == BookingStatus.REFUNDED) {
            throw new BadRequestException("Đơn hàng đã hủy hoặc đã hoàn tiền, không thể gửi lại vé điện tử E-Ticket.");
        }

        // P0-04: Chỉ chủ đơn, đại lý phụ trách tour hoặc Admin mới được gửi lại vé điện tử / cập nhật contactEmail
        if (actorEmail != null && !actorEmail.isBlank()) {
            boolean isOwner = booking.getUser() != null && booking.getUser().getEmail() != null
                    && booking.getUser().getEmail().equalsIgnoreCase(actorEmail);
            boolean isTourVendor = booking.getTour() != null && booking.getTour().getVendor() != null
                    && booking.getTour().getVendor().getEmail() != null
                    && booking.getTour().getVendor().getEmail().equalsIgnoreCase(actorEmail);
            boolean isAdmin = userRepository.findByEmail(actorEmail)
                    .map(u -> hasRole(u, RoleEnum.ROLE_ADMIN))
                    .orElse(false);
            if (!isOwner && !isTourVendor && !isAdmin) {
                throw new ForbiddenException("Bạn không có quyền gửi lại vé điện tử cho đơn đặt tour của người dùng khác.");
            }
            if (targetEmail != null && targetEmail.contains("@")) {
                booking.setContactEmail(targetEmail.trim());
                bookingRepository.save(booking);
            }
        }

        try {
            if (booking.getTour() != null) {
                booking.getTour().getTitle();
                booking.getTour().getTourCode();
            }
            if (booking.getUser() != null) {
                booking.getUser().getFullName();
                booking.getUser().getEmail();
            }
            if (booking.getTourSchedule() != null) {
                booking.getTourSchedule().getStartDate();
            }
        } catch (Exception ignored) {}

        if (emailService.isEmailUnconfigured()) {
            throw new BadRequestException("Hệ thống chưa cấu hình dịch vụ gửi email (BREVO_API_KEY/BREVO_SENDER_EMAIL hoặc SPRING_MAIL_USERNAME/SPRING_MAIL_PASSWORD). Vui lòng cấu hình rồi thử lại.");
        }

        Payment payment = paymentRepository.findByBookingId(booking.getId()).orElse(booking.getPayment());
        emailService.sendETicketEmail(booking, payment);

        String destinationEmail = booking.getContactEmail();
        return "Đã gửi lại vé điện tử E-Ticket về hòm thư " + destinationEmail + " thành công! Quý khách vui lòng kiểm tra hộp thư đến (Inbox) hoặc Thư rác (Spam).";
    }

    @Override
    public void resendETicket(String bookingCode) {
        resendETicket(bookingCode, null);
    }

    @Override
    @Transactional
    public int resetBookings(String vendorEmail) {
        List<Booking> targets;
        if (vendorEmail == null) {
            targets = bookingRepository.findAll();
        } else {
            User vendor = userRepository.findByEmail(vendorEmail)
                    .orElseThrow(() -> new ResourceNotFoundException("User", "email", vendorEmail));
            targets = bookingRepository.findByTourVendorId(vendor.getId());
        }

        for (Booking b : targets) {
            if (b.getStatus() != BookingStatus.CANCELLED && b.getStatus() != BookingStatus.REFUNDED) {
                restoreBookingSeats(b);
            }
        }

        bookingRepository.deleteAll(targets);

        // Xóa mốc đã quyết toán của Vendor liên quan khi reset doanh thu về 0đ
        if (vendorEmail == null) {
            List<User> allUsers = userRepository.findAll();
            for (User u : allUsers) {
                if (u.getSettledGrossAmount() != null || u.getLastSettledAt() != null) {
                    u.setSettledGrossAmount(null);
                    u.setLastSettledAt(null);
                    userRepository.save(u);
                }
            }
        } else {
            userRepository.findByEmail(vendorEmail).ifPresent(v -> {
                v.setSettledGrossAmount(null);
                v.setLastSettledAt(null);
                userRepository.save(v);
            });
        }
        return targets.size();
    }
}
