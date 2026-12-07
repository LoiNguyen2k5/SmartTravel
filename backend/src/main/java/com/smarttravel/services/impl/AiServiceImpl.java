package com.smarttravel.services.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarttravel.dto.request.AiChatMessageDto;
import com.smarttravel.dto.request.AiChatRequest;
import com.smarttravel.dto.request.AiReviewAnalysisRequest;
import com.smarttravel.dto.request.AiTourGeneratorRequest;
import com.smarttravel.dto.response.AiChatResponse;
import com.smarttravel.dto.response.AiReviewAnalysisResponse;
import com.smarttravel.dto.response.AiTourGeneratorResponse;
import com.smarttravel.dto.response.AiTourSummaryDto;
import com.smarttravel.entities.Review;
import com.smarttravel.entities.Tour;
import com.smarttravel.enums.TourStatus;
import com.smarttravel.repositories.ReviewRepository;
import com.smarttravel.repositories.TourRepository;
import com.smarttravel.services.AiService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AiServiceImpl implements AiService {

    private final TourRepository tourRepository;
    private final ReviewRepository reviewRepository;
    private final ObjectMapper objectMapper;

    @Value("${gemini.api-key:}")
    private String geminiApiKey;

    @Value("${gemini.model:gemini-2.5-flash}")
    private String geminiModel;

    @Value("${gemini.api-url:https://generativelanguage.googleapis.com/v1beta/models}")
    private String geminiApiUrl;

    private static final String SUPPORT_HOTLINE = "0941 899 554";
    private static final int MAX_GEMINI_ATTEMPTS = 2;

    RestTemplate restTemplate = createConfiguredRestTemplate();
    long retryDelayMs = 1000L;

    private static RestTemplate createConfiguredRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(25_000);
        return new RestTemplate(factory);
    }

    private String callGeminiWithRetry(String geminiUrl, HttpEntity<Map<String, Object>> entity) {
        if (geminiApiKey == null || geminiApiKey.isBlank()) {
            throw new IllegalStateException("Chưa cấu hình GEMINI_API_KEY");
        }
        RuntimeException lastError = null;
        for (int attempt = 1; attempt <= MAX_GEMINI_ATTEMPTS; attempt++) {
            try {
                return restTemplate.postForObject(geminiUrl, entity, String.class);
            } catch (HttpStatusCodeException ex) {
                lastError = ex;
                int statusCode = ex.getStatusCode().value();
                boolean retryable = statusCode == 429 || statusCode >= 500;
                log.warn("Gemini API trả mã {} ở lần thử {}/{}: {}", statusCode, attempt, MAX_GEMINI_ATTEMPTS, ex.getResponseBodyAsString());
                if (!retryable || attempt == MAX_GEMINI_ATTEMPTS) {
                    throw ex;
                }
            } catch (ResourceAccessException ex) {
                lastError = ex;
                log.warn("Lỗi kết nối mạng tới Gemini ở lần thử {}/{}: {}", attempt, MAX_GEMINI_ATTEMPTS, ex.getMessage());
                if (attempt == MAX_GEMINI_ATTEMPTS) {
                    throw ex;
                }
            }
            if (retryDelayMs > 0) {
                try {
                    Thread.sleep(retryDelayMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw lastError;
                }
            }
        }
        throw lastError != null ? lastError : new IllegalStateException("Không thể gọi Gemini API");
    }

    /**
     * Chuẩn hóa lịch sử hội thoại theo đúng quy định multi-turn của Gemini API:
     * - Bắt buộc bắt đầu bằng role 'user' (bỏ tin chào 'model' mở đầu).
     * - Luôn xen kẽ 'user' <-> 'model', không gửi 2 lượt cùng role liền nhau.
     * - Lượt cuối cùng trong history trước khi nối câu hỏi mới phải là 'model'.
     */
    List<Map<String, Object>> buildNormalizedChatContents(List<AiChatMessageDto> history, String currentMessage) {
        List<Map<String, Object>> contents = new ArrayList<>();
        String lastRole = null;

        if (history != null && !history.isEmpty()) {
            for (AiChatMessageDto msg : history) {
                if (msg == null || msg.getText() == null || msg.getText().isBlank()) {
                    continue;
                }
                String trimmedText = msg.getText().trim();
                if (trimmedText.contains("đang bận xử lý hoặc kết nối mạng bị gián đoạn")) {
                    continue;
                }
                String role = "model".equalsIgnoreCase(msg.getRole()) ? "model" : "user";

                // Gemini không chấp nhận tin mở đầu là 'model'
                if (contents.isEmpty() && !"user".equals(role)) {
                    continue;
                }
                // Tránh 2 tin cùng role liền nhau: thay bằng tin mới hơn của cùng role
                if (role.equals(lastRole)) {
                    contents.set(contents.size() - 1, Map.of(
                            "role", role,
                            "parts", List.of(Map.of("text", trimmedText))
                    ));
                } else {
                    contents.add(Map.of(
                            "role", role,
                            "parts", List.of(Map.of("text", trimmedText))
                    ));
                    lastRole = role;
                }
            }
        }

        // Trước khi thêm câu hỏi mới ('user'), nếu phần tử cuối của history cũng là 'user' thì bỏ đi để giữ đúng xen kẽ
        if (!contents.isEmpty() && "user".equals(lastRole)) {
            contents.remove(contents.size() - 1);
        }

        contents.add(Map.of(
                "role", "user",
                "parts", List.of(Map.of("text", currentMessage != null ? currentMessage.trim() : ""))
        ));
        return contents;
    }

    @Override
    public AiChatResponse chat(AiChatRequest request) {
        List<Tour> availableTours = Collections.emptyList();
        try {
            // 1. Thu thập dữ liệu tour thực tế từ database để làm RAG context cho Gemini
            availableTours = tourRepository.findAll().stream()
                    .filter(t -> t.getStatus() == TourStatus.ACTIVE)
                    .collect(Collectors.toList());

            StringBuilder tourCatalog = new StringBuilder();
            tourCatalog.append("DANH SÁCH TOUR DU LỊCH HIỆN CÓ TRÊN HỆ THỐNG SMARTTRAVEL:\n");
            for (Tour t : availableTours) {
                tourCatalog.append(String.format(
                        "- ID: %d | Mã: %s | Tên: \"%s\" | Điểm khởi hành: %s | Thời lượng: %dN%dĐ | Giá: %,.0f VNĐ | Danh mục: %s | Số chỗ còn: %d\n",
                        t.getId(),
                        t.getTourCode() != null ? t.getTourCode() : "N/A",
                        t.getTitle(),
                        t.getDepartureLocation() != null ? t.getDepartureLocation() : "TP.HCM",
                        t.getDurationDays() != null ? t.getDurationDays() : 1,
                        t.getDurationNights() != null ? t.getDurationNights() : 0,
                        t.getPrice() != null ? t.getPrice().doubleValue() : 0.0,
                        t.getCategory() != null ? t.getCategory().name() : "DOMESTIC",
                        t.getRemainingSeats() != null ? t.getRemainingSeats() : 20
                ));
            }

            // 2. Xây dựng System Instruction (gồm cả quy tắc khóa cổng đặt trước 3 tầng & cọc 30%)
            String systemPrompt = "Bạn là SmartTravel AI Assistant, trợ lý ảo thông minh, thân thiện và chuyên nghiệp của nền tảng du lịch trực tuyến SmartTravel.\n"
                    + "Quy tắc trả lời:\n"
                    + "1. Luôn chào đón nồng nhiệt, tư vấn tận tâm và đưa ra các đề xuất du lịch phù hợp nhất dựa trên ngân sách, số ngày, địa điểm và sở thích của khách.\n"
                    + "2. ƯU TIÊN giới thiệu các tour có thật trong danh sách hệ thống được cung cấp dưới đây. Hãy nêu rõ tên tour và mức giá để khách tham khảo.\n"
                    + "3. Hướng dẫn chi tiết về quy trình đặt tour, giữ chỗ tạm thời 3 phút, hỗ trợ thanh toán 100% hoặc đặt cọc 30% giữ chỗ (tất toán 70% còn lại trước ngày khởi hành), thanh toán tự động qua mã VietQR (SePay) hoặc VNPay Sandbox / Thẻ quốc tế.\n"
                    + "4. Quy tắc khóa cổng đặt trước (cut-off) 3 tầng của SmartTravel: (a) Tour trong nước phải đặt trước tối thiểu 3 ngày; (b) Tour quốc tế miễn Visa phải đặt trước tối thiểu 7 ngày; (c) Tour quốc tế yêu cầu Visa phải đặt trước tối thiểu processingDays + bufferDays ngày theo mẫu Visa của từng tour (thường 8 đến 18 ngày để đại lý sơ duyệt và nộp Lãnh sự quán).\n"
                    + "5. Tư vấn đầy đủ về thủ tục hồ sơ làm Visa du lịch quốc tế (hộ chiếu còn hạn ít nhất 6 tháng, căn cước công dân, ảnh thẻ, sao kê tài khoản ngân hàng, có thể chọn ủy quyền đại lý làm Visa hoặc tự túc Visa).\n"
                    + "6. Hotline hỗ trợ chính thức của SmartTravel là " + SUPPORT_HOTLINE + ".\n"
                    + "7. Trình bày câu trả lời đẹp mắt bằng Markdown (sử dụng in đậm, danh sách gạch đầu dòng, icon/emoji sinh động).\n"
                    + "8. QUAN TRỌNG: Nếu trong câu trả lời bạn có gợi ý 1 hoặc nhiều tour từ danh sách hệ thống, hãy ghi ở CUỐI CÙNG của câu trả lời duy nhất 1 dòng theo đúng cú pháp sau (ví dụ gợi ý tour ID 1 và 2):\n"
                    + "[SUGGESTED_TOUR_IDS: 1, 2]\n"
                    + "Nếu không có tour nào phù hợp, không cần thêm dòng này.\n\n"
                    + tourCatalog.toString();

            // 3. Chuẩn bị Payload chuẩn multi-turn cho Gemini API (không lặp đôi systemPrompt)
            List<Map<String, Object>> contents = buildNormalizedChatContents(request.getHistory(), request.getMessage());

            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("contents", contents);
            requestBody.put("systemInstruction", Map.of(
                    "parts", List.of(Map.of("text", systemPrompt))
            ));

            String geminiUrl = String.format("%s/%s:generateContent?key=%s", geminiApiUrl, geminiModel, geminiApiKey);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);
            String responseStr = callGeminiWithRetry(geminiUrl, entity);

            // 4. Phân tích kết quả trả về từ Gemini
            JsonNode rootNode = objectMapper.readTree(responseStr);
            JsonNode candidates = rootNode.path("candidates");
            if (candidates.isArray() && !candidates.isEmpty()) {
                JsonNode parts = candidates.get(0).path("content").path("parts");
                String fullText = (parts.isArray() && !parts.isEmpty()) ? parts.get(0).path("text").asText("") : "";
                if (fullText.isBlank()) {
                    return buildSmartLocalFallback(request.getMessage(), availableTours);
                }

                // Tìm và bóc tách [SUGGESTED_TOUR_IDS: 1, 2]
                List<AiTourSummaryDto> suggestedTours = new ArrayList<>();
                Pattern pattern = Pattern.compile("\\[SUGGESTED_TOUR_IDS:\\s*([0-9,\\s]+)\\]");
                Matcher matcher = pattern.matcher(fullText);

                if (matcher.find()) {
                    String idsStr = matcher.group(1);
                    String[] ids = idsStr.split(",");
                    Set<Long> tourIdSet = new LinkedHashSet<>();
                    for (String id : ids) {
                        try {
                            tourIdSet.add(Long.parseLong(id.trim()));
                        } catch (NumberFormatException ignored) {}
                    }

                    for (Long tourId : tourIdSet) {
                        availableTours.stream()
                                .filter(t -> t.getId().equals(tourId))
                                .findFirst()
                                .ifPresent(t -> suggestedTours.add(toTourSummary(t)));
                    }

                    // Xóa tag khỏi câu trả lời hiển thị cho khách
                    fullText = matcher.replaceAll("").trim();
                }

                return AiChatResponse.builder()
                        .reply(fullText)
                        .suggestedTours(suggestedTours)
                        .build();
            }

            return buildSmartLocalFallback(request.getMessage(), availableTours);

        } catch (Exception e) {
            log.error("Lỗi khi gọi Gemini AI Chatbot: {}", e.getMessage(), e);
            return buildSmartLocalFallback(request.getMessage(), availableTours);
        }
    }

    private AiTourSummaryDto toTourSummary(Tour t) {
        return AiTourSummaryDto.builder()
                .id(t.getId())
                .title(t.getTitle())
                .tourCode(t.getTourCode())
                .price(t.getPrice())
                .departureLocation(t.getDepartureLocation())
                .durationDays(t.getDurationDays())
                .thumbnailUrl(t.getThumbnailUrl())
                .build();
    }

    private static String stripAccents(String input) {
        if (input == null) return "";
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFD);
        return normalized.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    /**
     * Fallback NLP thông minh dựa trên dữ liệu tour thật từ MySQL khi Gemini API tạm gián đoạn/quá tải.
     * Đảm bảo khách vẫn nhận được gợi ý tour thật kèm thẻ sản phẩm ngay ở lượt hỏi đầu tiên.
     */
    AiChatResponse buildSmartLocalFallback(String rawMessage, List<Tour> availableTours) {
        String q = stripAccents(rawMessage);
        List<Tour> safeTours = availableTours != null ? availableTours : Collections.emptyList();

        // 1. Trả lời trực tiếp nhóm câu hỏi chính sách đặt trước / thanh toán / cọc / Visa
        if (q.contains("dat truoc") || q.contains("bao nhieu ngay") || q.contains("cut-off") || q.contains("cutoff")) {
            return AiChatResponse.builder()
                    .reply("Quy định thời hạn đặt tour trước ngày khởi hành (3 tầng) trên **SmartTravel**:\n"
                            + "- **Tour trong nước:** đặt trước tối thiểu **3 ngày**.\n"
                            + "- **Tour quốc tế miễn Visa:** đặt trước tối thiểu **7 ngày**.\n"
                            + "- **Tour quốc tế yêu cầu Visa:** đặt trước tối thiểu **số ngày xử lý Lãnh sự + ngày dự phòng đại lý** (thường **8–18 ngày** tùy quốc gia).\n\n"
                            + "Nếu cần hỗ trợ gấp, bạn có thể gọi hotline **" + SUPPORT_HOTLINE + "**.")
                    .suggestedTours(Collections.emptyList())
                    .build();
        }

        if (q.contains("vietqr") || q.contains("dat coc") || q.contains("thanh toan") || q.contains("30%")) {
            return AiChatResponse.builder()
                    .reply("**SmartTravel** hỗ trợ thanh toán linh hoạt:\n"
                            + "- **Thanh toán 100%** hoặc **Đặt cọc 30% giữ chỗ** (tất toán 70% còn lại trước ngày khởi hành).\n"
                            + "- **Chuyển khoản VietQR** tự động gạch nợ qua SePay hoặc **VNPay Sandbox / Thẻ quốc tế**.\n"
                            + "- Sau khi thanh toán thành công, hệ thống tự động gửi **Vé điện tử E-Ticket QR** và **Hóa đơn VAT PDF** qua email.\n\n"
                            + "Cần hỗ trợ nhanh vui lòng liên hệ hotline **" + SUPPORT_HOTLINE + "**.")
                    .suggestedTours(Collections.emptyList())
                    .build();
        }

        // 2. Lọc tour thật theo từ khóa địa điểm / ngân sách trong CSDL
        BigDecimal maxBudget = null;
        Matcher budgetMatcher = Pattern.compile("(?:duoi|toi da|<=|tam|khoang)\\s*(\\d+(?:[.,]\\d+)?)\\s*(?:trieu|tr\\b)").matcher(q);
        if (budgetMatcher.find()) {
            try {
                double millions = Double.parseDouble(budgetMatcher.group(1).replace(',', '.'));
                maxBudget = BigDecimal.valueOf(millions * 1_000_000L);
            } catch (NumberFormatException ignored) {}
        }

        Set<String> stopWords = Set.of(
                "goi", "y", "cho", "toi", "minh", "em", "anh", "chi", "tour", "du", "lich", "di",
                "co", "khong", "nao", "ve", "gia", "duoi", "trieu", "dong", "ngan", "sach", "tim",
                "muon", "can", "tu", "van", "o", "dau", "voi", "va", "cua", "la", "gi", "bao", "nhieu"
        );
        List<String> keywords = Arrays.stream(q.split("[^a-z0-9]+"))
                .filter(w -> w.length() >= 2 && !stopWords.contains(w))
                .collect(Collectors.toList());

        List<Tour> matched = new ArrayList<>();
        for (Tour t : safeTours) {
            if (maxBudget != null && t.getPrice() != null && t.getPrice().compareTo(maxBudget) > 0) {
                continue;
            }
            if (keywords.isEmpty()) {
                if (maxBudget != null) {
                    matched.add(t);
                }
                continue;
            }
            String haystack = stripAccents(
                    (t.getTitle() != null ? t.getTitle() : "") + " "
                            + (t.getDepartureLocation() != null ? t.getDepartureLocation() : "") + " "
                            + (t.getTourCode() != null ? t.getTourCode() : "")
            );
            boolean hit = keywords.stream().anyMatch(haystack::contains);
            if (hit) {
                matched.add(t);
            }
        }

        if (!matched.isEmpty()) {
            List<Tour> topTours = matched.stream().limit(4).collect(Collectors.toList());
            StringBuilder sb = new StringBuilder("Dạ chào bạn! Dưới đây là các tour đang mở bán trên **SmartTravel** phù hợp với yêu cầu của bạn:\n");
            for (Tour t : topTours) {
                sb.append(String.format("- **%s** (%dN%dĐ) — Giá: **%,.0f đ**\n",
                        t.getTitle(),
                        t.getDurationDays() != null ? t.getDurationDays() : 1,
                        t.getDurationNights() != null ? t.getDurationNights() : 0,
                        t.getPrice() != null ? t.getPrice().doubleValue() : 0.0));
            }
            sb.append("\nBạn có thể bấm trực tiếp vào thẻ tour bên dưới để xem lịch trình & đặt giữ chỗ 30%, hoặc gọi hotline **")
                    .append(SUPPORT_HOTLINE)
                    .append("** để được tư vấn nhanh!");

            return AiChatResponse.builder()
                    .reply(sb.toString())
                    .suggestedTours(topTours.stream().map(this::toTourSummary).collect(Collectors.toList()))
                    .build();
        }

        if (q.contains("visa") || q.contains("ho chieu") || q.contains("lanh su")) {
            return AiChatResponse.builder()
                    .reply("Về thủ tục **Visa du lịch quốc tế** trên SmartTravel:\n"
                            + "- Hồ sơ cơ bản gồm: Hộ chiếu còn hạn tối thiểu 6 tháng, CCCD, ảnh thẻ chuẩn lãnh sự và chứng minh tài chính/công việc.\n"
                            + "- Khi đặt tour quốc tế cần Visa, bạn có thể chọn **Ủy quyền đại lý làm Visa** (tải bản mềm bảo mật và theo dõi tiến độ ngay trên web) hoặc chọn **Tự túc Visa**.\n\n"
                            + "Cần tư vấn chi tiết từng quốc gia, vui lòng gọi hotline **" + SUPPORT_HOTLINE + "**.")
                    .suggestedTours(Collections.emptyList())
                    .build();
        }

        List<Tour> featured = safeTours.stream().limit(3).collect(Collectors.toList());
        return AiChatResponse.builder()
                .reply("Dạ chào bạn! Hiện tại kết nối tới máy chủ AI đang hơi bận trong giây lát. Bạn có thể tham khảo nhanh các tour nổi bật bên dưới, xem đầy đủ tại mục **Tour Du Lịch** hoặc liên hệ hotline **" + SUPPORT_HOTLINE + "** để được hỗ trợ ngay!")
                .suggestedTours(featured.stream().map(this::toTourSummary).collect(Collectors.toList()))
                .build();
    }

    @Override
    public AiTourGeneratorResponse generateTourContent(AiTourGeneratorRequest request) {
        try {
            String prompt = String.format(
                    "Bạn là chuyên gia marketing và cố vấn thiết kế sản phẩm du lịch hàng đầu tại Việt Nam.\n"
                    + "Hãy tạo nội dung tour du lịch chuyên nghiệp, hấp dẫn và chuẩn SEO cho đại lý du lịch (Vendor) với thông tin yêu cầu sau:\n"
                    + "- Điểm đến: %s\n"
                    + "- Thời lượng: %d ngày %d đêm\n"
                    + "- Loại hình tour: %s (DOMESTIC hoặc NUOC_NGOAI)\n"
                    + "- Điểm khởi hành đề xuất: %s\n"
                    + "- Từ khóa / Điểm nhấn mong muốn: %s\n"
                    + "- Đối tượng du khách: %s\n\n"
                    + "YÊU CẦU ĐẦU RA: Bắt buộc trả về đúng định dạng JSON thuần túy (không kèm code block markdown hay bất kỳ chữ nào khác ngoài JSON), theo đúng cấu trúc sau:\n"
                    + "{\n"
                    + "  \"title\": \"Tên tour ấn tượng, viết hoa bắt mắt, chứa số ngày đêm\",\n"
                    + "  \"tourCode\": \"Mã tour ngắn gọn viết hoa (vd: BK-HL-3N2D)\",\n"
                    + "  \"description\": \"Đoạn văn mô tả chi tiết khoảng 3-4 đoạn đầy cảm xúc, nêu bật vẻ đẹp điểm đến, nét văn hóa và trải nghiệm không thể bỏ lỡ\",\n"
                    + "  \"suggestedPrice\": 3500000,\n"
                    + "  \"suggestedChildPrice\": 2450000,\n"
                    + "  \"includedServices\": \"• Xe du lịch đưa đón đời mới\\n• Khách sạn tiêu chuẩn theo tour\\n• Các bữa ăn chất lượng theo chương trình\\n• Vé tham quan các điểm trong lịch trình\\n• Bảo hiểm du lịch tối đa 50.000.000đ/vụ\\n• Hướng dẫn viên nhiệt tình, kinh nghiệm\",\n"
                    + "  \"excludedServices\": \"• Chi phí cá nhân, đồ uống ngoài thực đơn\\n• Tiền tip cho tài xế và HDV\\n• Thuế VAT 8%%\\n• Phụ thu phòng đơn (nếu có)\",\n"
                    + "  \"cancellationPolicy\": \"• Hủy trước 15 ngày khởi hành: Miễn phí hoàn 100%%\\n• Hủy từ 7 - 14 ngày: Phí hủy 50%% tổng giá trị tour\\n• Hủy trong vòng 6 ngày trước khởi hành: Phí hủy 100%% tổng giá trị tour\",\n"
                    + "  \"itineraryDetails\": \"[{\\\"day\\\":1,\\\"title\\\":\\\"NGÀY 1: KHỞI HÀNH - ĐẾN ĐIỂM HẸN\\\",\\\"content\\\":\\\"Sáng xe đón quý khách...\\\"},{\\\"day\\\":2,\\\"title\\\":\\\"NGÀY 2: THAM QUAN DANH THẮNG - TRẢI NGHIỆM ĐỊA PHƯƠNG\\\",\\\"content\\\":\\\"...\\\"}]\"\n"
                    + "}",
                    request.getDestination(),
                    request.getDurationDays() != null ? request.getDurationDays() : 3,
                    request.getDurationNights() != null ? request.getDurationNights() : 2,
                    request.getCategory() != null ? request.getCategory() : "DOMESTIC",
                    request.getDepartureLocation() != null ? request.getDepartureLocation() : "TP.Hồ Chí Minh",
                    request.getHighlightKeywords() != null ? request.getHighlightKeywords() : "Khách sạn cao cấp, đặc sản địa phương",
                    request.getTargetAudience() != null ? request.getTargetAudience() : "Gia đình, bạn bè và nhóm du lịch"
            );

            Map<String, Object> requestBody = Map.of(
                    "contents", List.of(Map.of(
                            "parts", List.of(Map.of("text", prompt))
                    ))
            );

            String geminiUrl = String.format("%s/%s:generateContent?key=%s", geminiApiUrl, geminiModel, geminiApiKey);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);
            String responseStr = restTemplate.postForObject(geminiUrl, entity, String.class);

            JsonNode rootNode = objectMapper.readTree(responseStr);
            String rawJson = rootNode.path("candidates").get(0).path("content").path("parts").get(0).path("text").asText("");

            // Xóa sạch ```json hoặc ``` nếu Gemini có bọc code block
            rawJson = rawJson.replaceAll("```json", "").replaceAll("```", "").trim();

            JsonNode tourData = objectMapper.readTree(rawJson);

            return AiTourGeneratorResponse.builder()
                    .title(tourData.path("title").asText(request.getDestination() + " " + request.getDurationDays() + "N" + request.getDurationNights() + "Đ"))
                    .tourCode(tourData.path("tourCode").asText("TOUR-" + System.currentTimeMillis() % 100000))
                    .description(tourData.path("description").asText("Khám phá hành trình tuyệt vời tại " + request.getDestination()))
                    .suggestedPrice(BigDecimal.valueOf(tourData.path("suggestedPrice").asDouble(2990000.0)))
                    .suggestedChildPrice(BigDecimal.valueOf(tourData.path("suggestedChildPrice").asDouble(2090000.0)))
                    .includedServices(tourData.path("includedServices").asText("• Xe đưa đón\n• Khách sạn tiêu chuẩn\n• Ăn uống theo chương trình\n• Hướng dẫn viên suốt tuyến"))
                    .excludedServices(tourData.path("excludedServices").asText("• Chi phí cá nhân\n• Tiền tip\n• Thuế VAT"))
                    .cancellationPolicy(tourData.path("cancellationPolicy").asText("• Hủy trước 7 ngày miễn phí\n• Hủy từ 3-6 ngày phí 50%\n• Hủy dưới 3 ngày phí 100%"))
                    .itineraryDetails(tourData.path("itineraryDetails").asText("[]"))
                    .build();

        } catch (Exception e) {
            log.error("Lỗi khi sinh nội dung tour bằng AI: {}", e.getMessage(), e);
            // Fallback template mẫu chất lượng cao
            int days = request.getDurationDays() != null ? request.getDurationDays() : 3;
            int nights = request.getDurationNights() != null ? request.getDurationNights() : 2;
            return AiTourGeneratorResponse.builder()
                    .title("TOUR KHÁM PHÁ " + request.getDestination().toUpperCase() + " " + days + "N" + nights + "Đ | HÀNH TRÌNH ĐÁNG NHỚ")
                    .tourCode("ST-" + request.getDestination().toUpperCase().substring(0, Math.min(3, request.getDestination().length())) + "-" + days + "N")
                    .description("Hành trình khám phá trọn vẹn " + request.getDestination() + " với những danh lam thắng cảnh tiêu biểu, trải nghiệm ẩm thực đặc sắc và dịch vụ nghỉ dưỡng cao cấp.")
                    .suggestedPrice(BigDecimal.valueOf(3500000))
                    .suggestedChildPrice(BigDecimal.valueOf(2500000))
                    .includedServices("• Xe du lịch cao cấp đưa đón theo chương trình\n• Khách sạn 3-4 sao tiện nghi\n• Các bữa ăn đặc sản địa phương\n• Vé tham quan toàn bộ danh lam thắng cảnh\n• Bảo hiểm du lịch mức 50.000.000đ\n• Hướng dẫn viên phục vụ suốt tuyến")
                    .excludedServices("• Chi phí cá nhân ngoài chương trình\n• Phụ thu phòng đơn nếu ở 1 mình\n• Tiền tip bồi dưỡng cho tổ phục vụ\n• Thuế VAT 8%")
                    .cancellationPolicy("• Hủy trước 15 ngày: Hoàn tiền 100%\n• Hủy từ 7 - 14 ngày: Phí hủy 50%\n• Hủy trong vòng 6 ngày: Phí hủy 100%")
                    .itineraryDetails("[{\"day\":1,\"title\":\"NGÀY 1: KHỞI HÀNH ĐẾN " + request.getDestination().toUpperCase() + "\",\"content\":\"Xe đón đoàn, di chuyển đến điểm tham quan đầu tiên, nhận phòng khách sạn và thưởng thức bữa tối.\"},{\"day\":2,\"title\":\"NGÀY 2: KHÁM PHÁ ĐỊA DANH TIÊU BIỂU\",\"content\":\"Tham quan danh lam thắng cảnh, trải nghiệm văn hóa ẩm thực địa phương.\"},{\"day\":3,\"title\":\"NGÀY 3: MUA SẮM ĐẶC SẢN - TRỞ VỀ\",\"content\":\"Tự do mua sắm quà lưu niệm, làm thủ tục trả phòng và khởi hành về lại điểm đón ban đầu.\"}]")
                    .build();
        }
    }

    @Override
    public AiReviewAnalysisResponse analyzeReviews(AiReviewAnalysisRequest request) {
        List<String> reviewsToAnalyze = request.getReviewTexts() != null ? new ArrayList<>(request.getReviewTexts()) : new ArrayList<>();
        try {
            // Nếu không truyền reviewTexts mà có tourId, tự query reviews từ DB
            if (reviewsToAnalyze.isEmpty() && request.getTourId() != null) {
                List<Review> dbReviews = reviewRepository.findByTourId(request.getTourId());
                reviewsToAnalyze = dbReviews.stream()
                        .map(r -> String.format("[%d sao] %s", r.getRating(), r.getComment()))
                        .collect(Collectors.toList());
            }

            if (reviewsToAnalyze.isEmpty()) {
                return AiReviewAnalysisResponse.builder()
                        .overallSentiment("NEUTRAL")
                        .positivePercentage(0.0)
                        .negativePercentage(0.0)
                        .neutralPercentage(100.0)
                        .summary("Chưa có đánh giá để phân tích")
                        .qualityAlert("STABLE")
                        .keyHighlights(List.of())
                        .keyComplaints(List.of())
                        .recommendationsForVendor("Chưa có đánh giá từ khách hàng. Khuyến khích du khách để lại đánh giá để bắt đầu phân tích chất lượng.")
                        .build();
            }

            String reviewsJoined = String.join("\n- ", reviewsToAnalyze);

            String prompt = String.format(
                    "Bạn là Chuyên gia Đảm bảo Chất lượng Dịch vụ Du lịch (QA) cho Sàn SmartTravel.\n"
                    + "Hãy phân tích cảm xúc (Sentiment Analysis) của các đánh giá từ khách hàng đối với tour: \"%s\"\n\n"
                    + "DANH SÁCH ĐÁNH GIÁ CỦA KHÁCH HÀNG:\n- %s\n\n"
                    + "YÊU CẦU: Trả về kết quả phân tích theo đúng định dạng JSON thuần túy (không kèm code block markdown hay chữ giải thích):\n"
                    + "{\n"
                    + "  \"overallSentiment\": \"POSITIVE\" (hoặc \"NEUTRAL\" hoặc \"NEGATIVE\"),\n"
                    + "  \"positivePercentage\": 85.5,\n"
                    + "  \"negativePercentage\": 10.0,\n"
                    + "  \"neutralPercentage\": 4.5,\n"
                    + "  \"summary\": \"Tóm tắt ngắn gọn nhận xét chung của khách hàng về dịch vụ tour trong 2-3 câu\",\n"
                    + "  \"keyHighlights\": [\"Điểm khen 1\", \"Điểm khen 2\"],\n"
                    + "  \"keyComplaints\": [\"Điểm chê hoặc khiếu nại 1\"],\n"
                    + "  \"qualityAlert\": \"STABLE\" (hoặc \"WARNING\" nếu tỷ lệ chê > 20%%, hoặc \"CRITICAL\" nếu tỷ lệ chê > 40%%),\n"
                    + "  \"recommendationsForVendor\": \"Lời khuyên cụ thể cho Đại lý để nâng cao chất lượng tour\"\n"
                    + "}",
                    request.getTourTitle() != null ? request.getTourTitle() : "Tour du lịch",
                    reviewsJoined
            );

            Map<String, Object> requestBody = Map.of(
                    "contents", List.of(Map.of(
                            "parts", List.of(Map.of("text", prompt))
                    ))
            );

            String geminiUrl = String.format("%s/%s:generateContent?key=%s", geminiApiUrl, geminiModel, geminiApiKey);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(requestBody, headers);
            String responseStr = restTemplate.postForObject(geminiUrl, entity, String.class);

            JsonNode rootNode = objectMapper.readTree(responseStr);
            String rawJson = rootNode.path("candidates").get(0).path("content").path("parts").get(0).path("text").asText("");
            rawJson = rawJson.replaceAll("```json", "").replaceAll("```", "").trim();

            JsonNode resData = objectMapper.readTree(rawJson);

            List<String> highlights = new ArrayList<>();
            if (resData.has("keyHighlights") && resData.get("keyHighlights").isArray()) {
                resData.get("keyHighlights").forEach(item -> highlights.add(item.asText()));
            }

            List<String> complaints = new ArrayList<>();
            if (resData.has("keyComplaints") && resData.get("keyComplaints").isArray()) {
                resData.get("keyComplaints").forEach(item -> complaints.add(item.asText()));
            }

            return AiReviewAnalysisResponse.builder()
                    .overallSentiment(resData.path("overallSentiment").asText("POSITIVE"))
                    .positivePercentage(resData.path("positivePercentage").asDouble(80.0))
                    .negativePercentage(resData.path("negativePercentage").asDouble(15.0))
                    .neutralPercentage(resData.path("neutralPercentage").asDouble(5.0))
                    .summary(resData.path("summary").asText("Khách hàng nhìn chung đánh giá cao chất lượng tour và thái độ phục vụ của hướng dẫn viên."))
                    .keyHighlights(highlights.isEmpty() ? List.of("Hướng dẫn viên nhiệt tình", "Lịch trình hấp dẫn") : highlights)
                    .keyComplaints(complaints)
                    .qualityAlert(resData.path("qualityAlert").asText("STABLE"))
                    .recommendationsForVendor(resData.path("recommendationsForVendor").asText("Duy trì chất lượng dịch vụ hiện tại và tiếp tục lắng nghe phản hồi của khách hàng."))
                    .build();

        } catch (Exception e) {
            log.warn("Gemini API phân tích cảm xúc gặp lỗi ({}), chuyển sang bộ phân tích nội dung thực tế (NLP rule-based): {}", e.getMessage(), e.toString());
            return analyzeLocally(reviewsToAnalyze, request.getTourTitle());
        }
    }

    private AiReviewAnalysisResponse analyzeLocally(List<String> reviews, String tourTitle) {
        int total = reviews.size();
        if (total == 0) {
            return AiReviewAnalysisResponse.builder()
                    .overallSentiment("NEUTRAL")
                    .positivePercentage(0.0)
                    .negativePercentage(0.0)
                    .neutralPercentage(100.0)
                    .summary("Chưa có đánh giá để phân tích")
                    .qualityAlert("STABLE")
                    .keyHighlights(List.of())
                    .keyComplaints(List.of())
                    .recommendationsForVendor("Chưa có đánh giá từ khách hàng. Khuyến khích du khách để lại đánh giá để bắt đầu phân tích chất lượng.")
                    .build();
        }

        int posCount = 0;
        int negCount = 0;
        int neuCount = 0;

        List<String> highlights = new ArrayList<>();
        List<String> complaints = new ArrayList<>();

        for (String r : reviews) {
            String lower = r.toLowerCase();
            int star = 5;
            Matcher m = Pattern.compile("\\[(\\d+)\\s*sao\\]").matcher(lower);
            if (m.find()) {
                try {
                    star = Integer.parseInt(m.group(1));
                } catch (Exception ignored) {}
            }

            boolean hasNegativeWords = lower.contains("cọc") || lower.contains("chưa tốt") || lower.contains("không tốt")
                    || lower.contains("tệ") || lower.contains("dở") || lower.contains("kém") || lower.contains("chán")
                    || lower.contains("thất vọng") || lower.contains("thô lỗ") || lower.contains("bẩn") || lower.contains("trễ")
                    || lower.contains("bất lịch sự") || lower.contains("khó chịu");

            boolean hasPositiveWords = lower.contains("tuyệt vời") || lower.contains("hài lòng") || lower.contains("rất tốt")
                    || lower.contains("nhiệt tình") || lower.contains("ngon") || lower.contains("đẹp") || lower.contains("chu đáo")
                    || lower.contains("chuyên nghiệp") || lower.contains("xuất sắc");

            if (star <= 2 || (star == 3 && hasNegativeWords) || (!hasPositiveWords && hasNegativeWords)) {
                negCount++;
            } else if (star >= 4 && !hasNegativeWords) {
                posCount++;
            } else {
                neuCount++;
            }

            // Trích xuất khiếu nại thực tế từ nhận xét
            if (lower.contains("cọc") || lower.contains("thô lỗ") || lower.contains("thái độ") || lower.contains("bất lịch sự")) {
                String c = "Hướng dẫn viên có thái độ cọc tính, thiếu nhiệt tình và hòa nhã với du khách";
                if (!complaints.contains(c)) complaints.add(c);
            }
            if (lower.contains("chưa tốt") || lower.contains("không tốt") || lower.contains("kém") || lower.contains("thất vọng") || lower.contains("tệ")) {
                String c = "Trải nghiệm chung của chuyến đi chưa tốt, chưa đạt kỳ vọng của khách hàng";
                if (!complaints.contains(c)) complaints.add(c);
            }
            if (lower.contains("trễ") || lower.contains("muộn") || lower.contains("chờ")) {
                String c = "Lịch trình di chuyển hoặc khởi hành bị chậm trễ, thời gian chờ lâu";
                if (!complaints.contains(c)) complaints.add(c);
            }
            if (lower.contains("khách sạn") && (lower.contains("bẩn") || lower.contains("nhỏ") || lower.contains("cũ"))) {
                String c = "Cơ sở vật chất lưu trú/khách sạn chưa đảm bảo tiện nghi";
                if (!complaints.contains(c)) complaints.add(c);
            }
            if (lower.contains("ăn") && (lower.contains("dở") || lower.contains("ít") || lower.contains("nguội"))) {
                String c = "Chất lượng bữa ăn và ẩm thực chưa phù hợp khẩu vị";
                if (!complaints.contains(c)) complaints.add(c);
            }

            // Trích xuất điểm khen thực tế
            if (hasPositiveWords) {
                if (lower.contains("nhiệt tình") || lower.contains("chu đáo") || lower.contains("tận tâm")) {
                    String h = "Hướng dẫn viên phục vụ tận tình, chu đáo";
                    if (!highlights.contains(h)) highlights.add(h);
                }
                if (lower.contains("đẹp") || lower.contains("cảnh")) {
                    String h = "Điểm tham quan đẹp, cảnh quan ấn tượng";
                    if (!highlights.contains(h)) highlights.add(h);
                }
                if (lower.contains("ngon") || lower.contains("ăn")) {
                    String h = "Ẩm thực địa phương phong phú, vừa miệng";
                    if (!highlights.contains(h)) highlights.add(h);
                }
            }
        }

        double posPct = Math.round((posCount * 100.0) / total);
        double negPct = Math.round((negCount * 100.0) / total);
        double neuPct = Math.max(0.0, 100.0 - posPct - negPct);

        String overall;
        String alert;
        String summary;
        String recommendation;

        if (negPct >= 50.0) {
            overall = "NEGATIVE";
            alert = negPct >= 70.0 ? "CRITICAL" : "WARNING";
            summary = String.format("Khách hàng phản ánh chưa hài lòng (%.0f%% phản hồi tiêu cực). Đáng chú ý du khách bức xúc về chất lượng trải nghiệm và thái độ phục vụ.", negPct);
            recommendation = "Khẩn trương làm việc lại với đội ngũ hướng dẫn viên và điều hành tour, chấn chỉnh thái độ phục vụ và có giải pháp chăm sóc khách hàng ngay lập tức.";
        } else if (negPct > 0.0 || !complaints.isEmpty()) {
            overall = "NEUTRAL";
            alert = "WARNING";
            summary = String.format("Đánh giá ở mức trung bình (%.0f%% khen, %.0f%% chê). Có khiếu nại thực tế từ du khách về thái độ phục vụ và trải nghiệm chuyến đi cần khắc phục.", posPct, negPct);
            recommendation = "Đại lý cần lắng nghe phản hồi chi tiết của du khách, nhắc nhở hướng dẫn viên giữ thái độ hòa nhã, lịch sự và nâng cao chất lượng phục vụ.";
        } else {
            overall = "POSITIVE";
            alert = "STABLE";
            summary = "Đa số khách hàng hài lòng về lịch trình và chất lượng dịch vụ của tour.";
            recommendation = "Tiếp tục duy trì chất lượng dịch vụ hiện tại và giữ vững phong độ phục vụ du khách.";
        }

        return AiReviewAnalysisResponse.builder()
                .overallSentiment(overall)
                .positivePercentage(posPct)
                .negativePercentage(negPct)
                .neutralPercentage(neuPct)
                .summary(summary)
                .keyHighlights(highlights)
                .keyComplaints(complaints)
                .qualityAlert(alert)
                .recommendationsForVendor(recommendation)
                .build();
    }
}
