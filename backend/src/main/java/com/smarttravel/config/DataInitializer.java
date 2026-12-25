package com.smarttravel.config;

import com.smarttravel.entities.*;
import com.smarttravel.enums.RoleEnum;
import com.smarttravel.enums.TourCategory;
import com.smarttravel.enums.TourScheduleStatus;
import com.smarttravel.enums.TourStatus;
import com.smarttravel.enums.VendorApplicationStatus;
import com.smarttravel.repositories.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
@Slf4j
public class DataInitializer implements CommandLineRunner {

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final VendorApplicationRepository vendorApplicationRepository;
    private final VisaTemplateRepository visaTemplateRepository;
    private final VisaRequirementRepository visaRequirementRepository;
    private final TourRepository tourRepository;
    private final TourScheduleRepository tourScheduleRepository;
    private final DestinationRepository destinationRepository;
    private final JdbcTemplate jdbcTemplate;

    @Override
    @Transactional
    public void run(String... args) throws Exception {
        log.info("Khởi tạo dữ liệu mẫu (Seed Data) cho hệ thống SmartTravel...");

        // Đảm bảo các cột ảnh hỗ trợ lưu ảnh tải trực tiếp từ máy (Data URL / LONGTEXT) trên MySQL có sẵn
        upgradeColumnToLongText("users", "avatar_url");
        upgradeColumnToLongText("tours", "thumbnail_url");
        upgradeColumnToLongText("tours", "gallery_urls");
        upgradeColumnToLongText("destinations", "image_url");

        // Khắc phục link ảnh chết 404 của địa danh Mỹ Tho - Cần Thơ (Destination #10) và chuẩn hóa ảnh Tour 5 (P1-13: lỗi Unicode NFD)
        try {
            int fixedDest = jdbcTemplate.update(
                    "UPDATE destinations SET image_url = ? WHERE image_url LIKE '%photo-1626014903708-ec4f67c2e3dd%'",
                    "/images/tours/tour-5-mien-tay-6-tinh/mien-tay-song-nuoc-01.jpg"
            );
            int fixedTour5Dest = jdbcTemplate.update(
                    "UPDATE destinations SET image_url = ? WHERE image_url LIKE '%/tour-5-mien-tay-6-tinh/Tour-Du-L%'",
                    "/images/tours/tour-5-mien-tay-6-tinh/tour-mien-tay-6-tinh.jpg"
            );
            int fixedTour5Thumb = jdbcTemplate.update(
                    "UPDATE tours SET thumbnail_url = ? WHERE thumbnail_url LIKE '%/tour-5-mien-tay-6-tinh/Tour-Du-L%'",
                    "/images/tours/tour-5-mien-tay-6-tinh/tour-mien-tay-6-tinh.jpg"
            );
            int fixedTour5Gallery = jdbcTemplate.update(
                    "UPDATE tours SET gallery_urls = NULL WHERE gallery_urls LIKE '%/tour-5-mien-tay-6-tinh/Tour-Du-L%' "
                            + "OR gallery_urls LIKE '%/tour-5-mien-tay-6-tinh/Tham-quan-ch%'"
            );
            if (fixedDest > 0 || fixedTour5Dest > 0 || fixedTour5Thumb > 0 || fixedTour5Gallery > 0) {
                log.info("Đã tự động chuẩn hóa đường dẫn ảnh Miền Tây (dest={}, tour5Dest={}, tour5Thumb={}, tour5Gallery={}).",
                        fixedDest, fixedTour5Dest, fixedTour5Thumb, fixedTour5Gallery);
            }
        } catch (Exception e) {
            log.debug("Bỏ qua sửa ảnh địa danh/tour: {}", e.getMessage());
        }

        // Backfill cột users.email_verified để tách bạch hoàn toàn trạng thái Chờ OTP vs Bị Admin khóa (Blacklist)
        try {
            // Tài khoản đang enabled=false nhưng có OTP REGISTER chưa sử dụng -> thực chất là Chờ xác thực OTP
            int fixedUnverified = jdbcTemplate.update(
                    "UPDATE users u SET u.email_verified = 0, u.enabled = 1 " +
                    "WHERE u.email_verified IS NULL AND u.enabled = 0 " +
                    "AND EXISTS (SELECT 1 FROM verification_otps o WHERE o.email = u.email AND o.type = 'REGISTER' AND o.is_used = 0)"
            );
            int filledVerified = jdbcTemplate.update(
                    "UPDATE users SET email_verified = 1 WHERE email_verified IS NULL"
            );
            if (fixedUnverified > 0 || filledVerified > 0) {
                log.info("Đã đồng bộ email_verified: {} tài khoản chờ OTP, {} tài khoản đã xác thực.", fixedUnverified, filledVerified);
            }
        } catch (Exception e) {
            log.debug("Bỏ qua backfill email_verified: {}", e.getMessage());
        }

        // 1. Tạo các Roles mặc định nếu chưa tồn tại
        Role adminRole = roleRepository.findByName(RoleEnum.ROLE_ADMIN)
                .orElseGet(() -> roleRepository.save(new Role(null, RoleEnum.ROLE_ADMIN)));

        Role vendorRole = roleRepository.findByName(RoleEnum.ROLE_VENDOR)
                .orElseGet(() -> roleRepository.save(new Role(null, RoleEnum.ROLE_VENDOR)));

        Role userRole = roleRepository.findByName(RoleEnum.ROLE_USER)
                .orElseGet(() -> roleRepository.save(new Role(null, RoleEnum.ROLE_USER)));

        // 2. Tạo tài khoản mẫu Admin (đồng bộ mật khẩu 12345678 với seed_data.sql & nút test nhanh)
        if (!userRepository.existsByEmail("admin@smarttravel.com")) {
            User admin = User.builder()
                    .email("admin@smarttravel.com")
                    .password(passwordEncoder.encode("12345678"))
                    .fullName("System Administrator")
                    .phone("0901234567")
                    .enabled(true)
                    .roles(Set.of(adminRole))
                    .build();
            userRepository.save(admin);
            log.info("Tạo tài khoản Admin mẫu: admin@smarttravel.com / 12345678");
        }

        // 3. Tạo tài khoản mẫu Vendor
        if (!userRepository.existsByEmail("vendor@smarttravel.com")) {
            User vendor = User.builder()
                    .email("vendor@smarttravel.com")
                    .password(passwordEncoder.encode("12345678"))
                    .fullName("Vietravel Official")
                    .phone("0908888999")
                    .enabled(true)
                    .roles(Set.of(vendorRole))
                    .build();
            userRepository.save(vendor);
            log.info("Tạo tài khoản Vendor mẫu: vendor@smarttravel.com / 12345678");
        }

        // 4. Tạo tài khoản mẫu Customer (User)
        if (!userRepository.existsByEmail("user@smarttravel.com")) {
            User customer = User.builder()
                    .email("user@smarttravel.com")
                    .password(passwordEncoder.encode("12345678"))
                    .fullName("Nguyễn Văn Du Khách")
                    .phone("0912345678")
                    .enabled(true)
                    .roles(Set.of(userRole))
                    .build();
            userRepository.save(customer);
            log.info("Tạo tài khoản User mẫu: user@smarttravel.com / 12345678");
        }

        // 5. Tạo đơn đăng ký đại lý mẫu (PENDING_REVIEW) nếu chưa có hồ sơ nào
        if (vendorApplicationRepository.count() == 0) {
            User applicant = userRepository.findByEmail("user@smarttravel.com").orElse(null);
            if (applicant != null) {
                VendorApplication sampleApp = VendorApplication.builder()
                        .user(applicant)
                        .businessName("Công Ty TNHH Du Lịch Quốc Tế Á Châu (Asia Travel)")
                        .taxCode("0318998877")
                        .businessAddress("128 Nguyễn Huệ, Phường Bến Nghé, Quận 1, TP. Hồ Chí Minh")
                        .hotline("02838229988")
                        .contactEmail("contact@asiatravel.vn")
                        .website("https://asiatravel.vn")
                        .description("Chuyên tổ chức các tour du lịch khám phá văn hóa, sinh thái miền Tây và các tour Đông Nam Á cao cấp.")
                        .representativeName("Nguyễn Văn Du Khách")
                        .businessLicenseUrl("https://images.unsplash.com/photo-1450133064473-71024230f91b?auto=format&fit=crop&w=1200&q=80")
                        .idCardFrontUrl("https://images.unsplash.com/photo-1589829545856-d10d557cf95f?auto=format&fit=crop&w=1200&q=80")
                        .idCardBackUrl("https://images.unsplash.com/photo-1554224155-8d04cb21cd6c?auto=format&fit=crop&w=1200&q=80")
                        .status(VendorApplicationStatus.PENDING_REVIEW)
                        .build();
                vendorApplicationRepository.save(sampleApp);
                log.info("Khởi tạo hồ sơ mẫu đăng ký Vendor đang chờ duyệt (PENDING_REVIEW) cho user@smarttravel.com");
            }
        }

        // 6. Seed thư viện mẫu Visa mặc định (tách bạch phí dịch vụ đại lý & lệ phí lãnh sự)
        seedDefaultVisaTemplatesAndLinkTours();

        // 7. Seed bổ sung lịch khởi hành đa kịch bản đến hết tháng 02/2027 (idempotent, không ghi đè dữ liệu cũ)
        seedDemoSchedulesThroughFeb2027();

        log.info("Khởi tạo dữ liệu mẫu hoàn tất!");
    }

