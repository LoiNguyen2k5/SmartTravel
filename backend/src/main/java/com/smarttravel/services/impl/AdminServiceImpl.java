package com.smarttravel.services.impl;

import com.smarttravel.dto.request.TourModerationRequest;
import com.smarttravel.dto.response.*;
import com.smarttravel.entities.*;
import com.smarttravel.enums.BookingStatus;

import com.smarttravel.enums.RoleEnum;
import com.smarttravel.enums.TourStatus;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.*;
import com.smarttravel.services.AdminService;
import com.smarttravel.utils.BookingFinancialUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminServiceImpl implements AdminService {

    private final UserRepository userRepository;
    private final TourRepository tourRepository;
    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final DestinationRepository destinationRepository;

    private static final double DEFAULT_COMMISSION_RATE = 10.0; // 10%
    private static final double DEFAULT_GATEWAY_FEE_RATE = 1.5; // 1.5% phí cổng thanh toán -> Vendor thực nhận 88.5%

    private boolean isRevenueBooking(Booking b) {
        return getRecognizedRevenue(b).compareTo(BigDecimal.ZERO) > 0;
    }

    private boolean isActivePaidBooking(Booking b) {
        if (b == null || b.getStatus() == null) return false;
        return b.getStatus() == BookingStatus.CONFIRMED
                || b.getStatus() == BookingStatus.COMPLETED
                || b.getStatus() == BookingStatus.CHECKED_IN
                || b.getStatus() == BookingStatus.PAID
                || b.getStatus() == BookingStatus.DEPOSITED;
    }

    private BigDecimal getRecognizedRevenue(Booking b) {
        return BookingFinancialUtils.getRecognizedRevenue(b);
    }

    @Override
    public AdminStatsResponse getDashboardAnalytics() {
        List<User> allUsers = userRepository.findAll();
        long totalUsers = allUsers.size();
        long totalVendors = allUsers.stream()
                .filter(u -> u.getRoles() != null && u.getRoles().stream().anyMatch(r -> r.getName() == RoleEnum.ROLE_VENDOR))
                .count();
        long totalCustomers = allUsers.stream()
                .filter(u -> u.getRoles() != null && u.getRoles().stream().anyMatch(r -> r.getName() == RoleEnum.ROLE_USER))
                .count();

        long totalActiveTours = tourRepository.countByStatus(TourStatus.ACTIVE);
        long totalPendingTours = tourRepository.countByStatus(TourStatus.PENDING_APPROVAL);

        List<Booking> allBookings = bookingRepository.findAllByOrderByCreatedAtDesc();
        long totalBookings = allBookings.size();
        List<Booking> revenueBookingsList = allBookings.stream()
                .filter(this::isRevenueBooking)
                .collect(Collectors.toList());
        long successfulBookings = allBookings.stream()
                .filter(this::isActivePaidBooking)
                .count();
        long cancelledBookings = allBookings.stream()
                .filter(b -> b.getStatus() == BookingStatus.CANCELLED || b.getStatus() == BookingStatus.REFUNDED)
                .count();

        Map<Long, BigDecimal> vendorGrossMap = new HashMap<>();
        for (Booking b : revenueBookingsList) {
            if (b.getTour() != null && b.getTour().getVendor() != null) {
                Long vid = b.getTour().getVendor().getId();
                vendorGrossMap.merge(vid, getRecognizedRevenue(b), BigDecimal::add);
            }
        }
        long settledVendors = allUsers.stream()
                .filter(u -> u.getRoles() != null && u.getRoles().stream().anyMatch(r -> r.getName() == RoleEnum.ROLE_VENDOR))
                .filter(v -> isVendorSettled(v, vendorGrossMap.getOrDefault(v.getId(), BigDecimal.ZERO)))
                .count();

        BigDecimal totalGrossRevenue = revenueBookingsList.stream()
                .map(this::getRecognizedRevenue)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalPlatformCommission = totalGrossRevenue
                .multiply(BigDecimal.valueOf(DEFAULT_COMMISSION_RATE / 100.0))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalGatewayFee = totalGrossRevenue
                .multiply(BigDecimal.valueOf(DEFAULT_GATEWAY_FEE_RATE / 100.0))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalNetVendorPayout = totalGrossRevenue
                .subtract(totalPlatformCommission)
                .subtract(totalGatewayFee)
                .max(BigDecimal.ZERO);

        // Monthly revenue grouping (YYYY-MM)
        DateTimeFormatter monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM");
        Map<String, BigDecimal> monthlyRevenue = new TreeMap<>();
        for (Booking b : revenueBookingsList) {
            BigDecimal recognizedRev = getRecognizedRevenue(b);
            if (b.getCreatedAt() != null && recognizedRev != null) {
                String monthKey = b.getCreatedAt().format(monthFormatter);
                monthlyRevenue.put(monthKey, monthlyRevenue.getOrDefault(monthKey, BigDecimal.ZERO).add(recognizedRev));
            }
        }

        // Top destinations calculation (fetch once to avoid N+1)
        List<Destination> destinations = destinationRepository.findAll();
        List<Tour> allTours = tourRepository.findAll();
        List<Map<String, Object>> topDestinations = destinations.stream()
                .map(d -> {
                    long tourCount = allTours.stream()
                            .filter(t -> t.getDestination() != null && t.getDestination().getId().equals(d.getId()))
                            .count();
                    Map<String, Object> map = new HashMap<>();
                    map.put("id", d.getId());
                    map.put("name", d.getName());
                    map.put("city", d.getCity());
                    map.put("imageUrl", d.getImageUrl());
                    map.put("tourCount", tourCount);
                    return map;
                })
                .sorted((a, b) -> Long.compare((Long) b.get("tourCount"), (Long) a.get("tourCount")))
                .limit(5)
                .collect(Collectors.toList());

        // Recent 6 bookings
        List<BookingResponse> recentBookings = allBookings.stream()
                .limit(6)
                .map(this::mapToBookingResponse)
                .collect(Collectors.toList());

        return AdminStatsResponse.builder()
                .totalUsers(totalUsers)
                .totalVendors(totalVendors)
                .totalCustomers(totalCustomers)
                .totalActiveTours(totalActiveTours)
                .totalPendingTours(totalPendingTours)
                .totalBookings(totalBookings)
                .successfulBookings(successfulBookings)
                .cancelledBookings(cancelledBookings)
                .settledVendors(settledVendors)
                .totalGrossRevenue(totalGrossRevenue)
                .totalPlatformCommission(totalPlatformCommission)
                .defaultCommissionRate(DEFAULT_COMMISSION_RATE)
                .totalGatewayFee(totalGatewayFee)
                .defaultGatewayFeeRate(DEFAULT_GATEWAY_FEE_RATE)
                .totalNetVendorPayout(totalNetVendorPayout)
                .monthlyRevenue(monthlyRevenue)
                .topDestinations(topDestinations)
                .recentBookings(recentBookings)
                .build();
    }

    @Override
    @Transactional
    public UserResponse toggleUserStatus(Long userId, Boolean enabled) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));

        if (Boolean.FALSE.equals(user.getEmailVerified())) {
            throw new BadRequestException("Tài khoản này chưa xác thực mã OTP qua email, không thể mở khóa bỏ qua bước OTP.");
        }

        boolean targetStatus = enabled != null ? enabled : !Boolean.TRUE.equals(user.getEnabled());
        boolean isAdminAccount = user.getRoles() != null
                && user.getRoles().stream().anyMatch(r -> r.getName() == RoleEnum.ROLE_ADMIN);
        if (isAdminAccount && !targetStatus) {
            throw new BadRequestException("Không thể khóa tài khoản Quản trị viên (Admin) gốc của hệ thống.");
        }

        user.setEnabled(targetStatus);
        User updated = userRepository.save(user);

        Set<String> roleNames = updated.getRoles() != null
                ? updated.getRoles().stream().map(r -> r.getName().name()).collect(Collectors.toSet())
                : Set.of();

        return UserResponse.builder()
                .id(updated.getId())
                .fullName(updated.getFullName())
                .email(updated.getEmail())
                .phone(updated.getPhone())
                .avatarUrl(updated.getAvatarUrl())
                .enabled(updated.getEnabled())
                .emailVerified(!Boolean.FALSE.equals(updated.getEmailVerified()))
                .createdAt(updated.getCreatedAt())
                .roles(roleNames)
                .build();
    }

    @Override
    @Transactional
    public TourResponse moderateTour(Long tourId, TourModerationRequest request) {
        Tour tour = tourRepository.findById(tourId)
                .orElseThrow(() -> new ResourceNotFoundException("Tour", "id", tourId));

        // P1-07: Chuẩn hóa APPROVED -> ACTIVE để tour sau khi duyệt luôn hiển thị trong tìm kiếm công khai
        TourStatus targetStatus = request.getStatus() == TourStatus.APPROVED ? TourStatus.ACTIVE : request.getStatus();
        tour.setStatus(targetStatus);
        if (targetStatus == TourStatus.REJECTED) {
            String reason = request.getReason() != null && !request.getReason().isBlank()
                    ? request.getReason().trim()
                    : "Nội dung hoặc hình ảnh tour chưa đáp ứng tiêu chuẩn kiểm duyệt của Smart Travel.";
            tour.setRejectionReason(reason);
        } else if (targetStatus == TourStatus.ACTIVE) {
            tour.setRejectionReason(null);
        }
        Tour saved = tourRepository.save(tour);
        return mapToTourResponse(saved);
    }

    @Override
    public List<TourResponse> getAllToursForAdmin(TourStatus status) {
        List<Tour> tours;
        if (status != null) {
            tours = tourRepository.findByStatus(status);
        } else {
            tours = tourRepository.findAll();
        }
        return tours.stream().map(this::mapToTourResponse).collect(Collectors.toList());
    }

    @Override
    public List<PaymentResponse> getAllPayments() {
        return paymentRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(p -> PaymentResponse.builder()
                        .id(p.getId())
                        .bookingId(p.getBooking() != null ? p.getBooking().getId() : null)
                        .bookingCode(p.getBooking() != null ? p.getBooking().getBookingCode() : null)
                        .transactionId(p.getTransactionId())
                        .amount(p.getAmount())
                        .paymentMethod(p.getPaymentMethod())
                        .paymentStatus(p.getPaymentStatus())
                        .paymentTime(p.getPaymentTime())
                        .build())
                .collect(Collectors.toList());
    }

    @Override
    public List<VendorSettlementResponse> getVendorSettlements() {
        List<User> vendors = userRepository.findAll().stream()
                .filter(u -> u.getRoles() != null && u.getRoles().stream().anyMatch(r -> r.getName() == RoleEnum.ROLE_VENDOR))
                .collect(Collectors.toList());

        List<Booking> allBookings = bookingRepository.findAll();

        return vendors.stream()
                .map(vendor -> buildVendorSettlement(vendor, allBookings))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public VendorSettlementResponse settleVendor(Long vendorId) {
        User vendor = userRepository.findById(vendorId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor", "id", vendorId));
        List<Booking> allBookings = bookingRepository.findAll();
        BigDecimal grossRevenue = allBookings.stream()
                .filter(b -> b.getTour() != null && b.getTour().getVendor() != null && b.getTour().getVendor().getId().equals(vendor.getId()))
                .filter(this::isRevenueBooking)
                .map(this::getRecognizedRevenue)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        vendor.setSettledGrossAmount(grossRevenue);
        vendor.setLastSettledAt(LocalDateTime.now());
        userRepository.save(vendor);
        return buildVendorSettlement(vendor, allBookings);
    }

    private boolean isVendorSettled(User vendor, BigDecimal currentGrossRevenue) {
        if (vendor == null) return false;
        if (currentGrossRevenue == null || currentGrossRevenue.compareTo(BigDecimal.ZERO) <= 0) {
            return vendor.getLastSettledAt() != null;
        }
        return vendor.getSettledGrossAmount() != null
                && vendor.getSettledGrossAmount().compareTo(currentGrossRevenue) >= 0;
    }

    private VendorSettlementResponse buildVendorSettlement(User vendor, List<Booking> allBookings) {
        List<Tour> vendorTours = tourRepository.findByVendorId(vendor.getId());
        List<Booking> vendorBookings = allBookings.stream()
                .filter(b -> b.getTour() != null && b.getTour().getVendor() != null && b.getTour().getVendor().getId().equals(vendor.getId()))
                .collect(Collectors.toList());

        BigDecimal grossRevenue = vendorBookings.stream()
                .filter(this::isRevenueBooking)
                .map(this::getRecognizedRevenue)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal platformFee = grossRevenue.multiply(BigDecimal.valueOf(DEFAULT_COMMISSION_RATE / 100.0))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal gatewayFee = grossRevenue.multiply(BigDecimal.valueOf(DEFAULT_GATEWAY_FEE_RATE / 100.0))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal netPayout = grossRevenue.subtract(platformFee).subtract(gatewayFee).max(BigDecimal.ZERO);
        String status = isVendorSettled(vendor, grossRevenue) ? "SETTLED" : "PENDING";

        return VendorSettlementResponse.builder()
                .vendorId(vendor.getId())
                .vendorName(vendor.getFullName())
                .vendorEmail(vendor.getEmail())
                .vendorPhone(vendor.getPhone())
                .totalTours(vendorTours.size())
                .totalBookings(vendorBookings.size())
                .totalGrossRevenue(grossRevenue)
                .commissionRate(DEFAULT_COMMISSION_RATE)
                .platformFee(platformFee)
                .gatewayFeeRate(DEFAULT_GATEWAY_FEE_RATE)
                .gatewayFee(gatewayFee)
                .netPayout(netPayout)
                .settlementStatus(status)
                .build();
    }

    private TourResponse mapToTourResponse(Tour tour) {
        return TourResponse.builder()
                .id(tour.getId())
                .title(tour.getTitle())
                .description(tour.getDescription())
                .price(tour.getPrice())
                .childPrice(tour.getChildPrice())
                .durationDays(tour.getDurationDays())
                .durationNights(tour.getDurationNights())
                .departureLocation(tour.getDepartureLocation())
                .thumbnailUrl(tour.getThumbnailUrl())
                .tourCode(tour.getTourCode())
                .category(tour.getCategory())
                .includedServices(tour.getIncludedServices())
                .excludedServices(tour.getExcludedServices())
                .cancellationPolicy(tour.getCancellationPolicy())
                .itineraryDetails(tour.getItineraryDetails())
                .remainingSeats(tour.getRemainingSeats())
                .viewCount(tour.getViewCount())
                .status(tour.getStatus())
                .rejectionReason(tour.getRejectionReason())
                .vendorId(tour.getVendor() != null ? tour.getVendor().getId() : null)
                .vendorName(tour.getVendor() != null ? tour.getVendor().getFullName() : null)
                .destinationId(tour.getDestination() != null ? tour.getDestination().getId() : null)
                .destinationName(tour.getDestination() != null ? tour.getDestination().getName() : null)
                .build();
    }

    private BookingResponse mapToBookingResponse(Booking booking) {
        return BookingResponse.builder()
                .id(booking.getId())
                .bookingCode(booking.getBookingCode())
                .tourId(booking.getTour() != null ? booking.getTour().getId() : null)
                .tourTitle(booking.getTour() != null ? booking.getTour().getTitle() : null)
                .tourThumbnailUrl(booking.getTour() != null ? booking.getTour().getThumbnailUrl() : null)
                .tourCode(booking.getTour() != null ? booking.getTour().getTourCode() : null)
                .userId(booking.getUser() != null ? booking.getUser().getId() : null)
                .userName(booking.getUser() != null ? booking.getUser().getFullName() : null)
                .contactName(booking.getContactName())
                .contactEmail(booking.getContactEmail())
                .contactPhone(booking.getContactPhone())
                .numberOfAdults(booking.getNumberOfAdults())
                .numberOfChildren(booking.getNumberOfChildren())
                .adultPrice(booking.getAdultPrice())
                .childPrice(booking.getChildPrice())
                .voucherCode(booking.getVoucherCode())
                .discountAmount(booking.getDiscountAmount())
                .totalPrice(booking.getTotalPrice())
                .isDeposit(booking.getIsDeposit())
                .depositAmount(booking.getDepositAmount())
                .remainingAmount(booking.getRemainingAmount())
                .paidAmount(BookingFinancialUtils.getEffectivePaidAmount(booking))
                .refundedAmount(BookingFinancialUtils.getEffectiveRefundedAmount(booking))
                .hiddenByCustomer(Boolean.TRUE.equals(booking.getHiddenByCustomer()))
                .cancelledAt(booking.getCancelledAt())
                .cancellationReason(booking.getCancellationReason())
                .cancelledBy(booking.getCancelledBy())
                .singleRoomSurcharge(booking.getSingleRoomSurcharge())
                .singleRoomSurchargeAmount(booking.getSingleRoomSurchargeAmount())
                .roomAllocation(booking.getRoomAllocation())
                .notes(booking.getNotes())
                .departureDate(booking.getDepartureDate())
                .visaOptIn(Boolean.TRUE.equals(booking.getVisaOptIn()))
                .visaFee(booking.getVisaFee())
                .consularFee(booking.getConsularFee())
                .vendorId(booking.getTour() != null && booking.getTour().getVendor() != null ? booking.getTour().getVendor().getId() : null)
                .vendorName(booking.getTour() != null && booking.getTour().getVendor() != null ? booking.getTour().getVendor().getFullName() : null)
                .status(booking.getStatus())
                .qrCodeUrl(booking.getQrCodeUrl())
                .createdAt(booking.getCreatedAt())
                .build();
    }
}
