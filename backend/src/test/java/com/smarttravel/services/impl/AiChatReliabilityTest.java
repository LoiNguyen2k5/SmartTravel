package com.smarttravel.services.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttravel.dto.request.AiChatMessageDto;
import com.smarttravel.dto.request.AiChatRequest;
import com.smarttravel.dto.response.AiChatResponse;
import com.smarttravel.entities.Tour;
import com.smarttravel.enums.TourCategory;
import com.smarttravel.enums.TourStatus;
import com.smarttravel.repositories.ReviewRepository;
import com.smarttravel.repositories.TourRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiChatReliabilityTest {

    @Mock private TourRepository tourRepository;
    @Mock private ReviewRepository reviewRepository;
    @Mock private RestTemplate mockRestTemplate;

    private AiServiceImpl aiService;
    private Tour daLatTour;
    private Tour chinaTour;

    @BeforeEach
    void setUp() {
        aiService = new AiServiceImpl(tourRepository, reviewRepository, new ObjectMapper());
        aiService.restTemplate = mockRestTemplate;
        aiService.retryDelayMs = 0L;
        ReflectionTestUtils.setField(aiService, "geminiApiKey", "demo-test-key");
        ReflectionTestUtils.setField(aiService, "geminiModel", "gemini-2.5-flash");
        ReflectionTestUtils.setField(aiService, "geminiApiUrl", "https://generativelanguage.googleapis.com/v1beta/models");

        daLatTour = Tour.builder()
                .title("TOUR ĐÀ LẠT 4N3Đ | KHÁM PHÁ THÀNH PHỐ SƯƠNG MỜ")
                .tourCode("DL-4N3D")
                .departureLocation("TP. Hồ Chí Minh")
                .durationDays(4)
                .durationNights(3)
                .price(new BigDecimal("3890000"))
                .category(TourCategory.DOMESTIC)
                .remainingSeats(18)
                .status(TourStatus.ACTIVE)
                .build();
        daLatTour.setId(6L);

        chinaTour = Tour.builder()
                .title("TOUR PHƯỢNG HOÀNG CỔ TRẤN - TRƯƠNG GIA GIỚI 6N5Đ")
                .tourCode("PHCT-6N5D")
                .departureLocation("TP. Hồ Chí Minh")
                .durationDays(6)
                .durationNights(5)
                .price(new BigDecimal("17990000"))
                .category(TourCategory.NUOC_NGOAI)
                .remainingSeats(20)
                .status(TourStatus.ACTIVE)
                .build();
        chinaTour.setId(1L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void chat_stripsLeadingModelWelcome_andRetriesTransient503OnFirstTurn() {
        when(tourRepository.findAll()).thenReturn(List.of(daLatTour, chinaTour));

        String geminiJson = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          {
                            "text": "Gợi ý tuyệt vời cho bạn là Tour Đà Lạt 4N3Đ giá 3.890.000đ!\\n[SUGGESTED_TOUR_IDS: 6]"
                          }
                        ]
                      }
                    }
                  ]
                }
                """;

        when(mockRestTemplate.postForObject(anyString(), any(HttpEntity.class), eq(String.class)))
                .thenThrow(new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE, "Overloaded"))
                .thenReturn(geminiJson);

        AiChatMessageDto welcome = new AiChatMessageDto();
        welcome.setRole("model");
        welcome.setText("Xin chào quý khách! Tôi là SmartTravel AI Assistant");

        AiChatRequest req = new AiChatRequest();
        req.setMessage("Gợi ý cho tôi tour đi Đà Lạt");
        req.setHistory(List.of(welcome));

        AiChatResponse res = aiService.chat(req);

        verify(mockRestTemplate, times(2)).postForObject(anyString(), any(HttpEntity.class), eq(String.class));
        assertNotNull(res);
        assertTrue(res.getReply().contains("Đà Lạt"));
        assertFalse(res.getReply().contains("SUGGESTED_TOUR_IDS"));
        assertEquals(1, res.getSuggestedTours().size());
        assertEquals(6L, res.getSuggestedTours().get(0).getId());

        ArgumentCaptor<HttpEntity<Map<String, Object>>> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(mockRestTemplate, times(2)).postForObject(anyString(), captor.capture(), eq(String.class));
        List<Map<String, Object>> sentContents = (List<Map<String, Object>>) captor.getValue().getBody().get("contents");
        assertEquals(1, sentContents.size(), "Tin chào role=model phải bị loại bỏ để contents mở đầu bằng user");
        assertEquals("user", sentContents.get(0).get("role"));
    }

    @Test
    void chat_whenGeminiDownAfterRetry_returnsSmartDbBackedTourCardsAndRealHotline() {
        when(tourRepository.findAll()).thenReturn(List.of(daLatTour, chinaTour));
        when(mockRestTemplate.postForObject(anyString(), any(HttpEntity.class), eq(String.class)))
                .thenThrow(new ResourceAccessException("Connection reset"));

        AiChatRequest req = new AiChatRequest();
        req.setMessage("Gợi ý cho tôi tour đi Đà Lạt");
        AiChatResponse res = aiService.chat(req);

        assertNotNull(res);
        assertEquals(1, res.getSuggestedTours().size(), "Fallback thông minh phải trả thẻ tour Đà Lạt thật từ MySQL");
        assertEquals(6L, res.getSuggestedTours().get(0).getId());
        assertTrue(res.getReply().contains("0941 899 554"));
        assertFalse(res.getReply().contains("1900 8888"));

        // Kiểm tra fallback chính sách cut-off 3 tầng (Q08)
        AiChatRequest cutoffReq = new AiChatRequest();
        cutoffReq.setMessage("Tour nước ngoài cần đặt trước bao nhiêu ngày?");
        AiChatResponse cutoffRes = aiService.chat(cutoffReq);
        assertTrue(cutoffRes.getReply().contains("3 ngày"));
        assertTrue(cutoffRes.getReply().contains("7 ngày"));
    }
}
