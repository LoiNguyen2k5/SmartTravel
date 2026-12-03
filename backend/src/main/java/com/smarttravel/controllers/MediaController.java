package com.smarttravel.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttravel.dto.response.ApiResponse;
import com.smarttravel.exceptions.BadRequestException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/media")
@Slf4j
@Tag(name = "Media Upload", description = "API tải ảnh trực tiếp (hỗ trợ Cloudinary hoặc Data URL lưu bền vững trong CSDL)")
public class MediaController {

    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024; // 5MB
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif"
    );
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Value("${app.cloudinary.cloud-name:}")
    private String cloudName;

    @Value("${app.cloudinary.api-key:}")
    private String apiKey;

    @Value("${app.cloudinary.api-secret:}")
    private String apiSecret;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Tải ảnh lên Cloudinary (nếu đã cấu hình) hoặc trả về Data URL bền vững")
    public ResponseEntity<ApiResponse<Map<String, String>>> uploadImage(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "folder", defaultValue = "smarttravel") String folder
    ) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Vui lòng chọn tệp hình ảnh để tải lên.");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BadRequestException("Dung lượng hình ảnh vượt quá giới hạn 5MB. Vui lòng chọn ảnh nhẹ hơn.");
        }

        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase() : "";
        if (!ALLOWED_TYPES.contains(contentType)) {
            throw new BadRequestException("Định dạng tệp không hợp lệ. Chỉ chấp nhận ảnh JPG, PNG, WEBP hoặc GIF.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw new BadRequestException("Không thể đọc nội dung tệp hình ảnh.");
        }

        if (!hasValidImageSignature(bytes)) {
            throw new BadRequestException("Nội dung tệp không phải hình ảnh hợp lệ.");
        }

        String normalizedMime = "image/jpg".equals(contentType) ? "image/jpeg" : contentType;
        String dataUri = "data:" + normalizedMime + ";base64," + Base64.getEncoder().encodeToString(bytes);

        String safeFolder = folder.replaceAll("[^a-zA-Z0-9/_-]", "");
        if (safeFolder.isBlank()) {
            safeFolder = "smarttravel";
        }

        if (isCloudinaryConfigured()) {
            try {
                String secureUrl = uploadToCloudinary(dataUri, safeFolder);
                return ResponseEntity.ok(ApiResponse.success(
                        "Tải ảnh lên Cloudinary thành công",
                        Map.of("url", secureUrl, "storage", "cloudinary")
                ));
            } catch (Exception ex) {
                log.warn("Cloudinary upload thất bại, chuyển sang lưu Data URL bền vững: {}", ex.getMessage());
            }
        }

        return ResponseEntity.ok(ApiResponse.success(
                "Tải ảnh thành công",
                Map.of("url", dataUri, "storage", "inline-data-url")
        ));
    }

    private boolean isCloudinaryConfigured() {
        return cloudName != null && !cloudName.isBlank()
                && apiKey != null && !apiKey.isBlank()
                && apiSecret != null && !apiSecret.isBlank();
    }

    private String uploadToCloudinary(String dataUri, String folder) throws Exception {
        long timestamp = System.currentTimeMillis() / 1000L;
        String toSign = "folder=" + folder + "&timestamp=" + timestamp + apiSecret.trim();
        String signature = sha1Hex(toSign);

        Map<String, String> form = new LinkedHashMap<>();
        form.put("file", dataUri);
        form.put("api_key", apiKey.trim());
        form.put("timestamp", String.valueOf(timestamp));
        form.put("folder", folder);
        form.put("signature", signature);

        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> entry : form.entrySet()) {
            if (body.length() > 0) body.append('&');
            body.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                .append('=')
                .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.cloudinary.com/v1_1/" + cloudName.trim() + "/image/upload"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofSeconds(25))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Cloudinary HTTP " + response.statusCode());
        }
        JsonNode root = OBJECT_MAPPER.readTree(response.body());
        String secureUrl = root.path("secure_url").asText("");
        if (secureUrl.isBlank()) {
            throw new IllegalStateException("Cloudinary không trả về secure_url");
        }
        return secureUrl;
    }

    private static String sha1Hex(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static boolean hasValidImageSignature(byte[] b) {
        if (b == null || b.length < 4) return false;
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return true;
        // PNG: 89 50 4E 47
        if ((b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) return true;
        // GIF: 47 49 46 38
        if (b[0] == 0x47 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x38) return true;
        // WEBP: RIFF....WEBP
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return true;
        return false;
    }
}