    private void seedDefaultVisaTemplatesAndLinkTours() {
        if (visaTemplateRepository.count() == 0) {
            VisaTemplate jp = buildTemplate(
                    "Nhật Bản", "JP", "🇯🇵", 7, 3,
                    new BigDecimal("1000000"), new BigDecimal("600000"),
                    "Đại lý nộp hồ sơ ủy quyền theo đoàn tại Tổng Lãnh sự quán Nhật Bản (TP.HCM) hoặc VFS Global.",
                    List.of(
                            doc("Hộ chiếu gốc (còn hạn ít nhất 6 tháng)", "Scan rõ nét trang thông tin cá nhân có chữ ký.", true),
                            doc("Ảnh thẻ 4.5x4.5cm nền trắng", "Chụp trong vòng 6 tháng, không đeo kính, lộ rõ tai.", true),
                            doc("Căn cước công dân (Mặt trước)", "Chụp rõ nét mặt trước CCCD, không mất góc.", true),
                            doc("Căn cước công dân (Mặt sau)", "Chụp rõ nét mặt sau CCCD có chip/ngày cấp và nơi cấp.", true),
                            doc("Sao kê tài khoản ngân hàng 3 tháng / Sổ tiết kiệm", "Số dư tối thiểu 100 triệu VNĐ có xác nhận ngân hàng.", true),
                            doc("Hợp đồng lao động / Xác nhận công tác", "Bổ sung nếu có để tăng tỷ lệ đậu thị thực.", false)
                    )
            );

            VisaTemplate kr = buildTemplate(
                    "Hàn Quốc", "KR", "🇰🇷", 10, 3,
                    new BigDecimal("800000"), new BigDecimal("500000"),
                    "Đại lý đại diện nộp hồ sơ tại Trung tâm Đăng ký Thị thực Hàn Quốc (KVAC).",
                    List.of(
                            doc("Hộ chiếu (còn hạn ít nhất 6 tháng)", "Scan trang thông tin hộ chiếu rõ nét.", true),
                            doc("Ảnh thẻ 3.5x4.5cm nền trắng", "Chụp mới trong vòng 6 tháng.", true),
                            doc("Căn cước công dân (Mặt trước)", "Chụp rõ nét mặt trước CCCD, không mất góc.", true),
                            doc("Căn cước công dân (Mặt sau)", "Chụp rõ nét mặt sau CCCD có chip/ngày cấp và nơi cấp.", true),
                            doc("Chứng minh tài chính / Sao kê lương 3 tháng", "Tối thiểu 100 triệu VNĐ hoặc sao kê tài khoản nhận lương.", true)
                    )
            );

            VisaTemplate eu = buildTemplate(
                    "Khối Schengen (Châu Âu)", "EU", "🇪🇺", 15, 5,
                    new BigDecimal("1800000"), new BigDecimal("2200000"),
                    "Đại lý đặt lịch hẹn sinh trắc học và nộp hồ sơ tại VFS Global / TLScontact của nước nhập cảnh chính.",
                    List.of(
                            doc("Hộ chiếu (còn hạn ít nhất 3 tháng sau ngày về)", "Scan trang thông tin và các trang có dấu xuất nhập cảnh cũ.", true),
                            doc("Ảnh thẻ chuẩn ICAO 3.5x4.5cm nền trắng", "Chụp trong vòng 6 tháng gần nhất.", true),
                            doc("Sao kê tài khoản ngân hàng 6 tháng", "Số dư khuyến nghị từ 150 triệu VNĐ trở lên.", true),
                            doc("Xác nhận công việc & Đơn xin nghỉ phép", "Có mộc tròn xác nhận của đơn vị công tác.", true)
                    )
            );

            VisaTemplate cn = buildTemplate(
                    "Trung Quốc", "CN", "🇨🇳", 5, 3,
                    new BigDecimal("600000"), new BigDecimal("900000"),
                    "Đại lý nộp hồ sơ đoàn/lẻ tại Trung tâm Dịch vụ Thị thực Trung Quốc (CVASC).",
                    List.of(
                            doc("Hộ chiếu (còn hạn ít nhất 6 tháng, còn tối thiểu 2 trang trống)", "Scan rõ nét trang thông tin ảnh.", true),
                            doc("Ảnh thẻ 3.3x4.8cm nền trắng", "Áo tối màu, lộ trán và hai tai, không đeo trang sức.", true),
                            doc("Căn cước công dân (Mặt trước)", "Chụp rõ nét mặt trước CCCD, không mất góc.", true),
                            doc("Căn cước công dân (Mặt sau)", "Chụp rõ nét mặt sau CCCD có chip/ngày cấp và nơi cấp.", true),
                            doc("Xác nhận cư trú CT07", "Chụp/scan rõ nét giấy xác nhận thông tin về cư trú mẫu CT07.", true)
                    )
            );

            visaTemplateRepository.saveAll(List.of(jp, kr, eu, cn));
            log.info("Đã khởi tạo 4 mẫu Visa chuẩn (Nhật Bản, Hàn Quốc, Schengen, Trung Quốc).");
        }

        // Tách các mục CCCD 2 mặt / CT07 gộp chung trong DB cũ thành các tệp riêng biệt (idempotent)
        migrateCombinedIdCardDocuments();

        // Tự động gắn mẫu Visa cho các tour quốc tế sẵn có trong DB nếu chưa gắn (và tự sửa tour ASEAN miễn visa như Thái Lan bị gắn nhầm)
        List<VisaTemplate> allTemplates = visaTemplateRepository.findAll();
        List<Tour> tours = tourRepository.findAll();
        Destination thailandDest = null;
        for (Tour t : tours) {
            if (t.getCategory() != TourCategory.NUOC_NGOAI) {
                continue;
            }
            String titleLower = (t.getTitle() != null ? t.getTitle() : "").toLowerCase(Locale.ROOT);
            boolean isThailandTour = titleLower.contains("thái lan") || titleLower.contains("bangkok") || titleLower.contains("pattaya");
            boolean isVisaFreeAsean = isThailandTour || titleLower.contains("singapore") || titleLower.contains("malaysia")
                    || titleLower.contains("bali") || titleLower.contains("indonesia");

            if (isVisaFreeAsean) {
                boolean dirty = false;
                if (t.getVisaTemplate() != null) {
                    t.setVisaTemplate(null);
                    dirty = true;
                }
                if (isThailandTour && (t.getDestination() == null || !"Thái Lan".equalsIgnoreCase(t.getDestination().getCountry()))) {
                    if (thailandDest == null) {
                        thailandDest = destinationRepository.findAll().stream()
                                .filter(d -> "Thái Lan".equalsIgnoreCase(d.getCountry()) || "Bangkok & Pattaya".equalsIgnoreCase(d.getName()))
                                .findFirst()
                                .orElseGet(() -> destinationRepository.save(Destination.builder()
                                        .name("Bangkok & Pattaya")
                                        .city("Bangkok")
                                        .country("Thái Lan")
                                        .description("Thủ đô Bangkok sôi động, Chùa Phật Vàng Wat Traimit, sông Chaophraya và đảo san hô Coral Pattaya")
                                        .imageUrl("/images/tours/thai-lan-bangkok-pattaya/01.jpg")
                                        .latitude(13.7563)
                                        .longitude(100.5018)
                                        .build()));
                    }
                    t.setDestination(thailandDest);
                    dirty = true;
                }
                if (dirty) {
                    tourRepository.save(t);
                    log.info("Đã chuẩn hóa tour miễn Visa ASEAN: {}", t.getTitle());
                }
                continue;
            }

            if (t.getVisaTemplate() != null) {
                continue;
            }
            String haystack = ((t.getDestination() != null && t.getDestination().getCountry() != null ? t.getDestination().getCountry() : "")
                    + " " + titleLower).toLowerCase(Locale.ROOT);

            VisaTemplate matched = null;
            for (VisaTemplate tpl : allTemplates) {
                String c = tpl.getCountry().toLowerCase(Locale.ROOT);
                if (haystack.contains(c)
                        || ("JP".equals(tpl.getCountryCode()) && (haystack.contains("nhật") || haystack.contains("tokyo") || haystack.contains("osaka") || haystack.contains("fuji")))
                        || ("KR".equals(tpl.getCountryCode()) && (haystack.contains("hàn quốc") || haystack.contains("seoul") || haystack.contains("busan") || haystack.contains("jeju")))
                        || ("CN".equals(tpl.getCountryCode()) && (haystack.contains("trung quốc") || haystack.contains("trung hoa") || haystack.contains("phượng hoàng") || haystack.contains("lệ giang") || haystack.contains("cửu trại câu") || haystack.contains("ân thi") || haystack.contains("bắc kinh") || haystack.contains("thượng hải")))
                        || ("EU".equals(tpl.getCountryCode()) && (haystack.contains("châu âu") || haystack.contains("pháp") || haystack.contains("ý") || haystack.contains("thụy sĩ") || haystack.contains("đức") || haystack.contains("schengen")))) {
                    matched = tpl;
                    break;
                }
            }
            if (matched != null) {
                t.setVisaTemplate(matched);
                tourRepository.save(t);
            }
        }
    }

