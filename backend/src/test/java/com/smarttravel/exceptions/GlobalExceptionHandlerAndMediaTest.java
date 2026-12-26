package com.smarttravel.exceptions;

import com.smarttravel.controllers.MediaController;
import com.smarttravel.dto.response.ApiResponse;
import com.smarttravel.dto.response.ErrorResponse;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlobalExceptionHandlerAndMediaTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void globalExceptionHandlerMapsAllStandardHttpStatuses() throws Exception {
        ResponseEntity<ErrorResponse> notFound = handler.handleResourceNotFoundException(
                new ResourceNotFoundException("Tour", "id", 99L));
        assertEquals(404, notFound.getStatusCode().value());
        assertTrue(notFound.getBody().getMessage().contains("Tour"));

        ResponseEntity<ErrorResponse> badRequest = handler.handleBadRequestException(
                new BadRequestException("Hết chỗ trống"));
        assertEquals(400, badRequest.getStatusCode().value());
        assertEquals("Hết chỗ trống", badRequest.getBody().getMessage());

        ResponseEntity<ErrorResponse> unauthorized = handler.handleUnauthorizedException(
                new UnauthorizedException("Token hết hạn"));
        assertEquals(401, unauthorized.getStatusCode().value());

        ResponseEntity<ErrorResponse> badCreds = handler.handleBadCredentialsException(
                new BadCredentialsException("Invalid"));
        assertEquals(401, badCreds.getStatusCode().value());
        assertTrue(badCreds.getBody().getMessage().contains("Email hoặc mật khẩu"));

        ResponseEntity<ErrorResponse> forbidden = handler.handleAccessDeniedException(
                new AccessDeniedException("Denied"));
        assertEquals(403, forbidden.getStatusCode().value());

        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "req");
        bindingResult.addError(new FieldError("req", "email", "Email không hợp lệ"));
        Method dummyMethod = GlobalExceptionHandlerAndMediaTest.class.getDeclaredMethod("dummyTarget", String.class);
        MethodArgumentNotValidException validationEx = new MethodArgumentNotValidException(
                new MethodParameter(dummyMethod, 0), bindingResult);
        ResponseEntity<ErrorResponse> validationRes = handler.handleValidationException(validationEx);
        assertEquals(400, validationRes.getStatusCode().value());
        assertEquals(1, validationRes.getBody().getErrors().size());
        assertEquals("email", validationRes.getBody().getErrors().get(0).getField());

        ResponseEntity<ErrorResponse> serverErrorWithMsg = handler.handleGlobalException(new RuntimeException("DB timeout"));
        assertEquals(500, serverErrorWithMsg.getStatusCode().value());
        assertEquals("DB timeout", serverErrorWithMsg.getBody().getMessage());

        ResponseEntity<ErrorResponse> serverErrorNullMsg = handler.handleGlobalException(new RuntimeException());
        assertEquals(500, serverErrorNullMsg.getStatusCode().value());
        assertEquals("Đã xảy ra lỗi hệ thống", serverErrorNullMsg.getBody().getMessage());
    }

    @SuppressWarnings("unused")
    private void dummyTarget(String param) {
        // Used only to construct MethodParameter for validation exception test
    }

    @Test
    void mediaControllerValidatesImageMimeMagicBytesSizeAndInlineUpload() {
        MediaController controller = new MediaController();
        ReflectionTestUtils.setField(controller, "cloudName", "");
        ReflectionTestUtils.setField(controller, "apiKey", "");
        ReflectionTestUtils.setField(controller, "apiSecret", "");

        // 1. Valid PNG header (89 50 4E 47) -> inline data URL
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        MockMultipartFile pngFile = new MockMultipartFile("file", "avatar.png", "image/png", validPng);
        ResponseEntity<ApiResponse<Map<String, String>>> res = controller.uploadImage(pngFile, "avatars");
        assertEquals(200, res.getStatusCode().value());
        assertNotNull(res.getBody());
        assertEquals("inline-data-url", res.getBody().getData().get("storage"));
        assertTrue(res.getBody().getData().get("url").startsWith("data:image/png;base64,"));

        // 2. Valid JPEG header (FF D8 FF)
        byte[] validJpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        MockMultipartFile jpgFile = new MockMultipartFile("file", "tour.jpg", "image/jpg", validJpeg);
        ResponseEntity<ApiResponse<Map<String, String>>> jpgRes = controller.uploadImage(jpgFile, "tours");
        assertTrue(jpgRes.getBody().getData().get("url").startsWith("data:image/jpeg;base64,"));

        // 3. Empty file rejected
        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.png", "image/png", new byte[0]);
        assertThrows(BadRequestException.class, () -> controller.uploadImage(emptyFile, "tours"));

        // 4. Unsupported SVG MIME rejected
        MockMultipartFile svgFile = new MockMultipartFile("file", "xss.svg", "image/svg+xml", "<svg></svg>".getBytes());
        assertThrows(BadRequestException.class, () -> controller.uploadImage(svgFile, "tours"));

        // 5. Spoofed MIME (image/png but plain text bytes) rejected by magic-byte inspection
        MockMultipartFile spoofed = new MockMultipartFile("file", "fake.png", "image/png", "not-an-image".getBytes());
        assertThrows(BadRequestException.class, () -> controller.uploadImage(spoofed, "tours"));

        // 6. Oversized (> 5MB) rejected
        byte[] oversized = new byte[5 * 1024 * 1024 + 10];
        oversized[0] = (byte) 0x89;
        oversized[1] = 0x50;
        oversized[2] = 0x4E;
        oversized[3] = 0x47;
        MockMultipartFile hugeFile = new MockMultipartFile("file", "big.png", "image/png", oversized);
        assertThrows(BadRequestException.class, () -> controller.uploadImage(hugeFile, "tours"));
    }
}
