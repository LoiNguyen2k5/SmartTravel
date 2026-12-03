package com.smarttravel.controllers;

import com.smarttravel.dto.request.ContactRequest;
import com.smarttravel.dto.response.ApiResponse;
import com.smarttravel.entities.ContactMessage;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.ContactMessageRepository;
import com.smarttravel.services.EmailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/contact")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Contact", description = "API tiếp nhận và quản lý phản hồi CSKH từ khách hàng")
public class ContactController {

    private final EmailService emailService;
    private final ContactMessageRepository contactMessageRepository;

    @PostMapping
    @Operation(summary = "Gửi tin nhắn liên hệ tới hệ thống CSKH của Smart Travel")
    public ResponseEntity<ApiResponse<ContactMessage>> submitContactForm(@Valid @RequestBody ContactRequest request) {
        log.info("Received contact form submission from: {} ({})", request.getFullName(), request.getEmail());

        ContactMessage saved = contactMessageRepository.save(ContactMessage.builder()
                .fullName(request.getFullName().trim())
                .email(request.getEmail().trim())
                .phone(request.getPhone() != null ? request.getPhone().trim() : null)
                .subject(request.getSubject().trim())
                .message(request.getMessage().trim())
                .status("NEW")
                .build());

        emailService.sendContactEmail(
                saved.getFullName(),
                saved.getEmail(),
                saved.getPhone(),
                saved.getSubject(),
                saved.getMessage()
        );

        return ResponseEntity.ok(ApiResponse.success(
                "Yêu cầu hỗ trợ của bạn đã được ghi nhận vào hệ thống CSKH. Đội ngũ Smart Travel sẽ phản hồi qua email trong thời gian sớm nhất!",
                saved
        ));
    }

    @GetMapping("/admin")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Lấy toàn bộ danh sách tin nhắn liên hệ CSKH (Admin)")
    public ResponseEntity<ApiResponse<List<ContactMessage>>> getAllContactMessages() {
        return ResponseEntity.ok(ApiResponse.success(contactMessageRepository.findAllByOrderByCreatedAtDesc()));
    }

    @PostMapping("/admin/{id}/reply")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Phản hồi tin nhắn CSKH của khách hàng qua email thật và cập nhật trạng thái")
    public ResponseEntity<ApiResponse<ContactMessage>> replyContactMessage(
            @PathVariable Long id,
            @RequestBody Map<String, String> payload,
            @AuthenticationPrincipal UserDetails userDetails
    ) {
        String replyContent = payload != null ? payload.get("reply") : null;
        if (replyContent == null || replyContent.isBlank()) {
            throw new BadRequestException("Vui lòng nhập nội dung phản hồi cho khách hàng.");
        }

        ContactMessage msg = contactMessageRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("ContactMessage", "id", id));

        msg.setAdminReply(replyContent.trim());
        msg.setStatus("REPLIED");
        msg.setRepliedBy(userDetails != null ? userDetails.getUsername() : "admin@smarttravel.com");
        msg.setRepliedAt(LocalDateTime.now());

        ContactMessage saved = contactMessageRepository.save(msg);
        emailService.sendContactReplyEmail(saved.getEmail(), saved.getFullName(), saved.getSubject(), saved.getAdminReply());

        return ResponseEntity.ok(ApiResponse.success("Đã gửi email phản hồi chính thức tới khách hàng!", saved));
    }
}