    private void migrateCombinedIdCardDocuments() {
        List<VisaTemplate> templates = visaTemplateRepository.findAll();
        for (VisaTemplate tpl : templates) {
            List<VisaTemplateDocument> docs = tpl.getDocuments();
            if (docs == null || docs.isEmpty()) continue;

            List<VisaTemplateDocument> toAdd = new ArrayList<>();
            boolean changed = false;

            boolean hasBack = docs.stream().anyMatch(d -> d.getDocumentName() != null
                    && d.getDocumentName().toLowerCase(Locale.ROOT).contains("mặt sau"));
            boolean hasResidence = docs.stream().anyMatch(d -> d.getDocumentName() != null
                    && !d.getDocumentName().toLowerCase(Locale.ROOT).contains("2 mặt")
                    && (d.getDocumentName().toLowerCase(Locale.ROOT).contains("cư trú")
                    || d.getDocumentName().toLowerCase(Locale.ROOT).contains("ct07")));

            for (VisaTemplateDocument d : docs) {
                if (d.getDocumentName() == null) continue;
                String lower = d.getDocumentName().toLowerCase(Locale.ROOT);
                if (!lower.contains("2 mặt")) continue;

                boolean combinedWithResidence = lower.contains("cư trú") || lower.contains("ct07");
                boolean mandatory = d.getIsMandatory() == null || d.getIsMandatory();

                // Đổi tên bản ghi cũ in-place để không làm hỏng requirementId của tệp khách đã tải
                d.setDocumentName("Căn cước công dân (Mặt trước)");
                d.setDescription("Chụp rõ nét mặt trước CCCD, không mất góc.");
                changed = true;

                if (!hasBack) {
                    toAdd.add(VisaTemplateDocument.builder()
                            .template(tpl)
                            .documentName("Căn cước công dân (Mặt sau)")
                            .description("Chụp rõ nét mặt sau CCCD có chip/ngày cấp và nơi cấp.")
                            .isMandatory(mandatory)
                            .build());
                    hasBack = true;
                }
                if (combinedWithResidence && !hasResidence) {
                    toAdd.add(VisaTemplateDocument.builder()
                            .template(tpl)
                            .documentName("Xác nhận cư trú CT07")
                            .description("Chụp/scan rõ nét giấy xác nhận thông tin về cư trú mẫu CT07.")
                            .isMandatory(mandatory)
                            .build());
                    hasResidence = true;
                }
            }

            if (changed) {
                docs.addAll(toAdd);
                visaTemplateRepository.save(tpl);
                log.info("Đã tách mục CCCD 2 mặt / CT07 cho mẫu Visa {}", tpl.getCountry());
            }
        }

        // Chuẩn hóa luôn các cấu hình giấy tờ riêng theo tour (nếu tour đã copy từ mẫu cũ)
        Map<Long, List<VisaRequirement>> reqsByTour = visaRequirementRepository.findAll().stream()
                .filter(r -> r.getTour() != null && r.getTour().getId() != null)
                .collect(Collectors.groupingBy(r -> r.getTour().getId()));

        for (List<VisaRequirement> tourReqs : reqsByTour.values()) {
            boolean hasBack = tourReqs.stream().anyMatch(r -> r.getDocumentName() != null
                    && r.getDocumentName().toLowerCase(Locale.ROOT).contains("mặt sau"));
            boolean hasResidence = tourReqs.stream().anyMatch(r -> r.getDocumentName() != null
                    && !r.getDocumentName().toLowerCase(Locale.ROOT).contains("2 mặt")
                    && (r.getDocumentName().toLowerCase(Locale.ROOT).contains("cư trú")
                    || r.getDocumentName().toLowerCase(Locale.ROOT).contains("ct07")));

            List<VisaRequirement> toSave = new ArrayList<>();
            for (VisaRequirement r : tourReqs) {
                if (r.getDocumentName() == null) continue;
                String lower = r.getDocumentName().toLowerCase(Locale.ROOT);
                if (!lower.contains("2 mặt")) continue;

                boolean combinedWithResidence = lower.contains("cư trú") || lower.contains("ct07");
                boolean mandatory = r.getIsMandatory() == null || r.getIsMandatory();

                r.setDocumentName("Căn cước công dân (Mặt trước)");
                r.setDescription("Chụp rõ nét mặt trước CCCD, không mất góc.");
                toSave.add(r);

                if (!hasBack) {
                    toSave.add(VisaRequirement.builder()
                            .tour(r.getTour())
                            .documentName("Căn cước công dân (Mặt sau)")
                            .description("Chụp rõ nét mặt sau CCCD có chip/ngày cấp và nơi cấp.")
                            .isMandatory(mandatory)
                            .build());
                    hasBack = true;
                }
                if (combinedWithResidence && !hasResidence) {
                    toSave.add(VisaRequirement.builder()
                            .tour(r.getTour())
                            .documentName("Xác nhận cư trú CT07")
                            .description("Chụp/scan rõ nét giấy xác nhận thông tin về cư trú mẫu CT07.")
                            .isMandatory(mandatory)
                            .build());
                    hasResidence = true;
                }
            }
            if (!toSave.isEmpty()) {
                visaRequirementRepository.saveAll(toSave);
            }
        }
    }

