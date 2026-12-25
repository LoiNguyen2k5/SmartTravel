package com.smarttravel.controllers;

import com.smarttravel.dto.response.ApiResponse;
import com.smarttravel.entities.Tour;
import com.smarttravel.entities.TourSchedule;
import com.smarttravel.enums.TourScheduleStatus;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ForbiddenException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.TourRepository;
import com.smarttravel.repositories.TourScheduleRepository;
import com.smarttravel.services.impl.TourScheduleLifecycleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/tour-schedules")
@RequiredArgsConstructor
@Tag(name = "Tour Schedules", description = "APIs quản lý và tra cứu lịch khởi hành của Tour từ CSDL")
public class TourScheduleController {

    private final TourScheduleRepository tourScheduleRepository;
    private final TourRepository tourRepository;
    private final TourScheduleLifecycleService lifecycleService;

    @GetMapping
    @Operation(summary = "Lấy toàn bộ danh sách lịch khởi hành của các tour")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getAllSchedules() {
        List<Map<String, Object>> list = tourScheduleRepository.findAllByOrderByStartDateAsc().stream()
                .map(lifecycleService::toDto)
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.success(list));
    }

    @GetMapping("/tour/{tourId}")
    @Operation(summary = "Lấy danh sách lịch khởi hành theo mã Tour")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getSchedulesByTour(@PathVariable Long tourId) {
        List<Map<String, Object>> list = tourScheduleRepository.findByTourIdOrderByStartDateAsc(tourId).stream()
                .map(lifecycleService::toDto)
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.success(list));
    }

    @PostMapping("/tour/{tourId}")
    @PreAuthorize("hasAnyRole('VENDOR', 'ADMIN')")
    @Operation(summary = "Thêm đợt khởi hành mới cho Tour (Vendor/Admin)")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createSchedule(
            @PathVariable Long tourId,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        Tour tour = tourRepository.findById(tourId)
                .orElseThrow(() -> new ResourceNotFoundException("Tour", "id", tourId));
        assertTourOwnershipOrAdmin(tour, userDetails);

        String startStr = body.get("startDate") != null ? body.get("startDate").toString() : null;
        String endStr = body.get("endDate") != null ? body.get("endDate").toString() : null;
        if (startStr == null || endStr == null || startStr.isBlank() || endStr.isBlank()) {
            throw new BadRequestException("Vui lòng nhập ngày bắt đầu và ngày kết thúc.");
        }

        LocalDate startDate;
        LocalDate endDate;
        try {
            startDate = LocalDate.parse(startStr.trim());
            endDate = LocalDate.parse(endStr.trim());
        } catch (Exception e) {
            throw new BadRequestException("Định dạng ngày không hợp lệ (cần YYYY-MM-DD).");
        }

        LocalDate today = LocalDate.now();
        if (startDate.isBefore(today)) {
            throw new BadRequestException("Ngày khởi hành không được nằm trong quá khứ.");
        }
        if (endDate.isBefore(startDate)) {
            throw new BadRequestException("Ngày kết thúc phải lớn hơn hoặc bằng ngày khởi hành.");
        }

        int minLeadDays;
        if (tour.getVisaTemplate() != null) {
            int proc = tour.getVisaTemplate().getProcessingDays() != null ? tour.getVisaTemplate().getProcessingDays() : 7;
            int buf = tour.getVisaTemplate().getBufferDays() != null ? tour.getVisaTemplate().getBufferDays() : 3;
            minLeadDays = proc + buf;
        } else if (tour.getCategory() == com.smarttravel.enums.TourCategory.NUOC_NGOAI) {
            minLeadDays = 7;
        } else {
            minLeadDays = 3;
        }

        long daysUntil = java.time.temporal.ChronoUnit.DAYS.between(today, startDate);
        if (daysUntil < minLeadDays) {
            throw new BadRequestException(
                    "Ngày khởi hành quá sát hiện tại (" + daysUntil + " ngày). Tour này yêu cầu mở lịch trước ít nhất "
                            + minLeadDays + " ngày (từ " + today.plusDays(minLeadDays) + " trở đi) để đảm bảo chuẩn bị dịch vụ & hồ sơ."
            );
        }

        int maxParticipants = body.get("maxParticipants") != null
                ? Integer.parseInt(body.get("maxParticipants").toString())
                : 40;
        if (maxParticipants < 1) {
            throw new BadRequestException("Số lượng khách tối đa phải lớn hơn hoặc bằng 1.");
        }

        int minParticipants = body.get("minParticipants") != null
                ? Integer.parseInt(body.get("minParticipants").toString())
                : 10;
        minParticipants = Math.max(1, Math.min(minParticipants, maxParticipants));

        int maxSingleRooms = body.get("maxSingleRooms") != null
                ? Integer.parseInt(body.get("maxSingleRooms").toString())
                : 4;
        maxSingleRooms = Math.max(0, Math.min(maxSingleRooms, maxParticipants));

        String note = body.get("note") != null && !body.get("note").toString().isBlank()
                ? body.get("note").toString().trim()
                : "Khởi hành định kỳ";
        if (note.length() > 255) {
            note = note.substring(0, 255);
        }

        TourSchedule schedule = TourSchedule.builder()
                .tour(tour)
                .startDate(startDate)
                .endDate(endDate)
                .maxParticipants(maxParticipants)
                .minParticipants(minParticipants)
                .bookedCount(0)
                .maxSingleRooms(maxSingleRooms)
                .bookedSingleRooms(0)
                .note(note)
                .status(TourScheduleStatus.OPEN)
                .build();

        TourSchedule saved = tourScheduleRepository.save(schedule);
        return ResponseEntity.status(201).body(ApiResponse.created("Thêm lịch khởi hành thành công", lifecycleService.toDto(saved)));
    }

    @PutMapping("/{id}/complete")
    @PreAuthorize("hasAnyRole('VENDOR', 'ADMIN')")
    @Operation(summary = "Hoàn thành đợt khởi hành (ẩn khỏi danh sách đặt mới và chuyển toàn bộ đơn CHECKED_IN sang COMPLETED)")
    public ResponseEntity<ApiResponse<Map<String, Object>>> completeSchedule(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String actorEmail = userDetails != null ? userDetails.getUsername() : null;
        Map<String, Object> result = lifecycleService.completeSchedule(id, actorEmail);
        return ResponseEntity.ok(ApiResponse.success("Đã hoàn thành đợt khởi hành thành công", result));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('VENDOR', 'ADMIN')")
    @Operation(summary = "Xóa đợt khởi hành (Vendor/Admin)")
    public ResponseEntity<ApiResponse<Void>> deleteSchedule(
            @PathVariable Long id,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        TourSchedule schedule = tourScheduleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("TourSchedule", "id", id));
        assertTourOwnershipOrAdmin(schedule.getTour(), userDetails);
        tourScheduleRepository.deleteById(id);
        return ResponseEntity.ok(ApiResponse.success("Xóa lịch khởi hành thành công", null));
    }

    @PatchMapping("/{id}/book")
    @PreAuthorize("hasAnyRole('VENDOR', 'ADMIN')")
    @Operation(summary = "Cập nhật tăng số lượng khách đã đặt cho đợt khởi hành (Vendor/Admin)")
    public ResponseEntity<ApiResponse<Map<String, Object>>> bookSeats(
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int guests,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        TourSchedule schedule = tourScheduleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("TourSchedule", "id", id));
        assertTourOwnershipOrAdmin(schedule.getTour(), userDetails);
        int nextBooked = Math.min(schedule.getMaxParticipants(), schedule.getBookedCount() + Math.max(1, guests));
        schedule.setBookedCount(nextBooked);
        TourSchedule saved = tourScheduleRepository.save(schedule);
        return ResponseEntity.ok(ApiResponse.success("Cập nhật số chỗ thành công", lifecycleService.toDto(saved)));
    }

    private void assertTourOwnershipOrAdmin(Tour tour, UserDetails userDetails) {
        if (userDetails == null) {
            return;
        }
        boolean isAdmin = userDetails.getAuthorities() != null && userDetails.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (isAdmin) {
            return;
        }
        String vendorEmail = tour != null && tour.getVendor() != null ? tour.getVendor().getEmail() : null;
        if (vendorEmail == null || !vendorEmail.equalsIgnoreCase(userDetails.getUsername())) {
            throw new ForbiddenException("Bạn không có quyền quản lý lịch khởi hành của tour thuộc đại lý khác.");
        }
    }
}