    private void upgradeColumnToLongText(String tableName, String columnName) {
        try {
            String colType = jdbcTemplate.queryForObject(
                    "SELECT DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                    String.class,
                    tableName,
                    columnName
            );
            if (colType != null && !"longtext".equalsIgnoreCase(colType)) {
                jdbcTemplate.execute("ALTER TABLE " + tableName + " MODIFY COLUMN " + columnName + " LONGTEXT");
                log.info("Đã nâng cấp kiểu cột {}.{} từ {} sang LONGTEXT.", tableName, columnName, colType);
            }
        } catch (Exception e) {
            log.debug("Bỏ qua kiểm tra nâng cấp kiểu cột {}.{}: {}", tableName, columnName, e.getMessage());
        }
    }

    private void seedDemoSchedulesThroughFeb2027() {
        List<Tour> tours = tourRepository.findAll();
        if (tours.isEmpty()) {
            return;
        }

        LocalDate today = LocalDate.now();
        LocalDate febStart = LocalDate.of(2027, 2, 1);
        LocalDate febEnd = LocalDate.of(2027, 2, 28);
        int totalInserted = 0;

        for (Tour tour : tours) {
            // P1-16: Chỉ seed lịch khởi hành mẫu cho 19 tour gốc ban đầu (id <= 20), không tự chèn vào tour mới của Vendor
            if (tour.getId() == null || tour.getId() > 20L) {
                continue;
            }
            if (tour.getStatus() != TourStatus.ACTIVE && tour.getStatus() != TourStatus.APPROVED) {
                continue;
            }

            List<TourSchedule> existing = tourScheduleRepository.findByTourIdOrderByStartDateAsc(tour.getId());
            boolean alreadySeededFeb = existing.stream()
                    .anyMatch(s -> s.getStartDate() != null && !s.getStartDate().isBefore(febStart));
            if (alreadySeededFeb) {
                continue;
            }

            Set<LocalDate> usedDates = existing.stream()
                    .map(TourSchedule::getStartDate)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toCollection(HashSet::new));

            int durationDays = (tour.getDurationDays() != null && tour.getDurationDays() >= 1)
                    ? tour.getDurationDays()
                    : 3;
            int maxCap = resolveDefaultCapacity(tour, existing);
            int minLeadDays = resolveMinLeadDays(tour);
            int stagger = (int) (tour.getId() % 3);

            List<TourSchedule> toInsert = new ArrayList<>();

            // 1. Đợt đang diễn ra (IN_PROGRESS cho bảng quản lý vòng đời bên Vendor Portal)
            boolean hasOngoing = existing.stream().anyMatch(s ->
                    s.getStartDate() != null && s.getEndDate() != null
                            && !s.getStartDate().isAfter(today)
                            && !s.getEndDate().isBefore(today));
            if (!hasOngoing) {
                addScheduleSlot(tour, usedDates, toInsert, today, durationDays, maxCap, Math.min(maxCap - 4, 24));
            }

            // 2. Đợt sát ngày bị HỦY DO KHÔNG ĐỦ KHÁCH (< 10 khách & < minLeadDays)
            boolean hasCancelledLowPax = existing.stream().anyMatch(s ->
                    s.getStartDate() != null && s.getStartDate().isAfter(today)
                            && ChronoUnit.DAYS.between(today, s.getStartDate()) < minLeadDays
                            && (s.getBookedCount() == null || s.getBookedCount() < 10));
            if (!hasCancelledLowPax && minLeadDays >= 2) {
                LocalDate lowPaxDate = findFreeDateInRange(
                        usedDates,
                        today.plusDays(Math.max(1, minLeadDays - 2)),
                        today.plusDays(1),
                        today.plusDays(minLeadDays - 1)
                );
                if (lowPaxDate != null) {
                    addScheduleSlot(tour, usedDates, toInsert, lowPaxDate, durationDays, maxCap, 5);
                }
            }

            // 3. Đợt sát ngày ĐÃ ĐÓNG CỔNG Cut-off / hết hạn Visa (>= 10 khách & < minLeadDays)
            boolean hasCutoffClosed = existing.stream().anyMatch(s ->
                    s.getStartDate() != null && s.getStartDate().isAfter(today)
                            && ChronoUnit.DAYS.between(today, s.getStartDate()) < minLeadDays
                            && s.getBookedCount() != null && s.getBookedCount() >= 10);
            if (!hasCutoffClosed && minLeadDays >= 2) {
                LocalDate cutoffDate = findFreeDateInRange(
                        usedDates,
                        today.plusDays(minLeadDays - 1),
                        today.plusDays(1),
                        today.plusDays(minLeadDays - 1)
                );
                if (cutoffDate != null) {
                    addScheduleSlot(tour, usedDates, toInsert, cutoffDate, durationDays, maxCap, 18);
                }
            }

            // 4. Đợt đúng HẠN CHÓT ĐẶT VÉ HÔM NAY (daysRemaining == minLeadDays, đã đủ khách)
            LocalDate deadlineTodayDate = today.plusDays(minLeadDays);
            if (!deadlineTodayDate.isAfter(febEnd)) {
                addScheduleSlot(tour, usedDates, toInsert, deadlineTodayDate, durationDays, maxCap, 14);
            }

            // 5. Các đợt mở bán & full/sắp hết chỗ rải đều từ T1/2027 đến hết 28/02/2027
            LocalDate minBookable = today.plusDays(minLeadDays + 1);
            List<ScheduleTemplate> calendarTemplates = List.of(
                    // Full slot đầu tháng 1
                    new ScheduleTemplate(maxDate(minBookable.plusDays(1), LocalDate.of(2027, 1, 7).plusDays(stagger)), maxCap),
                    // Sắp hết chỗ — chỉ còn 2 chỗ (test đặt quá chỗ vs vừa đủ chỗ)
                    new ScheduleTemplate(maxDate(minBookable.plusDays(3), LocalDate.of(2027, 1, 11).plusDays(stagger)), maxCap - 2),
                    // Đang gom khách — thiếu 3 khách để đủ đoàn 10
                    new ScheduleTemplate(maxDate(minBookable.plusDays(5), LocalDate.of(2027, 1, 17).plusDays(stagger)), 7),
                    // Vừa đủ điều kiện khởi hành (đúng 10 khách)
                    new ScheduleTemplate(maxDate(minBookable.plusDays(8), LocalDate.of(2027, 1, 22).plusDays(stagger)), 10),
                    // Sắp hết chỗ — còn 4 chỗ cuối
                    new ScheduleTemplate(maxDate(minBookable.plusDays(11), LocalDate.of(2027, 1, 28).plusDays(stagger)), maxCap - 4),
                    // Đủ khách khởi hành — rộng chỗ đầu tháng 2
                    new ScheduleTemplate(maxDate(minBookable.plusDays(14), LocalDate.of(2027, 2, 3).plusDays(stagger)), 16),
                    // Chỉ còn đúng 1 chỗ cuối trước Tết (test khách lẻ + phụ thu phòng đơn)
                    new ScheduleTemplate(maxDate(minBookable.plusDays(17), LocalDate.of(2027, 2, 9).plusDays(stagger)), maxCap - 1),
                    // Thiếu đúng 1 khách để đủ đoàn 10 (đặt 1 khách lên 10/10)
                    new ScheduleTemplate(maxDate(minBookable.plusDays(20), LocalDate.of(2027, 2, 13).plusDays(stagger)), 9),
                    // Full slot cao điểm Mùng 1 Tết Nguyên Đán 2027
                    new ScheduleTemplate(LocalDate.of(2027, 2, 17), maxCap),
                    // Du xuân Tết Nguyên Đán 2027 — đã đủ đoàn, còn nhiều chỗ
                    new ScheduleTemplate(LocalDate.of(2027, 2, 20).plusDays(Math.min(stagger, 1)), 22),
                    // Đợt mới mở bán cuối tháng 2/2027 — còn rất nhiều chỗ
                    new ScheduleTemplate(minDate(LocalDate.of(2027, 2, 25).plusDays(stagger), febEnd), 3)
            );

            for (ScheduleTemplate tpl : calendarTemplates) {
                LocalDate freeDate = findFreeDateInRange(usedDates, tpl.preferredDate(), minBookable, febEnd);
                if (freeDate != null) {
                    addScheduleSlot(tour, usedDates, toInsert, freeDate, durationDays, maxCap, tpl.bookedCount());
                }
            }

            if (!toInsert.isEmpty()) {
                tourScheduleRepository.saveAll(toInsert);
                totalInserted += toInsert.size();
                if (tour.getRemainingSeats() == null || tour.getRemainingSeats() < 15) {
                    tour.setRemainingSeats(maxCap);
                    tourRepository.save(tour);
                }
            }
        }

        if (totalInserted > 0) {
            log.info("Đã tự động khởi tạo thêm {} đợt khởi hành đa kịch bản đến hết tháng 02/2027.", totalInserted);
        }
    }

    private int resolveDefaultCapacity(Tour tour, List<TourSchedule> existing) {
        for (int i = existing.size() - 1; i >= 0; i--) {
            Integer cap = existing.get(i).getMaxParticipants();
            if (cap != null && cap >= 15) {
                return cap;
            }
        }
        return tour.getCategory() == TourCategory.NUOC_NGOAI ? 35 : 40;
    }

    private int resolveMinLeadDays(Tour tour) {
        if (tour.getVisaTemplate() != null) {
            int proc = tour.getVisaTemplate().getProcessingDays() != null ? tour.getVisaTemplate().getProcessingDays() : 10;
            int buf = tour.getVisaTemplate().getBufferDays() != null ? tour.getVisaTemplate().getBufferDays() : 3;
            return proc + buf;
        }
        return tour.getCategory() == TourCategory.NUOC_NGOAI ? 7 : 3;
    }

    private LocalDate findFreeDateInRange(Set<LocalDate> usedDates, LocalDate preferred, LocalDate minDate, LocalDate maxDate) {
        if (minDate.isAfter(maxDate)) {
            return null;
        }
        LocalDate start = preferred.isBefore(minDate) ? minDate : (preferred.isAfter(maxDate) ? maxDate : preferred);
        for (LocalDate d = start; !d.isAfter(maxDate); d = d.plusDays(1)) {
            if (!usedDates.contains(d)) {
                return d;
            }
        }
        for (LocalDate d = start.minusDays(1); !d.isBefore(minDate); d = d.minusDays(1)) {
            if (!usedDates.contains(d)) {
                return d;
            }
        }
        return null;
    }

    private LocalDate maxDate(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }

    private LocalDate minDate(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    private void addScheduleSlot(
            Tour tour,
            Set<LocalDate> usedDates,
            List<TourSchedule> target,
            LocalDate startDate,
            int durationDays,
            int maxCap,
            int bookedCount
    ) {
        if (startDate == null || usedDates.contains(startDate)) {
            return;
        }
        int safeBooked = Math.max(0, Math.min(maxCap, bookedCount));
        LocalDate endDate = startDate.plusDays(Math.max(0, durationDays - 1));
        target.add(TourSchedule.builder()
                .tour(tour)
                .startDate(startDate)
                .endDate(endDate)
                .maxParticipants(maxCap)
                .bookedCount(safeBooked)
                .status(TourScheduleStatus.OPEN)
                .build());
        usedDates.add(startDate);
    }

    private record ScheduleTemplate(LocalDate preferredDate, int bookedCount) {}

    private record DocSeed(String name, String desc, boolean mandatory) {}

    private DocSeed doc(String name, String desc, boolean mandatory) {
        return new DocSeed(name, desc, mandatory);
    }

    private VisaTemplate buildTemplate(String country, String code, String flag, int procDays, int bufDays,
                                       BigDecimal visaFee, BigDecimal consularFee, String notes, List<DocSeed> docs) {
        VisaTemplate tpl = VisaTemplate.builder()
                .country(country)
                .countryCode(code)
                .flagEmoji(flag)
                .processingDays(procDays)
                .bufferDays(bufDays)
                .visaFee(visaFee)
                .consularFee(consularFee)
                .notes(notes)
                .vendor(null)
                .build();
        for (DocSeed d : docs) {
            tpl.getDocuments().add(VisaTemplateDocument.builder()
                    .template(tpl)
                    .documentName(d.name())
                    .description(d.desc())
                    .isMandatory(d.mandatory())
                    .build());
        }
        return tpl;
    }
}
